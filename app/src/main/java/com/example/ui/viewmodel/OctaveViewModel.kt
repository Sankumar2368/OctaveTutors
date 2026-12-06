package com.example.ui.viewmodel

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Base64
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.firestore.unwrapFirestoreFlowError
import com.example.data.integration.GoogleAppsScriptClient
import com.example.data.model.AUTHORIZED_ADMIN_EMAIL
import com.example.data.model.AccountStatus
import com.example.data.model.Announcement
import com.example.data.model.ApplicationSettings
import com.example.data.model.AttendanceRecord
import com.example.data.model.AuditLog
import com.example.data.model.ChatMessage
import com.example.data.model.ClassSession
import com.example.data.model.Course
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.DeletedAccountRecord
import com.example.data.model.Enrollment
import com.example.data.model.FeedbackMood
import com.example.data.model.HelpRequest
import com.example.data.model.Homework
import com.example.data.model.NotificationItem
import com.example.data.model.SessionNote
import com.example.data.model.StudentHourBalance
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UiState
import com.example.data.model.UserAccount
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.addDaysToDateString
import com.example.data.model.detectDeviceTimeZone
import com.example.data.model.formatMinutesAsHours
import com.example.data.model.formatOfficialEmail
import com.example.data.model.formatSessionWindowInZone
import com.example.data.model.isAuthorizedAdminEmail
import com.example.data.model.isSlotWithinUserAvailability
import com.example.data.repository.AcademicRepository
import com.example.data.repository.OctaveRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

data class OtpUiState(
    val sent: Boolean = false,
    val verified: Boolean = false,
    val sending: Boolean = false,
    val verifying: Boolean = false,
    val cooldownSeconds: Int = 0,
    val message: String? = null,
    val error: String? = null
)

data class OctaveDashboardState(
    val accountState: UiState<UserAccount?> = UiState.Loading,
    val users: List<UserAccount> = emptyList(),
    val deletedAccounts: List<DeletedAccountRecord> = emptyList(),
    val hourBalances: List<StudentHourBalance> = emptyList(),
    val courses: List<Course> = emptyList(),
    val enrollments: List<Enrollment> = emptyList(),
    val assignments: List<TeacherStudentAssignment> = emptyList(),
    val availabilities: List<UserAvailability> = emptyList(),
    val sessions: List<ClassSession> = emptyList(),
    val homework: List<Homework> = emptyList(),
    val attendance: List<AttendanceRecord> = emptyList(),
    val sessionNotes: List<SessionNote> = emptyList(),
    val chatMessages: List<ChatMessage> = emptyList(),
    val helpRequests: List<HelpRequest> = emptyList(),
    val notifications: List<NotificationItem> = emptyList(),
    val announcements: List<Announcement> = emptyList(),
    val auditLogs: List<AuditLog> = emptyList(),
    val settings: ApplicationSettings = ApplicationSettings(),
    val otpState: OtpUiState = OtpUiState(),
    val recentlyCreatedStudent: UserAccount? = null,
    val isBusy: Boolean = false,
    val isOffline: Boolean = false,
    val snackbarMessage: String? = null,
    val errorBanner: String? = null
)

