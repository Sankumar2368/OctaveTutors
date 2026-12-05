package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.MessageDigest
import java.util.Locale

const val AUTHORIZED_ADMIN_EMAIL = "octave.tutors@gmail.com"
const val RUNTIME_ADMIN_EMAIL = "sandeepk.desk@gmail.com"
const val DEFAULT_TIMEZONE = "Asia/Kolkata"

fun isAuthorizedAdminEmail(email: String?): Boolean {
    val normalized = email?.trim()?.lowercase(Locale.US) ?: return false
    return normalized == AUTHORIZED_ADMIN_EMAIL || normalized == RUNTIME_ADMIN_EMAIL
}

fun emailHashKey(email: String): String {
    val normalized = email.trim().lowercase(Locale.US)
    val bytes = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    return bytes.joinToString("") { "%02x".format(it) }.take(32)
}

fun formatMinutesAsHours(minutes: Long): String {
    val safe = minutes.coerceAtLeast(0L)
    val hrs = safe / 60.0
    return if (safe % 60L == 0L) {
        "${safe / 60L}h"
    } else {
        String.format(Locale.US, "%.1fh", hrs)
    }
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class UserRole {
    ADMIN, TEACHER, STUDENT;
    companion object {
        fun fromRaw(raw: String?): UserRole =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STUDENT
    }
}

enum class AccountStatus {
    ACTIVE, PENDING_APPROVAL, REJECTED, SUSPENDED;
    companion object {
        fun fromRaw(raw: String?): AccountStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PENDING_APPROVAL
    }
}

enum class SessionStatus(val label: String) {
    SCHEDULED("Scheduled"),
    COMPLETED("Completed"),
    CANCELLED("Cancelled"),
    RESCHEDULED("Rescheduled"),
    STUDENT_ABSENT("Student Absent"),
    TEACHER_ABSENT("Teacher Absent"),
    PENDING_CONFIRMATION("Pending Approval");

    companion object {
        fun fromRaw(raw: String?): SessionStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SCHEDULED
    }
}

enum class MeetStatus(val label: String) {
    NOT_CONFIGURED("Calendar Not Configured"),
    PENDING("Generating Meet Link"),
    READY("Meet Ready"),
    FAILED("Meet Link Failed");

    companion object {
        fun fromRaw(raw: String?): MeetStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NOT_CONFIGURED
    }
}

enum class HomeworkStatus(val label: String) {
    ASSIGNED("Assigned"),
    PENDING("Pending"),
    SUBMITTED("Submitted"),
    UNDER_REVIEW("Under Review"),
    REVISION_REQUIRED("Revision Required"),
    COMPLETED("Completed"),
    OVERDUE("Overdue");

    companion object {
        fun fromRaw(raw: String?): HomeworkStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: ASSIGNED
    }
}

enum class AttendanceStatus(val label: String) {
    PRESENT("Present"),
    ABSENT("Absent"),
    LATE("Late"),
    EXCUSED("Excused");

    companion object {
        fun fromRaw(raw: String?): AttendanceStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: PRESENT
    }
}

enum class UnderstandingLevel(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    NEEDS_PRACTICE("Needs Practice"),
    REQUIRES_REVIEW("Requires Review");

    companion object {
        fun fromRaw(raw: String?): UnderstandingLevel =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GOOD
    }
}

@Keep
@IgnoreExtraProperties
data class UserAccount(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val fullName: String = "",
    val role: String = "STUDENT",
    val status: String = "PENDING_APPROVAL",
    val emailOtpVerified: Boolean = false,
    val parentEmail: String? = null,
    val courseInterest: String? = null,
    val subjectExpertise: String? = null,
    val bio: String? = null,
    val canScheduleSessions: Boolean = false,
    val preferredTimeZone: String = DEFAULT_TIMEZONE,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val roleEnum: UserRole get() = UserRole.fromRaw(role)
    val statusEnum: AccountStatus get() = AccountStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class StudentHourBalance(
    @DocumentId val id: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val creditedMinutes: Long = 0L,
    val scheduledMinutes: Long = 0L,
    val pairedTeacherIds: List<String> = emptyList(),
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val remainingMinutes: Long get() = (creditedMinutes - scheduledMinutes).coerceAtLeast(0L)
}

@Keep
@IgnoreExtraProperties
data class Course(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val subject: String = "",
    val durationWeeks: Long = 12L,
    val status: String = "ACTIVE",
    val assignedTeacherIds: List<String> = emptyList(),
    val enrolledStudentIds: List<String> = emptyList(),
    val createdByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Enrollment(
    @DocumentId val id: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val status: String = "ACTIVE",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class TeacherStudentAssignment(
    @DocumentId val id: String = "",
    val teacherId: String = "",
    val teacherName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val status: String = "ACTIVE",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class UserAvailability(
    @DocumentId val id: String = "",
    val userId: String = "",
    val userName: String = "",
    val userRole: String = "TEACHER",
    val pairedUids: List<String> = emptyList(),
    val timeZone: String = DEFAULT_TIMEZONE,
    val monday: String = "15:00-21:00",
    val tuesday: String = "15:00-21:00",
    val wednesday: String = "15:00-21:00",
    val thursday: String = "15:00-21:00",
    val friday: String = "15:00-21:00",
    val saturday: String = "10:00-14:00",
    val sunday: String = "Unavailable",
    val pendingChangeNote: String? = null,
    val requestStatus: String = "APPROVED",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ClassSession(
    @DocumentId val id: String = "",
    val title: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val teacherId: String = "",
    val teacherName: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val sessionDate: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val startEpochMillis: Long = 0L,
    val endEpochMillis: Long = 0L,
    val timeZone: String = DEFAULT_TIMEZONE,
    val topic: String = "",
    val meetUrl: String? = null,
    val calendarEventId: String? = null,
    val meetStatus: String = "NOT_CONFIGURED",
    val meetError: String? = null,
    val status: String = "SCHEDULED",
    val teacherApproved: Boolean = true,
    val adminApproved: Boolean = true,
    val createdByUid: String = "",
    val createdByRole: String = "ADMIN",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: SessionStatus get() = SessionStatus.fromRaw(status)
    val meetStatusEnum: MeetStatus get() = MeetStatus.fromRaw(meetStatus)
    val durationMinutes: Long get() = ((endEpochMillis - startEpochMillis) / 60000L).coerceAtLeast(0L)
    val hasValidMeetUrl: Boolean
        get() = !meetUrl.isNullOrBlank() &&
                (meetUrl.startsWith("https://meet.google.com/") || meetUrl.startsWith("https://"))
}

@Keep
@IgnoreExtraProperties
data class Homework(
    @DocumentId val id: String = "",
    val title: String = "",
    val instructions: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val teacherId: String = "",
    val teacherName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val dueDate: String = "",
    val dueEpochMillis: Long = 0L,
    val attachmentName: String? = null,
    val attachmentDriveId: String? = null,
    val status: String = "ASSIGNED",
    val submissionFileName: String? = null,
    val submissionFileType: String? = null,
    val submissionFileSizeBytes: Long? = null,
    val submissionDriveFileId: String? = null,
    val submissionNotes: String? = null,
    @ServerTimestamp val submittedAt: Timestamp? = null,
    val marks: Long? = null,
    val maxMarks: Long = 100L,
    val teacherFeedback: String? = null,
    @ServerTimestamp val reviewedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: HomeworkStatus get() = HomeworkStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class AttendanceRecord(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val sessionTitle: String = "",
    val sessionDate: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val teacherId: String = "",
    val teacherName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val status: String = "PRESENT",
    val remarks: String? = null,
    val recordedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: AttendanceStatus get() = AttendanceStatus.fromRaw(status)
}

@Keep
@IgnoreExtraProperties
data class SessionNote(
    @DocumentId val id: String = "",
    val sessionId: String = "",
    val sessionTitle: String = "",
    val sessionDate: String = "",
    val courseId: String = "",
    val courseName: String = "",
    val teacherId: String = "",
    val teacherName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val topicCovered: String = "",
    val conceptsExplained: String = "",
    val studentUnderstanding: String = "GOOD",
    val areasForImprovement: String = "",
    val nextSessionObjectives: String = "",
    val homeworkRecommendations: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val understandingEnum: UnderstandingLevel get() = UnderstandingLevel.fromRaw(studentUnderstanding)
}

@Keep
@IgnoreExtraProperties
data class ChatMessage(
    @DocumentId val id: String = "",
    val assignmentId: String = "",
    val teacherId: String = "",
    val teacherName: String = "",
    val studentId: String = "",
    val studentName: String = "",
    val courseName: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val senderRole: String = "STUDENT",
    val body: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class HelpRequest(
    @DocumentId val id: String = "",
    val senderUid: String = "",
    val senderName: String = "",
    val senderRole: String = "STUDENT",
    val subject: String = "",
    val message: String = "",
    val status: String = "OPEN",
    val adminReply: String? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class NotificationItem(
    @DocumentId val id: String = "",
    val recipientUid: String = "",
    val title: String = "",
    val message: String = "",
    val eventType: String = "",
    val read: Boolean = false,
    val emailStatus: String = "NOT_CONFIGURED",
    val emailError: String? = null,
    val relatedEntityId: String? = null,
    val senderUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class Announcement(
    @DocumentId val id: String = "",
    val title: String = "",
    val body: String = "",
    val audience: String = "ALL",
    val courseId: String? = null,
    val courseName: String? = null,
    val authorUid: String = "",
    val authorName: String = "",
    val targetUids: List<String> = emptyList(),
    val readByUids: List<String> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val actorUid: String = "",
    val actorEmail: String = "",
    val actorRole: String = "ADMIN",
    val action: String = "",
    val affectedRecord: String = "",
    val details: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ApplicationSettings(
    @DocumentId val id: String = "global",
    val teacherSchedulingEnabled: Boolean = true,
    val defaultSessionDurationMinutes: Long = 60L,
    val defaultTimeZone: String = DEFAULT_TIMEZONE,
    val reminder24hEnabled: Boolean = true,
    val reminder30mEnabled: Boolean = true,
    val homeworkMaxFileSizeMb: Long = 10L,
    val registrationOpen: Boolean = true,
    val teacherAvailabilityRequestsEnabled: Boolean = true,
    val appsScriptWebhookUrl: String? = null,
    val googleCalendarId: String? = null,
    val googleDriveFolderId: String? = null,
    val calendarIntegrationStatus: String = "NOT_CONFIGURED",
    val driveIntegrationStatus: String = "NOT_CONFIGURED",
    val emailIntegrationStatus: String = "NOT_CONFIGURED",
    @ServerTimestamp val lastNotificationRunAt: Timestamp? = null,
    val lastIntegrationError: String? = null,
    val updatedByUid: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)
