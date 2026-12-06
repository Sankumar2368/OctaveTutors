package com.example

import android.content.Context
import android.net.ConnectivityManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.auth.authStateFlow
import com.example.data.auth.signOutUser
import com.example.data.integration.GoogleAppsScriptClient
import com.example.data.model.AccountStatus
import com.example.data.model.UiState
import com.example.data.repository.AcademicRepository
import com.example.data.repository.OctaveRepository
import com.example.ui.screens.AccountStatusGateScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.OctavePortalShell
import com.example.ui.screens.RegistrationOnboardingScreen
import com.example.ui.theme.OctaveTutorsTheme
import com.example.ui.viewmodel.OctaveViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            OctaveTutorsTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    OctaveAppRoot()
                }
            }
        }
    }
}

@Composable
fun OctaveAppRoot(auth: FirebaseAuth = Firebase.auth) {
    val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(initialValue = auth.currentUser)
    val user = currentUser

    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        val uid = user.uid
        val email = user.email.orEmpty()
        val displayName = user.displayName.orEmpty()
        key(uid) {
            AuthenticatedOctaveApp(
                currentUserId = uid,
                currentUserEmail = email,
                initialDisplayName = displayName
            )
        }
    }
}

@Composable
private fun AuthenticatedOctaveApp(
    currentUserId: String,
    currentUserEmail: String,
    initialDisplayName: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }
    val integrationClient = remember { GoogleAppsScriptClient() }

    val viewModel: OctaveViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val octaveRepo = OctaveRepository(db)
                val academicRepo = AcademicRepository(db, octaveRepo)
                val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                OctaveViewModel(
                    repository = octaveRepo,
                    academicRepository = academicRepo,
                    integrationClient = integrationClient,
                    currentUserId = currentUserId,
                    currentUserEmail = currentUserEmail,
                    connectivityManager = cm
                )
            }
        }
    )

    val state by viewModel.state.collectAsStateWithLifecycle()
    val handleSignOut: () -> Unit = {
        signOutUser(credentialManager = credentialManager, scope = scope)
    }

    when (val accountState = state.accountState) {
        is UiState.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(12.dp))
                    Text("Loading Octave Tutors...", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        is UiState.Error -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Unable to load account", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        accountState.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = handleSignOut) { Text("Sign Out") }
                }
            }
        }
        is UiState.Success -> {
            val account = accountState.data
            if (account == null) {
                RegistrationOnboardingScreen(
                    userEmail = currentUserEmail,
                    initialDisplayName = initialDisplayName,
                    registrationOpen = state.settings.registrationOpen,
                    otpServiceConfigured = integrationClient.isValidAppsScriptUrl(state.settings.appsScriptWebhookUrl),
                    otpState = state.otpState,
                    isBusy = state.isBusy,
                    errorBanner = state.errorBanner,
                    onDismissError = { viewModel.dismissErrorBanner() },
                    onSendOtp = { viewModel.sendRegistrationOtp() },
                    onVerifyOtp = { code -> viewModel.verifyRegistrationOtp(code) },
                    onSubmitRegistration = { role, name, parent, interest, expertise, bio, phone, address, city, sharePhone, tz, photoBase64 ->
                        viewModel.submitRegistration(
                            role = role,
                            fullName = name,
                            parentEmail = parent,
                            courseInterest = interest,
                            subjectExpertise = expertise,
                            bio = bio,
                            phoneNumber = phone,
                            address = address,
                            city = city,
                            sharePhoneWithStudents = sharePhone,
                            preferredTimeZone = tz,
                            photoBase64 = photoBase64
                        )
                    },
                    onSignOut = handleSignOut
                )
            } else if (account.statusEnum != AccountStatus.ACTIVE) {
                AccountStatusGateScreen(account = account, onSignOut = handleSignOut)
            } else {
                OctavePortalShell(
                    account = account,
                    state = state,
                    viewModel = viewModel,
                    onSignOut = handleSignOut
                )
            }
        }
    }
}
