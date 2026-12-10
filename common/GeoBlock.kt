package it.dogior.hadEnough

import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** I plugin non si caricano se l'IP pubblico è italiano, o se il paese non si riesce a determinare. */
object GeoBlock {
    // proprietà di sistema: unico stato condiviso tra plugin, che hanno classloader separati
    private const val KEY = "italiainstreaming.geoblock"
    private const val TTL_MS = 10 * 60_000L

    // shortcut: controllo solo al caricamento del plugin, se la VPN cade dopo l'avvio non se ne accorge
    fun blocked(): Boolean {
        System.getProperty(KEY)?.split('|')?.let { (time, value) ->
            if (System.currentTimeMillis() - time.toLong() < TTL_MS) return value == "1"
        }
        var country: String? = null
        // load() può girare sul main thread, dove Android vieta la rete
        thread { country = lookup() }.join(10_000)
        val blocked = country == null || country == "IT"
        if (country != null) System.setProperty(KEY, "${System.currentTimeMillis()}|${if (blocked) 1 else 0}")
        return blocked
    }

    private fun lookup(): String? =
        fetch("https://www.cloudflare.com/cdn-cgi/trace")
            ?.lineSequence()?.firstOrNull { it.startsWith("loc=") }?.substringAfter('=')?.trim()
            ?: fetch("https://ipinfo.io/country")?.trim()?.takeIf { it.length == 2 }

    private fun fetch(url: String): String? = runCatching {
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 4_000
            readTimeout = 4_000
            inputStream.bufferedReader().use { it.readText() }
        }
    }.getOrNull()
}
