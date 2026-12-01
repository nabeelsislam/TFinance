package com.example.financeapp



// Layout and scrolling
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll

// Material Design components
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text

// Compose state and effects
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

// UI measurements
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Firebase services
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore


import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import java.math.BigDecimal


@Composable
fun TransferScreen(
    // User and login document IDs resolved by MainActivity at login.
    userId: String?,
    loginDocumentId: String?,
    // Supplied by MainActivity to return to the home screen.
    onBackClick: () -> Unit
) {
    //
    // SCREEN AND DROPDOWN STATE
    //

    // Starts on the Transfer Money menu.
    var isInternalTransferOpen by remember { mutableStateOf(false) }

    // STEP 1: Open the separate external transfer form.
    var isExternalTransferOpen by remember { mutableStateOf(false) }

    // Store document IDs rather than account display names.
    var fromAccountId by remember { mutableStateOf<String?>(null) }
    var toAccountId by remember { mutableStateOf<String?>(null) }



    // Amount entered by the user.
    var transferAmount by remember { mutableStateOf("") }

    // Prevents multiple submissions while a transfer is processing.
    var isTransferring by remember { mutableStateOf(false) }

    // Displays success or error messages.
    var transferMessage by remember { mutableStateOf<String?>(null) }

    // Used to reload account balances after a successful transfer.
    var refreshAccounts by remember { mutableStateOf(0) }


    // Control whether each dropdown menu is visible.
    var isFromMenuExpanded by remember { mutableStateOf(false) }
    var isToMenuExpanded by remember { mutableStateOf(false) }

    //
    // FIREBASE AUTHENTICATION AND DATA STATE
    //

    // UID of the currently signed-in Firebase Authentication user.
    val uid = FirebaseAuth.getInstance().currentUser?.uid

    // Use the linked Users document ID only when a user is signed in.
    // This if expression produces either a String or null.
    val firestoreUserId: String? = if (userId != null && userId.isNotBlank() && uid != null) {
        userId
    } else {
        null
    }

    // Accounts loaded from Users/{userId}/accounts.
    // Account is the data class in your separate Account.kt file.
    var loadedAccounts by remember {
        mutableStateOf<List<Account>>(emptyList())
    }
    var accountsMessage by remember {
        mutableStateOf("Loading accounts...")
    }

    //
    // LOAD THE SIGNED-IN USER'S ACCOUNT DOCUMENTS
    //

    // Compose runs this effect on entry and when one of these keys changes.
    // The Firebase get() request is asynchronous; its listeners run later.
    LaunchedEffect(firestoreUserId, uid, refreshAccounts) {
        // Clear data and selections whenever the user document changes.
        loadedAccounts = emptyList()
        fromAccountId = null
        toAccountId = null
        isFromMenuExpanded = false
        isToMenuExpanded = false

        val userId = firestoreUserId

        if (userId == null) {
            accountsMessage = "No linked user. Please log in again."
        } else {
            accountsMessage = "Loading accounts..."

            FirebaseFirestore.getInstance()
                .collection("Users")
                .document(userId)
                .collection("accounts")
                .get()
                .addOnSuccessListener { result ->
                    // Check the captured user IDs and current Firebase UID.
                    // This is a limited guard, not cancellation of an old request.
                    // return@addOnSuccessListener exits just this callback.
                    if (firestoreUserId != userId ||
                        FirebaseAuth.getInstance().currentUser?.uid != uid
                    ) {
                        return@addOnSuccessListener
                    }

                    // Convert each Firestore document into our shared Account class.
                    // Build a temporary list, then assign it to observable state.
                    val newAccounts = mutableListOf<Account>()
                    for (document in result.documents) {
                        val account = Account(
                            // Unique Firestore document ID.
                            id = document.id,

                            // Account's display name.
                            name = document.getString("account_name")
                                ?: document.id,

                            // Account type: Checking, Savings, etc.
                            type = document.getString("account_type")
                                ?: "Unknown",

                            // Current account balance.
                            balance = document.getDouble("current_balance")
                                ?: 0.0,

                            // Currency associated with this account.
                            currency = document.getString("currency")
                                ?: "USD",

                            // Date associated with the account balance.
                            asOfDate = document.getString("as_of_date")
                                ?: "",

                            // Credit limit, if one exists.
                            creditLimit = document.getDouble("credit_limit")
                        )
                        newAccounts.add(account)
                    }
                    // Reassign the state so Compose can display the new list.
                    loadedAccounts = newAccounts

                    accountsMessage = if (loadedAccounts.isEmpty()) {
                        "No accounts found"
                    } else {
                        "Found ${loadedAccounts.size} accounts"
                    }
                }
                .addOnFailureListener { exception ->
                    if (firestoreUserId != userId ||
                        FirebaseAuth.getInstance().currentUser?.uid != uid
                    ) {
                        return@addOnFailureListener
                    }

                    loadedAccounts = emptyList()
                    accountsMessage =
                        "Account lookup failed: ${exception.localizedMessage}"
                }
        }
    }

    // Show the external page instead of the existing transfer menu.
    // Pass the same account list; there is no second database query.
    // The account-loading effect above remains active.
    if (isExternalTransferOpen) {
        ExternalTransferScreen(
            accounts = loadedAccounts,
            onBackClick = {
                // This callback is called by the external page to return here.
                isExternalTransferOpen = false
            },
            accountsMessage = accountsMessage
        )
        // Stop this execution of the composable so the menu is not drawn too.
        // Changing isExternalTransferOpen will trigger recomposition.
        return
    }

    //
    // MAIN SCREEN: VERTICAL, SCROLLABLE LAYOUT
    //

    // Column is similar to a JavaFX VBox.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        if (isInternalTransferOpen) {
            // INTERNAL TRANSFER SCREEN
            Text(
                text = "Internal Transfer",
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Keep loading/error messages, but hide successful lookup messages.
            if (loadedAccounts.isEmpty()) {
                Text(text = accountsMessage)
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Display the account records read from Firestore.
            for (account in loadedAccounts) {
                Text(text = "${account.name}")
                Text(text = "Type: ${account.type}")

                // Display-only value; we'll format it as currency later.
                val balanceText = account.balance.toString()
                Text(text = "Balance: $balanceText ${account.currency}")

                Spacer(modifier = Modifier.height(16.dp))
            }


            // TRANSFER FROM: SOURCE ACCOUNT

            // Only cash accounts can SEND money. A credit card can receive a
            // payment, but it cannot be used as a source for a cash transfer.
            // The existing database transaction supports USD only, so the
            // dropdown also restricts the source to USD accounts.
            val sourceAccounts = mutableListOf<Account>()
            for (account in loadedAccounts) {
                val isCashAccount = isCashTransferAccount(account.type)
                val isUsd = account.currency.equals("USD", ignoreCase = true)

                if (isCashAccount && isUsd) {
                    sourceAccounts.add(account)
                }
            }

            // Find the Account object matching the chosen source ID.
            val selectedSource = findTransferAccount(sourceAccounts, fromAccountId)

            Text(
                text = "Transfer From",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(8.dp))

            Box {
                OutlinedButton(
                    onClick = { isFromMenuExpanded = true },
                    enabled = sourceAccounts.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(text = selectedSource?.name ?: "Select an Account")
                }

                DropdownMenu(
                    expanded = isFromMenuExpanded,
                    onDismissRequest = { isFromMenuExpanded = false }
                ) {
                    for (account in sourceAccounts) {
                        DropdownMenuItem(
                            text = { Text("${account.name} (${account.id})") },
                            onClick = {
                                // Save the chosen source and reset destination.
                                fromAccountId = account.id
                                toAccountId = null
                                isFromMenuExpanded = false
                                isToMenuExpanded = false
                            }
                        )
                    }
                }
            }


            // TRANSFER TO: DESTINATION ACCOUNT
            // A destination can be Checking, Savings, or a Credit Card.
            // Loop over ALL loaded accounts, not sourceAccounts: that list
            // deliberately excludes credit cards.
            // The destination must be a different account in the same currency.
            val destinationAccounts = mutableListOf<Account>()
            if (selectedSource != null) {
                for (account in loadedAccounts) {
                    val differentAccount = account.id != selectedSource.id
                    val sameCurrency = account.currency.equals(
                        selectedSource.currency,
                        ignoreCase = true
                    )

                    val isCashAccount = isCashTransferAccount(account.type)
                    val isCreditCard = isCreditPaymentAccount(account.type)
                    val allowedDestination = isCashAccount || isCreditCard

                    // All three requirements must be satisfied.
                    if (differentAccount && sameCurrency && allowedDestination) {
                        destinationAccounts.add(account)
                    }
                }
            }

            val selectedDestination = findTransferAccount(destinationAccounts, toAccountId)

            // This flag is used for the UI labels only. The transaction below
            // checks the actual destination type again using fresh Firestore data.
            val isCreditPayment = isCreditPaymentAccount(selectedDestination?.type)

            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "Transfer To",
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(8.dp))

            Box {
                OutlinedButton(
                    onClick = { isToMenuExpanded = true },
                    enabled = destinationAccounts.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = selectedDestination?.name
                            ?: "Select Destination Account"
                    )
                }

                DropdownMenu(
                    expanded = isToMenuExpanded,
                    onDismissRequest = { isToMenuExpanded = false }
                ) {
                    for (account in destinationAccounts) {
                        DropdownMenuItem(
                            text = { Text("${account.name} (${account.id})") },
                            onClick = {
                                // Remember the destination account ID.
                                toAccountId = account.id
                                isToMenuExpanded = false
                            }
                        )
                    }
                }
            }



            Spacer(modifier = Modifier.height(24.dp))

            // Explain the payment when a credit card is selected. This is the
            // last loaded balance; Firestore rechecks the debt at submission.
            if (isCreditPayment && selectedDestination != null) {
                val balance = selectedDestination.balance
                if (balance.isFinite() && balance < 0.0) {
                    val outstanding = BigDecimal.valueOf(balance).abs()
                    Text(
                        text = "Outstanding balance: ${outstanding.toPlainString()} ${selectedDestination.currency}"
                    )
                    Text("Payments reduce your credit card debt.")
                } else {
                    Text("No outstanding debt shown. The balance will be checked before payment.")
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            // Let the user enter the amount to transfer or pay.
            OutlinedTextField(
                value = transferAmount,
                onValueChange = { transferAmount = it },
                label = {
                    Text(if (isCreditPayment) "Payment Amount (USD)" else "Transfer Amount (USD)")
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal
                ),
                singleLine = true,
                enabled = !isTransferring,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = {
                    // Capture the selected account IDs, user ID, and login document ID.
                    val userId = firestoreUserId
                    val loginId = loginDocumentId
                    val fromId = selectedSource?.id
                    val toId = selectedDestination?.id

                    // Convert the user's input into a decimal amount.
                    val amount = transferAmount.trim().toBigDecimalOrNull()

                    // Validate the input before contacting Firestore.
                    when {
                        uid == null || userId == null || loginId.isNullOrBlank() -> {
                            transferMessage = "Please log in again."
                        }

                        fromId == null || toId == null -> {
                            transferMessage = "Select both accounts."
                        }

                        fromId == toId -> {
                            transferMessage = "Select two different accounts."
                        }

                        amount == null ||
                                amount <= BigDecimal.ZERO ||
                                amount.scale() > 2 -> {
                            transferMessage =
                                "Enter a positive amount with at most two decimal places."
                        }

                        else -> {
                            // Reference the two accounts belonging to this user.
                            val db = FirebaseFirestore.getInstance()
                            val userRef = db.collection("Users").document(userId)
                            val loginRef = db.collection("login").document(loginId)

                            val fromRef = userRef
                                .collection("accounts")
                                .document(fromId)

                            val toRef = userRef
                                .collection("accounts")
                                .document(toId)

                            isTransferring = true
                            transferMessage = null

                            // Read, validate, and update both balances atomically.
                            // A transaction commits all updates together or none.
                            // The current security rules still block these writes.
                            // This existing database logic is left to the database team.
                            db.runTransaction { transaction ->

                                // All reads must happen before writes.
                                val loginDoc = transaction.get(loginRef)
                                val fromDoc = transaction.get(fromRef)
                                val toDoc = transaction.get(toRef)

                                // Verify the current login-to-user mapping before updating balances.
                                require(
                                    loginDoc.exists() &&
                                            loginDoc.getString("auth_uid") == uid &&
                                            loginDoc.getString("user_id") == userId
                                ) {
                                    "Account ownership could not be verified."
                                }

                                require(fromDoc.exists() && toDoc.exists()) {
                                    "One or both accounts no longer exist."
                                }

                                // Validate account types using the latest database values.
                                // Do not trust only the dropdown restrictions, because
                                // account data could have changed since the screen loaded.
                                val fromType = fromDoc.getString("account_type")
                                val toType = toDoc.getString("account_type")

                                val validSource = isCashTransferAccount(fromType)
                                val payingCreditCard = isCreditPaymentAccount(toType)
                                val validDestination =
                                    isCashTransferAccount(toType) || payingCreditCard

                                require(validSource && validDestination) {
                                    "Use Checking or Savings to transfer to Checking, Savings, or Credit Card."
                                }

                                // Make sure currencies match.
                                val fromCurrency = fromDoc.getString("currency")
                                val toCurrency = toDoc.getString("currency")

                                require(
                                    fromCurrency != null &&
                                            fromCurrency.equals(toCurrency, true) &&
                                            fromCurrency.equals("USD", true)
                                ) {
                                    "Only same-currency USD transfers are supported."
                                }

                                // Read the LATEST balances from Firestore.
                                val fromNumber =
                                    fromDoc.get("current_balance") as? Number
                                        ?: error("Source balance is unavailable.")

                                val toNumber =
                                    toDoc.get("current_balance") as? Number
                                        ?: error("Destination balance is unavailable.")

                                val fromBalance = BigDecimal(fromNumber.toString())
                                val toBalance = BigDecimal(toNumber.toString())

                                // Reject invalid balance data.
                                require(
                                    fromBalance.scale() <= 2 &&
                                            toBalance.scale() <= 2
                                ) {
                                    "Account balances must have at most two decimal places."
                                }

                                // The source must have enough funds.
                                require(fromBalance >= amount) {
                                    "Insufficient funds."
                                }

                                // Our database represents credit card debt as a negative
                                // balance (for example, -938.12). A payment adds to that
                                // balance and moves it toward zero.
                                if (payingCreditCard) {
                                    require(toBalance < BigDecimal.ZERO) {
                                        "This credit card has no outstanding balance to pay."
                                    }

                                    // abs() removes the minus sign to get the amount owed.
                                    val outstandingBalance = toBalance.abs()

                                    // Do not let a payment create a positive credit balance.
                                    // An exact payment of the outstanding debt is allowed.
                                    require(amount <= outstandingBalance) {
                                        "Payment cannot exceed the outstanding credit card balance."
                                    }
                                }

                                // The same arithmetic works for both ordinary transfers
                                // and payments. For example, -938.12 + 200 = -738.12.
                                val newFromBalance = fromBalance - amount
                                val newToBalance = toBalance + amount

                                // Both updates belong to the SAME transaction.
                                transaction.update(
                                    fromRef,
                                    "current_balance",
                                    newFromBalance.toDouble()
                                )

                                transaction.update(
                                    toRef,
                                    "current_balance",
                                    newToBalance.toDouble()
                                )

                                // Return the validated transaction type. The success
                                // callback runs only after Firestore commits both writes.
                                payingCreditCard
                            }
                                .addOnSuccessListener { paidCreditCard ->
                                    isTransferring = false
                                    transferMessage = if (paidCreditCard == true) {
                                        "Credit card payment completed successfully!"
                                    } else {
                                        "Transfer completed successfully!"
                                    }

                                    // Clear inputs.
                                    transferAmount = ""

                                    // Reload account balances from Firestore.
                                    refreshAccounts += 1
                                }
                                .addOnFailureListener { exception ->
                                    isTransferring = false
                                    transferMessage =
                                        "Transfer failed: ${exception.localizedMessage}"
                                }
                        }
                    }
                },
                enabled = !isTransferring &&
                        selectedSource != null &&
                        selectedDestination != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (isTransferring) {
                        "Processing..."
                    } else if (isCreditPayment) {
                        "Confirm Payment"
                    } else {
                        "Confirm Transfer"
                    }
                )
            }

            // Show the result to the user.
            // Use a local val so the null check lets Kotlin treat it as a String.
            val message = transferMessage
            if (message != null) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(message)
            }


            Button(
                onClick = {
                    // Return to the Transfer Money menu.
                    isInternalTransferOpen = false
                    isFromMenuExpanded = false
                    isToMenuExpanded = false
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Back to Transfer Menu")
            }
        } else {
            // TRANSFER MONEY MENU

            Text(
                text = "Transfer Money",
                style = MaterialTheme.typography.headlineMedium
            )

            Spacer(modifier = Modifier.height(24.dp))

            Button(
                onClick = { isInternalTransferOpen = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Internal Transfer")
            }

            Spacer(modifier = Modifier.height(12.dp))

            //To be designed later. External transfer with other GreenStack Transfers
            //Button(
            //    onClick = {
            //        isExternalTransferOpen = true
            //    },
            //    modifier = Modifier.fillMaxWidth()
            //) {
            //    Text("GreenStack Transfer")
            //}
        }

        Spacer(modifier = Modifier.height(24.dp))

        // Available from both the menu and Internal Transfer screen.
        Button(
            onClick = onBackClick,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Back to Home")
        }
    }
}

// Find an account by its unique document ID, like a search through a Java list.
private fun findTransferAccount(accounts: List<Account>, id: String?): Account? {
    for (account in accounts) {
        if (account.id == id) {
            return account
        }
    }
    return null
}

// Shared account-type checks keep the UI and the database transaction consistent.
// The nullable String accepts a missing account_type field from Firestore.
// trim() removes accidental surrounding spaces; ignoreCase handles capitalization.
private fun isCashTransferAccount(type: String?): Boolean {
    val isChecking = type?.trim()?.equals("Checking", ignoreCase = true) == true
    val isSavings = type?.trim()?.equals("Savings", ignoreCase = true) == true
    return isChecking || isSavings
}

// Credit cards can receive payments but are never eligible source accounts.
private fun isCreditPaymentAccount(type: String?): Boolean {
    return type?.trim()?.equals("Credit Card", ignoreCase = true) == true
}
