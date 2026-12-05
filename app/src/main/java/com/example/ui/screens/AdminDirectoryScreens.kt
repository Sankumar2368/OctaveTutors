package com.example.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Grading
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.SupervisorAccount
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.Course
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.TeacherAvailability
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.ui.components.BarDatum
import com.example.ui.components.ChartPalette
import com.example.ui.components.ConfirmDestructiveDialog
import com.example.ui.components.DonutBreakdownCard
import com.example.ui.components.DonutSegment
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FilterChipBar
import com.example.ui.components.HorizontalBarChartCard
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveSearchBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.components.VerticalBarChartCard
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveNavy800
import com.example.ui.theme.OctaveRose
import com.example.ui.theme.OctaveSky
import com.example.ui.theme.OctaveViolet600
import com.example.ui.viewmodel.OctaveDashboardState
import com.example.ui.viewmodel.OctaveViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminDashboardScreen(
    state: OctaveDashboardState,
    onQuickNavigate: (String) -> Unit
) {
    val students = state.users.filter { it.role == "STUDENT" }
    val teachers = state.users.filter { it.role == "TEACHER" }
    val activeStudents = students.count { it.status == "ACTIVE" }
    val pendingStudents = students.count { it.status == "PENDING_APPROVAL" }
    val activeTeachers = teachers.count { it.status == "ACTIVE" }
    val pendingTeachers = teachers.count { it.status == "PENDING_APPROVAL" }
    val activeCourses = state.courses.count { it.status == "ACTIVE" }

    val todayStr = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
        }.format(Date())
    }
    val todaySessions = state.sessions.count { it.sessionDate == todayStr && it.status != "CANCELLED" }
    val upcomingSessions = state.sessions.count { it.sessionDate >= todayStr && it.status == "SCHEDULED" }
    val completedSessions = state.sessions.count { it.status == "COMPLETED" }
    val cancelledSessions = state.sessions.count { it.status == "CANCELLED" }
    val pendingHwReviews = state.homework.count { it.status == "SUBMITTED" || it.status == "UNDER_REVIEW" }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionHeader(
            title = "Executive Overview",
            subtitle = "Real-time academy metrics synced from Firestore"
        )

        // 12 KPI Overview Grid (2 columns compact, wraps smoothly on wide screens)
        val metrics = listOf(
            MetricSpec("Total Students", students.size.toString(), "$activeStudents active", Icons.Outlined.School, OctaveNavy800),
            MetricSpec("Pending Students", pendingStudents.toString(), "Awaiting approval", Icons.Outlined.HourglassEmpty, OctaveAmber),
            MetricSpec("Total Teachers", teachers.size.toString(), "$activeTeachers active", Icons.Outlined.SupervisorAccount, OctaveViolet600),
            MetricSpec("Pending Teachers", pendingTeachers.toString(), "Awaiting approval", Icons.Outlined.AssignmentInd, OctaveAmber),
            MetricSpec("Active Courses", activeCourses.toString(), "${state.courses.size} total", Icons.Outlined.Book, OctaveSky),
            MetricSpec("Today's Sessions", todaySessions.toString(), todayStr, Icons.Outlined.Schedule, OctaveEmerald),
            MetricSpec("Upcoming Sessions", upcomingSessions.toString(), "Scheduled ahead", Icons.Outlined.CalendarMonth, OctaveNavy800),
            MetricSpec("Completed Sessions", completedSessions.toString(), "Delivered classes", Icons.Outlined.CheckCircle, OctaveEmerald),
            MetricSpec("Cancelled Sessions", cancelledSessions.toString(), "Cancelled", Icons.Outlined.EventBusy, OctaveRose),
            MetricSpec("Pending Reviews", pendingHwReviews.toString(), "Homework to grade", Icons.Outlined.Grading, OctaveViolet600)
        )

        metrics.chunked(2).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                rowItems.forEach { m ->
                    KpiMetricCard(
                        label = m.label,
                        value = m.value,
                        subtitle = m.subtitle,
                        icon = m.icon,
                        accentColor = m.color,
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }

        if (pendingStudents + pendingTeachers > 0) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Pending Registrations", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "${pendingStudents + pendingTeachers} account(s) need review before portal access.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { onQuickNavigate(if (pendingStudents > 0) "students" else "teachers") },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Review")
                    }
                }
            }
        }

        // Charts from Real Database Data
        val sessionsByMonth = state.sessions
            .groupBy { it.sessionDate.take(7).ifBlank { "Other" } }
            .entries.sortedBy { it.key }.takeLast(6)
            .mapIndexed { idx, (month, list) ->
                BarDatum(month.takeLast(5), list.size.toFloat(), ChartPalette[idx % ChartPalette.size])
            }
        VerticalBarChartCard(
            title = "Sessions by Month",
            subtitle = "Actual scheduled & completed classes in Firestore",
            data = sessionsByMonth
        )

        val teacherWorkload = state.sessions
            .filter { it.status != "CANCELLED" }
            .groupBy { it.teacherName.ifBlank { "Unassigned" } }
            .entries.sortedByDescending { it.value.size }
            .mapIndexed { idx, (name, list) ->
                BarDatum(name, list.size.toFloat(), ChartPalette[idx % ChartPalette.size])
            }
        HorizontalBarChartCard(
            title = "Teacher Workload",
            subtitle = "Non-cancelled sessions per teacher",
            data = teacherWorkload
        )

        val courseEnrollments = state.courses
            .sortedByDescending { it.enrolledStudentIds.size }
            .mapIndexed { idx, c ->
                BarDatum(c.name, c.enrolledStudentIds.size.toFloat(), ChartPalette[idx % ChartPalette.size])
            }
        HorizontalBarChartCard(
            title = "Student Enrollment by Course",
            subtitle = "Active enrolled students per course",
            data = courseEnrollments
        )

        val attPresent = state.attendance.count { it.status == "PRESENT" }.toFloat()
        val attLate = state.attendance.count { it.status == "LATE" }.toFloat()
        val attExcused = state.attendance.count { it.status == "EXCUSED" }.toFloat()
        val attAbsent = state.attendance.count { it.status == "ABSENT" }.toFloat()
        DonutBreakdownCard(
            title = "Attendance Statistics",
            subtitle = "Recorded across all sessions",
            centerLabel = state.attendance.size.toString(),
            segments = listOf(
                DonutSegment("Present", attPresent, OctaveEmerald),
                DonutSegment("Late", attLate, OctaveAmber),
                DonutSegment("Excused", attExcused, OctaveSky),
                DonutSegment("Absent", attAbsent, OctaveRose)
            )
        )

        val hwDone = state.homework.count { it.status == "COMPLETED" }.toFloat()
        val hwSub = state.homework.count { it.status == "SUBMITTED" || it.status == "UNDER_REVIEW" }.toFloat()
        val hwRev = state.homework.count { it.status == "REVISION_REQUIRED" }.toFloat()
        val hwOpen = state.homework.count { it.status == "ASSIGNED" || it.status == "PENDING" || it.status == "OVERDUE" }.toFloat()
        DonutBreakdownCard(
            title = "Homework Completion",
            subtitle = "Submission & review status distribution",
            centerLabel = state.homework.size.toString(),
            segments = listOf(
                DonutSegment("Completed", hwDone, OctaveEmerald),
                DonutSegment("Submitted", hwSub, OctaveSky),
                DonutSegment("Revision", hwRev, OctaveAmber),
                DonutSegment("Pending", hwOpen, OctaveRose)
            )
        )
    }
}

