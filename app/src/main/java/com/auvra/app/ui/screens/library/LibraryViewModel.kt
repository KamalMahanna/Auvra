package com.auvra.app.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auvra.app.data.model.DownloadedSong
import com.auvra.app.data.repository.DownloadRepository
import com.auvra.app.download.SongDownloader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val downloadRepository: DownloadRepository,
    songDownloader: SongDownloader
) : ViewModel() {

    val downloadedSongs = downloadRepository.downloadedSongs

    val isUpdating: StateFlow<Boolean> = combine(
        downloadRepository.isRefreshing,
        songDownloader.downloadStates
    ) { refreshing, states ->
        refreshing || states.values.any { it.isDownloading }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    init {
        viewModelScope.launch {
            downloadRepository.refreshDownloadedSongs()
        }
    }

    fun deleteSong(song: DownloadedSong) {
        viewModelScope.launch {
            downloadRepository.deleteSong(song)
        }
    }
}
