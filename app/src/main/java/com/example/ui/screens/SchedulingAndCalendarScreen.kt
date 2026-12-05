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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.ClassSession
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.TeacherStudentAssignment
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
import com.example.ui.components.StudentHoursSummaryStrip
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
    historyOnly: Boolean = false,
    initialFilter: String? = null
) {
    val context = LocalContext.current
    val role = account.roleEnum
    val canSchedule = role == UserRole.ADMIN ||
        (role == UserRole.TEACHER && state.settings.teacherSchedulingEnabled && account.canScheduleSessions)
    val canRequest = role == UserRole.STUDENT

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
                timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
            }.format(Date())
        )
    }

    var showCreateDialog by remember { mutableStateOf(false) }
    var showStudentRequestDialog by remember { mutableStateOf(false) }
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
                "PENDING_APPROVAL" -> s.status == "PENDING_CONFIRMATION"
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
            subtitle = "TZ: ${account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }} • ${state.sessions.size} total" +
                if (pendingCount > 0) " • $pendingCount pending approval" else "",
            actionLabel = when {
                historyOnly -> null
                canSchedule -> "Schedule"
                canRequest -> "Request"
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
                options = listOf("TODAY", "UPCOMING", "PENDING_APPROVAL", "COMPLETED", "CANCELLED", "ALL"),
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
                    canSchedule -> "Schedule a class session within Teacher & Student available hours and remaining credited hours."
                    canRequest -> "Tap Request to propose a class session with your paired teacher (requires Teacher & Admin approval)."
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
                    attendanceStatus = attRecord?.status,
                    hasNotes = noteExists,
                    onJoinMeet = { url ->
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                    },
                    onRetryMeet = { viewModel.retryMeetGeneration(session) },
                    onApproveRequest = { viewModel.approveSessionRequest(session) },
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

    cancelTarget?.let { session ->
        ConfirmDestructiveDialog(
            title = if (session.status == "PENDING_CONFIRMATION") "Decline / Cancel Request?" else "Cancel Class Session?",
            message = "This will cancel '${session.title}' on ${session.sessionDate} and notify participants.",
            confirmLabel = "Confirm Cancel",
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(
    session: ClassSession,
    role: UserRole,
    attendanceStatus: String?,
    hasNotes: Boolean,
    onJoinMeet: (String) -> Unit,
    onRetryMeet: () -> Unit,
    onApproveRequest: () -> Unit,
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

        // Dual approval status indicators for Student-requested sessions
        if (session.status == "PENDING_CONFIRMATION") {
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatusPill(
                    text = if (session.teacherApproved) "Teacher: Approved" else "Teacher: Pending",
                    tone = if (session.teacherApproved) "APPROVED" else "PENDING"
                )
                StatusPill(
                    text = if (session.adminApproved) "Admin: Approved" else "Admin: Pending",
                    tone = if (session.adminApproved) "APPROVED" else "PENDING"
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val canTeacherApprove = role == UserRole.TEACHER && !session.teacherApproved
                val canAdminApprove = role == UserRole.ADMIN && !session.adminApproved
                if (canTeacherApprove || canAdminApprove) {
                    Button(
                        onClick = onApproveRequest,
                        colors = ButtonDefaults.buttonColors(containerColor = OctaveEmerald),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("approve_session_${session.id}")
                    ) {
                        Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (role == UserRole.ADMIN) "Approve as Admin" else "Approve as Teacher")
                    }
                    OutlinedButton(onClick = onCancel, shape = RoundedCornerShape(10.dp)) {
                        Text("Decline", color = OctaveRose)
                    }
                } else if (role == UserRole.STUDENT) {
                    OutlinedButton(onClick = onCancel, shape = RoundedCornerShape(10.dp)) {
                        Text("Withdraw Request", color = OctaveRose)
                    }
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
            }
            if (!session.meetError.isNullOrBlank() && session.meetStatus == "FAILED") {
                Spacer(Modifier.height(4.dp))
                Text(session.meetError, style = MaterialTheme.typography.bodySmall, color = OctaveRose)
            }

            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    OutlinedButton(onClick = onRetryMeet, shape = RoundedCornerShape(10.dp)) {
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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

    val teacherAvail = selectedAssignment?.let { asg -> state.availabilities.firstOrNull { it.userId == asg.teacherId } }
    val studentAvail = selectedAssignment?.let { asg -> state.availabilities.firstOrNull { it.userId == asg.studentId } }
    val studentBalance = selectedAssignment?.let { asg -> state.hourBalances.firstOrNull { it.studentId == asg.studentId } }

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
                    SelectorDropdown(
                        label = "Paired Teacher & Student",
                        selectedLabel = selectedAssignment?.let { "${it.studentName} — ${it.courseName} (${it.teacherName})" } ?: "Select",
                        options = activeAssignments,
                        optionLabel = { "${it.studentName} — ${it.courseName} (${it.teacherName})" },
                        onSelect = { selectedAssignment = it }
                    )
                    StudentHoursSummaryStrip(balance = studentBalance)
                    if (teacherAvail != null) {
                        Text(
                            "Teacher Avail: Mon–Fri ${teacherAvail.monday} • Sat ${teacherAvail.saturday} • Sun ${teacherAvail.sunday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (studentAvail != null) {
                        Text(
                            "Student Avail: Mon–Fri ${studentAvail.monday} • Sat ${studentAvail.saturday} • Sun ${studentAvail.sunday}",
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
                            Text("Admin override availability windows", style = MaterialTheme.typography.bodySmall)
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
    var timeZone by remember { mutableStateOf(account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }) }

    val teacherAvail = selectedAssignment?.let { asg -> state.availabilities.firstOrNull { it.userId == asg.teacherId } }
    val myAvail = state.availabilities.firstOrNull { it.userId == account.uid }
    val myBalance = state.hourBalances.firstOrNull { it.studentId == account.uid }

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
                        "Session requests require approval from BOTH your Teacher and Admin, and must fit available hours & your credited balance.",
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
                    if (teacherAvail != null) {
                        Text(
                            "Teacher Avail: Mon–Fri ${teacherAvail.monday} • Sat ${teacherAvail.saturday} • Sun ${teacherAvail.sunday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (myAvail != null) {
                        Text(
                            "Your Avail: Mon–Fri ${myAvail.monday} • Sat ${myAvail.saturday} • Sun ${myAvail.sunday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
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
                        timeZone.trim()
                    )
                },
                enabled = selectedAssignment != null && dateStr.length == 10 && startTime.length == 5 && endTime.length == 5
            ) { Text("Send Request") }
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
