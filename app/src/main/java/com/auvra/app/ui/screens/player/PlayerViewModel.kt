package com.auvra.app.ui.screens.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.Song
import com.auvra.app.data.repository.LyricsRepository
import com.auvra.app.data.repository.DownloadRepository
import com.auvra.app.download.SongDownloader
import com.auvra.app.player.MusicPlayerManager
import com.auvra.app.player.QueueManager
import com.auvra.app.utils.NetworkMonitor
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.channelFlow
import javax.inject.Inject

@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val musicPlayerManager: MusicPlayerManager,
    private val songDownloader: SongDownloader,
    private val downloadRepository: DownloadRepository,
    private val queueManager: QueueManager,
    private val lyricsRepository: LyricsRepository,
    networkMonitor: NetworkMonitor
) : ViewModel() {

    val isOnline = networkMonitor.isOnline
    val playbackState = musicPlayerManager.playbackState
    // Only the visible player needs sub-second updates. Keep widget refreshes and
    // saved-position writes on the audio service's slower clock.
    val playhead = channelFlow {
        playbackState.collectLatest { state ->
            if (state.isPlaying && !state.isBuffering) {
                val player = musicPlayerManager.getPlayer()
                while (true) {
                    send(player.currentPosition.coerceAtLeast(0))
                    delay(80)
                }
            } else {
                send(state.currentPosition)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(), playbackState.value.currentPosition)

    val downloadStates = songDownloader.downloadStates
    val queue = queueManager.queue
    val queueIndex = queueManager.currentIndex
    val downloadedSongs = downloadRepository.downloadedSongs
    val isShuffleEnabled = queueManager.isShuffleEnabled

    val currentSong: StateFlow<Song?> = musicPlayerManager.playbackState
        .map { it.currentSong }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val currentSongId: StateFlow<String?> = musicPlayerManager.playbackState
        .map { it.currentSong?.id }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val isPlaying: StateFlow<Boolean> = musicPlayerManager.playbackState
        .map { it.isPlaying }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val isBuffering: StateFlow<Boolean> = musicPlayerManager.playbackState
        .map { it.isBuffering }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    suspend fun loadLyrics(song: Song, onLineSynced: (Lyrics) -> Unit) = lyricsRepository.load(song, onLineSynced)

    // Read on the UI frame clock only while drawing a word-timed lyric.
    fun lyricPositionMs(): Long = musicPlayerManager.getPlayer().currentPosition.coerceAtLeast(0)

    fun playSongFromList(songs: List<Song>, index: Int) {
        musicPlayerManager.playSongFromQueue(songs, index)
    }

    fun playSongWithRecommendations(song: Song) {
        musicPlayerManager.playSongWithRecommendations(song)
    }

    fun playNext() {
        viewModelScope.launch {
            musicPlayerManager.playNext()
        }
    }

    fun playPrevious() {
        musicPlayerManager.playPrevious()
    }

    fun togglePlayPause() {
        musicPlayerManager.togglePlayPause()
    }

    fun seekTo(position: Long) {
        musicPlayerManager.seekTo(position)
    }

    fun downloadSong(song: Song) {
        viewModelScope.launch {
            songDownloader.downloadSong(song)
        }
    }

    fun isSongDownloaded(song: Song): Boolean {
        return downloadRepository.isSongDownloaded(song)
    }

    fun playQueueIndex(index: Int) {
        musicPlayerManager.jumpToQueueIndex(index)
    }

    fun removeFromQueue(index: Int) {
        queueManager.removeAt(index)
    }

    fun toggleShuffle() {
        queueManager.toggleShuffle()
    }
}
