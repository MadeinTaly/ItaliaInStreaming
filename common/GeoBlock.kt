package it.dogior.hadEnough

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.util.Log
import com.lagradost.cloudstream3.ErrorLoadingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/** Blocca home, ricerca, schede e link se l'IP pubblico è italiano o se il paese non si riesce a determinare. */
object GeoBlock {
    // tetto di sicurezza: cambiare server dentro la stessa VPN non sempre risulta come cambio di rete
    private const val TTL_MS = 3 * 60_000L

    @Volatile private var checkedAt = 0L
    @Volatile private var resetAt = 0L
    @Volatile private var italian = true
    @Volatile private var watching = false

    /** Invalida il risultato a ogni cambio di rete: VPN accesa/spenta, Wi-Fi/dati. */
    fun watch(context: Context) {
        if (watching) return
        watching = true
        runCatching {
            val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            // senza NOT_VPN la richiesta include anche le reti VPN
            val request = NetworkRequest.Builder()
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build()
            cm.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { resetAt = System.currentTimeMillis() }
                override fun onLost(network: Network) { resetAt = System.currentTimeMillis() }
            })
        }.onFailure { watching = false }
    }

    suspend fun check() {
        val now = System.currentTimeMillis()
        if (checkedAt <= resetAt || now - checkedAt > TTL_MS) {
            val country = withContext(Dispatchers.IO) { lookup() }
                ?: throw ErrorLoadingException("Impossibile verificare il paese dell'IP, riprova")
            italian = country == "IT"
            checkedAt = now
            Log.d(DEBUG_TAG, "GeoBlock: paese=$country")
        }
        if (italian) {
            Log.d(DEBUG_TAG, "GeoBlock: richiesta bloccata, IP italiano")
            throw ErrorLoadingException("IP italiano: attiva la VPN")
        }
    }

    private fun lookup(): String? =
        fetch("https://www.cloudflare.com/cdn-cgi/trace")
            ?.lineSequence()?.firstOrNull { it.startsWith("loc=") }?.substringAfter('=')?.trim()
            ?: fetch("https://ipinfo.io/country")?.trim()?.takeIf { it.length == 2 }

    private fun fetch(url: String): String? = runCatching {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 4_000
            readTimeout = 4_000
            useCaches = false
            inputStream.bufferedReader().use { it.readText() }
        }
    }.getOrNull()
}
