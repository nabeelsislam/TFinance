//CURRENCY CONVERSION — shared helper for GreenStack.
//This file has no Firebase writes and does not move money.
//Flow: request rates -> parse JSON -> cache rates -> convert amounts -> format text.


package com.example.financeapp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.math.BigDecimal
import java.math.MathContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale

// F our currencies already offered in SettingsScreen.kt.
private val supportedCurrencies = listOf("USD", "EUR", "JPY", "GBP")

//Downloaded set of rates.
//For target JPY, rates["USD"] means how many JPY one USD is worth.
//The dates map records the reference date for each source currency.
data class CurrencyRates(
    val target: String,
    val rates: Map<String, BigDecimal>,
    val dates: Map<String, String>
)


// A shared object is similar to a Java class with static methods and fields.
object CurrencyConverter {

    //The download time is different from the reference date supplied by the API.
    //We use download time to decide when another request is necessary.
    private data class CachedRates(val data: CurrencyRates, val downloadedAt: Long)

    //A map is a HashMap: the key is the target currency,
    //String is the target currency and Cashed Rates is value
    private val cache = mutableMapOf<String, CachedRates>()
    private const val CACHE_TIME = 60 * 60 * 1000L // One hour, in milliseconds.

    // suspend means this function can wait for asynchronous work without
    // requiring the caller to block the main thread. Call it from a coroutine.
    // The target must be one of the four Settings options.
    suspend fun getRates(target: String): CurrencyRates {
        require(target in supportedCurrencies)

        // synchronized protects the shared cache if two threads access it.
        // Check the cache first. If the last successful download was less than
        // one hour ago, return it immediately instead of making another HTTP request.
        val cached = synchronized(cache) { cache[target] }
        if (cached != null && System.currentTimeMillis() - cached.downloadedAt in 0 until CACHE_TIME) {
            return cached.data
        }

        // Network requests must not block the Android UI thread.
        // withContext switches the coroutine to a thread pool for input/output.
        // This is important because opening a URL and reading a response can take time.
        val result = withContext(Dispatchers.IO) {
            // Frankfurter accepts several quote currencies in a single request.
            // There is no need to download a rate from a currency to itself.
            val otherCurrencies = mutableListOf<String>()
            for (currency in supportedCurrencies) {
                if (currency != target) otherCurrencies.add(currency)
            }

            // Request only currency codes, never balances, emails or user IDs.
            val address = "https://api.frankfurter.dev/v2/rates?base=$target" +
                    "&quotes=${otherCurrencies.joinToString(",")}"

            // HttpURLConnection is built into Android/Java. Opening the connection
            // creates a request object; reading the response code actually contacts the server.
            // Timeouts limit how long a connection/read can stall (values are milliseconds).
            val connection = URL(address).openConnection() as HttpURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000

            try {
                // HTTP 200 means the request succeeded. Anything else is treated as a
                // failure so we never parse an error page as valid exchange-rate data.
                if (connection.responseCode != 200) {
                    error("Exchange rate request failed: ${connection.responseCode}")
                }
                // use closes the reader automatically after reading the JSON.
                val response = connection.inputStream.bufferedReader().use { it.readText() }
                parseRates(target, response)
                // finally runs whether the request succeeds or throws an exception.
                // Disconnecting releases the underlying network connection.
            } finally {
                connection.disconnect()
            }
        }

        // Only successful, complete responses reach this line. Save the rates so
        // other screens can reuse them without contacting the API again.
        synchronized(cache) { cache[target] = CachedRates(result, System.currentTimeMillis()) }
        return result
    }


    // v2 returns an array of objects, each with base, quote, rate and date.
    internal fun parseRates(target: String, response: String): CurrencyRates {
        // The API sends a JSON array (a list of objects). JSONArray lets us
        // read those objects one at a time rather than manually splitting text.
        val json = JSONArray(response)
        // A currency converts to itself at a rate of exactly 1. BigDecimal
        // represents decimal values without introducing extra binary rounding errors.
        val rates = mutableMapOf(target to BigDecimal.ONE)
        val dates = mutableMapOf<String, String>()
        // until excludes the ending number, so the loop covers indices 0 through
        // length - 1. Every row contains a base, quote, rate and reference date.
        for (index in 0 until json.length()) {
            val row = json.getJSONObject(index)
            val base = row.getString("base").uppercase(Locale.US)
            val quote = row.getString("quote").uppercase(Locale.US)
            // Ignore rows that are not relevant to the request. continue skips
            // this row and proceeds to the next iteration of the loop.
            if (base != target || quote !in supportedCurrencies || quote == target) continue
            val rate = row.getString("rate").toBigDecimalOrNull()
            val date = row.getString("date")
            if (rate == null || rate.signum() <= 0 || date.isBlank()) continue

            // If 1 JPY = 0.006 USD, divide USD by 0.006 to get JPY.
            // Store that reciprocal so later conversions only need multiplication.
            // The API gives target -> quote, but the UI needs quote -> target.
            // Take the reciprocal (1 / rate) and store it under the source currency.
            // DECIMAL128 supplies 34 significant digits for non-terminating divisions.
            rates[quote] = BigDecimal.ONE.divide(rate, MathContext.DECIMAL128)
            dates[quote] = date
        }
        // Do not cache an incomplete response as a successful download.
        for (currency in supportedCurrencies) {
            require(rates.containsKey(currency)) { "Missing rate for $currency" }
        }
        return CurrencyRates(target, rates, dates)
    }

