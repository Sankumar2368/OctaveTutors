package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

const val AUTHORIZED_ADMIN_EMAIL = "octave.tutors@gmail.com"
const val RUNTIME_ADMIN_EMAIL = "sandeepk.desk@gmail.com"
const val DEFAULT_TIMEZONE = "Asia/Kolkata"

val COMMON_TIMEZONES: List<String> = listOf(
    "Asia/Kolkata",
    "America/New_York",
    "America/Chicago",
    "America/Denver",
    "America/Los_Angeles",
    "America/Toronto",
    "Europe/London",
    "Europe/Paris",
    "Europe/Berlin",
    "Asia/Dubai",
    "Asia/Singapore",
    "Asia/Tokyo",
    "Australia/Sydney",
    "Pacific/Auckland",
    "UTC"
)

fun detectDeviceTimeZone(): String {
    val raw = TimeZone.getDefault().id?.trim().orEmpty()
    return if (raw.isNotBlank()) raw else DEFAULT_TIMEZONE
}

fun allSupportedTimeZones(extraZones: List<String> = emptyList()): List<String> {
    val deviceZone = detectDeviceTimeZone()
    return (listOf(deviceZone) + extraZones + COMMON_TIMEZONES)
        .map { it.trim() }
        .filter { it.isNotBlank() }
        .distinct()
}

/**
 * Requirement 3: When scheduling a session for a paired Student and Teacher,
 * only show two timezone options: Teacher's timezone and Student's timezone.
 */
fun pairedTimeZoneChoices(
    teacherTimeZone: String?,
    studentTimeZone: String?
): List<Pair<String, String>> {
    val tZone = teacherTimeZone?.trim()?.ifBlank { null } ?: DEFAULT_TIMEZONE
    val sZone = studentTimeZone?.trim()?.ifBlank { null } ?: DEFAULT_TIMEZONE
    return if (tZone.equals(sZone, ignoreCase = true)) {
        listOf(
            tZone to "Teacher & Student TZ ($tZone)"
        )
    } else {
        listOf(
            tZone to "Teacher TZ ($tZone)",
            sZone to "Student TZ ($sZone)"
        )
    }
}

fun parseSessionEpochMillis(
    sessionDate: String,
    timeHm: String,
    timeZoneId: String
): Long {
    return runCatching {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
        sdf.parse("$sessionDate $timeHm")?.time ?: System.currentTimeMillis()
    }.getOrDefault(System.currentTimeMillis())
}

fun formatEpochInTimeZone(epochMillis: Long, timeZoneId: String): String {
    if (epochMillis <= 0L) return "—"
    return runCatching {
        val zone = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        sdf.timeZone = zone
        "${sdf.format(Date(epochMillis))} ($timeZoneId)"
    }.getOrDefault("—")
}

fun formatSessionWindowInZone(
    startEpochMillis: Long,
    endEpochMillis: Long,
    targetZoneId: String
): String {
    if (startEpochMillis <= 0L || endEpochMillis <= 0L) return "—"
    return runCatching {
        val zone = TimeZone.getTimeZone(targetZoneId.ifBlank { DEFAULT_TIMEZONE })
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = zone }
        val d = dateFmt.format(Date(startEpochMillis))
        val s = timeFmt.format(Date(startEpochMillis))
        val e = timeFmt.format(Date(endEpochMillis))
        "$d • $s–$e ($targetZoneId)"
    }.getOrDefault("—")
}

fun addDaysToDateString(dateStr: String, daysToAdd: Int, timeZoneId: String = DEFAULT_TIMEZONE): String {
    return runCatching {
        val zone = TimeZone.getTimeZone(timeZoneId.ifBlank { DEFAULT_TIMEZONE })
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
        val parsed = sdf.parse(dateStr) ?: Date()
        val cal = Calendar.getInstance(zone, Locale.US).apply {
            time = parsed
            add(Calendar.DAY_OF_YEAR, daysToAdd)
        }
        sdf.format(cal.time)
    }.getOrDefault(dateStr)
}

