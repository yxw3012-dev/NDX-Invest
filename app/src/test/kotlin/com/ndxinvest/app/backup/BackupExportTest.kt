package com.ndxinvest.app.backup

import java.time.Instant
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupExportTest {
    @Test fun fileNameUsesShanghaiDate() {
        // 2026-12-23T16:30:00Z is already 2026-12-24 in Asia/Shanghai.
        assertEquals(
            "ndx-backup-20261224.json",
            BackupDocument.fileName(Instant.parse("2026-12-23T16:30:00Z")),
        )
    }

    @Test fun documentCarriesFormatMetadataCountsAndExclusions() {
        val data = buildJsonObject {
            put("local", buildJsonObject {
                put("positions", buildJsonArray { add(buildJsonObject { put("code", "270042") }) })
                put("initialPositions", JsonArray(emptyList()))
                put("buyTransactions", buildJsonArray {
                    add(buildJsonObject { put("id", "b1") })
                    add(buildJsonObject { put("id", "b2") })
                })
                put("sellTransactions", JsonArray(emptyList()))
                put("dca", buildJsonArray {
                    add(buildJsonObject {
                        put("plans", buildJsonArray { add(buildJsonObject { put("id", "p1") }) })
                    })
                })
            })
            put("legacy", buildJsonObject {
                put("buyTransactions", JsonArray(emptyList()))
                put("sellTransactions", JsonArray(emptyList()))
                put("dca", JsonArray(emptyList()))
            })
        }
        val document = BackupDocument.build(
            exportedAt = Instant.parse("2026-12-23T02:00:00Z"),
            packageName = "com.ndxinvest.app",
            versionName = "0.1.2",
            versionCode = 3,
            flavor = "production",
            debug = false,
            data = data,
        )
        assertEquals("ndx-invest-backup", document["format"]!!.jsonPrimitive.content)
        assertEquals("1", document["version"]!!.jsonPrimitive.content)
        assertEquals("2026-12-23T02:00:00Z", document["exportedAt"]!!.jsonPrimitive.content)
        assertEquals(
            "com.ndxinvest.app",
            document["app"]!!.jsonObject["packageName"]!!.jsonPrimitive.content,
        )
        assertTrue(document["containsPlaintextFinancialData"]!!.jsonPrimitive.content.toBoolean())
        val excluded = document["excluded"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("credentials" in excluded && "sessionTokens" in excluded)
        val counts = document["counts"]!!.jsonObject
        assertEquals("1", counts["positions"]!!.jsonPrimitive.content)
        assertEquals("2", counts["buyTransactions"]!!.jsonPrimitive.content)
        assertEquals("1", counts["dcaPlans"]!!.jsonPrimitive.content)
        assertEquals(data, document["data"])
        // No credential-shaped field may appear anywhere in the document.
        val text = document.toString()
        assertTrue(!text.contains("token\"") && !text.contains("password"))
        assertEquals(JsonPrimitive("270042"), data["local"]!!.jsonObject["positions"]!!
            .jsonArray.single().jsonObject["code"])
        assertTrue(document["data"] is JsonObject)
    }
}
