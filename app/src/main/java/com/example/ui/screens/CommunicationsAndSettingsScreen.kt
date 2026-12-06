package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import com.example.data.model.AUTHORIZED_ADMIN_EMAIL
import com.example.data.model.Course
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.UserAccount
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.allSupportedTimeZones
import com.example.data.model.detectDeviceTimeZone
import com.example.ui.components.BarDatum
import com.example.ui.components.ChartPalette
import com.example.ui.components.DonutBreakdownCard
import com.example.ui.components.DonutSegment
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FilterChipBar
import com.example.ui.components.HorizontalBarChartCard
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveSearchBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.components.StudentHoursSummaryStrip
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedRoleBadge
import com.example.ui.components.VerticalBarChartCard
import com.example.ui.components.encodeImageUriToCompactBase64
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveAmberBg
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveRose
import com.example.ui.theme.OctaveSky
import com.example.ui.viewmodel.OctaveDashboardState
import com.example.ui.viewmodel.OctaveViewModel
import java.util.Calendar
import java.util.TimeZone

@Composable
fun NotificationsScreen(
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    val unreadCount = state.notifications.count { !it.read }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Notification Center",
            subtitle = "$unreadCount unread • Octave Tutors push alerts & email logs"
        )
        if (state.notifications.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.Notifications,
                title = "You're all caught up",
                description = "Class schedules, approvals, homework updates, smiley feedback, and announcements appear here and trigger device push notifications."
            )
        } else {
            state.notifications.forEach { n ->
                OctaveCard(
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { if (!n.read) viewModel.markNotificationRead(n.id) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(n.title, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(n.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!n.read) StatusPill(text = "UNREAD", tone = "PENDING")
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatusPill(text = n.eventType, tone = "SCHEDULED")
                        StatusPill(text = "Email: ${n.emailStatus}", tone = n.emailStatus)
                    }
                }
            }
        }
    }
}

@Composable
fun AnnouncementsScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    val isAdmin = account.roleEnum == UserRole.ADMIN
    var showCreate by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Announcements",
            subtitle = "${state.announcements.size} published notice(s)",
            actionLabel = if (isAdmin) "Publish" else null,
            actionTestTag = "publish_announcement_button",
            onAction = if (isAdmin) ({ showCreate = true }) else null
        )
        if (state.announcements.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.Campaign,
                title = "No announcements yet",
                description = if (isAdmin) "Publish notices for everyone, teachers only, students only, or specific courses." else "Academy announcements targeted to you will appear here.",
                actionLabel = if (isAdmin) "Publish Announcement" else null,
                onAction = if (isAdmin) ({ showCreate = true }) else null
            )
        } else {
            state.announcements.forEach { ann ->
                val isRead = account.uid in ann.readByUids
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ann.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "By ${ann.authorName}" + if (!ann.courseName.isNullOrBlank()) " • ${ann.courseName}" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(text = ann.audience)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(ann.body, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "${ann.readByUids.size} read",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (!isRead) {
                            OutlinedButton(
                                onClick = { viewModel.markAnnouncementRead(ann.id) },
                                shape = RoundedCornerShape(10.dp)
                            ) { Text("Mark as Read") }
                        } else {
                            StatusPill(text = "READ", tone = "ACTIVE")
                        }
                    }
                }
            }
        }
    }

    if (showCreate) {
        var title by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        var audience by remember { mutableStateOf("ALL") }
        var selectedCourse by remember { mutableStateOf<Course?>(state.courses.firstOrNull()) }

        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Publish Announcement") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChipBar(
                        options = listOf("ALL", "TEACHERS", "STUDENTS", "COURSE"),
                        selected = audience,
                        onSelect = { audience = it }
                    )
                    if (audience == "COURSE" && state.courses.isNotEmpty()) {
                        SelectorDropdown(
                            label = "Target Course",
                            selectedLabel = selectedCourse?.name ?: "Select course",
                            options = state.courses,
                            optionLabel = { it.name },
                            onSelect = { selectedCourse = it }
                        )
                    }
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Headline *") }, singleLine = true)
                    OutlinedTextField(value = body, onValueChange = { body = it }, label = { Text("Announcement Message *") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.publishAnnouncement(title, body, audience, if (audience == "COURSE") selectedCourse else null)
                        showCreate = false
                    },
                    enabled = title.trim().length >= 2 && body.trim().length >= 2
                ) { Text("Publish") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }
}

