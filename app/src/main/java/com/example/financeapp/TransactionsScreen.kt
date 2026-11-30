// TRANSACTIONS SCREEN — read-only transaction history.
// Reads both transactions and account metadata because transaction documents
// contain account_id but do not contain their own currency field.
// The selected currency is used only to display estimates at recent rates.
package com.example.financeapp

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import java.math.BigDecimal
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

// Only the name and currency are needed from the accounts collection here.
private data class TransactionAccountInfo(
    val id: String,
    val name: String,
    val currency: String?
)

// The value is used by the filter; the label is what the user sees.
// A null value represents the "All" option.
private data class TransactionFilterOption(val value: String?, val label: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
// The screen receives the signed-in Users document ID, a callback for
// returning home, and the display currency chosen in Settings.
fun TransactionsScreen(userId: String, onBackClick: () -> Unit, selectedCurrency: String = "USD") {
    // Request/reuse rates once for this screen. Pass this object to the
    // summary, transaction cards and detail dialog. The cards do not contact the API.
    val display = rememberCurrencyDisplay(selectedCurrency)
    // remember(userId) resets the state when the selected user changes.
    // mutableStateOf tells Compose to update the UI when a value changes.
    var transactions by remember(userId) { mutableStateOf<List<Transaction>>(emptyList()) }
    var accounts by remember(userId) { mutableStateOf<List<TransactionAccountInfo>>(emptyList()) }
    var loadingTransactions by remember(userId) { mutableStateOf(true) }
    var loadingAccounts by remember(userId) { mutableStateOf(true) }
    var transactionError by remember(userId) { mutableStateOf<String?>(null) }
    var accountError by remember(userId) { mutableStateOf<String?>(null) }

    // Filter state: null means no restriction (All accounts/types/dates).
    // The selected transaction ID controls whether a detail dialog is visible.
    var selectedAccountId by remember(userId) { mutableStateOf<String?>(null) }
    var selectedType by remember(userId) { mutableStateOf<String?>(null) }
    var selectedMonth by remember(userId) { mutableStateOf<String?>(null) }
    var selectedTransactionId by remember(userId) { mutableStateOf<String?>(null) }
    val db = remember { FirebaseFirestore.getInstance() }

    // A snapshot listener receives the initial data and later database changes.
    // DisposableEffect lets us remove the listeners when this screen closes.
    DisposableEffect(userId) {
        if (userId.isBlank()) {
            loadingTransactions = false
            loadingAccounts = false
            transactionError = "No user selected. Please log in again."
            onDispose { }
        } else {
            // Both collections belong to the same signed-in user. The database
            // listeners below are independent because either read can fail.
            val userRef = db.collection("Users").document(userId)
            val transactionListener = userRef.collection("transactions")
                // This callback runs when Firestore first loads or changes records.
                // A snapshot contains the matching documents; error means the read failed.
                .addSnapshotListener { snapshot, error ->
                    loadingTransactions = false
                    if (error != null || snapshot == null) {
                        transactions = emptyList()
                        transactionError = "Unable to load transactions."
                        return@addSnapshotListener
                    }
                    // Convert each document into an ordinary Kotlin object.
                    // Build a fresh list before replacing Compose state. Assigning the
                    // finished list triggers recomposition, which refreshes the visible UI.
                    val newTransactions = mutableListOf<Transaction>()
                    for (document in snapshot.documents) {
                        val item = Transaction(
                            // Use the actual document ID, which is unique in this collection.
                            id = document.id,
                            // account_id links to a document in the accounts collection.
                            // The amount and balance_after may be absent, so keep them nullable.
                            accountId = (document.get("account_id") as? String) ?: "",
                            amount = readTransactionNumber(document.get("amount")),
                            balanceAfter = readTransactionNumber(document.get("balance_after")),
                            category = (document.get("category") as? String) ?: "Uncategorized",
                            date = (document.get("date") as? String) ?: "",
                            description = (document.get("description") as? String) ?: "No description",
                            type = (document.get("transaction_type") as? String) ?: "Unknown",
                            userId = (document.get("user_id") as? String) ?: userId
                        )
                        newTransactions.add(item)
                    }
                    // The database uses YYYY-MM-DD strings, so string sorting puts
                    // newer dates first. IDs provide a stable order on the same date,
                    // not a verified time of day.
                    transactions = newTransactions.sortedWith(
                        compareByDescending<Transaction> { it.date }.thenByDescending { it.id }
                    )
                    transactionError = null
                }

            // A transaction has an account_id, but no name or currency field.
            // Read the current account metadata to fill in those display details.
            // Join account metadata by ID when rendering records. Do not assume
            // all transactions are USD just because many sample records use USD.
            val accountListener = userRef.collection("accounts")
                .addSnapshotListener { snapshot, error ->
                    loadingAccounts = false
                    if (error != null || snapshot == null) {
                        accounts = emptyList()
                        accountError = "Unable to load account names and currencies."
                        return@addSnapshotListener
                    }
                    val newAccounts = mutableListOf<TransactionAccountInfo>()
                    for (document in snapshot.documents) {
                        val name = (document.get("account_name") as? String) ?: document.id
                        val currency = (document.get("currency") as? String)
                        newAccounts.add(TransactionAccountInfo(document.id, name, currency))
                    }
                    accounts = newAccounts
                    accountError = null
                }
            // The cleanup block removes BOTH listeners when the screen closes
            // or the user changes. This avoids unnecessary reads and stale callbacks.
            onDispose {
                transactionListener.remove()
                accountListener.remove()
            }
        }
    }

    // Build filter options using actual records, rather than hardcoded categories.
    val accountOptions = mutableListOf(TransactionFilterOption(null, "All accounts"))
    // A set stores unique values. add returns true only for a new value,
    // so it is useful for preventing duplicate dropdown options.
    val knownIds = mutableSetOf<String>()
    for (account in accounts) {
        if (knownIds.add(account.id)) {
            accountOptions.add(TransactionFilterOption(account.id, "${account.name} (${account.id})"))
        }
    }
    // Include an account ID found in transaction history even if its
    // account document is missing, so it is still possible to filter it.
    for (transaction in transactions) {
        if (knownIds.add(transaction.accountId)) {
            accountOptions.add(TransactionFilterOption(transaction.accountId,
                if (transaction.accountId.isBlank()) "Unknown account" else transaction.accountId))
        }
    }
    // Build these options from the real data. If the database introduces
    // another transaction type or month, no hardcoded list needs updating.
    val typeOptions = mutableListOf(TransactionFilterOption(null, "All types"))
    val monthOptions = mutableListOf(TransactionFilterOption(null, "All dates"))
    val knownTypes = mutableSetOf<String>()
    val knownMonths = mutableSetOf<String>()
    for (transaction in transactions) {
        if (knownTypes.add(transaction.type)) {
            typeOptions.add(TransactionFilterOption(transaction.type, transaction.type))
        }
        val month = transactionMonth(transaction.date)
        if (knownMonths.add(month)) {
            monthOptions.add(TransactionFilterOption(month, month))
        }
    }

    // These are ordinary derived values, not extra mutable state.
    // Recomposition rebuilds the list whenever the selected filters change.
    // Each transaction must satisfy ALL three selected filters.
    // The || operator means either no filter is active or the value matches.
    // The && operator requires every match condition to be true.
    val filteredTransactions = mutableListOf<Transaction>()
    for (transaction in transactions) {
        val matchesAccount = selectedAccountId == null || transaction.accountId == selectedAccountId
        val matchesType = selectedType == null || transaction.type == selectedType
        val matchesMonth = selectedMonth == null || transactionMonth(transaction.date) == selectedMonth
        if (matchesAccount && matchesType && matchesMonth) {
            filteredTransactions.add(transaction)
        }
    }

    // Use the latest version of the selected record if Firestore updates it.
    var selectedTransaction: Transaction? = null
    for (transaction in transactions) {
        if (transaction.id == selectedTransactionId) {
            selectedTransaction = transaction
            break
        }
    }
    val details = selectedTransaction
    // Android system Back should close an open detail dialog first.
    // If no dialog is open, call the parent’s navigation callback.
    BackHandler {
        if (details != null) selectedTransactionId = null else onBackClick()
    }

    // UI SECTION: show the top bar, loading or error state, then the
    // scrollable filters, summary and matching transaction cards.
    Scaffold(topBar = {
        TopAppBar(title = { Text("Transactions") }, navigationIcon = {
            TextButton(onClick = onBackClick) { Text("Back") }
        })
    }) { innerPadding ->
        val error = transactionError
        when {
            loadingTransactions || loadingAccounts -> {
                Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            error != null -> {
                Box(Modifier.fillMaxSize().padding(innerPadding).padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(error, color = MaterialTheme.colorScheme.error)
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Spacer(Modifier.height(4.dp))
                        // These messages describe exchange-rate availability and the
                        // meaning of the estimates. Historical transactions are converted
                        // using recent rates, not transaction-date exchange rates.

                        //Show Status if Currency has appeared
                        //Text(currencyStatus(display), style = MaterialTheme.typography.bodySmall)
                        Text("Conversions use recent rates, not rates on the transaction date.", style = MaterialTheme.typography.bodySmall)
                        val warning = accountError
                        if (warning != null) Text(warning, color = MaterialTheme.colorScheme.error)
                        TransactionFilter("Account", accountOptions, selectedAccountId) { selectedAccountId = it }
                        TransactionFilter("Transaction type", typeOptions, selectedType) { selectedType = it }
                        TransactionFilter("Month", monthOptions, selectedMonth) { selectedMonth = it }

                        // Resetting each filter to null restores the complete history.
                        // Compose automatically rebuilds the filtered list after these updates.
                        TextButton(onClick = {
                            selectedAccountId = null
                            selectedType = null
                            selectedMonth = null
                        }) { Text("Clear filters") }
                    }
                    item {
                        // Pass the FILTERED list, not the full history. Summary totals
                        // should match the transaction rows currently visible to the user.
                        TransactionSummary(filteredTransactions, accounts, display)
                    }
                    item {
                        Text("Transaction History (${filteredTransactions.size})", style = MaterialTheme.typography.titleLarge)
                    }
                    if (filteredTransactions.isEmpty()) {
                        item { Text("No matching transactions.") }
                    } else {
                        // The key identifies each row even if the list changes.
                        items(filteredTransactions, key = { it.id }) { transaction ->
                            // Resolve the account ID into a name and currency before displaying
                            // this card. If the lookup fails, account is null and conversion is skipped.
                            val account = findTransactionAccount(accounts, transaction.accountId)
                            TransactionCard(transaction, account, display) { selectedTransactionId = transaction.id }
                        }
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }
    }
    // The dialog exists only while a valid selected record is available.
    // Closing it clears the selected ID so Compose removes it from the UI.
    if (details != null) {
        val account = findTransactionAccount(accounts, details.accountId)
        TransactionDetails(details, account, display) { selectedTransactionId = null }
    }
}

// Firestore numbers can be integers or doubles. A safe cast accepts either.
// Missing, nonnumeric or non-finite values are not silently turned into zero.
// HELPER FUNCTIONS: private means these helpers are used only in this file.
// A safe cast as? returns null instead of throwing on an unexpected type.
private fun readTransactionNumber(value: Any?): Double? {
    val number = value as? Number ?: return null
    val result = number.toDouble()
    if (!result.isFinite()) return null
    return result
}

// Extract a month label from the stored date without requiring a new
// database field. Unknown dates remain filterable under a fallback label.
private fun transactionMonth(date: String): String {
    // The confirmed date format is YYYY-MM-DD. Extract YYYY-MM for the filter.
    if (date.length == 10 && date[4] == '-' && date[7] == '-') return date.substring(0, 7)
    return "Unknown month"
}

// Linear search: examine each account until the document ID matches.
// This is similar to a Java enhanced for-loop; null means no match.
private fun findTransactionAccount(accounts: List<TransactionAccountInfo>, id: String): TransactionAccountInfo? {
    for (account in accounts) {
        if (account.id == id) return account
    }
    return null
}

private fun knownCurrency(code: String?): String? {
    if (code.isNullOrBlank()) return null
    val normalized = code.trim().uppercase(Locale.US)
    // Currency.getInstance throws if the stored code is not recognized.
    return try {
        Currency.getInstance(normalized)
        normalized
    } catch (e: IllegalArgumentException) {
        null
    }
}

// Format the ORIGINAL transaction amount. Unknown currencies are
// explicitly labeled instead of attaching a misleading dollar symbol.
private fun transactionMoney(amount: BigDecimal?, currencyCode: String?): String {
    if (amount == null) return "Unavailable"
    val code = knownCurrency(currencyCode)
    if (code == null) return "${amount.toPlainString()} (currency unknown)"
    val currency = Currency.getInstance(code)
    val formatter = NumberFormat.getCurrencyInstance(Locale.US)
    formatter.currency = currency
    // Set the correct currency precision explicitly (JPY, for example, uses 0).
    val digits = currency.defaultFractionDigits
    if (digits >= 0) {
        formatter.minimumFractionDigits = digits
        formatter.maximumFractionDigits = digits
    }
    return formatter.format(amount) + " " + code
}

// Use BigDecimal for decimal addition and conversion. Missing or
// non-finite numbers stay null rather than becoming zero.
private fun transactionDecimal(amount: Double?): BigDecimal? {
    if (amount == null || !amount.isFinite()) return null
    return BigDecimal.valueOf(amount)
}

@Composable
// DROPDOWN: this reusable composable takes a list of options and a callback.
// The callback sends the selected value back to TransactionsScreen,
// which owns the filter state.
private fun TransactionFilter(
    title: String,
    options: List<TransactionFilterOption>,
    selectedValue: String?,
    onSelection: (String?) -> Unit
) {
    // Each dropdown has its own local expanded state.
    var expanded by remember { mutableStateOf(false) }
    // Find the label that corresponds to the current filter value.
    // The displayed label can be different from the actual stored ID.
    var selectedLabel = selectedValue ?: "All"
    for (option in options) {
        if (option.value == selectedValue) {
            selectedLabel = option.label
            break
        }
    }
    Text(title, style = MaterialTheme.typography.titleSmall)
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(selectedLabel)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(option.label) }, onClick = {
                    // Tell the parent which option was selected, then close the menu.
                    // The parent state change causes the filtered history to redraw.
                    onSelection(option.value)
                    expanded = false
                })
            }
        }
    }
}

