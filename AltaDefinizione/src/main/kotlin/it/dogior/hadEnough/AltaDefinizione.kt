package it.dogior.hadEnough

import android.util.Base64
import android.util.Log
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.LoadResponse.Companion.addScore
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element

class AltaDefinizione : MainAPI() {
    override var mainUrl = "https://altadefinizione-01.ws"
    override var name = "AltaDefinizione"
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries, TvType.Documentary)
    override var lang = "it"
    override val hasMainPage = true

    override val mainPage = mainPageOf(
        "$mainUrl/film" to "Ultimi Film",
        "$mainUrl/serie-tv" to "Ultime Serie TV",
        "$mainUrl/cinema" to "Ora al Cinema",
        "$mainUrl/i-piu-visti" to "I più visti",
        "$mainUrl/genere/animazione" to "Animazione",
        "$mainUrl/genere/azione" to "Azione",
        "$mainUrl/genere/avventura" to "Avventura",
        "$mainUrl/genere/commedia" to "Commedia",
        "$mainUrl/genere/crime" to "Crime",
        "$mainUrl/genere/documentario" to "Documentario",
        "$mainUrl/genere/dramma" to "Dramma",
        "$mainUrl/genere/famiglia" to "Famiglia",
        "$mainUrl/genere/fantascienza" to "Fantascienza",
        "$mainUrl/genere/fantasy" to "Fantasy",
        "$mainUrl/genere/guerra" to "Guerra",
        "$mainUrl/genere/horror" to "Horror",
        "$mainUrl/genere/mistero" to "Mistero",
        "$mainUrl/genere/romance" to "Romance",
        "$mainUrl/genere/thriller" to "Thriller",
        "$mainUrl/genere/western" to "Western",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        it.dogior.hadEnough.GeoBlock.check()
        val doc = app.get("${request.data}?page=$page").document
        val items = doc.select("a.cv").mapNotNull { it.toSearchResponse() }
        val hasNext = doc.selectFirst("a[href*=page=${page + 1}]") != null
        return newHomePageResponse(HomePageList(request.name, items), hasNext = hasNext)
    }

    private fun Element.toSearchResponse(): SearchResponse? {
        val href = fixUrlNull(attr("href")) ?: return null
        val title = attr("title").ifBlank { selectFirst(".cv-t")?.text() } ?: return null
        return newMovieSearchResponse(title, href) {
            posterUrl = fixUrlNull(selectFirst("img")?.attr("src"))
            year = selectFirst(".cv-m")?.text()?.toIntOrNull()
            score = Score.from(attr("data-voto").replace(',', '.'), 10)
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        it.dogior.hadEnough.GeoBlock.check()
        val res = app.get("$mainUrl/cerca", params = mapOf("q" to query))
        val items = res.document.select("a.cv").mapNotNull { it.toSearchResponse() }
        Log.d(DEBUG_TAG, "AltaDefinizione search '$query': HTTP ${res.code}, ${items.size} risultati")
        return items
    }

    override suspend fun load(url: String): LoadResponse? {
        it.dogior.hadEnough.GeoBlock.check()
        val res = app.get(url)
        val doc = res.document
        val title = doc.selectFirst("h1")?.ownText()?.trim() ?: return null
        val poster = fixUrlNull(doc.selectFirst(".cbd-loc img")?.attr("src"))
        val plot = doc.selectFirst(".cbd-trama p")?.text()
        val rows = doc.select(".cbd-dati tr").associate {
            it.selectFirst("th")?.text().orEmpty() to it.selectFirst("td")
        }
        val genres = rows["Genere"]?.select("a")?.map { it.text() }
        val year = rows["Anno"]?.text()?.trim()?.toIntOrNull()
        val rating = rows["Voto"]?.selectFirst("b")?.text()?.filter { it.isDigit() || it == ',' }?.replace(',', '.')

        // Il player è sempre v.vidxgo.co/<id IMDb senza "tt">, citato nel JSON-LD (embedUrl).
        val embed = EMBED_RE.find(res.text) ?: throw ErrorLoadingException("Player non trovato")
        val host = embed.groupValues[1]
        val id = embed.groupValues[2]

        return if (doc.selectFirst(".cbd-tv") != null) {
            newTvSeriesLoadResponse(title, url, TvType.TvSeries, getEpisodes(host, id)) {
                posterUrl = poster
                this.plot = plot
                tags = genres
                this.year = year
                addScore(rating)
            }
        } else {
            newMovieLoadResponse(title, url, TvType.Movie, "$host/$id") {
                posterUrl = poster
                this.plot = plot
                tags = genres
                this.year = year
                addScore(rating)
            }
        }
    }

    private suspend fun getEpisodes(host: String, id: String): List<Episode> {
        val player = app.get("$host/$id", headers = pageHeaders(host)).document
        val seasons = player.select(".ep-season-tab").mapNotNull { it.attr("data-season").toIntOrNull() }
        return seasons.flatMap { season ->
            val json = app.get(
                "$host/seasons.php", params = mapOf("imdb" to id, "season" to season.toString()),
                headers = mapOf("Referer" to "$host/")
            ).parsed<SeasonResponse>()
            json.episodes.map { ep ->
                newEpisode("$host/$id/$season/${ep.number}") {
                    this.season = season
                    episode = ep.number
                    name = ep.name
                    description = ep.overview
                    posterUrl = ep.still
                    runTime = ep.runtime
                }
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        it.dogior.hadEnough.GeoBlock.check()
        val host = data.substringBefore("://") + "://" + data.substringAfter("://").substringBefore("/")
        val html = app.get(data, headers = pageHeaders(host)).text
        // Gli script del player sono XOR con chiave in chiaro: var x='<chiave>'...atob('<base64>')
        val src = SCRIPT_RE.findAll(html).firstNotNullOfOrNull { m ->
            val key = m.groupValues[1]
            val bytes = Base64.decode(m.groupValues[2], Base64.DEFAULT)
            val js = String(CharArray(bytes.size) { i -> ((bytes[i].toInt() and 0xff) xor key[i % key.length].code).toChar() })
            SRC_RE.find(js)?.groupValues?.get(1)?.replace("\\/", "/")
        } ?: run {
            Log.d(DEBUG_TAG, "AltaDefinizione loadLinks: m3u8 non trovato in $data")
            return false
        }

        callback(newExtractorLink("VidXgo", "AltaDefinizione", src, ExtractorLinkType.M3U8) {
            referer = "$host/"
            // Senza Sec-Fetch-* il CDN risponde 403 anche ai segmenti.
            headers = mapOf(
                "Origin" to host,
                "Sec-Fetch-Dest" to "empty",
                "Sec-Fetch-Mode" to "cors",
                "Sec-Fetch-Site" to "cross-site",
            )
        })
        return true
    }

    private fun pageHeaders(host: String) = mapOf("Referer" to "$host/", "Sec-Fetch-Dest" to "iframe")

    data class SeasonResponse(val episodes: List<SeasonEpisode> = emptyList())
    data class SeasonEpisode(
        val number: Int? = null,
        val name: String? = null,
        val overview: String? = null,
        val still: String? = null,
        val runtime: Int? = null,
    )

    companion object {
        private val EMBED_RE = Regex("""(https?://[\w.-]*vidxgo[\w.-]*)/(\d+)""")
        private val SCRIPT_RE = Regex("""<script>\s*\(function\(\)\{var\s*\w='([^']+)'[^']+'([^']+)'""")
        private val SRC_RE = Regex("""currentSrc\s*=\s*"([^"]+)""")
    }
}
