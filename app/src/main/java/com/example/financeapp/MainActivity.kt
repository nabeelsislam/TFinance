// MAIN ACTIVITY — application state, navigation, login and home screen.
// Currency integration: Settings changes selectedCurrency here.
// AccountsScreen and TransactionsScreen receive that value as a parameter.
// Transfers continue to use the original account currency.
package com.example.financeapp

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.financeapp.ui.theme.FinanceAppTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // setContent starts the Jetpack Compose UI for this activity.
        // Instead of XML layouts, composable functions describe the screens.
        setContent {

            // Tracks whether Dark Mode is enabled.
            var isDarkMode by remember {
                mutableStateOf(false)
            }

            // Stores the currency selected by the user.
            // This is the single source of truth for the display currency.
            // remember retains the value during recomposition; mutableStateOf makes
            // Compose update the UI when it changes. It is not saved to Firebase
            // or persisted across a full activity/process recreation.
            var selectedCurrency by remember {
                mutableStateOf("USD")
            }

            FinanceAppTheme(
                darkTheme = isDarkMode,
                dynamicColor = false
            ) {

                // Tracks whether the user is logged in.
                var isLoggedIn by remember {
                    mutableStateOf(false)
                }

                // Actual Firestore document ID, such as USER009.
                var currentUserId by remember {
                    mutableStateOf<String?>(null)
                }

                // Firestore document ID in the login collection.
                var currentLoginDocumentId by remember {
                    mutableStateOf<String?>(null)
                }

                // Display name stored in the name field of login.
                var currentUserName by remember {
                    mutableStateOf("")
                }

                // Navigation states.
                var isSettingsOpen by remember {
                    mutableStateOf(false)
                }

                var isAboutOpen by remember {
                    mutableStateOf(false)
                }

                var isAccountsOpen by remember {
                    mutableStateOf(false)
                }

                // Tracks whether the Transactions page is open.
                var isTransactionsOpen by remember {
                    mutableStateOf(false)
                }

                // Tracks whether the Budget & Analytics page is open.
                var isBudgetAnalyticsOpen by remember {
                    mutableStateOf(false)
                }

                // Tracks whether the Transfer Money screen is open.
                var isTransferOpen by remember {
                    mutableStateOf(false)
                }



                // Tracks whether the Nearby Banks screen is open.
                var isNearbyBanksOpen by remember {
                    mutableStateOf(false)
                }

                // NAVIGATION: these if/else if branches choose exactly one screen.
                // The login state takes priority; the remaining Boolean flags tell
                // the activity which screen to display after login.
                if (!isLoggedIn) {

                    // Show the login screen.
                    LoginScreen(
                        // The login screen calls this callback after authentication and lookup.
                        // The Users document ID is different from the Firebase Auth UID and the
                        // login collection document ID; keep them separate for later lookups.
                        onLoginClick = { documentId, displayName, loginDocumentId ->

                            currentUserId = documentId
                            currentLoginDocumentId = loginDocumentId
                            currentUserName = displayName

                            isLoggedIn = true
                        }
                    )

                } else if (isAboutOpen) {

                    // Display the About page.
                    AboutScreen(
                        onBackClick = {
                            isAboutOpen = false
                        }
                    )

                } else if (isSettingsOpen) {

                    // Display Settings.
                    SettingsScreen(
                        onBackClick = {
                            isSettingsOpen = false
                        },

                        isDarkMode = isDarkMode,

                        onDarkModeChange = { newValue ->
                            isDarkMode = newValue
                        },

                        onAboutClick = {
                            isAboutOpen = true
                        },

                        // Settings receives the current currency and a callback to change it.
                        // When the dropdown changes, the callback updates the state owned here.
                        selectedCurrency = selectedCurrency,

                        // The lambda parameter newCurrency is the choice made inside Settings.
                        // Updating this state does not exchange funds or alter account records.
                        onCurrencyChange = { newCurrency ->
                            selectedCurrency = newCurrency
                        },

                        onChangePasswordClick = {
                            val currentUserEmail = FirebaseAuth.getInstance().currentUser?.email
                            if (!currentUserEmail.isNullOrEmpty()) {
                                FirebaseAuth.getInstance().sendPasswordResetEmail(currentUserEmail)
                                    .addOnSuccessListener {
                                        Toast.makeText(
                                            this@MainActivity,
                                            "Password reset email sent to $currentUserEmail",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                    .addOnFailureListener { e ->
                                        Toast.makeText(
                                            this@MainActivity,
                                            "Failed to send reset email: ${e.message}",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    "No email found for current user",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    )

                } else if (isAccountsOpen) {

                    // Display the user's accounts.
                    // Pass the preference to the screen, which fetches the rates once
                    // and reuses them for every account card and summary.
                    AccountsScreen(
                        userId = currentUserId ?: "",
                        selectedCurrency = selectedCurrency,

                        onBackClick = {
                            isAccountsOpen = false
                        }
                    )
                } else if (isTransactionsOpen) {

                    // Pass the same preference here so transaction estimates use the same
                    // target currency. The shared helper can reuse cached rates.
                    TransactionsScreen(
                        userId = currentUserId ?: "",
                        selectedCurrency = selectedCurrency,
                        onBackClick = {
                            isTransactionsOpen = false
                        }
                    )
                } else if (isBudgetAnalyticsOpen) {

                    // Open the monthly budget page using the same currency preference.
                    BudgetAnalyticsScreen(
                        userId = currentUserId ?: "",
                        selectedCurrency = selectedCurrency,
                        onBackClick = { isBudgetAnalyticsOpen = false }
                    )
                } else if (isTransferOpen) {

                    // Display the Transfer Money screen.
                    // Do not pass selectedCurrency to the transfer screen.
                    // A display preference must never change the actual transfer amount.
                    TransferScreen(
                        userId = currentUserId,
                        loginDocumentId = currentLoginDocumentId,
                        onBackClick = {
                            // Return to the Home screen.
                            isTransferOpen = false
                        }
                    )
                } else if (isNearbyBanksOpen) {

                    NearbyBanksScreen(
                        onBack = {
                            isNearbyBanksOpen = false
                        }
                    )
                }else {

                    // Display the Home screen.
                    HomeScreen(
                        userName = currentUserName,

                        onLogout = {

                            // Sign out of Firebase Authentication.
                            FirebaseAuth.getInstance().signOut()

                            // Clear the user identity and navigation state on logout so that
                            // the next login starts at the home screen with the correct user.
                            currentUserId = null
                            currentLoginDocumentId = null
                            currentUserName = ""

                            isLoggedIn = false
                            isSettingsOpen = false
                            isAboutOpen = false
                            isAccountsOpen = false
                            isTransferOpen = false
                            isTransactionsOpen = false
                            isBudgetAnalyticsOpen = false
                            isNearbyBanksOpen = false
                        },

                        onSettingsClick = {
                            isSettingsOpen = true
                        },

                        onAccountsClick = {
                            isAccountsOpen = true
                        },

                        onTransferClick = {
                            isTransferOpen = true
                        },

                        onTransactionsClick = {
                            isTransactionsOpen = true
                        },
                        onBudgetAnalyticsClick = {
                            isBudgetAnalyticsOpen = true
                        },
                        onNearbyBanksClick = {
                            isNearbyBanksOpen = true
                        }
                    )
                }
            }
        }
    }
}


// -------------------------------------
// LOGIN SCREEN
// -------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    onLoginClick: (String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var isSignUpMode by remember { mutableStateOf(false) }

    var errorMessage by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val auth = remember { FirebaseAuth.getInstance() }
    val db = remember { FirebaseFirestore.getInstance() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(if (isSignUpMode) "GreenStack - Sign Up" else "GreenStack - Login")
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (isSignUpMode) "Create Account" else "Welcome Back",
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(24.dp))

            if (isSignUpMode) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; errorMessage = null },
                    label = { Text("Full Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(16.dp))
            }

            OutlinedTextField(
                value = email,
                onValueChange = { email = it; errorMessage = null },
                label = { Text("Email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it; errorMessage = null },
                label = { Text("Password") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )

            if (errorMessage != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = errorMessage!!,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (isLoading) {
                CircularProgressIndicator()
            } else {
                Button(
                    onClick = {
                        val inputEmail = email.trim()
                        val inputPassword = password.trim()
                        val inputName = name.trim()

                        if (inputEmail.isEmpty() || inputPassword.isEmpty() || (isSignUpMode && inputName.isEmpty())) {
                            errorMessage = "Please fill in all fields"
                            return@Button
                        }

                        if (isSignUpMode && inputPassword.length < 6) {
                            errorMessage = "Password must be at least 6 characters"
                            return@Button
                        }

                        isLoading = true
                        errorMessage = null

                        if (isSignUpMode) {
                            auth.createUserWithEmailAndPassword(inputEmail, inputPassword)
                                .addOnSuccessListener { result ->
                                    val uid = result.user?.uid
                                    if (uid == null) {
                                        isLoading = false
                                        errorMessage = "Unable to create user"
                                        auth.signOut()
                                        return@addOnSuccessListener
                                    }

                                    // Use the unique Firebase Authentication UID for new profiles.
                                    // Existing users retain their original Users document IDs.
                                    val userId = uid

                                    // Both collections store the same identity information.
                                    // Passwords are managed by Firebase Authentication, not Firestore.
                                    val userMap = hashMapOf(
                                        "auth_uid" to uid,
                                        "user_id" to userId,
                                        "name" to inputName
                                    )

                                    val loginRef = db.collection("login").document(uid)
                                    val userRef = db.collection("Users").document(userId)

                                    // A batch commits both Firestore writes together or neither.
                                    // The security rules check that these two profiles match.
                                    val batch = db.batch()
                                    batch.set(loginRef, userMap)
                                    batch.set(userRef, userMap)

                                    batch.commit()
                                        .addOnSuccessListener {
                                            isLoading = false
                                            Toast.makeText(
                                                context,
                                                "Account created successfully!",
                                                Toast.LENGTH_SHORT
                                            ).show()

                                            // Open Home only after both profile documents are saved.
                                            onLoginClick(userId, inputName, loginRef.id)
                                        }
                                        .addOnFailureListener { e ->
                                            isLoading = false
                                            errorMessage = "Failed to save user profile: ${e.message}"

                                            // Signing out does not delete the Auth user. A failed
                                            // profile setup may require recovery before signing in.
                                            auth.signOut()
                                        }
                                }
                                .addOnFailureListener { e ->
                                    isLoading = false
                                    errorMessage = e.localizedMessage ?: "Sign up failed"
                                }
                        } else {
                            auth.signInWithEmailAndPassword(inputEmail, inputPassword)
                                .addOnSuccessListener { result ->
                                    val uid = result.user?.uid
                                    if (uid == null) {
                                        isLoading = false
                                        errorMessage = "Unable to identify user"
                                        auth.signOut()
                                    } else {
                                        db.collection("login")
                                            .whereEqualTo("auth_uid", uid)
                                            .limit(1)
                                            .get()
                                            .addOnSuccessListener loginLookup@{ documents ->
                                                isLoading = false
                                                if (!documents.isEmpty) {
                                                    val document = documents.documents[0]
                                                    val documentId = document.getString("user_id").orEmpty()
                                                    if (documentId.isBlank()) {
                                                        errorMessage = "Missing user_id in login document"
                                                        auth.signOut()
                                                        return@loginLookup
                                                    }
                                                    val displayName = document.getString("name") ?: documentId
                                                    Toast.makeText(context, "Welcome $displayName!", Toast.LENGTH_SHORT).show()
                                                    onLoginClick(documentId, displayName, document.id)
                                                } else {
                                                    errorMessage = "User not found in database"
                                                    auth.signOut()
                                                }
                                            }
                                            .addOnFailureListener { exception ->
                                                isLoading = false
                                                errorMessage = "Firestore: ${exception.message}"
                                                auth.signOut()
                                            }
                                    }
                                }
                                .addOnFailureListener { exception ->
                                    isLoading = false
                                    errorMessage = "Authentication: ${exception.localizedMessage ?: "Unknown login error"}"
                                }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (isSignUpMode) "Sign Up" else "Login")
                }

                Spacer(modifier = Modifier.height(16.dp))

                TextButton(
                    onClick = {
                        isSignUpMode = !isSignUpMode
                        errorMessage = null
                    }
                ) {
                    Text(if (isSignUpMode) "Already have an account? Login" else "Don't have an account? Sign up")
                }
            }
        }
    }
}


// -------------------------------------
// HOME SCREEN
// -------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
// HOME SCREEN: buttons invoke callbacks instead of directly changing
// MainActivity variables. The parent owns navigation, while this
// composable only displays the menu and reports button clicks.
fun HomeScreen(
    modifier: Modifier = Modifier,
    userName: String = "",
    onLogout: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
    onAccountsClick: () -> Unit = {},
    onTransferClick: () -> Unit = {},
    onTransactionsClick: () -> Unit = {},
    onBudgetAnalyticsClick: () -> Unit = {},
    onNearbyBanksClick: () -> Unit = {}
) {


    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("GreenStack")
                },

                actions = {

                    Button(
                        onClick = onLogout,

                        modifier = Modifier.padding(end = 8.dp)

                    ) {
                        Text("Logout")
                    }
                },

                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor =
                        MaterialTheme.colorScheme.primaryContainer,

                    titleContentColor =
                        MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        },

        modifier = modifier.fillMaxSize()

    ) { innerPadding ->

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp),

            horizontalAlignment = Alignment.CenterHorizontally,

            verticalArrangement = Arrangement.Top
        ) {

            Spacer(modifier = Modifier.height(16.dp))

            // Display the user's name.
            if (userName.isNotEmpty()) {

                Text(
                    text = "Welcome, $userName!",
                    style = MaterialTheme.typography.titleMedium
                )

                Spacer(modifier = Modifier.height(16.dp))
            }

            // View Accounts button.
            Button(
                onClick = onAccountsClick,

                modifier = Modifier.fillMaxWidth()

            ) {
                Text("View Accounts")
            }

            Spacer(modifier = Modifier.height(12.dp))

            Button(
                // Open the Transactions page through the parent callback.
                onClick = onTransactionsClick,

                modifier = Modifier.fillMaxWidth()

            ) {
                Text("Transactions")
            }

            Spacer(modifier = Modifier.height(12.dp))


            // Opens the Transfer Money screen when clicked.
            Button(
                onClick = onTransferClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Transfer Money")
            }


            Spacer(modifier = Modifier.height(12.dp))

            Button(
                // Report the click to MainActivity, which owns navigation.
                onClick = onBudgetAnalyticsClick,

                modifier = Modifier.fillMaxWidth()

            ) {
                Text("Budget & Analytics")
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Nearby Banks & ATMs button.
            Button(
                onClick = onNearbyBanksClick,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Nearby Banks & ATMs")
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Settings button.
            Button(
                onClick = onSettingsClick,

                modifier = Modifier.fillMaxWidth()

            ) {
                Text("Settings")
            }
        }
    }
}

