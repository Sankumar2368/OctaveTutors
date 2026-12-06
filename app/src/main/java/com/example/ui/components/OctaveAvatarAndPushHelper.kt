package com.example.ui.components

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.Base64
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Star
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.NotificationItem
import com.example.data.model.UserAccount
import com.example.data.model.UserAvailability
import com.example.data.model.UserRole
import com.example.data.model.allSupportedTimeZones
import com.example.data.model.formatRelativeLastActive
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveAmberBg
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveEmeraldBg
import com.example.ui.theme.OctaveSky
import com.example.ui.theme.OctaveSkyBg
import java.io.ByteArrayOutputStream

object OctavePushNotificationHelper {
    private const val CHANNEL_ID = "octave_tutors_push_alerts"
    private const val CHANNEL_NAME = "Octave Tutors Class & Portal Alerts"
    private val notifiedIds = mutableSetOf<String>()
    private var initialBatchSeeded = false

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Real-time class scheduling, feedback, homework, and account notifications."
            }
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.createNotificationChannel(channel)
        }
    }

    fun onNotificationsUpdated(context: Context, notifications: List<NotificationItem>) {
        ensureChannel(context)
        val unread = notifications.filter { !it.read && it.id.isNotBlank() }
        if (!initialBatchSeeded) {
            initialBatchSeeded = true
            // Seed existing notification IDs on initial launch, and notify the newest unread if recent
            unread.drop(1).forEach { notifiedIds.add(it.id) }
            unread.firstOrNull()?.let { latest ->
                if (notifiedIds.add(latest.id)) {
                    postSystemNotification(context, latest)
                }
            }
            return
        }
        unread.forEach { item ->
            if (notifiedIds.add(item.id)) {
                postSystemNotification(context, item)
            }
        }
    }

    private fun postSystemNotification(context: Context, item: NotificationItem) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        runCatching {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                item.id.hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(item.title)
                .setContentText(item.message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(item.message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
            NotificationManagerCompat.from(context).notify(item.id.hashCode(), notification)
        }
    }
}

/**
 * Requirement 15: Decode & compress an image URI from the zero-permission Android Photo Picker
 * into a compact Base64 JPEG thumbnail (~8-18 KB) suitable for Firestore profile storage.
 */
fun encodeImageUriToCompactBase64(context: Context, uri: Uri): String? {
    return runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val original = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
        val targetSize = 160
        val ratio = minOf(
            targetSize.toFloat() / original.width.coerceAtLeast(1),
            targetSize.toFloat() / original.height.coerceAtLeast(1)
        )
        val width = (original.width * ratio).toInt().coerceAtLeast(48)
        val height = (original.height * ratio).toInt().coerceAtLeast(48)
        val scaled = Bitmap.createScaledBitmap(original, width, height, true)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

@Composable
fun UserAvatar(
    fullName: String,
    photoBase64: String?,
    size: Dp = 46.dp,
    showOnlineDot: Boolean = false,
    isOnline: Boolean = false,
    modifier: Modifier = Modifier
) {
    val decodedBitmap = remember(photoBase64) {
        if (photoBase64.isNullOrBlank()) null
        else runCatching {
            val clean = photoBase64.substringAfter("base64,", photoBase64)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
        }.getOrNull()
    }

    Box(modifier = modifier.size(size)) {
        if (decodedBitmap != null) {
            Image(
                bitmap = decodedBitmap,
                contentDescription = fullName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), CircleShape)
            )
        } else {
            val initials = fullName.trim()
                .split(" ")
                .filter { it.isNotBlank() }
                .take(2)
                .joinToString("") { it.take(1).uppercase() }
                .ifBlank { "OT" }

            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = initials,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (showOnlineDot) {
            Box(
                modifier = Modifier
                    .size(13.dp)
                    .align(Alignment.BottomEnd)
                    .clip(CircleShape)
                    .background(if (isOnline) OctaveEmerald else Color(0xFF94A3B8))
                    .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
            )
        }
    }
}

/**
 * Requirement 18: Live availability card shown inside the scheduling dialog so the scheduler
 * sees the counterpart's (or both Teacher & Student's) availability slots and time zone.
 */
