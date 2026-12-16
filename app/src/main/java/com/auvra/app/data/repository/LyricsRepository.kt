package com.auvra.app.data.repository

import com.auvra.app.data.model.LyricLine
import com.auvra.app.data.model.LyricPart
import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.Song
import com.auvra.app.data.model.timedLyricLine
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.ByteString.Companion.decodeBase64
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Headers
import retrofit2.http.Query

@JsonClass(generateAdapter = true)
internal data class TrackLyrics(
    val trackName: String,
    val artistName: String,
    val duration: Double?,
    val syncedLyrics: String?,
    val plainLyrics: String?
)

@JsonClass(generateAdapter = true)
internal data class SaavnLyrics(val lyrics: String?)

@JsonClass(generateAdapter = true)
internal data class LrcRedResponse(val hits: List<LrcRedHit>? = null)

@JsonClass(generateAdapter = true)
internal data class LrcRedHit(
    val isrc: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val duration: Double? = null
)

@JsonClass(generateAdapter = true)
internal data class BiniResponse(val results: List<BiniHit>? = null)

@JsonClass(generateAdapter = true)
internal data class BiniHit(
    @Json(name = "track_name") val trackName: String? = null,
    @Json(name = "artist_name") val artistName: String? = null,
    val duration: Int? = null,
    val isrc: String? = null,
    val lyricsUrl: String? = null
)

@JsonClass(generateAdapter = true)
internal data class LyricsPlusResponse(val lyrics: List<LyricsPlusLine>? = null)

@JsonClass(generateAdapter = true)
internal data class LyricsPlusLine(
    val time: Long? = null,
    val text: String? = null,
    val syllabus: List<LyricsPlusSyllable>? = null,
    val duration: Long? = null
)

@JsonClass(generateAdapter = true)
internal data class LyricsPlusSyllable(val time: Long? = null, val text: String? = null, val duration: Long? = null)

@JsonClass(generateAdapter = true)
internal data class UnisonResponse(val success: Boolean? = null, val data: UnisonEntry? = null)

@JsonClass(generateAdapter = true)
internal data class UnisonEntry(
    val lyrics: String? = null,
    val format: String? = null,
    val syncType: String? = null
)

@JsonClass(generateAdapter = true)
internal data class KugouSongResponse(val data: KugouSongData? = null)

@JsonClass(generateAdapter = true)
internal data class KugouSongData(val info: List<KugouSongInfo>? = null)

@JsonClass(generateAdapter = true)
internal data class KugouSongInfo(val hash: String? = null, val duration: Int = -1)

@JsonClass(generateAdapter = true)
internal data class KugouLyricsResponse(val candidates: List<KugouCandidate>? = null)

@JsonClass(generateAdapter = true)
internal data class KugouCandidate(val id: String? = null, val accesskey: String? = null)

@JsonClass(generateAdapter = true)
internal data class KugouDownloadResponse(val content: String? = null)

@JsonClass(generateAdapter = true)
internal data class GeniusSearchResponse(val response: GeniusResponseBody? = null)

@JsonClass(generateAdapter = true)
internal data class GeniusResponseBody(val sections: List<GeniusSection>? = null)

@JsonClass(generateAdapter = true)
internal data class GeniusSection(val type: String? = null, val hits: List<GeniusHitWrapper>? = null)

@JsonClass(generateAdapter = true)
internal data class GeniusHitWrapper(val result: GeniusResult? = null)

@JsonClass(generateAdapter = true)
internal data class GeniusResult(
    val title: String? = null,
    @Json(name = "artist_names") val artistNames: String? = null,
    val path: String? = null,
    val url: String? = null
)

private interface LyricsApi {
    @Headers("User-Agent: Auvra (https://github.com/KamalMahanna/Auvra)")
    @GET("https://lrclib.net/api/search")
    suspend fun search(@Query("track_name") title: String): List<TrackLyrics>

