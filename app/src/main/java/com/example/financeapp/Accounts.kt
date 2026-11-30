// ACCOUNTS SCREEN — reads the user’s accounts from Firestore.
// Shows the original balance first, then an estimated display-currency balance.
// The currency preference never modifies current_balance or currency in Firebase.
package com.example.financeapp

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import java.math.BigDecimal


@OptIn(ExperimentalMaterial3Api::class)
@Composable
// userId identifies the Users document. onBackClick is the function
// MainActivity supplies to return home. selectedCurrency defaults to USD
// for callers that have not yet passed a preference.
fun AccountsScreen(
    userId: String,
    onBackClick: () -> Unit,
    selectedCurrency: String = "USD"
)  {

    // Remember the list for this user. If the user ID changes, Compose
    // creates new state so the previous user’s accounts are not reused.
    var accounts by remember(userId) {
        mutableStateOf<List<Account>>(emptyList())
    }


    // These two state variables tell the screen whether to display a
    // progress indicator, an error message, or the account list.
    var isLoading by remember(userId) {
        mutableStateOf(true)
    }

    var errorMessage by remember(userId) {
        mutableStateOf<String?>(null)
    }

    // Get the Firestore instance once for this composition instead of
    // creating a new reference every time the screen redraws.
    val db = remember { FirebaseFirestore.getInstance() }

    // DisposableEffect runs when the screen appears or userId changes.
    // It is suitable for listeners because it has an onDispose cleanup block.
    // A listener receives the initial data and future database changes.
    DisposableEffect(userId) {
        if (userId.isBlank()) {
            isLoading = false
            errorMessage = "No user selected"
            onDispose { }
        } else {
            // Database path: Users/{userId}/accounts. Each document represents
            // one account. This listener is read-only; it never calls set or update.
            val listener = db.collection("Users")
                .document(userId)
                .collection("accounts")
                .addSnapshotListener { snapshot, error ->

                    // Stop processing this callback if Firebase reports an error.
                    // return@addSnapshotListener exits this callback, not AccountsScreen.
                    if (error != null) {
                        errorMessage = "Unable to load accounts"
                        isLoading = false
                        return@addSnapshotListener
                    }

                    if (snapshot != null) {
                        // map creates one Account object for every Firestore document.
                        // The object uses the field names already stored in our database.
                        // The existing fallback values below preserve the original Account model.
                        accounts = snapshot.documents.map { document ->
                            Account(
                                id = document.id,
                                name = document.getString("account_name")
                                    ?: document.id,
                                type = document.getString("account_type")
                                    ?: "Account",
                                balance = document.getDouble("current_balance")
                                    ?: 0.0,
                                currency = document.getString("currency")
                                    ?: "USD",
                                asOfDate = document.getString("as_of_date")
                                    ?: "",
                                creditLimit = document.getDouble("credit_limit")
                            )
                        }

                        errorMessage = null
                        isLoading = false
                    }
                }

            // Remove the listener when navigating away or switching users.
            // Otherwise it could keep receiving updates after the screen closes.
            onDispose {
                listener.remove()
            }
        }
    }

    // Retrieve exchange rates for the selected currency.
    // This helper handles API requests and observable state.
    // One shared display object contains the rates and their loading state.
    // When rates arrive, Compose redraws the screen with converted amounts.
    // Do not make a separate network request inside every AccountCard.
    val display = rememberCurrencyDisplay(selectedCurrency)

    // Checking and savings are cash accounts. Credit balances are kept
    // separate because they are not available cash. The second argument true
    // makes equals/contains ignore capitalization.
    val cashAccounts = accounts.filter {
        it.type.equals("Checking", true) ||
                it.type.equals("Savings", true)
    }

    val creditAccounts = accounts.filter {
        it.type.contains("Credit", true)
    }

    // These raw sums are only shown when all accounts in their group have
    // the same currency. They are NOT used as input to mixed-currency conversion.
    val totalCash = cashAccounts.sumOf { it.balance }
    val totalCredit = creditAccounts.sumOf { it.balance }

    // Do not combine different currencies into one total.
    // map extracts each currency code; distinct removes duplicates.
    // If there is more than one currency, an unconverted total is meaningless.
    val cashCurrencies = cashAccounts.map { it.currency }.distinct()
    val canShowCashTotal = cashCurrencies.size <= 1
    val cashCurrency = cashCurrencies.firstOrNull() ?: "USD"

    // Convert each account BEFORE adding balances in different currencies.
    // BigDecimal is useful for money calculations. Start at decimal zero,
    // convert each balance to the selected currency, then add it to the total.
    var convertedCash = BigDecimal.ZERO
    var allCashConverted = cashAccounts.isNotEmpty()

    // The loop uses the account’s ORIGINAL currency as the source.
    // For a USD account and JPY target, display.convert returns its yen value.
    // If a rate is missing, the flag prevents showing an incomplete total.
    for (account in cashAccounts) {
        val converted = display.convert(
            currencyDecimal(account.balance),
            account.currency
        )

        // Do not display a partial total if any conversion fails.
        if (converted == null) {
            allCashConverted = false
        } else {
            convertedCash = convertedCash.add(converted)
        }
    }

    // Calculate the credit total separately from cash.
    var convertedCredit = BigDecimal.ZERO
    var allCreditConverted = creditAccounts.isNotEmpty()
    // This flag avoids displaying a duplicate converted credit total
    // when every credit account is already in the selected currency.
    var anyDifferentCurrency = false

    for (account in creditAccounts) {
        val converted = display.convert(
            currencyDecimal(account.balance),
            account.currency
        )

        if (converted == null) {
            allCreditConverted = false
        } else {
            convertedCredit = convertedCredit.add(converted)
        }

        if (!account.currency.equals(selectedCurrency, true)) {
            anyDifferentCurrency = true
        }
    }

    // UI SECTION: Scaffold provides the top bar and the screen content.
    // innerPadding prevents the list from overlapping the app bar.
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "My Accounts",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    TextButton(onClick = onBackClick) {
                        Text("Back")
                    }
                }
            )
        }
    ) { innerPadding ->

        // Choose one UI state: loading, error, or successfully loaded accounts.
        // The exchange-rate request is separate; it does not block original balances.
        when {
            isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            errorMessage != null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = errorMessage ?: "",
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            else -> {
                // LazyColumn is a scrollable list that composes items as needed,
                // which is more efficient than rendering a large list at once.
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(
                        top = 16.dp,
                        bottom = 24.dp
                    )
                ) {

                    // Show the API status and date of the reference rates.
                    //item {
                        //If you want to show the API Status
                        //Text(
                            //text = currencyStatus(display),
                            // = MaterialTheme.typography.bodySmall
                        //)
                    //}

                    // The green card summarizes original cash balances and estimates.
                    // A separate subsection displays reported credit balances.
                    // Summary card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = Color(0xFF1B5E20)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp)
                            ) {
                                Text(
                                    text = "TOTAL CASH BALANCE",
                                    color = Color(0xFFD8E8FF),
                                    style = MaterialTheme.typography.labelLarge
                                )

                                Spacer(modifier = Modifier.height(12.dp))

                                Text(
                                    text = if (canShowCashTotal) {
                                        formatAccountBalance(
                                            totalCash,
                                            cashCurrency
                                        )
                                    } else {
                                        "Multiple currencies"
                                    },
                                    color = Color.White,
                                    style = MaterialTheme.typography.headlineLarge,
                                    fontWeight = FontWeight.Bold
                                )

                                Spacer(modifier = Modifier.height(8.dp))

                                // Keep the original total and show the estimate below it.
                                // Show an estimated total only when all conversions succeeded and
                                // the result would add information (mixed currencies or a different target).
                                if (allCashConverted &&
                                    (!canShowCashTotal ||
                                            !cashCurrency.equals(selectedCurrency, true))
                                ) {
                                    Text(
                                        text = "≈ " + formatCurrencyValue(
                                            convertedCash,
                                            selectedCurrency
                                        ),
                                        color = Color.White,
                                        style = MaterialTheme.typography.titleLarge
                                    )
                                }

                                Text(
                                    text = "Across ${cashAccounts.size} cash accounts",
                                    color = Color(0xFFD8E8FF)
                                )

                                if (creditAccounts.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(16.dp))
                                    HorizontalDivider(
                                        color = Color.White.copy(alpha = 0.25f)
                                    )
                                    Spacer(modifier = Modifier.height(12.dp))

                                    Text(
                                        text = "Credit accounts: ${creditAccounts.size}",
                                        color = Color.White
                                    )

                                    // The same-currency check prevents adding USD credit to EUR credit
                                    // and incorrectly labeling the raw sum as a single currency.
                                    if (creditAccounts.map { it.currency }
                                            .distinct().size == 1) {
                                        Text(
                                            text = "Combined reported credit balance: " +
                                                    formatAccountBalance(
                                                        totalCredit,
                                                        creditAccounts.first().currency
                                                    ),
                                            color = Color(0xFFD8E8FF),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }

                                    // Only show a converted credit total when complete.
                                    if (allCreditConverted && anyDifferentCurrency) {
                                        Text(
                                            text = "Combined credit balance estimate: ≈ " +
                                                    formatCurrencyValue(
                                                        convertedCredit,
                                                        selectedCurrency
                                                    ),
                                            color = Color(0xFFD8E8FF),
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                    }

                    item {
                        Text(
                            text = "Your Accounts",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    if (accounts.isEmpty()) {
                        item {
                            Text("No accounts found.")
                        }
                    } else {
                        // Use the account ID as a stable list key. This helps Compose track
                        // each card even when Firebase adds, removes, or changes accounts.
                        items(
                            items = accounts,
                            key = { it.id }
                        ) { account ->

                            // Pass the account and exchange rate information.
                            AccountCard(account, display)

                        }
                    }
                }
            }
        }
    }
}

@Composable
// ACCOUNT CARD: a reusable composable for one account.
// The default display object allows existing callers to show only the
// original balance if they do not supply currency conversion information.
fun AccountCard(
    account: Account,
    display: CurrencyDisplay = CurrencyDisplay(account.currency, null, false)
) {

    val isCredit = account.type.contains("Credit", true)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        elevation = CardDefaults.cardElevation(
            defaultElevation = 3.dp
        )
    ) {
        Column(
            modifier = Modifier.padding(20.dp)
        ) {
            Text(
                text = account.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = "${account.type}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(modifier = Modifier.height(18.dp))
            HorizontalDivider()
            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = if (isCredit) {
                    "Reported Credit Balance"
                } else {
                    "Current Balance"
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )

            Spacer(modifier = Modifier.height(4.dp))

            Text(
                text = formatAccountBalance(
                    account.balance,
                    account.currency
                ),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            // Calculate the estimated balance in the
            // currency selected by the user.
            // estimate returns a formatted string or null. Null can mean the source
            // and target already match, the rates are loading, or conversion failed.
            // In every case the original balance above stays visible.
            val estimate = display.estimate(
                currencyDecimal(account.balance),
                account.currency
            )

            // Only display the conversion if it is available.
            if (estimate != null) {
                Text(
                    text = estimate,
                    style = MaterialTheme.typography.titleLarge
                )
            }
            // Only a credit account with a recorded credit limit needs this section.
            // The null check lets Kotlin safely use the Double inside this block.
            if (isCredit && account.creditLimit != null) {
                Spacer(modifier = Modifier.height(12.dp))

                // Display the original credit limit.
                Text(
                    text = "Credit Limit: " +
                            formatAccountBalance(
                                account.creditLimit,
                                account.currency
                            ),
                    style = MaterialTheme.typography.bodyMedium
                )

                // The Text call must be closed before declaring another variable.
                val limitEstimate = display.estimate(
                    currencyDecimal(account.creditLimit),
                    account.currency
                )

                if (limitEstimate != null) {
                    Text(
                        text = "Credit limit estimate: $limitEstimate",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Use the date reported by Firestore, not today's date.
            val balanceDate = account.asOfDate.ifBlank { "Not available" }

            Text(
                text = "Balance as of: $balanceDate",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

// FORMATTER: this function formats an original amount; it does not
// perform an exchange-rate calculation. It remains reusable elsewhere
// in the app, including existing code that calls it with two arguments.
fun formatAccountBalance(
    amount: Double,
    currencyCode: String
): String {
    return try {
        NumberFormat.getCurrencyInstance(Locale.US).apply {
            currency = Currency.getInstance(currencyCode)

            // USD uses two decimal places; JPY uses zero.
            val digits = currency.defaultFractionDigits
            if (digits >= 0) {
                minimumFractionDigits = digits
                maximumFractionDigits = digits
            }
        }.format(amount)
    } catch (e: IllegalArgumentException) {
        "$currencyCode ${String.format(Locale.US, "%,.2f", amount)}"
    }
}