// The totals are separated by currency. Never add USD and JPY together.
private data class TransactionTotals(
    var incoming: BigDecimal = BigDecimal.ZERO,
    var outgoing: BigDecimal = BigDecimal.ZERO
)

@Composable
// SUMMARY: group incoming and outgoing amounts by original currency.
// Positive/negative signs represent recorded activity, not necessarily
// true income or expenses (transfers and repayments may be included).
private fun TransactionSummary(transactions: List<Transaction>, accounts: List<TransactionAccountInfo>, display: CurrencyDisplay) {
    // Map key = ISO currency code; map value = running incoming/outgoing totals.
    // The excluded counter reports records that cannot be safely summarized.
    val totals = mutableMapOf<String, TransactionTotals>()
    var excluded = 0
    for (transaction in transactions) {
        val account = findTransactionAccount(accounts, transaction.accountId)
        val currency = knownCurrency(account?.currency)
        val amount = transactionDecimal(transaction.amount)
        // Skip records without reliable numeric amounts or account currency.
        // They remain in the history but must not distort the summary.
        if (currency == null || amount == null) {
            excluded += 1
            continue
        }
        // Create a new bucket only the first time we encounter a currency.
        // Later records in that currency reuse the same running totals.
        var total = totals[currency]
        if (total == null) {
            total = TransactionTotals()
            totals[currency] = total
        }
        // Use decimal arithmetic when adding monetary values.
        if (amount.signum() > 0) total.incoming = total.incoming.add(amount)
        // Outgoing amounts are presented as positive magnitudes. abs()
        // removes the negative sign without modifying the transaction itself.
        if (amount.signum() < 0) total.outgoing = total.outgoing.add(amount.abs())
    }
    Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.primaryContainer
    )) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Filtered activity", style = MaterialTheme.typography.titleLarge)
            if (totals.isEmpty()) Text("No amounts with known currencies to summarize.")
            for ((currency, total) in totals) {
                Text(currency, fontWeight = FontWeight.Bold)
                Text("Incoming: ${transactionMoney(total.incoming, currency)}")
                Text("Outgoing: ${transactionMoney(total.outgoing, currency)}")
                // Convert each currency bucket separately. This preserves the original
                // totals and avoids summing different currency denominations directly.
                val incomingEstimate = display.estimate(total.incoming, currency)
                val outgoingEstimate = display.estimate(total.outgoing, currency)
                if (incomingEstimate != null && outgoingEstimate != null) {
                    Text("Incoming: $incomingEstimate")
                    Text("Outgoing: $outgoingEstimate")
                }
            }
            if (excluded > 0) Text("$excluded record(s) excluded from totals: missing amount or currency.")
            Text("Recorded positive and negative amounts, including transfers. Not an income or spending report.", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
// TRANSACTION CARD: shows the description, signed original amount,
// category, type, linked account, and date. onClick opens the details.
private fun TransactionCard(transaction: Transaction, account: TransactionAccountInfo?, display: CurrencyDisplay, onClick: () -> Unit) {
    val amount = transactionDecimal(transaction.amount)
    val money = transactionMoney(amount, account?.currency)
    // Only positive amounts need an added plus sign. The money formatter
    // already displays the negative sign for withdrawals/purchases.
    val sign = if (amount != null && amount.signum() > 0) "+" else ""
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(transaction.description, modifier = Modifier.weight(1f).padding(end = 12.dp), fontWeight = FontWeight.Bold)
                Text(sign + money, fontWeight = FontWeight.Bold)
            }
            // Append an estimate underneath the original amount only when a
            // valid rate exists and the source differs from the chosen currency.
            val estimate = display.estimate(amount, account?.currency)
            if (estimate != null) Text(estimate, style = MaterialTheme.typography.bodyMedium)
            Text("${transaction.category} • ${transaction.type}", style = MaterialTheme.typography.bodyMedium)
            Text("${account?.name ?: transaction.accountId.ifBlank { "Unknown account" }} • ${transaction.date.ifBlank { "Unknown date" }}", style = MaterialTheme.typography.bodySmall)
            Text("Tap for details", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
// DETAIL DIALOG: displays the selected record and the reported historical
// balance after the transaction. It uses the same shared currency rates.
private fun TransactionDetails(transaction: Transaction, account: TransactionAccountInfo?, display: CurrencyDisplay, onClose: () -> Unit) {
    // AlertDialog displays details without introducing a new activity or route.
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Transaction Details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(transaction.description, style = MaterialTheme.typography.titleMedium)
                Text("Amount: ${transactionMoney(transactionDecimal(transaction.amount), account?.currency)}")
                val amountEstimate = display.estimate(transactionDecimal(transaction.amount), account?.currency)
                if (amountEstimate != null) Text("Amount estimate: $amountEstimate")
                Text("Date: ${transaction.date.ifBlank { "Unknown date" }}")
                Text("Account: ${account?.name ?: "Unknown account"}")
                Text("Account ID: ${transaction.accountId}")
                Text("Category: ${transaction.category}")
                Text("Type: ${transaction.type}")
                Text("Reported balance after: ${transactionMoney(transactionDecimal(transaction.balanceAfter), account?.currency)}")
                // This is an estimate of the recorded balance_after using recent rates,
                // not the current account balance or an actual historical conversion.
                val balanceEstimate = display.estimate(transactionDecimal(transaction.balanceAfter), account?.currency)
                if (balanceEstimate != null) Text("Balance estimate: $balanceEstimate")
                Text("Transaction ID: ${transaction.id}")
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } }
    )
}
