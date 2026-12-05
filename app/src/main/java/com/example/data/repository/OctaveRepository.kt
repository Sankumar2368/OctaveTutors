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
import com.example.data.model.NotificationItem
import com.example.data.model.TeacherAvailability
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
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
        emailOtpVerified: Boolean
    ): Result<Unit> {
        val user = auth.currentUser ?: return Result.failure(IllegalStateException("Not signed in"))
        val uid = user.uid
        val email = user.email ?: return Result.failure(IllegalStateException("Google email unavailable"))
        require(role == UserRole.TEACHER || role == UserRole.STUDENT) { "Public registration is limited to Teacher or Student roles." }
        require(fullName.trim().length in 2..120) { "Full name must be between 2 and 120 characters." }

        return try {
            val payload = mapOf(
                "uid" to uid,
                "email" to email.trim().lowercase(),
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
                relatedEntityId = uid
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
    // Admin User Management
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
        canScheduleSessions: Boolean
    ): Result<String> {
        return try {
            requireUserId()
            require(role == UserRole.TEACHER || role == UserRole.STUDENT) { "Cannot create admin accounts." }
            require(fullName.trim().length in 2..120) { "Name must be 2–120 characters." }
            require(email.trim().contains("@")) { "Valid email address required." }
            val newId = safeDocId(if (role == UserRole.TEACHER) "tch" else "stu")
            val payload = mapOf(
                "uid" to newId,
                "email" to email.trim().lowercase(),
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

            db.collection("users").document(newId).set(payload).await()
            recordAuditLog("ADMIN", "USER_CREATED", "users/$newId", "Created ${role.name} ${fullName.trim()}")
            Result.success(newId)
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
                relatedEntityId = targetUid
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
    // Courses
    // ---------------------------------------------------------
    fun observeCourses(role: UserRole, uid: String): Flow<List<Course>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("courses")
            UserRole.TEACHER -> db.collection("courses").whereEqualTo("status", "ACTIVE")
            UserRole.STUDENT -> db.collection("courses").whereEqualTo("status", "ACTIVE")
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
        courseName: String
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
                relatedEntityId = courseId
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
        courseName: String
    ): Result<String> {
        return try {
            requireUserId()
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
            createNotification(
                recipientUid = teacherId,
                title = "New Student Assigned",
                message = "$studentName has been assigned to you for $courseName.",
                eventType = "STUDENT_ASSIGNED",
                relatedEntityId = assignId
            )
            createNotification(
                recipientUid = studentId,
                title = "Teacher Assigned",
                message = "$teacherName has been assigned as your tutor for $courseName.",
                eventType = "TEACHER_ASSIGNED",
                relatedEntityId = assignId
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
    // Teacher Availability
    // ---------------------------------------------------------
    fun observeTeacherAvailability(role: UserRole, uid: String): Flow<List<TeacherAvailability>> = flow {
        requireUserId()
        val query = if (role == UserRole.ADMIN) {
            db.collection("teacher_availability")
        } else {
            db.collection("teacher_availability").whereEqualTo("teacherId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(TeacherAvailability::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            }
        )
    }

    suspend fun saveTeacherAvailability(
        availability: TeacherAvailability,
        isAdminSave: Boolean
    ): Result<Unit> {
        return try {
            requireUserId()
            val ref = db.collection("teacher_availability").document(availability.teacherId)
            val existingSnap = ref.get().await()
            if (existingSnap.exists()) {
                val updates = if (isAdminSave) {
                    mutableMapOf<String, Any>(
                        "teacherName" to availability.teacherName,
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
                    "teacherId" to availability.teacherId,
                    "teacherName" to availability.teacherName,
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
                if (isAdminSave) "ADMIN" else "TEACHER",
                "AVAILABILITY_UPDATED",
                "teacher_availability/${availability.teacherId}",
                if (isAdminSave) "Updated weekly availability for ${availability.teacherName}" else "Submitted availability change request"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "teacher_availability/${availability.teacherId}")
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
