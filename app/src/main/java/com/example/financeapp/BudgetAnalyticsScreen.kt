package com.example.financeapp

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestore
import java.math.BigDecimal
import java.math.MathContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BudgetAnalyticsScreen(
    userId: String,
    onBackClick: () -> Unit,
    selectedCurrency: String = "USD"
) {
    // Reuse the same API and cache as Accounts and Transactions.
    // The selected currency is only an estimate; budgets use original currency.
    val display = rememberCurrencyDisplay(selectedCurrency)
    val db = remember { FirebaseFirestore.getInstance() }
    val context = LocalContext.current
    // SharedPreferences is Android's private local key-value storage.
    // Budgets remain on this device after the app closes; no Firestore writes.
    val preferences = remember(context) {
        context.getSharedPreferences("greenstack_monthly_budgets", Context.MODE_PRIVATE)
    }

    // remember(userId) clears screen state if the signed-in user changes.
    var transactions by remember(userId) { mutableStateOf<List<Transaction>>(emptyList()) }
    var accounts by remember(userId) { mutableStateOf<List<BudgetAccount>>(emptyList()) }
    var loadingTransactions by remember(userId) { mutableStateOf(true) }
    var loadingAccounts by remember(userId) { mutableStateOf(true) }
    var transactionError by remember(userId) { mutableStateOf<String?>(null) }
    var accountError by remember(userId) { mutableStateOf<String?>(null) }
    var monthChoice by remember(userId) { mutableStateOf<String?>(null) }
    var currencyChoice by remember(userId) { mutableStateOf<String?>(null) }

    // A snapshot listener receives the initial data and subsequent changes.
    // DisposableEffect removes both listeners when the screen is closed.
    DisposableEffect(userId) {
        if (userId.isBlank()) {
            transactionError = "No linked user. Please log in again."
            loadingTransactions = false
            loadingAccounts = false
            onDispose { }
        } else {
            val userRef = db.collection("Users").document(userId)
            val transactionListener = userRef.collection("transactions")
                .addSnapshotListener { snapshot, error ->
                    loadingTransactions = false
                    if (error != null || snapshot == null) {
                        transactions = emptyList()
                        transactionError = "Unable to load transactions."
                        return@addSnapshotListener
                    }
                    val loaded = mutableListOf<Transaction>()
                    for (document in snapshot.documents) {
                        // Match the fields already used by TransactionsScreen.
                        val amount = (document.get("amount") as? Number)?.toDouble()
                        val balanceAfter = (document.get("balance_after") as? Number)?.toDouble()
                        loaded.add(Transaction(
                            id = document.id,
                            accountId = (document.get("account_id") as? String) ?: "",
                            amount = amount,
                            balanceAfter = balanceAfter,
                            category = (document.get("category") as? String) ?: "Uncategorized",
                            date = (document.get("date") as? String) ?: "",
                            description = (document.get("description") as? String) ?: "",
                            type = (document.get("transaction_type") as? String) ?: "Unknown",
                            userId = (document.get("user_id") as? String) ?: userId
                        ))
                    }
                    // Replace the list instead of mutating its contents: Compose
                    // observes this state change and redraws the analytics.
                    transactions = loaded
                    transactionError = null
                }
            val accountListener = userRef.collection("accounts")
                .addSnapshotListener { snapshot, error ->
                    loadingAccounts = false
                    if (error != null || snapshot == null) {
                        accounts = emptyList()
                        accountError = "Unable to load account currencies."
                        return@addSnapshotListener
                    }
                    val loaded = mutableListOf<BudgetAccount>()
                    for (document in snapshot.documents) {
                        loaded.add(BudgetAccount(document.id, (document.get("currency") as? String)))
                    }
                    accounts = loaded
                    accountError = null
                }
            onDispose {
                transactionListener.remove()
                accountListener.remove()
            }
        }
    }
    BackHandler { onBackClick() }

    // Build the month options from Firestore dates. Also include the current
    // month, so the user can set a budget before the first transaction arrives.
    val currentMonth = remember { SimpleDateFormat("yyyy-MM", Locale.US).format(Date()) }
    val recordedMonths = mutableSetOf<String>()
    for (transaction in transactions) {
        val month = budgetMonth(transaction.date)
        if (month != null) recordedMonths.add(month)
    }
    val monthOptions = (recordedMonths + currentMonth).sortedDescending()
    // Default to the most recent month with transactions (useful for demo data).
    val month = monthChoice ?: recordedMonths.maxOrNull() ?: currentMonth
    val currencies = mutableSetOf<String>()
    for (account in accounts) {
        val code = budgetCurrency(account.currency)
        if (code != null) currencies.add(code)
    }
    // A USD option also permits setting a USD budget before accounts exist.
    val currencyOptions = (currencies + "USD").sorted()
    val currency = currencyChoice?.takeIf { it in currencyOptions }
        ?: if ("USD" in currencies || currencies.isEmpty()) "USD" else currencies.sorted().first()
    // A separate budget for each user, month and original currency.
    val budgetKey = "${userId.length}:$userId:$month:$currency"
    var budget by remember(budgetKey) {
        mutableStateOf(preferences.getString(budgetKey, null)?.let { parseMonthlyBudget(it, currency) })
    }
    var budgetInput by remember(budgetKey) { mutableStateOf(budget?.toPlainString() ?: "") }
    var budgetMessage by remember(budgetKey) { mutableStateOf<String?>(null) }

    // Recompute only when the underlying data or selected filters change.
    // BigDecimal avoids extra binary rounding during monetary addition.
    val analytics = remember(transactions, accounts, month, currency) {
        calculateMonthlyAnalytics(transactions, accounts, month, currency)
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text("Budget & Analytics") }, navigationIcon = {
            TextButton(onClick = onBackClick) { Text("Back") }
        })
    }) { innerPadding ->
        val error = transactionError ?: accountError
        when {
            loadingTransactions || loadingAccounts -> Box(
                Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center
            ) { CircularProgressIndicator() }
            error != null -> Box(
                Modifier.fillMaxSize().padding(innerPadding).padding(16.dp), contentAlignment = Alignment.Center
            ) { Text(error, color = MaterialTheme.colorScheme.error) }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(innerPadding).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 16.dp)
            ) {
                item {
                    BudgetDropdown("Month", monthOptions, month) { monthChoice = it }
                    Spacer(Modifier.height(10.dp))
                    BudgetDropdown("Budget / account currency", currencyOptions, currency) { currencyChoice = it }
                    Text("Totals use the original account currency. Settings changes estimates only.",
                        style = MaterialTheme.typography.bodySmall)
                    if (currency != display.target) {
                        Text(currencyStatus(display), style = MaterialTheme.typography.bodySmall)
                    }
                }
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Monthly overview", style = MaterialTheme.typography.titleLarge)
                            BudgetAmount("Income", analytics.income, currency, display)
                            HorizontalDivider()
                            BudgetAmount("Spending", analytics.spending, currency, display)
                            HorizontalDivider()
                            BudgetAmount("Net classified activity", analytics.net, currency, display)
                        }
                    }
                }
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Monthly budget", style = MaterialTheme.typography.titleLarge)
                            OutlinedTextField(
                                value = budgetInput,
                                onValueChange = { budgetInput = it; budgetMessage = null },
                                label = { Text("Spending limit ($currency)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            Button(onClick = {
                                val entered = parseMonthlyBudget(budgetInput, currency)
                                if (entered == null) {
                                    budgetMessage = "Enter a positive amount using valid $currency decimal places."
                                } else {
                                    // apply stores this budget locally without a Firebase request.
                                    preferences.edit().putString(budgetKey, entered.toPlainString()).apply()
                                    budget = entered
                                    budgetMessage = "Budget saved on this device."
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Save Budget") }
                            val message = budgetMessage
                            if (message != null) Text(message, style = MaterialTheme.typography.bodySmall)
                            val saved = budget
                            if (saved != null) {
                                BudgetProgress(analytics.spending, saved, currency, display)
                                TextButton(onClick = {
                                    preferences.edit().remove(budgetKey).apply()
                                    budget = null
                                    budgetInput = ""
                                    budgetMessage = "Budget cleared."
                                }) { Text("Clear Budget") }
                            } else Text("Set a spending limit to track your progress.")
                            Text("Budgets are saved locally, separately for each month and currency.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                item { SpendingCategories(analytics, currency, display) }
                item {
                    // The dataset does not have a guaranteed expense classification.
                    // Be explicit about what is counted instead of overstating accuracy.
                    Text("About these totals", style = MaterialTheme.typography.titleMedium)
                    Text("Income includes Income/Interest deposits. Spending includes purchases and recognized expense payments. Transfers, repayments, refunds and unclassified records are excluded.", style = MaterialTheme.typography.bodySmall)
                    if (analytics.excluded > 0) Text("${analytics.excluded} record(s) excluded for this month and currency.", style = MaterialTheme.typography.bodySmall)
                    if (analytics.unknownCurrency > 0) Text("${analytics.unknownCurrency} record(s) this month have unknown currencies.", style = MaterialTheme.typography.bodySmall)
                    if (analytics.unknownDate > 0) Text("${analytics.unknownDate} record(s) across all dates have missing or invalid dates.", style = MaterialTheme.typography.bodySmall)
                    Text("Conversions use recent reference rates, not transaction-date rates.", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

// A reusable dropdown keeps the screen code smaller. The parent owns the
// selection; this function only reports the selected option through a callback.
@Composable
private fun BudgetDropdown(title: String, options: List<String>, selected: String, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Text(title, style = MaterialTheme.typography.titleSmall)
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) { Text(selected) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(option) }, onClick = {
                    onSelect(option)
                    expanded = false
                })
            }
        }
    }
}

// Keep the original value visible even if the API request fails.
@Composable
private fun BudgetAmount(label: String, amount: BigDecimal, currency: String, display: CurrencyDisplay) {
    Text(label, style = MaterialTheme.typography.labelLarge)
    Text(formatCurrencyValue(amount, currency), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    val estimate = display.estimate(amount, currency)
    if (estimate != null) Text(estimate, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun BudgetProgress(spent: BigDecimal, limit: BigDecimal, currency: String, display: CurrencyDisplay) {
    val remaining = limit.subtract(spent)
    val ratio = spent.divide(limit, MathContext.DECIMAL128)
    val percent = ratio.multiply(BigDecimal(100)).setScale(0, java.math.RoundingMode.HALF_UP)
    val overBudget = remaining.signum() < 0
    BudgetAmount("Budget limit", limit, currency, display)
    Text("${percent.toPlainString()}% of budget used")
    // The progress bar cannot grow beyond its container. The text still shows
    // the real percentage, even when spending exceeds 100% of the budget.
    BudgetBar(ratio.toFloat().coerceIn(0f, 1f), overBudget)
    BudgetAmount(if (overBudget) "Over budget by" else "Remaining budget", remaining.abs(), currency, display)
}

@Composable
private fun BudgetBar(fraction: Float, warning: Boolean = false) {
    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(
            if (warning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
        ))
    }
}

@Composable
private fun SpendingCategories(analytics: MonthlyAnalytics, currency: String, display: CurrencyDisplay) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Spending by category", style = MaterialTheme.typography.titleLarge)
            if (analytics.categories.isEmpty()) {
                Text("No recognized spending for this month and currency.")
            } else {
                // Sort largest expenses first. Each bar shows its share of
                // classified spending, NOT its share of the monthly budget.
                val sorted = analytics.categories.entries.sortedByDescending { it.value }
                for ((category, amount) in sorted) {
                    BudgetAmount(category, amount, currency, display)
                    val share = amount.divide(analytics.spending, MathContext.DECIMAL128)
                    val percent = share.multiply(BigDecimal(100)).setScale(1, java.math.RoundingMode.HALF_UP)
                    Text("${percent.toPlainString()}% of spending", style = MaterialTheme.typography.bodySmall)
                    BudgetBar(share.toFloat().coerceIn(0f, 1f))
                }
            }
        }
    }
}