    @GET("api.php?__call=lyrics.getLyrics&_format=json&_marker=0&api_version=4&ctx=web6dot0")
    suspend fun saavn(@Query("lyrics_id") songId: String): SaavnLyrics
}

internal fun List<TrackLyrics>.match(song: Song): TrackLyrics? {
    val wanted = cleanLyricsTitle(song.name)
    val artists = song.primaryArtistNames.lowercase().split(", ").filter { it.isNotBlank() }
    val duration = song.duration?.takeIf { it > 0 }
    return filter { hit ->
        cleanLyricsTitle(hit.trackName).equals(wanted, ignoreCase = true) &&
            (duration == null || hit.duration != null && abs(hit.duration - duration) <= 3) &&
            artists.any { it in hit.artistName.lowercase().split(", ", " & ", "/", " feat. ") } &&
            (!hit.syncedLyrics.isNullOrBlank() || !hit.plainLyrics.isNullOrBlank())
    }.maxWithOrNull(compareBy<TrackLyrics> { !it.syncedLyrics.isNullOrBlank() }
        .thenBy { it.artistName.equals(song.primaryArtistNames, ignoreCase = true) }
        .thenBy { -abs((it.duration ?: 0.0) - (duration ?: 0)) })
}

@Singleton
class LyricsRepository @Inject constructor(client: OkHttpClient, private val moshi: Moshi) {
    private val http = client.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    private val api = Retrofit.Builder()
        .baseUrl("https://www.jiosaavn.com/")
        .client(http)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build().create(LyricsApi::class.java)

    private val lastLyricsPlusMirror = AtomicReference<String?>(null)

    suspend fun load(song: Song, onLineSynced: ((Lyrics) -> Unit)? = null): Lyrics = withContext(Dispatchers.IO) {
        val title = cleanLyricsTitle(song.name)
        val artist = song.primaryArtistNames
        val duration = song.duration?.takeIf { it > 0 }
        val album = song.album.name?.takeIf { it.isNotBlank() }

        var lineFallback: Lyrics? = null
        var plainFallback: Lyrics? = null
        var isrc: String? = null

        fun recordOrWin(candidate: Lyrics?): Lyrics? {
            if (candidate == null || candidate.lines.isEmpty() || isInstrumentalNotice(candidate)) return null
            if (candidate.synced) {
                if (onLineSynced == null || candidate.lines.any { it.spans.isNotEmpty() }) return candidate
                // Make the first usable result available while checking for finer timing.
                if (lineFallback == null) {
                    lineFallback = candidate
                    onLineSynced(candidate)
                }
            } else if (plainFallback == null) plainFallback = candidate
            return null
        }

        if (artist.isNotBlank()) {
            recordOrWin(optional { fetchLrcRed(title, artist, duration) })?.let { return@withContext it }

            val bini = optional { fetchBiniLyrics(title, artist, duration, album) }
            isrc = bini?.first
            recordOrWin(bini?.second)?.let { return@withContext it }

            recordOrWin(optional { fetchBetterLyrics(BETTER_LYRICS_URL, title, artist, duration, album) })?.let { return@withContext it }

            if (lineFallback == null) {
                val lrcHit = optional { api.search(title).match(song) }
                recordOrWin(Lyrics.parse(lrcHit?.syncedLyrics, lrcHit?.plainLyrics))?.let { return@withContext it }
            }

            recordOrWin(optional { fetchBetterLyrics(BETTER_LYRICS_PORTATO_URL, title, artist, duration, album) })?.let { return@withContext it }
            recordOrWin(optional { fetchLyricsPlus(title, artist, duration, album, isrc) })?.let { return@withContext it }
            recordOrWin(optional { fetchUnison(title, artist, duration, album) })?.let { return@withContext it }
            lineFallback?.let { return@withContext it }
            val kugou = optional { fetchKuGou(title, artist, duration, album) }
            if (kugou != null) return@withContext kugou
        }

        if (song.hasLyrics) {
            val saavn = optional { api.saavn(song.lyricsId?.ifBlank { null } ?: song.id).lyrics }
            if (!saavn.isNullOrBlank()) {
                val parsed = Lyrics.parse(null, unescapeSaavnLyrics(saavn))
                if (parsed.lines.isNotEmpty()) return@withContext parsed
            }
        }

        plainFallback?.let { return@withContext it }

        if (artist.isNotBlank()) {
            optional { fetchGenius(title, artist) }?.takeIf { it.lines.isNotEmpty() }?.let { return@withContext it }
        }

        Lyrics(emptyList())
    }

