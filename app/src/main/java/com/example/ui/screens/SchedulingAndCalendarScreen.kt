package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.EventNote
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Refresh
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
import androidx.compose.runtime.getValue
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
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FilterChipBar
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveSearchBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveEmerald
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
    historyOnly: Boolean = false
) {
    val context = LocalContext.current
    val role = account.roleEnum
    val canSchedule = role == UserRole.ADMIN ||
        (role == UserRole.TEACHER && state.settings.teacherSchedulingEnabled && account.canScheduleSessions)

    var calendarMode by remember { mutableStateOf(initialCalendarMode) }
    var calendarRange by remember { mutableStateOf("WEEKLY") }
    var listFilter by remember { mutableStateOf(if (historyOnly) "COMPLETED" else "UPCOMING") }
    var search by remember { mutableStateOf("") }
    var selectedDate by remember {
        mutableStateOf(
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
            }.format(Date())
        )
    }

    var showCreateDialog by remember { mutableStateOf(false) }
    var cancelTarget by remember { mutableStateOf<ClassSession?>(null) }
    var attendanceTarget by remember { mutableStateOf<ClassSession?>(null) }
    var noteTarget by remember { mutableStateOf<ClassSession?>(null) }

    val todayStr = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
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
                "UPCOMING" -> s.sessionDate >= todayStr && s.status in listOf("SCHEDULED", "RESCHEDULED", "PENDING_CONFIRMATION")
                "COMPLETED" -> s.status == "COMPLETED"
                "CANCELLED" -> s.status == "CANCELLED"
                else -> true
            }
        }
        matchesQuery && matchesBucket
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = when {
                historyOnly -> "Session History"
                calendarMode -> "Class Calendar"
                role == UserRole.STUDENT -> "My Classes"
                else -> "Class Sessions"
            },
            subtitle = "Timezone: ${account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }} • ${state.sessions.size} total session(s)",
            actionLabel = if (canSchedule && !historyOnly) "Schedule" else null,
            actionTestTag = "schedule_session_button",
            onAction = if (canSchedule && !historyOnly) ({ showCreateDialog = true }) else null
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
            // Interactive 7-day selector strip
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
                options = listOf("TODAY", "UPCOMING", "COMPLETED", "CANCELLED", "ALL"),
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
                description = if (canSchedule) "Schedule a class session with automatic conflict checking and Google Meet integration." else "Your scheduled classes will appear here.",
                actionLabel = if (canSchedule && !historyOnly) "Schedule Session" else null,
                onAction = if (canSchedule && !historyOnly) ({ showCreateDialog = true }) else null
            )
        } else {
            filtered.forEach { session ->
                val noteExists = state.sessionNotes.any { it.sessionId == session.id }
                val attRecord = state.attendance.firstOrNull { it.sessionId == session.id }
                SessionCard(
                    session = session,
                    role = role,
                    attendanceStatus = attRecord?.status,
                    hasNotes = noteExists,
                    onJoinMeet = { url ->
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        context.startActivity(intent)
                    },
                    onRetryMeet = { viewModel.retryMeetGeneration(session) },
                    onMarkCompleted = { viewModel.updateSessionStatus(session, "COMPLETED") },
                    onCancel = { cancelTarget = session },
                    onRecordAttendance = { attendanceTarget = session },
                    onOpenNotes = { noteTarget = session }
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
            onSchedule = { title, studentId, studentName, teacherId, teacherName, courseId, courseName, date, start, end, tz, topic, overrideAvail ->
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
                    overrideAvailability = overrideAvail
                )
                showCreateDialog = false
            }
        )
    }

    cancelTarget?.let { session ->
        ConfirmDestructiveDialog(
            title = "Cancel Class Session?",
            message = "This will cancel '${session.title}' on ${session.sessionDate} and notify participants.",
            confirmLabel = "Cancel Session",
            onConfirm = {
                viewModel.updateSessionStatus(session, "CANCELLED")
                cancelTarget = null
            },
            onDismiss = { cancelTarget = null }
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

@Composable
private fun SessionCard(
    session: ClassSession,
    role: UserRole,
    attendanceStatus: String?,
    hasNotes: Boolean,
    onJoinMeet: (String) -> Unit,
    onRetryMeet: () -> Unit,
    onMarkCompleted: () -> Unit,
    onCancel: () -> Unit,
    onRecordAttendance: () -> Unit,
    onOpenNotes: () -> Unit
) {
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

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusPill(text = session.meetStatusEnum.label, tone = session.meetStatus)
            attendanceStatus?.let { StatusPill(text = "Att: $it", tone = it) }
        }
        if (!session.meetError.isNullOrBlank() && session.meetStatus == "FAILED") {
            Spacer(Modifier.height(4.dp))
            Text(session.meetError, style = MaterialTheme.typography.bodySmall, color = OctaveRose)
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (session.hasValidMeetUrl) {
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
            } else if (role != UserRole.STUDENT && session.status != "CANCELLED") {
                OutlinedButton(
                    onClick = onRetryMeet,
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Generate Meet", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (session.meetStatus == "FAILED") "Retry Meet" else "Generate Meet")
                }
            }

            if (role == UserRole.STUDENT && hasNotes) {
                OutlinedButton(onClick = onOpenNotes, shape = RoundedCornerShape(10.dp)) {
                    Icon(Icons.Outlined.EventNote, contentDescription = "Notes", modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("View Notes")
                }
            }
        }

        if (role != UserRole.STUDENT && session.status != "CANCELLED") {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                if (session.status != "COMPLETED") {
                    TextButton(onClick = onMarkCompleted) { Text("Complete") }
                    TextButton(onClick = onCancel) { Text("Cancel", color = OctaveRose) }
                }
            }
        }
    }
}

