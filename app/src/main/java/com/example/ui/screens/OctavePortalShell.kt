package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Grading
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SupervisorAccount
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Grading
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SupervisorAccount
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.ui.components.ErrorBanner
import com.example.ui.components.OctaveLoveFooter
import com.example.ui.components.OctavePushNotificationHelper
import com.example.ui.components.OfflineBanner
import com.example.ui.components.StatusPill
import com.example.ui.components.UserAvatar
import com.example.ui.components.VerifiedRoleBadge
import com.example.ui.theme.OctaveNavy800
import com.example.ui.viewmodel.OctaveDashboardState
import com.example.ui.viewmodel.OctaveViewModel
import kotlinx.coroutines.launch

private data class PortalDestination(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val primaryBottomBar: Boolean = false
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OctavePortalShell(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    val role = account.roleEnum
    val destinations = remember(role) { destinationsForRole(role) }
    var currentTab by rememberSaveable(role.name) { mutableStateOf("dashboard") }
    var pendingFilter by rememberSaveable(role.name) { mutableStateOf<String?>(null) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    // Requirement 13: Request POST_NOTIFICATIONS on Android 13+ and trigger push notifications on new alerts
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        OctavePushNotificationHelper.onNotificationsUpdated(context, state.notifications)
    }

    LaunchedEffect(Unit) {
        OctavePushNotificationHelper.ensureChannel(context)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(state.notifications) {
        OctavePushNotificationHelper.onNotificationsUpdated(context, state.notifications)
    }

    val navigateTo: (String, String?) -> Unit = { tab, filter ->
        pendingFilter = filter
        currentTab = tab
    }

    LaunchedEffect(state.snackbarMessage) {
        val msg = state.snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    BackHandler(enabled = currentTab != "dashboard") {
        pendingFilter = null
        currentTab = "dashboard"
    }

    val unreadNotifications = state.notifications.count { !it.read }
    val openHelpCount = if (role == UserRole.ADMIN) state.helpRequests.count { it.status == "OPEN" } else 0
    val currentDest = destinations.firstOrNull { it.id == currentTab } ?: destinations.first()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWideScreen = maxWidth >= 840.dp

        if (isWideScreen) {
            Row(modifier = Modifier.fillMaxSize()) {
                Surface(
                    color = OctaveNavy800,
                    contentColor = Color.White,
                    modifier = Modifier
                        .width(256.dp)
                        .fillMaxHeight()
                ) {
                    SidebarContent(
                        account = account,
                        destinations = destinations,
                        currentTab = currentTab,
                        unreadNotifications = unreadNotifications,
                        openHelpCount = openHelpCount,
                        darkSurface = true,
                        onSelect = { navigateTo(it, null) },
                        onSignOut = onSignOut
                    )
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            title = { Text(currentDest.label, style = MaterialTheme.typography.titleLarge) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            actions = {
                                NotificationBellButton(unreadNotifications) { navigateTo("notifications", null) }
                            }
                        )
                    }
                ) { padding ->
                    PortalBody(
                        account = account,
                        state = state,
                        viewModel = viewModel,
                        currentTab = currentTab,
                        pendingFilter = pendingFilter,
                        onNavigate = navigateTo,
                        onSignOut = onSignOut,
                        modifier = Modifier.padding(padding)
                    )
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(modifier = Modifier.width(292.dp)) {
                        SidebarContent(
                            account = account,
                            destinations = destinations,
                            currentTab = currentTab,
                            unreadNotifications = unreadNotifications,
                            openHelpCount = openHelpCount,
                            darkSurface = false,
                            onSelect = { id ->
                                navigateTo(id, null)
                                scope.launch { drawerState.close() }
                            },
                            onSignOut = onSignOut
                        )
                    }
                }
            ) {
                val bottomTabs = remember(destinations) { destinations.filter { it.primaryBottomBar } }
                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    containerColor = MaterialTheme.colorScheme.background,
                    topBar = {
                        TopAppBar(
                            title = {
                                Column {
                                    Text(currentDest.label, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "OCTAVE TUTORS • ${role.name} • ${account.preferredTimeZone}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            navigationIcon = {
                                IconButton(
                                    onClick = { scope.launch { drawerState.open() } },
                                    modifier = Modifier.testTag("open_nav_drawer_button")
                                ) {
                                    Icon(Icons.Filled.Menu, contentDescription = "Open navigation menu")
                                }
                            },
                            actions = {
                                NotificationBellButton(unreadNotifications) { navigateTo("notifications", null) }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            )
                        )
                    },
                    bottomBar = {
                        NavigationBar(
                            windowInsets = WindowInsets.navigationBars,
                            containerColor = MaterialTheme.colorScheme.surface
                        ) {
                            bottomTabs.forEach { dest ->
                                val selected = currentTab == dest.id
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.id, null) },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.icon,
                                            contentDescription = dest.label
                                        )
                                    },
                                    label = { Text(dest.label, maxLines = 1) },
                                    modifier = Modifier.testTag("bottom_nav_${dest.id}")
                                )
                            }
                        }
                    }
                ) { padding ->
                    PortalBody(
                        account = account,
                        state = state,
                        viewModel = viewModel,
                        currentTab = currentTab,
                        pendingFilter = pendingFilter,
                        onNavigate = navigateTo,
                        onSignOut = onSignOut,
                        modifier = Modifier.padding(padding)
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationBellButton(unreadCount: Int, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.testTag("top_notifications_button")) {
        BadgedBox(
            badge = {
                if (unreadCount > 0) {
                    Badge { Text(unreadCount.coerceAtMost(99).toString()) }
                }
            }
        ) {
            Icon(Icons.Outlined.Notifications, contentDescription = "Notifications")
        }
    }
}

@Composable
private fun SidebarContent(
    account: UserAccount,
    destinations: List<PortalDestination>,
    currentTab: String,
    unreadNotifications: Int,
    openHelpCount: Int,
    darkSurface: Boolean,
    onSelect: (String) -> Unit,
    onSignOut: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp, horizontal = 12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_octave_emblem),
                contentDescription = "Octave Tutors emblem",
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = "OCTAVE TUTORS",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = if (darkSurface) Color.White else MaterialTheme.colorScheme.primary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    StatusPill(text = account.role)
                    VerifiedRoleBadge(role = account.roleEnum, status = account.status)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(horizontal = 8.dp)
        ) {
            UserAvatar(
                fullName = account.fullName,
                photoBase64 = account.photoBase64,
                size = 38.dp
            )
            Column {
                Text(
                    text = account.fullName,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (darkSurface) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = account.email,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (darkSurface) Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = if (darkSurface) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        destinations.forEach { dest ->
            val selected = dest.id == currentTab
            val badgeCount = when (dest.id) {
                "notifications" -> unreadNotifications
                "help" -> openHelpCount
                else -> 0
            }
            if (darkSurface) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { onSelect(dest.id) }
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                        .testTag("nav_${dest.id}")
                ) {
                    Icon(
                        imageVector = if (selected) dest.selectedIcon else dest.icon,
                        contentDescription = dest.label,
                        tint = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = dest.label,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.weight(1f)
                    )
                    if (badgeCount > 0) {
                        Badge { Text(badgeCount.toString()) }
                    }
                }
                Spacer(Modifier.height(2.dp))
            } else {
                NavigationDrawerItem(
                    label = { Text(dest.label) },
                    selected = selected,
                    onClick = { onSelect(dest.id) },
                    icon = { Icon(if (selected) dest.selectedIcon else dest.icon, contentDescription = dest.label) },
                    badge = if (badgeCount > 0) {
                        { Badge { Text(badgeCount.toString()) } }
                    } else null,
                    modifier = Modifier.testTag("nav_${dest.id}")
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider(color = if (darkSurface) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onSignOut)
                .padding(horizontal = 12.dp, vertical = 12.dp)
                .testTag("drawer_sign_out_button")
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.Logout,
                contentDescription = "Sign Out",
                tint = if (darkSurface) Color.White.copy(alpha = 0.8f) else MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "Sign Out",
                style = MaterialTheme.typography.labelLarge,
                color = if (darkSurface) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.error
            )
        }
        Spacer(Modifier.height(8.dp))
        OctaveLoveFooter(darkSurface = darkSurface)
    }
}

@Composable
private fun PortalBody(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    currentTab: String,
    pendingFilter: String?,
    onNavigate: (tab: String, filter: String?) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxSize()) {
        OfflineBanner(isOffline = state.isOffline)
        if (state.isBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 960.dp)
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                ErrorBanner(message = state.errorBanner, onDismiss = { viewModel.dismissErrorBanner() })

                when (account.roleEnum) {
                    UserRole.ADMIN -> when (currentTab) {
                        "dashboard" -> AdminDashboardScreen(state, onQuickNavigate = onNavigate)
                        "students" -> AdminUsersManagementScreen(
                            roleFilter = UserRole.STUDENT,
                            state = state,
                            viewModel = viewModel,
                            initialStatusFilter = pendingFilter ?: "ALL"
                        )
                        "teachers" -> AdminUsersManagementScreen(
                            roleFilter = UserRole.TEACHER,
                            state = state,
                            viewModel = viewModel,
                            initialStatusFilter = pendingFilter ?: "ALL"
                        )
                        "courses" -> AdminCoursesScreen(state, viewModel)
                        "enrollments" -> AdminEnrollmentsAndAssignmentsScreen(state, viewModel)
                        "sessions" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            initialCalendarMode = false,
                            initialFilter = pendingFilter
                        )
                        "calendar" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            initialCalendarMode = true,
                            initialFilter = pendingFilter
                        )
                        "chat" -> PairedChatScreen(account, state, viewModel)
                        "help" -> HelpDeskScreen(account, state, viewModel)
                        "homework" -> HomeworkManagementScreen(account, state, viewModel, initialFilter = pendingFilter)
                        "attendance" -> AttendanceScreen(account, state, viewModel)
                        "notifications" -> NotificationsScreen(state, viewModel)
                        "announcements" -> AnnouncementsScreen(account, state, viewModel)
                        "reports" -> ReportsAnalyticsScreen(account, state)
                        "audit_logs" -> AuditLogsScreen(state)
                        "settings" -> AdminSettingsScreen(state, viewModel)
                        else -> AdminDashboardScreen(state, onQuickNavigate = onNavigate)
                    }
                    UserRole.TEACHER -> when (currentTab) {
                        "dashboard" -> TeacherDashboardScreen(account, state, onNavigate = onNavigate)
                        "my_students" -> TeacherMyStudentsScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            onOpenChat = { onNavigate("chat", null) }
                        )
                        "schedule" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            initialCalendarMode = false,
                            initialFilter = pendingFilter
                        )
                        "calendar" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            initialCalendarMode = true,
                            initialFilter = pendingFilter
                        )
                        "chat" -> PairedChatScreen(account, state, viewModel)
                        "homework" -> HomeworkManagementScreen(account, state, viewModel, initialFilter = pendingFilter)
                        "attendance" -> AttendanceScreen(account, state, viewModel)
                        "history" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            historyOnly = true
                        )
                        "announcements" -> AnnouncementsScreen(account, state, viewModel)
                        "notifications" -> NotificationsScreen(state, viewModel)
                        "help" -> HelpDeskScreen(account, state, viewModel)
                        "profile" -> UserProfileScreen(account, state, viewModel, onSignOut)
                        else -> TeacherDashboardScreen(account, state, onNavigate = onNavigate)
                    }
                    UserRole.STUDENT -> when (currentTab) {
                        "dashboard" -> StudentDashboardScreen(account, state, onNavigate = onNavigate)
                        "classes" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            initialCalendarMode = false,
                            initialFilter = pendingFilter
                        )
                        "calendar" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            initialCalendarMode = true,
                            initialFilter = pendingFilter
                        )
                        "chat" -> PairedChatScreen(account, state, viewModel)
                        "homework" -> HomeworkManagementScreen(account, state, viewModel, initialFilter = pendingFilter)
                        "progress" -> StudentProgressScreen(account, state)
                        "history" -> SchedulingAndCalendarScreen(
                            account = account,
                            state = state,
                            viewModel = viewModel,
                            historyOnly = true
                        )
                        "announcements" -> AnnouncementsScreen(account, state, viewModel)
                        "notifications" -> NotificationsScreen(state, viewModel)
                        "help" -> HelpDeskScreen(account, state, viewModel)
                        "profile" -> UserProfileScreen(account, state, viewModel, onSignOut)
                        else -> StudentDashboardScreen(account, state, onNavigate = onNavigate)
                    }
                }
                Spacer(Modifier.height(20.dp))
                OctaveLoveFooter()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private fun destinationsForRole(role: UserRole): List<PortalDestination> = when (role) {
    UserRole.ADMIN -> listOf(
        PortalDestination("dashboard", "Dashboard", Icons.Outlined.Dashboard, Icons.Filled.Dashboard, true),
        PortalDestination("students", "Students", Icons.Outlined.School, Icons.Filled.School, true),
        PortalDestination("teachers", "Teachers", Icons.Outlined.SupervisorAccount, Icons.Filled.SupervisorAccount),
        PortalDestination("courses", "Courses", Icons.Outlined.Book, Icons.Filled.Book),
        PortalDestination("enrollments", "Enrollments", Icons.Outlined.Group, Icons.Filled.Group),
        PortalDestination("sessions", "Sessions", Icons.Outlined.Schedule, Icons.Filled.Schedule, true),
        PortalDestination("calendar", "Calendar", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
        PortalDestination("chat", "Paired Chat", Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat, true),
        PortalDestination("help", "Help Desk", Icons.Outlined.SupportAgent, Icons.Filled.SupportAgent),
        PortalDestination("homework", "Homework", Icons.Outlined.Grading, Icons.Filled.Grading),
        PortalDestination("attendance", "Attendance", Icons.Outlined.FactCheck, Icons.Filled.FactCheck),
        PortalDestination("notifications", "Notifications", Icons.Outlined.Notifications, Icons.Filled.Notifications),
        PortalDestination("announcements", "Announcements", Icons.Outlined.Campaign, Icons.Filled.Campaign),
        PortalDestination("reports", "Reports", Icons.Outlined.BarChart, Icons.Filled.BarChart),
        PortalDestination("audit_logs", "Audit Logs", Icons.Outlined.History, Icons.Filled.History),
        PortalDestination("settings", "Settings", Icons.Outlined.Settings, Icons.Filled.Settings, true)
    )
    UserRole.TEACHER -> listOf(
        PortalDestination("dashboard", "Dashboard", Icons.Outlined.Dashboard, Icons.Filled.Dashboard, true),
        PortalDestination("my_students", "Students", Icons.Outlined.School, Icons.Filled.School, true),
        PortalDestination("schedule", "Schedule", Icons.Outlined.Schedule, Icons.Filled.Schedule, true),
        PortalDestination("chat", "Chat", Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat, true),
        PortalDestination("calendar", "Calendar", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
        PortalDestination("homework", "Homework", Icons.Outlined.Grading, Icons.Filled.Grading),
        PortalDestination("attendance", "Attendance", Icons.Outlined.FactCheck, Icons.Filled.FactCheck),
        PortalDestination("history", "Session History", Icons.Outlined.History, Icons.Filled.History),
        PortalDestination("announcements", "Announcements", Icons.Outlined.Campaign, Icons.Filled.Campaign),
        PortalDestination("notifications", "Notifications", Icons.Outlined.Notifications, Icons.Filled.Notifications),
        PortalDestination("help", "Help Desk", Icons.Outlined.SupportAgent, Icons.Filled.SupportAgent),
        PortalDestination("profile", "Profile", Icons.Outlined.Person, Icons.Filled.Person, true)
    )
    UserRole.STUDENT -> listOf(
        PortalDestination("dashboard", "Dashboard", Icons.Outlined.Dashboard, Icons.Filled.Dashboard, true),
        PortalDestination("classes", "Classes", Icons.Outlined.Schedule, Icons.Filled.Schedule, true),
        PortalDestination("chat", "Chat", Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat, true),
        PortalDestination("homework", "Homework", Icons.Outlined.Grading, Icons.Filled.Grading, true),
        PortalDestination("calendar", "My Calendar", Icons.Outlined.CalendarMonth, Icons.Filled.CalendarMonth),
        PortalDestination("progress", "My Progress", Icons.Outlined.BarChart, Icons.Filled.BarChart),
        PortalDestination("history", "Session History", Icons.Outlined.History, Icons.Filled.History),
        PortalDestination("announcements", "Announcements", Icons.Outlined.Campaign, Icons.Filled.Campaign),
        PortalDestination("notifications", "Notifications", Icons.Outlined.Notifications, Icons.Filled.Notifications),
        PortalDestination("help", "Help Desk", Icons.Outlined.SupportAgent, Icons.Filled.SupportAgent),
        PortalDestination("profile", "Profile", Icons.Outlined.Person, Icons.Filled.Person, true)
    )
}
