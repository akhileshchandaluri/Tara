package dev.tara.app.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.util.Log
import dev.tara.app.PickActivity
import dev.tara.app.data.Need
import dev.tara.app.data.Outcome
import dev.tara.app.data.Row
import dev.tara.app.data.Store
import dev.tara.app.data.Trip
import dev.tara.engine.Act
import dev.tara.engine.Say
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/** The only door to the internet. Nothing passes unless the person switched it on, and every trip is written down for them. */
class Web(private val context: Context, private val store: Store) {
    val client: OkHttpClient by lazy { OkHttpClient.Builder().connectTimeout(8, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).callTimeout(90, TimeUnit.SECONDS).followSslRedirects(false).build() }

    fun note(to: String, why: String, bytes: Int, what: String, ok: Boolean = true) { store.ledger.change { it + Trip(System.currentTimeMillis(), to, why, bytes, what, ok) } }

    private suspend fun get(url: String, why: String, what: String): JsonObject? = withContext(Dispatchers.IO) {
        val u = url.toHttpUrl()
        val ok = runCatching { client.newBuilder().callTimeout(9, TimeUnit.SECONDS).build().newCall(Request.Builder().url(u).header("User-Agent", "Tara").build()).execute().use { r -> if (r.isSuccessful) json.parseToJsonElement(r.body!!.string()).jsonObject else null } }
        ok.exceptionOrNull()?.let { Log.w("Tara", "${u.host} did not answer: ${it.javaClass.simpleName}") }
        note(u.host, why, url.length, what, ok.getOrNull() != null)
        ok.getOrNull()
    }

    /** Reads a small public file as it is. Nothing goes along with the question. */
    suspend fun plain(url: String, why: String, what: String): String? = withContext(Dispatchers.IO) {
        val u = url.toHttpUrl()
        val said = runCatching {
            client.newBuilder().callTimeout(12, TimeUnit.SECONDS).build().newCall(Request.Builder().url(u).header("User-Agent", "Tara").build()).execute().use { r -> if (r.isSuccessful) r.body?.source()?.let { s -> s.request(200_000); s.buffer.snapshot().utf8() } else null }
        }.getOrNull()
        note(u.host, why, url.length, what, said != null)
        said
    }

    // ---- Weather ----

    private val sky = mapOf(0 to "Clear", 1 to "Mostly clear", 2 to "Partly cloudy", 3 to "Cloudy", 45 to "Fog", 48 to "Freezing fog", 51 to "Light drizzle", 53 to "Drizzle", 55 to "Heavy drizzle", 56 to "Freezing drizzle", 57 to "Freezing drizzle", 61 to "Light rain", 63 to "Rain", 65 to "Heavy rain",
        66 to "Freezing rain", 67 to "Freezing rain", 71 to "Light snow", 73 to "Snow", 75 to "Heavy snow", 77 to "Snow grains", 80 to "Light showers", 81 to "Showers", 82 to "Violent showers", 85 to "Snow showers", 86 to "Snow showers", 95 to "Thunderstorm", 96 to "Thunderstorm with hail", 99 to "Thunderstorm with hail")

