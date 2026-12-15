package com.auvra.app

import com.auvra.app.data.model.ArtistMap
import com.auvra.app.data.model.DownloadLink
import com.auvra.app.data.model.Song
import com.auvra.app.data.model.SongAlbum
import com.auvra.app.data.model.SongArtists
import com.auvra.app.data.repository.BiniResponse
import com.auvra.app.data.repository.GeniusSearchResponse
import com.auvra.app.data.repository.KugouDownloadResponse
import com.auvra.app.data.repository.LrcRedResponse
import com.auvra.app.data.repository.LyricsPlusResponse
import com.auvra.app.data.repository.SaavnLyrics
import com.auvra.app.data.repository.TrackLyrics
import com.auvra.app.data.repository.UnisonResponse
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import org.junit.Assert.assertEquals
import org.junit.Test

class MoshiCodegenTest {
    private val moshi = Moshi.Builder().build()

    @Test
    fun queueSongsRoundTripWithoutKotlinReflect() {
        val song = Song(
            id = "s1",
            name = "Track",
            duration = 210,
            album = SongAlbum(id = "a1", name = "Album", url = null),
            artists = SongArtists(primary = listOf(ArtistMap(id = "ar1", name = "Artist"))),
            image = listOf(DownloadLink("500x500", "https://example.com/art.jpg")),
            downloadUrl = listOf(DownloadLink("320kbps", "https://example.com/audio.m4a"))
        )
        val type = Types.newParameterizedType(List::class.java, Song::class.java)
        val adapter = moshi.adapter<List<Song>>(type)
        assertEquals(listOf(song), adapter.fromJson(adapter.toJson(listOf(song))))
    }

    @Test
    fun lyricsModelsDeserializeWithoutKotlinReflect() {
        val track = moshi.adapter(TrackLyrics::class.java)
            .fromJson("""{"trackName":"Track","artistName":"Artist","duration":210.0,"syncedLyrics":"[00:01]Hi","plainLyrics":null}""")
        val saavn = moshi.adapter(SaavnLyrics::class.java)
            .fromJson("""{"lyrics":"Hello"}""")
        val lrcRed = moshi.adapter(LrcRedResponse::class.java)
            .fromJson("""{"hits":[{"isrc":"USABC1234567","title":"Track","artist":"Artist","duration":210.0}]}""")
        val bini = moshi.adapter(BiniResponse::class.java)
            .fromJson("""{"results":[{"track_name":"Track","artist_name":"Artist","duration":210,"isrc":"USABC1234567","lyricsUrl":"https://lrc.red/s/USABC1234567.ttml"}]}""")
        val plus = moshi.adapter(LyricsPlusResponse::class.java)
            .fromJson("""{"lyrics":[{"time":1000,"text":"Hi","syllabus":[{"time":1000,"text":"Hi"}]}]}""")
        val unison = moshi.adapter(UnisonResponse::class.java)
            .fromJson("""{"success":true,"data":{"lyrics":"Hi","format":"lrc","syncType":"linesync"}}""")
        val kugou = moshi.adapter(KugouDownloadResponse::class.java)
            .fromJson("""{"content":"SGVsbG8="}""")
        val genius = moshi.adapter(GeniusSearchResponse::class.java)
            .fromJson("""{"response":{"sections":[{"type":"song","hits":[{"result":{"title":"Track","artist_names":"Artist","path":"/p","url":"https://genius.com/p"}}]}]}}""")
        assertEquals("Track", track?.trackName)
        assertEquals("Hello", saavn?.lyrics)
        assertEquals("USABC1234567", lrcRed?.hits?.single()?.isrc)
        assertEquals("Track", bini?.results?.single()?.trackName)
        assertEquals("Hi", plus?.lyrics?.single()?.text)
        assertEquals(true, unison?.success)
        assertEquals("SGVsbG8=", kugou?.content)
        assertEquals("https://genius.com/p", genius?.response?.sections?.single()?.hits?.single()?.result?.url)
    }
}