    // Return null when a conversion cannot be calculated. Never invent a rate.
    // This is a pure calculation: it does not contact the API or change Firebase.
    // A question mark after a type means the value can be null.
    // Return null when required information is missing instead of guessing.
    fun convert(amount: BigDecimal?, from: String?, target: String, rates: CurrencyRates?): BigDecimal? {
        if (amount == null || from.isNullOrBlank()) return null
        val source = from.trim().uppercase(Locale.US)
        // Converting USD to USD, for example, does not require a downloaded rate.
        // For other currencies, verify that the cached data matches the requested target.
        if (source == target) return amount
        if (rates == null || rates.target != target) return null
        // The map lookup can return null when a source currency is unsupported.
        // The Elvis operator ?: returns early in that case.
        val rate = rates.rates[source] ?: return null
        return amount.multiply(rate, MathContext.DECIMAL128)
    }
}

// A screen can reuse this state helper rather than writing another API request.
// This is the UI-facing wrapper. It bundles the selected currency, the rates
// (if available), and the loading flag so we can pass one object to each card.
data class CurrencyDisplay(val target: String, val rates: CurrencyRates?, val loading: Boolean) {
    fun convert(amount: BigDecimal?, from: String?): BigDecimal? {
        return CurrencyConverter.convert(amount, from, target, rates)
    }

    // Use estimate when the UI needs a ready-to-display string.
    // Return null when the original currency already matches the target so
    // we do not display the same amount twice. The approximation sign matters
    // because reference rates are not guaranteed exchange or settlement prices.
    fun estimate(amount: BigDecimal?, from: String?): String? {
        if (from?.trim()?.uppercase(Locale.US) == target) return null
        val converted = convert(amount, from) ?: return null
        return "≈ ${formatCurrencyValue(converted, target)}"
    }
}

// COMPOSE STATE HELPER
// A composable may run again whenever its state changes (recomposition).
// remember keeps state across those runs; target is the key, so selecting
// a different currency starts with fresh state instead of old rates.
@Composable
fun rememberCurrencyDisplay(target: String): CurrencyDisplay {
    var rates by remember(target) { mutableStateOf<CurrencyRates?>(null) }
    var loading by remember(target) { mutableStateOf(true) }
    // Runs on entry or when target changes, not on every recomposition.
    // LaunchedEffect starts a coroutine when this screen enters composition
    // or when the target changes. It is not launched for every account card.
    // Compose cancels it when the screen is removed or the key changes.
    LaunchedEffect(target) {
        try {
            rates = CurrencyConverter.getRates(target)
        } catch (e: CancellationException) {
            // Compose cancels this coroutine when the screen leaves composition.
            throw e
            // A network error or invalid JSON must not hide the original balance.
            // Cancellation is handled separately above so normal coroutine cancellation
            // is not accidentally swallowed as an ordinary network failure.
        } catch (e: Exception) {
            rates = null // Original values remain visible if the request fails.
        } finally {
            loading = false
        }
    }
    return CurrencyDisplay(target, rates, loading)
}

// Firestore account/transaction models currently store money as Double.
// Convert finite Doubles to BigDecimal before doing arithmetic.
// This does not recover precision that was already lost in stored values.
fun currencyDecimal(amount: Double?): BigDecimal? {
    if (amount == null || !amount.isFinite()) return null
    return BigDecimal.valueOf(amount)
}

// Format the amount with the selected currency's correct decimal places.
fun formatCurrencyValue(amount: BigDecimal, code: String): String {
    val currency = Currency.getInstance(code)
    val formatter = NumberFormat.getCurrencyInstance(Locale.US)
    formatter.currency = currency
    // The locale controls the formatting style; the currency code determines
    // the symbol and number of decimal places (JPY: 0, USD/EUR/GBP: 2).
    val digits = currency.defaultFractionDigits
    if (digits >= 0) {
        formatter.minimumFractionDigits = digits
        formatter.maximumFractionDigits = digits
    }
    return formatter.format(amount) + " " + code
}

// A screen can show this status while rates load, after a failure, or
// when rates are ready. The displayed dates are API reference dates,
// not the dates on which the original transactions occurred.
fun currencyStatus(display: CurrencyDisplay): String {
    if (display.loading) return "Loading ${display.target} exchange rates… Original amounts shown."
    val rates = display.rates ?: return "Exchange rates unavailable. Original amounts shown."
    val dates = rates.dates.values.distinct().sorted()
    val dateLabel = if (dates.size == 1) dates[0] else dates.joinToString(", ")
    return "Estimated ${display.target} conversions • Frankfurter reference rates: $dateLabel. Unsupported currencies stay unchanged."
}