@Composable
fun ReportsAnalyticsScreen(
    account: UserAccount,
    state: OctaveDashboardState
) {
    var dateRange by remember { mutableStateOf("THIS_MONTH") }
    val cutoffMillis = remember(dateRange) {
        val cal = Calendar.getInstance(TimeZone.getTimeZone(DEFAULT_TIMEZONE))
        when (dateRange) {
            "THIS_WEEK" -> { cal.add(Calendar.DAY_OF_YEAR, -7); cal.timeInMillis }
            "THIS_MONTH" -> { cal.add(Calendar.DAY_OF_YEAR, -30); cal.timeInMillis }
            "LAST_MONTH" -> { cal.add(Calendar.DAY_OF_YEAR, -60); cal.timeInMillis }
            "THIS_YEAR" -> { cal.add(Calendar.DAY_OF_YEAR, -365); cal.timeInMillis }
            else -> 0L
        }
    }

    val filteredSessions = state.sessions.filter { it.startEpochMillis >= cutoffMillis || cutoffMillis == 0L }
    val filteredHw = state.homework.filter { (it.createdAt?.toDate()?.time ?: Long.MAX_VALUE) >= cutoffMillis || cutoffMillis == 0L }
    val filteredAtt = state.attendance.filter { (it.createdAt?.toDate()?.time ?: Long.MAX_VALUE) >= cutoffMillis || cutoffMillis == 0L }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = "Reports & Analytics",
            subtitle = "Live database-driven analytics • Zero synthetic data"
        )
        FilterChipBar(
            options = listOf("THIS_WEEK", "THIS_MONTH", "LAST_MONTH", "THIS_YEAR", "ALL_TIME"),
            selected = dateRange,
            onSelect = { dateRange = it }
        )

        val statusBars = listOf("SCHEDULED", "COMPLETED", "CANCELLED", "RESCHEDULED", "SUSPENDED").mapIndexed { idx, st ->
            BarDatum(st.take(5), filteredSessions.count { it.status == st }.toFloat(), ChartPalette[idx % ChartPalette.size])
        }
        VerticalBarChartCard(
            title = "Sessions Breakdown",
            subtitle = "${filteredSessions.size} session(s) in selected window",
            data = statusBars
        )

        if (account.roleEnum == UserRole.ADMIN) {
            val teacherBars = filteredSessions
                .groupBy { it.teacherName.ifBlank { "Unknown" } }
                .entries.sortedByDescending { it.value.size }
                .mapIndexed { idx, (name, list) -> BarDatum(name, list.size.toFloat(), ChartPalette[idx % ChartPalette.size]) }
            HorizontalBarChartCard(
                title = "Teacher Session Load",
                subtitle = "Sessions conducted per teacher in range",
                data = teacherBars
            )
        }

        DonutBreakdownCard(
            title = "Attendance Distribution",
            subtitle = "${filteredAtt.size} attendance record(s) in range",
            centerLabel = filteredAtt.size.toString(),
            segments = listOf(
                DonutSegment("Present", filteredAtt.count { it.status == "PRESENT" }.toFloat(), OctaveEmerald),
                DonutSegment("Late", filteredAtt.count { it.status == "LATE" }.toFloat(), OctaveAmber),
                DonutSegment("Excused", filteredAtt.count { it.status == "EXCUSED" }.toFloat(), OctaveSky),
                DonutSegment("Absent", filteredAtt.count { it.status == "ABSENT" }.toFloat(), OctaveRose)
            )
        )

        DonutBreakdownCard(
            title = "Homework Outcomes",
            subtitle = "${filteredHw.size} homework item(s) in range",
            centerLabel = filteredHw.size.toString(),
            segments = listOf(
                DonutSegment("Completed", filteredHw.count { it.status == "COMPLETED" }.toFloat(), OctaveEmerald),
                DonutSegment("Submitted", filteredHw.count { it.status == "SUBMITTED" }.toFloat(), OctaveSky),
                DonutSegment("Revision", filteredHw.count { it.status == "REVISION_REQUIRED" }.toFloat(), OctaveAmber),
                DonutSegment("Open", filteredHw.count { it.status in listOf("ASSIGNED", "PENDING", "OVERDUE") }.toFloat(), OctaveRose)
            )
        )
    }
}

