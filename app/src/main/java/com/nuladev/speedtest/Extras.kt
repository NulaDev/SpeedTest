package com.nuladev.speedtest

import java.net.HttpURLConnection
import java.net.URL

// Your provider's name and the History numbers.
// No Android classes, so all of it can be tested on a PC.

// ---- your provider

/** Asks RIPE who owns this connection's public IP address. Null when it can't be found. */
fun findProvider(base: String = "https://stat.ripe.net/data"): String? = runCatching {
    fun get(what: String): String {
        val c = URL("$base/$what").openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 8000
        return try { c.inputStream.bufferedReader().readText().take(200_000) } finally { c.disconnect() }
    }
    val ip = Regex("\"ip\"\\s*:\\s*\"([0-9a-fA-F.:]+)\"").find(get("whats-my-ip/data.json"))!!.groupValues[1]
    val asn = Regex("\"asns\"\\s*:\\s*\\[\\s*\"?(\\d+)").find(get("network-info/data.json?resource=$ip"))!!.groupValues[1]
    Regex("\"holder\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").find(get("as-overview/data.json?resource=AS$asn"))!!.groupValues[1].let(::providerName)
}.getOrNull()

/** "SERBIA-BROADBAND-AS Serbia BroadBand..." becomes a short name people know. */
fun providerName(holder: String): String? {
    val h = holder.replace(Regex("\\\\u([0-9a-fA-F]{4})")) { it.groupValues[1].toInt(16).toChar().toString() }.replace("\\/", "/").replace("\\\"", "\"").trim()
    val l = h.lowercase()
    for ((word, name) in listOf(
        "serbia broadband" to "SBB", "serbia-broadband" to "SBB", "telekom srbija" to "mts", "telekomsrbija" to "mts", "yettel" to "Yettel", "telenor" to "Yettel",
        "a1 srbija" to "A1", "vip mobile" to "A1", "orion" to "Orion", "cetin" to "CETIN",
    )) if (word in l) return name
    // Otherwise the company name after the technical code, without its legal ending
    val parts = h.split(Regex("\\s+-\\s+|\\s+"), 2)
    val company = if (parts.size == 2 && parts[0] == parts[0].uppercase() && parts[0].length > 3) parts[1] else h
    return company.trim().removePrefix("- ").replace(Regex("(?i)[, ]+(d\\.?o\\.?o\\.?|a\\.?d\\.?|inc\\.?|llc|ltd\\.?|gmbh|ag|s\\.?a\\.?)\\b.*$"), "").take(22).trim().ifEmpty { null }
}

// ---- History numbers

/** A change the user marked, such as "moved the router". */
data class Mark(val time: Long, val what: Int)

/** Usual speed before and after a mark: up to 20 tests on each side, within 30 days, not past the next mark. */
class Change(val before: Double, val after: Double, val beforeCount: Int, val afterCount: Int) {
    val enough get() = beforeCount >= 3 && afterCount >= 3
    /** 0.46 = 46% faster */
    val gain get() = if (before > 0) after / before - 1 else 0.0
}

/** [tests] are times and speeds, in any order. */
fun change(tests: List<Pair<Long, Double>>, m: Mark, all: List<Mark>): Change {
    val month = 30L * 86_400_000
    val prev = all.map { it.time }.filter { it < m.time }.maxOrNull() ?: 0L
    val next = all.map { it.time }.filter { it > m.time }.minOrNull() ?: Long.MAX_VALUE
    val b = tests.filter { it.first < m.time && it.first >= prev && it.first > m.time - month }.sortedByDescending { it.first }.take(20)
    val a = tests.filter { it.first >= m.time && it.first < next && it.first < m.time + month }.sortedBy { it.first }.take(20)
    return Change(Engine.median(b.map { it.second }), Engine.median(a.map { it.second }), b.size, a.size)
}

/** Wait before the next automatic test: random, as M-Lab asks, but on average [perDay] a day. Milliseconds. */
fun nextWait(perDay: Int, random: Double): Long {
    val mean = 24.0 / perDay
    return ((-Math.log(1 - random.coerceIn(0.0, 0.999)) * mean).coerceIn(1.0, mean * 2.5) * 3_600_000).toLong()
}