    private suspend fun fetchLrcRed(title: String, artist: String, duration: Int?): Lyrics? {
        val url = "https://lrc.red/search.json".toHttpUrl().newBuilder()
            .addQueryParameter("q", "$title $artist".trim())
            .build().toString()
        val hits = decodeJson<LrcRedResponse>(get(url))?.hits.orEmpty().map {
            LrcRedMatchCandidate(it.isrc, it.title, it.artist, it.duration)
        }
        val code = normalizeIsrc(bestLrcRedHit(hits, title, artist, duration)?.isrc) ?: return null
        val ttml = get("https://lrc.red/s/$code.ttml") ?: return null
        return parseTtmlLyrics(ttml).takeIf { it.lines.isNotEmpty() }
    }

    private suspend fun fetchBiniLyrics(
        title: String,
        artist: String,
        duration: Int?,
        album: String?
    ): Pair<String?, Lyrics?>? {
        val url = "https://lyrics-api.binimum.org/".toHttpUrl().newBuilder()
            .addQueryParameter("track", title)
            .addQueryParameter("artist", artist)
            .apply {
                if (album != null) addQueryParameter("album", album)
                if (duration != null) addQueryParameter("duration", duration.toString())
            }
            .build().toString()
        val hits = decodeJson<BiniResponse>(get(url))?.results.orEmpty().map {
            LrcRedMatchCandidate(it.isrc, it.trackName, it.artistName, it.duration?.toDouble(), it.lyricsUrl)
        }
        val best = bestLrcRedHit(hits, title, artist, duration) ?: return null
        val isrc = normalizeIsrc(best.isrc)
        val docUrl = best.lyricsUrl?.takeIf { it.isNotBlank() } ?: return isrc to null
        val ttml = get(docUrl) ?: return isrc to null
        return isrc to parseTtmlLyrics(ttml).takeIf { it.lines.isNotEmpty() }
    }

    private suspend fun fetchBetterLyrics(
        endpoint: String,
        title: String,
        artist: String,
        duration: Int?,
        album: String?
    ): Lyrics? {
        val url = endpoint.toHttpUrl().newBuilder()
            .addQueryParameter("s", title)
            .addQueryParameter("a", artist)
            .apply {
                if (duration != null) addQueryParameter("d", duration.toString())
                if (album != null) addQueryParameter("al", album)
            }
            .build().toString()
        val body = get(url) ?: return null
        return parseProviderLyrics(body, moshi).takeIf { it.lines.isNotEmpty() }
    }

