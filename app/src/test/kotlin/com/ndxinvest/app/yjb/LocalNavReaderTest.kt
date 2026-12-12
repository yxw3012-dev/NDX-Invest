package com.ndxinvest.app.yjb

import com.ndxinvest.yjb.buy.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import java.time.Instant
import java.time.LocalDate
import kotlin.test.*

class LocalNavReaderTest {
    private class Storage : FormalNavStorage {
        var writes = 0
        var rows = JsonArray(emptyList())
        override suspend fun read() = rows
        override suspend fun write(rows: JsonArray) { writes++; this.rows = rows }
    }

    private fun payload(date: String, value: String = "1.50") =
        """{"ErrCode":0,"Data":{"LSJZList":[{"FSRQ":"$date","DWJZ":"$value"}]}}"""

    @Test fun batchReusesFreshReadsAndReportsOnlyFailedCodesAsCached() = runTest {
        var now = Instant.parse("2026-10-15T09:00:00Z")
        var calls = 0
        var active = 0
        var peak = 0
        var offline = false
        val store = Storage()
        val reader = LocalNavReader(store, { url, _, _ ->
            calls++
            peak = maxOf(peak, ++active)
            delay(10)
            active--
            if (offline && "fundCode=000001" in url) throw BuyFailure(BuyProblem.NETWORK)
            payload("2026-10-14")
        }, { now })
        val codes = (1..6).map { it.toString().padStart(6,'0') }.toSet()
        val first = reader.latest(codes, false)
        assertEquals(4, peak)
        assertEquals(6,store.rows.size)
        assertEquals(first,reader.latest(codes,false))
        assertEquals(6,calls)
        assertEquals(1,store.writes)
        now = now.plusSeconds(301)
        offline = true
        val next = reader.latest(codes,false)
        assertEquals(first.getValue("000001").copy(fallback=true),next.getValue("000001"))
        assertFalse(next.getValue("000002").fallback)
        assertTrue(reader.latest(codes,true).values.all { it.fallback })
        assertEquals(12,calls)
        assertEquals(2,store.writes)
    }

    @Test fun historicalLookupRequiresExactDateAndKeepsOriginalCacheExpiry() = runTest {
        val store = Storage()
        var now = Instant.parse("2026-10-15T09:00:00Z")
        val requests = mutableListOf<String>()
        val reader = LocalNavReader(store, { url, _, _ ->
            requests += url
            if ("startDate=2026-01-05&endDate=2026-01-05" in url) payload("2026-01-05","1.00")
            else payload("2026-10-14")
        }, { now })
        val date = LocalDate.parse("2026-01-05")
        reader.history("000001")
        now = now.plusSeconds(290)
        assertEquals("1.00",reader.resolve("000001",date){ false }?.value?.toPlainString())
        assertEquals(date,reader.resolve("000001",date){ false }?.date)
        assertEquals(2,requests.size)
        assertEquals(BuyProblem.NAV_PROTOCOL,assertFailsWith<BuyFailure> {
            reader.resolve("000001",date.plusDays(1)){ false }
        }.problem)
        now = now.plusSeconds(11)
        assertEquals(2,reader.history("000001").size)
        assertEquals(4,requests.size)
    }
}
