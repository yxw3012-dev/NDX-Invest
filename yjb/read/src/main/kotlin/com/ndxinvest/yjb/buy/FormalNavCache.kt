package com.ndxinvest.yjb.buy

import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

interface FormalNavStorage {
    suspend fun read(): JsonArray
    suspend fun write(rows: JsonArray)
}

/** Only formal market NAVs. The transaction gate serializes cross-instance writes. */
class FormalNavCache(private val storage: FormalNavStorage, private val now: () -> Instant = Instant::now) {
    private val mutex = Mutex()
    data class Quote(val nav: OfficialBuyNav?, val readAt: Instant?, val fallback: Boolean)

    private data class Entry(val readAt: Instant?, val values: Map<LocalDate, BigDecimal>) {
        fun fresh(time: Instant) = values.isNotEmpty() && readAt != null &&
            readAt <= time && time < readAt.plusSeconds(300)

        fun latest(fallback: Boolean): Quote {
            val nav = values.keys.maxOrNull()?.let { OfficialBuyNav(it, values.getValue(it)) }
            return Quote(nav, readAt, fallback)
        }

        fun merge(fetched: Map<LocalDate, BigDecimal>, at: Instant?): Entry {
            for ((date, value) in fetched) {
                // Never silently replace the basis of a previously confirmed transaction.
                if (value.signum() <= 0 || value.precision() > 128 || value.scale() !in 0..64 ||
                    values[date]?.compareTo(value)?.let { it != 0 } == true) throw BuyFailure(BuyProblem.NAV_PROTOCOL)
            }
            val merged = values + fetched
            if (merged.size > 20_000) throw BuyFailure(BuyProblem.STORAGE)
            return Entry(at, merged)
        }

        fun encode(code: String) = buildJsonObject {
            put("fundId", code)
            readAt?.let { put("readAt", it.toString()) }
            put("navs", buildJsonArray {
                for ((date, value) in this@Entry.values.toSortedMap()) add(buildJsonObject {
                    put("day", date.toString())
                    put("unit_net", value.toPlainString())
                })
            })
        }
    }

    private suspend fun rows(): MutableMap<String, JsonObject> {
        val raw = storage.read()
        return try {
            require(raw.size <= 1000)
            raw.map { it.jsonObject }.associateByTo(linkedMapOf()) {
                it.getValue("fundId").jsonPrimitive.content
            }.also { require(it.size == raw.size) }
        } catch (_: Exception) { throw BuyFailure(BuyProblem.STORAGE) }
    }

    private fun decode(row: JsonObject?): Entry {
        if (row == null) return Entry(null, emptyMap())
        return try {
            val at = row["readAt"]?.jsonPrimitive?.content?.let(Instant::parse)
            val items = row.getValue("navs").jsonArray
            require(items.size <= 20_000)
            val values = items.associate {
                val date = LocalDate.parse(it.jsonObject.getValue("day").jsonPrimitive.content)
                val nav = it.jsonObject.getValue("unit_net").jsonPrimitive.content.toBigDecimal()
                require(nav.signum() > 0 && nav.precision() <= 128 && nav.scale() in 0..64)
                date to nav
            }
            require(values.size == items.size)
            Entry(at, values)
        } catch (_: Exception) { throw BuyFailure(BuyProblem.STORAGE) }
    }

    private suspend fun persist(rows: Map<String, JsonObject>) {
        if (rows.size > 1000) throw BuyFailure(BuyProblem.STORAGE)
        storage.write(JsonArray(rows.values.toList()))
    }

    suspend fun history(fundId: String, fetch: suspend () -> Map<LocalDate, BigDecimal>) = mutex.withLock {
        val rows = rows()
        val saved = decode(rows[fundId])
        if (saved.fresh(now())) return@withLock saved.values
        val entry = saved.merge(fetch(), now())
        rows[fundId] = entry.encode(fundId)
        persist(rows)
        entry.values
    }

    /** An exact historical lookup never renews the latest quote's five-minute TTL. */
    suspend fun backfill(fundId: String, day: LocalDate, fetch: suspend () -> Map<LocalDate, BigDecimal>) = mutex.withLock {
        val rows = rows()
        val saved = decode(rows[fundId])
        saved.values[day]?.let { return@withLock it }
        val values = fetch()
        if (values.isEmpty()) return@withLock null
        if (values.keys != setOf(day)) throw BuyFailure(BuyProblem.NAV_PROTOCOL)
        rows[fundId] = saved.merge(values, saved.readAt).encode(fundId)
        persist(rows)
        values.getValue(day)
    }

    /** One encrypted read and at most one atomic write per portfolio refresh. */
    suspend fun latest(codes: Set<String>, cachedOnly: Boolean, fetch: suspend (String) -> Map<LocalDate, BigDecimal>)
        : Map<String, Quote> = mutex.withLock {
        if (codes.isEmpty()) return@withLock emptyMap()
        val rows = rows()
        val result = mutableMapOf<String, Quote>()
        var changed = false
        for (batch in codes.chunked(4)) {
            val updates = coroutineScope {
                batch.map { code ->
                    val saved = decode(rows[code])
                    async {
                        if (cachedOnly || saved.fresh(now())) return@async saved to cachedOnly
                        try {
                            val values = fetch(code)
                            if (values.isEmpty() || (saved.values.isNotEmpty() && values.keys.max() < saved.values.keys.max()))
                                throw BuyFailure(BuyProblem.NAV_PROTOCOL)
                            saved.merge(values, now()) to false
                        } catch (e: BuyFailure) {
                            if (e.problem !in setOf(BuyProblem.NETWORK, BuyProblem.NAV_PROTOCOL)) throw e
                            saved to true
                        }
                    }
                }.awaitAll()
            }
            for ((index, code) in batch.withIndex()) {
                val (entry, fallback) = updates[index]
                result[code] = entry.latest(fallback)
                if (!fallback && rows[code]?.get("readAt")?.jsonPrimitive?.content != entry.readAt?.toString()) {
                    rows[code] = entry.encode(code)
                    changed = true
                }
            }
        }
        if (changed) persist(rows)
        result
    }
}