fun formatRelativeLastActive(lastActiveEpochMillis: Long, onlineStatus: Boolean): String {
    if (onlineStatus) return "Online now"
    if (lastActiveEpochMillis <= 0L) return "Offline • Never active"
    val diffSec = ((System.currentTimeMillis() - lastActiveEpochMillis) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 90L -> "Online just now"
        diffSec < 3600L -> "Last active ${diffSec / 60L}m ago"
        diffSec < 86400L -> "Last active ${diffSec / 3600L}h ago"
        else -> {
            val sdf = SimpleDateFormat("dd MMM, HH:mm", Locale.US)
            "Last active ${sdf.format(Date(lastActiveEpochMillis))}"
        }
    }
}

/**
 * Requirement 18: Check whether a proposed [startEpochMillis]..[endEpochMillis] slot
 * falls within a user's configured [UserAvailability] in that user's own timezone.
 */
fun isSlotWithinUserAvailability(
    availability: UserAvailability?,
    startEpochMillis: Long,
    endEpochMillis: Long
): Boolean {
    if (availability == null || startEpochMillis <= 0L || endEpochMillis <= startEpochMillis) {
        return true
    }
    return runCatching {
        val zone = TimeZone.getTimeZone(availability.timeZone.ifBlank { DEFAULT_TIMEZONE })
        val cal = Calendar.getInstance(zone, Locale.US).apply {
            timeInMillis = startEpochMillis
        }
        val daySlotRaw = when (cal.get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> availability.monday
            Calendar.TUESDAY -> availability.tuesday
            Calendar.WEDNESDAY -> availability.wednesday
            Calendar.THURSDAY -> availability.thursday
            Calendar.FRIDAY -> availability.friday
            Calendar.SATURDAY -> availability.saturday
            Calendar.SUNDAY -> availability.sunday
            else -> availability.monday
        }.trim()

        if (daySlotRaw.equals("Unavailable", ignoreCase = true) || daySlotRaw.isBlank()) {
            return false
        }

        val startMinutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val endCal = Calendar.getInstance(zone, Locale.US).apply {
            timeInMillis = endEpochMillis
        }
        val endMinutesOfDay = endCal.get(Calendar.HOUR_OF_DAY) * 60 + endCal.get(Calendar.MINUTE)

        // Support comma-separated ranges like "10:00-13:00, 15:00-21:00"
        val ranges = daySlotRaw.split(",").map { it.trim() }.filter { it.contains("-") }
        if (ranges.isEmpty()) return true

        ranges.any { range ->
            val parts = range.split("-").map { it.trim() }
            if (parts.size != 2) return@any false
            val rStart = parseHmToMinutes(parts[0]) ?: return@any false
            val rEnd = parseHmToMinutes(parts[1]) ?: return@any false
            startMinutesOfDay >= rStart && endMinutesOfDay <= rEnd
        }
    }.getOrDefault(true)
}

private fun parseHmToMinutes(hm: String): Int? {
    val parts = hm.trim().split(":")
    if (parts.size != 2) return null
    val h = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    return h * 60 + m
}

/**
 * Requirement 4 & 5: Format all outgoing emails with structured details and mandatory signature:
 * Regards,
 * Admin
 * Octave Tutors
 */
fun formatOfficialEmail(
    recipientName: String,
    introParagraph: String,
    details: List<Pair<String, String>> = emptyList(),
    closingParagraph: String? = null
): String {
    val sb = StringBuilder()
    val cleanRecipient = recipientName.trim().ifBlank { "Member" }
    sb.append("Dear ").append(cleanRecipient).append(",\n\n")
    sb.append(introParagraph.trim()).append("\n")
    if (details.isNotEmpty()) {
        sb.append("\n----------------------------------------\n")
        details.forEach { (label, value) ->
            if (value.isNotBlank()) {
                sb.append("• ").append(label).append(": ").append(value).append("\n")
            }
        }
        sb.append("----------------------------------------\n")
    }
    if (!closingParagraph.isNullOrBlank()) {
        sb.append("\n").append(closingParagraph.trim()).append("\n")
    }
    sb.append("\nRegards,\nAdmin\nOctave Tutors")
    return sb.toString()
}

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
    SUSPENDED("Suspended"),
    STUDENT_ABSENT("Student Absent"),
    TEACHER_ABSENT("Teacher Absent"),
    PENDING_CONFIRMATION("Pending Approval");

    companion object {
        fun fromRaw(raw: String?): SessionStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SCHEDULED
    }
}

