package com.auvra.app

import com.auvra.app.data.model.Song
import com.auvra.app.player.playbackOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackOrderTest {
    private val songs = List(70) { Song("id$it", "Song $it") }

    @Test
    fun shufflePinsCurrentAndPreservesAllOtherSongs() {
        val shuffled = songs.playbackOrder(songs[46], shuffle = true)
        assertEquals(songs[46], shuffled.first())
        assertEquals(songs.size, shuffled.size)
        assertEquals(songs.toSet(), shuffled.toSet())
    }

    @Test
    fun unshuffleRestoresOriginalIndexWhenTrackIsInWindow() {
        val restored = songs.playbackOrder(songs[12], shuffle = false, windowSize = 31)
        assertEquals(songs, restored)
    }

    @Test
    fun unshuffleKeepsDistantDownloadInWindowAndResumesOriginalSequence() {
        val restored = songs.playbackOrder(songs[46], shuffle = false, windowSize = 31)
        assertEquals(songs.drop(46) + songs.take(46), restored)
    }

    @Test
    fun unshufflePreservesNewTrackMissingFromSavedOrder() {
        val current = Song("new", "New track")
        assertEquals(listOf(current) + songs, songs.playbackOrder(current, shuffle = false))
    }
}
