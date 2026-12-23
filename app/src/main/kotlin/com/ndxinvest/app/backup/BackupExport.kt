package com.ndxinvest.app.backup

import android.content.Context
import com.ndxinvest.app.BuildConfig
import com.ndxinvest.app.market.AndroidMarketCache
import com.ndxinvest.app.yjb.AndroidBuyStorage
import com.ndxinvest.app.yjb.AndroidCreationRequests
import com.ndxinvest.app.yjb.AndroidDcaStorage
import com.ndxinvest.app.yjb.AndroidFormalNavStorage
import com.ndxinvest.app.yjb.AndroidLocalFunds
import com.ndxinvest.app.yjb.AndroidSellStorage
import com.ndxinvest.app.yjb.AndroidUndoStorage
import com.ndxinvest.app.yjb.AndroidWriteEvidenceStore
import com.ndxinvest.app.yjb.AndroidYjbStorage
import com.ndxinvest.app.yjb.LegacyPortfolioMigration
import com.ndxinvest.app.yjb.LocalInitialPositions
import com.ndxinvest.app.yjb.LocalPortfolio
import com.ndxinvest.app.yjb.NativeTransactionGate
import com.ndxinvest.yjb.buy.BuyCodec
import com.ndxinvest.yjb.buy.SellCodec
import com.ndxinvest.yjb.dca.DcaCodec
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * One-shot plaintext backup of every local ledger store, for migration/import
 * elsewhere. Encrypted stores are exported decrypted, exactly in their stored
 * JSON shape, so nothing is re-derived or dropped. Credentials (session token,
 * protocol key, keystore keys) are never read here and never exported.
 */
internal object BackupDocument {
    const val FORMAT = "ndx-invest-backup"
    const val VERSION = 1

    fun fileName(now: Instant, zone: ZoneId = ZoneId.of("Asia/Shanghai")): String =
        "ndx-backup-" + DateTimeFormatter.ofPattern("yyyyMMdd").withZone(zone).format(now) + ".json"

    fun build(
        exportedAt: Instant,
        packageName: String,
        versionName: String,
        versionCode: Int,
        flavor: String,
        debug: Boolean,
        data: JsonObject,
    ): JsonObject = buildJsonObject {
        put("format", FORMAT)
        put("version", VERSION)
        put("exportedAt", exportedAt.toString())
        put("timeZone", "Asia/Shanghai")
        put("app", buildJsonObject {
            put("packageName", packageName)
            put("versionName", versionName)
            put("versionCode", versionCode)
            put("flavor", flavor)
            put("debug", debug)
        })
        // The file is plaintext financial data; say so inside the file itself.
        put("containsPlaintextFinancialData", true)
        put("excluded", buildJsonArray {
            add(JsonPrimitive("credentials"))
            add(JsonPrimitive("sessionTokens"))
            add(JsonPrimitive("protocolKeys"))
            add(JsonPrimitive("keystoreKeys"))
        })
        put("counts", counts(data))
        put("data", data)
    }

    private fun counts(data: JsonObject): JsonObject {
        fun size(element: JsonElement?): Int = (element as? JsonArray)?.size ?: 0
        fun section(name: String): JsonObject = data[name]?.jsonObject ?: JsonObject(emptyMap())
        val local = section("local")
        val legacy = section("legacy")
        fun dcaPlans(section: JsonObject): Int =
            section["dca"]?.jsonArray?.firstOrNull()?.jsonObject?.get("plans")?.jsonArray?.size ?: 0
        return buildJsonObject {
            put("positions", size(local["positions"]))
            put("initialPositions", size(local["initialPositions"]))
            put("buyTransactions", size(local["buyTransactions"]))
            put("sellTransactions", size(local["sellTransactions"]))
            put("dcaPlans", dcaPlans(local))
            put("legacyBuyTransactions", size(legacy["buyTransactions"]))
            put("legacySellTransactions", size(legacy["sellTransactions"]))
            put("legacyDcaPlans", dcaPlans(legacy))
        }
    }
}