enum class FeedbackMood(val emoji: String, val label: String, val scoreOutOf5: Long) {
    SAD("😞", "Sad", 2L),
    NORMAL("😐", "Normal", 4L),
    HAPPY("😊", "Happy", 5L);

    companion object {
        fun fromRaw(raw: String?): FeedbackMood? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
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
    val phoneNumber: String? = null,
    val address: String? = null,
    val city: String? = null,
    val sharePhoneWithStudents: Boolean = false,
    val photoBase64: String? = null,
    val pairedUids: List<String> = emptyList(),
    val canScheduleSessions: Boolean = false,
    val canEditStudentProfiles: Boolean = false,
    val canUseChat: Boolean = true,
    val canUploadHomework: Boolean = true,
    val canRequestSessions: Boolean = true,
    val ratingTotalScore: Long = 0L,
    val ratingCount: Long = 0L,
    val adminRatingOverrideTenths: Long? = null,
    val onlineStatus: Boolean = false,
    val lastActiveEpochMillis: Long = 0L,
    val preferredTimeZone: String = DEFAULT_TIMEZONE,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val roleEnum: UserRole get() = UserRole.fromRaw(role)
    val statusEnum: AccountStatus get() = AccountStatus.fromRaw(status)

    val displayRatingOutOf5: Double
        get() = when {
            adminRatingOverrideTenths != null && adminRatingOverrideTenths > 0L ->
                (adminRatingOverrideTenths / 10.0).coerceIn(1.0, 5.0)
            ratingCount > 0L ->
                (ratingTotalScore.toDouble() / ratingCount.toDouble()).coerceIn(1.0, 5.0)
            else -> 0.0
        }

    val formattedRatingOutOf5: String
        get() = if (displayRatingOutOf5 > 0.0) {
            String.format(Locale.US, "★ %.1f / 5.0", displayRatingOutOf5)
        } else {
            "★ New"
        }
}

@Keep
@IgnoreExtraProperties
data class DeletedAccountRecord(
    @DocumentId val id: String = "",
    val originalUid: String = "",
    val email: String = "",
    val fullName: String = "",
    val role: String = "STUDENT",
    val phoneNumber: String? = null,
    val city: String? = null,
    val address: String? = null,
    val courseInterest: String? = null,
    val subjectExpertise: String? = null,
    val deletedReason: String? = null,
    val deletedByUid: String = "",
    @ServerTimestamp val deletedAt: Timestamp? = null
)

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
) {
    fun compactSummary(): String =
        "Mon-Fri: $monday • Sat: $saturday • Sun: $sunday ($timeZone)"
}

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
    val studentApproved: Boolean = true,
    val isOutOfAvailability: Boolean = false,
    val statusRemarks: String? = null,
    val recurrenceGroupId: String? = null,
    val studentFeedbackMood: String? = null,
    val studentFeedbackScore: Long? = null,
    val studentFeedbackComment: String? = null,
    val teacherFeedbackMood: String? = null,
    val teacherFeedbackScore: Long? = null,
    val teacherFeedbackComment: String? = null,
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
    val studentMoodEnum: FeedbackMood? get() = FeedbackMood.fromRaw(studentFeedbackMood)
    val teacherMoodEnum: FeedbackMood? get() = FeedbackMood.fromRaw(teacherFeedbackMood)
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