    private suspend fun fetchLyricsPlus(
        title: String,
        artist: String,
        duration: Int?,
        album: String?,
        isrc: String?
    ): Lyrics? {
        val hosts = lastLyricsPlusMirror.get()
            ?.let { listOf(it) + LYRICS_PLUS_MIRRORS.filterNot { mirror -> mirror == it } }
            ?: LYRICS_PLUS_MIRRORS
        for (host in hosts) {
            val url = "$host/v2/lyrics/get".toHttpUrl().newBuilder()
                .addQueryParameter("title", title)
                .addQueryParameter("artist", artist)
                .apply {
                    if (duration != null) addQueryParameter("duration", duration.toString())
                    if (album != null) addQueryParameter("album", album)
                    if (!isrc.isNullOrBlank()) addQueryParameter("isrc", isrc)
                }
                .build().toString()
            val response = decodeJson<LyricsPlusResponse>(get(url)) ?: continue
            val lines = response.lyrics.orEmpty().mapNotNull { line ->
                val start = line.time ?: return@mapNotNull null
                val parts = line.syllabus.orEmpty().map { syllable ->
                    val end = syllable.time?.let { time -> syllable.duration?.let { time + it } }
                    LyricPart(syllable.text.orEmpty(), syllable.time, end)
                }
                val first = parts.mapNotNull { it.startMs }.minOrNull() ?: start
                timedLyricLine(minOf(start, first), parts, line.duration?.let { start + it })
                    .takeIf { it.text.isNotBlank() }
                    ?: line.text?.trim()?.takeIf { it.isNotEmpty() }?.let { LyricLine(start, it) }
            }.sortedBy { it.timeMs }
            if (lines.isNotEmpty()) {
                lastLyricsPlusMirror.set(host)
                return Lyrics(lines)
            }
        }
        return null
    }

    private suspend fun fetchUnison(title: String, artist: String, duration: Int?, album: String?): Lyrics? {
        val url = "https://unison.boidu.dev/lyrics".toHttpUrl().newBuilder()
            .addQueryParameter("song", title)
            .addQueryParameter("artist", artist)
            .apply {
                if (album != null) addQueryParameter("album", album)
                if (duration != null) addQueryParameter("duration", duration.toString())
            }
            .build().toString()
        val response = decodeJson<UnisonResponse>(get(url)) ?: return null
        if (response.success != true) return null
        val entry = response.data ?: return null
        val text = entry.lyrics?.takeIf { it.isNotBlank() } ?: return null
        return when {
            entry.format.equals("ttml", ignoreCase = true) -> parseTtmlLyrics(text)
            entry.syncType.equals("plain", ignoreCase = true) -> Lyrics.parse(null, text)
            else -> Lyrics.parse(text, null)
        }.takeIf { it.lines.isNotEmpty() }
    }

    private suspend fun fetchKuGou(title: String, artist: String, duration: Int?, album: String?): Lyrics? {
        val keyword = buildString {
            append(stripKugouParenthetical(title))
            append(" - ")
            append(stripKugouParenthetical(artist))
            if (album != null) {
                append(' ')
                append(album)
            }
        }
        val searchUrl = "https://mobileservice.kugou.com/api/v3/search/song".toHttpUrl().newBuilder()
            .addQueryParameter("version", "9108")
            .addQueryParameter("plat", "0")
            .addQueryParameter("pagesize", "8")
            .addQueryParameter("showtype", "0")
            .addQueryParameter("keyword", keyword)
            .build().toString()
        val hashes = decodeJson<KugouSongResponse>(get(searchUrl))?.data?.info.orEmpty()
            .filter { duration == null || (it.duration >= 0 && abs(it.duration - duration) <= 8) }
            .sortedBy { if (duration != null) abs(it.duration - duration) else 0 }
            .mapNotNull { it.hash?.takeIf { h -> h.isNotBlank() } }

        var candidate: KugouCandidate? = null
        for (hash in hashes) {
            val byHash = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("ver", "1")
                .addQueryParameter("man", "yes")
                .addQueryParameter("client", "pc")
                .addQueryParameter("hash", hash)
                .build().toString()
            candidate = decodeJson<KugouLyricsResponse>(get(byHash))?.candidates?.firstOrNull()
            if (candidate != null) break
        }
        if (candidate == null) {
            val byKeyword = "https://lyrics.kugou.com/search".toHttpUrl().newBuilder()
                .addQueryParameter("ver", "1")
                .addQueryParameter("man", "yes")
                .addQueryParameter("client", "pc")
                .addQueryParameter("keyword", keyword)
                .apply { if (duration != null) addQueryParameter("duration", (duration * 1000).toString()) }
                .build().toString()
            candidate = decodeJson<KugouLyricsResponse>(get(byKeyword))?.candidates?.firstOrNull()
        }
        val id = candidate?.id?.takeIf { it.isNotBlank() } ?: return null
        val key = candidate.accesskey?.takeIf { it.isNotBlank() } ?: return null
        val dlUrl = "https://lyrics.kugou.com/download".toHttpUrl().newBuilder()
            .addQueryParameter("fmt", "lrc")
            .addQueryParameter("charset", "utf8")
            .addQueryParameter("client", "pc")
            .addQueryParameter("ver", "1")
            .addQueryParameter("id", id)
            .addQueryParameter("accesskey", key)
            .build().toString()
        val content = decodeJson<KugouDownloadResponse>(get(dlUrl))?.content?.takeIf { it.isNotBlank() } ?: return null
        val decoded = content.decodeBase64()?.utf8() ?: return null
        val stripped = stripKugouCredits(decoded)
        val lyrics = Lyrics.parse(stripped, null)
        return lyrics.takeIf { it.lines.isNotEmpty() && !isInstrumentalNotice(it) }
    }

