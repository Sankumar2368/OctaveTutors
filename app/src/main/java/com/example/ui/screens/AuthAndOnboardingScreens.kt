package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.SupervisorAccount
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.R
import com.example.data.auth.attemptAutoSignIn
import com.example.data.auth.onGoogleSignInClicked
import com.example.data.model.AccountStatus
import com.example.data.model.UserAccount
import com.example.data.model.UserRole
import com.example.data.model.allSupportedTimeZones
import com.example.data.model.detectDeviceTimeZone
import com.example.ui.components.ErrorBanner
import com.example.ui.components.OctaveCard
import com.example.ui.components.OctaveLoveFooter
import com.example.ui.components.SelectorDropdown
import com.example.ui.components.StatusPill
import com.example.ui.components.UserAvatar
import com.example.ui.components.encodeImageUriToCompactBase64
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveEmeraldBg
import com.example.ui.theme.OctaveNavy800
import com.example.ui.theme.OctaveNavy900
import com.example.ui.theme.OctaveRose
import com.example.ui.theme.OctaveSky
import com.example.ui.theme.OctaveSkyBg
import com.example.ui.theme.OctaveViolet600
import com.example.ui.viewmodel.OtpUiState

@Composable
fun AuthScreen(
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val detectedTz = remember { detectDeviceTimeZone() }

    LaunchedEffect(Unit) {
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = onAuthSuccess,
            onUnauthenticated = {},
            scope = scope
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(190.dp)
                    .clip(RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_octave_hero),
                    contentDescription = "Octave Tutors academy banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    OctaveNavy900.copy(alpha = 0.25f),
                                    OctaveNavy900.copy(alpha = 0.88f)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(20.dp)
                ) {
                    Surface(
                        color = OctaveViolet600.copy(alpha = 0.9f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = "ACADEMIC MANAGEMENT PLATFORM",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "OCTAVE TUTORS",
                        style = MaterialTheme.typography.displayMedium,
                        color = Color.White
                    )
                    Text(
                        text = "Unified Admin, Teacher & Student Portal",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f)
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Sign in or Register",
                    style = MaterialTheme.typography.headlineSmall
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Authenticate with Google & Email 6-Digit OTP Verification. If your email already exists (whether pre-created by Admin or signed up via Email OTP), Octave Tutors automatically links your single account so no duplicate account is ever created.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = OctaveSkyBg,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Outlined.Public, contentDescription = null, tint = OctaveSky, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Auto-Detected Device Time Zone: $detectedTz",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = OctaveSky
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                ErrorBanner(message = errorMessage, onDismiss = { errorMessage = null })

                Button(
                    onClick = {
                        isLoading = true
                        errorMessage = null
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = {
                                isLoading = false
                                onAuthSuccess()
                            },
                            onAuthError = { msg ->
                                isLoading = false
                                errorMessage = msg
                            },
                            scope = scope,
                            onAuthCancelled = { isLoading = false }
                        )
                    },
                    enabled = !isLoading,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = OctaveNavy800),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("google_sign_in_button")
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Outlined.Shield, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Continue with Google & Email OTP",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RoleBadgeTile(
                        icon = Icons.Outlined.AdminPanelSettings,
                        title = "Admin",
                        subtitle = "Protected",
                        modifier = Modifier.weight(1f)
                    )
                    RoleBadgeTile(
                        icon = Icons.Outlined.SupervisorAccount,
                        title = "Teacher",
                        subtitle = "OTP + Approval",
                        modifier = Modifier.weight(1f)
                    )
                    RoleBadgeTile(
                        icon = Icons.Outlined.School,
                        title = "Student",
                        subtitle = "OTP + Approval",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Protected by Octave Tutors Administration",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OctaveLoveFooter()
        }
    }
}