@Composable
fun AuditLogsScreen(
    state: OctaveDashboardState
) {
    var search by remember { mutableStateOf("") }
    val filtered = state.auditLogs.filter { log ->
        val q = search.trim().lowercase()
        q.isBlank() ||
            log.action.lowercase().contains(q) ||
            log.actorEmail.lowercase().contains(q) ||
            log.affectedRecord.lowercase().contains(q) ||
            log.details.lowercase().contains(q)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Audit Logs & Backup",
            subtitle = "Append-only immutable trail • ${state.auditLogs.size} events"
        )
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Text("Free-Tier Firestore Backup Guidance", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "Export collections periodically via Firebase Console or a scheduled Google Apps Script backup job to a private Google Drive folder owned by $AUTHORIZED_ADMIN_EMAIL. Never export student PII to public folders.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Filter audit logs by actor, action, or record...")
        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.History,
                title = "No audit entries yet",
                description = "Approvals, assignments, scheduling, homework reviews, role conversions, and settings updates are recorded automatically."
            )
        } else {
            filtered.take(100).forEach { log ->
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(log.action.replace("_", " "), style = MaterialTheme.typography.titleSmall)
                        StatusPill(text = log.actorRole)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(log.details, style = MaterialTheme.typography.bodySmall)
                    Text(
                        "${log.actorEmail} • ${log.affectedRecord}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun AdminSettingsScreen(
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    val s = state.settings
    var teacherScheduling by remember(s) { mutableStateOf(s.teacherSchedulingEnabled) }
    var durationMin by remember(s) { mutableStateOf(s.defaultSessionDurationMinutes.toString()) }
    var timeZone by remember(s) { mutableStateOf(s.defaultTimeZone.ifBlank { DEFAULT_TIMEZONE }) }
    var rem24h by remember(s) { mutableStateOf(s.reminder24hEnabled) }
    var rem30m by remember(s) { mutableStateOf(s.reminder30mEnabled) }
    var maxFileMb by remember(s) { mutableStateOf(s.homeworkMaxFileSizeMb.toString()) }
    var regOpen by remember(s) { mutableStateOf(s.registrationOpen) }
    var availRequests by remember(s) { mutableStateOf(s.teacherAvailabilityRequestsEnabled) }
    var appsScriptUrl by remember(s) { mutableStateOf(s.appsScriptWebhookUrl.orEmpty()) }
    var calendarId by remember(s) { mutableStateOf(s.googleCalendarId.orEmpty()) }
    var driveFolderId by remember(s) { mutableStateOf(s.googleDriveFolderId.orEmpty()) }
    var showGuide by remember { mutableStateOf(false) }

    val timeZones = remember(timeZone) { allSupportedTimeZones(listOf(timeZone)) }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = "Settings & Google Integrations",
            subtitle = "Authorized Admin (Immutable): $AUTHORIZED_ADMIN_EMAIL"
        )

        // Live Service Health Matrix
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Text("Service Connection Status", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(10.dp))
            ServiceStatusRow("Firebase Auth & Firestore", "CONNECTED")
            ServiceStatusRow("Google Calendar & Meet", s.calendarIntegrationStatus)
            ServiceStatusRow("Private Google Drive", s.driveIntegrationStatus)
            ServiceStatusRow("Email & OTP (Apps Script)", s.emailIntegrationStatus)
            if (!s.lastIntegrationError.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text("Last error: ${s.lastIntegrationError}", style = MaterialTheme.typography.bodySmall, color = OctaveRose)
            }
        }

        // Google Free-Tier Integration Config
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Text("Free-Tier Google Workspace Backend", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Connect a Google Apps Script Web App owned by $AUTHORIZED_ADMIN_EMAIL (using integrations/octave_apps_script.gs) to enable real MailApp OTP/emails, Google Meet conference links, and private Google Drive homework uploads.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = appsScriptUrl,
                onValueChange = { appsScriptUrl = it },
                label = { Text("Apps Script Web App URL (https://script.google.com/...)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = calendarId,
                onValueChange = { calendarId = it },
                label = { Text("Google Calendar ID (optional, default: primary)") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = driveFolderId,
                onValueChange = { driveFolderId = it },
                label = { Text("Private Google Drive Folder ID") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        viewModel.saveSettingsAndTestIntegrations(
                            s.copy(
                                teacherSchedulingEnabled = teacherScheduling,
                                defaultSessionDurationMinutes = durationMin.toLongOrNull() ?: 60L,
                                defaultTimeZone = timeZone.ifBlank { DEFAULT_TIMEZONE },
                                reminder24hEnabled = rem24h,
                                reminder30mEnabled = rem30m,
                                homeworkMaxFileSizeMb = maxFileMb.toLongOrNull() ?: 10L,
                                registrationOpen = regOpen,
                                teacherAvailabilityRequestsEnabled = availRequests,
                                appsScriptWebhookUrl = appsScriptUrl.takeIf { it.isNotBlank() },
                                googleCalendarId = calendarId.takeIf { it.isNotBlank() },
                                googleDriveFolderId = driveFolderId.takeIf { it.isNotBlank() }
                            ),
                            testConnection = true
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("test_integrations_button")
                ) { Text("Test & Save") }

                OutlinedButton(
                    onClick = { showGuide = !showGuide },
                    shape = RoundedCornerShape(12.dp)
                ) { Text(if (showGuide) "Hide Setup Guide" else "Setup Guide") }
            }

            if (showGuide) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "1. Open script.google.com signed in as $AUTHORIZED_ADMIN_EMAIL.\n" +
                        "2. Paste integrations/octave_apps_script.gs into Code.gs and click Save.\n" +
                        "3. Enable Advanced Services: Google Calendar API & Google Drive API.\n" +
                        "4. In Project Settings -> Script Properties, optionally set HOMEWORK_ROOT_FOLDER_ID, CALENDAR_ID, and OTP_SALT (or fill Calendar/Drive IDs above).\n" +
                        "5. Deploy -> New deployment -> Web App -> Execute as: Me -> Who has access: Anyone.\n" +
                        "6. Copy the deployment URL ending in /exec (NOT /dev), paste it above, and tap Test & Save.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Academy Policy Controls
        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Text("Academy Policies", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingsToggleRow("Allow Permitted Teachers to Schedule", teacherScheduling) { teacherScheduling = it }
            SettingsToggleRow("Open New Teacher/Student Registrations", regOpen) { regOpen = it }
            SettingsToggleRow("Allow Teacher Availability Requests", availRequests) { availRequests = it }
            SettingsToggleRow("24-Hour Class Email Reminders", rem24h) { rem24h = it }
            SettingsToggleRow("30-Minute Class Email Reminders", rem30m) { rem30m = it }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = durationMin,
                    onValueChange = { durationMin = it.filter { c -> c.isDigit() } },
                    label = { Text("Default Duration (min)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = maxFileMb,
                    onValueChange = { maxFileMb = it.filter { c -> c.isDigit() } },
                    label = { Text("Max File (MB)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(8.dp))
            SelectorDropdown(
                label = "Default Academy Time Zone",
                selectedLabel = timeZone,
                options = timeZones,
                optionLabel = { it },
                onSelect = { timeZone = it }
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    viewModel.saveSettingsAndTestIntegrations(
                        s.copy(
                            teacherSchedulingEnabled = teacherScheduling,
                            defaultSessionDurationMinutes = durationMin.toLongOrNull() ?: 60L,
                            defaultTimeZone = timeZone.ifBlank { DEFAULT_TIMEZONE },
                            reminder24hEnabled = rem24h,
                            reminder30mEnabled = rem30m,
                            homeworkMaxFileSizeMb = maxFileMb.toLongOrNull() ?: 10L,
                            registrationOpen = regOpen,
                            teacherAvailabilityRequestsEnabled = availRequests,
                            appsScriptWebhookUrl = appsScriptUrl.takeIf { it.isNotBlank() },
                            googleCalendarId = calendarId.takeIf { it.isNotBlank() },
                            googleDriveFolderId = driveFolderId.takeIf { it.isNotBlank() }
                        ),
                        testConnection = false
                    )
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("save_settings_button")
            ) { Text("Save Settings") }
        }
    }
}

@Composable
private fun ServiceStatusRow(name: String, status: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        StatusPill(text = status)
    }
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun SettingsToggleRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

/**
 * Requirement 1, 2, 10, 13, 15, 16, 21:
 * User Profile Screen with:
 * - Zero-permission Photo Picker for profile photo upload (`PickVisualMedia`)
 * - Multi-timezone selector + Auto-detect device timezone button
 * - Optional Phone Number, City, Address, and (for Teachers) `sharePhoneWithStudents` switch
 * - Teacher's Rating out of 5.0 display (read-only for Teacher; only Admin can edit ratings)
 * - In-profile Email OTP verification if Admin reset their security verification
 */
@Composable
fun UserProfileScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var fullName by remember(account) { mutableStateOf(account.fullName) }
    var phoneNumber by remember(account) { mutableStateOf(account.phoneNumber.orEmpty()) }
    var city by remember(account) { mutableStateOf(account.city.orEmpty()) }
    var address by remember(account) { mutableStateOf(account.address.orEmpty()) }
    var sharePhone by remember(account) { mutableStateOf(account.sharePhoneWithStudents) }
    var photoBase64 by remember(account) { mutableStateOf(account.photoBase64) }
    var parentEmail by remember(account) { mutableStateOf(account.parentEmail.orEmpty()) }
    var courseInterest by remember(account) { mutableStateOf(account.courseInterest.orEmpty()) }
    var expertise by remember(account) { mutableStateOf(account.subjectExpertise.orEmpty()) }
    var bio by remember(account) { mutableStateOf(account.bio.orEmpty()) }
    var tz by remember(account) { mutableStateOf(account.preferredTimeZone.ifBlank { detectDeviceTimeZone() }) }
    var showAvailabilityRequest by remember { mutableStateOf(false) }
    var otpCode by remember { mutableStateOf("") }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val encoded = encodeImageUriToCompactBase64(context, uri)
            if (!encoded.isNullOrBlank()) {
                photoBase64 = encoded
            }
        }
    }

    val timeZones = remember(tz) { allSupportedTimeZones(listOf(tz)) }
    val myAvailability = state.availabilities.firstOrNull { it.userId == account.uid }
    val myBalance = state.hourBalances.firstOrNull { it.studentId == account.uid }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SectionHeader(
            title = "My Profile",
            subtitle = "${account.email} • ${account.role}"
        )

        // If Admin reset OTP verification (Requirement 21), allow immediate re-verification
        if (!account.emailOtpVerified) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Text("Security Verification Requested", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Your security verification was reset by the Administrator. Verify your 6-digit email OTP code below:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(
                        onClick = { viewModel.sendRegistrationOtp(account.email) },
                        enabled = !state.otpState.sending && state.otpState.cooldownSeconds == 0,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(if (state.otpState.sending) "Sending..." else "Send 6-Digit OTP")
                    }
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { if (it.length <= 6) otpCode = it.filter { ch -> ch.isDigit() } },
                        label = { Text("6-Digit OTP") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { viewModel.verifyRegistrationOtp(otpCode, account.email) },
                        enabled = otpCode.length == 6 && !state.otpState.verifying,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Verify")
                    }
                }
            }
        }

        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UserAvatar(
                        fullName = fullName,
                        photoBase64 = photoBase64,
                        size = 64.dp
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = OctaveEmerald, modifier = Modifier.size(18.dp))
                            Text("Account Verified", style = MaterialTheme.typography.titleSmall)
                            VerifiedRoleBadge(role = account.roleEnum, status = account.status)
                        }
                        Spacer(Modifier.height(6.dp))
                        // Requirement 15: Upload Profile Photo button
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("upload_profile_photo_button")
                        ) {
                            Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (photoBase64.isNullOrBlank()) "Upload Photo" else "Change Photo")
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    StatusPill(text = account.status)
                    if (account.roleEnum == UserRole.TEACHER) {
                        // Requirement 13: Rating out of 5 visible on Teacher account (read-only for teacher)
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = OctaveAmberBg
                        ) {
                            Text(
                                text = "${account.formattedRatingOutOf5} (${account.ratingCount})",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = OctaveAmber,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it },
                label = { Text("Full Name *") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))
            // Requirement 1 & 2: Multi-Time Zone selector + Auto-detect timezone
            SelectorDropdown(
                label = "Your Time Zone",
                selectedLabel = tz,
                options = timeZones,
                optionLabel = { it },
                onSelect = { tz = it }
            )
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { tz = detectDeviceTimeZone() },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("auto_detect_timezone_button")
            ) {
                Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Auto-Detect My Time Zone (${detectDeviceTimeZone()})")
            }

            // Requirement 10 & 16: Optional Phone Number, City, Address, and Teacher phone sharing permission
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = phoneNumber,
                onValueChange = { phoneNumber = it },
                label = { Text("Phone Number (Optional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = city,
                onValueChange = { city = it },
                label = { Text("City (Optional — visible to paired students)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text("Address (Optional)") },
                modifier = Modifier.fillMaxWidth()
            )

            if (account.roleEnum == UserRole.STUDENT) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = parentEmail,
                    onValueChange = { parentEmail = it },
                    label = { Text("Parent / Guardian Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = courseInterest,
                    onValueChange = { courseInterest = it },
                    label = { Text("Course Interest") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            } else if (account.roleEnum == UserRole.TEACHER) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = expertise,
                    onValueChange = { expertise = it },
                    label = { Text("Subject Expertise") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = bio,
                    onValueChange = { bio = it },
                    label = { Text("Professional Bio") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = sharePhone,
                        onCheckedChange = { sharePhone = it }
                    )
                    Text(
                        text = "Allow paired students to see my phone number and call me",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    viewModel.updateProfile(
                        fullName = fullName,
                        parentEmail = parentEmail,
                        courseInterest = courseInterest,
                        subjectExpertise = expertise,
                        bio = bio,
                        preferredTimeZone = tz,
                        phoneNumber = phoneNumber,
                        address = address,
                        city = city,
                        sharePhoneWithStudents = sharePhone,
                        photoBase64 = photoBase64
                    )
                },
                enabled = fullName.trim().length >= 2,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().testTag("save_profile_button")
            ) { Text("Save Profile Changes") }
        }

        if (account.roleEnum == UserRole.STUDENT) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Text("My Study Hours Balance", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                StudentHoursSummaryStrip(balance = myBalance)
            }
        }

        if (account.roleEnum == UserRole.TEACHER || account.roleEnum == UserRole.STUDENT) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("My Weekly Availability", style = MaterialTheme.typography.titleMedium)
                    StatusPill(text = myAvailability?.requestStatus ?: "APPROVED")
                }
                Spacer(Modifier.height(6.dp))
                if (myAvailability != null) {
                    Text("Time Zone: ${myAvailability.timeZone}", style = MaterialTheme.typography.labelSmall, color = OctaveSky)
                    Text("Mon: ${myAvailability.monday} • Tue: ${myAvailability.tuesday}", style = MaterialTheme.typography.bodySmall)
                    Text("Wed: ${myAvailability.wednesday} • Thu: ${myAvailability.thursday}", style = MaterialTheme.typography.bodySmall)
                    Text("Fri: ${myAvailability.friday} • Sat: ${myAvailability.saturday} • Sun: ${myAvailability.sunday}", style = MaterialTheme.typography.bodySmall)
                } else {
                    Text("Default academy hours apply until configured by Admin.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (state.settings.teacherAvailabilityRequestsEnabled) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = { showAvailabilityRequest = true }, shape = RoundedCornerShape(12.dp)) {
                        Text("Request Availability Change")
                    }
                }
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().testTag("profile_sign_out_button")
        ) {
            Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = "Sign out", modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Sign Out of Octave Tutors")
        }
    }

    if (showAvailabilityRequest) {
        val base = myAvailability ?: UserAvailability(
            userId = account.uid,
            userName = account.fullName,
            userRole = account.role,
            timeZone = account.preferredTimeZone.ifBlank { detectDeviceTimeZone() }
        )
        AvailabilityEditorDialog(
            initial = base,
            isAdmin = false,
            onDismiss = { showAvailabilityRequest = false },
            onSave = { updated ->
                viewModel.saveUserAvailability(updated, isAdminSave = false)
                showAvailabilityRequest = false
            }
        )
    }
}