class OctaveViewModel(
    private val repository: OctaveRepository,
    private val academicRepository: AcademicRepository,
    private val integrationClient: GoogleAppsScriptClient,
    private val currentUserId: String,
    private val currentUserEmail: String,
    private val connectivityManager: ConnectivityManager? = null
) : ViewModel() {

    private val _state = MutableStateFlow(OctaveDashboardState())
    val state: StateFlow<OctaveDashboardState> = _state.asStateFlow()

    private var activeRole: UserRole? = null
    private val roleJobs = mutableListOf<Job>()
    private var cooldownJob: Job? = null

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            _state.update { it.copy(isOffline = false) }
        }
        override fun onLost(network: Network) {
            _state.update { it.copy(isOffline = !checkIsOnline()) }
        }
    }

    init {
        _state.update { it.copy(isOffline = !checkIsOnline()) }
        try {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
        } catch (_: Exception) { /* Ignore on restricted environments */ }

        startAccountBootstrapAndObservation()
    }

    private fun checkIsOnline(): Boolean {
        val cm = connectivityManager ?: return true
        val active = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(active) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun startAccountBootstrapAndObservation() {
        viewModelScope.launch {
            if (isAuthorizedAdminEmail(currentUserEmail)) {
                repository.bootstrapAdminIfAuthorized()
            } else {
                // Requirement 12: Link existing email account if pre-created, preventing duplicate accounts
                repository.linkExistingEmailAccountIfPresent()
            }
            launch {
                repository.observeSettings()
                    .catch { err ->
                        val root = unwrapFirestoreFlowError(err)
                        Log.w(TAG, "Settings observer warning: ${root.message}")
                    }
                    .collect { settings ->
                        _state.update { it.copy(settings = settings) }
                    }
            }
            repository.observeUserAccount(currentUserId)
                .catch { error ->
                    val root = unwrapFirestoreFlowError(error)
                    Log.w(TAG, "Account observation failed", root)
                    _state.update {
                        it.copy(accountState = UiState.Error(root.message ?: "Failed to load user profile"))
                    }
                }
                .collect { account ->
                    _state.update { it.copy(accountState = UiState.Success(account)) }
                    if (account != null && account.statusEnum == AccountStatus.ACTIVE) {
                        ensureRoleListeners(account.roleEnum)
                    } else {
                        clearRoleListeners()
                    }
                }
        }
    }

    private fun clearRoleListeners() {
        roleJobs.forEach { it.cancel() }
        roleJobs.clear()
        activeRole = null
    }

    private fun ensureRoleListeners(role: UserRole) {
        if (activeRole == role && roleJobs.isNotEmpty()) return
        clearRoleListeners()
        activeRole = role

        viewModelScope.launch {
            repository.updateUserPresence(online = true)
        }

        fun <T> launchStream(
            label: String,
            flow: kotlinx.coroutines.flow.Flow<T>,
            onEmit: (OctaveDashboardState, T) -> OctaveDashboardState
        ) {
            roleJobs += viewModelScope.launch {
                flow.catch { err ->
                    val root = unwrapFirestoreFlowError(err)
                    Log.w(TAG, "Stream $label error", root)
                    _state.update { it.copy(errorBanner = "Unable to sync $label: ${root.message}") }
                }.collect { value ->
                    _state.update { onEmit(it, value) }
                }
            }
        }

        if (role == UserRole.ADMIN) {
            launchStream("users", repository.observeAllUsers()) { s, list -> s.copy(users = list) }
            launchStream("deleted accounts", repository.observeDeletedAccounts()) { s, list -> s.copy(deletedAccounts = list) }
            launchStream("audit logs", repository.observeAuditLogs()) { s, list -> s.copy(auditLogs = list) }
        } else {
            // Requirement 14 & 16: Paired Teachers and Students can observe their paired counterparts' profiles
            launchStream("paired profiles", repository.observePairedUserProfiles(currentUserId)) { s, list ->
                val own = (s.accountState as? UiState.Success)?.data
                val combined = if (own != null) (list + own).distinctBy { it.uid } else list
                s.copy(users = combined)
            }
        }
        launchStream("hour balances", repository.observeStudentHourBalances(role, currentUserId)) { s, list -> s.copy(hourBalances = list) }
        launchStream("courses", repository.observeCourses(role, currentUserId)) { s, list -> s.copy(courses = list) }
        if (role == UserRole.ADMIN || role == UserRole.STUDENT) {
            launchStream("enrollments", repository.observeEnrollments(role, currentUserId)) { s, list -> s.copy(enrollments = list) }
        }
        launchStream("assignments", repository.observeAssignments(role, currentUserId)) { s, list -> s.copy(assignments = list) }
        launchStream("availability", repository.observeUserAvailabilities(role, currentUserId)) { s, list -> s.copy(availabilities = list) }
        launchStream("sessions", academicRepository.observeSessions(role, currentUserId)) { s, list -> s.copy(sessions = list) }
        launchStream("homework", academicRepository.observeHomework(role, currentUserId)) { s, list -> s.copy(homework = list) }
        launchStream("attendance", academicRepository.observeAttendance(role, currentUserId)) { s, list -> s.copy(attendance = list) }
        launchStream("session notes", academicRepository.observeSessionNotes(role, currentUserId)) { s, list -> s.copy(sessionNotes = list) }
        launchStream("chat", academicRepository.observeChatMessages(role, currentUserId)) { s, list -> s.copy(chatMessages = list) }
        launchStream("help desk", repository.observeHelpRequests(role, currentUserId)) { s, list -> s.copy(helpRequests = list) }
        launchStream("notifications", repository.observeNotifications(role, currentUserId)) { s, list -> s.copy(notifications = list) }
        launchStream("announcements", repository.observeAnnouncements(role, currentUserId)) { s, list -> s.copy(announcements = list) }
    }

    fun consumeSnackbar() = _state.update { it.copy(snackbarMessage = null) }
    fun dismissErrorBanner() = _state.update { it.copy(errorBanner = null) }
    fun clearRecentlyCreatedStudent() = _state.update { it.copy(recentlyCreatedStudent = null) }

    private fun showToast(msg: String) = _state.update { it.copy(snackbarMessage = msg) }
    private fun showError(msg: String) = _state.update { it.copy(errorBanner = msg) }

    /**
     * Requirement 4 & 5: Dispatches an official formatted email via the configured Apps Script Web App
     * ensuring every email has proper formatting and ends with:
     * Regards,
     * Admin
     * Octave Tutors
     */
    private suspend fun sendAcademyEmail(toEmail: String?, subject: String, body: String): Pair<String, String?> {
        val webhook = _state.value.settings.appsScriptWebhookUrl
        if (!integrationClient.isValidAppsScriptUrl(webhook) || toEmail.isNullOrBlank()) {
            return "NOT_CONFIGURED" to null
        }
        val formattedBody = if (body.contains("Regards,\nAdmin\nOctave Tutors")) {
            body
        } else {
            "${body.trim()}\n\nRegards,\nAdmin\nOctave Tutors"
        }
        val res = integrationClient.sendNotificationEmail(webhook, toEmail, subject, formattedBody)
        return res.fold(
            onSuccess = { "SENT" to null },
            onFailure = { "FAILED" to (it.localizedMessage ?: "Email send failed") }
        )
    }

    // ---------------------------------------------------------
    // Registration & Real Apps Script OTP Flow (Requirement 2, 10, 12, 15)
    // ---------------------------------------------------------
    fun sendRegistrationOtp(overrideEmail: String? = null) {
        val targetEmail = overrideEmail?.trim()?.ifBlank { currentUserEmail } ?: currentUserEmail
        val webhook = _state.value.settings.appsScriptWebhookUrl
        if (!integrationClient.isValidAppsScriptUrl(webhook)) {
            _state.update {
                it.copy(
                    otpState = it.otpState.copy(
                        error = "Email OTP service is not yet configured by the administrator."
                    )
                )
            }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(otpState = it.otpState.copy(sending = true, error = null)) }
            val result = integrationClient.sendOtp(webhook, targetEmail)
            if (result.ok) {
                _state.update {
                    it.copy(
                        otpState = it.otpState.copy(
                            sending = false,
                            sent = true,
                            cooldownSeconds = 60,
                            message = "6-digit OTP sent to $targetEmail (expires in 5 min)."
                        )
                    )
                }
                startOtpCooldown()
            } else {
                _state.update {
                    it.copy(otpState = it.otpState.copy(sending = false, error = result.error ?: "Failed to send OTP"))
                }
            }
        }
    }

    private fun startOtpCooldown() {
        cooldownJob?.cancel()
        cooldownJob = viewModelScope.launch {
            for (sec in 60 downTo 0) {
                _state.update { it.copy(otpState = it.otpState.copy(cooldownSeconds = sec)) }
                if (sec > 0) delay(1000L)
            }
        }
    }

    fun verifyRegistrationOtp(code: String, overrideEmail: String? = null) {
        val targetEmail = overrideEmail?.trim()?.ifBlank { currentUserEmail } ?: currentUserEmail
        val webhook = _state.value.settings.appsScriptWebhookUrl
        viewModelScope.launch {
            _state.update { it.copy(otpState = it.otpState.copy(verifying = true, error = null)) }
            val result = integrationClient.verifyOtp(webhook, targetEmail, code)
            if (result.ok && result.verified) {
                _state.update {
                    it.copy(
                        otpState = it.otpState.copy(
                            verifying = false,
                            verified = true,
                            message = "Email verified via 6-digit OTP."
                        )
                    )
                }
                // If user already has an account whose OTP was reset by Admin, mark emailOtpVerified = true
                val currentAcc = (_state.value.accountState as? UiState.Success)?.data
                if (currentAcc != null && !currentAcc.emailOtpVerified) {
                    repository.updateOwnProfile(
                        fullName = currentAcc.fullName,
                        parentEmail = currentAcc.parentEmail,
                        courseInterest = currentAcc.courseInterest,
                        subjectExpertise = currentAcc.subjectExpertise,
                        bio = currentAcc.bio,
                        preferredTimeZone = currentAcc.preferredTimeZone,
                        emailOtpVerified = true
                    )
                }
            } else {
                _state.update {
                    it.copy(otpState = it.otpState.copy(verifying = false, error = result.error ?: "Invalid OTP"))
                }
            }
        }
    }

    fun submitRegistration(
        role: UserRole,
        fullName: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        phoneNumber: String? = null,
        address: String? = null,
        city: String? = null,
        sharePhoneWithStudents: Boolean = false,
        preferredTimeZone: String = detectDeviceTimeZone(),
        photoBase64: String? = null
    ) {
        val webhookConfigured = integrationClient.isValidAppsScriptUrl(_state.value.settings.appsScriptWebhookUrl)
        val otpVerified = _state.value.otpState.verified
        if (webhookConfigured && !otpVerified) {
            showError("Please complete the 6-digit email OTP verification before submitting.")
            return
        }
        val resolvedTz = preferredTimeZone.ifBlank { detectDeviceTimeZone() }
        runMutation("Registration submitted for administrator approval.") {
            val emailBody = formatOfficialEmail(
                recipientName = "Octave Administrator",
                introParagraph = "A new ${role.name.lowercase()} registration has been submitted on Octave Tutors.",
                details = listOf(
                    "Full Name" to fullName.trim(),
                    "Email" to currentUserEmail,
                    "Role" to role.name,
                    "Detected Time Zone" to resolvedTz,
                    "Phone Number" to phoneNumber.orEmpty(),
                    "City" to city.orEmpty(),
                    "Address" to address.orEmpty(),
                    "Course Interest" to courseInterest.orEmpty(),
                    "Subject Expertise" to subjectExpertise.orEmpty()
                ),
                closingParagraph = "Please open the Octave Tutors Admin Directory to review and approve this application."
            )
            val (emailStatus, emailErr) = sendAcademyEmail(
                toEmail = AUTHORIZED_ADMIN_EMAIL,
                subject = "Octave Tutors — New ${role.name.lowercase().replaceFirstChar { it.uppercase() }} Registration",
                body = emailBody
            )
            repository.submitRegistration(
                role = role,
                fullName = fullName,
                parentEmail = parentEmail,
                courseInterest = courseInterest,
                subjectExpertise = subjectExpertise,
                bio = bio,
                phoneNumber = phoneNumber,
                address = address,
                city = city,
                sharePhoneWithStudents = sharePhoneWithStudents,
                preferredTimeZone = resolvedTz,
                photoBase64 = photoBase64,
                emailOtpVerified = otpVerified,
                adminEmailStatus = emailStatus,
                adminEmailError = emailErr
            )
        }
    }

    fun updateProfile(
        fullName: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        preferredTimeZone: String,
        phoneNumber: String? = null,
        address: String? = null,
        city: String? = null,
        sharePhoneWithStudents: Boolean? = null,
        photoBase64: String? = null
    ) = runMutation("Profile updated.") {
        repository.updateOwnProfile(
            fullName = fullName,
            parentEmail = parentEmail,
            courseInterest = courseInterest,
            subjectExpertise = subjectExpertise,
            bio = bio,
            phoneNumber = phoneNumber,
            address = address,
            city = city,
            sharePhoneWithStudents = sharePhoneWithStudents,
            photoBase64 = photoBase64,
            preferredTimeZone = preferredTimeZone
        )
    }

    /**
     * Requirement 14: Admin can edit Teacher or Student profile;
     * Teacher can edit paired Student profile if Admin granted `canEditStudentProfiles`.
     */
    fun adminOrTeacherUpdateUserProfile(
        targetUid: String,
        fullName: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        phoneNumber: String?,
        address: String?,
        city: String?,
        sharePhoneWithStudents: Boolean?,
        preferredTimeZone: String
    ) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        if (currentAcc.roleEnum == UserRole.TEACHER && !currentAcc.canEditStudentProfiles) {
            showError("Administrator has not enabled student profile editing for your account.")
            return
        }
        runMutation("Updated profile for $fullName.") {
            repository.adminOrTeacherUpdateUserProfile(
                targetUid = targetUid,
                actorRole = currentAcc.roleEnum,
                fullName = fullName,
                parentEmail = parentEmail,
                courseInterest = courseInterest,
                subjectExpertise = subjectExpertise,
                bio = bio,
                phoneNumber = phoneNumber,
                address = address,
                city = city,
                sharePhoneWithStudents = sharePhoneWithStudents,
                preferredTimeZone = preferredTimeZone
            )
        }
    }

    // ---------------------------------------------------------
    // Admin Actions: Users, Complete Deletion, Role Conversion, Features, Ratings, Password Reset, Hours
    // ---------------------------------------------------------
    fun adminCreateUser(
        role: UserRole,
        fullName: String,
        email: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        canScheduleSessions: Boolean,
        phoneNumber: String? = null,
        address: String? = null,
        city: String? = null,
        preferredTimeZone: String = detectDeviceTimeZone()
    ) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                val existingEmails = _state.value.users.map { it.email.trim().lowercase() }.toSet()
                val res = repository.adminCreateUser(
                    role = role,
                    fullName = fullName,
                    email = email,
                    parentEmail = parentEmail,
                    courseInterest = courseInterest,
                    subjectExpertise = subjectExpertise,
                    bio = bio,
                    phoneNumber = phoneNumber,
                    address = address,
                    city = city,
                    preferredTimeZone = preferredTimeZone,
                    canScheduleSessions = canScheduleSessions,
                    existingEmails = existingEmails
                )
                res.onSuccess { createdUser ->
                    sendAcademyEmail(
                        toEmail = createdUser.email,
                        subject = "Welcome to Octave Tutors",
                        body = formatOfficialEmail(
                            recipientName = createdUser.fullName,
                            introParagraph = "Your ${role.name.lowercase()} account on Octave Tutors has been created and activated by the Administrator.",
                            details = listOf(
                                "Account Email" to createdUser.email,
                                "Role" to role.name,
                                "Time Zone" to createdUser.preferredTimeZone
                            ),
                            closingParagraph = "Sign in to the Octave Tutors mobile portal using ${createdUser.email} to get started."
                        )
                    )
                    if (role == UserRole.STUDENT) {
                        _state.update { it.copy(recentlyCreatedStudent = createdUser) }
                    }
                    showToast("${role.name.lowercase().replaceFirstChar { it.uppercase() }} account created for ${createdUser.fullName}.")
                }.onFailure {
                    showError(it.localizedMessage ?: "Unable to create user.")
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun adminUpdateUserStatus(user: UserAccount, newStatus: String) =
        runMutation("Updated ${user.fullName} to ${newStatus.replace("_", " ")}.") {
            val (emailStatus, emailErr) = sendAcademyEmail(
                toEmail = user.email,
                subject = "Octave Tutors — Account ${newStatus.replace("_", " ")}",
                body = formatOfficialEmail(
                    recipientName = user.fullName,
                    introParagraph = "Your Octave Tutors ${user.role.lowercase()} account status has been updated by the Administrator.",
                    details = listOf(
                        "Account" to user.email,
                        "Role" to user.role,
                        "New Status" to newStatus.replace("_", " ")
                    )
                )
            )
            repository.adminUpdateUserStatus(user.uid, user.fullName, newStatus, emailStatus, emailErr)
        }

    /**
     * Requirement 6: Complete deletion from active database + archived in /deleted_accounts
     * so Admin can view deleted account details and the user can register again.
     */
    fun adminDeleteUserAccountCompletely(user: UserAccount, reason: String) =
        runMutation("Deleted ${user.fullName} completely from active database (archived in Deleted Accounts).") {
            sendAcademyEmail(
                toEmail = user.email,
                subject = "Octave Tutors — Account Removed",
                body = formatOfficialEmail(
                    recipientName = user.fullName,
                    introParagraph = "Your Octave Tutors account (${user.email}) has been removed from the active portal by the Administrator.",
                    details = listOf(
                        "Account Email" to user.email,
                        "Reason" to reason.ifBlank { "Administrative removal" }
                    ),
                    closingParagraph = "If you wish to rejoin Octave Tutors in the future, you may register again using your email address."
                )
            )
            repository.adminDeleteUserAccountCompletely(user, reason)
        }

    /**
     * Requirement 9: Admin can convert Student account to Teacher and vice-versa.
     */
    fun adminConvertUserRole(user: UserAccount) {
        val targetRole = if (user.roleEnum == UserRole.STUDENT) UserRole.TEACHER else UserRole.STUDENT
        runMutation("Converted ${user.fullName} from ${user.role} to ${targetRole.name}.") {
            sendAcademyEmail(
                toEmail = user.email,
                subject = "Octave Tutors — Account Role Converted to ${targetRole.name}",
                body = formatOfficialEmail(
                    recipientName = user.fullName,
                    introParagraph = "Your Octave Tutors account role has been converted by the Administrator.",
                    details = listOf(
                        "Previous Role" to user.role,
                        "New Role" to targetRole.name,
                        "Email" to user.email
                    )
                )
            )
            repository.adminConvertUserRole(user, targetRole)
        }
    }

    /**
     * Requirement 14 & 19: Admin can manage app features for other users (Teacher & Student).
     */
    fun adminManageUserFeatures(
        user: UserAccount,
        canScheduleSessions: Boolean,
        canEditStudentProfiles: Boolean,
        canUseChat: Boolean,
        canUploadHomework: Boolean,
        canRequestSessions: Boolean
    ) = runMutation("Updated feature permissions for ${user.fullName}.") {
        repository.adminManageUserFeatures(
            targetUid = user.uid,
            targetName = user.fullName,
            canScheduleSessions = canScheduleSessions,
            canEditStudentProfiles = canEditStudentProfiles,
            canUseChat = canUseChat,
            canUploadHomework = canUploadHomework,
            canRequestSessions = canRequestSessions
        )
    }

    /**
     * Requirement 13: Only Admin can manipulate/override Teacher ratings out of 5.0.
     */
    fun adminOverrideTeacherRating(teacher: UserAccount, ratingOutOf5: Double) =
        runMutation("Updated ${teacher.fullName}'s rating to ${String.format(Locale.US, "%.1f", ratingOutOf5)} / 5.0.") {
            repository.adminOverrideTeacherRating(teacher.uid, teacher.fullName, ratingOutOf5)
        }

    /**
     * Requirement 21: Admin can reset password / authentication verification for other users.
     */
    fun adminResetUserPasswordAndOtp(user: UserAccount) =
        runMutation("Sent password & security verification reset to ${user.email}.") {
            val webhook = _state.value.settings.appsScriptWebhookUrl
            if (integrationClient.isValidAppsScriptUrl(webhook)) {
                runCatching { integrationClient.sendOtp(webhook, user.email) }
            }
            val (emailStatus, _) = sendAcademyEmail(
                toEmail = user.email,
                subject = "Octave Tutors — Password & Security Verification Reset",
                body = formatOfficialEmail(
                    recipientName = user.fullName,
                    introParagraph = "The Octave Tutors Administrator has initiated a password and security verification reset for your account.",
                    details = listOf(
                        "Account Email" to user.email,
                        "Role" to user.role,
                        "Action Required" to "Verify your 6-digit email OTP code on your next login or update your Google account password at https://myaccount.google.com/security"
                    ),
                    closingParagraph = "A fresh verification code has been dispatched to your email."
                )
            )
            repository.adminResetUserPasswordAndOtp(user, emailStatus)
        }

    fun adminToggleTeacherScheduling(teacher: UserAccount, enabled: Boolean) =
        runMutation("Scheduling ${if (enabled) "enabled" else "restricted"} for ${teacher.fullName}.") {
            repository.adminToggleTeacherScheduling(teacher.uid, teacher.fullName, enabled)
        }

    /**
     * Requirement 7: Admin has option to credit (+) or remove (-) hours in student account.
     */
    fun adminCreditStudentHours(student: UserAccount, hoursDelta: Double) {
        val deltaMinutes = (hoursDelta * 60.0).toLong()
        if (deltaMinutes == 0L) {
            showError("Enter a non-zero number of hours to credit or remove.")
            return
        }
        val pairedTeacherIds = _state.value.assignments
            .filter { it.studentId == student.uid && it.status == "ACTIVE" }
            .map { it.teacherId }
            .distinct()
        val isCredit = deltaMinutes > 0L
        val absFormatted = formatMinutesAsHours(kotlin.math.abs(deltaMinutes))
        val msg = if (isCredit) "Credited $absFormatted to ${student.fullName}." else "Removed $absFormatted from ${student.fullName}."
        runMutation(msg) {
            val (emailStatus, emailErr) = sendAcademyEmail(
                toEmail = student.email,
                subject = if (isCredit) "Octave Tutors — Study Hours Credited" else "Octave Tutors — Study Hours Adjusted",
                body = formatOfficialEmail(
                    recipientName = student.fullName,
                    introParagraph = if (isCredit) {
                        "The Administrator has credited study hours to your Octave Tutors account."
                    } else {
                        "The Administrator has deducted study hours from your Octave Tutors account."
                    },
                    details = listOf(
                        "Student" to student.fullName,
                        "Adjustment" to "${if (isCredit) "+" else "-"}$absFormatted"
                    )
                )
            )
            repository.adminCreditStudentHours(
                studentId = student.uid,
                studentName = student.fullName,
                addMinutes = deltaMinutes,
                pairedTeacherIds = pairedTeacherIds,
                emailStatus = emailStatus,
                emailError = emailErr
            )
        }
    }

    fun createCourse(name: String, description: String, subject: String, durationWeeks: Long) =
        runMutation("Course '$name' created.") {
            repository.createCourse(name, description, subject, durationWeeks).map { Unit }
        }

    fun updateCourseStatus(course: Course, newStatus: String) =
        runMutation("Course '${course.name}' marked $newStatus.") {
            repository.updateCourseStatus(course.id, course.name, newStatus)
        }

    fun enrollStudent(student: UserAccount, course: Course) =
        runMutation("Enrolled ${student.fullName} in ${course.name}.") {
            val (emailStatus, emailErr) = sendAcademyEmail(
                toEmail = student.email,
                subject = "Octave Tutors — Course Enrollment Confirmed",
                body = formatOfficialEmail(
                    recipientName = student.fullName,
                    introParagraph = "You have been enrolled in a new course on Octave Tutors.",
                    details = listOf(
                        "Course" to course.name,
                        "Subject" to course.subject,
                        "Duration" to "${course.durationWeeks} weeks"
                    )
                )
            )
            repository.enrollStudentInCourse(student.uid, student.fullName, course.id, course.name, emailStatus, emailErr).map { Unit }
        }

    fun assignTeacherToStudent(teacher: UserAccount, student: UserAccount, course: Course) =
        runMutation("Paired ${teacher.fullName} with ${student.fullName} for ${course.name}.") {
            val (tEmailStatus, _) = sendAcademyEmail(
                toEmail = teacher.email,
                subject = "Octave Tutors — New Student Assigned",
                body = formatOfficialEmail(
                    recipientName = teacher.fullName,
                    introParagraph = "A new student has been paired with you on Octave Tutors.",
                    details = listOf(
                        "Student" to student.fullName,
                        "Course" to course.name,
                        "Student Time Zone" to student.preferredTimeZone
                    ),
                    closingParagraph = "You can now view their profile, remaining hours, availability, schedule classes, and chat in the portal."
                )
            )
            val (sEmailStatus, _) = sendAcademyEmail(
                toEmail = student.email,
                subject = "Octave Tutors — Tutor Assigned",
                body = formatOfficialEmail(
                    recipientName = student.fullName,
                    introParagraph = "A tutor has been assigned to you on Octave Tutors.",
                    details = listOf(
                        "Teacher" to teacher.fullName,
                        "Course" to course.name,
                        "Teacher Time Zone" to teacher.preferredTimeZone,
                        "Teacher Rating" to teacher.formattedRatingOutOf5
                    ),
                    closingParagraph = "You can view your teacher's profile, request sessions, and chat inside Octave Tutors."
                )
            )
            repository.createAssignment(
                teacherId = teacher.uid,
                teacherName = teacher.fullName,
                studentId = student.uid,
                studentName = student.fullName,
                courseId = course.id,
                courseName = course.name,
                teacherEmailStatus = tEmailStatus,
                studentEmailStatus = sEmailStatus
            ).map { Unit }
        }

    fun updateAssignmentStatus(assignmentId: String, newStatus: String) =
        runMutation("Assignment updated to $newStatus.") {
            repository.updateAssignmentStatus(assignmentId, newStatus)
        }

    fun saveUserAvailability(availability: UserAvailability, isAdminSave: Boolean) {
        val pairedUids = _state.value.assignments
            .filter { it.status == "ACTIVE" }
            .mapNotNull {
                when {
                    availability.userRole == "TEACHER" && it.teacherId == availability.userId -> it.studentId
                    availability.userRole == "STUDENT" && it.studentId == availability.userId -> it.teacherId
                    else -> null
                }
            }
            .distinct()
        runMutation(if (isAdminSave) "Availability saved for ${availability.userName}." else "Availability change request sent to Admin.") {
            if (!isAdminSave) {
                sendAcademyEmail(
                    toEmail = AUTHORIZED_ADMIN_EMAIL,
                    subject = "Octave Tutors — Availability Update Request",
                    body = formatOfficialEmail(
                        recipientName = "Octave Administrator",
                        introParagraph = "${availability.userName} (${availability.userRole}) submitted an availability update request.",
                        details = listOf(
                            "User" to availability.userName,
                            "Role" to availability.userRole,
                            "Time Zone" to availability.timeZone,
                            "Requested Note" to (availability.pendingChangeNote ?: "See portal")
                        )
                    )
                )
            }
            repository.saveUserAvailability(availability, isAdminSave, pairedUids)
        }
    }

    // ---------------------------------------------------------
    // Multi-Timezone, Weekly & Availability-Aware Class Scheduling (Req 1, 3, 4, 5, 8, 18)
    // ---------------------------------------------------------
    fun scheduleSession(
        title: String,
        studentId: String,
        studentName: String,
        teacherId: String,
        teacherName: String,
        courseId: String,
        courseName: String,
        sessionDate: String,
        startTime: String,
        endTime: String,
        timeZone: String,
        topic: String,
        overrideAvailability: Boolean,
        repeatWeeks: Int = 1
    ) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        val actorRole = currentAcc.roleEnum
        val safeWeeks = repeatWeeks.coerceIn(1, 12)

        if (actorRole == UserRole.TEACHER) {
            if (!_state.value.settings.teacherSchedulingEnabled || !currentAcc.canScheduleSessions) {
                showError("Session scheduling is restricted by the administrator.")
                return
            }
            val assigned = _state.value.assignments.any {
                it.teacherId == currentUserId && it.studentId == studentId && it.status == "ACTIVE"
            }
            if (!assigned) {
                showError("Teachers can only schedule sessions for their assigned students.")
                return
            }
        }

        // Build all weekly intervals first
        val weeklyIntervals = mutableListOf< Pair<String, ParsedInterval> >()
        for (weekIndex in 0 until safeWeeks) {
            val dateForWeek = addDaysToDateString(sessionDate, weekIndex * 7, timeZone)
            val parsed = parseSessionInterval(dateForWeek, startTime, endTime, timeZone)
            if (parsed == null) {
                showError("Invalid date/time format on $dateForWeek. Use YYYY-MM-DD and HH:mm with end time after start time.")
                return
            }
            weeklyIntervals += dateForWeek to parsed
        }

        val singleDurationMin = ((weeklyIntervals.first().second.endMs - weeklyIntervals.first().second.startMs) / 60000L).coerceAtLeast(1L)
        val totalRequiredMin = singleDurationMin * safeWeeks

        // Requirement 8: Only allowed number of hours may be scheduled across all weekly sessions
        val hourErr = validateStudentHours(studentId, studentName, totalRequiredMin)
        if (hourErr != null) {
            showError(hourErr)
            return
        }

        // Validate conflicts and check availability across all weeks
        val teacherAvail = _state.value.availabilities.firstOrNull { it.userId == teacherId }
        val studentAvail = _state.value.availabilities.firstOrNull { it.userId == studentId }
        var anyOutOfAvailability = false

        for ((weekDate, interval) in weeklyIntervals) {
            val conflictErr = validateConflicts(teacherId, teacherName, studentId, studentName, interval.startMs, interval.endMs)
            if (conflictErr != null) {
                showError("$weekDate: $conflictErr")
                return
            }
            val teacherOk = isSlotWithinUserAvailability(teacherAvail, interval.startMs, interval.endMs)
            val studentOk = isSlotWithinUserAvailability(studentAvail, interval.startMs, interval.endMs)
            if (!teacherOk || !studentOk) {
                anyOutOfAvailability = true
                if (!overrideAvailability) {
                    val who = when {
                        !teacherOk && !studentOk -> "both $teacherName and $studentName"
                        !teacherOk -> "Teacher $teacherName"
                        else -> "Student $studentName"
                    }
                    showError("Slot on $weekDate ($startTime–$endTime $timeZone) is outside availability for $who. Enable 'Override Availability' (requires confirmation from both Teacher & Student) or pick an available time.")
                    return
                }
            }
        }

        // Requirement 3 & 18: Determine initial approval flags & status
        // - Teacher sessions always require Admin approval (Req 3).
        // - If out of availability (`anyOutOfAvailability`), it must be confirmed by BOTH Teacher and Student (and Admin) (Req 18).
        val teacherApproved: Boolean
        val studentApproved: Boolean
        val adminApproved: Boolean
        val initialStatus: String

        when {
            anyOutOfAvailability -> {
                initialStatus = "PENDING_CONFIRMATION"
                when (actorRole) {
                    UserRole.TEACHER -> {
                        teacherApproved = true
                        studentApproved = false // Student must confirm Teacher's override!
                        adminApproved = false   // Admin must also approve Teacher session!
                    }
                    UserRole.ADMIN -> {
                        adminApproved = true
                        teacherApproved = false // Both Teacher & Student must confirm out-of-availability override!
                        studentApproved = false
                    }
                    UserRole.STUDENT -> {
                        studentApproved = true
                        teacherApproved = false
                        adminApproved = false
                    }
                }
            }
            actorRole == UserRole.TEACHER -> {
                // Requirement 3: Teacher session requires approval of Admin
                teacherApproved = true
                studentApproved = true
                adminApproved = false
                initialStatus = "PENDING_CONFIRMATION"
            }
            else -> {
                // Admin scheduling within availability -> immediately SCHEDULED
                teacherApproved = true
                studentApproved = true
                adminApproved = true
                initialStatus = "SCHEDULED"
            }
        }

        val recurrenceGroupId = if (safeWeeks > 1) "rec_${UUID.randomUUID().toString().replace("-", "").take(10)}" else null

        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                val settings = _state.value.settings
                val webhook = settings.appsScriptWebhookUrl
                val calendarConfigured = integrationClient.isValidAppsScriptUrl(webhook)
                val studentUser = _state.value.users.firstOrNull { it.uid == studentId }
                val teacherUser = _state.value.users.firstOrNull { it.uid == teacherId }
                val studentEmail = studentUser?.email
                val teacherEmail = teacherUser?.email
                val teacherTz = teacherUser?.preferredTimeZone ?: teacherAvail?.timeZone ?: timeZone
                val studentTz = studentUser?.preferredTimeZone ?: studentAvail?.timeZone ?: timeZone

                var createdCount = 0
                var lastMeetUrl: String? = null

                for ((index, pair) in weeklyIntervals.withIndex()) {
                    val (weekDate, interval) = pair
                    val weekTitle = if (safeWeeks > 1) "$title (Week ${index + 1}/$safeWeeks)" else title
                    val initialMeetStatus = if (initialStatus == "SCHEDULED" && calendarConfigured) "PENDING" else "NOT_CONFIGURED"

                    val createResult = academicRepository.createSession(
                        title = weekTitle,
                        studentId = studentId,
                        studentName = studentName,
                        teacherId = teacherId,
                        teacherName = teacherName,
                        courseId = courseId,
                        courseName = courseName,
                        sessionDate = weekDate,
                        startTime = startTime,
                        endTime = endTime,
                        startEpochMillis = interval.startMs,
                        endEpochMillis = interval.endMs,
                        timeZone = timeZone,
                        topic = topic,
                        createdByRole = actorRole,
                        status = initialStatus,
                        teacherApproved = teacherApproved,
                        adminApproved = adminApproved,
                        studentApproved = studentApproved,
                        isOutOfAvailability = anyOutOfAvailability,
                        statusRemarks = if (anyOutOfAvailability) "Scheduled outside regular availability — confirmation required." else null,
                        recurrenceGroupId = recurrenceGroupId,
                        meetStatus = initialMeetStatus,
                        sendNotifications = (index == 0)
                    )

                    val sessionId = createResult.getOrElse {
                        showError(it.localizedMessage ?: "Failed to schedule session")
                        return@launch
                    }
                    createdCount++

                    // Debit student's scheduled minutes when immediately SCHEDULED
                    if (initialStatus == "SCHEDULED") {
                        repository.adjustStudentScheduledMinutes(studentId, singleDurationMin)
                    }

                    // Requirement 4: Generate Google Meet link FIRST so the email shares the Meet link & full details!
                    var sessionMeetUrl: String? = null
                    if (initialStatus == "SCHEDULED" && calendarConfigured) {
                        val attendeeEmails = listOfNotNull(teacherEmail, studentEmail)
                        val meetRes = integrationClient.createMeetSession(
                            webhookUrl = webhook,
                            sessionId = sessionId,
                            title = weekTitle,
                            courseName = courseName,
                            topic = topic,
                            startIso = interval.startIso,
                            endIso = interval.endIso,
                            timeZone = timeZone,
                            attendeeEmails = attendeeEmails,
                            calendarId = settings.googleCalendarId
                        )
                        sessionMeetUrl = meetRes.meetUrl
                        lastMeetUrl = sessionMeetUrl
                        academicRepository.updateSessionMeetData(
                            sessionId = sessionId,
                            meetUrl = meetRes.meetUrl,
                            calendarEventId = meetRes.calendarEventId,
                            meetStatus = meetRes.conferenceStatus,
                            meetError = meetRes.error
                        )
                    }

                    // Send detailed class email for the first session (or summary for weekly series)
                    if (index == 0) {
                        sendClassDetailsEmails(
                            title = if (safeWeeks > 1) "$title ($safeWeeks weekly sessions)" else title,
                            courseName = courseName,
                            topic = topic,
                            teacherName = teacherName,
                            teacherEmail = teacherEmail,
                            teacherTz = teacherTz,
                            studentName = studentName,
                            studentEmail = studentEmail,
                            studentTz = studentTz,
                            startMs = interval.startMs,
                            endMs = interval.endMs,
                            meetUrl = sessionMeetUrl,
                            status = initialStatus,
                            isOutOfAvailability = anyOutOfAvailability,
                            repeatWeeks = safeWeeks
                        )
                    }
                }

                val summaryToast = when {
                    anyOutOfAvailability ->
                        "Proposed $createdCount session(s) outside regular availability — awaiting Teacher, Student & Admin confirmation."
                    initialStatus == "PENDING_CONFIRMATION" ->
                        "Submitted $createdCount session(s) — awaiting Admin approval."
                    !lastMeetUrl.isNullOrBlank() ->
                        "Scheduled $createdCount session(s) with Google Meet link shared via email!"
                    else ->
                        "Scheduled $createdCount session(s) (${formatMinutesAsHours(totalRequiredMin)} allocated)."
                }
                showToast(summaryToast)
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    /**
     * Requirement 4 & 5: Sends richly formatted class emails to BOTH Teacher and Student
     * including Topic, Teacher, Student, Time in both Teacher & Student time zones,
     * Google Meet joining link, and the `Regards,\nAdmin\nOctave Tutors` signature.
     */
    private suspend fun sendClassDetailsEmails(
        title: String,
        courseName: String,
        topic: String,
        teacherName: String,
        teacherEmail: String?,
        teacherTz: String,
        studentName: String,
        studentEmail: String?,
        studentTz: String,
        startMs: Long,
        endMs: Long,
        meetUrl: String?,
        status: String,
        isOutOfAvailability: Boolean,
        repeatWeeks: Int = 1
    ) {
        val teacherTimeStr = formatSessionWindowInZone(startMs, endMs, teacherTz)
        val studentTimeStr = formatSessionWindowInZone(startMs, endMs, studentTz)
        val meetLinkDisplay = meetUrl?.takeIf { it.isNotBlank() }
            ?: if (status == "SCHEDULED") "Generating Google Meet link (available on your Session Card in Octave Tutors)"
            else "Will be generated automatically once confirmed"

        val commonDetails = buildList {
            add("Class Title" to title)
            add("Course" to courseName)
            add("Topic" to topic.ifBlank { "General Curriculum Session" })
            add("Teacher" to teacherName)
            add("Student" to studentName)
            add("Time (Teacher TZ)" to teacherTimeStr)
            add("Time (Student TZ)" to studentTimeStr)
            if (repeatWeeks > 1) {
                add("Recurrence" to "Weekly for $repeatWeeks weeks")
            }
            add("Session Status" to status.replace("_", " "))
            add("Google Meet Joining Link" to meetLinkDisplay)
        }

        val intro = when {
            isOutOfAvailability ->
                "A class session has been scheduled outside regular availability and requires confirmation in the Octave Tutors portal."
            status == "PENDING_CONFIRMATION" ->
                "A class session has been proposed and is awaiting confirmation."
            else ->
                "Your live online class session has been scheduled on Octave Tutors. Please find all session details and your Google Meet joining link below:"
        }

        if (!studentEmail.isNullOrBlank()) {
            sendAcademyEmail(
                toEmail = studentEmail,
                subject = "Octave Tutors — Class ${if (status == "SCHEDULED") "Scheduled" else "Confirmation Needed"}: $title",
                body = formatOfficialEmail(
                    recipientName = studentName,
                    introParagraph = intro,
                    details = commonDetails,
                    closingParagraph = "Please join using the Google Meet link 5 minutes before class starts."
                )
            )
        }
        if (!teacherEmail.isNullOrBlank()) {
            sendAcademyEmail(
                toEmail = teacherEmail,
                subject = "Octave Tutors — Class ${if (status == "SCHEDULED") "Scheduled" else "Confirmation Needed"}: $title",
                body = formatOfficialEmail(
                    recipientName = teacherName,
                    introParagraph = intro,
                    details = commonDetails,
                    closingParagraph = "Please join using the Google Meet link and record attendance & session notes after completion."
                )
            )
        }
        if (status == "PENDING_CONFIRMATION") {
            sendAcademyEmail(
                toEmail = AUTHORIZED_ADMIN_EMAIL,
                subject = "Octave Tutors — Session Requires Admin Approval: $title",
                body = formatOfficialEmail(
                    recipientName = "Octave Administrator",
                    introParagraph = "A session requires approval in the Octave Tutors portal.",
                    details = commonDetails
                )
            )
        }
    }

    /**
     * Requirement 17: Student can request a session from their paired teacher.
     */
    fun requestSessionAsStudent(
        assignment: TeacherStudentAssignment,
        title: String,
        topic: String,
        sessionDate: String,
        startTime: String,
        endTime: String,
        timeZone: String
    ) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        if (!currentAcc.canRequestSessions) {
            showError("Session requests are currently disabled for your account by the Administrator.")
            return
        }
        val parsedTimes = parseSessionInterval(sessionDate, startTime, endTime, timeZone)
        if (parsedTimes == null) {
            showError("Invalid date/time format. Use YYYY-MM-DD and HH:mm with end time after start time.")
            return
        }
        val (startMs, endMs, _, _) = parsedTimes
        val durationMin = ((endMs - startMs) / 60000L).coerceAtLeast(1L)

        val hourErr = validateStudentHours(assignment.studentId, assignment.studentName, durationMin)
        if (hourErr != null) {
            showError(hourErr)
            return
        }

        val conflictErr = validateConflicts(
            assignment.teacherId, assignment.teacherName,
            assignment.studentId, assignment.studentName, startMs, endMs
        )
        if (conflictErr != null) {
            showError(conflictErr)
            return
        }

        val teacherAvail = _state.value.availabilities.firstOrNull { it.userId == assignment.teacherId }
        val studentAvail = _state.value.availabilities.firstOrNull { it.userId == assignment.studentId }
        val outOfAvail = !isSlotWithinUserAvailability(teacherAvail, startMs, endMs) ||
                !isSlotWithinUserAvailability(studentAvail, startMs, endMs)

        runMutation("Session request submitted! Awaiting Teacher & Admin approval.") {
            val (adminMailSt, _) = sendAcademyEmail(
                toEmail = AUTHORIZED_ADMIN_EMAIL,
                subject = "Octave Tutors — Student Session Request: $title",
                body = formatOfficialEmail(
                    recipientName = "Octave Administrator",
                    introParagraph = "${assignment.studentName} requested a class session with ${assignment.teacherName}.",
                    details = listOf(
                        "Title" to title,
                        "Course" to assignment.courseName,
                        "Topic" to topic,
                        "Teacher" to assignment.teacherName,
                        "Student" to assignment.studentName,
                        "When" to "$sessionDate $startTime–$endTime ($timeZone)"
                    ),
                    closingParagraph = "Both Teacher and Admin approval are required to confirm."
                )
            )
            academicRepository.createSession(
                title = title,
                studentId = assignment.studentId,
                studentName = assignment.studentName,
                teacherId = assignment.teacherId,
                teacherName = assignment.teacherName,
                courseId = assignment.courseId,
                courseName = assignment.courseName,
                sessionDate = sessionDate,
                startTime = startTime,
                endTime = endTime,
                startEpochMillis = startMs,
                endEpochMillis = endMs,
                timeZone = timeZone,
                topic = topic,
                createdByRole = UserRole.STUDENT,
                status = "PENDING_CONFIRMATION",
                teacherApproved = false,
                adminApproved = false,
                studentApproved = true,
                isOutOfAvailability = outOfAvail,
                meetStatus = "NOT_CONFIGURED",
                adminEmailStatus = adminMailSt
            ).map { Unit }
        }
    }

    /**
     * Requirement 3, 17, 18: Approve/Confirm a pending session (by Admin, Teacher, or Student when out-of-availability).
     * When all required parties have approved, generate the Google Meet link FIRST and send the full class details email.
     */
    fun approveSessionRequest(session: ClassSession) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        val actorRole = currentAcc.roleEnum

        val newAdminApproved = if (actorRole == UserRole.ADMIN) true else session.adminApproved
        val newTeacherApproved = if (actorRole == UserRole.TEACHER) true else session.teacherApproved
        val newStudentApproved = if (actorRole == UserRole.STUDENT) true else session.studentApproved

        val willBeFullyApproved = newAdminApproved && newTeacherApproved && newStudentApproved

        if (willBeFullyApproved) {
            val durationMin = session.durationMinutes.coerceAtLeast(1L)
            val hourErr = validateStudentHours(session.studentId, session.studentName, durationMin)
            if (hourErr != null) {
                showError(hourErr)
                return
            }
        }

        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                val studentUser = _state.value.users.firstOrNull { it.uid == session.studentId }
                val teacherUser = _state.value.users.firstOrNull { it.uid == session.teacherId }
                val studentEmail = studentUser?.email
                val teacherEmail = teacherUser?.email
                val teacherTz = teacherUser?.preferredTimeZone ?: session.timeZone
                val studentTz = studentUser?.preferredTimeZone ?: session.timeZone

                academicRepository.approveSessionRequest(
                    session = session,
                    approverRole = actorRole,
                    promoteToScheduled = willBeFullyApproved,
                    emailStatus = "SENT"
                ).onSuccess {
                    if (willBeFullyApproved) {
                        repository.adjustStudentScheduledMinutes(session.studentId, session.durationMinutes.coerceAtLeast(1L))
                        var generatedMeetUrl = session.meetUrl
                        val settings = _state.value.settings
                        if (integrationClient.isValidAppsScriptUrl(settings.appsScriptWebhookUrl)) {
                            val parsed = parseSessionInterval(session.sessionDate, session.startTime, session.endTime, session.timeZone)
                            if (parsed != null) {
                                val meetRes = integrationClient.createMeetSession(
                                    webhookUrl = settings.appsScriptWebhookUrl,
                                    sessionId = session.id,
                                    title = session.title,
                                    courseName = session.courseName,
                                    topic = session.topic,
                                    startIso = parsed.startIso,
                                    endIso = parsed.endIso,
                                    timeZone = session.timeZone,
                                    attendeeEmails = listOfNotNull(teacherEmail, studentEmail),
                                    calendarId = settings.googleCalendarId
                                )
                                generatedMeetUrl = meetRes.meetUrl
                                academicRepository.updateSessionMeetData(
                                    sessionId = session.id,
                                    meetUrl = meetRes.meetUrl,
                                    calendarEventId = meetRes.calendarEventId,
                                    meetStatus = meetRes.conferenceStatus,
                                    meetError = meetRes.error
                                )
                            }
                        }

                        // Requirement 4: Send email to BOTH Teacher and Student with the Meet link & full details!
                        sendClassDetailsEmails(
                            title = session.title,
                            courseName = session.courseName,
                            topic = session.topic,
                            teacherName = session.teacherName,
                            teacherEmail = teacherEmail,
                            teacherTz = teacherTz,
                            studentName = session.studentName,
                            studentEmail = studentEmail,
                            studentTz = studentTz,
                            startMs = session.startEpochMillis,
                            endMs = session.endEpochMillis,
                            meetUrl = generatedMeetUrl,
                            status = "SCHEDULED",
                            isOutOfAvailability = false
                        )
                        showToast("Session confirmed & scheduled! Class details and Meet link sent.")
                    } else {
                        val pendingWho = buildList {
                            if (!newAdminApproved) add("Admin")
                            if (!newTeacherApproved) add("Teacher")
                            if (!newStudentApproved) add("Student")
                        }.joinToString(" & ")
                        showToast("Confirmed! Waiting for $pendingWho confirmation.")
                    }
                }.onFailure {
                    showError(it.localizedMessage ?: "Failed to confirm session")
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun retryMeetGeneration(session: ClassSession) {
        val settings = _state.value.settings
        val webhook = settings.appsScriptWebhookUrl
        if (!integrationClient.isValidAppsScriptUrl(webhook)) {
            showError("Configure Google Calendar Apps Script Web App URL in Admin Settings first.")
            return
        }
        val parsed = parseSessionInterval(session.sessionDate, session.startTime, session.endTime, session.timeZone)
            ?: run {
                showError("Session date/time cannot be formatted for Google Calendar.")
                return
            }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true) }
            try {
                academicRepository.updateSessionMeetData(session.id, null, session.calendarEventId, "PENDING", null)
                val studentUser = _state.value.users.firstOrNull { it.uid == session.studentId }
                val teacherUser = _state.value.users.firstOrNull { it.uid == session.teacherId }
                val attendeeEmails = listOfNotNull(teacherUser?.email, studentUser?.email)
                val res = integrationClient.createMeetSession(
                    webhookUrl = webhook,
                    sessionId = session.id,
                    title = session.title,
                    courseName = session.courseName,
                    topic = session.topic,
                    startIso = parsed.startIso,
                    endIso = parsed.endIso,
                    timeZone = session.timeZone,
                    attendeeEmails = attendeeEmails,
                    calendarId = settings.googleCalendarId
                )
                academicRepository.updateSessionMeetData(
                    sessionId = session.id,
                    meetUrl = res.meetUrl,
                    calendarEventId = res.calendarEventId,
                    meetStatus = res.conferenceStatus,
                    meetError = res.error
                )
                if (res.ok && !res.meetUrl.isNullOrBlank()) {
                    sendClassDetailsEmails(
                        title = session.title,
                        courseName = session.courseName,
                        topic = session.topic,
                        teacherName = session.teacherName,
                        teacherEmail = teacherUser?.email,
                        teacherTz = teacherUser?.preferredTimeZone ?: session.timeZone,
                        studentName = session.studentName,
                        studentEmail = studentUser?.email,
                        studentTz = studentUser?.preferredTimeZone ?: session.timeZone,
                        startMs = session.startEpochMillis,
                        endMs = session.endEpochMillis,
                        meetUrl = res.meetUrl,
                        status = session.status,
                        isOutOfAvailability = false
                    )
                    showToast("Google Meet link generated and emailed to Teacher & Student!")
                } else {
                    showError(res.error ?: "Meet generation failed.")
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    /**
     * Requirement 11: Update session status (including SUSPEND and CANCEL) with mandatory remarks.
     */
    fun updateSessionStatus(session: ClassSession, newStatus: String, remarks: String? = null) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        if (newStatus in listOf("CANCELLED", "SUSPENDED", "RESCHEDULED") && role != UserRole.STUDENT && remarks.isNullOrBlank()) {
            showError("Remarks are required when marking a session as ${newStatus.lowercase()}.")
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true) }
            try {
                val studentUser = _state.value.users.firstOrNull { it.uid == session.studentId }
                val teacherUser = _state.value.users.firstOrNull { it.uid == session.teacherId }
                val emailBody = formatOfficialEmail(
                    recipientName = session.studentName,
                    introParagraph = "Your class session status has been updated to ${newStatus.replace("_", " ")}.",
                    details = listOf(
                        "Session" to session.title,
                        "Course" to session.courseName,
                        "Teacher" to session.teacherName,
                        "Date & Time" to "${session.sessionDate} ${session.startTime}–${session.endTime} (${session.timeZone})",
                        "New Status" to newStatus.replace("_", " "),
                        "Remarks" to (remarks ?: "None")
                    )
                )
                val (emailSt, _) = sendAcademyEmail(
                    toEmail = studentUser?.email,
                    subject = "Octave Tutors — Session ${newStatus.replace("_", " ")}: ${session.title}",
                    body = emailBody
                )
                if (!teacherUser?.email.isNullOrBlank()) {
                    sendAcademyEmail(
                        toEmail = teacherUser?.email,
                        subject = "Octave Tutors — Session ${newStatus.replace("_", " ")}: ${session.title}",
                        body = formatOfficialEmail(
                            recipientName = session.teacherName,
                            introParagraph = "Class session '${session.title}' with ${session.studentName} is now ${newStatus.replace("_", " ")}.",
                            details = listOf(
                                "Session" to session.title,
                                "Student" to session.studentName,
                                "Date & Time" to "${session.sessionDate} ${session.startTime}–${session.endTime} (${session.timeZone})",
                                "New Status" to newStatus.replace("_", " "),
                                "Remarks" to (remarks ?: "None")
                            )
                        )
                    )
                }

                val res = academicRepository.updateSessionStatus(session, newStatus, role, remarks, emailSt)
                if (res.isSuccess && newStatus == "CANCELLED") {
                    if (session.status in listOf("SCHEDULED", "RESCHEDULED", "SUSPENDED")) {
                        repository.adjustStudentScheduledMinutes(session.studentId, -session.durationMinutes)
                    }
                    if (!session.calendarEventId.isNullOrBlank()) {
                        integrationClient.cancelMeetSession(
                            _state.value.settings.appsScriptWebhookUrl,
                            session.calendarEventId,
                            _state.value.settings.googleCalendarId
                        )
                    }
                }
                res.onSuccess { showToast("Session updated to ${newStatus.replace("_", " ")}.") }
                    .onFailure { showError(it.localizedMessage ?: "Failed to update session") }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    /**
     * Requirement 11: Reschedule a session to a new date/time with mandatory remarks.
     */
    fun rescheduleSession(
        session: ClassSession,
        newDate: String,
        newStartTime: String,
        newEndTime: String,
        newTimeZone: String,
        remarks: String
    ) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        if (remarks.isBlank()) {
            showError("Remarks are required to reschedule a session.")
            return
        }
        val parsed = parseSessionInterval(newDate, newStartTime, newEndTime, newTimeZone)
        if (parsed == null) {
            showError("Invalid new date or time. Use YYYY-MM-DD and HH:mm with end time after start time.")
            return
        }
        runMutation("Session rescheduled with remarks.") {
            val studentUser = _state.value.users.firstOrNull { it.uid == session.studentId }
            val teacherUser = _state.value.users.firstOrNull { it.uid == session.teacherId }
            val teacherTz = teacherUser?.preferredTimeZone ?: newTimeZone
            val studentTz = studentUser?.preferredTimeZone ?: newTimeZone
            val details = listOf(
                "Session" to session.title,
                "Course" to session.courseName,
                "Topic" to session.topic,
                "Teacher" to session.teacherName,
                "Student" to session.studentName,
                "New Time (Teacher TZ)" to formatSessionWindowInZone(parsed.startMs, parsed.endMs, teacherTz),
                "New Time (Student TZ)" to formatSessionWindowInZone(parsed.startMs, parsed.endMs, studentTz),
                "Google Meet Link" to (session.meetUrl ?: "Available on session card"),
                "Reschedule Remarks" to remarks.trim()
            )
            val (emailSt, _) = sendAcademyEmail(
                toEmail = studentUser?.email,
                subject = "Octave Tutors — Class Rescheduled: ${session.title}",
                body = formatOfficialEmail(
                    recipientName = session.studentName,
                    introParagraph = "Your class session has been rescheduled.",
                    details = details
                )
            )
            if (!teacherUser?.email.isNullOrBlank()) {
                sendAcademyEmail(
                    toEmail = teacherUser?.email,
                    subject = "Octave Tutors — Class Rescheduled: ${session.title}",
                    body = formatOfficialEmail(
                        recipientName = session.teacherName,
                        introParagraph = "Your class session with ${session.studentName} has been rescheduled.",
                        details = details
                    )
                )
            }
            academicRepository.rescheduleSessionWithRemarks(
                session = session,
                newDate = newDate,
                newStartTime = newStartTime,
                newEndTime = newEndTime,
                newStartEpochMillis = parsed.startMs,
                newEndEpochMillis = parsed.endMs,
                newTimeZone = newTimeZone,
                remarks = remarks,
                actorRole = role,
                emailStatus = emailSt
            )
        }
    }

    /**
     * Requirement 13: Submit post-class smiley feedback (Sad 😞, Normal 😐, Happy 😊).
     */
    fun submitSessionFeedback(session: ClassSession, mood: FeedbackMood, comment: String?) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        runMutation("Feedback submitted (${mood.emoji} ${mood.label})!") {
            academicRepository.submitSessionFeedback(session, role, mood, comment)
        }
    }

    // ---------------------------------------------------------
    // Chat & Help Desk
    // ---------------------------------------------------------
    fun sendChatMessage(assignment: TeacherStudentAssignment, body: String) {
        val sender = (_state.value.accountState as? UiState.Success)?.data ?: return
        if (!sender.canUseChat) {
            showError("Chat is currently disabled for your account by the Administrator.")
            return
        }
        if (body.isBlank()) return
        viewModelScope.launch {
            academicRepository.sendChatMessage(assignment, sender, body).onFailure {
                showError(it.localizedMessage ?: "Failed to send message")
            }
        }
    }

    fun submitHelpRequest(subject: String, message: String) {
        val sender = (_state.value.accountState as? UiState.Success)?.data ?: return
        runMutation("Help message sent to the Octave Tutors team.") {
            val (emailSt, _) = sendAcademyEmail(
                toEmail = AUTHORIZED_ADMIN_EMAIL,
                subject = "Octave Tutors Help Desk: ${subject.trim()}",
                body = formatOfficialEmail(
                    recipientName = "Octave Administrator",
                    introParagraph = "New support ticket from ${sender.fullName} (${sender.role}).",
                    details = listOf(
                        "Sender" to "${sender.fullName} (${sender.email})",
                        "Role" to sender.role,
                        "Subject" to subject.trim(),
                        "Message" to message.trim()
                    )
                )
            )
            repository.submitHelpRequest(sender.fullName, sender.role, subject, message, emailSt).map { Unit }
        }
    }

    fun replyToHelpRequest(request: HelpRequest, reply: String, resolve: Boolean) {
        val senderEmail = _state.value.users.firstOrNull { it.uid == request.senderUid }?.email
        runMutation(if (resolve) "Reply sent and help ticket resolved." else "Reply sent.") {
            val (emailSt, _) = sendAcademyEmail(
                toEmail = senderEmail,
                subject = "Octave Tutors Support Reply: ${request.subject}",
                body = formatOfficialEmail(
                    recipientName = request.senderName,
                    introParagraph = "The Octave Tutors Administrator has replied to your help desk ticket.",
                    details = listOf(
                        "Subject" to request.subject,
                        "Status" to if (resolve) "RESOLVED" else "OPEN",
                        "Admin Reply" to reply.trim()
                    )
                )
            )
            repository.replyToHelpRequest(request, reply, resolve, emailSt)
        }
    }

    // ---------------------------------------------------------
    // Homework, Attendance & Session Notes
    // ---------------------------------------------------------
    fun assignHomework(
        title: String,
        instructions: String,
        courseId: String,
        courseName: String,
        teacherId: String,
        teacherName: String,
        studentId: String,
        studentName: String,
        dueDate: String,
        maxMarks: Long,
        attachmentName: String?
    ) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        val dueMs = parseDateToMillis(dueDate) ?: (System.currentTimeMillis() + 86400000L * 3)
        val studentEmail = _state.value.users.firstOrNull { it.uid == studentId }?.email
        runMutation("Homework assigned to $studentName.") {
            val (emailSt, _) = sendAcademyEmail(
                toEmail = studentEmail,
                subject = "Octave Tutors — New Homework: $title",
                body = formatOfficialEmail(
                    recipientName = studentName,
                    introParagraph = "New homework has been assigned to you on Octave Tutors.",
                    details = listOf(
                        "Homework Title" to title,
                        "Course" to courseName,
                        "Teacher" to teacherName,
                        "Due Date" to dueDate,
                        "Maximum Marks" to "$maxMarks",
                        "Instructions" to instructions
                    )
                )
            )
            academicRepository.createHomework(
                title = title,
                instructions = instructions,
                courseId = courseId,
                courseName = courseName,
                teacherId = teacherId,
                teacherName = teacherName,
                studentId = studentId,
                studentName = studentName,
                dueDate = dueDate,
                dueEpochMillis = dueMs,
                maxMarks = maxMarks,
                attachmentName = attachmentName,
                attachmentDriveId = null,
                actorRole = role,
                emailStatus = emailSt
            ).map { Unit }
        }
    }

    fun submitHomeworkWithFile(
        homework: Homework,
        fileName: String,
        mimeType: String,
        fileBytes: ByteArray?,
        notes: String
    ) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        if (!currentAcc.canUploadHomework) {
            showError("Homework upload is currently disabled for your account by the Administrator.")
            return
        }
        val maxBytes = _state.value.settings.homeworkMaxFileSizeMb * 1024L * 1024L
        val allowedTypes = setOf(
            "application/pdf",
            "image/jpeg",
            "image/png",
            "application/msword",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
        if (mimeType.isNotBlank() && mimeType !in allowedTypes) {
            showError("Unsupported file type ($mimeType). Upload PDF, JPG, PNG, DOC, or DOCX.")
            return
        }
        val sizeBytes = fileBytes?.size?.toLong() ?: 0L
        if (sizeBytes > maxBytes) {
            showError("File exceeds maximum allowed size (${_state.value.settings.homeworkMaxFileSizeMb} MB).")
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(isBusy = true) }
            try {
                var driveFileId: String? = null
                val settings = _state.value.settings
                val webhook = settings.appsScriptWebhookUrl
                if (fileBytes != null && integrationClient.isValidAppsScriptUrl(webhook)) {
                    val b64 = Base64.encodeToString(fileBytes, Base64.NO_WRAP)
                    val uploadRes = integrationClient.uploadHomeworkFile(
                        webhook, fileName, mimeType, b64, settings.googleDriveFolderId
                    )
                    if (uploadRes.ok) {
                        driveFileId = uploadRes.driveFileId
                    } else {
                        Log.w(TAG, "Drive upload note: ${uploadRes.error}")
                    }
                }
                val (emailSt, _) = sendAcademyEmail(
                    toEmail = AUTHORIZED_ADMIN_EMAIL,
                    subject = "Octave Tutors — Homework Submitted: ${homework.title}",
                    body = formatOfficialEmail(
                        recipientName = "Octave Administrator",
                        introParagraph = "${homework.studentName} submitted homework on Octave Tutors.",
                        details = listOf(
                            "Homework" to homework.title,
                            "Course" to homework.courseName,
                            "Student" to homework.studentName,
                            "File" to fileName,
                            "Notes" to notes
                        )
                    )
                )
                academicRepository.submitHomework(
                    homework = homework,
                    fileName = fileName,
                    fileType = mimeType.ifBlank { "application/octet-stream" },
                    fileSizeBytes = sizeBytes,
                    driveFileId = driveFileId,
                    submissionNotes = notes,
                    emailStatus = emailSt
                ).onSuccess {
                    showToast(
                        if (driveFileId != null) "Homework submitted and stored privately in Google Drive."
                        else "Homework submission recorded."
                    )
                }.onFailure { showError(it.localizedMessage ?: "Submission failed") }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun reviewHomework(homework: Homework, newStatus: String, marks: Long?, feedback: String) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        val studentEmail = _state.value.users.firstOrNull { it.uid == homework.studentId }?.email
        runMutation("Homework review saved.") {
            val (emailSt, _) = sendAcademyEmail(
                toEmail = studentEmail,
                subject = "Octave Tutors — Homework Reviewed: ${homework.title}",
                body = formatOfficialEmail(
                    recipientName = homework.studentName,
                    introParagraph = "Your homework submission has been reviewed by ${homework.teacherName}.",
                    details = listOf(
                        "Homework" to homework.title,
                        "Course" to homework.courseName,
                        "Status" to newStatus.replace("_", " "),
                        "Score" to "${marks ?: "-"} / ${homework.maxMarks}",
                        "Teacher Feedback" to feedback
                    )
                )
            )
            academicRepository.reviewHomework(homework, newStatus, marks, feedback, role, emailSt)
        }
    }

    fun recordAttendance(session: ClassSession, status: String, remarks: String?) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        runMutation("Attendance marked as $status.") {
            academicRepository.recordAttendance(session, status, remarks, role)
        }
    }

    fun saveSessionNote(
        session: ClassSession,
        topicCovered: String,
        conceptsExplained: String,
        understanding: String,
        areasForImprovement: String,
        nextObjectives: String,
        homeworkRecs: String
    ) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        runMutation("Session notes saved.") {
            academicRepository.saveSessionNote(
                session = session,
                topicCovered = topicCovered,
                conceptsExplained = conceptsExplained,
                studentUnderstanding = understanding,
                areasForImprovement = areasForImprovement,
                nextSessionObjectives = nextObjectives,
                homeworkRecommendations = homeworkRecs,
                actorRole = role
            )
        }
    }

    // ---------------------------------------------------------
    // Notifications, Announcements & Settings + Real Health Check
    // ---------------------------------------------------------
    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch { repository.markNotificationRead(notificationId) }
    }

    fun publishAnnouncement(
        title: String,
        body: String,
        audience: String,
        course: Course?
    ) {
        val author = (_state.value.accountState as? UiState.Success)?.data?.fullName ?: "Octave Administrator"
        val users = _state.value.users
        val targetUids = when (audience) {
            "TEACHERS" -> users.filter { it.role == "TEACHER" && it.status == "ACTIVE" }.map { it.uid }
            "STUDENTS" -> users.filter { it.role == "STUDENT" && it.status == "ACTIVE" }.map { it.uid }
            "COURSE" -> course?.let { (it.assignedTeacherIds + it.enrolledStudentIds).distinct() } ?: emptyList()
            else -> emptyList()
        }
        runMutation("Announcement published to $audience.") {
            repository.publishAnnouncement(
                title = title,
                body = body,
                audience = audience,
                courseId = course?.id,
                courseName = course?.name,
                authorName = author,
                targetUids = targetUids
            ).map { Unit }
        }
    }

    fun markAnnouncementRead(announcementId: String) {
        viewModelScope.launch { repository.markAnnouncementRead(announcementId) }
    }

    fun saveSettingsAndTestIntegrations(updated: ApplicationSettings, testConnection: Boolean) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                var toSave = updated
                if (testConnection) {
                    val check = integrationClient.healthCheck(updated.appsScriptWebhookUrl)
                    toSave = if (check.ok) {
                        updated.copy(
                            emailIntegrationStatus = "CONNECTED",
                            calendarIntegrationStatus = if (check.calendarEnabled) "CONNECTED" else "NOT_CONFIGURED",
                            driveIntegrationStatus = if (check.driveEnabled) "CONNECTED" else "NOT_CONFIGURED",
                            lastIntegrationError = null
                        )
                    } else {
                        updated.copy(
                            emailIntegrationStatus = if (updated.appsScriptWebhookUrl.isNullOrBlank()) "NOT_CONFIGURED" else "ERROR",
                            calendarIntegrationStatus = if (updated.appsScriptWebhookUrl.isNullOrBlank()) "NOT_CONFIGURED" else "ERROR",
                            driveIntegrationStatus = if (updated.appsScriptWebhookUrl.isNullOrBlank()) "NOT_CONFIGURED" else "ERROR",
                            lastIntegrationError = check.error
                        )
                    }
                    if (!check.ok) {
                        showError(check.error ?: "Integration health check failed.")
                    } else {
                        showToast("Connected! Sender: ${check.senderEmail ?: AUTHORIZED_ADMIN_EMAIL}, Email quota left: ${check.remainingEmailQuota}")
                    }
                }
                repository.updateSettings(toSave).onSuccess {
                    if (!testConnection) showToast("Application settings saved.")
                }.onFailure {
                    showError(it.localizedMessage ?: "Failed to save settings")
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    // ---------------------------------------------------------
    // Validation Helpers
    // ---------------------------------------------------------
    private fun validateStudentHours(studentId: String, studentName: String, requiredMinutes: Long): String? {
        val balance = _state.value.hourBalances.firstOrNull { it.studentId == studentId }
        val credited = balance?.creditedMinutes ?: 0L
        val scheduled = balance?.scheduledMinutes ?: 0L
        val remaining = (credited - scheduled).coerceAtLeast(0L)
        if (credited <= 0L) {
            return "$studentName has 0 credited hours. Admin must credit hours to the student account before scheduling."
        }
        if (remaining < requiredMinutes) {
            return "Insufficient hours for $studentName: only ${formatMinutesAsHours(remaining)} remaining (requires ${formatMinutesAsHours(requiredMinutes)}). Only the allowed number of hours can be scheduled."
        }
        return null
    }

    private fun validateConflicts(
        teacherId: String,
        teacherName: String,
        studentId: String,
        studentName: String,
        startMs: Long,
        endMs: Long
    ): String? {
        val activeSessions = _state.value.sessions.filter { it.status != "CANCELLED" }
        val teacherConflict = activeSessions.firstOrNull {
            it.teacherId == teacherId && startMs < it.endEpochMillis && endMs > it.startEpochMillis
        }
        if (teacherConflict != null) {
            return "Scheduling conflict: $teacherName already has '${teacherConflict.title}' (${teacherConflict.startTime}–${teacherConflict.endTime})."
        }
        val studentConflict = activeSessions.firstOrNull {
            it.studentId == studentId && startMs < it.endEpochMillis && endMs > it.startEpochMillis
        }
        if (studentConflict != null) {
            return "Scheduling conflict: $studentName already has '${studentConflict.title}' (${studentConflict.startTime}–${studentConflict.endTime})."
        }
        return null
    }

    private fun runMutation(successMessage: String, block: suspend () -> Result<Unit>) {
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                block()
                    .onSuccess { showToast(successMessage) }
                    .onFailure { showError(it.localizedMessage ?: "Operation failed") }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    private data class ParsedInterval(
        val startMs: Long,
        val endMs: Long,
        val startIso: String,
        val endIso: String
    )

    private fun parseSessionInterval(
        dateStr: String,
        startStr: String,
        endStr: String,
        timeZoneId: String
    ): ParsedInterval? {
        return try {
            val tz = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
            val parser = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
                timeZone = tz
                isLenient = false
            }
            val startDate = parser.parse("$dateStr $startStr") ?: return null
            val endDate = parser.parse("$dateStr $endStr") ?: return null
            if (endDate.time <= startDate.time) return null

            val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).apply {
                timeZone = tz
            }
            ParsedInterval(
                startMs = startDate.time,
                endMs = endDate.time,
                startIso = isoFormat.format(startDate),
                endIso = isoFormat.format(endDate)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun parseDateToMillis(dateStr: String): Long? = try {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
            isLenient = false
        }.parse(dateStr)?.time
    } catch (_: Exception) {
        null
    }

    override fun onCleared() {
        super.onCleared()
        clearRoleListeners()
        cooldownJob?.cancel()
        try {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) { }
    }

    private companion object {
        const val TAG = "OctaveVM"
    }
}