@Composable
private fun RoleBadgeTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(icon, contentDescription = title, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Requirement 1, 2, 10, 12, 15, 16:
 * Registration & Email OTP Onboarding Screen:
 * - Auto-detects Student / Teacher time zone via `detectDeviceTimeZone()` while allowing multi-timezone choice.
 * - Supports optional Phone Number, City, Address, Profile Photo upload (`PickVisualMedia`), and Teacher `sharePhoneWithStudents`.
 * - Enforces single-account email linking via `email_registry` + 6-digit Email OTP verification.
 */
@Composable
fun RegistrationOnboardingScreen(
    userEmail: String,
    initialDisplayName: String,
    registrationOpen: Boolean,
    otpServiceConfigured: Boolean,
    otpState: OtpUiState,
    isBusy: Boolean,
    errorBanner: String?,
    onDismissError: () -> Unit,
    onSendOtp: () -> Unit,
    onVerifyOtp: (String) -> Unit,
    onSubmitRegistration: (
        role: UserRole,
        fullName: String,
        parentEmail: String?,
        courseInterest: String?,
        subjectExpertise: String?,
        bio: String?,
        phoneNumber: String?,
        address: String?,
        city: String?,
        sharePhoneWithStudents: Boolean,
        preferredTimeZone: String,
        photoBase64: String?
    ) -> Unit,
    onSignOut: () -> Unit
) {
    val context = LocalContext.current
    var selectedRole by remember { mutableStateOf(UserRole.STUDENT) }
    var fullName by remember { mutableStateOf(initialDisplayName) }
    var phoneNumber by remember { mutableStateOf("") }
    var city by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var sharePhone by remember { mutableStateOf(false) }
    var preferredTimeZone by remember { mutableStateOf(detectDeviceTimeZone()) }
    var photoBase64 by remember { mutableStateOf<String?>(null) }
    var parentEmail by remember { mutableStateOf("") }
    var courseInterest by remember { mutableStateOf("") }
    var subjectExpertise by remember { mutableStateOf("") }
    var bio by remember { mutableStateOf("") }
    var otpCode by remember { mutableStateOf("") }

    val timeZones = remember(preferredTimeZone) { allSupportedTimeZones(listOf(preferredTimeZone)) }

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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(modifier = Modifier.widthIn(max = 560.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Complete Registration", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        text = "$userEmail • Duplicate-Protected Unified Identity",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("onboarding_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = "Sign out", modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Sign Out")
                }
            }

            Spacer(Modifier.height(16.dp))
            ErrorBanner(message = errorBanner, onDismiss = onDismissError)

            if (!registrationOpen) {
                OctaveCard(modifier = Modifier.fillMaxWidth()) {
                    Text("Registrations Currently Closed", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "New registrations are temporarily paused by Octave Tutors Administration. Please check back later.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(16.dp))
                OctaveLoveFooter()
                return@Column
            }

            OctaveCard(modifier = Modifier.fillMaxWidth()) {
                Text("1. Select Registration Type", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Administrator accounts cannot be created publicly.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(
                        Triple(UserRole.STUDENT, "Student", Icons.Outlined.School),
                        Triple(UserRole.TEACHER, "Teacher", Icons.Outlined.SupervisorAccount)
                    ).forEach { (role, label, icon) ->
                        val active = selectedRole == role
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            border = BorderStroke(
                                width = if (active) 2.dp else 1.dp,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { selectedRole = role }
                                .testTag("role_select_${role.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text(label, style = MaterialTheme.typography.titleSmall)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))
                Text("2. Profile Photo, Time Zone & Contact Details", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))

                // Requirement 15: Profile photo upload during onboarding
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    UserAvatar(
                        fullName = fullName.ifBlank { userEmail },
                        photoBase64 = photoBase64,
                        size = 56.dp
                    )
                    OutlinedButton(
                        onClick = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("onboarding_upload_photo_button")
                    ) {
                        Icon(Icons.Outlined.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (photoBase64.isNullOrBlank()) "Upload Profile Photo (Optional)" else "Change Photo")
                    }
                }

                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text(if (selectedRole == UserRole.STUDENT) "Student Full Name *" else "Teacher Full Name *") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("registration_fullname_input")
                )

                // Requirement 1 & 2: Auto-detected time zone + multi-timezone selector
                Spacer(Modifier.height(10.dp))
                SelectorDropdown(
                    label = "Your Time Zone (Auto-Detected)",
                    selectedLabel = preferredTimeZone,
                    options = timeZones,
                    optionLabel = { it },
                    onSelect = { preferredTimeZone = it }
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(8.dp), color = OctaveEmeraldBg) {
                        Text(
                            text = "Auto-Detected: ${detectDeviceTimeZone()}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = OctaveEmerald,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = { preferredTimeZone = detectDeviceTimeZone() },
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text("Use Device Time Zone")
                    }
                }

                // Requirement 10: Optional Phone Number, City, and Address
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = phoneNumber,
                        onValueChange = { phoneNumber = it },
                        label = { Text("Phone Number (Optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = city,
                        onValueChange = { city = it },
                        label = { Text("City (Optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("Address (Optional)") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))
                if (selectedRole == UserRole.STUDENT) {
                    OutlinedTextField(
                        value = parentEmail,
                        onValueChange = { parentEmail = it },
                        label = { Text("Parent / Guardian Email (Optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = courseInterest,
                        onValueChange = { courseInterest = it },
                        label = { Text("Course / Subject Interest") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = subjectExpertise,
                        onValueChange = { subjectExpertise = it },
                        label = { Text("Subject Expertise *") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = bio,
                        onValueChange = { bio = it },
                        label = { Text("Short Professional Introduction") },
                        minLines = 3,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = sharePhone, onCheckedChange = { sharePhone = it })
                        Text(
                            text = "Allow paired students to see my phone number and call me",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                Spacer(Modifier.height(18.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("3. Email OTP Verification", style = MaterialTheme.typography.titleMedium)
                    StatusPill(
                        text = when {
                            otpState.verified -> "VERIFIED"
                            otpServiceConfigured -> "CONNECTED"
                            else -> "NOT_CONFIGURED"
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                if (otpServiceConfigured) {
                    Text(
                        "A 6-digit single-use OTP (5-minute expiry) will be emailed from Octave Tutors to $userEmail.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onSendOtp,
                            enabled = !otpState.sending && otpState.cooldownSeconds == 0 && !otpState.verified,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("send_otp_button")
                        ) {
                            Text(
                                when {
                                    otpState.sending -> "Sending..."
                                    otpState.cooldownSeconds > 0 -> "Resend (${otpState.cooldownSeconds}s)"
                                    otpState.sent -> "Resend OTP"
                                    else -> "Send 6-Digit OTP"
                                }
                            )
                        }
                    }
                    if (otpState.sent && !otpState.verified) {
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = otpCode,
                                onValueChange = { if (it.length <= 6) otpCode = it.filter { ch -> ch.isDigit() } },
                                label = { Text("6-Digit OTP") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = { onVerifyOtp(otpCode) },
                                enabled = otpCode.length == 6 && !otpState.verifying,
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (otpState.verifying) "Checking..." else "Verify")
                            }
                        }
                    }
                    otpState.message?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = OctaveEmerald)
                    }
                    otpState.error?.let {
                        Spacer(Modifier.height(6.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall, color = OctaveRose)
                    }
                } else {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.MarkEmailRead, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "Apps Script MailApp OTP is not configured yet by Admin. Your Google-authenticated email will be submitted directly for Admin approval.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))
                val canSubmit = fullName.trim().length >= 2 &&
                    (selectedRole == UserRole.STUDENT || subjectExpertise.trim().length >= 2) &&
                    (!otpServiceConfigured || otpState.verified) &&
                    !isBusy

                Button(
                    onClick = {
                        onSubmitRegistration(
                            selectedRole,
                            fullName,
                            parentEmail.takeIf { it.isNotBlank() },
                            courseInterest.takeIf { it.isNotBlank() },
                            subjectExpertise.takeIf { it.isNotBlank() },
                            bio.takeIf { it.isNotBlank() },
                            phoneNumber.takeIf { it.isNotBlank() },
                            address.takeIf { it.isNotBlank() },
                            city.takeIf { it.isNotBlank() },
                            sharePhone,
                            preferredTimeZone,
                            photoBase64
                        )
                    },
                    enabled = canSubmit,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("submit_registration_button")
                ) {
                    if (isBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("Submit Registration for Approval")
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            OctaveLoveFooter()
        }
    }
}

@Composable
fun AccountStatusGateScreen(
    account: UserAccount,
    onSignOut: () -> Unit
) {
    val (icon, title, body, tint) = when (account.statusEnum) {
        AccountStatus.PENDING_APPROVAL -> Quad(
            Icons.Outlined.HourglassTop,
            "Registration Pending Approval",
            "Thank you, ${account.fullName}. Your ${account.role.lowercase()} application has been sent to Octave Tutors Administration. Your dashboard will unlock automatically once approved.",
            OctaveViolet600
        )
        AccountStatus.REJECTED -> Quad(
            Icons.Outlined.Block,
            "Application Not Approved",
            "Your registration request was declined by Octave Tutors Administration. Please reach out to academy support if you believe this was an error.",
            OctaveRose
        )
        AccountStatus.SUSPENDED -> Quad(
            Icons.Outlined.Block,
            "Account Temporarily Suspended",
            "Your Octave Tutors account is currently suspended. Please contact Octave Tutors Administration for reinstatement.",
            OctaveRose
        )
        AccountStatus.ACTIVE -> Quad(
            Icons.Outlined.CheckCircle,
            "Account Active",
            "Loading your portal...",
            OctaveEmerald
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        OctaveCard(modifier = Modifier.widthIn(max = 460.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(tint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.height(14.dp))
                StatusPill(text = account.status)
                Spacer(Modifier.height(10.dp))
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                OutlinedButton(
                    onClick = onSignOut,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gate_sign_out_button")
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sign Out")
                }
                Spacer(Modifier.height(14.dp))
                OctaveLoveFooter()
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