internal class AndroidBackupExporter(private val context: Context) {
    /**
     * Reads every store under the native transaction gate so the export is a
     * consistent snapshot, never a half-written mix. Any unreadable store
     * aborts the export instead of silently producing an incomplete backup.
     */
    suspend fun collect(frontendSettings: JsonObject): JsonObject =
        NativeTransactionGate.mutex.withLock {
            val portfolio = LocalPortfolio(context)
            val legacyStorage = AndroidYjbStorage(context)
            val data = buildJsonObject {
                put("local", buildJsonObject {
                    put("accounts", JsonArray(portfolio.accounts().sorted().map(::JsonPrimitive)))
                    put("positions", portfolio.positionRows())
                    put("initialPositions", LocalInitialPositions(context).imports())
                    put("buyTransactions", BuyCodec.encode(AndroidBuyStorage(context, local = true).read()))
                    put("sellTransactions", SellCodec.encode(AndroidSellStorage(context, local = true).read()))
                    put("dca", DcaCodec.encode(AndroidDcaStorage(context, local = true).read()))
                    put("undo", AndroidUndoStorage(context, local = true).read())
                    put("creationRequests", AndroidCreationRequests(context, local = true).read())
                    put("localFunds", AndroidLocalFunds(context, local = true).read())
                    put("formalNavCache", AndroidFormalNavStorage(context, local = true).read())
                })
                // Pre-migration stores are kept verbatim too: after migration the
                // local section is authoritative, but nothing may be lost here.
                put("legacy", buildJsonObject {
                    put("migrationComplete", LegacyPortfolioMigration(context).complete())
                    put("snapshot", legacyStorage.snapshot() ?: JsonNull)
                    put("initialPositions", legacyStorage.imports())
                    put("buyTransactions", BuyCodec.encode(AndroidBuyStorage(context).read()))
                    put("sellTransactions", SellCodec.encode(AndroidSellStorage(context).read()))
                    put("dca", DcaCodec.encode(AndroidDcaStorage(context).read()))
                    put("undo", AndroidUndoStorage(context).read())
                    put("creationRequests", AndroidCreationRequests(context).read())
                    put("localFunds", AndroidLocalFunds(context).read())
                    put("formalNavCache", AndroidFormalNavStorage(context).read())
                    put("writeEvidence", AndroidWriteEvidenceStore(context).read())
                })
                put("marketCache", AndroidMarketCache(context).read() ?: JsonNull)
                put("settings", buildJsonObject {
                    put("reminders", reminderPreferences())
                    put("frontend", frontendSettings)
                    put("wallpapers", wallpapers())
                })
            }
            BackupDocument.build(
                exportedAt = Instant.now(),
                packageName = context.packageName,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                flavor = BuildConfig.FLAVOR,
                debug = BuildConfig.DEBUG,
                data = data,
            )
        }

    private fun reminderPreferences(): JsonObject {
        val prefs = context.getSharedPreferences("ndx-reminders-v1", Context.MODE_PRIVATE)
        return buildJsonObject {
            prefs.all.toSortedMap().forEach { (key, value) ->
                when (value) {
                    is Boolean -> put(key, value)
                    is String -> put(key, value)
                    is Int -> put(key, value)
                    is Long -> put(key, value)
                    is Float -> put(key, value.toDouble())
                    is Set<*> -> put(key, JsonArray(value.map { JsonPrimitive(it.toString()) }))
                    else -> Unit
                }
            }
        }
    }

    private fun wallpapers(): JsonArray {
        val directory = File(context.filesDir, "fund-card-wallpapers")
        val rows = directory.listFiles()
            ?.filter { it.isFile && it.extension == "json" }
            ?.sortedBy { it.name }
            ?.map { Json.parseToJsonElement(it.readText(Charsets.UTF_8)) }
            .orEmpty()
        return JsonArray(rows)
    }
}
