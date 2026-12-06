package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EditCalendar
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SentimentSatisfiedAlt
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.ClassSession
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.FeedbackMood
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.data.model.formatMinutesAsHours
import com.example.data.model.formatSessionWindowInZone
import com.example.data.model.isSlotWithinUserAvailability
import com.example.data.model.pairedTimeZoneChoices
import com.example.data.model.parseSessionEpochMillis
import com.example.ui.components.AvailabilitySummaryBox
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FilterChipBar
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveSearchBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.components.StudentHoursSummaryStrip
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveAmberBg
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveEmeraldBg
import com.example.ui.theme.OctaveRose
import com.example.ui.theme.OctaveSky
import com.example.ui.viewmodel.OctaveDashboardState
import com.example.ui.viewmodel.OctaveViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
fun SchedulingAndCalendarScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    initialCalendarMode: Boolean = false,
    historyOnly: Boolean = false,
    initialFilter: String? = null
) {
    val context = LocalContext.current
    val role = account.roleEnum
    val canSchedule = role == UserRole.ADMIN ||
        (role == UserRole.TEACHER && state.settings.teacherSchedulingEnabled && account.canScheduleSessions)
    val canRequest = role == UserRole.STUDENT && account.canRequestSessions

    var calendarMode by remember { mutableStateOf(initialCalendarMode) }
    var calendarRange by remember { mutableStateOf("WEEKLY") }
    var listFilter by remember {
        mutableStateOf(
            when {
                !initialFilter.isNullOrBlank() -> initialFilter
                historyOnly -> "COMPLETED"
                else -> "UPCOMING"
            }
        )
    }
    LaunchedEffect(initialFilter) {
        if (!initialFilter.isNullOrBlank()) {
            listFilter = initialFilter
            calendarMode = false
        }
    }

    var search by remember { mutableStateOf("") }
    var selectedDate by remember {
        mutableStateOf(
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone(account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE })
            }.format(Date())
        )
    }

    var showCreateDialog by remember { mutableStateOf(false) }
    var showStudentRequestDialog by remember { mutableStateOf(false) }
    var statusRemarksTarget by remember { mutableStateOf<Pair<ClassSession, String>?>(null) }
    var rescheduleTarget by remember { mutableStateOf<ClassSession?>(null) }
    var feedbackTarget by remember { mutableStateOf<ClassSession?>(null) }
    var attendanceTarget by remember { mutableStateOf<ClassSession?>(null) }
    var noteTarget by remember { mutableStateOf<ClassSession?>(null) }

    val todayStr = remember(account.preferredTimeZone) {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE })
        }.format(Date())
    }

    val weekDays = remember(selectedDate) { buildDateStrip(selectedDate, 7) }

    val filtered = state.sessions.filter { s ->
        val q = search.trim().lowercase()
        val matchesQuery = q.isBlank() ||
            s.title.lowercase().contains(q) ||
            s.courseName.lowercase().contains(q) ||
            s.teacherName.lowercase().contains(q) ||
            s.studentName.lowercase().contains(q) ||
            s.topic.lowercase().contains(q)

        val matchesBucket = if (calendarMode && !historyOnly) {
            when (calendarRange) {
                "DAILY" -> s.sessionDate == selectedDate
                "WEEKLY" -> s.sessionDate in weekDays.map { it.first }
                else -> s.sessionDate.startsWith(selectedDate.take(7))
            }
        } else {
            when (listFilter) {
                "TODAY" -> s.sessionDate == todayStr
                "UPCOMING" -> s.sessionDate >= todayStr && s.status in listOf("SCHEDULED", "RESCHEDULED", "PENDING_CONFIRMATION", "SUSPENDED")
                "PENDING_APPROVAL" -> s.status == "PENDING_CONFIRMATION"
                "SUSPENDED" -> s.status == "SUSPENDED"
                "COMPLETED" -> s.status == "COMPLETED"
                "CANCELLED" -> s.status == "CANCELLED"
                else -> true
            }
        }
        matchesQuery && matchesBucket
    }

    val pendingCount = state.sessions.count { it.status == "PENDING_CONFIRMATION" }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = when {
                historyOnly -> "Session History"
                calendarMode -> "Class Calendar"
                role == UserRole.STUDENT -> "My Classes"
                else -> "Class Sessions"
            },
            subtitle = "Your TZ: ${account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }} • ${state.sessions.size} total" +
                if (pendingCount > 0) " • $pendingCount pending confirmation" else "",
            actionLabel = when {
                historyOnly -> null
                canSchedule -> "Schedule"
                canRequest -> "Request Session"
                else -> null
            },
            actionTestTag = if (canRequest) "request_session_button" else "schedule_session_button",
            onAction = when {
                historyOnly -> null
                canSchedule -> ({ showCreateDialog = true })
                canRequest -> ({ showStudentRequestDialog = true })
                else -> null
            }
        )

        if (!historyOnly) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (!calendarMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { calendarMode = false }
                ) {
                    Text(
                        "List View",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (!calendarMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (calendarMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { calendarMode = true }
                ) {
                    Text(
                        "Calendar View",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (calendarMode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 14.dp)
                    )
                }
            }
        }

        if (calendarMode && !historyOnly) {
            FilterChipBar(
                options = listOf("DAILY", "WEEKLY", "MONTHLY"),
                selected = calendarRange,
                onSelect = { calendarRange = it }
            )
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    weekDays.forEach { (isoDate, dayShort) ->
                        val active = isoDate == selectedDate
                        val count = state.sessions.count { it.sessionDate == isoDate && it.status != "CANCELLED" }
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                                )
                                .clickable { selectedDate = isoDate }
                                .padding(horizontal = 8.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = dayShort,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = isoDate.takeLast(2),
                                style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (count > 0) "$count" else "·",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else OctaveSky
                            )
                        }
                    }
                }
            }
        } else {
            FilterChipBar(
                options = listOf("TODAY", "UPCOMING", "PENDING_APPROVAL", "SUSPENDED", "COMPLETED", "CANCELLED", "ALL"),
                selected = listFilter,
                onSelect = { listFilter = it }
            )
        }

        OctaveSearchBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = "Search sessions by title, course, topic, or participant..."
        )

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.CalendarMonth,
                title = "No sessions in this view",
                description = when {
                    canSchedule -> "Schedule a single or weekly recurring class session in either Teacher or Student time zone within available hours & remaining credited balance."
                    canRequest -> "Tap Request Session to propose a class with your paired teacher."
                    else -> "Your scheduled classes will appear here."
                },
                actionLabel = when {
                    historyOnly -> null
                    canSchedule -> "Schedule Session"
                    canRequest -> "Request Session"
                    else -> null
                },
                onAction = when {
                    historyOnly -> null
                    canSchedule -> ({ showCreateDialog = true })
                    canRequest -> ({ showStudentRequestDialog = true })
                    else -> null
                }
            )
        } else {
            filtered.forEach { session ->
                val noteExists = state.sessionNotes.any { it.sessionId == session.id }
                val attRecord = state.attendance.firstOrNull { it.sessionId == session.id }
                SessionCard(
                    session = session,
                    role = role,
                    viewerTimeZone = account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE },
                    attendanceStatus = attRecord?.status,
                    hasNotes = noteExists,
                    onJoinMeet = { url ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    onRetryMeet = { viewModel.retryMeetGeneration(session) },
                    onApproveRequest = { viewModel.approveSessionRequest(session) },
                    onMarkCompleted = { viewModel.updateSessionStatus(session, "COMPLETED") },
                    onReschedule = { rescheduleTarget = session },
                    onSuspend = { statusRemarksTarget = session to "SUSPENDED" },
                    onResumeSuspended = { statusRemarksTarget = session to "RESCHEDULED" },
                    onCancel = { statusRemarksTarget = session to "CANCELLED" },
                    onRecordAttendance = { attendanceTarget = session },
                    onOpenNotes = { noteTarget = session },
                    onOpenFeedback = { feedbackTarget = session }
                )
            }
        }
    }

    if (showCreateDialog) {
        ScheduleSessionDialog(
            account = account,
            state = state,
            defaultDate = selectedDate,
            onDismiss = { showCreateDialog = false },
            onSchedule = { title, studentId, studentName, teacherId, teacherName, courseId, courseName, date, start, end, tz, topic, overrideAvail, repeatWeeks ->
                viewModel.scheduleSession(
                    title = title,
                    studentId = studentId,
                    studentName = studentName,
                    teacherId = teacherId,
                    teacherName = teacherName,
                    courseId = courseId,
                    courseName = courseName,
                    sessionDate = date,
                    startTime = start,
                    endTime = end,
                    timeZone = tz,
                    topic = topic,
                    overrideAvailability = overrideAvail,
                    repeatWeeks = repeatWeeks
                )
                showCreateDialog = false
            }
        )
    }

    if (showStudentRequestDialog) {
        StudentRequestSessionDialog(
            account = account,
            state = state,
            defaultDate = selectedDate,
            onDismiss = { showStudentRequestDialog = false },
            onSubmitRequest = { asg, title, topic, date, start, end, tz ->
                viewModel.requestSessionAsStudent(asg, title, topic, date, start, end, tz)
                showStudentRequestDialog = false
            }
        )
    }

    rescheduleTarget?.let { session ->
        RescheduleSessionDialog(
            session = session,
            state = state,
            onDismiss = { rescheduleTarget = null },
            onConfirmReschedule = { newDate, newStart, newEnd, newTz, remarks ->
                viewModel.rescheduleSession(
                    session = session,
                    newDate = newDate,
                    newStartTime = newStart,
                    newEndTime = newEnd,
                    newTimeZone = newTz,
                    remarks = remarks
                )
                rescheduleTarget = null
            }
        )
    }

    statusRemarksTarget?.let { (session, targetStatus) ->
        SessionStatusRemarksDialog(
            session = session,
            targetStatus = targetStatus,
            onDismiss = { statusRemarksTarget = null },
            onConfirm = { remarks ->
                viewModel.updateSessionStatus(session, targetStatus, remarks)
                statusRemarksTarget = null
            }
        )
    }

    feedbackTarget?.let { session ->
        SessionSmileyFeedbackDialog(
            session = session,
            viewerRole = role,
            onDismiss = { feedbackTarget = null },
            onSubmitFeedback = { mood, comment ->
                viewModel.submitSessionFeedback(session, mood, comment)
                feedbackTarget = null
            }
        )
    }

    attendanceTarget?.let { session ->
        RecordAttendanceDialog(
            session = session,
            existing = state.attendance.firstOrNull { it.sessionId == session.id },
            onDismiss = { attendanceTarget = null },
            onSave = { status, remarks ->
                viewModel.recordAttendance(session, status, remarks)
                attendanceTarget = null
            }
        )
    }

    noteTarget?.let { session ->
        SessionNoteDialog(
            session = session,
            existing = state.sessionNotes.firstOrNull { it.sessionId == session.id },
            readOnly = role == UserRole.STUDENT,
            onDismiss = { noteTarget = null },
            onSave = { topic, concepts, understanding, improve, nextObj, hwRec ->
                viewModel.saveSessionNote(session, topic, concepts, understanding, improve, nextObj, hwRec)
                noteTarget = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(
    session: ClassSession,
    role: UserRole,
    viewerTimeZone: String,
    attendanceStatus: String?,
    hasNotes: Boolean,
    onJoinMeet: (String) -> Unit,
    onRetryMeet: () -> Unit,
    onApproveRequest: () -> Unit,
    onMarkCompleted: () -> Unit,
    onReschedule: () -> Unit,
    onSuspend: () -> Unit,
    onResumeSuspended: () -> Unit,
    onCancel: () -> Unit,
    onRecordAttendance: () -> Unit,
    onOpenNotes: () -> Unit,
    onOpenFeedback: () -> Unit
) {
    val localizedViewerTime = remember(session.startEpochMillis, session.endEpochMillis, viewerTimeZone) {
        if (session.startEpochMillis > 0L && session.endEpochMillis > 0L) {
            formatSessionWindowInZone(session.startEpochMillis, session.endEpochMillis, viewerTimeZone)
        } else null
    }

    OctaveCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(session.title, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${session.courseName} • ${session.sessionDate} (${session.startTime}–${session.endTime} ${session.timeZone})",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (localizedViewerTime != null && viewerTimeZone != session.timeZone) {
                    Text(
                        "In your TZ ($viewerTimeZone): $localizedViewerTime",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = OctaveSky
                    )
                }
            }
            StatusPill(text = session.status)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Teacher: ${session.teacherName}  •  Student: ${session.studentName}",
            style = MaterialTheme.typography.bodySmall
        )
        if (session.topic.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text("Topic: ${session.topic}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!session.statusRemarks.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Remarks: ${session.statusRemarks}",
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = OctaveAmber
            )
        }

        // Requirement 3, 17, 18: Multi-party approval status indicators (Teacher, Admin, and Student when out-of-availability)
        if (session.status == "PENDING_CONFIRMATION") {
            Spacer(Modifier.height(8.dp))
            if (session.isOutOfAvailability) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = OctaveAmberBg
                ) {
                    Text(
                        text = "Out-of-Availability Override • Requires Teacher, Student & Admin Confirmation",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = OctaveAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = if (session.teacherApproved) "Teacher: Confirmed" else "Teacher: Pending",
                    tone = if (session.teacherApproved) "APPROVED" else "PENDING"
                )
                StatusPill(
                    text = if (session.adminApproved) "Admin: Approved" else "Admin: Pending",
                    tone = if (session.adminApproved) "APPROVED" else "PENDING"
                )
                if (session.isOutOfAvailability || !session.studentApproved) {
                    StatusPill(
                        text = if (session.studentApproved) "Student: Confirmed" else "Student: Pending",
                        tone = if (session.studentApproved) "APPROVED" else "PENDING"
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val canTeacherApprove = role == UserRole.TEACHER && !session.teacherApproved
                val canAdminApprove = role == UserRole.ADMIN && !session.adminApproved
                val canStudentApprove = role == UserRole.STUDENT && !session.studentApproved

                if (canTeacherApprove || canAdminApprove || canStudentApprove) {
                    Button(
                        onClick = onApproveRequest,
                        colors = ButtonDefaults.buttonColors(containerColor = OctaveEmerald),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("approve_session_${session.id}")
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when (role) {
                                UserRole.ADMIN -> "Approve as Admin"
                                UserRole.TEACHER -> "Confirm as Teacher"
                                UserRole.STUDENT -> "Confirm Override Slot"
                            }
                        )
                    }
                }
                OutlinedButton(onClick = onReschedule, shape = RoundedCornerShape(10.dp)) {
                    Text("Reschedule")
                }
                OutlinedButton(onClick = onCancel, shape = RoundedCornerShape(10.dp)) {
                    Text(if (role == UserRole.STUDENT) "Cancel / Decline" else "Cancel", color = OctaveRose)
                }
            }
        } else {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(text = session.meetStatusEnum.label, tone = session.meetStatus)
                attendanceStatus?.let { StatusPill(text = "Att: $it", tone = it) }
                if (!session.studentFeedbackMood.isNullOrBlank()) {
                    val mood = FeedbackMood.fromRaw(session.studentFeedbackMood)
                    if (mood != null) {
                        StatusPill(text = "Student Rated: ${mood.emoji} ${mood.label} (${mood.scoreOutOf5}/5)", tone = "COMPLETED")
                    }
                }
                if (!session.teacherFeedbackMood.isNullOrBlank()) {
                    val mood = FeedbackMood.fromRaw(session.teacherFeedbackMood)
                    if (mood != null) {
                        StatusPill(text = "Teacher Rated: ${mood.emoji} ${mood.label} (${mood.scoreOutOf5}/5)", tone = "COMPLETED")
                    }
                }
            }
            if (!session.meetError.isNullOrBlank() && session.meetStatus == "FAILED") {
                Spacer(Modifier.height(4.dp))
                Text(session.meetError, style = MaterialTheme.typography.bodySmall, color = OctaveRose)
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (session.hasValidMeetUrl && session.status !in listOf("CANCELLED", "SUSPENDED")) {
                    Button(
                        onClick = { onJoinMeet(session.meetUrl!!) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = OctaveEmerald),
                        modifier = Modifier.testTag("join_meet_${session.id}")
                    ) {
                        Icon(Icons.Outlined.Videocam, contentDescription = "Join Meet", modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Join Google Meet")
                    }
                } else if (role != UserRole.STUDENT && session.status !in listOf("CANCELLED", "SUSPENDED")) {
                    OutlinedButton(onClick = onRetryMeet, shape = RoundedCornerShape(10.dp)) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Generate Meet", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (session.meetStatus == "FAILED") "Retry Meet" else "Generate & Email Meet")
                    }
                }

                if (role == UserRole.STUDENT && hasNotes) {
                    OutlinedButton(onClick = onOpenNotes, shape = RoundedCornerShape(10.dp)) {
                        Icon(Icons.Outlined.EventNote, contentDescription = "Notes", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("View Notes")
                    }
                }

                // Requirement 13: Post-class smiley feedback for Student and Teacher after COMPLETED
                if (session.status == "COMPLETED" && (role == UserRole.STUDENT || role == UserRole.TEACHER)) {
                    val alreadyRated = if (role == UserRole.STUDENT) {
                        !session.studentFeedbackMood.isNullOrBlank()
                    } else {
                        !session.teacherFeedbackMood.isNullOrBlank()
                    }
                    OutlinedButton(
                        onClick = onOpenFeedback,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("feedback_session_${session.id}")
                    ) {
                        Icon(Icons.Outlined.SentimentSatisfiedAlt, contentDescription = "Feedback", modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (alreadyRated) "Update Smiley Feedback" else "Give Smiley Feedback 😊")
                    }
                }
            }

            if (session.status != "CANCELLED") {
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (role != UserRole.STUDENT) {
                        OutlinedButton(onClick = onRecordAttendance, shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Outlined.FactCheck, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Attendance")
                        }
                        OutlinedButton(onClick = onOpenNotes, shape = RoundedCornerShape(10.dp)) {
                            Icon(Icons.Outlined.EventNote, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (hasNotes) "Edit Notes" else "Notes")
                        }
                    }

                    // Requirement 11: Reschedule, Suspend, and Cancel with required remarks
                    if (session.status != "COMPLETED") {
                        if (role != UserRole.STUDENT) {
                            OutlinedButton(
                                onClick = onReschedule,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("reschedule_session_${session.id}")
                            ) {
                                Icon(Icons.Outlined.EditCalendar, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Reschedule")
                            }
                            if (session.status == "SUSPENDED") {
                                OutlinedButton(onClick = onResumeSuspended, shape = RoundedCornerShape(10.dp)) {
                                    Text("Resume Session", color = OctaveEmerald)
                                }
                            } else {
                                OutlinedButton(
                                    onClick = onSuspend,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("suspend_session_${session.id}")
                                ) {
                                    Icon(Icons.Outlined.PauseCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Suspend", color = OctaveAmber)
                                }
                            }
                            TextButton(onClick = onMarkCompleted) { Text("Mark Complete") }
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier.testTag("cancel_session_${session.id}")
                        ) { Text("Cancel", color = OctaveRose) }
                    }
                }
            }
        }
    }
}

/**
 * Requirement 1, 3, 8, 18:
 * - Paired 2-Timezone Selector: shows ONLY Teacher's Time Zone and Student's Time Zone for the selected pair.
 * - Live Counterpart Availability: shows Student availability when Teacher schedules, and both Teacher & Student availability when Admin schedules.
 * - Weekly Recurring Sessions (1..12 weeks) with strict validation against remaining credited student hours.
 * - Out-of-Availability Override checkbox for Admin & Teacher (triggers dual Teacher + Student confirmation).
 */
@Composable
private fun ScheduleSessionDialog(
    account: UserAccount,
    state: OctaveDashboardState,
    defaultDate: String,
    onDismiss: () -> Unit,
    onSchedule: (String, String, String, String, String, String, String, String, String, String, String, String, Boolean, Int) -> Unit
) {
    val isAdmin = account.roleEnum == UserRole.ADMIN
    val activeAssignments = state.assignments.filter {
        it.status == "ACTIVE" && (isAdmin || it.teacherId == account.uid)
    }
    var selectedAssignment by remember { mutableStateOf(activeAssignments.firstOrNull()) }
    var title by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var dateStr by remember { mutableStateOf(defaultDate) }
    var startTime by remember { mutableStateOf("16:00") }
    var endTime by remember { mutableStateOf("17:00") }
    var repeatWeeks by remember { mutableIntStateOf(1) }
    var overrideAvailability by remember { mutableStateOf(false) }

    val teacherUser = selectedAssignment?.let { asg -> state.users.firstOrNull { it.uid == asg.teacherId } }
    val studentUser = selectedAssignment?.let { asg -> state.users.firstOrNull { it.uid == asg.studentId } }
    val teacherAvail = selectedAssignment?.let { asg -> state.availabilities.firstOrNull { it.userId == asg.teacherId } }
    val studentAvail = selectedAssignment?.let { asg -> state.availabilities.firstOrNull { it.userId == asg.studentId } }
    val studentBalance = selectedAssignment?.let { asg -> state.hourBalances.firstOrNull { it.studentId == asg.studentId } }

    val teacherTz = teacherUser?.preferredTimeZone?.takeIf { it.isNotBlank() }
        ?: teacherAvail?.timeZone?.takeIf { it.isNotBlank() }
        ?: account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }
    val studentTz = studentUser?.preferredTimeZone?.takeIf { it.isNotBlank() }
        ?: studentAvail?.timeZone?.takeIf { it.isNotBlank() }
        ?: state.settings.defaultTimeZone.ifBlank { DEFAULT_TIMEZONE }

    // Requirement 3: Only show the TWO time zones of the paired Teacher and Student!
    val twoTimeZoneChoices = remember(teacherTz, studentTz) {
        pairedTimeZoneChoices(teacherTz, studentTz)
    }
    var selectedTimeZone by remember(teacherTz, studentTz) {
        mutableStateOf(
            if (account.roleEnum == UserRole.TEACHER) teacherTz else twoTimeZoneChoices.first().first
        )
    }

    val startEpoch = remember(dateStr, startTime, selectedTimeZone) {
        parseSessionEpochMillis(dateStr.trim(), startTime.trim(), selectedTimeZone)
    }
    val endEpoch = remember(dateStr, endTime, selectedTimeZone) {
        parseSessionEpochMillis(dateStr.trim(), endTime.trim(), selectedTimeZone)
    }
    val singleSessionMinutes = if (startEpoch != null && endEpoch != null && endEpoch > startEpoch) {
        ((endEpoch - startEpoch) / 60000L).coerceAtLeast(1L)
    } else 60L
    val totalMinutesRequired = singleSessionMinutes * repeatWeeks
    val remainingMinutes = studentBalance?.remainingMinutes ?: 0L
    val exceedsCreditedHours = totalMinutesRequired > remainingMinutes

    val teacherSlotOk = remember(teacherAvail, startEpoch, endEpoch) {
        if (startEpoch != null && endEpoch != null && endEpoch > startEpoch) {
            isSlotWithinUserAvailability(teacherAvail, startEpoch, endEpoch)
        } else true
    }
    val studentSlotOk = remember(studentAvail, startEpoch, endEpoch) {
        if (startEpoch != null && endEpoch != null && endEpoch > startEpoch) {
            isSlotWithinUserAvailability(studentAvail, startEpoch, endEpoch)
        } else true
    }
    val isOutOfAvail = !teacherSlotOk || !studentSlotOk

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule Class Session") },
        text = {
            if (activeAssignments.isEmpty()) {
                Text("No active teacher-student pairs found. Pair a teacher with a student first.")
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (!isAdmin) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = OctaveAmberBg
                        ) {
                            Text(
                                text = "Note: Teacher-scheduled sessions require Admin approval before going live.",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = OctaveAmber,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }

                    SelectorDropdown(
                        label = "Paired Teacher & Student",
                        selectedLabel = selectedAssignment?.let { "${it.studentName} — ${it.courseName} (${it.teacherName})" } ?: "Select",
                        options = activeAssignments,
                        optionLabel = { "${it.studentName} — ${it.courseName} (${it.teacherName})" },
                        onSelect = { selectedAssignment = it }
                    )

                    StudentHoursSummaryStrip(balance = studentBalance)

                    // Requirement 18: When Teacher is scheduling, show Student's availability; when Admin schedules, show BOTH Teacher & Student availability
                    selectedAssignment?.let { asg ->
                        if (isAdmin) {
                            AvailabilitySummaryBox(
                                label = "Teacher Availability",
                                userName = asg.teacherName,
                                userTimeZone = teacherTz,
                                availability = teacherAvail,
                                isSlotInsideAvailability = teacherSlotOk
                            )
                        }
                        AvailabilitySummaryBox(
                            label = "Student Availability",
                            userName = asg.studentName,
                            userTimeZone = studentTz,
                            availability = studentAvail,
                            isSlotInsideAvailability = studentSlotOk
                        )
                    }

                    // Requirement 3: Scheduling options ONLY show the two time zones: Teacher TZ or Student TZ
                    SelectorDropdown(
                        label = "Scheduling Time Zone (Teacher or Student TZ Only)",
                        selectedLabel = twoTimeZoneChoices.firstOrNull { it.first == selectedTimeZone }?.second ?: selectedTimeZone,
                        options = twoTimeZoneChoices,
                        optionLabel = { it.second },
                        onSelect = { selectedTimeZone = it.first }
                    )

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Session Title *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = topic,
                        onValueChange = { topic = it },
                        label = { Text("Session Topic (included in class email)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dateStr,
                        onValueChange = { dateStr = it },
                        label = { Text("Start Date (YYYY-MM-DD) *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startTime,
                            onValueChange = { startTime = it },
                            label = { Text("Start HH:mm") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = endTime,
                            onValueChange = { endTime = it },
                            label = { Text("End HH:mm") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Requirement 8: Option to add Weekly recurring sessions & strict check against allowed hours
                    val weekChoices = listOf(1, 2, 4, 6, 8, 12)
                    SelectorDropdown(
                        label = "Weekly Sessions (Recurrence)",
                        selectedLabel = if (repeatWeeks == 1) "Single Session (1 week)" else "Weekly for $repeatWeeks weeks ($repeatWeeks sessions)",
                        options = weekChoices,
                        optionLabel = { w ->
                            val reqHrs = formatMinutesAsHours(singleSessionMinutes * w)
                            if (w == 1) "Single Session ($reqHrs total)" else "Weekly for $w weeks ($reqHrs total)"
                        },
                        onSelect = { repeatWeeks = it }
                    )

                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (exceedsCreditedHours) OctaveRose.copy(alpha = 0.12f) else OctaveEmeraldBg
                    ) {
                        Text(
                            text = if (exceedsCreditedHours) {
                                "⚠ Cannot schedule ${formatMinutesAsHours(totalMinutesRequired)} across $repeatWeeks week(s): Student only has ${formatMinutesAsHours(remainingMinutes)} remaining credited hours."
                            } else {
                                "✓ Scheduling $repeatWeeks weekly session(s) requires ${formatMinutesAsHours(totalMinutesRequired)} of ${formatMinutesAsHours(remainingMinutes)} remaining hours."
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (exceedsCreditedHours) OctaveRose else OctaveEmerald,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    // Requirement 18: Both Admin and Teacher can override out-of-availability, requiring confirmation from both Teacher & Student
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = overrideAvailability,
                            onCheckedChange = { overrideAvailability = it }
                        )
                        Text(
                            text = "Override availability (if outside hours, requires confirmation from BOTH Teacher & Student)",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val asg = selectedAssignment ?: return@Button
                    onSchedule(
                        title.ifBlank { "${asg.courseName} Session" },
                        asg.studentId,
                        asg.studentName,
                        asg.teacherId,
                        asg.teacherName,
                        asg.courseId,
                        asg.courseName,
                        dateStr.trim(),
                        startTime.trim(),
                        endTime.trim(),
                        selectedTimeZone,
                        topic,
                        overrideAvailability,
                        repeatWeeks
                    )
                },
                enabled = selectedAssignment != null &&
                    dateStr.length == 10 &&
                    startTime.length == 5 &&
                    endTime.length == 5 &&
                    !exceedsCreditedHours &&
                    (!isOutOfAvail || overrideAvailability)
            ) {
                Text(if (repeatWeeks > 1) "Schedule $repeatWeeks Weeks" else "Schedule")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Requirement 3, 17, 18:
 * Student requests a session from their paired teacher:
 * - Shows paired Teacher's availability & timezone via AvailabilitySummaryBox.
 * - Time zone selector shows only the paired Teacher & Student time zones.
 */
@Composable
private fun StudentRequestSessionDialog(
    account: UserAccount,
    state: OctaveDashboardState,
    defaultDate: String,
    onDismiss: () -> Unit,
    onSubmitRequest: (TeacherStudentAssignment, String, String, String, String, String, String) -> Unit
) {
    val myAssignments = state.assignments.filter { it.status == "ACTIVE" && it.studentId == account.uid }
    var selectedAssignment by remember { mutableStateOf(myAssignments.firstOrNull()) }
    var title by remember { mutableStateOf("") }
    var topic by remember { mutableStateOf("") }
    var dateStr by remember { mutableStateOf(defaultDate) }
    var startTime by remember { mutableStateOf("16:00") }
    var endTime by remember { mutableStateOf("17:00") }

    val teacherUser = selectedAssignment?.let { asg -> state.users.firstOrNull { it.uid == asg.teacherId } }
    val teacherAvail = selectedAssignment?.let { asg -> state.availabilities.firstOrNull { it.userId == asg.teacherId } }
    val myAvail = state.availabilities.firstOrNull { it.userId == account.uid }
    val myBalance = state.hourBalances.firstOrNull { it.studentId == account.uid }

    val teacherTz = teacherUser?.preferredTimeZone?.takeIf { it.isNotBlank() }
        ?: teacherAvail?.timeZone?.takeIf { it.isNotBlank() }
        ?: DEFAULT_TIMEZONE
    val studentTz = account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }

    val twoTimeZoneChoices = remember(teacherTz, studentTz) {
        pairedTimeZoneChoices(teacherTz, studentTz)
    }
    var selectedTimeZone by remember(teacherTz, studentTz) { mutableStateOf(studentTz) }

    val startEpoch = remember(dateStr, startTime, selectedTimeZone) {
        parseSessionEpochMillis(dateStr.trim(), startTime.trim(), selectedTimeZone)
    }
    val endEpoch = remember(dateStr, endTime, selectedTimeZone) {
        parseSessionEpochMillis(dateStr.trim(), endTime.trim(), selectedTimeZone)
    }
    val teacherSlotOk = remember(teacherAvail, startEpoch, endEpoch) {
        if (startEpoch != null && endEpoch != null && endEpoch > startEpoch) {
            isSlotWithinUserAvailability(teacherAvail, startEpoch, endEpoch)
        } else true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Request Class Session") },
        text = {
            if (myAssignments.isEmpty()) {
                Text("You don't have an assigned teacher yet. Please wait for Admin to pair you with a tutor.")
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "Request a session from your paired teacher. Both your Teacher and Admin will confirm your request.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StudentHoursSummaryStrip(balance = myBalance)
                    SelectorDropdown(
                        label = "Course & Tutor",
                        selectedLabel = selectedAssignment?.let { "${it.courseName} — ${it.teacherName}" } ?: "Select",
                        options = myAssignments,
                        optionLabel = { "${it.courseName} — ${it.teacherName}" },
                        onSelect = { selectedAssignment = it }
                    )

                    selectedAssignment?.let { asg ->
                        AvailabilitySummaryBox(
                            label = "Teacher Availability",
                            userName = asg.teacherName,
                            userTimeZone = teacherTz,
                            availability = teacherAvail,
                            isSlotInsideAvailability = teacherSlotOk
                        )
                    }
                    if (myAvail != null) {
                        Text(
                            "Your Avail: Mon–Fri ${myAvail.monday} • Sat ${myAvail.saturday} • Sun ${myAvail.sunday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    SelectorDropdown(
                        label = "Time Zone (Your TZ or Teacher TZ)",
                        selectedLabel = twoTimeZoneChoices.firstOrNull { it.first == selectedTimeZone }?.second ?: selectedTimeZone,
                        options = twoTimeZoneChoices,
                        optionLabel = { it.second },
                        onSelect = { selectedTimeZone = it.first }
                    )

                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Session Title *") }, singleLine = true)
                    OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("Topic / Doubts to Cover") }, singleLine = true)
                    OutlinedTextField(value = dateStr, onValueChange = { dateStr = it }, label = { Text("Date (YYYY-MM-DD) *") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Start HH:mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("End HH:mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val asg = selectedAssignment ?: return@Button
                    onSubmitRequest(
                        asg,
                        title.ifBlank { "${asg.courseName} Session Request" },
                        topic,
                        dateStr.trim(),
                        startTime.trim(),
                        endTime.trim(),
                        selectedTimeZone
                    )
                },
                enabled = selectedAssignment != null && dateStr.length == 10 && startTime.length == 5 && endTime.length == 5
            ) { Text("Send Request") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Requirement 11: Reschedule Session Dialog with mandatory remarks.
 */
@Composable
private fun RescheduleSessionDialog(
    session: ClassSession,
    state: OctaveDashboardState,
    onDismiss: () -> Unit,
    onConfirmReschedule: (String, String, String, String, String) -> Unit
) {
    var newDate by remember(session) { mutableStateOf(session.sessionDate) }
    var newStart by remember(session) { mutableStateOf(session.startTime) }
    var newEnd by remember(session) { mutableStateOf(session.endTime) }
    var remarks by remember { mutableStateOf("") }

    val teacherTz = state.users.firstOrNull { it.uid == session.teacherId }?.preferredTimeZone ?: session.timeZone
    val studentTz = state.users.firstOrNull { it.uid == session.studentId }?.preferredTimeZone ?: session.timeZone
    val twoTimeZoneChoices = remember(teacherTz, studentTz) { pairedTimeZoneChoices(teacherTz, studentTz) }
    var selectedTz by remember(session) { mutableStateOf(session.timeZone) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reschedule Session") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Rescheduling '${session.title}' (${session.teacherName} & ${session.studentName}). Remarks are required.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SelectorDropdown(
                    label = "Time Zone (Teacher or Student TZ)",
                    selectedLabel = twoTimeZoneChoices.firstOrNull { it.first == selectedTz }?.second ?: selectedTz,
                    options = twoTimeZoneChoices,
                    optionLabel = { it.second },
                    onSelect = { selectedTz = it.first }
                )
                OutlinedTextField(
                    value = newDate,
                    onValueChange = { newDate = it },
                    label = { Text("New Date (YYYY-MM-DD) *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newStart,
                        onValueChange = { newStart = it },
                        label = { Text("New Start HH:mm *") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = newEnd,
                        onValueChange = { newEnd = it },
                        label = { Text("New End HH:mm *") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Required Remarks / Reason for Rescheduling *") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reschedule_remarks_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmReschedule(newDate.trim(), newStart.trim(), newEnd.trim(), selectedTz, remarks.trim())
                },
                enabled = newDate.trim().length == 10 &&
                    newStart.trim().length == 5 &&
                    newEnd.trim().length == 5 &&
                    remarks.trim().length >= 3
            ) { Text("Confirm Reschedule") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

/**
 * Requirement 11: Suspend / Cancel / Resume Session Dialog with mandatory remarks.
 */
@Composable
private fun SessionStatusRemarksDialog(
    session: ClassSession,
    targetStatus: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var remarks by remember { mutableStateOf("") }
    val actionTitle = when (targetStatus) {
        "SUSPENDED" -> "Suspend Class Session"
        "CANCELLED" -> "Cancel Class Session"
        else -> "Resume Class Session"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(actionTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Updating '${session.title}' on ${session.sessionDate} to $targetStatus. Please provide mandatory remarks explaining the reason.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Mandatory Remarks / Reason *") },
                    minLines = 2,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("session_status_remarks_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(remarks.trim()) },
                enabled = remarks.trim().length >= 3,
                colors = ButtonDefaults.buttonColors(
                    containerColor = when (targetStatus) {
                        "CANCELLED" -> OctaveRose
                        "SUSPENDED" -> OctaveAmber
                        else -> OctaveEmerald
                    }
                )
            ) { Text("Confirm ${targetStatus.lowercase().replaceFirstChar { it.uppercase() }}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Back") } }
    )
}

/**
 * Requirement 13: Post-Class Smiley Feedback Dialog (Sad 😞, Normal 😐, Happy 😊)
 * For both Student -> Teacher (updates Teacher's rating out of 5.0) and Teacher -> Student.
 */
@Composable
private fun SessionSmileyFeedbackDialog(
    session: ClassSession,
    viewerRole: UserRole,
    onDismiss: () -> Unit,
    onSubmitFeedback: (FeedbackMood, String?) -> Unit
) {
    val initialMood = remember(session, viewerRole) {
        val raw = if (viewerRole == UserRole.STUDENT) session.studentFeedbackMood else session.teacherFeedbackMood
        FeedbackMood.fromRaw(raw) ?: FeedbackMood.HAPPY
    }
    val initialComment = remember(session, viewerRole) {
        if (viewerRole == UserRole.STUDENT) session.studentFeedbackComment.orEmpty() else session.teacherFeedbackComment.orEmpty()
    }

    var selectedMood by remember { mutableStateOf(initialMood) }
    var comment by remember { mutableStateOf(initialComment) }

    val targetLabel = if (viewerRole == UserRole.STUDENT) "Teacher ${session.teacherName}" else "Student ${session.studentName}"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Class Feedback for $targetLabel") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = if (viewerRole == UserRole.STUDENT) {
                        "How was your completed session '${session.title}'? Your smiley feedback calculates ${session.teacherName}'s rating out of 5.0."
                    } else {
                        "How was ${session.studentName}'s engagement in '${session.title}'?"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FeedbackMood.entries.forEach { mood ->
                        val isSelected = selectedMood == mood
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectedMood = mood }
                                .testTag("smiley_mood_${mood.name.lowercase()}")
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(mood.emoji, style = MaterialTheme.typography.headlineMedium)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = mood.label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    text = "${mood.scoreOutOf5}/5",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = comment,
                    onValueChange = { comment = it },
                    label = { Text("Optional Feedback Comment") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmitFeedback(selectedMood, comment.takeIf { it.isNotBlank() }) }
            ) {
                Text("Submit ${selectedMood.emoji} Feedback")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun buildDateStrip(centerIso: String, days: Int): List<Pair<String, String>> {
    val tz = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
    val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
    val dayFmt = SimpleDateFormat("EEE", Locale.US).apply { timeZone = tz }
    val cal = Calendar.getInstance(tz)
    try {
        isoFmt.parse(centerIso)?.let { cal.time = it }
    } catch (_: Exception) { }
    cal.add(Calendar.DAY_OF_MONTH, -2)
    return List(days) {
        val pair = isoFmt.format(cal.time) to dayFmt.format(cal.time)
        cal.add(Calendar.DAY_OF_MONTH, 1)
        pair
    }
}
