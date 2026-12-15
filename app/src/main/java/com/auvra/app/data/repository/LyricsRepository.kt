package com.auvra.app.data.repository

import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.Song
import com.auvra.app.data.model.unescapeHtml
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import retrofit2.http.GET
import retrofit2.http.Query
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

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

private interface LyricsApi {
    @GET("https://lrclib.net/api/search")
    suspend fun search(@Query("track_name") title: String): List<TrackLyrics>

    @GET("api.php?__call=lyrics.getLyrics&_format=json&_marker=0&api_version=4&ctx=web6dot0")
    suspend fun saavn(@Query("lyrics_id") songId: String): SaavnLyrics
}

private val versionSuffix = Regex("""(?i)\s*[\[(]from .+$""")
private fun String.titleKey() = replace(versionSuffix, "").trim()

internal fun List<TrackLyrics>.match(song: Song): TrackLyrics? {
    val artists = song.primaryArtistNames.lowercase().split(", ").filter { it.isNotBlank() }
    val duration = song.duration?.takeIf { it > 0 }
    return filter { hit ->
        hit.trackName.titleKey().equals(song.name.titleKey(), ignoreCase = true) &&
            (duration == null || hit.duration != null && abs(hit.duration - duration) <= 3) &&
            artists.any { it in hit.artistName.lowercase().split(", ", " & ", "/", " feat. ") } &&
            (!hit.syncedLyrics.isNullOrBlank() || !hit.plainLyrics.isNullOrBlank())
    }.maxWithOrNull(compareBy<TrackLyrics> { !it.syncedLyrics.isNullOrBlank() }
        .thenBy { it.artistName.equals(song.primaryArtistNames, ignoreCase = true) }
        .thenBy { -abs((it.duration ?: 0.0) - (duration ?: 0)) })
}

@Singleton
class LyricsRepository @Inject constructor(client: OkHttpClient, moshi: Moshi) {
    private val api = Retrofit.Builder()
        .baseUrl("https://www.jiosaavn.com/")
        .client(client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build())
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build().create(LyricsApi::class.java)

    suspend fun load(song: Song): Lyrics = withContext(Dispatchers.IO) {
        val hit = if (song.primaryArtistNames.isBlank()) null else optional {
            api.search(song.name.titleKey()).match(song)
        }
        val lyrics = Lyrics.parse(hit?.syncedLyrics, hit?.plainLyrics)
        if (lyrics.synced || !song.hasLyrics) return@withContext lyrics
        val plain = optional { api.saavn(song.lyricsId?.ifBlank { null } ?: song.id).lyrics }
        if (plain.isNullOrBlank()) lyrics else Lyrics.parse(null, plain.unescapeHtml())
    }

    private suspend fun <T> optional(request: suspend () -> T): T? = try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
