package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.Announcement
import com.example.data.model.ApplicationSettings
import com.example.data.model.AuditLog
import com.example.data.model.Course
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.DeletedAccountRecord
import com.example.data.model.Enrollment
import com.example.data.model.HelpRequest
import com.example.data.model.NotificationItem
import com.example.data.model.StudentHourBalance
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UserAccount
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.detectDeviceTimeZone
import com.example.data.model.emailHashKey
import com.example.data.model.formatMinutesAsHours
import com.example.data.model.isAuthorizedAdminEmail
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class OctaveRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun safeDocId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    // ---------------------------------------------------------
    // Current User, Email Account Linking & Admin Bootstrap
    // ---------------------------------------------------------
    fun observeUserAccount(uid: String): Flow<UserAccount?> =
        db.collection("users").document(uid)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            }

    /**
     * Requirement 12: Prevent duplicate accounts when someone signs in with Google or verifies
     * an email that already exists in email_registry (e.g., pre-created by Admin).
     */
    suspend fun linkExistingEmailAccountIfPresent(): Result<Boolean> {
        val user = auth.currentUser ?: return Result.success(false)
        val uid = user.uid
        val email = user.email?.trim()?.lowercase() ?: return Result.success(false)
        if (isAuthorizedAdminEmail(email)) return Result.success(false)

        return try {
            val ownRef = db.collection("users").document(uid)
            if (ownRef.get().await().exists()) {
                updateUserPresence(online = true)
                return Result.success(true)
            }

            val hash = emailHashKey(email)
            val regRef = db.collection("email_registry").document(hash)
            val regSnap = regRef.get().await()
            if (!regSnap.exists()) return Result.success(false)

            val existingUid = regSnap.getString("uid") ?: return Result.success(false)
            val existingRole = regSnap.getString("role") ?: "STUDENT"
            if (existingUid == uid) return Result.success(false)

            val oldUserRef = db.collection("users").document(existingUid)
            val oldSnap = runCatching { oldUserRef.get().await() }.getOrNull()
            val fullName = oldSnap?.getString("fullName")
                ?: user.displayName?.takeIf { it.length >= 2 }
                ?: email.substringBefore("@").replaceFirstChar { it.uppercase() }
            val detectedTz = oldSnap?.getString("preferredTimeZone")?.takeIf { it.isNotBlank() }
                ?: detectDeviceTimeZone()

            val migratedPayload = mapOf(
                "uid" to uid,
                "email" to email,
                "fullName" to fullName.take(120),
                "role" to (oldSnap?.getString("role") ?: existingRole),
                "status" to "PENDING_APPROVAL",
                "emailOtpVerified" to (oldSnap?.getBoolean("emailOtpVerified") ?: false),
                "parentEmail" to oldSnap?.getString("parentEmail"),
                "courseInterest" to oldSnap?.getString("courseInterest"),
                "subjectExpertise" to oldSnap?.getString("subjectExpertise"),
                "bio" to oldSnap?.getString("bio"),
                "phoneNumber" to oldSnap?.getString("phoneNumber"),
                "address" to oldSnap?.getString("address"),
                "city" to oldSnap?.getString("city"),
                "sharePhoneWithStudents" to (oldSnap?.getBoolean("sharePhoneWithStudents") ?: false),
                "photoBase64" to oldSnap?.getString("photoBase64"),
                "canScheduleSessions" to false,
                "canEditStudentProfiles" to false,
                "canUseChat" to true,
                "canUploadHomework" to true,
                "canRequestSessions" to true,
                "onlineStatus" to true,
                "lastActiveEpochMillis" to System.currentTimeMillis(),
                "preferredTimeZone" to detectedTz,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            ownRef.set(migratedPayload).await()
            regRef.update(
                mapOf(
                    "uid" to uid,
                    "role" to (oldSnap?.getString("role") ?: existingRole),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            if (oldSnap != null && oldSnap.exists()) {
                runCatching { oldUserRef.delete().await() }
            }
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success(false)
        }
    }

    /**
     * Requirement 20: Track online status and last active time (visible only to Admin in UI).
     */
    suspend fun updateUserPresence(online: Boolean): Result<Unit> {
        val user = auth.currentUser ?: return Result.success(Unit)
        return try {
            val userRef = db.collection("users").document(user.uid)
            if (userRef.get().await().exists()) {
                userRef.update(
                    mapOf(
                        "onlineStatus" to online,
                        "lastActiveEpochMillis" to System.currentTimeMillis(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            Result.success(Unit)
        }
    }

    suspend fun bootstrapAdminIfAuthorized(): Result<Boolean> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val email = user.email?.trim()?.lowercase() ?: return Result.success(false)
        if (!isAuthorizedAdminEmail(email) || !user.isEmailVerified) {
            return Result.success(false)
        }
        val uid = user.uid
        val detectedTz = detectDeviceTimeZone()
        return try {
            val adminRef = db.collection("admins").document(uid)
            if (!adminRef.get().await().exists()) {
                adminRef.set(
                    mapOf(
                        "uid" to uid,
                        "email" to email,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val userRef = db.collection("users").document(uid)
            if (!userRef.get().await().exists()) {
                userRef.set(
                    mapOf(
                        "uid" to uid,
                        "email" to email,
                        "fullName" to (user.displayName?.takeIf { it.length >= 2 } ?: "Octave Administrator"),
                        "role" to "ADMIN",
                        "status" to "ACTIVE",
                        "emailOtpVerified" to true,
                        "canScheduleSessions" to true,
                        "canEditStudentProfiles" to true,
                        "canUseChat" to true,
                        "canUploadHomework" to true,
                        "canRequestSessions" to true,
                        "onlineStatus" to true,
                        "lastActiveEpochMillis" to System.currentTimeMillis(),
                        "preferredTimeZone" to detectedTz,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                runCatching {
                    userRef.update(
                        mapOf(
                            "onlineStatus" to true,
                            "lastActiveEpochMillis" to System.currentTimeMillis(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }
            val regRef = db.collection("email_registry").document(emailHashKey(email))
            if (!regRef.get().await().exists()) {
                regRef.set(
                    mapOf(
                        "uid" to uid,
                        "role" to "ADMIN",
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val settingsRef = db.collection("application_settings").document("global")
            if (!settingsRef.get().await().exists()) {
                settingsRef.set(
                    mapOf(
                        "teacherSchedulingEnabled" to true,
                        "defaultSessionDurationMinutes" to 60L,
                        "defaultTimeZone" to detectedTz,
                        "reminder24hEnabled" to true,
                        "reminder30mEnabled" to true,
                        "homeworkMaxFileSizeMb" to 10L,
                        "registrationOpen" to true,
                        "teacherAvailabilityRequestsEnabled" to true,
                        "calendarIntegrationStatus" to "NOT_CONFIGURED",
                        "driveIntegrationStatus" to "NOT_CONFIGURED",
                        "emailIntegrationStatus" to "NOT_CONFIGURED",
                        "updatedByUid" to uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun submitRegistration(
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
        photoBase64: String? = null,
        emailOtpVerified: Boolean,
        adminEmailStatus: String = "NOT_CONFIGURED",
        adminEmailError: String? = null
    ): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        val email = user.email?.trim()?.lowercase()
            ?: return Result.failure(IllegalStateException("Google email unavailable"))
        require(role == UserRole.TEACHER || role == UserRole.STUDENT) { "Public registration is limited to Teacher or Student roles." }
        require(fullName.trim().length in 2..120) { "Full name must be between 2 and 120 characters." }

        return try {
            val hash = emailHashKey(email)
            val regRef = db.collection("email_registry").document(hash)
            val regSnap = regRef.get().await()
            if (regSnap.exists() && regSnap.getString("uid") != uid) {
                // Attempt to link if it was a pre-created account with the same verified email
                val linked = linkExistingEmailAccountIfPresent().getOrDefault(false)
                if (!linked) {
                    return Result.failure(
                        IllegalStateException("An account with this email ($email) already exists. Duplicate accounts are not permitted.")
                    )
                }
            } else if (!regSnap.exists()) {
                regRef.set(
                    mapOf(
                        "uid" to uid,
                        "role" to role.name,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val resolvedTz = preferredTimeZone.trim().ifBlank { detectDeviceTimeZone() }
            val payload = mapOf(
                "uid" to uid,
                "email" to email,
                "fullName" to fullName.trim(),
                "role" to role.name,
                "status" to "PENDING_APPROVAL",
                "emailOtpVerified" to emailOtpVerified,
                "parentEmail" to parentEmail?.trim()?.takeIf { it.isNotBlank() },
                "courseInterest" to courseInterest?.trim()?.takeIf { it.isNotBlank() },
                "subjectExpertise" to subjectExpertise?.trim()?.takeIf { it.isNotBlank() },
                "bio" to bio?.trim()?.takeIf { it.isNotBlank() },
                "phoneNumber" to phoneNumber?.trim()?.takeIf { it.isNotBlank() }?.take(40),
                "address" to address?.trim()?.takeIf { it.isNotBlank() }?.take(300),
                "city" to city?.trim()?.takeIf { it.isNotBlank() }?.take(100),
                "sharePhoneWithStudents" to sharePhoneWithStudents,
                "photoBase64" to photoBase64?.takeIf { it.isNotBlank() }?.take(120000),
                "pairedUids" to emptyList<String>(),
                "canScheduleSessions" to false,
                "canEditStudentProfiles" to false,
                "canUseChat" to true,
                "canUploadHomework" to true,
                "canRequestSessions" to true,
                "ratingTotalScore" to 0L,
                "ratingCount" to 0L,
                "onlineStatus" to true,
                "lastActiveEpochMillis" to System.currentTimeMillis(),
                "preferredTimeZone" to resolvedTz,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("users").document(uid).set(payload).await()
            createNotification(
                recipientUid = "ADMIN_INBOX",
                title = "New ${role.name.lowercase().replaceFirstChar { it.uppercase() }} Registration",
                message = "${fullName.trim()} ($email) applied as ${role.name} ($resolvedTz) and is awaiting approval.",
                eventType = "REGISTRATION_RECEIVED",
                relatedEntityId = uid,
                emailStatus = adminEmailStatus,
                emailError = adminEmailError
            )
            recordAuditLog(
                actorRole = role.name,
                action = "REGISTRATION_SUBMITTED",
                affectedRecord = "users/$uid",
                details = "Submitted ${role.name} registration (OTP verified: $emailOtpVerified, TZ: $resolvedTz)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "users/$uid")
            Result.failure(e)
        }
    }

    suspend fun updateOwnProfile(
        fullName: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        phoneNumber: String? = null,
        address: String? = null,
        city: String? = null,
        sharePhoneWithStudents: Boolean? = null,
        photoBase64: String? = null,
        preferredTimeZone: String,
        emailOtpVerified: Boolean? = null
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            require(fullName.trim().length in 2..120) { "Full name must be 2–120 characters." }
            val updates = mutableMapOf<String, Any>(
                "fullName" to fullName.trim(),
                "preferredTimeZone" to preferredTimeZone.ifBlank { detectDeviceTimeZone() },
                "onlineStatus" to true,
                "lastActiveEpochMillis" to System.currentTimeMillis(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (parentEmail != null) updates["parentEmail"] = parentEmail.trim().take(200)
            if (courseInterest != null) updates["courseInterest"] = courseInterest.trim().take(200)
            if (subjectExpertise != null) updates["subjectExpertise"] = subjectExpertise.trim().take(200)
            if (bio != null) updates["bio"] = bio.trim().take(600)
            if (phoneNumber != null) updates["phoneNumber"] = phoneNumber.trim().take(40)
            if (address != null) updates["address"] = address.trim().take(300)
            if (city != null) updates["city"] = city.trim().take(100)
            if (sharePhoneWithStudents != null) updates["sharePhoneWithStudents"] = sharePhoneWithStudents
            if (!photoBase64.isNullOrBlank()) updates["photoBase64"] = photoBase64.take(120000)
            if (emailOtpVerified != null) updates["emailOtpVerified"] = emailOtpVerified

            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/${auth.currentUser?.uid}")
            Result.failure(e)
        }
    }

    /**
     * Requirement 14: Admin can edit Teacher or Student profile.
     * Paired Teacher can edit paired Student profile ONLY if Admin allowed `canEditStudentProfiles`.
     */
    suspend fun adminOrTeacherUpdateUserProfile(
        targetUid: String,
        actorRole: UserRole,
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
    ): Result<Unit> {
        return try {
            requireUserId()
            require(fullName.trim().length in 2..120) { "Full name must be 2–120 characters." }
            val updates = mutableMapOf<String, Any>(
                "fullName" to fullName.trim(),
                "preferredTimeZone" to preferredTimeZone.ifBlank { DEFAULT_TIMEZONE },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (parentEmail != null) updates["parentEmail"] = parentEmail.trim().take(200)
            if (courseInterest != null) updates["courseInterest"] = courseInterest.trim().take(200)
            if (bio != null) updates["bio"] = bio.trim().take(600)
            if (phoneNumber != null) updates["phoneNumber"] = phoneNumber.trim().take(40)
            if (address != null) updates["address"] = address.trim().take(300)
            if (city != null) updates["city"] = city.trim().take(100)

            if (actorRole == UserRole.ADMIN) {
                if (subjectExpertise != null) updates["subjectExpertise"] = subjectExpertise.trim().take(200)
                if (sharePhoneWithStudents != null) updates["sharePhoneWithStudents"] = sharePhoneWithStudents
            }

            db.collection("users").document(targetUid).update(updates).await()
            recordAuditLog(
                actorRole.name,
                "USER_PROFILE_EDITED",
                "users/$targetUid",
                "Edited profile for ${fullName.trim()} by ${actorRole.name}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetUid")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Directory & Paired User Profiles
    // ---------------------------------------------------------
    fun observeAllUsers(): Flow<List<UserAccount>> = flow {
        requireUserId()
        emitAll(
            db.collection("users")
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
        )
    }

    /**
     * Requirement 14 & 16: Paired Teachers can view their paired Students' profiles,
     * and paired Students can view their paired Teachers' profiles (rating, city, email, phone if shared).
     */
    fun observePairedUserProfiles(uid: String): Flow<List<UserAccount>> = flow {
        requireUserId()
        emitAll(
            db.collection("users")
                .whereArrayContains("pairedUids", uid)
                .snapshots()
                .map { snap ->
                    snap.toObjects(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
        )
    }

    fun observeDeletedAccounts(): Flow<List<DeletedAccountRecord>> = flow {
        requireUserId()
        emitAll(
            db.collection("deleted_accounts")
                .snapshots()
                .map { snap ->
                    snap.toObjects(DeletedAccountRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.deletedAt?.seconds ?: 0L }
                }
        )
    }

    suspend fun adminCreateUser(
        role: UserRole,
        fullName: String,
        email: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        phoneNumber: String? = null,
        address: String? = null,
        city: String? = null,
        preferredTimeZone: String = DEFAULT_TIMEZONE,
        canScheduleSessions: Boolean,
        existingEmails: Set<String>
    ): Result<UserAccount> {
        return try {
            val adminUid = requireUserId()
            val normalizedEmail = email.trim().lowercase()
            require(role == UserRole.TEACHER || role == UserRole.STUDENT) { "Cannot create admin accounts." }
            require(fullName.trim().length in 2..120) { "Name must be 2–120 characters." }
            require(normalizedEmail.contains("@")) { "Valid email address required." }

            if (normalizedEmail in existingEmails) {
                return Result.failure(
                    IllegalStateException("An account with email '$normalizedEmail' already exists. Duplicate student/teacher accounts are blocked.")
                )
            }

            val hash = emailHashKey(normalizedEmail)
            val regRef = db.collection("email_registry").document(hash)
            if (regRef.get().await().exists()) {
                return Result.failure(
                    IllegalStateException("An account with email '$normalizedEmail' is already registered in Octave Tutors.")
                )
            }

            val newId = safeDocId(if (role == UserRole.TEACHER) "tch" else "stu")
            val resolvedTz = preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }
            val payload = mapOf(
                "uid" to newId,
                "email" to normalizedEmail,
                "fullName" to fullName.trim(),
                "role" to role.name,
                "status" to "ACTIVE",
                "emailOtpVerified" to true,
                "parentEmail" to parentEmail?.trim()?.takeIf { it.isNotBlank() },
                "courseInterest" to courseInterest?.trim()?.takeIf { it.isNotBlank() },
                "subjectExpertise" to subjectExpertise?.trim()?.takeIf { it.isNotBlank() },
                "bio" to bio?.trim()?.takeIf { it.isNotBlank() },
                "phoneNumber" to phoneNumber?.trim()?.takeIf { it.isNotBlank() }?.take(40),
                "address" to address?.trim()?.takeIf { it.isNotBlank() }?.take(300),
                "city" to city?.trim()?.takeIf { it.isNotBlank() }?.take(100),
                "sharePhoneWithStudents" to false,
                "pairedUids" to emptyList<String>(),
                "canScheduleSessions" to (role == UserRole.TEACHER && canScheduleSessions),
                "canEditStudentProfiles" to false,
                "canUseChat" to true,
                "canUploadHomework" to true,
                "canRequestSessions" to true,
                "ratingTotalScore" to 0L,
                "ratingCount" to 0L,
                "onlineStatus" to false,
                "lastActiveEpochMillis" to 0L,
                "preferredTimeZone" to resolvedTz,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            regRef.set(
                mapOf(
                    "uid" to newId,
                    "role" to role.name,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            db.collection("users").document(newId).set(payload).await()

            if (role == UserRole.STUDENT) {
                db.collection("student_hour_balances").document(newId).set(
                    mapOf(
                        "studentId" to newId,
                        "studentName" to fullName.trim(),
                        "creditedMinutes" to 0L,
                        "scheduledMinutes" to 0L,
                        "pairedTeacherIds" to emptyList<String>(),
                        "updatedByUid" to adminUid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            recordAuditLog("ADMIN", "USER_CREATED", "users/$newId", "Created ${role.name} ${fullName.trim()} ($normalizedEmail)")
            Result.success(
                UserAccount(
                    id = newId,
                    uid = newId,
                    email = normalizedEmail,
                    fullName = fullName.trim(),
                    role = role.name,
                    status = "ACTIVE",
                    emailOtpVerified = true,
                    phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotBlank() },
                    address = address?.trim()?.takeIf { it.isNotBlank() },
                    city = city?.trim()?.takeIf { it.isNotBlank() },
                    preferredTimeZone = resolvedTz,
                    canScheduleSessions = role == UserRole.TEACHER && canScheduleSessions
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "users")
            Result.failure(e)
        }
    }

    /**
     * Requirement 6: Complete deletion of a Teacher or Student account from the active database
     * while archiving a snapshot in /deleted_accounts so Admin can inspect deleted account details
     * and the deleted user can re-register with the same email.
     */
    suspend fun adminDeleteUserAccountCompletely(
        targetUser: UserAccount,
        reason: String
    ): Result<Unit> {
        return try {
            val adminUid = requireUserId()
            require(targetUser.roleEnum != UserRole.ADMIN) { "Administrator accounts cannot be deleted." }
            val archiveId = safeDocId("del")
            val archivePayload = mapOf(
                "originalUid" to targetUser.uid,
                "email" to targetUser.email,
                "fullName" to targetUser.fullName.ifBlank { "Member" },
                "role" to targetUser.role,
                "phoneNumber" to targetUser.phoneNumber?.takeIf { it.isNotBlank() },
                "city" to targetUser.city?.takeIf { it.isNotBlank() },
                "address" to targetUser.address?.takeIf { it.isNotBlank() },
                "courseInterest" to targetUser.courseInterest?.takeIf { it.isNotBlank() },
                "subjectExpertise" to targetUser.subjectExpertise?.takeIf { it.isNotBlank() },
                "deletedByUid" to adminUid,
                "deletedReason" to reason.trim().ifBlank { "Removed by Administrator" }.take(500),
                "deletedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("deleted_accounts").document(archiveId).set(archivePayload).await()

            // Remove completely from active collections so user can register again
            db.collection("users").document(targetUser.uid).delete().await()
            if (targetUser.email.isNotBlank()) {
                val hash = emailHashKey(targetUser.email)
                runCatching { db.collection("email_registry").document(hash).delete().await() }
            }
            runCatching { db.collection("user_availability").document(targetUser.uid).delete().await() }
            runCatching { db.collection("student_hour_balances").document(targetUser.uid).delete().await() }

            recordAuditLog(
                "ADMIN",
                "USER_DELETED_COMPLETELY",
                "deleted_accounts/$archiveId",
                "Deleted ${targetUser.role} ${targetUser.fullName} (${targetUser.email}) — Reason: $reason"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/${targetUser.uid}")
            Result.failure(e)
        }
    }

    /**
     * Requirement 9: Admin can convert a Student account to Teacher and vice-versa.
     */
    suspend fun adminConvertUserRole(
        targetUser: UserAccount,
        newRole: UserRole
    ): Result<Unit> {
        return try {
            val adminUid = requireUserId()
            require(newRole == UserRole.TEACHER || newRole == UserRole.STUDENT) { "Role conversion must be between TEACHER and STUDENT." }
            require(targetUser.roleEnum != UserRole.ADMIN) { "Cannot convert Admin role." }

            val updates = mutableMapOf<String, Any>(
                "role" to newRole.name,
                "canScheduleSessions" to (newRole == UserRole.TEACHER && targetUser.canScheduleSessions),
                "canEditStudentProfiles" to false,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("users").document(targetUser.uid).update(updates).await()

            if (targetUser.email.isNotBlank()) {
                val regRef = db.collection("email_registry").document(emailHashKey(targetUser.email))
                if (regRef.get().await().exists()) {
                    regRef.update(
                        mapOf(
                            "uid" to targetUser.uid,
                            "role" to newRole.name,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            if (newRole == UserRole.STUDENT) {
                val balRef = db.collection("student_hour_balances").document(targetUser.uid)
                if (!balRef.get().await().exists()) {
                    balRef.set(
                        mapOf(
                            "studentId" to targetUser.uid,
                            "studentName" to targetUser.fullName,
                            "creditedMinutes" to 0L,
                            "scheduledMinutes" to 0L,
                            "pairedTeacherIds" to emptyList<String>(),
                            "updatedByUid" to adminUid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
            }

            createNotification(
                recipientUid = targetUser.uid,
                title = "Account Role Converted",
                message = "Administrator converted your account role to ${newRole.name}.",
                eventType = "ROLE_CONVERTED",
                relatedEntityId = targetUser.uid
            )
            recordAuditLog(
                "ADMIN",
                "USER_ROLE_CONVERTED",
                "users/${targetUser.uid}",
                "Converted ${targetUser.fullName} from ${targetUser.role} to ${newRole.name}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/${targetUser.uid}")
            Result.failure(e)
        }
    }

    /**
     * Requirement 14 & 19: Admin can manage per-user app features for Teachers and Students.
     */
    suspend fun adminManageUserFeatures(
        targetUid: String,
        targetName: String,
        canScheduleSessions: Boolean,
        canEditStudentProfiles: Boolean,
        canUseChat: Boolean,
        canUploadHomework: Boolean,
        canRequestSessions: Boolean
    ): Result<Unit> {
        return try {
            requireUserId()
            db.collection("users").document(targetUid).update(
                mapOf(
                    "canScheduleSessions" to canScheduleSessions,
                    "canEditStudentProfiles" to canEditStudentProfiles,
                    "canUseChat" to canUseChat,
                    "canUploadHomework" to canUploadHomework,
                    "canRequestSessions" to canRequestSessions,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordAuditLog(
                "ADMIN",
                "USER_FEATURES_UPDATED",
                "users/$targetUid",
                "Updated feature permissions for $targetName (schedule=$canScheduleSessions, editStudents=$canEditStudentProfiles, chat=$canUseChat, hw=$canUploadHomework, reqSession=$canRequestSessions)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetUid")
            Result.failure(e)
        }
    }

    /**
     * Requirement 13: Only Admin can manually override/manipulate Teacher ratings out of 5.0.
     */
    suspend fun adminOverrideTeacherRating(
        teacherUid: String,
        teacherName: String,
        ratingOutOf5: Double
    ): Result<Unit> {
        return try {
            requireUserId()
            val tenths = (ratingOutOf5 * 10.0).toLong().coerceIn(10L, 50L)
            db.collection("users").document(teacherUid).update(
                mapOf(
                    "adminRatingOverrideTenths" to tenths,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordAuditLog(
                "ADMIN",
                "TEACHER_RATING_OVERRIDDEN",
                "users/$teacherUid",
                "Set rating override for $teacherName to ${tenths / 10.0} / 5.0"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$teacherUid")
            Result.failure(e)
        }
    }

    /**
     * Requirement 21: Admin can reset password / authentication verification for other users.
     */
    suspend fun adminResetUserPasswordAndOtp(
        targetUser: UserAccount,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            db.collection("users").document(targetUser.uid).update(
                mapOf(
                    "emailOtpVerified" to false,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            createNotification(
                recipientUid = targetUser.uid,
                title = "Password & Security Verification Reset",
                message = "Administrator initiated a password and OTP security verification reset for your account (${targetUser.email}).",
                eventType = "SECURITY_RESET",
                relatedEntityId = targetUser.uid,
                emailStatus = emailStatus
            )
            recordAuditLog(
                "ADMIN",
                "USER_PASSWORD_OTP_RESET",
                "users/${targetUser.uid}",
                "Initiated password & OTP reset for ${targetUser.fullName} (${targetUser.email})"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/${targetUser.uid}")
            Result.failure(e)
        }
    }

    suspend fun adminUpdateUserStatus(
        targetUid: String,
        targetName: String,
        newStatus: String,
        emailStatus: String = "NOT_CONFIGURED",
        emailError: String? = null,
        canScheduleSessions: Boolean? = null
    ): Result<Unit> {
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (canScheduleSessions != null) {
                updates["canScheduleSessions"] = canScheduleSessions
            }
            db.collection("users").document(targetUid).update(updates).await()

            val eventType = when (newStatus) {
                "ACTIVE" -> "ACCOUNT_APPROVED"
                "REJECTED" -> "ACCOUNT_REJECTED"
                "SUSPENDED" -> "ACCOUNT_SUSPENDED"
                else -> "ACCOUNT_STATUS_CHANGED"
            }
            createNotification(
                recipientUid = targetUid,
                title = "Account Status Updated",
                message = "Your Octave Tutors account status is now ${newStatus.replace("_", " ")}.",
                eventType = eventType,
                relatedEntityId = targetUid,
                emailStatus = emailStatus,
                emailError = emailError
            )
            recordAuditLog("ADMIN", "USER_STATUS_$newStatus", "users/$targetUid", "Updated $targetName to $newStatus")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$targetUid")
            Result.failure(e)
        }
    }

    suspend fun adminToggleTeacherScheduling(teacherUid: String, teacherName: String, enabled: Boolean): Result<Unit> {
        return try {
            requireUserId()
            db.collection("users").document(teacherUid).update(
                mapOf(
                    "canScheduleSessions" to enabled,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordAuditLog(
                "ADMIN",
                "TEACHER_SCHEDULING_UPDATED",
                "users/$teacherUid",
                "Set session scheduling for $teacherName to $enabled"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$teacherUid")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Student Hour Credits & Removals (Requirement 7)
    // ---------------------------------------------------------
    fun observeStudentHourBalances(role: UserRole, uid: String): Flow<List<StudentHourBalance>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("student_hour_balances")
            UserRole.TEACHER -> db.collection("student_hour_balances").whereArrayContains("pairedTeacherIds", uid)
            UserRole.STUDENT -> db.collection("student_hour_balances").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(StudentHourBalance::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
        )
    }

    /**
     * Requirement 7: Admin has option to credit (+) or remove (-) hours in student account.
     */
    suspend fun adminCreditStudentHours(
        studentId: String,
        studentName: String,
        addMinutes: Long,
        pairedTeacherIds: List<String>,
        emailStatus: String = "NOT_CONFIGURED",
        emailError: String? = null
    ): Result<Unit> {
        return try {
            val adminUid = requireUserId()
            require(addMinutes != 0L) { "Please enter a non-zero number of hours to credit or remove." }
            val ref = db.collection("student_hour_balances").document(studentId)
            val snap = ref.get().await()
            val newCredited: Long
            if (snap.exists()) {
                val currentCredited = snap.getLong("creditedMinutes") ?: 0L
                val currentScheduled = snap.getLong("scheduledMinutes") ?: 0L
                newCredited = (currentCredited + addMinutes).coerceAtLeast(currentScheduled).coerceIn(0L, 600000L)
                val existingTeachers = (snap.get("pairedTeacherIds") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
                val mergedTeachers = (existingTeachers + pairedTeacherIds).distinct().take(100)
                ref.update(
                    mapOf(
                        "studentName" to studentName,
                        "creditedMinutes" to newCredited,
                        "pairedTeacherIds" to mergedTeachers,
                        "updatedByUid" to adminUid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                newCredited = addMinutes.coerceAtLeast(0L).coerceIn(0L, 600000L)
                ref.set(
                    mapOf(
                        "studentId" to studentId,
                        "studentName" to studentName,
                        "creditedMinutes" to newCredited,
                        "scheduledMinutes" to 0L,
                        "pairedTeacherIds" to pairedTeacherIds.distinct().take(100),
                        "updatedByUid" to adminUid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val actionVerb = if (addMinutes > 0L) "Credited" else "Deducted"
            createNotification(
                recipientUid = studentId,
                title = "Study Hours $actionVerb",
                message = "Administrator ${actionVerb.lowercase()} ${formatMinutesAsHours(kotlin.math.abs(addMinutes))} on your account. Total credited balance: ${formatMinutesAsHours(newCredited)}.",
                eventType = if (addMinutes > 0L) "HOURS_CREDITED" else "HOURS_REMOVED",
                relatedEntityId = studentId,
                emailStatus = emailStatus,
                emailError = emailError
            )
            recordAuditLog(
                "ADMIN",
                if (addMinutes > 0L) "STUDENT_HOURS_CREDITED" else "STUDENT_HOURS_REMOVED",
                "student_hour_balances/$studentId",
                "$actionVerb ${addMinutes / 60.0}h for $studentName (total ${newCredited / 60.0}h)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "student_hour_balances/$studentId")
            Result.failure(e)
        }
    }

    suspend fun adjustStudentScheduledMinutes(studentId: String, deltaMinutes: Long): Result<Unit> {
        return try {
            val actorUid = requireUserId()
            val ref = db.collection("student_hour_balances").document(studentId)
            val snap = ref.get().await()
            if (!snap.exists()) return Result.success(Unit)
            val credited = snap.getLong("creditedMinutes") ?: 0L
            val current = snap.getLong("scheduledMinutes") ?: 0L
            val updated = (current + deltaMinutes).coerceIn(0L, credited.coerceAtLeast(current))
            ref.update(
                mapOf(
                    "scheduledMinutes" to updated,
                    "updatedByUid" to actorUid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "student_hour_balances/$studentId")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Courses
    // ---------------------------------------------------------
    fun observeCourses(role: UserRole, uid: String): Flow<List<Course>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("courses")
            UserRole.TEACHER, UserRole.STUDENT -> db.collection("courses").whereEqualTo("status", "ACTIVE")
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(Course::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun createCourse(
        name: String,
        description: String,
        subject: String,
        durationWeeks: Long
    ): Result<String> {
        return try {
            val uid = requireUserId()
            require(name.trim().length in 2..140) { "Course name must be 2–140 characters." }
            require(subject.trim().length in 2..100) { "Subject must be 2–100 characters." }
            require(durationWeeks in 1L..260L) { "Duration must be between 1 and 260 weeks." }
            val courseId = safeDocId("crs")
            val payload = mapOf(
                "name" to name.trim(),
                "description" to description.trim().take(1200),
                "subject" to subject.trim(),
                "durationWeeks" to durationWeeks,
                "status" to "ACTIVE",
                "assignedTeacherIds" to emptyList<String>(),
                "enrolledStudentIds" to emptyList<String>(),
                "createdByUid" to uid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("courses").document(courseId).set(payload).await()
            recordAuditLog("ADMIN", "COURSE_CREATED", "courses/$courseId", "Created course ${name.trim()}")
            Result.success(courseId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "courses")
            Result.failure(e)
        }
    }

    suspend fun updateCourseStatus(courseId: String, courseName: String, newStatus: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("courses").document(courseId).update(
                mapOf(
                    "status" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            recordAuditLog("ADMIN", "COURSE_STATUS_$newStatus", "courses/$courseId", "Set $courseName to $newStatus")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "courses/$courseId")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Enrollments & Teacher-Student Assignments
    // ---------------------------------------------------------
    fun observeEnrollments(role: UserRole, uid: String): Flow<List<Enrollment>> = flow {
        requireUserId()
        val query = if (role == UserRole.ADMIN) {
            db.collection("enrollments")
        } else {
            db.collection("enrollments").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(Enrollment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun enrollStudentInCourse(
        studentId: String,
        studentName: String,
        courseId: String,
        courseName: String,
        emailStatus: String = "NOT_CONFIGURED",
        emailError: String? = null
    ): Result<String> {
        return try {
            requireUserId()
            val enrollId = safeDocId("enr")
            val payload = mapOf(
                "studentId" to studentId,
                "studentName" to studentName,
                "courseId" to courseId,
                "courseName" to courseName,
                "status" to "ACTIVE",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("enrollments").document(enrollId).set(payload).await()
            db.collection("courses").document(courseId).update(
                mapOf(
                    "enrolledStudentIds" to FieldValue.arrayUnion(studentId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            createNotification(
                recipientUid = studentId,
                title = "Course Enrollment Confirmed",
                message = "You have been enrolled in $courseName.",
                eventType = "COURSE_ENROLMENT",
                relatedEntityId = courseId,
                emailStatus = emailStatus,
                emailError = emailError
            )
            recordAuditLog("ADMIN", "STUDENT_ENROLLED", "enrollments/$enrollId", "$studentName enrolled in $courseName")
            Result.success(enrollId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "enrollments")
            Result.failure(e)
        }
    }

    fun observeAssignments(role: UserRole, uid: String): Flow<List<TeacherStudentAssignment>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("teacher_student_assignments")
            UserRole.TEACHER -> db.collection("teacher_student_assignments").whereEqualTo("teacherId", uid)
            UserRole.STUDENT -> db.collection("teacher_student_assignments").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(TeacherStudentAssignment::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun createAssignment(
        teacherId: String,
        teacherName: String,
        studentId: String,
        studentName: String,
        courseId: String,
        courseName: String,
        teacherEmailStatus: String = "NOT_CONFIGURED",
        studentEmailStatus: String = "NOT_CONFIGURED"
    ): Result<String> {
        return try {
            val adminUid = requireUserId()
            val assignId = safeDocId("asg")
            val payload = mapOf(
                "teacherId" to teacherId,
                "teacherName" to teacherName,
                "studentId" to studentId,
                "studentName" to studentName,
                "courseId" to courseId,
                "courseName" to courseName,
                "status" to "ACTIVE",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("teacher_student_assignments").document(assignId).set(payload).await()
            db.collection("courses").document(courseId).update(
                mapOf(
                    "assignedTeacherIds" to FieldValue.arrayUnion(teacherId),
                    "enrolledStudentIds" to FieldValue.arrayUnion(studentId),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()

            // Ensure paired teacher can see the student's hour balance
            val balRef = db.collection("student_hour_balances").document(studentId)
            val balSnap = balRef.get().await()
            if (balSnap.exists()) {
                balRef.update(
                    mapOf(
                        "pairedTeacherIds" to FieldValue.arrayUnion(teacherId),
                        "updatedByUid" to adminUid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                balRef.set(
                    mapOf(
                        "studentId" to studentId,
                        "studentName" to studentName,
                        "creditedMinutes" to 0L,
                        "scheduledMinutes" to 0L,
                        "pairedTeacherIds" to listOf(teacherId),
                        "updatedByUid" to adminUid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Sync pairedUids on user profiles and user_availability docs
            syncUserAndAvailabilityPairing(teacherId, studentId)

            createNotification(
                recipientUid = teacherId,
                title = "New Student Assigned",
                message = "$studentName has been assigned to you for $courseName.",
                eventType = "STUDENT_ASSIGNED",
                relatedEntityId = assignId,
                emailStatus = teacherEmailStatus
            )
            createNotification(
                recipientUid = studentId,
                title = "Teacher Assigned",
                message = "$teacherName has been assigned as your tutor for $courseName.",
                eventType = "TEACHER_ASSIGNED",
                relatedEntityId = assignId,
                emailStatus = studentEmailStatus
            )
            recordAuditLog(
                "ADMIN",
                "TEACHER_STUDENT_ASSIGNED",
                "teacher_student_assignments/$assignId",
                "Assigned $teacherName -> $studentName ($courseName)"
            )
            Result.success(assignId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "teacher_student_assignments")
            Result.failure(e)
        }
    }

    private suspend fun syncUserAndAvailabilityPairing(teacherId: String, studentId: String) {
        try {
            val tUserRef = db.collection("users").document(teacherId)
            if (tUserRef.get().await().exists()) {
                tUserRef.update(
                    mapOf(
                        "pairedUids" to FieldValue.arrayUnion(studentId),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val sUserRef = db.collection("users").document(studentId)
            if (sUserRef.get().await().exists()) {
                sUserRef.update(
                    mapOf(
                        "pairedUids" to FieldValue.arrayUnion(teacherId),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val tRef = db.collection("user_availability").document(teacherId)
            if (tRef.get().await().exists()) {
                tRef.update(
                    mapOf(
                        "pairedUids" to FieldValue.arrayUnion(studentId),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            val sRef = db.collection("user_availability").document(studentId)
            if (sRef.get().await().exists()) {
                sRef.update(
                    mapOf(
                        "pairedUids" to FieldValue.arrayUnion(teacherId),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        } catch (_: Exception) { /* Non-fatal sync */ }
    }

    suspend fun updateAssignmentStatus(assignmentId: String, newStatus: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("teacher_student_assignments").document(assignmentId).update(
                mapOf("status" to newStatus, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            recordAuditLog("ADMIN", "ASSIGNMENT_$newStatus", "teacher_student_assignments/$assignmentId", "Status -> $newStatus")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "teacher_student_assignments/$assignmentId")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Unified User Availability (Teachers & Students)
    // ---------------------------------------------------------
    fun observeUserAvailabilities(role: UserRole, uid: String): Flow<List<UserAvailability>> = flow {
        requireUserId()
        if (role == UserRole.ADMIN) {
            emitAll(
                db.collection("user_availability").snapshots().map { snap ->
                    snap.toObjects(UserAvailability::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                }
            )
        } else {
            val ownFlow = db.collection("user_availability").whereEqualTo("userId", uid).snapshots()
                .map { it.toObjects(UserAvailability::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            val pairedFlow = db.collection("user_availability").whereArrayContains("pairedUids", uid).snapshots()
                .map { it.toObjects(UserAvailability::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            emitAll(
                combine(ownFlow, pairedFlow) { a, b -> (a + b).distinctBy { it.userId } }
            )
        }
    }

    suspend fun saveUserAvailability(
        availability: UserAvailability,
        isAdminSave: Boolean,
        pairedUids: List<String>
    ): Result<Unit> {
        return try {
            requireUserId()
            val ref = db.collection("user_availability").document(availability.userId)
            val existingSnap = ref.get().await()
            if (existingSnap.exists()) {
                val updates = if (isAdminSave) {
                    mutableMapOf<String, Any>(
                        "userName" to availability.userName,
                        "pairedUids" to pairedUids.distinct().take(200),
                        "timeZone" to availability.timeZone,
                        "monday" to availability.monday,
                        "tuesday" to availability.tuesday,
                        "wednesday" to availability.wednesday,
                        "thursday" to availability.thursday,
                        "friday" to availability.friday,
                        "saturday" to availability.saturday,
                        "sunday" to availability.sunday,
                        "requestStatus" to "APPROVED",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                } else {
                    mutableMapOf<String, Any>(
                        "pendingChangeNote" to (availability.pendingChangeNote ?: "Requested availability update"),
                        "requestStatus" to "PENDING_REVIEW",
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                }
                ref.update(updates).await()
            } else {
                val payload = mapOf(
                    "userId" to availability.userId,
                    "userName" to availability.userName,
                    "userRole" to availability.userRole,
                    "pairedUids" to if (isAdminSave) pairedUids.distinct().take(200) else emptyList<String>(),
                    "timeZone" to availability.timeZone,
                    "monday" to availability.monday,
                    "tuesday" to availability.tuesday,
                    "wednesday" to availability.wednesday,
                    "thursday" to availability.thursday,
                    "friday" to availability.friday,
                    "saturday" to availability.saturday,
                    "sunday" to availability.sunday,
                    "pendingChangeNote" to availability.pendingChangeNote?.takeIf { it.isNotBlank() },
                    "requestStatus" to if (isAdminSave) "APPROVED" else "PENDING_REVIEW",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            }
            recordAuditLog(
                if (isAdminSave) "ADMIN" else availability.userRole,
                "AVAILABILITY_UPDATED",
                "user_availability/${availability.userId}",
                if (isAdminSave) "Updated weekly availability for ${availability.userName} (${availability.userRole})" else "Submitted availability change request"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "user_availability/${availability.userId}")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Help Requests (Private Support Desk to Admin)
    // ---------------------------------------------------------
    fun observeHelpRequests(role: UserRole, uid: String): Flow<List<HelpRequest>> = flow {
        requireUserId()
        val query = if (role == UserRole.ADMIN) {
            db.collection("help_requests")
        } else {
            db.collection("help_requests").whereEqualTo("senderUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(HelpRequest::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun submitHelpRequest(
        senderName: String,
        senderRole: String,
        subject: String,
        message: String,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<String> {
        return try {
            val uid = requireUserId()
            require(subject.trim().length in 2..160) { "Subject must be 2–160 characters." }
            require(message.trim().length in 2..2000) { "Message must be 2–2000 characters." }
            val reqId = safeDocId("hlp")
            val payload = mapOf(
                "senderUid" to uid,
                "senderName" to senderName.ifBlank { "Member" },
                "senderRole" to senderRole,
                "subject" to subject.trim(),
                "message" to message.trim(),
                "status" to "OPEN",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("help_requests").document(reqId).set(payload).await()
            createNotification(
                recipientUid = "ADMIN_INBOX",
                title = "Help Request from $senderName ($senderRole)",
                message = "${subject.trim()}: ${message.trim().take(200)}",
                eventType = "HELP_REQUEST",
                relatedEntityId = reqId,
                emailStatus = emailStatus
            )
            recordAuditLog(senderRole, "HELP_REQUEST_SUBMITTED", "help_requests/$reqId", subject.trim())
            Result.success(reqId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "help_requests")
            Result.failure(e)
        }
    }

    suspend fun replyToHelpRequest(
        request: HelpRequest,
        reply: String,
        resolve: Boolean,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            require(reply.trim().length in 2..2000) { "Reply must be 2–2000 characters." }
            val newStatus = if (resolve) "RESOLVED" else "OPEN"
            db.collection("help_requests").document(request.id).update(
                mapOf(
                    "adminReply" to reply.trim(),
                    "status" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            createNotification(
                recipientUid = request.senderUid,
                title = "Admin Replied to Your Help Request",
                message = "Re: ${request.subject} — ${reply.trim().take(240)}",
                eventType = "HELP_REPLY",
                relatedEntityId = request.id,
                emailStatus = emailStatus
            )
            recordAuditLog("ADMIN", "HELP_REQUEST_$newStatus", "help_requests/${request.id}", "Replied to ${request.senderName}")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "help_requests/${request.id}")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Notifications, Announcements, Audit Logs & Global Settings
    // ---------------------------------------------------------
    fun observeNotifications(role: UserRole, uid: String): Flow<List<NotificationItem>> = flow {
        requireUserId()
        val query = if (role == UserRole.ADMIN) {
            db.collection("notifications")
        } else {
            db.collection("notifications").whereEqualTo("recipientUid", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(NotificationItem::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun createNotification(
        recipientUid: String,
        title: String,
        message: String,
        eventType: String,
        relatedEntityId: String? = null,
        emailStatus: String = "NOT_CONFIGURED",
        emailError: String? = null
    ): Result<String> {
        return try {
            val senderUid = requireUserId()
            val notifId = safeDocId("ntf")
            val payload = mapOf(
                "recipientUid" to recipientUid,
                "title" to title.take(160),
                "message" to message.take(1000),
                "eventType" to eventType.take(60),
                "read" to false,
                "emailStatus" to emailStatus,
                "emailError" to emailError?.take(400),
                "relatedEntityId" to relatedEntityId?.take(128),
                "senderUid" to senderUid,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            db.collection("notifications").document(notifId).set(payload).await()
            Result.success(notifId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "notifications")
            Result.failure(e)
        }
    }

    suspend fun markNotificationRead(notificationId: String): Result<Unit> {
        return try {
            requireUserId()
            db.collection("notifications").document(notificationId).update(
                mapOf("read" to true, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "notifications/$notificationId")
            Result.failure(e)
        }
    }

    fun observeAnnouncements(role: UserRole, uid: String): Flow<List<Announcement>> = flow {
        requireUserId()
        if (role == UserRole.ADMIN) {
            emitAll(
                db.collection("announcements").snapshots().map { snap ->
                    snap.toObjects(Announcement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        .sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
            )
        } else {
            val allFlow = db.collection("announcements").whereEqualTo("audience", "ALL").snapshots()
                .map { it.toObjects(Announcement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            val targetedFlow = db.collection("announcements").whereArrayContains("targetUids", uid).snapshots()
                .map { it.toObjects(Announcement::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
            emitAll(
                combine(allFlow, targetedFlow) { a, b ->
                    (a + b).distinctBy { it.id }.sortedByDescending { it.createdAt?.seconds ?: 0L }
                }
            )
        }
    }

    suspend fun publishAnnouncement(
        title: String,
        body: String,
        audience: String,
        courseId: String?,
        courseName: String?,
        authorName: String,
        targetUids: List<String>
    ): Result<String> {
        return try {
            val uid = requireUserId()
            require(title.trim().length in 2..160) { "Title must be 2–160 characters." }
            require(body.trim().length in 2..2000) { "Message body must be 2–2000 characters." }
            val annId = safeDocId("ann")
            val payload = mapOf(
                "title" to title.trim(),
                "body" to body.trim(),
                "audience" to audience,
                "courseId" to courseId?.takeIf { it.isNotBlank() },
                "courseName" to courseName?.takeIf { it.isNotBlank() },
                "authorUid" to uid,
                "authorName" to authorName.ifBlank { "Octave Administrator" },
                "targetUids" to targetUids.distinct().take(500),
                "readByUids" to listOf(uid),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            db.collection("announcements").document(annId).set(payload).await()
            recordAuditLog("ADMIN", "ANNOUNCEMENT_PUBLISHED", "announcements/$annId", "Published '$title' to $audience")
            Result.success(annId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "announcements")
            Result.failure(e)
        }
    }

    suspend fun markAnnouncementRead(announcementId: String): Result<Unit> {
        return try {
            val uid = requireUserId()
            db.collection("announcements").document(announcementId).update(
                mapOf(
                    "readByUids" to FieldValue.arrayUnion(uid),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "announcements/$announcementId")
            Result.failure(e)
        }
    }

    fun observeAuditLogs(): Flow<List<AuditLog>> = flow {
        requireUserId()
        emitAll(
            db.collection("audit_logs").snapshots().map { snap ->
                snap.toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun recordAuditLog(
        actorRole: String,
        action: String,
        affectedRecord: String,
        details: String
    ): Result<Unit> {
        val user = auth.currentUser ?: return Result.success(Unit)
        return try {
            val logId = safeDocId("aud")
            val payload = mapOf(
                "actorUid" to user.uid,
                "actorEmail" to (user.email ?: "unknown@octave.local"),
                "actorRole" to actorRole,
                "action" to action.take(120),
                "affectedRecord" to affectedRecord.take(200),
                "details" to details.take(1000),
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("audit_logs").document(logId).set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "audit_logs")
            Result.failure(e)
        }
    }

    fun observeSettings(): Flow<ApplicationSettings> = flow {
        requireUserId()
        emitAll(
            db.collection("application_settings").document("global")
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(ApplicationSettings::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                            ?: ApplicationSettings()
                    } else {
                        ApplicationSettings()
                    }
                }
                .catch { error ->
                    val fsErr = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (fsErr == null && error is CancellationException) throw error
                    emit(ApplicationSettings())
                }
        )
    }

    suspend fun updateSettings(settings: ApplicationSettings): Result<Unit> {
        return try {
            val uid = requireUserId()
            val ref = db.collection("application_settings").document("global")
            val exists = ref.get().await().exists()
            if (exists) {
                val updates = mutableMapOf<String, Any>(
                    "teacherSchedulingEnabled" to settings.teacherSchedulingEnabled,
                    "defaultSessionDurationMinutes" to settings.defaultSessionDurationMinutes.coerceIn(15L, 240L),
                    "defaultTimeZone" to settings.defaultTimeZone.ifBlank { DEFAULT_TIMEZONE },
                    "reminder24hEnabled" to settings.reminder24hEnabled,
                    "reminder30mEnabled" to settings.reminder30mEnabled,
                    "homeworkMaxFileSizeMb" to settings.homeworkMaxFileSizeMb.coerceIn(1L, 50L),
                    "registrationOpen" to settings.registrationOpen,
                    "teacherAvailabilityRequestsEnabled" to settings.teacherAvailabilityRequestsEnabled,
                    "calendarIntegrationStatus" to settings.calendarIntegrationStatus,
                    "driveIntegrationStatus" to settings.driveIntegrationStatus,
                    "emailIntegrationStatus" to settings.emailIntegrationStatus,
                    "updatedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!settings.appsScriptWebhookUrl.isNullOrBlank()) {
                    updates["appsScriptWebhookUrl"] = settings.appsScriptWebhookUrl.trim().take(500)
                }
                if (!settings.googleCalendarId.isNullOrBlank()) {
                    updates["googleCalendarId"] = settings.googleCalendarId.trim().take(200)
                }
                if (!settings.googleDriveFolderId.isNullOrBlank()) {
                    updates["googleDriveFolderId"] = settings.googleDriveFolderId.trim().take(200)
                }
                if (!settings.lastIntegrationError.isNullOrBlank()) {
                    updates["lastIntegrationError"] = settings.lastIntegrationError.trim().take(500)
                }
                ref.update(updates).await()
            } else {
                val payload = mapOf(
                    "teacherSchedulingEnabled" to settings.teacherSchedulingEnabled,
                    "defaultSessionDurationMinutes" to settings.defaultSessionDurationMinutes.coerceIn(15L, 240L),
                    "defaultTimeZone" to settings.defaultTimeZone.ifBlank { DEFAULT_TIMEZONE },
                    "reminder24hEnabled" to settings.reminder24hEnabled,
                    "reminder30mEnabled" to settings.reminder30mEnabled,
                    "homeworkMaxFileSizeMb" to settings.homeworkMaxFileSizeMb.coerceIn(1L, 50L),
                    "registrationOpen" to settings.registrationOpen,
                    "teacherAvailabilityRequestsEnabled" to settings.teacherAvailabilityRequestsEnabled,
                    "appsScriptWebhookUrl" to settings.appsScriptWebhookUrl?.trim()?.takeIf { it.isNotBlank() },
                    "googleCalendarId" to settings.googleCalendarId?.trim()?.takeIf { it.isNotBlank() },
                    "googleDriveFolderId" to settings.googleDriveFolderId?.trim()?.takeIf { it.isNotBlank() },
                    "calendarIntegrationStatus" to settings.calendarIntegrationStatus,
                    "driveIntegrationStatus" to settings.driveIntegrationStatus,
                    "emailIntegrationStatus" to settings.emailIntegrationStatus,
                    "lastIntegrationError" to settings.lastIntegrationError?.trim()?.takeIf { it.isNotBlank() },
                    "updatedByUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            }
            recordAuditLog("ADMIN", "SETTINGS_UPDATED", "application_settings/global", "Updated application settings")
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "application_settings/global")
            Result.failure(e)
        }
    }
}
