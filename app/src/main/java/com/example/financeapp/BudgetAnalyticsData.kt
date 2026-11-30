package com.example.financeapp

import java.math.BigDecimal
import java.text.SimpleDateFormat
import java.util.Currency
import java.util.Locale

// This file contains only ordinary Kotlin data and calculations.
// Keeping the arithmetic separate from Compose makes it easier to test.
internal data class BudgetAccount(val id: String, val currency: String?)

internal data class MonthlyAnalytics(
    val income: BigDecimal,
    val spending: BigDecimal,
    val categories: Map<String, BigDecimal>,
    val excluded: Int,
    val unknownCurrency: Int,
    val unknownDate: Int
) {
    // This is the net of classified income and expenses, not an account balance.
    val net: BigDecimal get() = income.subtract(spending)
}

internal fun budgetCurrency(code: String?): String? {
    if (code.isNullOrBlank()) return null
    return try {
        val currency = Currency.getInstance(code.trim().uppercase(Locale.US))
        if (currency.defaultFractionDigits >= 0) currency.currencyCode else null
    } catch (e: IllegalArgumentException) {
        null
    }
}

// The stored date is a string, such as 2026-05-01. Check its validity
// before extracting the year and month so bad dates cannot affect a budget.
internal fun budgetMonth(date: String): String? {
    if (!Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").matches(date)) return null
    val parser = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    parser.isLenient = false
    return try {
        parser.parse(date) ?: return null
        date.substring(0, 7)
    } catch (e: java.text.ParseException) {
        null
    }
}

private enum class ActivityKind { INCOME, EXPENSE, EXCLUDED }

// Payment is ambiguous: it might be rent, or it might be moving money
// onto a credit card. Only recognize payment categories that clearly
// represent ordinary expenses. Add more categories after checking the data.
private val expensePaymentCategories = setOf(
    "housing", "rent", "utilities", "bills", "dining", "groceries",
    "food", "shopping", "transportation", "transport", "gas", "fuel",
    "insurance", "healthcare", "medical", "education", "entertainment",
    "subscriptions", "travel", "taxes", "fees", "personal care"
)

private fun classify(transaction: Transaction, amount: BigDecimal): ActivityKind {
    val type = transaction.type.trim().lowercase(Locale.US)
    val category = transaction.category.trim().lowercase(Locale.US)
    val description = transaction.description.trim().lowercase(Locale.US)
    val combined = "$type $category $description"
    // Ignore explicitly labeled transfers, card repayments, refunds and
    // adjustments. These are not new spending or earned income.
    val excludedMarkers = listOf(
        "transfer", "credit card payment", "credit card repayment", "card payment",
        "card repayment", "credit payment", "credit repayment", "credit card payoff",
        "credit card bill", "repayment", "refund", "reversal", "adjustment"
    )
    for (marker in excludedMarkers) {
        if (combined.contains(marker)) return ActivityKind.EXCLUDED
    }
    if (amount.signum() > 0 && type == "deposit" &&
        (category == "income" || category == "interest")) {
        return ActivityKind.INCOME
    }
    if (amount.signum() < 0 && (type == "purchase" ||
            (type == "payment" && category in expensePaymentCategories))) {
        return ActivityKind.EXPENSE
    }
    return ActivityKind.EXCLUDED
}

internal fun calculateMonthlyAnalytics(
    transactions: List<Transaction>, accounts: List<BudgetAccount>,
    month: String, currency: String
): MonthlyAnalytics {
    var income = BigDecimal.ZERO
    var spending = BigDecimal.ZERO
    var excluded = 0
    var unknownCurrency = 0
    var unknownDate = 0
    val categories = mutableMapOf<String, BigDecimal>()
    // A map connects the transaction's account_id to its ORIGINAL currency.
    val currencyById = mutableMapOf<String, String?>()
    for (account in accounts) currencyById[account.id] = budgetCurrency(account.currency)

    for (transaction in transactions) {
        val recordMonth = budgetMonth(transaction.date)
        if (recordMonth == null) {
            unknownDate++ // Cannot tell which month this belongs to.
            continue
        }
        if (recordMonth != month) continue
        val code = currencyById[transaction.accountId]
        if (code == null) {
            unknownCurrency++ // Do not assume missing currency means USD.
            continue
        }
        if (code != currency) continue // Never add unlike currencies.
        val rawAmount = transaction.amount
        if (rawAmount == null || !rawAmount.isFinite()) {
            excluded++
            continue
        }
        val amount = BigDecimal.valueOf(rawAmount)
        when (classify(transaction, amount)) {
            ActivityKind.INCOME -> income = income.add(amount)
            ActivityKind.EXPENSE -> {
                // Expenses are stored as negatives. Display spending as a positive total.
                val expense = amount.abs()
                spending = spending.add(expense)
                val name = transaction.category.trim().ifBlank { "Uncategorized" }
                    .lowercase(Locale.US).replaceFirstChar { it.titlecase(Locale.US) }
                val previous = categories[name] ?: BigDecimal.ZERO
                categories[name] = previous.add(expense)
            }
            ActivityKind.EXCLUDED -> excluded++
        }
    }
    return MonthlyAnalytics(income, spending, categories, excluded, unknownCurrency, unknownDate)
}

// Accept a positive decimal amount, with the precision of the budget currency.
// A JPY budget uses whole yen; USD budgets may have two decimal places.
internal fun parseMonthlyBudget(input: String, currency: String): BigDecimal? {
    val text = input.trim()
    if (!Regex("[0-9]{1,12}(\\.[0-9]{1,3})?").matches(text)) return null
    val amount = text.toBigDecimalOrNull() ?: return null
    val code = budgetCurrency(currency) ?: return null
    val digits = Currency.getInstance(code).defaultFractionDigits
    if (amount.signum() <= 0 || amount.scale() > digits) return null
    return amount
}
