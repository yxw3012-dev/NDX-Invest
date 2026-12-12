package com.ndxinvest.app.yjb

import com.ndxinvest.yjb.buy.*
import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Official NAVs only. Cached values may be shown on failure but never substitute for a trade date. */
internal class LocalNavReader(
    storage: FormalNavStorage,
    private val download: suspend (String, Long, String) -> String,
    private val now: () -> Instant = Instant::now
) {
    private val cache = FormalNavCache(storage, now)
    private suspend fun fetch(code: String, day: LocalDate? = null): Map<LocalDate, BigDecimal> {
        require(code.matches(Regex("[0-9]{6}")))
        val filter = if (day == null) "" else "&startDate=$day&endDate=$day"
        val text = download("https://api.fund.eastmoney.com/f10/lsjz?fundCode=$code&pageIndex=1&pageSize=20$filter",
            256_000, "https://fundf10.eastmoney.com/jjjz_$code.html")
        return try {
            val payload = Json.parseToJsonElement(text).jsonObject
            require(payload["ErrCode"]?.jsonPrimitive?.intOrNull == 0)
            val rows = payload.getValue("Data").jsonObject.getValue("LSJZList").jsonArray.map {
                val row = it.jsonObject
                LocalDate.parse(row.getValue("FSRQ").jsonPrimitive.content) to
                    row.getValue("DWJZ").jsonPrimitive.content.toBigDecimal()
            }
            val today = now().atZone(ZoneId.of("Asia/Shanghai")).toLocalDate()
            require(day != null || rows.isNotEmpty())
            require(rows.all { (date, nav) ->
                date <= today && (day == null || day == date) && nav.signum() > 0 &&
                    nav.precision() <= 128 && nav.scale() in 0..64
            })
            require(rows.map { it.first }.distinct().size == rows.size)
            rows.toMap()
        } catch (_: Exception) {
            throw BuyFailure(BuyProblem.NAV_PROTOCOL)
        }
    }

    suspend fun history(code: String) = cache.history(code) { fetch(code) }
        .map { OfficialBuyNav(it.key, it.value) }.sortedBy { it.date }

    suspend fun resolve(code: String, start: LocalDate, closed: (LocalDate) -> Boolean): OfficialBuyNav? {
        val dates = history(code).associateBy { it.date }
        var day = start
        while (day !in dates && closed(day)) day = day.plusDays(1)
        dates[day]?.let { return it }
        if (day >= (dates.keys.maxOrNull() ?: return null)) return null
        val value = cache.backfill(code, day) { fetch(code, day) }
        if (value == null && day < dates.keys.min()) throw BuyFailure(BuyProblem.NAV_OUTSIDE_WINDOW)
        return value?.let { OfficialBuyNav(day, it) }
    }

    suspend fun latest(codes: Set<String>, cachedOnly: Boolean) =
        cache.latest(codes, cachedOnly) { fetch(it) }
}