private data class MetricSpec(
    val label: String,
    val value: String,
    val subtitle: String,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val color: androidx.compose.ui.graphics.Color
)

@Composable
fun AdminUsersManagementScreen(
    roleFilter: UserRole,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf("ALL") }
    var showAddDialog by remember { mutableStateOf(false) }
    var confirmActionUser by remember { mutableStateOf<Pair<UserAccount, String>?>(null) }
    var editingAvailabilityFor by remember { mutableStateOf<UserAccount?>(null) }

    val roleUsers = state.users.filter { it.role == roleFilter.name }
    val filtered = roleUsers.filter { u ->
        val matchesStatus = statusFilter == "ALL" || u.status == statusFilter
        val q = search.trim().lowercase()
        val matchesQuery = q.isBlank() ||
            u.fullName.lowercase().contains(q) ||
            u.email.lowercase().contains(q) ||
            (u.subjectExpertise?.lowercase()?.contains(q) == true) ||
            (u.courseInterest?.lowercase()?.contains(q) == true)
        matchesStatus && matchesQuery
    }

    val title = if (roleFilter == UserRole.STUDENT) "Students Directory" else "Teachers Directory"
    val addLabel = if (roleFilter == UserRole.STUDENT) "Add Student" else "Add Teacher"

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = title,
            subtitle = "${roleUsers.size} total • ${roleUsers.count { it.status == "PENDING_APPROVAL" }} pending approval",
            actionLabel = addLabel,
            actionTestTag = "add_${roleFilter.name.lowercase()}_button",
            onAction = { showAddDialog = true }
        )

        OctaveSearchBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = "Search by name, email, or subject..."
        )

        FilterChipBar(
            options = listOf("ALL", "PENDING_APPROVAL", "ACTIVE", "SUSPENDED", "REJECTED"),
            selected = statusFilter,
            onSelect = { statusFilter = it }
        )

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = if (roleFilter == UserRole.STUDENT) Icons.Outlined.School else Icons.Outlined.SupervisorAccount,
                title = "No ${roleFilter.name.lowercase()}s found",
                description = "Approve incoming registrations or add a ${roleFilter.name.lowercase()} profile manually.",
                actionLabel = addLabel,
                onAction = { showAddDialog = true }
            )
        } else {
            filtered.forEach { user ->
                val userAssignments = state.assignments.filter {
                    (roleFilter == UserRole.TEACHER && it.teacherId == user.uid) ||
                        (roleFilter == UserRole.STUDENT && it.studentId == user.uid)
                }
                val userSessions = state.sessions.count {
                    (roleFilter == UserRole.TEACHER && it.teacherId == user.uid) ||
                        (roleFilter == UserRole.STUDENT && it.studentId == user.uid)
                }
                val availability = state.availabilities.firstOrNull { it.teacherId == user.uid }

                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(user.fullName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                user.email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(text = user.status)
                    }

                    Spacer(Modifier.height(8.dp))
                    if (roleFilter == UserRole.STUDENT) {
                        if (!user.courseInterest.isNullOrBlank()) {
                            Text("Course Interest: ${user.courseInterest}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (!user.parentEmail.isNullOrBlank()) {
                            Text("Parent Email: ${user.parentEmail}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else {
                        if (!user.subjectExpertise.isNullOrBlank()) {
                            Text("Expertise: ${user.subjectExpertise}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (!user.bio.isNullOrBlank()) {
                            Text(user.bio, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${userAssignments.size} assignment(s) • $userSessions session(s) • OTP ${if (user.emailOtpVerified) "verified" else "pending"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (roleFilter == UserRole.TEACHER && user.status == "ACTIVE") {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Allow Session Scheduling", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = user.canScheduleSessions,
                                onCheckedChange = { viewModel.adminToggleTeacherScheduling(user, it) }
                            )
                        }
                        if (availability != null) {
                            Text(
                                "Mon–Fri: ${availability.monday} • Sat: ${availability.saturday} • Sun: ${availability.sunday}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (user.status) {
                            "PENDING_APPROVAL" -> {
                                Button(
                                    onClick = { viewModel.adminUpdateUserStatus(user, "ACTIVE") },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = OctaveEmerald),
                                    modifier = Modifier.testTag("approve_user_${user.uid}")
                                ) { Text("Approve") }
                                OutlinedButton(
                                    onClick = { confirmActionUser = user to "REJECTED" },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Reject", color = OctaveRose) }
                            }
                            "ACTIVE" -> {
                                if (roleFilter == UserRole.TEACHER) {
                                    OutlinedButton(
                                        onClick = { editingAvailabilityFor = user },
                                        shape = RoundedCornerShape(10.dp)
                                    ) { Text("Availability") }
                                }
                                OutlinedButton(
                                    onClick = { confirmActionUser = user to "SUSPENDED" },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Suspend", color = OctaveRose) }
                            }
                            else -> {
                                Button(
                                    onClick = { viewModel.adminUpdateUserStatus(user, "ACTIVE") },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Reactivate") }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddUserDialog(
            role = roleFilter,
            onDismiss = { showAddDialog = false },
            onCreate = { name, email, parent, interest, expertise, bio, canSched ->
                viewModel.adminCreateUser(roleFilter, name, email, parent, interest, expertise, bio, canSched)
                showAddDialog = false
            }
        )
    }

    confirmActionUser?.let { (target, targetStatus) ->
        ConfirmDestructiveDialog(
            title = "${targetStatus.lowercase().replaceFirstChar { it.uppercase() }} ${target.fullName}?",
            message = "This will immediately update ${target.fullName}'s access permissions in Octave Tutors.",
            confirmLabel = targetStatus.lowercase().replaceFirstChar { it.uppercase() },
            onConfirm = {
                viewModel.adminUpdateUserStatus(target, targetStatus)
                confirmActionUser = null
            },
            onDismiss = { confirmActionUser = null }
        )
    }

    editingAvailabilityFor?.let { teacher ->
        val existing = state.availabilities.firstOrNull { it.teacherId == teacher.uid }
            ?: TeacherAvailability(teacherId = teacher.uid, teacherName = teacher.fullName, timeZone = DEFAULT_TIMEZONE)
        AvailabilityEditorDialog(
            initial = existing,
            isAdmin = true,
            onDismiss = { editingAvailabilityFor = null },
            onSave = { updated ->
                viewModel.saveAvailability(updated, isAdminSave = true)
                editingAvailabilityFor = null
            }
        )
    }
}

@Composable
private fun AddUserDialog(
    role: UserRole,
    onDismiss: () -> Unit,
    onCreate: (String, String, String?, String?, String?, String?, Boolean) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var parentEmail by remember { mutableStateOf("") }
    var courseInterest by remember { mutableStateOf("") }
    var subjectExpertise by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var canSchedule by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add ${if (role == UserRole.TEACHER) "Teacher" else "Student"}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name *") }, singleLine = true)
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email Address *") }, singleLine = true)
                if (role == UserRole.STUDENT) {
                    OutlinedTextField(value = parentEmail, onValueChange = { parentEmail = it }, label = { Text("Parent Email") }, singleLine = true)
                    OutlinedTextField(value = courseInterest, onValueChange = { courseInterest = it }, label = { Text("Course Interest") }, singleLine = true)
                } else {
                    OutlinedTextField(value = subjectExpertise, onValueChange = { subjectExpertise = it }, label = { Text("Subject Expertise *") }, singleLine = true)
                    OutlinedTextField(value = bio, onValueChange = { bio = it }, label = { Text("Short Bio") }, maxLines = 3)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = canSchedule, onCheckedChange = { canSchedule = it })
                        Text("Allow teacher to schedule sessions", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCreate(name, email, parentEmail, courseInterest, subjectExpertise, bio, canSchedule) },
                enabled = name.trim().length >= 2 && email.contains("@")
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AvailabilityEditorDialog(
    initial: TeacherAvailability,
    isAdmin: Boolean,
    onDismiss: () -> Unit,
    onSave: (TeacherAvailability) -> Unit
) {
    var mon by remember { mutableStateOf(initial.monday) }
    var tue by remember { mutableStateOf(initial.tuesday) }
    var wed by remember { mutableStateOf(initial.wednesday) }
    var thu by remember { mutableStateOf(initial.thursday) }
    var fri by remember { mutableStateOf(initial.friday) }
    var sat by remember { mutableStateOf(initial.saturday) }
    var sun by remember { mutableStateOf(initial.sunday) }
    var requestNote by remember { mutableStateOf(initial.pendingChangeNote.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isAdmin) "Weekly Availability — ${initial.teacherName}" else "Request Availability Update") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Format: HH:mm-HH:mm (e.g. 15:00-21:00) or Unavailable", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (isAdmin) {
                    OutlinedTextField(value = mon, onValueChange = { mon = it }, label = { Text("Monday") }, singleLine = true)
                    OutlinedTextField(value = tue, onValueChange = { tue = it }, label = { Text("Tuesday") }, singleLine = true)
                    OutlinedTextField(value = wed, onValueChange = { wed = it }, label = { Text("Wednesday") }, singleLine = true)
                    OutlinedTextField(value = thu, onValueChange = { thu = it }, label = { Text("Thursday") }, singleLine = true)
                    OutlinedTextField(value = fri, onValueChange = { fri = it }, label = { Text("Friday") }, singleLine = true)
                    OutlinedTextField(value = sat, onValueChange = { sat = it }, label = { Text("Saturday") }, singleLine = true)
                    OutlinedTextField(value = sun, onValueChange = { sun = it }, label = { Text("Sunday") }, singleLine = true)
                } else {
                    OutlinedTextField(
                        value = requestNote,
                        onValueChange = { requestNote = it },
                        label = { Text("Describe your requested weekly hours") },
                        minLines = 3
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        initial.copy(
                            monday = mon,
                            tuesday = tue,
                            wednesday = wed,
                            thursday = thu,
                            friday = fri,
                            saturday = sat,
                            sunday = sun,
                            pendingChangeNote = requestNote.takeIf { it.isNotBlank() }
                        )
                    )
                }
            ) { Text(if (isAdmin) "Save Availability" else "Submit Request") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AdminCoursesScreen(
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    var search by remember { mutableStateOf("") }
    var showCreateDialog by remember { mutableStateOf(false) }

    val filtered = state.courses.filter { c ->
        val q = search.trim().lowercase()
        q.isBlank() || c.name.lowercase().contains(q) || c.subject.lowercase().contains(q)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Courses Catalog",
            subtitle = "${state.courses.count { it.status == "ACTIVE" }} active • ${state.courses.size} total",
            actionLabel = "New Course",
            actionTestTag = "create_course_button",
            onAction = { showCreateDialog = true }
        )

        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Search courses or subjects...")

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.Book,
                title = "No courses created yet",
                description = "Create academic courses to assign teachers, enroll students, and schedule classes.",
                actionLabel = "Create First Course",
                onAction = { showCreateDialog = true }
            )
        } else {
            filtered.forEach { course ->
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(course.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${course.subject} • ${course.durationWeeks} weeks",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(text = course.status)
                    }
                    if (course.description.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(course.description, style = MaterialTheme.typography.bodySmall)
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${course.assignedTeacherIds.size} teacher(s) • ${course.enrolledStudentIds.size} student(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                val next = if (course.status == "ACTIVE") "ARCHIVED" else "ACTIVE"
                                viewModel.updateCourseStatus(course, next)
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(if (course.status == "ACTIVE") "Archive" else "Restore")
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var subject by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        var weeks by remember { mutableStateOf("12") }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Course") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Course Name *") }, singleLine = true)
                    OutlinedTextField(value = subject, onValueChange = { subject = it }, label = { Text("Subject *") }, singleLine = true)
                    OutlinedTextField(value = weeks, onValueChange = { weeks = it.filter { ch -> ch.isDigit() } }, label = { Text("Duration (Weeks)") }, singleLine = true)
                    OutlinedTextField(value = desc, onValueChange = { desc = it }, label = { Text("Description") }, maxLines = 3)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createCourse(name, desc, subject, weeks.toLongOrNull() ?: 12L)
                        showCreateDialog = false
                    },
                    enabled = name.trim().length >= 2 && subject.trim().length >= 2
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreateDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun AdminEnrollmentsAndAssignmentsScreen(
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    var search by remember { mutableStateOf("") }
    var showAssignDialog by remember { mutableStateOf(false) }
    var showEnrollDialog by remember { mutableStateOf(false) }

    val activeTeachers = state.users.filter { it.role == "TEACHER" && it.status == "ACTIVE" }
    val activeStudents = state.users.filter { it.role == "STUDENT" && it.status == "ACTIVE" }
    val activeCourses = state.courses.filter { it.status == "ACTIVE" }

    val filteredAssignments = state.assignments.filter { a ->
        val q = search.trim().lowercase()
        q.isBlank() ||
            a.teacherName.lowercase().contains(q) ||
            a.studentName.lowercase().contains(q) ||
            a.courseName.lowercase().contains(q)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Assignments & Enrollments",
            subtitle = "${state.assignments.size} teacher-student pairs • ${state.enrollments.size} course enrollments"
        )

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = { showAssignDialog = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("assign_teacher_student_button")
            ) { Text("Assign Teacher") }
            OutlinedButton(
                onClick = { showEnrollDialog = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).testTag("enroll_student_button")
            ) { Text("Enroll Student") }
        }

        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Filter by teacher, student, or course...")

        if (filteredAssignments.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.Group,
                title = "No teacher-student assignments yet",
                description = "Link active teachers with students and courses to unlock their isolated dashboards and scheduling.",
                actionLabel = "Assign Teacher to Student",
                onAction = { showAssignDialog = true }
            )
        } else {
            filteredAssignments.forEach { assignment ->
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(assignment.courseName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Teacher: ${assignment.teacherName}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "Student: ${assignment.studentName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(text = assignment.status)
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (assignment.status == "ACTIVE") {
                            OutlinedButton(
                                onClick = { viewModel.updateAssignmentStatus(assignment.id, "PAUSED") },
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Pause") }
                            OutlinedButton(
                                onClick = { viewModel.updateAssignmentStatus(assignment.id, "ENDED") },
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("End", color = OctaveRose) }
                        } else {
                            Button(
                                onClick = { viewModel.updateAssignmentStatus(assignment.id, "ACTIVE") },
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Reactivate") }
                        }
                    }
                }
            }
        }
    }

    if (showAssignDialog) {
        var selectedTeacher by remember { mutableStateOf(activeTeachers.firstOrNull()) }
        var selectedStudent by remember { mutableStateOf(activeStudents.firstOrNull()) }
        var selectedCourse by remember { mutableStateOf(activeCourses.firstOrNull()) }

        AlertDialog(
            onDismissRequest = { showAssignDialog = false },
            title = { Text("Assign Teacher to Student") },
            text = {
                if (activeTeachers.isEmpty() || activeStudents.isEmpty() || activeCourses.isEmpty()) {
                    Text("You need at least 1 active teacher, 1 active student, and 1 active course before creating an assignment.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SelectorDropdown(
                            label = "Teacher",
                            selectedLabel = selectedTeacher?.fullName ?: "Select teacher",
                            options = activeTeachers,
                            optionLabel = { it.fullName },
                            onSelect = { selectedTeacher = it }
                        )
                        SelectorDropdown(
                            label = "Student",
                            selectedLabel = selectedStudent?.fullName ?: "Select student",
                            options = activeStudents,
                            optionLabel = { it.fullName },
                            onSelect = { selectedStudent = it }
                        )
                        SelectorDropdown(
                            label = "Course",
                            selectedLabel = selectedCourse?.name ?: "Select course",
                            options = activeCourses,
                            optionLabel = { it.name },
                            onSelect = { selectedCourse = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val t = selectedTeacher
                        val s = selectedStudent
                        val c = selectedCourse
                        if (t != null && s != null && c != null) {
                            viewModel.assignTeacherToStudent(t, s, c)
                            showAssignDialog = false
                        }
                    },
                    enabled = selectedTeacher != null && selectedStudent != null && selectedCourse != null
                ) { Text("Assign") }
            },
            dismissButton = { TextButton(onClick = { showAssignDialog = false }) { Text("Cancel") } }
        )
    }

    if (showEnrollDialog) {
        var selectedStudent by remember { mutableStateOf(activeStudents.firstOrNull()) }
        var selectedCourse by remember { mutableStateOf(activeCourses.firstOrNull()) }

        AlertDialog(
            onDismissRequest = { showEnrollDialog = false },
            title = { Text("Enroll Student in Course") },
            text = {
                if (activeStudents.isEmpty() || activeCourses.isEmpty()) {
                    Text("You need at least 1 active student and 1 active course.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SelectorDropdown(
                            label = "Student",
                            selectedLabel = selectedStudent?.fullName ?: "Select student",
                            options = activeStudents,
                            optionLabel = { it.fullName },
                            onSelect = { selectedStudent = it }
                        )
                        SelectorDropdown(
                            label = "Course",
                            selectedLabel = selectedCourse?.name ?: "Select course",
                            options = activeCourses,
                            optionLabel = { it.name },
                            onSelect = { selectedCourse = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val s = selectedStudent
                        val c = selectedCourse
                        if (s != null && c != null) {
                            viewModel.enrollStudent(s, c)
                            showEnrollDialog = false
                        }
                    },
                    enabled = selectedStudent != null && selectedCourse != null
                ) { Text("Enroll") }
            },
            dismissButton = { TextButton(onClick = { showEnrollDialog = false }) { Text("Cancel") } }
        )
    }
}