@Composable
fun AvailabilitySummaryBox(
    label: String,
    userName: String,
    userTimeZone: String,
    availability: UserAvailability?,
    isSlotInsideAvailability: Boolean = true,
    modifier: Modifier = Modifier
) {
    val bgColor = if (isSlotInsideAvailability) OctaveSkyBg else OctaveAmberBg
    val accentColor = if (isSlotInsideAvailability) OctaveSky else OctaveAmber
    val effectiveTz = availability?.timeZone?.ifBlank { userTimeZone } ?: userTimeZone

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = bgColor,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Outlined.Schedule,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "$label: $userName",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                StatusPill(
                    text = effectiveTz,
                    tone = if (isSlotInsideAvailability) "SCHEDULED" else "PENDING_CONFIRMATION"
                )
            }
            Spacer(Modifier.height(4.dp))
            if (availability != null) {
                Text(
                    text = "Mon–Fri: ${availability.monday} • Sat: ${availability.saturday} • Sun: ${availability.sunday}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = "Default hours: Mon–Fri 15:00–21:00 • Sat 10:00–14:00 ($effectiveTz)",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!isSlotInsideAvailability) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "⚠ Selected slot is outside $userName's availability. Scheduling requires override & confirmation from both Teacher and Student.",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = OctaveAmber
                )
            }
        }
    }
}

