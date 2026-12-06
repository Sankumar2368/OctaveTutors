package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.outlined.AssignmentInd
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.Grading
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.LockReset
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.SupervisorAccount
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.Course
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.DeletedAccountRecord
import com.example.data.model.StudentHourBalance
import com.example.data.model.UserAccount
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.allSupportedTimeZones
import com.example.data.model.detectDeviceTimeZone
import com.example.data.model.formatRelativeLastActive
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
import com.example.ui.components.StudentHoursSummaryStrip
import com.example.ui.components.UserAvatar
import com.example.ui.components.UserProfileModalDialog
import com.example.ui.components.VerifiedRoleBadge
import com.example.ui.components.VerticalBarChartCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveAmberBg
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveEmeraldBg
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

@Composable
fun AdminDashboardScreen(
    state: OctaveDashboardState,
    onQuickNavigate: (tab: String, filter: String?) -> Unit
) {
    val students = state.users.filter { it.role == "STUDENT" }
    val teachers = state.users.filter { it.role == "TEACHER" }
    val activeStudents = students.count { it.status == "ACTIVE" }
    val pendingStudents = students.count { it.status == "PENDING_APPROVAL" }
    val activeTeachers = teachers.count { it.status == "ACTIVE" }
    val pendingTeachers = teachers.count { it.status == "PENDING_APPROVAL" }
    val activeCourses = state.courses.count { it.status == "ACTIVE" }
    val onlineUsersCount = state.users.count { it.onlineStatus && it.role != "ADMIN" }

    val todayStr = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
        }.format(Date())
    }
    val todaySessions = state.sessions.count { it.sessionDate == todayStr && it.status != "CANCELLED" }
    val upcomingSessions = state.sessions.count { it.sessionDate >= todayStr && it.status == "SCHEDULED" }
    val completedSessions = state.sessions.count { it.status == "COMPLETED" }
    val cancelledSessions = state.sessions.count { it.status == "CANCELLED" }
    val pendingSessionRequests = state.sessions.count { it.status == "PENDING_CONFIRMATION" }
    val pendingHwReviews = state.homework.count { it.status == "SUBMITTED" || it.status == "UNDER_REVIEW" }
    val openHelpCount = state.helpRequests.count { it.status == "OPEN" }

    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionHeader(
            title = "Executive Overview",
            subtitle = "Tap any metric card to inspect live records • $onlineUsersCount user(s) online now"
        )

        val metrics = listOf(
            MetricSpec("Total Students", students.size.toString(), "$activeStudents active", Icons.Outlined.School, OctaveNavy800, "students", "ALL"),
            MetricSpec("Pending Students", pendingStudents.toString(), "Awaiting approval", Icons.Outlined.HourglassEmpty, OctaveAmber, "students", "PENDING_APPROVAL"),
            MetricSpec("Total Teachers", teachers.size.toString(), "$activeTeachers active", Icons.Outlined.SupervisorAccount, OctaveViolet600, "teachers", "ALL"),
            MetricSpec("Pending Teachers", pendingTeachers.toString(), "Awaiting approval", Icons.Outlined.AssignmentInd, OctaveAmber, "teachers", "PENDING_APPROVAL"),
            MetricSpec("Active Courses", activeCourses.toString(), "${state.courses.size} total", Icons.Outlined.Book, OctaveSky, "courses", null),
            MetricSpec("Today's Sessions", todaySessions.toString(), todayStr, Icons.Outlined.Schedule, OctaveEmerald, "sessions", "TODAY"),
            MetricSpec("Upcoming Sessions", upcomingSessions.toString(), "Scheduled ahead", Icons.Outlined.CalendarMonth, OctaveNavy800, "sessions", "UPCOMING"),
            MetricSpec("Completed Sessions", completedSessions.toString(), "Delivered classes", Icons.Outlined.CheckCircle, OctaveEmerald, "sessions", "COMPLETED"),
            MetricSpec("Cancelled Sessions", cancelledSessions.toString(), "Cancelled", Icons.Outlined.EventBusy, OctaveRose, "sessions", "CANCELLED"),
            MetricSpec("Pending Reviews", pendingHwReviews.toString(), "Homework to grade", Icons.Outlined.Grading, OctaveViolet600, "homework", "SUBMITTED")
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
                        onClick = { onQuickNavigate(m.targetTab, m.targetFilter) },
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
                        onClick = {
                            onQuickNavigate(
                                if (pendingStudents > 0) "students" else "teachers",
                                "PENDING_APPROVAL"
                            )
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Review") }
                }
            }
        }

        if (pendingSessionRequests > 0) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sessions Awaiting Approval", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$pendingSessionRequests session(s) awaiting Admin, Teacher, or Student confirmation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { onQuickNavigate("sessions", "PENDING_APPROVAL") },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Approve") }
                }
            }
        }

        if (openHelpCount > 0) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Open Help Desk Messages", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$openHelpCount message(s) from teachers or students need a reply.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { onQuickNavigate("help", null) },
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Open Help") }
                }
            }
        }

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
        val hwOpen = state.homework.count { it.status in listOf("ASSIGNED", "PENDING", "OVERDUE") }.toFloat()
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
    val color: androidx.compose.ui.graphics.Color,
    val targetTab: String,
    val targetFilter: String?
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AdminUsersManagementScreen(
    roleFilter: UserRole,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    initialStatusFilter: String = "ALL"
) {
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(initialStatusFilter) }
    var showAddDialog by remember { mutableStateOf(false) }
    var confirmActionUser by remember { mutableStateOf<Pair<UserAccount, String>?>(null) }
    var deleteAccountTarget by remember { mutableStateOf<UserAccount?>(null) }
    var convertRoleTarget by remember { mutableStateOf<UserAccount?>(null) }
    var manageFeaturesTarget by remember { mutableStateOf<UserAccount?>(null) }
    var editRatingTarget by remember { mutableStateOf<UserAccount?>(null) }
    var profileModalTarget by remember { mutableStateOf<UserAccount?>(null) }
    var editingAvailabilityFor by remember { mutableStateOf<UserAccount?>(null) }
    var creditHoursTarget by remember { mutableStateOf<UserAccount?>(null) }
    var enrollStudentTarget by remember { mutableStateOf<UserAccount?>(null) }
    var pairTarget by remember { mutableStateOf<UserAccount?>(null) }
    var postApproveStudent by remember { mutableStateOf<UserAccount?>(null) }

    LaunchedEffect(initialStatusFilter) {
        if (initialStatusFilter.isNotBlank()) statusFilter = initialStatusFilter
    }

    val activeTeachers = state.users.filter { it.role == "TEACHER" && it.status == "ACTIVE" }
    val activeStudents = state.users.filter { it.role == "STUDENT" && it.status == "ACTIVE" }
    val activeCourses = state.courses.filter { it.status == "ACTIVE" }

    val roleUsers = state.users
        .filter { it.role == roleFilter.name }
        .sortedByDescending { u ->
            val regSec = u.createdAt?.seconds ?: 0L
            val enrSec = if (roleFilter == UserRole.STUDENT) {
                state.enrollments.filter { it.studentId == u.uid }.maxOfOrNull { it.createdAt?.seconds ?: 0L } ?: 0L
            } else 0L
            maxOf(regSec, enrSec)
        }

    val deletedForRole = state.deletedAccounts.filter { it.role == roleFilter.name }

    val filtered = roleUsers.filter { u ->
        val matchesStatus = statusFilter == "ALL" || u.status == statusFilter
        val q = search.trim().lowercase()
        val matchesQuery = q.isBlank() ||
            u.fullName.lowercase().contains(q) ||
            u.email.lowercase().contains(q) ||
            (u.city?.lowercase()?.contains(q) == true) ||
            (u.phoneNumber?.lowercase()?.contains(q) == true) ||
            (u.subjectExpertise?.lowercase()?.contains(q) == true) ||
            (u.courseInterest?.lowercase()?.contains(q) == true)
        matchesStatus && matchesQuery
    }

    val title = if (roleFilter == UserRole.STUDENT) "Students Directory" else "Teachers Directory"
    val addLabel = if (roleFilter == UserRole.STUDENT) "Add Student" else "Add Teacher"
    val onlineCount = roleUsers.count { it.onlineStatus }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = title,
            subtitle = "${roleUsers.size} active/pending • $onlineCount online • ${deletedForRole.size} deleted",
            actionLabel = addLabel,
            actionTestTag = "add_${roleFilter.name.lowercase()}_button",
            onAction = { showAddDialog = true }
        )

        OctaveSearchBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = "Search by name, email, phone, city, or subject..."
        )

        // Requirement 6: Filter includes DELETED so Admin can inspect deleted account details
        FilterChipBar(
            options = listOf("ALL", "PENDING_APPROVAL", "ACTIVE", "SUSPENDED", "REJECTED", "DELETED"),
            selected = statusFilter,
            onSelect = { statusFilter = it }
        )

        if (statusFilter == "DELETED") {
            val filteredDeleted = deletedForRole.filter { d ->
                val q = search.trim().lowercase()
                q.isBlank() || d.fullName.lowercase().contains(q) || d.email.lowercase().contains(q)
            }
            if (filteredDeleted.isEmpty()) {
                EmptyStateCard(
                    icon = Icons.Outlined.DeleteForever,
                    title = "No deleted ${roleFilter.name.lowercase()} accounts",
                    description = "When Admin deletes an account completely from the active database, an archive record is kept here so Admin can still view its details while allowing the user to register again."
                )
            } else {
                filteredDeleted.forEach { del ->
                    DeletedAccountArchiveCard(record = del)
                }
            }
        } else if (filtered.isEmpty()) {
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
                val availability = state.availabilities.firstOrNull { it.userId == user.uid }
                val hourBalance = if (roleFilter == UserRole.STUDENT) {
                    state.hourBalances.firstOrNull { it.studentId == user.uid }
                } else null

                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Requirement 15 & 20: Profile photo + Admin-only online status dot
                            UserAvatar(
                                fullName = user.fullName,
                                photoBase64 = user.photoBase64,
                                size = 48.dp,
                                showOnlineDot = true,
                                isOnline = user.onlineStatus
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(user.fullName, style = MaterialTheme.typography.titleMedium)
                                    VerifiedRoleBadge(role = roleFilter, status = user.status)
                                }
                                Text(
                                    user.email,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                // Requirement 20: Only Admin can see online status & last active time
                                Text(
                                    text = formatRelativeLastActive(user.lastActiveEpochMillis, user.onlineStatus),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = if (user.onlineStatus) OctaveEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            StatusPill(text = user.status)
                            if (roleFilter == UserRole.TEACHER) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = OctaveAmberBg,
                                    modifier = Modifier.clickable { editRatingTarget = user }
                                ) {
                                    Text(
                                        text = "${user.formattedRatingOutOf5} (${user.ratingCount})",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = OctaveAmber,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "TZ: ${user.preferredTimeZone}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = OctaveSky
                        )
                        if (!user.city.isNullOrBlank()) {
                            Text("City: ${user.city}", style = MaterialTheme.typography.labelSmall)
                        }
                        if (!user.phoneNumber.isNullOrBlank()) {
                            Text("Phone: ${user.phoneNumber}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (!user.address.isNullOrBlank()) {
                        Text(
                            text = "Address: ${user.address}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (roleFilter == UserRole.STUDENT) {
                        if (!user.courseInterest.isNullOrBlank()) {
                            Text("Course Interest: ${user.courseInterest}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (!user.parentEmail.isNullOrBlank()) {
                            Text("Parent Email: ${user.parentEmail}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (user.status == "ACTIVE") {
                            Spacer(Modifier.height(8.dp))
                            StudentHoursSummaryStrip(balance = hourBalance)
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
                        text = "${userAssignments.size} pair(s) • $userSessions session(s) • OTP ${if (user.emailOtpVerified) "verified" else "pending"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (availability != null) {
                        Text(
                            "Availability (${availability.timeZone}): Mon–Fri ${availability.monday} • Sat ${availability.saturday} • Sun ${availability.sunday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (user.status) {
                            "PENDING_APPROVAL" -> {
                                Button(
                                    onClick = {
                                        viewModel.adminUpdateUserStatus(user, "ACTIVE")
                                        if (roleFilter == UserRole.STUDENT) {
                                            postApproveStudent = user.copy(status = "ACTIVE")
                                        }
                                    },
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
                                if (roleFilter == UserRole.STUDENT) {
                                    Button(
                                        onClick = { enrollStudentTarget = user },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("quick_enroll_${user.uid}")
                                    ) { Text("Enroll") }
                                    OutlinedButton(
                                        onClick = { pairTarget = user },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("quick_pair_${user.uid}")
                                    ) { Text("Assign Teacher") }
                                    OutlinedButton(
                                        onClick = { creditHoursTarget = user },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("credit_hours_${user.uid}")
                                    ) { Text("Credit / Remove Hours") }
                                } else {
                                    Button(
                                        onClick = { pairTarget = user },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("pair_student_${user.uid}")
                                    ) { Text("Pair Student") }
                                    OutlinedButton(
                                        onClick = { editRatingTarget = user },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("edit_rating_${user.uid}")
                                    ) {
                                        Icon(Icons.Outlined.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Edit Rating")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { editingAvailabilityFor = user },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("set_availability_${user.uid}")
                                ) { Text("Availability") }
                                OutlinedButton(
                                    onClick = { confirmActionUser = user to "SUSPENDED" },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Suspend", color = OctaveAmber) }
                            }
                            else -> {
                                Button(
                                    onClick = { viewModel.adminUpdateUserStatus(user, "ACTIVE") },
                                    shape = RoundedCornerShape(10.dp)
                                ) { Text("Reactivate") }
                            }
                        }

                        // Requirement 14: Admin can view and edit both Student and Teacher profiles
                        OutlinedButton(
                            onClick = { profileModalTarget = user },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("edit_profile_${user.uid}")
                        ) {
                            Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Profile / Edit")
                        }

                        // Requirement 14 & 19: Admin can manage app features for Teacher & Student
                        OutlinedButton(
                            onClick = { manageFeaturesTarget = user },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("manage_features_${user.uid}")
                        ) {
                            Icon(Icons.Outlined.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("App Features")
                        }

                        // Requirement 9: Convert Student account to Teacher and vice-versa
                        OutlinedButton(
                            onClick = { convertRoleTarget = user },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("convert_role_${user.uid}")
                        ) {
                            Icon(Icons.Outlined.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (roleFilter == UserRole.STUDENT) "Convert to Teacher" else "Convert to Student")
                        }

                        // Requirement 21: Admin can reset password / OTP verification for other users
                        OutlinedButton(
                            onClick = { viewModel.adminResetUserPasswordAndOtp(user) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("reset_password_${user.uid}")
                        ) {
                            Icon(Icons.Outlined.LockReset, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Reset Password/OTP")
                        }

                        // Requirement 6: Complete deletion from portal & active database (archived in Deleted Accounts)
                        OutlinedButton(
                            onClick = { deleteAccountTarget = user },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("delete_account_${user.uid}")
                        ) {
                            Icon(Icons.Outlined.DeleteForever, contentDescription = null, tint = OctaveRose, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Delete Account", color = OctaveRose)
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
            onCreate = { name, email, parent, interest, expertise, bio, canSched, phone, city, address, tz ->
                viewModel.adminCreateUser(
                    role = roleFilter,
                    fullName = name,
                    email = email,
                    parentEmail = parent,
                    courseInterest = interest,
                    subjectExpertise = expertise,
                    bio = bio,
                    canScheduleSessions = canSched,
                    phoneNumber = phone,
                    address = address,
                    city = city,
                    preferredTimeZone = tz
                )
                showAddDialog = false
            }
        )
    }

    // Post-create or post-approve student onboarding prompt
    val onboardStudent = state.recentlyCreatedStudent ?: postApproveStudent
    if (onboardStudent != null && roleFilter == UserRole.STUDENT) {
        AlertDialog(
            onDismissRequest = {
                viewModel.clearRecentlyCreatedStudent()
                postApproveStudent = null
            },
            title = { Text("Next Steps for ${onboardStudent.fullName}") },
            text = {
                Text("Student account is active! Choose a quick action below to enroll in a course, pair with a teacher, credit hours, or set availability.")
            },
            confirmButton = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(onClick = {
                        val s = onboardStudent
                        viewModel.clearRecentlyCreatedStudent()
                        postApproveStudent = null
                        enrollStudentTarget = s
                    }) { Text("Enroll Course") }
                    Button(onClick = {
                        val s = onboardStudent
                        viewModel.clearRecentlyCreatedStudent()
                        postApproveStudent = null
                        pairTarget = s
                    }) { Text("Assign Teacher") }
                    OutlinedButton(onClick = {
                        val s = onboardStudent
                        viewModel.clearRecentlyCreatedStudent()
                        postApproveStudent = null
                        creditHoursTarget = s
                    }) { Text("Credit Hours") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    viewModel.clearRecentlyCreatedStudent()
                    postApproveStudent = null
                }) { Text("Done") }
            }
        )
    }

    // Requirement 14: View / Edit Profile Modal
    profileModalTarget?.let { target ->
        UserProfileModalDialog(
            targetUser = target,
            viewerRole = UserRole.ADMIN,
            canEdit = true,
            onDismiss = { profileModalTarget = null },
            onSaveEdits = { fullName, parentEmail, courseInterest, subjectExpertise, bio, phoneNumber, address, city, sharePhone, preferredTz ->
                viewModel.adminOrTeacherUpdateUserProfile(
                    targetUid = target.uid,
                    fullName = fullName,
                    parentEmail = parentEmail,
                    courseInterest = courseInterest,
                    subjectExpertise = subjectExpertise,
                    bio = bio,
                    phoneNumber = phoneNumber,
                    address = address,
                    city = city,
                    sharePhoneWithStudents = sharePhone,
                    preferredTimeZone = preferredTz
                )
            }
        )
    }

    // Requirement 14 & 19: Manage User Features Dialog
    manageFeaturesTarget?.let { target ->
        AdminManageUserFeaturesDialog(
            user = target,
            onDismiss = { manageFeaturesTarget = null },
            onSave = { canSched, canEditStu, canChat, canHw, canReq ->
                viewModel.adminManageUserFeatures(
                    user = target,
                    canScheduleSessions = canSched,
                    canEditStudentProfiles = canEditStu,
                    canUseChat = canChat,
                    canUploadHomework = canHw,
                    canRequestSessions = canReq
                )
                manageFeaturesTarget = null
            }
        )
    }

    // Requirement 13: Admin-only Rating Manipulation Dialog
    editRatingTarget?.let { teacher ->
        AdminEditTeacherRatingDialog(
            teacher = teacher,
            onDismiss = { editRatingTarget = null },
            onSaveRating = { newRating ->
                viewModel.adminOverrideTeacherRating(teacher, newRating)
                editRatingTarget = null
            }
        )
    }

    // Requirement 9: Convert Role Confirmation Dialog
    convertRoleTarget?.let { target ->
        val nextRoleLabel = if (target.roleEnum == UserRole.STUDENT) "TEACHER" else "STUDENT"
        ConfirmDestructiveDialog(
            title = "Convert ${target.fullName} to $nextRoleLabel?",
            message = "This will convert ${target.fullName}'s account role from ${target.role} to $nextRoleLabel while preserving their profile and email verification.",
            confirmLabel = "Convert to $nextRoleLabel",
            onConfirm = {
                viewModel.adminConvertUserRole(target)
                convertRoleTarget = null
            },
            onDismiss = { convertRoleTarget = null }
        )
    }

    // Requirement 6: Complete Account Deletion Dialog
    deleteAccountTarget?.let { target ->
        AdminDeleteAccountDialog(
            user = target,
            onDismiss = { deleteAccountTarget = null },
            onConfirmDelete = { reason ->
                viewModel.adminDeleteUserAccountCompletely(target, reason)
                deleteAccountTarget = null
            }
        )
    }

    // Requirement 7: Credit OR Remove Hours Dialog
    creditHoursTarget?.let { student ->
        CreditHoursDialog(
            student = student,
            balance = state.hourBalances.firstOrNull { it.studentId == student.uid },
            onDismiss = { creditHoursTarget = null },
            onAdjustHours = { deltaHrs ->
                viewModel.adminCreditStudentHours(student, deltaHrs)
                creditHoursTarget = null
            }
        )
    }

    enrollStudentTarget?.let { student ->
        var selectedCourse by remember { mutableStateOf(activeCourses.firstOrNull()) }
        AlertDialog(
            onDismissRequest = { enrollStudentTarget = null },
            title = { Text("Enroll ${student.fullName}") },
            text = {
                if (activeCourses.isEmpty()) {
                    Text("Create an active course first before enrolling students.")
                } else {
                    SelectorDropdown(
                        label = "Select Course",
                        selectedLabel = selectedCourse?.name ?: "Select course",
                        options = activeCourses,
                        optionLabel = { "${it.name} (${it.subject})" },
                        onSelect = { selectedCourse = it }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        selectedCourse?.let { viewModel.enrollStudent(student, it) }
                        enrollStudentTarget = null
                    },
                    enabled = selectedCourse != null
                ) { Text("Enroll") }
            },
            dismissButton = { TextButton(onClick = { enrollStudentTarget = null }) { Text("Cancel") } }
        )
    }

    pairTarget?.let { target ->
        val isStudentTarget = target.roleEnum == UserRole.STUDENT
        var chosenTeacher by remember { mutableStateOf(if (isStudentTarget) activeTeachers.firstOrNull() else target) }
        var chosenStudent by remember { mutableStateOf(if (isStudentTarget) target else activeStudents.firstOrNull()) }
        var chosenCourse by remember { mutableStateOf(activeCourses.firstOrNull()) }

        AlertDialog(
            onDismissRequest = { pairTarget = null },
            title = { Text(if (isStudentTarget) "Assign Teacher to ${target.fullName}" else "Pair Student with ${target.fullName}") },
            text = {
                if (activeTeachers.isEmpty() || activeStudents.isEmpty() || activeCourses.isEmpty()) {
                    Text("Make sure you have at least 1 active teacher, 1 active student, and 1 active course.")
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isStudentTarget) {
                            SelectorDropdown(
                                label = "Teacher",
                                selectedLabel = chosenTeacher?.fullName ?: "Select teacher",
                                options = activeTeachers,
                                optionLabel = { it.fullName },
                                onSelect = { chosenTeacher = it }
                            )
                        } else {
                            SelectorDropdown(
                                label = "Student",
                                selectedLabel = chosenStudent?.fullName ?: "Select student",
                                options = activeStudents,
                                optionLabel = { it.fullName },
                                onSelect = { chosenStudent = it }
                            )
                        }
                        SelectorDropdown(
                            label = "Course",
                            selectedLabel = chosenCourse?.name ?: "Select course",
                            options = activeCourses,
                            optionLabel = { it.name },
                            onSelect = { chosenCourse = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val t = chosenTeacher
                        val s = chosenStudent
                        val c = chosenCourse
                        if (t != null && s != null && c != null) {
                            viewModel.assignTeacherToStudent(t, s, c)
                            pairTarget = null
                        }
                    },
                    enabled = chosenTeacher != null && chosenStudent != null && chosenCourse != null
                ) { Text("Pair & Notify") }
            },
            dismissButton = { TextButton(onClick = { pairTarget = null }) { Text("Cancel") } }
        )
    }

    confirmActionUser?.let { (target, targetStatus) ->
        ConfirmDestructiveDialog(
            title = "${targetStatus.lowercase().replaceFirstChar { it.uppercase() }} ${target.fullName}?",
            message = "This will immediately update ${target.fullName}'s access status in Octave Tutors. Suspended accounts are temporarily paused and can be reactivated anytime.",
            confirmLabel = targetStatus.lowercase().replaceFirstChar { it.uppercase() },
            onConfirm = {
                viewModel.adminUpdateUserStatus(target, targetStatus)
                confirmActionUser = null
            },
            onDismiss = { confirmActionUser = null }
        )
    }

    editingAvailabilityFor?.let { targetUser ->
        val existing = state.availabilities.firstOrNull { it.userId == targetUser.uid }
            ?: UserAvailability(
                userId = targetUser.uid,
                userName = targetUser.fullName,
                userRole = targetUser.role,
                timeZone = targetUser.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE }
            )
        AvailabilityEditorDialog(
            initial = existing,
            isAdmin = true,
            onDismiss = { editingAvailabilityFor = null },
            onSave = { updated ->
                viewModel.saveUserAvailability(updated, isAdminSave = true)
                editingAvailabilityFor = null
            }
        )
    }
}

/**
 * Requirement 6: Deleted account archive card visible to Admin after complete removal from active database.
 */
@Composable
private fun DeletedAccountArchiveCard(record: DeletedAccountRecord) {
    OctaveCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(record.fullName, style = MaterialTheme.typography.titleMedium)
                Text(
                    record.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusPill(text = "DELETED (${record.role})", tone = "CANCELLED")
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Removed from active database • User can register again with ${record.email}",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = OctaveEmerald
        )
        if (!record.phoneNumber.isNullOrBlank() || !record.city.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = listOfNotNull(
                    record.phoneNumber?.let { "Phone: $it" },
                    record.city?.let { "City: $it" },
                    record.address?.let { "Address: $it" }
                ).joinToString(" • "),
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (!record.subjectExpertise.isNullOrBlank()) {
            Text("Subject Expertise: ${record.subjectExpertise}", style = MaterialTheme.typography.bodySmall)
        }
        if (!record.courseInterest.isNullOrBlank()) {
            Text("Course Interest: ${record.courseInterest}", style = MaterialTheme.typography.bodySmall)
        }
        if (!record.deletedReason.isNullOrBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Deletion Reason: ${record.deletedReason}",
                style = MaterialTheme.typography.bodySmall,
                color = OctaveRose
            )
        }
    }
}

/**
 * Requirement 6: Dialog to completely delete a Teacher or Student account from the active database
 * while archiving its details in /deleted_accounts.
 */
@Composable
private fun AdminDeleteAccountDialog(
    user: UserAccount,
    onDismiss: () -> Unit,
    onConfirmDelete: (String) -> Unit
) {
    var reason by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete ${user.fullName} Completely?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This will completely remove ${user.fullName} (${user.email}) from the active users database, email registry, and availability records so they can register again in the future.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "A snapshot of their account details will remain visible to you under the 'DELETED' filter.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason for Deletion (Optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmDelete(reason.ifBlank { "Deleted by Administrator" }) },
                colors = ButtonDefaults.buttonColors(containerColor = OctaveRose)
            ) {
                Text("Delete Completely")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Requirement 14 & 19: Admin can manage app features for Teacher and Student accounts,
 * including allowing a Teacher to edit paired Student profiles.
 */
@Composable
private fun AdminManageUserFeaturesDialog(
    user: UserAccount,
    onDismiss: () -> Unit,
    onSave: (Boolean, Boolean, Boolean, Boolean, Boolean) -> Unit
) {
    var canSchedule by remember(user) { mutableStateOf(user.canScheduleSessions) }
    var canEditStudents by remember(user) { mutableStateOf(user.canEditStudentProfiles) }
    var canChat by remember(user) { mutableStateOf(user.canUseChat) }
    var canHomework by remember(user) { mutableStateOf(user.canUploadHomework) }
    var canRequest by remember(user) { mutableStateOf(user.canRequestSessions) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("App Features — ${user.fullName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Enable or restrict specific portal features for this ${user.role.lowercase()} account:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (user.roleEnum == UserRole.TEACHER) {
                    FeatureToggleItem(
                        label = "Allow Scheduling Class Sessions",
                        checked = canSchedule,
                        onCheckedChange = { canSchedule = it }
                    )
                    FeatureToggleItem(
                        label = "Allow Teacher to Edit Paired Student Profiles",
                        checked = canEditStudents,
                        onCheckedChange = { canEditStudents = it }
                    )
                } else if (user.roleEnum == UserRole.STUDENT) {
                    FeatureToggleItem(
                        label = "Allow Student to Request Sessions from Teachers",
                        checked = canRequest,
                        onCheckedChange = { canRequest = it }
                    )
                }
                FeatureToggleItem(
                    label = "Enable Paired 1:1 Chat",
                    checked = canChat,
                    onCheckedChange = { canChat = it }
                )
                FeatureToggleItem(
                    label = if (user.roleEnum == UserRole.TEACHER) "Allow Assigning & Grading Homework" else "Allow Uploading Homework Submissions",
                    checked = canHomework,
                    onCheckedChange = { canHomework = it }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(canSchedule, canEditStudents, canChat, canHomework, canRequest) }) {
                Text("Save Feature Access")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun FeatureToggleItem(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Requirement 13: Only Admin can manipulate/override Teacher ratings out of 5.0.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AdminEditTeacherRatingDialog(
    teacher: UserAccount,
    onDismiss: () -> Unit,
    onSaveRating: (Double) -> Unit
) {
    var ratingText by remember(teacher) {
        mutableStateOf(String.format(Locale.US, "%.1f", teacher.displayRatingOutOf5))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Adjust Rating — ${teacher.fullName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Current Rating: ${teacher.formattedRatingOutOf5} from ${teacher.ratingCount} student feedback review(s). Only Admin can manually override teacher ratings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("3.5", "4.0", "4.5", "4.8", "5.0").forEach { preset ->
                        OutlinedButton(
                            onClick = { ratingText = preset },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("★ $preset") }
                    }
                }
                OutlinedTextField(
                    value = ratingText,
                    onValueChange = { ratingText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text("Rating out of 5.0 (0.0 – 5.0)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val parsed = ratingText.toDoubleOrNull()
            Button(
                onClick = { if (parsed != null) onSaveRating(parsed.coerceIn(0.0, 5.0)) },
                enabled = parsed != null && parsed in 0.0..5.0
            ) { Text("Save Rating") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

/**
 * Requirement 7: Admin has option to Credit (+) OR Remove (-) hours in student account.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreditHoursDialog(
    student: UserAccount,
    balance: StudentHourBalance?,
    onDismiss: () -> Unit,
    onAdjustHours: (Double) -> Unit
) {
    var isRemoveMode by remember { mutableStateOf(false) }
    var hoursText by remember { mutableStateOf("10") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Manage Study Hours — ${student.fullName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StudentHoursSummaryStrip(balance = balance)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (!isRemoveMode) OctaveEmeraldBg else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (!isRemoveMode) OctaveEmerald else MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { isRemoveMode = false }
                    ) {
                        Text(
                            text = "+ Credit Hours",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (!isRemoveMode) OctaveEmerald else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isRemoveMode) OctaveRose.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (isRemoveMode) OctaveRose else MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { isRemoveMode = true }
                    ) {
                        Text(
                            text = "− Remove Hours",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isRemoveMode) OctaveRose else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp)
                        )
                    }
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("1", "2", "5", "10", "20").forEach { preset ->
                        OutlinedButton(
                            onClick = { hoursText = preset },
                            shape = RoundedCornerShape(10.dp)
                        ) { Text("${if (isRemoveMode) "-" else "+"}${preset}h") }
                    }
                }
                OutlinedTextField(
                    value = hoursText,
                    onValueChange = { hoursText = it.filter { ch -> ch.isDigit() || ch == '.' } },
                    label = { Text(if (isRemoveMode) "Hours to Remove (e.g. 2 or 5)" else "Hours to Credit (e.g. 10 or 2.5)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            val parsed = hoursText.toDoubleOrNull() ?: 0.0
            Button(
                onClick = { onAdjustHours(if (isRemoveMode) -parsed else parsed) },
                enabled = parsed > 0.0,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isRemoveMode) OctaveRose else MaterialTheme.colorScheme.primary
                )
            ) { Text(if (isRemoveMode) "Remove Hours" else "Credit Hours") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddUserDialog(
    role: UserRole,
    onDismiss: () -> Unit,
    onCreate: (String, String, String?, String?, String?, String?, Boolean, String?, String?, String?, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var preferredTz by remember { mutableStateOf(detectDeviceTimeZone()) }
    var parentEmail by remember { mutableStateOf("") }
    var courseInterest by remember { mutableStateOf("") }
    var subjectExpertise by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var canSchedule by remember { mutableStateOf(true) }

    val timeZones = remember { allSupportedTimeZones() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add ${if (role == UserRole.TEACHER) "Teacher" else "Student"}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Full Name *") }, singleLine = true)
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email Address * (checked for duplicates)") }, singleLine = true)
                SelectorDropdown(
                    label = "Time Zone",
                    selectedLabel = preferredTz,
                    options = timeZones,
                    optionLabel = { it },
                    onSelect = { preferredTz = it }
                )
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number (Optional)") }, singleLine = true)
                OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text("City (Optional)") }, singleLine = true)
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Address (Optional)") }, singleLine = true)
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
                onClick = {
                    onCreate(
                        name,
                        email,
                        parentEmail.takeIf { it.isNotBlank() },
                        courseInterest.takeIf { it.isNotBlank() },
                        subjectExpertise.takeIf { it.isNotBlank() },
                        bio.takeIf { it.isNotBlank() },
                        canSchedule,
                        phone.takeIf { it.isNotBlank() },
                        city.takeIf { it.isNotBlank() },
                        address.takeIf { it.isNotBlank() },
                        preferredTz
                    )
                },
                enabled = name.trim().length >= 2 && email.contains("@")
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AvailabilityEditorDialog(
    initial: UserAvailability,
    isAdmin: Boolean,
    onDismiss: () -> Unit,
    onSave: (UserAvailability) -> Unit
) {
    var tz by remember { mutableStateOf(initial.timeZone.ifBlank { detectDeviceTimeZone() }) }
    var mon by remember { mutableStateOf(initial.monday) }
    var tue by remember { mutableStateOf(initial.tuesday) }
    var wed by remember { mutableStateOf(initial.wednesday) }
    var thu by remember { mutableStateOf(initial.thursday) }
    var fri by remember { mutableStateOf(initial.friday) }
    var sat by remember { mutableStateOf(initial.saturday) }
    var sun by remember { mutableStateOf(initial.sunday) }
    var requestNote by remember { mutableStateOf(initial.pendingChangeNote.orEmpty()) }

    val timeZones = remember(tz) { allSupportedTimeZones(listOf(tz)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (isAdmin) "Weekly Availability — ${initial.userName} (${initial.userRole.lowercase().replaceFirstChar { it.uppercase() }})"
                else "Request Availability Update"
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SelectorDropdown(
                    label = "Availability Time Zone",
                    selectedLabel = tz,
                    options = timeZones,
                    optionLabel = { it },
                    onSelect = { tz = it }
                )
                Text(
                    "Format: HH:mm-HH:mm (e.g. 15:00-21:00) or Unavailable",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
                            timeZone = tz,
                            monday = mon.trim(),
                            tuesday = tue.trim(),
                            wednesday = wed.trim(),
                            thursday = thu.trim(),
                            friday = fri.trim(),
                            saturday = sat.trim(),
                            sunday = sun.trim(),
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
            ) { Text("Pair Teacher & Student") }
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
                title = "No teacher-student pairs yet",
                description = "Pair active teachers with students and courses to unlock scheduling, hours tracking, and private chat.",
                actionLabel = "Pair Teacher & Student",
                onAction = { showAssignDialog = true }
            )
        } else {
            filteredAssignments.forEach { assignment ->
                val stuBalance = state.hourBalances.firstOrNull { it.studentId == assignment.studentId }
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(assignment.courseName, style = MaterialTheme.typography.titleMedium)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Teacher: ${assignment.teacherName}", style = MaterialTheme.typography.bodySmall)
                                VerifiedRoleBadge(role = UserRole.TEACHER)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "Student: ${assignment.studentName}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                VerifiedRoleBadge(role = UserRole.STUDENT)
                            }
                        }
                        StatusPill(text = assignment.status)
                    }
                    Spacer(Modifier.height(8.dp))
                    StudentHoursSummaryStrip(balance = stuBalance)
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
            title = { Text("Pair Teacher & Student") },
            text = {
                if (activeTeachers.isEmpty() || activeStudents.isEmpty() || activeCourses.isEmpty()) {
                    Text("You need at least 1 active teacher, 1 active student, and 1 active course before creating a pair.")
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
                ) { Text("Pair & Notify") }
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
