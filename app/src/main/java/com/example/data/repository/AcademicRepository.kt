package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.AttendanceRecord
import com.example.data.model.ChatMessage
import com.example.data.model.ClassSession
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.Homework
import com.example.data.model.SessionNote
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class AcademicRepository(
    private val db: FirebaseFirestore,
    private val octaveRepository: OctaveRepository,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context, octaveRepository: OctaveRepository) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        ),
        octaveRepository
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")

    private fun safeDocId(prefix: String): String =
        "${prefix}_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    // ---------------------------------------------------------
    // Class Sessions (Direct Schedule & Student Dual-Approval Requests)
    // ---------------------------------------------------------
    fun observeSessions(role: UserRole, uid: String): Flow<List<ClassSession>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("sessions")
            UserRole.TEACHER -> db.collection("sessions").whereEqualTo("teacherId", uid)
            UserRole.STUDENT -> db.collection("sessions").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(ClassSession::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.startEpochMillis }
            }
        )
    }

    suspend fun createSession(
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
        startEpochMillis: Long,
        endEpochMillis: Long,
        timeZone: String,
        topic: String,
        createdByRole: UserRole,
        status: String = "SCHEDULED",
        teacherApproved: Boolean = true,
        adminApproved: Boolean = true,
        meetUrl: String? = null,
        calendarEventId: String? = null,
        meetStatus: String = "NOT_CONFIGURED",
        meetError: String? = null,
        studentEmailStatus: String = "NOT_CONFIGURED",
        teacherEmailStatus: String = "NOT_CONFIGURED",
        adminEmailStatus: String = "NOT_CONFIGURED"
    ): Result<String> {
        return try {
            val uid = requireUserId()
            require(title.trim().length in 2..160) { "Session title must be 2–160 characters." }
            require(endEpochMillis > startEpochMillis) { "End time must be after start time." }
            val sessionId = safeDocId("ses")
            val payload = mapOf(
                "title" to title.trim(),
                "studentId" to studentId,
                "studentName" to studentName,
                "teacherId" to teacherId,
                "teacherName" to teacherName,
                "courseId" to courseId,
                "courseName" to courseName,
                "sessionDate" to sessionDate,
                "startTime" to startTime,
                "endTime" to endTime,
                "startEpochMillis" to startEpochMillis,
                "endEpochMillis" to endEpochMillis,
                "timeZone" to timeZone.ifBlank { DEFAULT_TIMEZONE },
                "topic" to topic.trim().take(500),
                "meetUrl" to meetUrl?.takeIf { it.isNotBlank() },
                "calendarEventId" to calendarEventId?.takeIf { it.isNotBlank() },
                "meetStatus" to meetStatus,
                "meetError" to meetError?.take(400),
                "status" to status,
                "teacherApproved" to teacherApproved,
                "adminApproved" to adminApproved,
                "createdByUid" to uid,
                "createdByRole" to createdByRole.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("sessions").document(sessionId).set(payload).await()

            if (createdByRole == UserRole.STUDENT) {
                octaveRepository.createNotification(
                    recipientUid = teacherId,
                    title = "Student Session Request",
                    message = "$studentName requested '$title' on $sessionDate ($startTime–$endTime). Teacher & Admin approval required.",
                    eventType = "SESSION_REQUESTED",
                    relatedEntityId = sessionId,
                    emailStatus = teacherEmailStatus
                )
                octaveRepository.createNotification(
                    recipientUid = "ADMIN_INBOX",
                    title = "Student Session Request",
                    message = "$studentName requested '$title' with $teacherName on $sessionDate ($startTime–$endTime).",
                    eventType = "SESSION_REQUESTED",
                    relatedEntityId = sessionId,
                    emailStatus = adminEmailStatus
                )
            } else {
                octaveRepository.createNotification(
                    recipientUid = studentId,
                    title = "New Class Scheduled",
                    message = "$title with $teacherName on $sessionDate ($startTime–$endTime $timeZone).",
                    eventType = "SESSION_SCHEDULED",
                    relatedEntityId = sessionId,
                    emailStatus = studentEmailStatus
                )
                octaveRepository.createNotification(
                    recipientUid = teacherId,
                    title = "Session Scheduled",
                    message = "$title with $studentName on $sessionDate ($startTime–$endTime $timeZone).",
                    eventType = "SESSION_SCHEDULED",
                    relatedEntityId = sessionId,
                    emailStatus = teacherEmailStatus
                )
            }
            octaveRepository.recordAuditLog(
                createdByRole.name,
                if (createdByRole == UserRole.STUDENT) "SESSION_REQUESTED" else "SESSION_CREATED",
                "sessions/$sessionId",
                "$title ($sessionDate $startTime-$endTime)"
            )
            Result.success(sessionId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "sessions")
            Result.failure(e)
        }
    }

    suspend fun approveSessionRequest(
        session: ClassSession,
        approverRole: UserRole,
        promoteToScheduled: Boolean,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (approverRole == UserRole.ADMIN) {
                updates["adminApproved"] = true
            } else if (approverRole == UserRole.TEACHER) {
                updates["teacherApproved"] = true
            }
            if (promoteToScheduled) {
                updates["status"] = "SCHEDULED"
            }
            db.collection("sessions").document(session.id).update(updates).await()

            if (promoteToScheduled) {
                octaveRepository.createNotification(
                    recipientUid = session.studentId,
                    title = "Session Request Approved!",
                    message = "Both Teacher and Admin approved '${session.title}' on ${session.sessionDate} (${session.startTime}–${session.endTime}).",
                    eventType = "SESSION_APPROVED",
                    relatedEntityId = session.id,
                    emailStatus = emailStatus
                )
                octaveRepository.createNotification(
                    recipientUid = session.teacherId,
                    title = "Session Confirmed",
                    message = "'${session.title}' with ${session.studentName} on ${session.sessionDate} is now SCHEDULED.",
                    eventType = "SESSION_APPROVED",
                    relatedEntityId = session.id,
                    emailStatus = emailStatus
                )
            } else {
                val waitingFor = if (approverRole == UserRole.TEACHER) "Admin" else "Teacher"
                octaveRepository.createNotification(
                    recipientUid = session.studentId,
                    title = "${approverRole.name.lowercase().replaceFirstChar { it.uppercase() }} Approved Your Session",
                    message = "'${session.title}' on ${session.sessionDate} is now awaiting $waitingFor approval.",
                    eventType = "SESSION_PARTIAL_APPROVAL",
                    relatedEntityId = session.id,
                    emailStatus = emailStatus
                )
            }
            octaveRepository.recordAuditLog(
                approverRole.name,
                if (promoteToScheduled) "SESSION_FULLY_APPROVED" else "SESSION_PARTIALLY_APPROVED",
                "sessions/${session.id}",
                "${session.title} approved by ${approverRole.name}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "sessions/${session.id}")
            Result.failure(e)
        }
    }

    suspend fun updateSessionStatus(
        session: ClassSession,
        newStatus: String,
        actorRole: UserRole,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            db.collection("sessions").document(session.id).update(
                mapOf(
                    "status" to newStatus,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            val eventType = if (newStatus == "CANCELLED") "SESSION_CANCELLED" else "SESSION_RESCHEDULED"
            octaveRepository.createNotification(
                recipientUid = session.studentId,
                title = "Session ${newStatus.lowercase().replaceFirstChar { it.uppercase() }}",
                message = "${session.title} on ${session.sessionDate} is now ${newStatus.replace("_", " ")}.",
                eventType = eventType,
                relatedEntityId = session.id,
                emailStatus = emailStatus
            )
            octaveRepository.recordAuditLog(
                actorRole.name,
                "SESSION_$newStatus",
                "sessions/${session.id}",
                "${session.title} -> $newStatus"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "sessions/${session.id}")
            Result.failure(e)
        }
    }

    suspend fun updateSessionMeetData(
        sessionId: String,
        meetUrl: String?,
        calendarEventId: String?,
        meetStatus: String,
        meetError: String?
    ): Result<Unit> {
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "meetStatus" to meetStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!meetUrl.isNullOrBlank()) updates["meetUrl"] = meetUrl
            if (!calendarEventId.isNullOrBlank()) updates["calendarEventId"] = calendarEventId
            if (!meetError.isNullOrBlank()) updates["meetError"] = meetError.take(400)
            db.collection("sessions").document(sessionId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "sessions/$sessionId")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Paired Teacher-Student Chat (Admin Oversight)
    // ---------------------------------------------------------
    fun observeChatMessages(role: UserRole, uid: String): Flow<List<ChatMessage>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("chat_messages")
            UserRole.TEACHER -> db.collection("chat_messages").whereEqualTo("teacherId", uid)
            UserRole.STUDENT -> db.collection("chat_messages").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(ChatMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedBy { it.createdAt?.seconds ?: Long.MAX_VALUE }
            }
        )
    }

    suspend fun sendChatMessage(
        assignment: TeacherStudentAssignment,
        sender: UserAccount,
        body: String
    ): Result<String> {
        return try {
            val uid = requireUserId()
            val trimmed = body.trim()
            require(trimmed.length in 1..1500) { "Message must be between 1 and 1500 characters." }
            val msgId = safeDocId("msg")
            val payload = mapOf(
                "assignmentId" to assignment.id,
                "teacherId" to assignment.teacherId,
                "teacherName" to assignment.teacherName,
                "studentId" to assignment.studentId,
                "studentName" to assignment.studentName,
                "courseName" to assignment.courseName,
                "senderUid" to uid,
                "senderName" to sender.fullName.ifBlank { "Member" },
                "senderRole" to sender.role,
                "body" to trimmed,
                "createdAt" to FieldValue.serverTimestamp()
            )
            db.collection("chat_messages").document(msgId).set(payload).await()
            Result.success(msgId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "chat_messages")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Homework
    // ---------------------------------------------------------
    fun observeHomework(role: UserRole, uid: String): Flow<List<Homework>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("homework")
            UserRole.TEACHER -> db.collection("homework").whereEqualTo("teacherId", uid)
            UserRole.STUDENT -> db.collection("homework").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(Homework::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.createdAt?.seconds ?: 0L }
            }
        )
    }

    suspend fun createHomework(
        title: String,
        instructions: String,
        courseId: String,
        courseName: String,
        teacherId: String,
        teacherName: String,
        studentId: String,
        studentName: String,
        dueDate: String,
        dueEpochMillis: Long,
        maxMarks: Long,
        attachmentName: String?,
        attachmentDriveId: String?,
        actorRole: UserRole,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<String> {
        return try {
            requireUserId()
            require(title.trim().length in 2..160) { "Homework title must be 2–160 characters." }
            require(maxMarks in 1L..1000L) { "Max marks must be between 1 and 1000." }
            val hwId = safeDocId("hw")
            val payload = mapOf(
                "title" to title.trim(),
                "instructions" to instructions.trim().take(2000),
                "courseId" to courseId,
                "courseName" to courseName,
                "teacherId" to teacherId,
                "teacherName" to teacherName,
                "studentId" to studentId,
                "studentName" to studentName,
                "dueDate" to dueDate,
                "dueEpochMillis" to dueEpochMillis,
                "attachmentName" to attachmentName?.takeIf { it.isNotBlank() },
                "attachmentDriveId" to attachmentDriveId?.takeIf { it.isNotBlank() },
                "status" to "ASSIGNED",
                "maxMarks" to maxMarks,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }
            db.collection("homework").document(hwId).set(payload).await()
            octaveRepository.createNotification(
                recipientUid = studentId,
                title = "New Homework Assigned",
                message = "$title ($courseName) is due on $dueDate.",
                eventType = "HOMEWORK_ASSIGNED",
                relatedEntityId = hwId,
                emailStatus = emailStatus
            )
            octaveRepository.recordAuditLog(
                actorRole.name,
                "HOMEWORK_ASSIGNED",
                "homework/$hwId",
                "Assigned '$title' to $studentName"
            )
            Result.success(hwId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "homework")
            Result.failure(e)
        }
    }

    suspend fun submitHomework(
        homework: Homework,
        fileName: String,
        fileType: String,
        fileSizeBytes: Long,
        driveFileId: String?,
        submissionNotes: String,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            require(fileName.isNotBlank()) { "Please select a document or image to submit." }
            val updates = mutableMapOf<String, Any>(
                "submissionFileName" to fileName.take(200),
                "submissionFileType" to fileType.take(100),
                "submissionFileSizeBytes" to fileSizeBytes.coerceIn(0L, 52428800L),
                "submissionNotes" to submissionNotes.trim().take(1200),
                "status" to "SUBMITTED",
                "submittedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!driveFileId.isNullOrBlank()) {
                updates["submissionDriveFileId"] = driveFileId.take(250)
            }
            db.collection("homework").document(homework.id).update(updates).await()
            octaveRepository.createNotification(
                recipientUid = homework.teacherId,
                title = "Homework Submitted",
                message = "${homework.studentName} submitted '${homework.title}' ($fileName).",
                eventType = "HOMEWORK_SUBMITTED",
                relatedEntityId = homework.id,
                emailStatus = emailStatus
            )
            octaveRepository.recordAuditLog(
                "STUDENT",
                "HOMEWORK_SUBMITTED",
                "homework/${homework.id}",
                "Submitted $fileName"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "homework/${homework.id}")
            Result.failure(e)
        }
    }

    suspend fun reviewHomework(
        homework: Homework,
        newStatus: String,
        marks: Long?,
        feedback: String,
        actorRole: UserRole,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "teacherFeedback" to feedback.trim().take(1500),
                "reviewedAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (marks != null) {
                updates["marks"] = marks.coerceIn(0L, homework.maxMarks)
            }
            db.collection("homework").document(homework.id).update(updates).await()
            octaveRepository.createNotification(
                recipientUid = homework.studentId,
                title = "Homework Reviewed",
                message = "'${homework.title}' marked as ${newStatus.replace("_", " ")}. ${feedback.take(100)}",
                eventType = "FEEDBACK_AVAILABLE",
                relatedEntityId = homework.id,
                emailStatus = emailStatus
            )
            octaveRepository.recordAuditLog(
                actorRole.name,
                "HOMEWORK_REVIEWED",
                "homework/${homework.id}",
                "Status: $newStatus, Marks: ${marks ?: "-"}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "homework/${homework.id}")
            Result.failure(e)
        }
    }

    // ---------------------------------------------------------
    // Attendance & Session Notes
    // ---------------------------------------------------------
    fun observeAttendance(role: UserRole, uid: String): Flow<List<AttendanceRecord>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("attendance")
            UserRole.TEACHER -> db.collection("attendance").whereEqualTo("teacherId", uid)
            UserRole.STUDENT -> db.collection("attendance").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(AttendanceRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.sessionDate }
            }
        )
    }

    suspend fun recordAttendance(
        session: ClassSession,
        status: String,
        remarks: String?,
        actorRole: UserRole
    ): Result<Unit> {
        return try {
            val uid = requireUserId()
            val ref = db.collection("attendance").document(session.id)
            if (ref.get().await().exists()) {
                val updates = mutableMapOf<String, Any>(
                    "status" to status,
                    "recordedByUid" to uid,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (!remarks.isNullOrBlank()) updates["remarks"] = remarks.trim().take(500)
                ref.update(updates).await()
            } else {
                val payload = mapOf(
                    "sessionId" to session.id,
                    "sessionTitle" to session.title,
                    "sessionDate" to session.sessionDate,
                    "courseId" to session.courseId,
                    "courseName" to session.courseName,
                    "teacherId" to session.teacherId,
                    "teacherName" to session.teacherName,
                    "studentId" to session.studentId,
                    "studentName" to session.studentName,
                    "status" to status,
                    "remarks" to remarks?.trim()?.takeIf { it.isNotBlank() },
                    "recordedByUid" to uid,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }
                ref.set(payload).await()
            }
            octaveRepository.recordAuditLog(
                actorRole.name,
                "ATTENDANCE_RECORDED",
                "attendance/${session.id}",
                "${session.studentName} marked $status for ${session.sessionDate}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "attendance/${session.id}")
            Result.failure(e)
        }
    }

    fun observeSessionNotes(role: UserRole, uid: String): Flow<List<SessionNote>> = flow {
        requireUserId()
        val query = when (role) {
            UserRole.ADMIN -> db.collection("session_notes")
            UserRole.TEACHER -> db.collection("session_notes").whereEqualTo("teacherId", uid)
            UserRole.STUDENT -> db.collection("session_notes").whereEqualTo("studentId", uid)
        }
        emitAll(
            query.snapshots().map { snap ->
                snap.toObjects(SessionNote::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    .sortedByDescending { it.sessionDate }
            }
        )
    }

    suspend fun saveSessionNote(
        session: ClassSession,
        topicCovered: String,
        conceptsExplained: String,
        studentUnderstanding: String,
        areasForImprovement: String,
        nextSessionObjectives: String,
        homeworkRecommendations: String,
        actorRole: UserRole
    ): Result<Unit> {
        return try {
            requireUserId()
            require(topicCovered.trim().length in 2..500) { "Topic covered must be 2–500 characters." }
            val ref = db.collection("session_notes").document(session.id)
            if (ref.get().await().exists()) {
                ref.update(
                    mapOf(
                        "topicCovered" to topicCovered.trim(),
                        "conceptsExplained" to conceptsExplained.trim().take(1200),
                        "studentUnderstanding" to studentUnderstanding,
                        "areasForImprovement" to areasForImprovement.trim().take(1000),
                        "nextSessionObjectives" to nextSessionObjectives.trim().take(1000),
                        "homeworkRecommendations" to homeworkRecommendations.trim().take(1000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val payload = mapOf(
                    "sessionId" to session.id,
                    "sessionTitle" to session.title,
                    "sessionDate" to session.sessionDate,
                    "courseId" to session.courseId,
                    "courseName" to session.courseName,
                    "teacherId" to session.teacherId,
                    "teacherName" to session.teacherName,
                    "studentId" to session.studentId,
                    "studentName" to session.studentName,
                    "topicCovered" to topicCovered.trim(),
                    "conceptsExplained" to conceptsExplained.trim().take(1200),
                    "studentUnderstanding" to studentUnderstanding,
                    "areasForImprovement" to areasForImprovement.trim().take(1000),
                    "nextSessionObjectives" to nextSessionObjectives.trim().take(1000),
                    "homeworkRecommendations" to homeworkRecommendations.trim().take(1000),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                ref.set(payload).await()
            }
            octaveRepository.recordAuditLog(
                actorRole.name,
                "SESSION_NOTE_SAVED",
                "session_notes/${session.id}",
                "Saved post-session notes for ${session.title}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "session_notes/${session.id}")
            Result.failure(e)
        }
    }
}
