package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Grading
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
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
import com.example.ui.components.VerifiedRoleBadge
import com.example.ui.components.VerticalBarChartCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveNavy800
import com.example.ui.theme.OctaveRose
import com.example.ui.theme.OctaveSky
import com.example.ui.theme.OctaveViolet600
import com.example.ui.viewmodel.OctaveDashboardState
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
    val todayStr = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
        }.format(Date())
    }
    val assignedStudentsCount = state.assignments.filter { it.status == "ACTIVE" }.map { it.studentId }.distinct().size
    val todaySessions = state.sessions.filter { it.sessionDate == todayStr && it.status != "CANCELLED" }
    val upcomingCount = state.sessions.count { it.sessionDate >= todayStr && it.status == "SCHEDULED" }
    val completedCount = state.sessions.count { it.status == "COMPLETED" }
    val pendingRequests = state.sessions.count { it.status == "PENDING_CONFIRMATION" && !it.teacherApproved }
    val pendingReviews = state.homework.count { it.status == "SUBMITTED" || it.status == "UNDER_REVIEW" }
    val presentPct = if (state.attendance.isNotEmpty()) {
        (state.attendance.count { it.status == "PRESENT" || it.status == "LATE" } * 100) / state.attendance.size
    } else 0

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Welcome, ${account.fullName}", style = MaterialTheme.typography.headlineSmall)
                    VerifiedRoleBadge(role = UserRole.TEACHER, status = account.status)
                }
                Text(
                    "Verified Teacher Portal • Scheduling ${if (account.canScheduleSessions && state.settings.teacherSchedulingEnabled) "Enabled" else "Admin-Managed"}",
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
                        Text("Session Requests Awaiting Your Approval", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "$pendingRequests student session request(s) need your review.",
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
                                "${s.startTime}–${s.endTime} • ${s.studentName} (${s.courseName})",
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

@Composable
fun TeacherMyStudentsScreen(
    state: OctaveDashboardState,
    onOpenChat: () -> Unit
) {
    var search by remember { mutableStateOf("") }
    val filtered = state.assignments.filter { asg ->
        val q = search.trim().lowercase()
        q.isBlank() || asg.studentName.lowercase().contains(q) || asg.courseName.lowercase().contains(q)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "My Assigned Students",
            subtitle = "View paired students, their credited/remaining hours, and progress"
        )
        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Search assigned students or courses...")
        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.School,
                title = "No students assigned yet",
                description = "Once the administrator pairs students with you, their credited hours, schedule, chat, and homework will appear here."
            )
        } else {
            filtered.forEach { asg ->
                val stuSessions = state.sessions.filter { it.studentId == asg.studentId && it.courseId == asg.courseId }
                val upcoming = stuSessions.count { it.status == "SCHEDULED" }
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
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(asg.studentName, style = MaterialTheme.typography.titleMedium)
                                VerifiedRoleBadge(role = UserRole.STUDENT)
                            }
                            Text(asg.courseName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        StatusPill(text = asg.status)
                    }
                    Spacer(Modifier.height(10.dp))
                    StudentHoursSummaryStrip(balance = stuBalance)
                    if (stuAvail != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Student Avail: Mon–Fri ${stuAvail.monday} • Sat ${stuAvail.saturday} • Sun ${stuAvail.sunday}",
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

@Composable
fun StudentDashboardScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    onNavigate: (tab: String, filter: String?) -> Unit
) {
    val context = LocalContext.current
    val todayStr = remember {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
            timeZone = TimeZone.getTimeZone(DEFAULT_TIMEZONE)
        }.format(Date())
    }
    val upcomingClasses = state.sessions
        .filter { it.sessionDate >= todayStr && it.status in listOf("SCHEDULED", "RESCHEDULED") }
        .sortedBy { it.startEpochMillis }
    val completedClasses = state.sessions.count { it.status == "COMPLETED" }
    val attendedCount = state.attendance.count { it.status == "PRESENT" || it.status == "LATE" }
    val pendingHw = state.homework.count { it.status in listOf("ASSIGNED", "PENDING", "REVISION_REQUIRED", "OVERDUE") }
    val completedHw = state.homework.count { it.status == "COMPLETED" }
    val myBalance = state.hourBalances.firstOrNull { it.studentId == account.uid }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Hello, ${account.fullName}", style = MaterialTheme.typography.headlineSmall)
                VerifiedRoleBadge(role = UserRole.STUDENT, status = account.status)
            }
            Text(
                "Your personal Octave Tutors learning space",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Enrolled / Utilized / Remaining Hours Card
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("My Study Hours Balance", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { onNavigate("classes", "UPCOMING") }, shape = RoundedCornerShape(10.dp)) {
                    Text("Request Session")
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
                Spacer(Modifier.height(8.dp))
                state.assignments.forEach { asg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(asg.courseName, style = MaterialTheme.typography.titleSmall)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Tutor: ${asg.teacherName}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                VerifiedRoleBadge(role = UserRole.TEACHER)
                            }
                        }
                        StatusPill(text = asg.status)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }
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
