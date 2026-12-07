package com.ndxinvest.app.market

import android.content.Context
import android.util.AtomicFile
import android.webkit.JavascriptInterface
import androidx.activity.ComponentActivity
import com.ndxinvest.network.*
import com.ndxinvest.providers.config.*
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit
import com.ndxinvest.app.frontendv2.RefreshAdmission
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import okhttp3.OkHttpClient

/** A closed public-data bridge; no URL, credential or transaction input accepted from the page. */
internal class MarketReadController(activity:ComponentActivity,render:(JsonObject)->Unit) {
    private val process = synchronized(MarketReadController::class.java) {
        shared ?: MarketProcess(activity.applicationContext).also { shared = it }
    }
    private val subscription = CoroutineScope(Dispatchers.Main.immediate).launch {
        process.payload.filterNotNull().collect { render(it) }
    }

    @JavascriptInterface fun post(command: String) {
        if(command!="boot"&&command!="refresh")return
        process.refresh(command == "boot")
    }

    fun close() { subscription.cancel() }

    companion object { private var shared: MarketProcess? = null }
}

private class MarketProcess(context: Context) {
    val payload = MutableStateFlow<JsonObject?>(null)
    private val admission = RefreshAdmission()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val mapper=MarketUiMapper()
    private val wire=OkHttpProviderTransport(
        OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS)
            .callTimeout(20,TimeUnit.SECONDS).build(),CredentialResolver {null},
    )
    private val repository=MarketReadRepository(
        listOf(TencentNdxQuoteBinding.provider(wire),SinaNdxQuoteBinding.provider(wire)),
        listOf(EastMoneyUsdCnyBinding.provider(wire),TencentUsdCnyBinding.provider(wire)),
        {date->NasdaqNdxHistoryBinding.provider(wire,MarketReadRepository.HISTORY_FROM,date)},
        AndroidMarketCache(context),
        emit={s->
            val payload=mapper.map(s,Instant.now())
            if(!s.loading&&s.index!=null&&!s.index.cached&&s.history!=null&&!s.historyFailed) {
                payload["nd100"]?.jsonObject?.get("drawdownRate")?.jsonPrimitive?.contentOrNull?.toBigDecimalOrNull()?.let {rate->
                    com.ndxinvest.app.notifications.NdxReminders.observeMarket(context,rate,s.index.value.quoteTime.atZone(java.time.ZoneId.of("America/New_York")).toLocalDate())
                }
            }
            this.payload.value = payload
        },
    )
    fun refresh(startup: Boolean) {
        if (!admission.begin(startup)) return
        scope.launch { repository.refresh() }.invokeOnCompletion { admission.finish() }
    }
}

/** Contains only public decimal market facts. Independent atomic file; existing Room untouched. */
internal class AndroidMarketCache(context:Context):MarketCache {
    private val file=AtomicFile(File(context.noBackupFilesDir,"ndx-market-read-v1.json"))
    override suspend fun read():JsonObject?=withContext(Dispatchers.IO) {
        try {
            file.openRead().use {input->
                val bytes=input.readNBytesBounded()
                Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)).jsonObject
            }
        }catch(e:CancellationException){throw e}catch(_:Exception){null}
    }
    override suspend fun write(value:JsonObject):Boolean=withContext(Dispatchers.IO) {
        try {
            val bytes=value.toString().toByteArray()
            if(bytes.size>MAX_BYTES)return@withContext false
            val out=file.startWrite()
            try{out.write(bytes);file.finishWrite(out)}catch(e:Exception){file.failWrite(out);throw e}
            file.openRead().use {it.readNBytesBounded().contentEquals(bytes)}
        }catch(e:CancellationException){throw e}catch(_:Exception){false}
    }
    private fun java.io.InputStream.readNBytesBounded():ByteArray {
        val out=java.io.ByteArrayOutputStream()
        val chunk=ByteArray(8192)
        while(true){val size=read(chunk);if(size<0)break;check(out.size()+size<=MAX_BYTES);out.write(chunk,0,size)}
        return out.toByteArray()
    }
    companion object {private const val MAX_BYTES=4*1024*1024}
}
