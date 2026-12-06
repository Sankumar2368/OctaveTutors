package com.example.data.repository

import android.content.Context
import com.example.R
import com.example.data.firestore.OperationType
import com.example.data.firestore.handleFirestoreError
import com.example.data.model.AttendanceRecord
import com.example.data.model.ChatMessage
import com.example.data.model.ClassSession
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.FeedbackMood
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
    // Class Sessions (Scheduling, Approvals, Reschedule/Suspend/Cancel Remarks, Smiley Feedback)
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
        studentApproved: Boolean = true,
        isOutOfAvailability: Boolean = false,
        statusRemarks: String? = null,
        recurrenceGroupId: String? = null,
        meetUrl: String? = null,
        calendarEventId: String? = null,
        meetStatus: String = "NOT_CONFIGURED",
        meetError: String? = null,
        studentEmailStatus: String = "NOT_CONFIGURED",
        teacherEmailStatus: String = "NOT_CONFIGURED",
        adminEmailStatus: String = "NOT_CONFIGURED",
        sendNotifications: Boolean = true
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
                "studentApproved" to studentApproved,
                "isOutOfAvailability" to isOutOfAvailability,
                "statusRemarks" to statusRemarks?.trim()?.takeIf { it.isNotBlank() }?.take(500),
                "recurrenceGroupId" to recurrenceGroupId?.takeIf { it.isNotBlank() },
                "createdByUid" to uid,
                "createdByRole" to createdByRole.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }

            db.collection("sessions").document(sessionId).set(payload).await()

            if (sendNotifications) {
                when {
                    createdByRole == UserRole.STUDENT -> {
                        octaveRepository.createNotification(
                            recipientUid = teacherId,
                            title = "Student Session Request",
                            message = "$studentName requested '$title' on $sessionDate ($startTime–$endTime $timeZone). Teacher & Admin approval required.",
                            eventType = "SESSION_REQUESTED",
                            relatedEntityId = sessionId,
                            emailStatus = teacherEmailStatus
                        )
                        octaveRepository.createNotification(
                            recipientUid = "ADMIN_INBOX",
                            title = "Student Session Request",
                            message = "$studentName requested '$title' with $teacherName on $sessionDate ($startTime–$endTime $timeZone).",
                            eventType = "SESSION_REQUESTED",
                            relatedEntityId = sessionId,
                            emailStatus = adminEmailStatus
                        )
                    }
                    status == "PENDING_CONFIRMATION" -> {
                        val noteSuffix = if (isOutOfAvailability) " (Out-of-availability override — confirmation required)" else " (Awaiting Admin/Participant approval)"
                        octaveRepository.createNotification(
                            recipientUid = studentId,
                            title = "Session Proposed — Confirmation Required",
                            message = "$title with $teacherName on $sessionDate ($startTime–$endTime $timeZone)$noteSuffix.",
                            eventType = "SESSION_PROPOSED",
                            relatedEntityId = sessionId,
                            emailStatus = studentEmailStatus
                        )
                        octaveRepository.createNotification(
                            recipientUid = teacherId,
                            title = "Session Proposed — Pending Confirmation",
                            message = "$title with $studentName on $sessionDate ($startTime–$endTime $timeZone)$noteSuffix.",
                            eventType = "SESSION_PROPOSED",
                            relatedEntityId = sessionId,
                            emailStatus = teacherEmailStatus
                        )
                        if (!adminApproved) {
                            octaveRepository.createNotification(
                                recipientUid = "ADMIN_INBOX",
                                title = "Teacher Session Requires Admin Approval",
                                message = "$teacherName scheduled '$title' with $studentName on $sessionDate ($startTime–$endTime $timeZone).",
                                eventType = "SESSION_APPROVAL_NEEDED",
                                relatedEntityId = sessionId,
                                emailStatus = adminEmailStatus
                            )
                        }
                    }
                    else -> {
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
                }
            }
            octaveRepository.recordAuditLog(
                createdByRole.name,
                if (createdByRole == UserRole.STUDENT) "SESSION_REQUESTED" else "SESSION_CREATED",
                "sessions/$sessionId",
                "$title ($sessionDate $startTime-$endTime $timeZone, status=$status, outOfAvail=$isOutOfAvailability)"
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
            when (approverRole) {
                UserRole.ADMIN -> updates["adminApproved"] = true
                UserRole.TEACHER -> updates["teacherApproved"] = true
                UserRole.STUDENT -> updates["studentApproved"] = true
            }
            if (promoteToScheduled) {
                updates["status"] = "SCHEDULED"
            }
            db.collection("sessions").document(session.id).update(updates).await()

            if (promoteToScheduled) {
                octaveRepository.createNotification(
                    recipientUid = session.studentId,
                    title = "Class Session Confirmed!",
                    message = "'${session.title}' on ${session.sessionDate} (${session.startTime}–${session.endTime} ${session.timeZone}) is now confirmed and SCHEDULED.",
                    eventType = "SESSION_APPROVED",
                    relatedEntityId = session.id,
                    emailStatus = emailStatus
                )
                octaveRepository.createNotification(
                    recipientUid = session.teacherId,
                    title = "Class Session Confirmed",
                    message = "'${session.title}' with ${session.studentName} on ${session.sessionDate} is now SCHEDULED.",
                    eventType = "SESSION_APPROVED",
                    relatedEntityId = session.id,
                    emailStatus = emailStatus
                )
            } else {
                val targetRecipient = if (approverRole == UserRole.STUDENT) session.teacherId else session.studentId
                octaveRepository.createNotification(
                    recipientUid = targetRecipient,
                    title = "${approverRole.name.lowercase().replaceFirstChar { it.uppercase() }} Confirmed Session",
                    message = "'${session.title}' on ${session.sessionDate} was confirmed by ${approverRole.name} and awaits remaining approval.",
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

    /**
     * Requirement 11: Schedule session must have option to reschedule, suspend, and cancel
     * and require remarks for any status change.
     */
    suspend fun updateSessionStatus(
        session: ClassSession,
        newStatus: String,
        actorRole: UserRole,
        remarks: String? = null,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            if (newStatus in listOf("CANCELLED", "SUSPENDED", "RESCHEDULED") && actorRole != UserRole.STUDENT) {
                require(!remarks.isNullOrBlank()) { "Remarks are required when marking a session as $newStatus." }
            }
            val updates = mutableMapOf<String, Any>(
                "status" to newStatus,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!remarks.isNullOrBlank()) {
                updates["statusRemarks"] = remarks.trim().take(500)
            }
            db.collection("sessions").document(session.id).update(updates).await()

            val remarksText = if (!remarks.isNullOrBlank()) " Remarks: ${remarks.trim()}" else ""
            val eventType = when (newStatus) {
                "CANCELLED" -> "SESSION_CANCELLED"
                "SUSPENDED" -> "SESSION_SUSPENDED"
                "COMPLETED" -> "SESSION_COMPLETED"
                else -> "SESSION_STATUS_CHANGED"
            }
            octaveRepository.createNotification(
                recipientUid = session.studentId,
                title = "Session ${newStatus.lowercase().replaceFirstChar { it.uppercase() }}",
                message = "'${session.title}' on ${session.sessionDate} is now ${newStatus.replace("_", " ")}.$remarksText",
                eventType = eventType,
                relatedEntityId = session.id,
                emailStatus = emailStatus
            )
            if (actorRole != UserRole.TEACHER) {
                octaveRepository.createNotification(
                    recipientUid = session.teacherId,
                    title = "Session ${newStatus.lowercase().replaceFirstChar { it.uppercase() }}",
                    message = "'${session.title}' with ${session.studentName} on ${session.sessionDate} is now ${newStatus.replace("_", " ")}.$remarksText",
                    eventType = eventType,
                    relatedEntityId = session.id,
                    emailStatus = emailStatus
                )
            }
            octaveRepository.recordAuditLog(
                actorRole.name,
                "SESSION_$newStatus",
                "sessions/${session.id}",
                "${session.title} -> $newStatus ($remarksText)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "sessions/${session.id}")
            Result.failure(e)
        }
    }

    /**
     * Requirement 11: Reschedule a session to a new date/time with mandatory remarks.
     */
    suspend fun rescheduleSessionWithRemarks(
        session: ClassSession,
        newDate: String,
        newStartTime: String,
        newEndTime: String,
        newStartEpochMillis: Long,
        newEndEpochMillis: Long,
        newTimeZone: String,
        remarks: String,
        actorRole: UserRole,
        emailStatus: String = "NOT_CONFIGURED"
    ): Result<Unit> {
        return try {
            requireUserId()
            require(remarks.trim().isNotBlank()) { "Remarks are required to reschedule a session." }
            require(newEndEpochMillis > newStartEpochMillis) { "End time must be after start time." }

            val updates = mapOf(
                "sessionDate" to newDate,
                "startTime" to newStartTime,
                "endTime" to newEndTime,
                "startEpochMillis" to newStartEpochMillis,
                "endEpochMillis" to newEndEpochMillis,
                "timeZone" to newTimeZone.ifBlank { session.timeZone },
                "status" to if (actorRole == UserRole.TEACHER && !session.adminApproved) "PENDING_CONFIRMATION" else "RESCHEDULED",
                "statusRemarks" to remarks.trim().take(500),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            db.collection("sessions").document(session.id).update(updates).await()

            val msg = "'${session.title}' has been rescheduled to $newDate ($newStartTime–$newEndTime $newTimeZone). Remarks: ${remarks.trim()}"
            octaveRepository.createNotification(
                recipientUid = session.studentId,
                title = "Class Rescheduled",
                message = msg,
                eventType = "SESSION_RESCHEDULED",
                relatedEntityId = session.id,
                emailStatus = emailStatus
            )
            octaveRepository.createNotification(
                recipientUid = session.teacherId,
                title = "Class Rescheduled",
                message = msg,
                eventType = "SESSION_RESCHEDULED",
                relatedEntityId = session.id,
                emailStatus = emailStatus
            )
            octaveRepository.recordAuditLog(
                actorRole.name,
                "SESSION_RESCHEDULED",
                "sessions/${session.id}",
                "Rescheduled ${session.title} to $newDate $newStartTime-$newEndTime — Remarks: ${remarks.trim()}"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "sessions/${session.id}")
            Result.failure(e)
        }
    }

    /**
     * Requirement 13: Post-class smiley feedback (Sad 😞, Normal 😐, Happy 😊) from Student to Teacher
     * and Teacher to Student, updating the Teacher's rating out of 5.
     */
    suspend fun submitSessionFeedback(
        session: ClassSession,
        actorRole: UserRole,
        mood: FeedbackMood,
        comment: String?
    ): Result<Unit> {
        return try {
            requireUserId()
            require(session.status == "COMPLETED") { "Feedback can only be submitted after the class is completed." }

            val updates = mutableMapOf<String, Any>(
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (actorRole == UserRole.STUDENT) {
                val alreadyRated = session.studentFeedbackScore != null
                updates["studentFeedbackMood"] = mood.name
                updates["studentFeedbackScore"] = mood.scoreOutOf5
                if (!comment.isNullOrBlank()) {
                    updates["studentFeedbackComment"] = comment.trim().take(500)
                }
                db.collection("sessions").document(session.id).update(updates).await()

                // Increment Teacher's rating out of 5.0 if this is the student's first rating for this session
                if (!alreadyRated) {
                    runCatching {
                        val teacherRef = db.collection("users").document(session.teacherId)
                        val tSnap = teacherRef.get().await()
                        if (tSnap.exists()) {
                            val currentTotal = tSnap.getLong("ratingTotalScore") ?: 0L
                            val currentCount = tSnap.getLong("ratingCount") ?: 0L
                            teacherRef.update(
                                mapOf(
                                    "ratingTotalScore" to (currentTotal + mood.scoreOutOf5),
                                    "ratingCount" to (currentCount + 1L),
                                    "updatedAt" to FieldValue.serverTimestamp()
                                )
                            ).await()
                        }
                    }
                }
                octaveRepository.createNotification(
                    recipientUid = session.teacherId,
                    title = "New Class Feedback (${mood.emoji} ${mood.label})",
                    message = "${session.studentName} rated '${session.title}' as ${mood.emoji} ${mood.label} (${mood.scoreOutOf5}/5).",
                    eventType = "SESSION_FEEDBACK",
                    relatedEntityId = session.id
                )
            } else {
                updates["teacherFeedbackMood"] = mood.name
                updates["teacherFeedbackScore"] = mood.scoreOutOf5
                if (!comment.isNullOrBlank()) {
                    updates["teacherFeedbackComment"] = comment.trim().take(500)
                }
                db.collection("sessions").document(session.id).update(updates).await()
                octaveRepository.createNotification(
                    recipientUid = session.studentId,
                    title = "Teacher Class Feedback (${mood.emoji} ${mood.label})",
                    message = "${session.teacherName} shared feedback on '${session.title}': ${mood.emoji} ${mood.label}.",
                    eventType = "SESSION_FEEDBACK",
                    relatedEntityId = session.id
                )
            }

            octaveRepository.recordAuditLog(
                actorRole.name,
                "SESSION_FEEDBACK_SUBMITTED",
                "sessions/${session.id}",
                "${actorRole.name} rated ${session.title}: ${mood.name} (${mood.scoreOutOf5}/5)"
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
            require(sender.canUseChat) { "Chat feature is currently disabled for your account by the Administrator." }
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
