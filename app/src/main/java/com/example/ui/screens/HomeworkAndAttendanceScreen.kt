package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Grading
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.model.AttendanceRecord
import com.example.data.model.AttendanceStatus
import com.example.data.model.ClassSession
import com.example.data.model.DEFAULT_TIMEZONE
import com.example.data.model.Homework
import com.example.data.model.SessionNote
import com.example.data.model.UnderstandingLevel
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FilterChipBar
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveSearchBar
import com.example.ui.components.SectionHeader
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveEmerald
import com.example.ui.viewmodel.OctaveDashboardState
import com.example.ui.viewmodel.OctaveViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

@Composable
fun HomeworkManagementScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel,
    initialFilter: String? = null
) {
    val role = account.roleEnum
    var search by remember { mutableStateOf("") }
    var statusFilter by remember { mutableStateOf(initialFilter ?: "ALL") }
    LaunchedEffect(initialFilter) {
        if (!initialFilter.isNullOrBlank()) {
            statusFilter = initialFilter
        }
    }
    var showCreateDialog by remember { mutableStateOf(false) }
    var submitTarget by remember { mutableStateOf<Homework?>(null) }
    var reviewTarget by remember { mutableStateOf<Homework?>(null) }

    val filtered = state.homework.filter { hw ->
        val q = search.trim().lowercase()
        val matchesQ = q.isBlank() ||
            hw.title.lowercase().contains(q) ||
            hw.courseName.lowercase().contains(q) ||
            hw.studentName.lowercase().contains(q) ||
            hw.teacherName.lowercase().contains(q)
        val matchesS = statusFilter == "ALL" || hw.status == statusFilter
        matchesQ && matchesS
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = if (role == UserRole.STUDENT) "My Homework" else "Homework & Submissions",
            subtitle = "${state.homework.size} total • ${state.homework.count { it.status == "SUBMITTED" }} awaiting review",
            actionLabel = if (role != UserRole.STUDENT) "Assign" else null,
            actionTestTag = "assign_homework_button",
            onAction = if (role != UserRole.STUDENT) ({ showCreateDialog = true }) else null
        )

        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Search homework by title, course, or student...")
        FilterChipBar(
            options = listOf("ALL", "ASSIGNED", "SUBMITTED", "REVISION_REQUIRED", "COMPLETED", "OVERDUE"),
            selected = statusFilter,
            onSelect = { statusFilter = it }
        )

        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.Grading,
                title = "No homework items found",
                description = if (role == UserRole.STUDENT) "Assigned tasks from your teachers will appear here." else "Create homework tasks for your assigned students and review submissions.",
                actionLabel = if (role != UserRole.STUDENT) "Assign Homework" else null,
                onAction = if (role != UserRole.STUDENT) ({ showCreateDialog = true }) else null
            )
        } else {
            filtered.forEach { hw ->
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(hw.title, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${hw.courseName} • Due ${hw.dueDate}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        StatusPill(text = hw.status)
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Teacher: ${hw.teacherName}  •  Student: ${hw.studentName}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    if (hw.instructions.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(hw.instructions, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (!hw.submissionFileName.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                            Spacer(Modifier.width(4.dp))
                            Text(
                                "Submission: ${hw.submissionFileName}" +
                                    if (!hw.submissionDriveFileId.isNullOrBlank()) " (Private Drive Synced)" else "",
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                        if (!hw.submissionNotes.isNullOrBlank()) {
                            Text("Student Note: ${hw.submissionNotes}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (hw.marks != null || !hw.teacherFeedback.isNullOrBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Score: ${hw.marks ?: "-"} / ${hw.maxMarks}" +
                                if (!hw.teacherFeedback.isNullOrBlank()) " • Feedback: ${hw.teacherFeedback}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = OctaveEmerald
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (role == UserRole.STUDENT && hw.status != "COMPLETED") {
                            Button(
                                onClick = { submitTarget = hw },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("submit_hw_${hw.id}")
                            ) {
                                Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (hw.status == "REVISION_REQUIRED") "Resubmit" else "Submit Homework")
                            }
                        }
                        if (role != UserRole.STUDENT) {
                            Button(
                                onClick = { reviewTarget = hw },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("review_hw_${hw.id}")
                            ) {
                                Text("Grade & Feedback")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateHomeworkDialog(
            account = account,
            state = state,
            onDismiss = { showCreateDialog = false },
            onCreate = { title, instructions, courseId, courseName, teacherId, teacherName, studentId, studentName, dueDate, maxMarks, attachmentName ->
                viewModel.assignHomework(
                    title = title,
                    instructions = instructions,
                    courseId = courseId,
                    courseName = courseName,
                    teacherId = teacherId,
                    teacherName = teacherName,
                    studentId = studentId,
                    studentName = studentName,
                    dueDate = dueDate,
                    maxMarks = maxMarks,
                    attachmentName = attachmentName
                )
                showCreateDialog = false
            }
        )
    }

    submitTarget?.let { hw ->
        StudentSubmitHomeworkDialog(
            homework = hw,
            maxFileSizeMb = state.settings.homeworkMaxFileSizeMb,
            onDismiss = { submitTarget = null },
            onSubmit = { fileName, mimeType, bytes, notes ->
                viewModel.submitHomeworkWithFile(hw, fileName, mimeType, bytes, notes)
                submitTarget = null
            }
        )
    }

    reviewTarget?.let { hw ->
        TeacherReviewHomeworkDialog(
            homework = hw,
            onDismiss = { reviewTarget = null },
            onSave = { status, marks, feedback ->
                viewModel.reviewHomework(hw, status, marks, feedback)
                reviewTarget = null
            }
        )
    }
}

@Composable
private fun CreateHomeworkDialog(
    account: UserAccount,
    state: OctaveDashboardState,
    onDismiss: () -> Unit,
    onCreate: (String, String, String, String, String, String, String, String, String, Long, String?) -> Unit
) {
    val isAdmin = account.roleEnum == UserRole.ADMIN
    val assignments = state.assignments.filter { it.status == "ACTIVE" && (isAdmin || it.teacherId == account.uid) }
    var selected by remember { mutableStateOf(assignments.firstOrNull()) }
    var title by remember { mutableStateOf("") }
    var instructions by remember { mutableStateOf("") }
    val defaultDue = remember {
        val cal = Calendar.getInstance(TimeZone.getTimeZone(DEFAULT_TIMEZONE))
        cal.add(Calendar.DAY_OF_MONTH, 4)
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cal.time)
    }
    var dueDate by remember { mutableStateOf(defaultDue) }
    var maxMarks by remember { mutableStateOf("100") }
    var attachmentName by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign Homework") },
        text = {
            if (assignments.isEmpty()) {
                Text("No active teacher-student assignments found.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SelectorDropdown(
                        label = "Student & Course",
                        selectedLabel = selected?.let { "${it.studentName} — ${it.courseName}" } ?: "Select",
                        options = assignments,
                        optionLabel = { "${it.studentName} — ${it.courseName} (${it.teacherName})" },
                        onSelect = { selected = it }
                    )
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Homework Title *") }, singleLine = true)
                    OutlinedTextField(value = instructions, onValueChange = { instructions = it }, label = { Text("Instructions") }, maxLines = 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = dueDate, onValueChange = { dueDate = it }, label = { Text("Due YYYY-MM-DD") }, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = maxMarks, onValueChange = { maxMarks = it.filter { c -> c.isDigit() } }, label = { Text("Max Marks") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = attachmentName, onValueChange = { attachmentName = it }, label = { Text("Reference Sheet Name (Optional)") }, singleLine = true)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val asg = selected ?: return@Button
                    onCreate(
                        title,
                        instructions,
                        asg.courseId,
                        asg.courseName,
                        asg.teacherId,
                        asg.teacherName,
                        asg.studentId,
                        asg.studentName,
                        dueDate.trim(),
                        maxMarks.toLongOrNull() ?: 100L,
                        attachmentName.takeIf { it.isNotBlank() }
                    )
                },
                enabled = selected != null && title.trim().length >= 2 && dueDate.length == 10
            ) { Text("Assign") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun StudentSubmitHomeworkDialog(
    homework: Homework,
    maxFileSizeMb: Long,
    onDismiss: () -> Unit,
    onSubmit: (String, String, ByteArray?, String) -> Unit
) {
    val context = LocalContext.current
    var selectedName by remember { mutableStateOf("") }
    var selectedMime by remember { mutableStateOf("") }
    var selectedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var notes by remember { mutableStateOf("") }

    // Zero-permission SAF document picker (Google Play Policy compliant)
    val docLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedName = queryDisplayName(context, uri) ?: "homework_submission"
            selectedMime = context.contentResolver.getType(uri) ?: "application/pdf"
            selectedBytes = try {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } catch (_: Exception) { null }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Submit: ${homework.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Accepted formats: PDF, JPG, PNG, DOC, DOCX (max ${maxFileSizeMb} MB). Stored privately without public links.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        docLauncher.launch(
                            arrayOf(
                                "application/pdf",
                                "image/jpeg",
                                "image/png",
                                "application/msword",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                            )
                        )
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (selectedName.isBlank()) "Choose File (PDF / Image / Doc)" else selectedName)
                }
                if (selectedBytes != null) {
                    Text(
                        "Selected: $selectedName (${(selectedBytes!!.size / 1024).coerceAtLeast(1)} KB)",
                        style = MaterialTheme.typography.labelSmall,
                        color = OctaveEmerald
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Submission Notes (Optional)") },
                    minLines = 2
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val fName = selectedName.ifBlank { "notes_submission.txt" }
                    val mime = selectedMime.ifBlank { "application/pdf" }
                    onSubmit(fName, mime, selectedBytes, notes)
                },
                enabled = selectedName.isNotBlank() || notes.isNotBlank()
            ) { Text("Submit") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun TeacherReviewHomeworkDialog(
    homework: Homework,
    onDismiss: () -> Unit,
    onSave: (String, Long?, String) -> Unit
) {
    var status by remember { mutableStateOf(if (homework.status == "COMPLETED") "COMPLETED" else "COMPLETED") }
    var marks by remember { mutableStateOf(homework.marks?.toString().orEmpty()) }
    var feedback by remember { mutableStateOf(homework.teacherFeedback.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review: ${homework.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Student: ${homework.studentName}", style = MaterialTheme.typography.bodySmall)
                FilterChipBar(
                    options = listOf("COMPLETED", "REVISION_REQUIRED", "UNDER_REVIEW"),
                    selected = status,
                    onSelect = { status = it }
                )
                OutlinedTextField(
                    value = marks,
                    onValueChange = { marks = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Marks (out of ${homework.maxMarks})") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = feedback,
                    onValueChange = { feedback = it },
                    label = { Text("Teacher Feedback") },
                    minLines = 3
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(status, marks.toLongOrNull(), feedback) }) { Text("Save Review") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun AttendanceScreen(
    account: UserAccount,
    state: OctaveDashboardState,
    viewModel: OctaveViewModel
) {
    var search by remember { mutableStateOf("") }
    val filtered = state.attendance.filter { rec ->
        val q = search.trim().lowercase()
        q.isBlank() ||
            rec.studentName.lowercase().contains(q) ||
            rec.courseName.lowercase().contains(q) ||
            rec.sessionTitle.lowercase().contains(q)
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionHeader(
            title = "Attendance Records",
            subtitle = "${state.attendance.size} recorded session(s)"
        )
        OctaveSearchBar(query = search, onQueryChange = { search = it }, placeholder = "Search attendance by student, course, or session...")
        if (filtered.isEmpty()) {
            EmptyStateCard(
                icon = Icons.Outlined.FactCheck,
                title = "No attendance recorded yet",
                description = "Teachers and Admins can record attendance directly from any class session card."
            )
        } else {
            filtered.forEach { rec ->
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rec.sessionTitle, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${rec.courseName} • ${rec.sessionDate}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Student: ${rec.studentName} • Teacher: ${rec.teacherName}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (!rec.remarks.isNullOrBlank()) {
                                Text("Remarks: ${rec.remarks}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        StatusPill(text = rec.status)
                    }
                }
            }
        }
    }
}

@Composable
fun RecordAttendanceDialog(
    session: ClassSession,
    existing: AttendanceRecord?,
    onDismiss: () -> Unit,
    onSave: (String, String?) -> Unit
) {
    var status by remember { mutableStateOf(existing?.status ?: AttendanceStatus.PRESENT.name) }
    var remarks by remember { mutableStateOf(existing?.remarks.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Attendance — ${session.studentName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${session.title} (${session.sessionDate})", style = MaterialTheme.typography.bodySmall)
                FilterChipBar(
                    options = AttendanceStatus.entries.map { it.name },
                    selected = status,
                    onSelect = { status = it }
                )
                OutlinedTextField(
                    value = remarks,
                    onValueChange = { remarks = it },
                    label = { Text("Remarks (Optional)") },
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(status, remarks.takeIf { it.isNotBlank() }) }) { Text("Save Attendance") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SessionNoteDialog(
    session: ClassSession,
    existing: SessionNote?,
    readOnly: Boolean,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, String, String) -> Unit
) {
    var topicCovered by remember { mutableStateOf(existing?.topicCovered ?: session.topic) }
    var concepts by remember { mutableStateOf(existing?.conceptsExplained.orEmpty()) }
    var understanding by remember { mutableStateOf(existing?.studentUnderstanding ?: UnderstandingLevel.GOOD.name) }
    var improvement by remember { mutableStateOf(existing?.areasForImprovement.orEmpty()) }
    var nextObj by remember { mutableStateOf(existing?.nextSessionObjectives.orEmpty()) }
    var hwRec by remember { mutableStateOf(existing?.homeworkRecommendations.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (readOnly) "Session Notes" else "Post-Session Notes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${session.title} • ${session.sessionDate}", style = MaterialTheme.typography.bodySmall)
                if (readOnly) {
                    if (existing == null) {
                        Text("No teacher notes added for this session yet.")
                    } else {
                        Text("Topic Covered: ${existing.topicCovered}", style = MaterialTheme.typography.bodyMedium)
                        Text("Concepts: ${existing.conceptsExplained}", style = MaterialTheme.typography.bodySmall)
                        Text("Understanding: ${existing.understandingEnum.label}", style = MaterialTheme.typography.bodySmall, color = OctaveEmerald)
                        if (existing.areasForImprovement.isNotBlank()) Text("Areas to Improve: ${existing.areasForImprovement}", style = MaterialTheme.typography.bodySmall)
                        if (existing.nextSessionObjectives.isNotBlank()) Text("Next Objectives: ${existing.nextSessionObjectives}", style = MaterialTheme.typography.bodySmall)
                        if (existing.homeworkRecommendations.isNotBlank()) Text("Homework Recs: ${existing.homeworkRecommendations}", style = MaterialTheme.typography.bodySmall)
                    }
                } else {
                    OutlinedTextField(value = topicCovered, onValueChange = { topicCovered = it }, label = { Text("Topic Covered *") }, singleLine = true)
                    OutlinedTextField(value = concepts, onValueChange = { concepts = it }, label = { Text("Concepts Explained") }, maxLines = 2)
                    FilterChipBar(
                        options = UnderstandingLevel.entries.map { it.name },
                        selected = understanding,
                        onSelect = { understanding = it }
                    )
                    OutlinedTextField(value = improvement, onValueChange = { improvement = it }, label = { Text("Areas Requiring Improvement") }, maxLines = 2)
                    OutlinedTextField(value = nextObj, onValueChange = { nextObj = it }, label = { Text("Next Session Objectives") }, maxLines = 2)
                    OutlinedTextField(value = hwRec, onValueChange = { hwRec = it }, label = { Text("Homework Recommendations") }, maxLines = 2)
                }
            }
        },
        confirmButton = {
            if (!readOnly) {
                Button(
                    onClick = { onSave(topicCovered, concepts, understanding, improvement, nextObj, hwRec) },
                    enabled = topicCovered.trim().length >= 2
                ) { Text("Save Notes") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    } catch (_: Exception) {
        null
    }
}
