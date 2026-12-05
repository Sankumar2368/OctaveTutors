package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.model.HelpRequest
import com.example.data.model.TeacherStudentAssignment
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FilterChipBar
import com.example.ui.components.OctaveCard
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.components.VerifiedRoleBadge
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveEmeraldBg
import com.example.ui.theme.OctaveNavy800
import com.example.ui.viewmodel.OctaveDashboardState
import com.example.ui.viewmodel.OctaveViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PairedChatScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    val role = account.roleEnum
    val availablePairs = remember(state.assignments, account.uid, role) {
        state.assignments.filter { asg ->
            asg.status == "ACTIVE" && when (role) {
                UserRole.ADMIN -> true
                UserRole.TEACHER -> asg.teacherId == account.uid
                UserRole.STUDENT -> asg.studentId == account.uid
            }
        }
    }

    var selectedAssignmentId by remember { mutableStateOf(availablePairs.firstOrNull()?.id) }
    LaunchedEffect(availablePairs) {
        if (selectedAssignmentId == null || availablePairs.none { it.id == selectedAssignmentId }) {
            selectedAssignmentId = availablePairs.firstOrNull()?.id
        }
    }

    val activeAssignment: TeacherStudentAssignment? = availablePairs.firstOrNull { it.id == selectedAssignmentId }
    val threadMessages = remember(state.chatMessages, activeAssignment?.id) {
        if (activeAssignment == null) emptyList()
        else state.chatMessages
            .filter { it.assignmentId == activeAssignment.id }
            .sortedBy { it.createdAt?.toDate()?.time ?: Long.MAX_VALUE }
    }
    var draft by remember { mutableStateOf("") }
    val timeFormatter = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = if (role == UserRole.ADMIN) "Paired Chat Oversight" else "Paired Messages",
            subtitle = when (role) {
                UserRole.ADMIN -> "Review or join active teacher–student academic threads"
                UserRole.TEACHER -> "Direct messaging with your assigned students"
                UserRole.STUDENT -> "Direct messaging with your assigned tutor"
            }
        )

        if (availablePairs.isEmpty()) {
            EmptyStateCard(
                icon = Icons.AutoMirrored.Outlined.Chat,
                title = "No active chat pairings yet",
                description = when (role) {
                    UserRole.ADMIN -> "Pair a teacher and student in Enrollments & Assignments to unlock their dedicated chat thread."
                    UserRole.TEACHER -> "Once the administrator pairs students with you, private course chats will appear here."
                    UserRole.STUDENT -> "Once the administrator assigns your tutor, you can message them directly here."
                }
            )
            return
        }

        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            SelectorDropdown(
                label = "Active Conversation Thread",
                selectedLabel = activeAssignment?.let { formatPairLabel(it, role) } ?: "Select conversation",
                options = availablePairs,
                optionLabel = { formatPairLabel(it, role) },
                onSelect = { selectedAssignmentId = it.id }
            )

            activeAssignment?.let { pair ->
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(pair.courseName, style = MaterialTheme.typography.titleSmall)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Tutor: ${pair.teacherName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            VerifiedRoleBadge(role = UserRole.TEACHER)
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Student: ${pair.studentName}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            VerifiedRoleBadge(role = UserRole.STUDENT)
                        }
                    }
                    StatusPill(text = "${threadMessages.size} msg", tone = "SCHEDULED")
                }
            }
        }

        OctaveCard(modifier = Modifier.fillMaxWidth()) {
            if (threadMessages.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Chat,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "No messages yet in this thread",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Text(
                        "Send a quick note about upcoming classes, practice goals, or homework.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    threadMessages.forEach { msg ->
                        val isMe = msg.senderUid == account.uid
                        val msgRole = runCatching { UserRole.valueOf(msg.senderRole) }.getOrDefault(UserRole.STUDENT)
                        val ts = msg.createdAt?.toDate()?.let { timeFormatter.format(it) } ?: "Just now"

                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = if (isMe) Alignment.CenterEnd else Alignment.CenterStart
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = if (isMe) 16.dp else 4.dp,
                                    bottomEnd = if (isMe) 4.dp else 16.dp
                                ),
                                color = if (isMe) OctaveNavy800 else MaterialTheme.colorScheme.surfaceVariant,
                                modifier = Modifier.widthIn(max = 320.dp)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = if (isMe) "You" else msg.senderName,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = if (isMe) Color.White else MaterialTheme.colorScheme.onSurface
                                        )
                                        if (!isMe) {
                                            VerifiedRoleBadge(role = msgRole)
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = msg.body,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = if (isMe) Color.White else MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = ts,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isMe) Color.White.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { if (it.length <= 1500) draft = it },
                    placeholder = { Text("Write a message...") },
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_message_input")
                )
                Button(
                    onClick = {
                        val pair = activeAssignment ?: return@Button
                        val trimmed = draft.trim()
                        if (trimmed.isNotEmpty()) {
                            viewModel.sendChatMessage(pair, trimmed)
                            draft = ""
                        }
                    },
                    enabled = activeAssignment != null && draft.trim().isNotEmpty(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .testTag("chat_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send message", modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

private fun formatPairLabel(pair: TeacherStudentAssignment, role: UserRole): String = when (role) {
    UserRole.ADMIN -> "${pair.teacherName} ↔ ${pair.studentName} (${pair.courseName})"
    UserRole.TEACHER -> "${pair.studentName} — ${pair.courseName}"
    UserRole.STUDENT -> "${pair.teacherName} — ${pair.courseName}"
}

@Composable
fun HelpDeskScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    val isAdmin = account.roleEnum == UserRole.ADMIN
    var statusFilter by remember { mutableStateOf("ALL") }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var replyTarget by remember { mutableStateOf<HelpRequest?>(null) }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy • HH:mm", Locale.US) }

    val filtered = remember(state.helpRequests, statusFilter) {
        state.helpRequests.filter { statusFilter == "ALL" || it.status == statusFilter }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = if (isAdmin) "Help Desk Inbox" else "Help & Support",
            subtitle = if (isAdmin) {
                "${state.helpRequests.count { it.status == "OPEN" }} open ticket(s) from teachers & students"
            } else {
                "Send a private message directly to the Octave Tutors team"
            }
        )

        if (!isAdmin) {
            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Text("Contact Octave Tutors Support", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Need help with schedules, credited hours, availability, or courses? Submit a private message below and the administration team will reply right inside this screen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = subject,
                    onValueChange = { if (it.length <= 150) subject = it },
                    label = { Text("Subject *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("help_subject_input")
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = message,
                    onValueChange = { if (it.length <= 2000) message = it },
                    label = { Text("How can we help? *") },
                    minLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("help_message_input")
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = {
                        viewModel.submitHelpRequest(subject, message)
                        subject = ""
                        message = ""
                    },
                    enabled = subject.trim().length >= 2 && message.trim().length >= 4 && !state.isBusy,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("submit_help_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Send Private Message to Admin")
                }
            }
        }

        FilterChipBar(
            options = listOf("ALL", "OPEN", "RESOLVED"),
            selected = statusFilter,
            onSelect = { statusFilter = it }
        )

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.SupportAgent,
                title = if (isAdmin) "No help tickets in this view" else "No support messages yet",
                description = if (isAdmin) {
                    "Private support requests submitted by teachers and students will appear here."
                } else {
                    "Your submitted help requests and admin replies will appear here."
                }
            )
        } else {
            filtered.forEach { ticket ->
                val senderRole = runCatching { UserRole.valueOf(ticket.senderRole) }.getOrDefault(UserRole.STUDENT)
                val ts = ticket.createdAt?.toDate()?.let { dateFormatter.format(it) } ?: "Recently"

                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(ticket.subject, style = MaterialTheme.typography.titleMedium)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = if (isAdmin) "${ticket.senderName} • $ts" else ts,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isAdmin) {
                                    VerifiedRoleBadge(role = senderRole)
                                }
                            }
                        }
                        StatusPill(text = ticket.status)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(ticket.message, style = MaterialTheme.typography.bodyMedium)

                    if (!ticket.adminReply.isNullOrBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Surface(
                            color = OctaveEmeraldBg,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    "Octave Tutors Support Reply",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = OctaveEmerald
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(ticket.adminReply, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }

                    if (isAdmin) {
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = { replyTarget = ticket },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("reply_help_${ticket.id}")
                            ) {
                                Text(if (ticket.adminReply.isNullOrBlank()) "Reply" else "Update Reply")
                            }
                            if (ticket.status == "OPEN") {
                                OutlinedButton(
                                    onClick = {
                                        viewModel.replyToHelpRequest(
                                            ticket,
                                            ticket.adminReply ?: "Marked resolved by administration.",
                                            resolve = true
                                        )
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Mark Resolved")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    replyTarget?.let { ticket ->
        var replyText by remember(ticket.id) { mutableStateOf(ticket.adminReply.orEmpty()) }
        var markResolved by remember(ticket.id) { mutableStateOf(true) }

        AlertDialog(
            onDismissRequest = { replyTarget = null },
            title = { Text("Reply to ${ticket.senderName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Subject: ${ticket.subject}",
                        style = MaterialTheme.typography.labelLarge
                    )
                    Text(
                        ticket.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = replyText,
                        onValueChange = { if (it.length <= 2000) replyText = it },
                        label = { Text("Admin Reply *") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = markResolved, onCheckedChange = { markResolved = it })
                        Text("Mark ticket as Resolved", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.replyToHelpRequest(ticket, replyText, markResolved)
                        replyTarget = null
                    },
                    enabled = replyText.trim().length >= 2
                ) { Text("Send Reply") }
            },
            dismissButton = {
                TextButton(onClick = { replyTarget = null }) { Text("Cancel") }
            }
        )
    }
}
