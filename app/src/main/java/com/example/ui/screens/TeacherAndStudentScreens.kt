package com.example.ui.screens

import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Grading
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.ui.components.BarDatum
import com.example.ui.components.ChartPalette
import com.example.ui.components.DonutBreakdownCard
import com.example.ui.components.DonutSegment
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.KpiMetricCard
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveSearchBar
import com.example.ui.components.SectionHeader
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
fun TeacherDashboardScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    onNavigate: (tab: String, filter: String?) -> Unit
) {
    val todayStr = remember(account.preferredTimeZone) {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE })
        }.format(Date())
    }
    val assignedStudentsCount = state.assignments.filter { it.status == "ACTIVE" }.map { it.studentId }.distinct().size
    val todaySessions = state.sessions.filter { it.sessionDate == todayStr && it.status != "CANCELLED" }
    val upcomingCount = state.sessions.count { it.sessionDate >= todayStr && it.status in listOf("SCHEDULED", "RESCHEDULED") }
    val completedCount = state.sessions.count { it.status == "COMPLETED" }
    val pendingRequests = state.sessions.count { it.status == "PENDING_CONFIRMATION" && !it.teacherApproved }
    val pendingReviews = state.homework.count { it.status == "SUBMITTED" || it.status == "UNDER_REVIEW" }
    val presentPct = if (state.attendance.isNotEmpty()) {
        (state.attendance.count { it.status == "PRESENT" || it.status == "LATE" } * 100) / state.attendance.size
    } else 0

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UserAvatar(
                fullName = account.fullName,
                photoBase64 = account.photoBase64,
                size = 54.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Welcome, ${account.fullName}", style = MaterialTheme.typography.headlineSmall)
                    VerifiedRoleBadge(role = UserRole.TEACHER, status = account.status)
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Requirement 13: Rating out of 5 visible on Teacher account
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = OctaveAmberBg
                    ) {
                        Text(
                            text = "${account.formattedRatingOutOf5} (${account.ratingCount} review(s))",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = OctaveAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "TZ: ${account.preferredTimeZone}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    "Verified Teacher Portal • Scheduling ${if (account.canScheduleSessions && state.settings.teacherSchedulingEnabled) "Enabled (Admin Approval)" else "Admin-Managed"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard(
                "Assigned Students", assignedStudentsCount.toString(), Icons.Outlined.Groups, OctaveNavy800,
                onClick = { onNavigate("my_students", null) },
                modifier = Modifier.weight(1f)
            )
            KpiMetricCard(
                "Today's Sessions", todaySessions.size.toString(), Icons.Outlined.Schedule, OctaveEmerald,
                onClick = { onNavigate("schedule", "TODAY") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard(
                "Upcoming Classes", upcomingCount.toString(), Icons.Outlined.CalendarMonth, OctaveSky,
                onClick = { onNavigate("schedule", "UPCOMING") },
                modifier = Modifier.weight(1f)
            )
            KpiMetricCard(
                "Completed", completedCount.toString(), Icons.Outlined.CheckCircle, OctaveEmerald,
                onClick = { onNavigate("schedule", "COMPLETED") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard(
                "Pending Reviews", pendingReviews.toString(), Icons.Outlined.Grading, OctaveViolet600,
                onClick = { onNavigate("homework", "SUBMITTED") },
                modifier = Modifier.weight(1f)
            )
            KpiMetricCard(
                "Attendance Rate", "$presentPct%", Icons.Outlined.FactCheck, OctaveAmber, "${state.attendance.size} logs",
                onClick = { onNavigate("attendance", null) },
                modifier = Modifier.weight(1f)
            )
        }

        if (pendingRequests > 0) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Session Requests Awaiting Your Confirmation", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$pendingRequests session request(s) or out-of-availability overrides need your review.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(onClick = { onNavigate("schedule", "PENDING_APPROVAL") }, shape = RoundedCornerShape(10.dp)) {
                        Text("Review")
                    }
                }
            }
        }

        if (todaySessions.isNotEmpty()) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Text("Today's Schedule", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                todaySessions.forEach { s ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(s.title, style = MaterialTheme.typography.titleSmall)
                            Text(
                                "${s.startTime}–${s.endTime} (${s.timeZone}) • ${s.studentName} (${s.courseName})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(text = s.status)
                    }
                    Spacer(Modifier.height(6.dp))
                }
                OutlinedButton(onClick = { onNavigate("schedule", "TODAY") }, shape = RoundedCornerShape(10.dp)) {
                    Text("Open Full Schedule")
                }
            }
        }

        if (state.announcements.isNotEmpty()) {
            val latest = state.announcements.first()
            OctaveCard(modifier = Modifier.fillMaxWidth(), onClick = { onNavigate("announcements", null) }) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Latest Announcement", style = MaterialTheme.typography.titleSmall)
                    StatusPill(text = latest.audience)
                }
                Spacer(Modifier.height(4.dp))
                Text(latest.title, style = MaterialTheme.typography.titleMedium)
                Text(latest.body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/**
 * Requirement 14: Teachers can view paired Student profiles, and if Admin granted `canEditStudentProfiles`,
 * the Teacher can also edit their paired Student's profile.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TeacherMyStudentsScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    onOpenChat: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    var selectedStudentProfile by remember { mutableStateOf<UserAccount?>(null) }

    val filtered = state.assignments.filter { asg ->
        val q = search.trim().lowercase()
        q.isBlank() || asg.studentName.lowercase().contains(q) || asg.courseName.lowercase().contains(q)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "My Assigned Students",
            subtitle = "View student profiles, time zones, availability & credited hours" +
                if (account.canEditStudentProfiles) " • Profile Editing Permitted by Admin" else ""
        )
        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Search assigned students or courses...")
        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.School,
                title = "No students assigned yet",
                description = "Once the administrator pairs students with you, their profile, credited hours, schedule, chat, and homework will appear here."
            )
        } else {
            filtered.forEach { asg ->
                val studentUser = state.users.firstOrNull { it.uid == asg.studentId }
                val stuSessions = state.sessions.filter { it.studentId == asg.studentId && it.courseId == asg.courseId }
                val upcoming = stuSessions.count { it.status in listOf("SCHEDULED", "RESCHEDULED") }
                val completed = stuSessions.count { it.status == "COMPLETED" }
                val stuAtt = state.attendance.filter { it.studentId == asg.studentId && it.courseId == asg.courseId }
                val attPct = if (stuAtt.isNotEmpty()) {
                    (stuAtt.count { it.status == "PRESENT" || it.status == "LATE" } * 100) / stuAtt.size
                } else 0
                val stuHw = state.homework.filter { it.studentId == asg.studentId && it.courseId == asg.courseId }
                val hwDone = stuHw.count { it.status == "COMPLETED" }
                val stuBalance = state.hourBalances.firstOrNull { it.studentId == asg.studentId }
                val stuAvail = state.availabilities.firstOrNull { it.userId == asg.studentId }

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
                            UserAvatar(
                                fullName = asg.studentName,
                                photoBase64 = studentUser?.photoBase64,
                                size = 44.dp
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(asg.studentName, style = MaterialTheme.typography.titleMedium)
                                    VerifiedRoleBadge(role = UserRole.STUDENT)
                                }
                                Text(asg.courseName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (studentUser != null) {
                                    Text(
                                        text = "TZ: ${studentUser.preferredTimeZone}" +
                                            if (!studentUser.city.isNullOrBlank()) " • ${studentUser.city}" else "",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = OctaveSky
                                    )
                                }
                            }
                        }
                        StatusPill(text = asg.status)
                    }
                    Spacer(Modifier.height(10.dp))
                    StudentHoursSummaryStrip(balance = stuBalance)
                    if (stuAvail != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Student Avail (${stuAvail.timeZone}): Mon–Fri ${stuAvail.monday} • Sat ${stuAvail.saturday} • Sun ${stuAvail.sunday}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Up: $upcoming", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily))
                            Text("Done: $completed", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily))
                            Text("Att: $attPct%", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = OctaveEmerald)
                            Text("HW: $hwDone/${stuHw.size}", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = OctaveViolet600)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (studentUser != null) {
                                OutlinedButton(
                                    onClick = { selectedStudentProfile = studentUser },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.testTag("view_student_profile_${studentUser.uid}")
                                ) {
                                    Icon(Icons.Outlined.Person, contentDescription = "Student Profile", modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (account.canEditStudentProfiles) "Profile / Edit" else "View Profile")
                                }
                            }
                            OutlinedButton(onClick = onOpenChat, shape = RoundedCornerShape(10.dp)) {
                                Icon(Icons.AutoMirrored.Outlined.Chat, contentDescription = "Chat", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Chat")
                            }
                        }
                    }
                }
            }
        }
    }

    selectedStudentProfile?.let { stu ->
        UserProfileModalDialog(
            targetUser = stu,
            viewerRole = UserRole.TEACHER,
            canEdit = account.canEditStudentProfiles,
            onDismiss = { selectedStudentProfile = null },
            onSaveEdits = if (account.canEditStudentProfiles) {
                { fullName, parentEmail, courseInterest, subjectExpertise, bio, phoneNumber, address, city, sharePhone, preferredTz ->
                    viewModel.adminOrTeacherUpdateUserProfile(
                        targetUid = stu.uid,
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
            } else null
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudentDashboardScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    onNavigate: (tab: String, filter: String?) -> Unit
) {
    val context = LocalContext.current
    var viewingTeacherProfile by remember { mutableStateOf<UserAccount?>(null) }

    val todayStr = remember(account.preferredTimeZone) {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(account.preferredTimeZone.ifBlank { DEFAULT_TIMEZONE })
        }.format(Date())
    }
    val upcomingClasses = state.sessions
        .filter { it.sessionDate >= todayStr && it.status in listOf("SCHEDULED", "RESCHEDULED") }
        .sortedBy { it.startEpochMillis }
    val pendingStudentConfirmations = state.sessions.count { it.status == "PENDING_CONFIRMATION" && !it.studentApproved }
    val completedClasses = state.sessions.count { it.status == "COMPLETED" }
    val attendedCount = state.attendance.count { it.status == "PRESENT" || it.status == "LATE" }
    val pendingHw = state.homework.count { it.status in listOf("ASSIGNED", "PENDING", "REVISION_REQUIRED", "OVERDUE") }
    val completedHw = state.homework.count { it.status == "COMPLETED" }
    val myBalance = state.hourBalances.firstOrNull { it.studentId == account.uid }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            UserAvatar(
                fullName = account.fullName,
                photoBase64 = account.photoBase64,
                size = 52.dp
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Hello, ${account.fullName}", style = MaterialTheme.typography.headlineSmall)
                    VerifiedRoleBadge(role = UserRole.STUDENT, status = account.status)
                }
                Text(
                    "Your personal Octave Tutors learning space • TZ: ${account.preferredTimeZone}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (pendingStudentConfirmations > 0) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Session Time Confirmation Needed", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$pendingStudentConfirmations class session(s) scheduled outside regular availability need your confirmation.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { onNavigate("classes", "PENDING_APPROVAL") },
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("Confirm") }
                }
            }
        }

        // Enrolled / Utilized / Remaining Hours Card
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("My Study Hours Balance", style = MaterialTheme.typography.titleMedium)
                if (account.canRequestSessions) {
                    OutlinedButton(
                        onClick = { onNavigate("classes", "UPCOMING") },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("student_request_session_shortcut")
                    ) {
                        Text("Request Session")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            StudentHoursSummaryStrip(balance = myBalance)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard(
                "Upcoming Classes", upcomingClasses.size.toString(), Icons.Outlined.CalendarMonth, OctaveNavy800,
                onClick = { onNavigate("classes", "UPCOMING") },
                modifier = Modifier.weight(1f)
            )
            KpiMetricCard(
                "Completed", completedClasses.toString(), Icons.Outlined.CheckCircle, OctaveEmerald,
                onClick = { onNavigate("classes", "COMPLETED") },
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard(
                "Attended", attendedCount.toString(), Icons.Outlined.FactCheck, OctaveSky,
                onClick = { onNavigate("progress", null) },
                modifier = Modifier.weight(1f)
            )
            KpiMetricCard(
                "Pending Homework", pendingHw.toString(), Icons.Outlined.Grading, OctaveAmber, "$completedHw completed",
                onClick = { onNavigate("homework", "ASSIGNED") },
                modifier = Modifier.weight(1f)
            )
        }

        val nextClass = upcomingClasses.firstOrNull()
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Text("Next Class", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            if (nextClass == null) {
                Text(
                    "No upcoming classes scheduled right now.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(nextClass.title, style = MaterialTheme.typography.titleLarge)
                Text("${nextClass.courseName} with ${nextClass.teacherName}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "${nextClass.sessionDate} • ${nextClass.startTime}–${nextClass.endTime} ${nextClass.timeZone}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (nextClass.hasValidMeetUrl) {
                        Button(
                            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(nextClass.meetUrl!!))) },
                            colors = ButtonDefaults.buttonColors(containerColor = OctaveEmerald),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Outlined.Videocam, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Join Google Meet")
                        }
                    } else {
                        StatusPill(text = nextClass.meetStatusEnum.label, tone = nextClass.meetStatus)
                    }
                    OutlinedButton(onClick = { onNavigate("classes", "UPCOMING") }, shape = RoundedCornerShape(12.dp)) {
                        Text("All Classes")
                    }
                }
            }
        }

        // Requirement 16 & 17: Students can view Teacher profile, rating out of 5, city teacher belongs to, email them, call them (if allowed), and request sessions
        if (state.assignments.isNotEmpty()) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("My Assigned Teachers & Courses", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { onNavigate("chat", null) }, shape = RoundedCornerShape(10.dp)) {
                        Text("Open Chat")
                    }
                }
                Spacer(Modifier.height(10.dp))
                state.assignments.forEach { asg ->
                    val teacherProfile = state.users.firstOrNull { it.uid == asg.teacherId }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    UserAvatar(
                                        fullName = asg.teacherName,
                                        photoBase64 = teacherProfile?.photoBase64,
                                        size = 44.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(asg.courseName, style = MaterialTheme.typography.titleSmall)
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                "Tutor: ${asg.teacherName}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            VerifiedRoleBadge(role = UserRole.TEACHER)
                                        }
                                        if (teacherProfile != null) {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Surface(
                                                    shape = RoundedCornerShape(999.dp),
                                                    color = OctaveAmberBg
                                                ) {
                                                    Text(
                                                        text = teacherProfile.formattedRatingOutOf5,
                                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                                        color = OctaveAmber,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                                    )
                                                }
                                                if (!teacherProfile.city.isNullOrBlank()) {
                                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                                        Icon(
                                                            Icons.Outlined.LocationOn,
                                                            contentDescription = "City",
                                                            tint = OctaveSky,
                                                            modifier = Modifier.size(14.dp)
                                                        )
                                                        Text(
                                                            text = teacherProfile.city,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                StatusPill(text = asg.status)
                            }

                            Spacer(Modifier.height(8.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (teacherProfile != null) {
                                    OutlinedButton(
                                        onClick = { viewingTeacherProfile = teacherProfile },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.testTag("view_teacher_profile_${teacherProfile.uid}")
                                    ) {
                                        Icon(Icons.Outlined.Person, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Teacher Profile")
                                    }
                                    if (teacherProfile.email.isNotBlank()) {
                                        OutlinedButton(
                                            onClick = {
                                                runCatching {
                                                    val intent = Intent(Intent.ACTION_SENDTO).apply {
                                                        data = Uri.parse("mailto:${teacherProfile.email}")
                                                        putExtra(Intent.EXTRA_SUBJECT, "Octave Tutors — ${asg.courseName}")
                                                    }
                                                    context.startActivity(intent)
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("email_teacher_${teacherProfile.uid}")
                                        ) {
                                            Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Email")
                                        }
                                    }
                                    if (teacherProfile.sharePhoneWithStudents && !teacherProfile.phoneNumber.isNullOrBlank()) {
                                        Button(
                                            onClick = {
                                                runCatching {
                                                    val intent = Intent(Intent.ACTION_DIAL).apply {
                                                        data = Uri.parse("tel:${teacherProfile.phoneNumber}")
                                                    }
                                                    context.startActivity(intent)
                                                }
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            modifier = Modifier.testTag("call_teacher_${teacherProfile.uid}")
                                        ) {
                                            Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Call")
                                        }
                                    }
                                }
                                if (account.canRequestSessions) {
                                    OutlinedButton(
                                        onClick = { onNavigate("classes", "UPCOMING") },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Text("Request Session")
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    viewingTeacherProfile?.let { teacher ->
        UserProfileModalDialog(
            targetUser = teacher,
            viewerRole = UserRole.STUDENT,
            canEdit = false,
            onDismiss = { viewingTeacherProfile = null }
        )
    }
}

@Composable
fun StudentProgressScreen(
    account: UserAccount,
    state: OctaveDashboardState
) {
    val totalSessions = state.sessions.size
    val completed = state.sessions.count { it.status == "COMPLETED" }
    val attended = state.attendance.count { it.status == "PRESENT" || it.status == "LATE" }
    val missed = state.attendance.count { it.status == "ABSENT" }
    val attPct = if (state.attendance.isNotEmpty()) (attended * 100) / state.attendance.size else 0

    val totalHw = state.homework.size
    val submittedHw = state.homework.count { it.status in listOf("SUBMITTED", "UNDER_REVIEW", "COMPLETED") }
    val completedHw = state.homework.count { it.status == "COMPLETED" }
    val hwPct = if (totalHw > 0) (completedHw * 100) / totalHw else 0
    val myBalance = state.hourBalances.firstOrNull { it.studentId == account.uid }

    val monthlyActivity = state.sessions
        .filter { it.status != "CANCELLED" }
        .groupBy { it.sessionDate.take(7).ifBlank { "Other" } }
        .entries.sortedBy { it.key }.takeLast(6)
        .mapIndexed { idx, (month, list) ->
            BarDatum(month.takeLast(5), list.size.toFloat(), ChartPalette[idx % ChartPalette.size])
        }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = "My Academic Progress",
            subtitle = "Private personal performance & credited hours summary"
        )
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Text("Hours Enrolled, Utilized & Remaining", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            StudentHoursSummaryStrip(balance = myBalance)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard("Attendance", "$attPct%", Icons.Outlined.FactCheck, OctaveEmerald, "$attended attended • $missed missed", modifier = Modifier.weight(1f))
            KpiMetricCard("Homework", "$hwPct%", Icons.Outlined.Grading, OctaveViolet600, "$completedHw/$totalHw completed", modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            KpiMetricCard("Total Sessions", totalSessions.toString(), Icons.Outlined.CalendarMonth, OctaveNavy800, "$completed completed", modifier = Modifier.weight(1f))
            KpiMetricCard("Submitted HW", submittedHw.toString(), Icons.Outlined.CheckCircle, OctaveSky, "of $totalHw assigned", modifier = Modifier.weight(1f))
        }

        VerticalBarChartCard(
            title = "Monthly Learning Activity",
            subtitle = "Your scheduled & completed classes per month",
            data = monthlyActivity
        )

        DonutBreakdownCard(
            title = "Personal Attendance Breakdown",
            subtitle = "Only your recorded attendance",
            centerLabel = "$attPct%",
            segments = listOf(
                DonutSegment("Present", state.attendance.count { it.status == "PRESENT" }.toFloat(), OctaveEmerald),
                DonutSegment("Late", state.attendance.count { it.status == "LATE" }.toFloat(), OctaveAmber),
                DonutSegment("Excused", state.attendance.count { it.status == "EXCUSED" }.toFloat(), OctaveSky),
                DonutSegment("Absent", missed.toFloat(), OctaveRose)
            )
        )
    }
}
