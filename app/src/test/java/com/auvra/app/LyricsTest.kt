package com.auvra.app

import com.auvra.app.data.model.*
import com.auvra.app.data.repository.TrackLyrics
import com.auvra.app.data.repository.match
import org.junit.Assert.*
import org.junit.Test

class LyricsTest {
    @Test fun supportsOffsetsRepeatedChorusesAndSeekingBothWays() {
        val lyrics = Lyrics.parse("""
            [offset:+100]
            [00:02.5][01:15.023]Chorus
            [00:01.25]Verse
            [00:09]
        """.trimIndent(), null)
        assertEquals(listOf(1150L, 2400L, 8900L, 74923L), lyrics.lines.map { it.timeMs })
        assertEquals(-1, lyrics.activeIndex(1149))
        assertEquals(1, lyrics.activeIndex(2400))
        assertEquals("", lyrics.lines[lyrics.activeIndex(9000)].text)
        assertEquals("Chorus", lyrics.lines[lyrics.activeIndex(75000)].text)
        assertEquals(0, lyrics.activeIndex(1800))
    }

    @Test fun plainTextDoesNotPretendToBeSynced() {
        val lyrics = Lyrics.parse("[ar:Unknown]\n[00:61.12]invalid", "\nFirst\n\nSecond")
        assertFalse(lyrics.synced)
        assertEquals(2, lyrics.lines.size)
        assertEquals(-1, lyrics.activeIndex(9000))
        assertTrue(Lyrics.parse(null, null).lines.isEmpty())
    }

    @Test fun checksTitleArtistsAndDurationBeforePreferringTimedLyrics() {
        val song = Song("id", "Title (From \"Album\")", duration = 120,
            artists = SongArtists(primary = listOf(ArtistMap(name = "Singer"))))
        val timed = TrackLyrics("Title", "Composer, Singer", 119.5, "[00:01]Line", null)
        val plain = timed.copy(syncedLyrics = null, plainLyrics = "Line")
        val unrelated = listOf(timed.copy(duration = 150.0), timed.copy(artistName = "Another Singer"),
            timed.copy(trackName = "Title (Remix)"))
        assertNull(unrelated.match(song))
        assertEquals(timed, (unrelated + plain + timed).match(song))
    }
}