@Composable
private fun ScheduleSessionDialog(
    account: UserAccount,
    state: OctaveDashboardState,
    defaultDate: String,
    onDismiss: () -> Unit,
    onSchedule: (String, String, String, String, String, String, String, String, String, String, String, String, Boolean) -> Unit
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
    var timeZone by remember { mutableStateOf(state.settings.defaultTimeZone.ifBlank { DEFAULT_TIMEZONE }) }
    var overrideAvailability by remember { mutableStateOf(false) }

    val selectedTeacherAvailability = selectedAssignment?.let { asg ->
        state.availabilities.firstOrNull { it.teacherId == asg.teacherId }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule Class Session") },
        text = {
            if (activeAssignments.isEmpty()) {
                Text("No active teacher-student assignments found. Assign a teacher to a student first.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorDropdown(
                        label = "Assigned Pair (Course)",
                        selectedLabel = selectedAssignment?.let { "${it.studentName} — ${it.courseName} (${it.teacherName})" } ?: "Select",
                        options = activeAssignments,
                        optionLabel = { "${it.studentName} — ${it.courseName} (${it.teacherName})" },
                        onSelect = { selectedAssignment = it }
                    )
                    if (selectedTeacherAvailability != null) {
                        Text(
                            "Availability: Mon-Fri ${selectedTeacherAvailability.monday}, Sat ${selectedTeacherAvailability.saturday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Session Title *") }, singleLine = true)
                    OutlinedTextField(value = topic, onValueChange = { topic = it }, label = { Text("Session Topic") }, singleLine = true)
                    OutlinedTextField(value = dateStr, onValueChange = { dateStr = it }, label = { Text("Date (YYYY-MM-DD) *") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = startTime, onValueChange = { startTime = it }, label = { Text("Start HH:mm") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = endTime, onValueChange = { endTime = it }, label = { Text("End HH:mm") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = timeZone, onValueChange = { timeZone = it }, label = { Text("Time Zone") }, singleLine = true)
                    if (isAdmin) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = overrideAvailability, onCheckedChange = { overrideAvailability = it })
                            Text("Admin override teacher availability", style = MaterialTheme.typography.bodySmall)
                        }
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
                        timeZone.trim(),
                        topic,
                        overrideAvailability
                    )
                },
                enabled = selectedAssignment != null && dateStr.length == 10 && startTime.length == 5 && endTime.length == 5
            ) { Text("Schedule") }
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