/**
 * Requirement 10, 13, 14, 16, 20:
 * Reusable Profile Modal for viewing and (when permitted) editing a Teacher or Student profile.
 * - Students viewing a Teacher see: photo, rating out of 5, city, subject expertise, bio,
 *   Email button, and Call button (when teacher has added phone number and allowed students to see).
 * - Admin & Teachers viewing a Student see full student profile; Admin can edit any profile,
 *   and Teacher can edit Student profile when `canEdit` is true.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UserProfileModalDialog(
    targetUser: UserAccount,
    viewerRole: UserRole,
    canEdit: Boolean,
    onDismiss: () -> Unit,
    onSaveEdits: ((
        fullName: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        phoneNumber: String?,
        address: String?,
        city: String?,
        sharePhoneWithStudents: Boolean?,
        preferredTimeZone: String
    ) -> Unit)? = null
) {
    val context = LocalContext.current
    var isEditing by remember { mutableStateOf(false) }

    var fullName by remember(targetUser) { mutableStateOf(targetUser.fullName) }
    var parentEmail by remember(targetUser) { mutableStateOf(targetUser.parentEmail.orEmpty()) }
    var courseInterest by remember(targetUser) { mutableStateOf(targetUser.courseInterest.orEmpty()) }
    var subjectExpertise by remember(targetUser) { mutableStateOf(targetUser.subjectExpertise.orEmpty()) }
    var bio by remember(targetUser) { mutableStateOf(targetUser.bio.orEmpty()) }
    var phoneNumber by remember(targetUser) { mutableStateOf(targetUser.phoneNumber.orEmpty()) }
    var city by remember(targetUser) { mutableStateOf(targetUser.city.orEmpty()) }
    var address by remember(targetUser) { mutableStateOf(targetUser.address.orEmpty()) }
    var sharePhone by remember(targetUser) { mutableStateOf(targetUser.sharePhoneWithStudents) }
    var preferredTz by remember(targetUser) { mutableStateOf(targetUser.preferredTimeZone) }

    val timeZones = remember(targetUser.preferredTimeZone) {
        allSupportedTimeZones(listOf(targetUser.preferredTimeZone))
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatar(
                    fullName = targetUser.fullName,
                    photoBase64 = targetUser.photoBase64,
                    size = 52.dp,
                    showOnlineDot = viewerRole == UserRole.ADMIN,
                    isOnline = targetUser.onlineStatus
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = targetUser.fullName,
                            style = MaterialTheme.typography.titleMedium
                        )
                        VerifiedRoleBadge(role = targetUser.roleEnum, status = targetUser.status)
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusPill(text = targetUser.role, tone = targetUser.role)
                        if (targetUser.roleEnum == UserRole.TEACHER) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = OctaveAmberBg
                            ) {
                                Text(
                                    text = targetUser.formattedRatingOutOf5,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = OctaveAmber,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isEditing) {
                    // View mode
                    if (viewerRole == UserRole.ADMIN) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (targetUser.onlineStatus) OctaveEmeraldBg else MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = formatRelativeLastActive(targetUser.lastActiveEpochMillis, targetUser.onlineStatus),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = if (targetUser.onlineStatus) OctaveEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    ProfileInfoRow(icon = Icons.Outlined.Email, label = "Email", value = targetUser.email)
                    ProfileInfoRow(icon = Icons.Outlined.Public, label = "Time Zone", value = targetUser.preferredTimeZone)

                    if (!targetUser.city.isNullOrBlank()) {
                        ProfileInfoRow(icon = Icons.Outlined.LocationOn, label = "City", value = targetUser.city)
                    }

                    // Show phone if Admin/Teacher OR if Student viewing a Teacher who enabled sharePhoneWithStudents
                    val canSeePhone = viewerRole == UserRole.ADMIN ||
                            (viewerRole == UserRole.TEACHER && targetUser.roleEnum == UserRole.STUDENT) ||
                            (viewerRole == UserRole.STUDENT && targetUser.roleEnum == UserRole.TEACHER && targetUser.sharePhoneWithStudents)

                    if (canSeePhone && !targetUser.phoneNumber.isNullOrBlank()) {
                        ProfileInfoRow(icon = Icons.Outlined.Call, label = "Phone", value = targetUser.phoneNumber)
                    }

                    if (viewerRole != UserRole.STUDENT && !targetUser.address.isNullOrBlank()) {
                        ProfileInfoRow(icon = Icons.Outlined.LocationOn, label = "Address", value = targetUser.address)
                    }

                    if (targetUser.roleEnum == UserRole.TEACHER) {
                        ProfileInfoRow(
                            icon = Icons.Outlined.Star,
                            label = "Teacher Rating",
                            value = "${targetUser.formattedRatingOutOf5} (${targetUser.ratingCount} student review(s))"
                        )
                        if (!targetUser.subjectExpertise.isNullOrBlank()) {
                            ProfileInfoRow(
                                icon = Icons.Outlined.Person,
                                label = "Subject Expertise",
                                value = targetUser.subjectExpertise
                            )
                        }
                    } else if (targetUser.roleEnum == UserRole.STUDENT) {
                        if (!targetUser.courseInterest.isNullOrBlank()) {
                            ProfileInfoRow(
                                icon = Icons.Outlined.Person,
                                label = "Course Interest",
                                value = targetUser.courseInterest
                            )
                        }
                        if (!targetUser.parentEmail.isNullOrBlank()) {
                            ProfileInfoRow(
                                icon = Icons.Outlined.Email,
                                label = "Parent / Guardian Email",
                                value = targetUser.parentEmail
                            )
                        }
                    }

                    if (!targetUser.bio.isNullOrBlank()) {
                        Text(
                            text = "About / Notes",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = targetUser.bio,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    // Action buttons: Email & Call (Req 16)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (targetUser.email.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_SENDTO).apply {
                                            data = Uri.parse("mailto:${targetUser.email}")
                                            putExtra(Intent.EXTRA_SUBJECT, "Octave Tutors Inquiry")
                                        }
                                        context.startActivity(intent)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.Email, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Email ${targetUser.role.lowercase().replaceFirstChar { it.uppercase() }}")
                            }
                        }

                        if (canSeePhone && !targetUser.phoneNumber.isNullOrBlank()) {
                            Button(
                                onClick = {
                                    runCatching {
                                        val intent = Intent(Intent.ACTION_DIAL).apply {
                                            data = Uri.parse("tel:${targetUser.phoneNumber}")
                                        }
                                        context.startActivity(intent)
                                    }
                                },
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Outlined.Call, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Call ${targetUser.phoneNumber}")
                            }
                        }
                    }
                } else {
                    // Edit mode (Admin or authorized Teacher editing Student profile)
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Full Name *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    SelectorDropdown(
                        label = "Time Zone",
                        selectedLabel = preferredTz,
                        options = timeZones,
                        optionLabel = { it },
                        onSelect = { preferredTz = it }
                    )
                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { phoneNumber = it },
                        label = { Text("Phone Number (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = city,
                        onValueChange = { city = it },
                        label = { Text("City (Optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = address,
                        onValueChange = { address = it },
                        label = { Text("Address (Optional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (targetUser.roleEnum == UserRole.STUDENT) {
                        OutlinedTextField(
                            value = parentEmail,
                            onValueChange = { parentEmail = it },
                            label = { Text("Parent / Guardian Email") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = courseInterest,
                            onValueChange = { courseInterest = it },
                            label = { Text("Course Interest") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else if (targetUser.roleEnum == UserRole.TEACHER) {
                        OutlinedTextField(
                            value = subjectExpertise,
                            onValueChange = { subjectExpertise = it },
                            label = { Text("Subject Expertise") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = sharePhone, onCheckedChange = { sharePhone = it })
                            Text(
                                text = "Allow students to see phone number & call",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { bio = it },
                        label = { Text("Bio / Notes") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            if (canEdit && onSaveEdits != null) {
                if (!isEditing) {
                    Button(onClick = { isEditing = true }) {
                        Text("Edit Profile")
                    }
                } else {
                    Button(
                        onClick = {
                            onSaveEdits(
                                fullName,
                                parentEmail,
                                courseInterest,
                                subjectExpertise,
                                bio,
                                phoneNumber,
                                address,
                                city,
                                sharePhone,
                                preferredTz
                            )
                            isEditing = false
                            onDismiss()
                        },
                        enabled = fullName.trim().length >= 2
                    ) {
                        Text("Save Changes")
                    }
                }
            } else {
                Button(onClick = onDismiss) {
                    Text("Close")
                }
            }
        },
        dismissButton = {
            if (isEditing) {
                TextButton(onClick = { isEditing = false }) { Text("Cancel Edit") }
            } else if (canEdit) {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

@Composable
private fun ProfileInfoRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Column {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
