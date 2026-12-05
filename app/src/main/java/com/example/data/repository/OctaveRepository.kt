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
import com.example.data.model.Enrollment
import com.example.data.model.HelpRequest
import com.example.data.model.NotificationItem
import com.example.data.model.StudentHourBalance
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UserAccount
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.emailHashKey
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
    // Current User & Admin Bootstrap
    // ---------------------------------------------------------
    fun observeUserAccount(uid: String): Flow<UserAccount?> =
        db.collection("users").document(uid)
            .snapshots()
            .map { snapshot ->
                if (snapshot.exists()) {
                    snapshot.toObject(UserAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                } else null
            }

    suspend fun bootstrapAdminIfAuthorized(): Result<Boolean> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val email = user.email?.trim()?.lowercase() ?: return Result.success(false)
        if (!isAuthorizedAdminEmail(email) || !user.isEmailVerified) {
            return Result.success(false)
        }
        val uid = user.uid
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
                        "preferredTimeZone" to DEFAULT_TIMEZONE,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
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
                        "defaultTimeZone" to DEFAULT_TIMEZONE,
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
            // Duplicate email check via hashed email_registry
            val hash = emailHashKey(email)
            val regRef = db.collection("email_registry").document(hash)
            val regSnap = regRef.get().await()
            if (regSnap.exists() && regSnap.getString("uid") != uid) {
                return Result.failure(
                    IllegalStateException("An account with this email ($email) already exists. Duplicate accounts are not permitted.")
                )
            }

            if (!regSnap.exists()) {
                regRef.set(
                    mapOf(
                        "uid" to uid,
                        "role" to role.name,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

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
                "canScheduleSessions" to false,
                "preferredTimeZone" to DEFAULT_TIMEZONE,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("users").document(uid).set(payload).await()
            createNotification(
                recipientUid = "ADMIN_INBOX",
                title = "New ${role.name.lowercase().replaceFirstChar { it.uppercase() }} Registration",
                message = "${fullName.trim()} ($email) applied as ${role.name} and is awaiting approval.",
                eventType = "REGISTRATION_RECEIVED",
                relatedEntityId = uid,
                emailStatus = adminEmailStatus,
                emailError = adminEmailError
            )
            recordAuditLog(
                actorRole = role.name,
                action = "REGISTRATION_SUBMITTED",
                affectedRecord = "users/$uid",
                details = "Submitted ${role.name} registration (OTP verified: $emailOtpVerified)"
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
        preferredTimeZone: String
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            require(fullName.trim().length in 2..120) { "Full name must be 2–120 characters." }
            val updates = mutableMapOf<String, Any>(
                "fullName" to fullName.trim(),
                "preferredTimeZone" to preferredTimeZone.ifBlank { DEFAULT_TIMEZONE },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!parentEmail.isNullOrBlank()) updates["parentEmail"] = parentEmail.trim().take(200)
            if (!courseInterest.isNullOrBlank()) updates["courseInterest"] = courseInterest.trim().take(200)
            if (!subjectExpertise.isNullOrBlank()) updates["subjectExpertise"] = subjectExpertise.trim().take(200)
            if (!bio.isNullOrBlank()) updates["bio"] = bio.trim().take(600)
            db.collection("users").document(uid).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/${auth.currentUser?.uid}")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Admin User Management (with Duplicate Email Check)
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

    suspend fun adminCreateUser(
        role: UserRole,
        fullName: String,
        email: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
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
                "canScheduleSessions" to (role == UserRole.TEACHER && canScheduleSessions),
                "preferredTimeZone" to DEFAULT_TIMEZONE,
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
    // Student Hour Credits & Balances (Admin-Only Credits)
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
            require(addMinutes != 0L) { "Please enter non-zero hours to credit." }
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
                newCredited = addMinutes.coerceIn(0L, 600000L)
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
            createNotification(
                recipientUid = studentId,
                title = "Study Hours Credited",
                message = "Administrator updated your credited study balance to ${newCredited / 60.0} hour(s).",
                eventType = "HOURS_CREDITED",
                relatedEntityId = studentId,
                emailStatus = emailStatus,
                emailError = emailError
            )
            recordAuditLog(
                "ADMIN",
                "STUDENT_HOURS_CREDITED",
                "student_hour_balances/$studentId",
                "Updated $studentName credited balance by ${addMinutes / 60.0}h (total ${newCredited / 60.0}h)"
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

            // Sync pairedUids on user_availability docs if they exist
            syncAvailabilityPairing(teacherId, studentId)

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

    private suspend fun syncAvailabilityPairing(teacherId: String, studentId: String) {
        try {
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
