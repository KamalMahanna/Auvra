package com.auvra.app

import com.auvra.app.data.model.ArtistMap
import com.auvra.app.data.model.DownloadLink
import com.auvra.app.data.model.Song
import com.auvra.app.data.model.SongAlbum
import com.auvra.app.data.model.SongArtists
import com.auvra.app.data.repository.SaavnLyrics
import com.auvra.app.data.repository.TrackLyrics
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
        assertEquals("Track", track?.trackName)
        assertEquals("Hello", saavn?.lyrics)
    }
}
