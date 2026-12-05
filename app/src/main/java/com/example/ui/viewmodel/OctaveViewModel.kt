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
import com.example.data.model.Enrollment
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
import com.example.data.model.formatMinutesAsHours
import com.example.data.model.isAuthorizedAdminEmail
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
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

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
            launchStream("audit logs", repository.observeAuditLogs()) { s, list -> s.copy(auditLogs = list) }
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
     * Dispatches an email via the configured Apps Script Web App owned by octave.tutors@gmail.com
     * and returns ("SENT" | "FAILED" | "NOT_CONFIGURED", optionalError).
     */
    private suspend fun sendAcademyEmail(toEmail: String?, subject: String, body: String): Pair<String, String?> {
        val webhook = _state.value.settings.appsScriptWebhookUrl
        if (!integrationClient.isValidAppsScriptUrl(webhook) || toEmail.isNullOrBlank()) {
            return "NOT_CONFIGURED" to null
        }
        val res = integrationClient.sendNotificationEmail(webhook, toEmail, subject, body)
        return res.fold(
            onSuccess = { "SENT" to null },
            onFailure = { "FAILED" to (it.localizedMessage ?: "Email send failed") }
        )
    }

    // ---------------------------------------------------------
    // Registration & Real Apps Script OTP Flow
    // ---------------------------------------------------------
    fun sendRegistrationOtp() {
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
            val result = integrationClient.sendOtp(webhook, currentUserEmail)
            if (result.ok) {
                _state.update {
                    it.copy(
                        otpState = it.otpState.copy(
                            sending = false,
                            sent = true,
                            cooldownSeconds = 60,
                            message = "6-digit OTP sent to your email (expires in 5 min)."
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

    fun verifyRegistrationOtp(code: String) {
        val webhook = _state.value.settings.appsScriptWebhookUrl
        viewModelScope.launch {
            _state.update { it.copy(otpState = it.otpState.copy(verifying = true, error = null)) }
            val result = integrationClient.verifyOtp(webhook, currentUserEmail, code)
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
        bio: String?
    ) {
        val webhookConfigured = integrationClient.isValidAppsScriptUrl(_state.value.settings.appsScriptWebhookUrl)
        val otpVerified = _state.value.otpState.verified
        if (webhookConfigured && !otpVerified) {
            showError("Please complete the 6-digit email OTP verification before submitting.")
            return
        }
        runMutation("Registration submitted for administrator approval.") {
            val (emailStatus, emailErr) = sendAcademyEmail(
                toEmail = AUTHORIZED_ADMIN_EMAIL,
                subject = "Octave Tutors — New ${role.name.lowercase().replaceFirstChar { it.uppercase() }} Registration",
                body = "A new ${role.name.lowercase()} has registered on Octave Tutors:\n\n" +
                    "Name: ${fullName.trim()}\nEmail: $currentUserEmail\n" +
                    (courseInterest?.let { "Course Interest: $it\n" } ?: "") +
                    (subjectExpertise?.let { "Subject Expertise: $it\n" } ?: "") +
                    "\nOpen Octave Tutors to review and approve."
            )
            repository.submitRegistration(
                role = role,
                fullName = fullName,
                parentEmail = parentEmail,
                courseInterest = courseInterest,
                subjectExpertise = subjectExpertise,
                bio = bio,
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
        preferredTimeZone: String
    ) = runMutation("Profile updated.") {
        repository.updateOwnProfile(fullName, parentEmail, courseInterest, subjectExpertise, bio, preferredTimeZone)
    }

    // ---------------------------------------------------------
    // Admin Actions: Users, Hours, Courses, Enrollments, Assignments
    // ---------------------------------------------------------
    fun adminCreateUser(
        role: UserRole,
        fullName: String,
        email: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        canScheduleSessions: Boolean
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
                    canScheduleSessions = canScheduleSessions,
                    existingEmails = existingEmails
                )
                res.onSuccess { createdUser ->
                    sendAcademyEmail(
                        toEmail = createdUser.email,
                        subject = "Welcome to Octave Tutors",
                        body = "Hello ${createdUser.fullName},\n\nYour ${role.name.lowercase()} account on Octave Tutors is now active. Sign in with Google using ${createdUser.email} to access your portal."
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
                body = "Hello ${user.fullName},\n\nYour Octave Tutors ${user.role.lowercase()} account status has been updated to: ${newStatus.replace("_", " ")}."
            )
            repository.adminUpdateUserStatus(user.uid, user.fullName, newStatus, emailStatus, emailErr)
        }

    fun adminToggleTeacherScheduling(teacher: UserAccount, enabled: Boolean) =
        runMutation("Scheduling ${if (enabled) "enabled" else "restricted"} for ${teacher.fullName}.") {
            repository.adminToggleTeacherScheduling(teacher.uid, teacher.fullName, enabled)
        }

    fun adminCreditStudentHours(student: UserAccount, hoursToAdd: Double) {
        val addMinutes = (hoursToAdd * 60.0).toLong()
        if (addMinutes == 0L) {
            showError("Enter a valid number of hours to credit.")
            return
        }
        val pairedTeacherIds = _state.value.assignments
            .filter { it.studentId == student.uid && it.status == "ACTIVE" }
            .map { it.teacherId }
            .distinct()
        runMutation("Credited ${formatMinutesAsHours(addMinutes.coerceAtLeast(0L))} to ${student.fullName}.") {
            val (emailStatus, emailErr) = sendAcademyEmail(
                toEmail = student.email,
                subject = "Octave Tutors — Study Hours Credited",
                body = "Hello ${student.fullName},\n\nThe administrator has credited ${String.format(Locale.US, "%.1f", hoursToAdd)} hour(s) to your Octave Tutors account."
            )
            repository.adminCreditStudentHours(
                studentId = student.uid,
                studentName = student.fullName,
                addMinutes = addMinutes,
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
                body = "Hello ${student.fullName},\n\nYou have been enrolled in '${course.name}' (${course.subject})."
            )
            repository.enrollStudentInCourse(student.uid, student.fullName, course.id, course.name, emailStatus, emailErr).map { Unit }
        }

    fun assignTeacherToStudent(teacher: UserAccount, student: UserAccount, course: Course) =
        runMutation("Paired ${teacher.fullName} with ${student.fullName} for ${course.name}.") {
            val (tEmailStatus, _) = sendAcademyEmail(
                toEmail = teacher.email,
                subject = "Octave Tutors — New Student Assigned",
                body = "Hello ${teacher.fullName},\n\nStudent ${student.fullName} has been paired with you for ${course.name}. You can now view their hours, availability, schedule classes, and chat in Octave Tutors."
            )
            val (sEmailStatus, _) = sendAcademyEmail(
                toEmail = student.email,
                subject = "Octave Tutors — Tutor Assigned",
                body = "Hello ${student.fullName},\n\n${teacher.fullName} has been assigned as your tutor for ${course.name}. You can now request sessions and chat directly inside Octave Tutors."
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
                    body = "${availability.userName} (${availability.userRole}) requested an availability change:\n\n${availability.pendingChangeNote ?: "See portal"}"
                )
            }
            repository.saveUserAvailability(availability, isAdminSave, pairedUids)
        }
    }

    // ---------------------------------------------------------
    // Scheduling with Dual Availability, Hour Credit Check & Dual Approval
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
        overrideAvailability: Boolean
    ) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        val actorRole = currentAcc.roleEnum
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

        val parsedTimes = parseSessionInterval(sessionDate, startTime, endTime, timeZone)
        if (parsedTimes == null) {
            showError("Invalid date/time format. Use YYYY-MM-DD and HH:mm with end time after start time.")
            return
        }
        val (startMs, endMs, startIso, endIso) = parsedTimes
        val durationMin = ((endMs - startMs) / 60000L).coerceAtLeast(1L)

        // 1. Validate student remaining credited hours
        val hourErr = validateStudentHours(studentId, studentName, durationMin)
        if (hourErr != null) {
            showError(hourErr)
            return
        }

        // 2. Overlapping conflict check
        val conflictErr = validateConflicts(teacherId, teacherName, studentId, studentName, startMs, endMs)
        if (conflictErr != null) {
            showError(conflictErr)
            return
        }

        // 3. Dual availability check (BOTH Teacher AND Student!)
        if (!(actorRole == UserRole.ADMIN && overrideAvailability)) {
            val dualAvailErr = validateDualAvailability(teacherId, studentId, sessionDate, startTime, endTime)
            if (dualAvailErr != null) {
                showError(dualAvailErr)
                return
            }
        }

        viewModelScope.launch {
            _state.update { it.copy(isBusy = true, errorBanner = null) }
            try {
                val settings = _state.value.settings
                val webhook = settings.appsScriptWebhookUrl
                val calendarConfigured = integrationClient.isValidAppsScriptUrl(webhook)
                val initialMeetStatus = if (calendarConfigured) "PENDING" else "NOT_CONFIGURED"

                val studentEmail = _state.value.users.firstOrNull { it.uid == studentId }?.email
                val teacherEmail = _state.value.users.firstOrNull { it.uid == teacherId }?.email
                val (sMailSt, _) = sendAcademyEmail(
                    toEmail = studentEmail,
                    subject = "Octave Tutors — New Class Scheduled: $title",
                    body = "Hello $studentName,\n\nYour class '$title' ($courseName) with $teacherName is scheduled for $sessionDate ($startTime–$endTime $timeZone)."
                )
                val (tMailSt, _) = sendAcademyEmail(
                    toEmail = teacherEmail,
                    subject = "Octave Tutors — Class Scheduled: $title",
                    body = "Hello $teacherName,\n\nClass '$title' ($courseName) with $studentName is scheduled for $sessionDate ($startTime–$endTime $timeZone)."
                )

                val createResult = academicRepository.createSession(
                    title = title,
                    studentId = studentId,
                    studentName = studentName,
                    teacherId = teacherId,
                    teacherName = teacherName,
                    courseId = courseId,
                    courseName = courseName,
                    sessionDate = sessionDate,
                    startTime = startTime,
                    endTime = endTime,
                    startEpochMillis = startMs,
                    endEpochMillis = endMs,
                    timeZone = timeZone,
                    topic = topic,
                    createdByRole = actorRole,
                    status = "SCHEDULED",
                    teacherApproved = true,
                    adminApproved = true,
                    meetStatus = initialMeetStatus,
                    studentEmailStatus = sMailSt,
                    teacherEmailStatus = tMailSt
                )

                val sessionId = createResult.getOrElse {
                    showError(it.localizedMessage ?: "Failed to schedule session")
                    return@launch
                }

                // Debit student's scheduled minutes
                repository.adjustStudentScheduledMinutes(studentId, durationMin)

                if (calendarConfigured) {
                    val attendeeEmails = listOfNotNull(teacherEmail, studentEmail)
                    val meetRes = integrationClient.createMeetSession(
                        webhookUrl = webhook,
                        sessionId = sessionId,
                        title = title,
                        courseName = courseName,
                        topic = topic,
                        startIso = startIso,
                        endIso = endIso,
                        timeZone = timeZone,
                        attendeeEmails = attendeeEmails,
                        calendarId = settings.googleCalendarId
                    )
                    academicRepository.updateSessionMeetData(
                        sessionId = sessionId,
                        meetUrl = meetRes.meetUrl,
                        calendarEventId = meetRes.calendarEventId,
                        meetStatus = meetRes.conferenceStatus,
                        meetError = meetRes.error
                    )
                    showToast(
                        if (meetRes.ok) "Session scheduled with Google Meet link."
                        else "Session saved; Meet link failed (tap Retry on session card)."
                    )
                } else {
                    showToast("Session scheduled! (${formatMinutesAsHours(durationMin)} deducted from balance).")
                }
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun requestSessionAsStudent(
        assignment: TeacherStudentAssignment,
        title: String,
        topic: String,
        sessionDate: String,
        startTime: String,
        endTime: String,
        timeZone: String
    ) {
        val parsedTimes = parseSessionInterval(sessionDate, startTime, endTime, timeZone)
        if (parsedTimes == null) {
            showError("Invalid date/time format. Use YYYY-MM-DD and HH:mm with end time after start time.")
            return
        }
        val (startMs, endMs, _, _) = parsedTimes
        val durationMin = ((endMs - startMs) / 60000L).coerceAtLeast(1L)

        // 1. Validate credited hours
        val hourErr = validateStudentHours(assignment.studentId, assignment.studentName, durationMin)
        if (hourErr != null) {
            showError(hourErr)
            return
        }

        // 2. Validate conflicts
        val conflictErr = validateConflicts(
            assignment.teacherId, assignment.teacherName,
            assignment.studentId, assignment.studentName, startMs, endMs
        )
        if (conflictErr != null) {
            showError(conflictErr)
            return
        }

        // 3. Validate BOTH Teacher and Student availability
        val availErr = validateDualAvailability(assignment.teacherId, assignment.studentId, sessionDate, startTime, endTime)
        if (availErr != null) {
            showError(availErr)
            return
        }

        runMutation("Session request submitted! Awaiting Teacher & Admin approval.") {
            val (adminMailSt, _) = sendAcademyEmail(
                toEmail = AUTHORIZED_ADMIN_EMAIL,
                subject = "Octave Tutors — Student Session Request",
                body = "${assignment.studentName} requested a class session:\n\n" +
                    "Title: $title\nCourse: ${assignment.courseName}\nTeacher: ${assignment.teacherName}\n" +
                    "When: $sessionDate $startTime–$endTime ($timeZone)\n\n" +
                    "Both Teacher and Admin approval are required to confirm."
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
                meetStatus = "NOT_CONFIGURED",
                adminEmailStatus = adminMailSt
            ).map { Unit }
        }
    }

    fun approveSessionRequest(session: ClassSession) {
        val currentAcc = (_state.value.accountState as? UiState.Success)?.data ?: return
        val actorRole = currentAcc.roleEnum
        if (actorRole != UserRole.ADMIN && actorRole != UserRole.TEACHER) return

        val willBeFullyApproved = when (actorRole) {
            UserRole.ADMIN -> session.teacherApproved
            UserRole.TEACHER -> session.adminApproved
            else -> false
        }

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
                val studentEmail = _state.value.users.firstOrNull { it.uid == session.studentId }?.email
                val teacherEmail = _state.value.users.firstOrNull { it.uid == session.teacherId }?.email
                val (emailSt, _) = if (willBeFullyApproved) {
                    sendAcademyEmail(
                        toEmail = studentEmail ?: AUTHORIZED_ADMIN_EMAIL,
                        subject = "Octave Tutors — Session Request Approved: ${session.title}",
                        body = "Good news! Both Teacher (${session.teacherName}) and Admin approved '${session.title}' on ${session.sessionDate} (${session.startTime}–${session.endTime})."
                    ).also {
                        if (!teacherEmail.isNullOrBlank()) {
                            sendAcademyEmail(
                                toEmail = teacherEmail,
                                subject = "Octave Tutors — Session Confirmed: ${session.title}",
                                body = "Session '${session.title}' with ${session.studentName} on ${session.sessionDate} (${session.startTime}–${session.endTime}) is now SCHEDULED."
                            )
                        }
                    }
                } else {
                    sendAcademyEmail(
                        toEmail = AUTHORIZED_ADMIN_EMAIL,
                        subject = "Octave Tutors — Session Awaiting Final Approval",
                        body = "${actorRole.name} approved '${session.title}' (${session.studentName} / ${session.teacherName}) on ${session.sessionDate}. Waiting for the remaining approval."
                    )
                }

                academicRepository.approveSessionRequest(
                    session = session,
                    approverRole = actorRole,
                    promoteToScheduled = willBeFullyApproved,
                    emailStatus = emailSt
                ).onSuccess {
                    if (willBeFullyApproved) {
                        repository.adjustStudentScheduledMinutes(session.studentId, session.durationMinutes.coerceAtLeast(1L))
                        // Generate Google Meet if configured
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
                                academicRepository.updateSessionMeetData(
                                    sessionId = session.id,
                                    meetUrl = meetRes.meetUrl,
                                    calendarEventId = meetRes.calendarEventId,
                                    meetStatus = meetRes.conferenceStatus,
                                    meetError = meetRes.error
                                )
                            }
                        }
                        showToast("Session fully approved and scheduled!")
                    } else {
                        val remaining = if (actorRole == UserRole.TEACHER) "Admin" else "Teacher"
                        showToast("Approved! Waiting for $remaining approval to confirm.")
                    }
                }.onFailure {
                    showError(it.localizedMessage ?: "Failed to approve session request")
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
                val attendeeEmails = _state.value.users
                    .filter { it.uid == session.teacherId || it.uid == session.studentId }
                    .map { it.email }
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
                if (res.ok) showToast("Google Meet link generated!") else showError(res.error ?: "Meet generation failed.")
            } finally {
                _state.update { it.copy(isBusy = false) }
            }
        }
    }

    fun updateSessionStatus(session: ClassSession, newStatus: String) {
        val role = (_state.value.accountState as? UiState.Success)?.data?.roleEnum ?: return
        viewModelScope.launch {
            _state.update { it.copy(isBusy = true) }
            try {
                val studentEmail = _state.value.users.firstOrNull { it.uid == session.studentId }?.email
                val (emailSt, _) = sendAcademyEmail(
                    toEmail = studentEmail,
                    subject = "Octave Tutors — Session ${newStatus.replace("_", " ")}",
                    body = "Your session '${session.title}' on ${session.sessionDate} (${session.startTime}–${session.endTime}) is now ${newStatus.replace("_", " ")}."
                )
                val res = academicRepository.updateSessionStatus(session, newStatus, role, emailSt)
                if (res.isSuccess && newStatus == "CANCELLED") {
                    if (session.status in listOf("SCHEDULED", "RESCHEDULED")) {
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

    // ---------------------------------------------------------
    // Chat & Help Desk
    // ---------------------------------------------------------
    fun sendChatMessage(assignment: TeacherStudentAssignment, body: String) {
        val sender = (_state.value.accountState as? UiState.Success)?.data ?: return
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
                body = "From: ${sender.fullName} (${sender.role})\n\nSubject: ${subject.trim()}\n\n${message.trim()}"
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
                body = "Hello ${request.senderName},\n\nThe Octave Tutors team replied to your help request '${request.subject}':\n\n${reply.trim()}"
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
                body = "Hello $studentName,\n\nNew homework '$title' ($courseName) has been assigned by $teacherName. Due date: $dueDate."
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
                    body = "${homework.studentName} submitted '${homework.title}' ($fileName) for ${homework.courseName}."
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
                body = "Hello ${homework.studentName},\n\nYour homework '${homework.title}' has been reviewed (${newStatus.replace("_", " ")}). Score: ${marks ?: "-"} / ${homework.maxMarks}.\nFeedback: $feedback"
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
            return "Insufficient hours for $studentName: only ${formatMinutesAsHours(remaining)} remaining (requires ${formatMinutesAsHours(requiredMinutes)}). Admin must credit more hours."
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

    private fun validateDualAvailability(
        teacherId: String,
        studentId: String,
        sessionDate: String,
        startTime: String,
        endTime: String
    ): String? {
        val teacherAvail = _state.value.availabilities.firstOrNull { it.userId == teacherId }
        if (teacherAvail != null) {
            checkAvailabilityWindow(teacherAvail, sessionDate, startTime, endTime)?.let { return it }
        }
        val studentAvail = _state.value.availabilities.firstOrNull { it.userId == studentId }
        if (studentAvail != null) {
            checkAvailabilityWindow(studentAvail, sessionDate, startTime, endTime)?.let { return it }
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

    private fun checkAvailabilityWindow(
        availability: UserAvailability,
        sessionDate: String,
        startTime: String,
        endTime: String
    ): String? {
        val millis = parseDateToMillis(sessionDate) ?: return null
        val cal = Calendar.getInstance(TimeZone.getTimeZone(availability.timeZone.ifBlank { DEFAULT_TIMEZONE }))
        cal.time = Date(millis)
        val (dayLabel, slot) = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> "Monday" to availability.monday
            Calendar.TUESDAY -> "Tuesday" to availability.tuesday
            Calendar.WEDNESDAY -> "Wednesday" to availability.wednesday
            Calendar.THURSDAY -> "Thursday" to availability.thursday
            Calendar.FRIDAY -> "Friday" to availability.friday
            Calendar.SATURDAY -> "Saturday" to availability.saturday
            else -> "Sunday" to availability.sunday
        }
        val trimmed = slot.trim()
        val roleTitle = if (availability.userRole == "TEACHER") "Teacher" else "Student"
        if (trimmed.equals("Unavailable", ignoreCase = true) || trimmed.isBlank()) {
            return "$roleTitle ${availability.userName} is not available on $dayLabel."
        }
        val parts = trimmed.split("-").map { it.trim() }
        if (parts.size == 2 && parts[0].length == 5 && parts[1].length == 5) {
            if (startTime < parts[0] || endTime > parts[1]) {
                return "$roleTitle ${availability.userName} is only available $trimmed on $dayLabel."
            }
        }
        return null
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