    private suspend fun fetchGenius(title: String, artist: String): Lyrics? {
        for (query in geniusSearchQueries(title, artist)) {
            val url = "https://genius.com/api/search/multi".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .build().toString()
            val body = get(url, userAgent = GENIUS_AGENT, accept = GENIUS_ACCEPT, acceptLanguage = "en-US,en;q=0.9") ?: continue
            val hits = decodeJson<GeniusSearchResponse>(body)?.response?.sections
                ?.firstOrNull { it.type == "song" }?.hits.orEmpty()
                .mapNotNull { wrapper ->
                    wrapper.result?.let { GeniusSearchCandidate(it.title, it.artistNames, it.path, it.url) }
                }
            val songUrl = bestGeniusHit(hits, title, artist)?.url ?: continue
            val html = get(songUrl, userAgent = GENIUS_AGENT, accept = GENIUS_ACCEPT, acceptLanguage = "en-US,en;q=0.9") ?: continue
            val parsed = parseGeniusHtml(html)
            if (parsed.lines.isNotEmpty()) return parsed
        }
        return null
    }

    private inline fun <reified T> decodeJson(body: String?): T? =
        if (body.isNullOrBlank()) null else runCatching { moshi.adapter(T::class.java).fromJson(body) }.getOrNull()

    private suspend fun get(
        url: String,
        userAgent: String = LYRICS_AGENT,
        accept: String = "application/json",
        acceptLanguage: String? = null
    ): String? = suspendCancellableCoroutine { cont ->
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Accept", accept)
            .apply { if (acceptLanguage != null) header("Accept-Language", acceptLanguage) }
            .build()
        val call = http.newCall(request)
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resume(null)
            }

            override fun onResponse(call: Call, response: Response) {
                val body = response.use { if (it.isSuccessful) it.body?.string() else null }
                if (cont.isActive) cont.resume(body)
            }
        })
    }

    private suspend fun <T> optional(request: suspend () -> T): T? = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private companion object {
        const val LYRICS_AGENT = "Auvra (https://github.com/KamalMahanna/Auvra)"
        // Cloudflare challenges browser UAs on Genius when TLS/sec-ch-ua don't match; plain UA passes.
        const val GENIUS_AGENT = "Auvra"
        const val GENIUS_ACCEPT = "text/html,application/xhtml+xml,application/xml;q=0.9,application/json,*/*;q=0.8"
        const val BETTER_LYRICS_URL = "https://lyrics-api.boidu.dev/getLyrics"
        const val BETTER_LYRICS_PORTATO_URL = "https://lyrics-api.boidu.dev/qq/getLyrics"
        val LYRICS_PLUS_MIRRORS = listOf(
            "https://lyricsplus.prjktla.my.id",
            "https://lyricsplus.binimum.org"
        )
    }
}