    suspend fun weather(a: Act.Weather): Outcome {
        if (!store.prefs.value.online) return a.needs(Need.ONLINE, "The forecast comes from Open-Meteo. Tara sends it the place and nothing else.")
        val name: String?; val lat: Double; val lon: Double
        if (a.place != null) {
            val hit = get("https://geocoding-api.open-meteo.com/v1/search?count=1&language=en&format=json&name=${java.net.URLEncoder.encode(a.place, "UTF-8")}", "Weather", "The place name “${a.place}”")
                ?: return a.no("Open-Meteo didn't answer. Check your internet connection.")
            val r = hit["results"]?.jsonArray?.firstOrNull()?.jsonObject ?: return a.no("There's no place called ${a.place} in the forecast.")
            name = r["name"]!!.jsonPrimitive.content; lat = r["latitude"]!!.jsonPrimitive.double; lon = r["longitude"]!!.jsonPrimitive.double
        } else {
            if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PERMISSION_GRANTED) return a.needs(Need.PLACE, "Tara uses your rough area. You can also name a city, like “weather in Mysuru”.")
            val at = here()?.let { it.latitude to it.longitude } ?: store.prefs.value.area?.split(',')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 }?.let { it[0] to it[1] } ?: return a.no("Your location isn't available. Try “weather in Mysuru”.")
            // One decimal is about 10 km: enough for a forecast, too vague to find anyone.
            name = null; lat = (at.first * 10).roundToInt() / 10.0; lon = (at.second * 10).roundToInt() / 10.0
        }
        val f = get("https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,apparent_temperature,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=${(a.inDays + 3).coerceIn(3, 16)}", "Weather", if (name == null) "Your area, rounded to 10 km" else "Where $name is")
            ?: return a.no("Open-Meteo didn't answer. Check your internet connection.")
        return runCatching {
            val d = f["daily"]!!.jsonObject
            fun day(k: String, i: Int) = d[k]!!.jsonArray[i].jsonPrimitive.doubleOrNull ?: 0.0
            fun line(i: Int) = "${sky[day("weather_code", i).toInt()] ?: "Mixed"}, ${day("temperature_2m_max", i).roundToInt()}° high and ${day("temperature_2m_min", i).roundToInt()}° low" + day("precipitation_probability_max", i).roundToInt().let { if (it >= 20) ", $it% chance of rain" else "" }
            val i = a.inDays.coerceAtMost(d["time"]!!.jsonArray.size - 1)
            val today = LocalDate.now()
            val rows = (i until minOf(i + 3, d["time"]!!.jsonArray.size)).map { n -> Row(Say.day(today.plusDays(n.toLong()), today).replaceFirstChar(Char::uppercase), line(n)) }
            if (a.inDays == 0) {
                val c = f["current"]!!.jsonObject
                val now = c["temperature_2m"]!!.jsonPrimitive.double.roundToInt(); val feels = c["apparent_temperature"]!!.jsonPrimitive.double.roundToInt()
                a.done("$now°, ${(sky[c["weather_code"]!!.jsonPrimitive.int] ?: "mixed").lowercase()}", listOfNotNull(name ?: "Around you", if (kotlin.math.abs(feels - now) >= 2) "feels like $feels°" else null).joinToString(", ")).copy(rows = rows)
            } else a.done("${day("temperature_2m_max", i).roundToInt()}°, ${(sky[day("weather_code", i).toInt()] ?: "mixed").lowercase()}", "${name ?: "Around you"}, ${Say.day(today.plusDays(a.inDays.toLong()), today)}").copy(rows = rows)
        }.getOrElse { a.no("The forecast came back in a shape Tara didn't expect.") }
    }

    /** The highest temperature and the chance of rain in percent, today or [day] days from now, for a routine that depends on them. Null when nobody can tell. [alone] when nobody is at the phone. */
    suspend fun outlook(day: Int = 0, alone: Boolean = false): Pair<Int, Int>? {
        if (!store.prefs.value.online) return null
        val spot = (if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PERMISSION_GRANTED) here(alone = alone)?.let { "${(it.latitude * 10).roundToInt() / 10.0},${(it.longitude * 10).roundToInt() / 10.0}" } else null)?.also { x -> if (store.prefs.value.area != x) store.prefs.change { it.copy(area = x) } } ?: store.prefs.value.area ?: return null
        val f = get("https://api.open-meteo.com/v1/forecast?latitude=${spot.substringBefore(',')}&longitude=${spot.substringAfter(',')}&daily=temperature_2m_max,precipitation_probability_max&timezone=auto&forecast_days=${day + 1}", "Weather", "Your rough area, for a routine") ?: return null
        return runCatching { val d = f["daily"]!!.jsonObject; val n = { k: String -> d[k]!!.jsonArray[day].jsonPrimitive.double.roundToInt() }; n("temperature_2m_max") to n("precipitation_probability_max") }.getOrNull()
    }

    /** Where the phone is, as a link to the map that anyone can open. Null when it can't tell. */
    suspend fun spot(): String? = here(10)?.let { l -> "https://maps.google.com/?q=${"%.5f".format(java.util.Locale.ROOT, l.latitude)},${"%.5f".format(java.util.Locale.ROOT, l.longitude)}" }

    private suspend fun here(minutes: Int = 360, alone: Boolean = false): Location? = if (alone || Door.showing.value) place(minutes) else PickActivity.during(Hands.live ?: context) { place(minutes) }

    @SuppressLint("MissingPermission")
    private suspend fun place(minutes: Int): Location? {
        val m = context.getSystemService(LocationManager::class.java)
        val p = m.getProviders(true)
        p.mapNotNull { runCatching { m.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }?.takeIf { System.currentTimeMillis() - it.time < minutes * 60_000L }?.let { return it }
        if (Build.VERSION.SDK_INT < 30) return null
        val from = (if (minutes < 60) p.firstOrNull { it == "fused" } else null) ?: p.firstOrNull { it == LocationManager.NETWORK_PROVIDER } ?: p.firstOrNull { it == "fused" } ?: p.firstOrNull() ?: return null
        return withTimeoutOrNull(6000) { suspendCancellableCoroutine { k -> val stop = CancellationSignal(); k.invokeOnCancellation { stop.cancel() }; runCatching { m.getCurrentLocation(from, stop, context.mainExecutor) { k.resume(it) } }.onFailure { k.resume(null) } } }
    }

    // ---- Money ----

    suspend fun convert(a: Act.Convert): Outcome {
        if (!store.prefs.value.online) return a.needs(Need.ONLINE, "Rates come from the European Central Bank through Frankfurter. Tara sends the two currencies and nothing else.")
        val f = get("https://api.frankfurter.dev/v1/latest?base=${a.from}&symbols=${a.to}", "Exchange rate", "${a.from} and ${a.to}") ?: return a.no("The rate service didn't answer. Check your internet connection.")
        val rate = f["rates"]?.jsonObject?.get(a.to.name)?.jsonPrimitive?.doubleOrNull ?: return a.no("There's no rate for ${a.from} to ${a.to}.")
        val day = f["date"]?.jsonPrimitive?.content?.let { Say.day(LocalDate.parse(it), LocalDate.now()) }
        return a.done("${Say.number(a.amount * rate, 2, fixed = true)} ${a.to}", "${Say.number(a.amount)} ${a.from}, at the bank rate from $day")
    }

    private companion object { val json = dev.tara.app.data.Shelf.json }
}
