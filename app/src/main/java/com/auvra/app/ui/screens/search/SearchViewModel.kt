package com.auvra.app.ui.screens.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.auvra.app.data.model.*
import com.auvra.app.data.repository.DownloadRepository
import com.auvra.app.data.repository.MusicRepository
import com.auvra.app.utils.NetworkMonitor
import com.auvra.app.utils.SongDeduplicator
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import javax.inject.Inject

data class SearchUiState(
    val query: String = "",
    val isLoading: Boolean = false,
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<SearchArtist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val error: String? = null,
    val isOfflineMode: Boolean = false,
    val isArtistDetailLoading: Boolean = false,
    val selectedArtistDetail: ArtistDetail? = null,
    val isPlaylistDetailLoading: Boolean = false,
    val selectedPlaylist: Playlist? = null,
    val isAlbumDetailLoading: Boolean = false,
    val selectedAlbum: Album? = null
)

@HiltViewModel
class SearchViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val networkMonitor: NetworkMonitor,
    private val downloadRepository: DownloadRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState.asStateFlow()

    private var searchJob: Job? = null

    init {
        viewModelScope.launch {
            downloadRepository.downloadedSongs.collect {
                if (!networkMonitor.isOnlineNow() && _uiState.value.query.isNotBlank()) {
                    performOfflineSearch(_uiState.value.query)
                }
            }
        }

        viewModelScope.launch {
            networkMonitor.isOnline.collect { isOnline ->
                if (isOnline && _uiState.value.isOfflineMode && _uiState.value.query.isNotBlank()) {
                    performSearch(_uiState.value.query)
                } else if (!isOnline && _uiState.value.query.isNotBlank() && !_uiState.value.isOfflineMode) {
                    performOfflineSearch(_uiState.value.query)
                }
            }
        }
    }

    fun retry() {
        performSearch(_uiState.value.query)
    }

    private fun sanitizeError(e: Throwable, fallback: String): String {
        return if (!networkMonitor.isOnlineNow() || NetworkMonitor.isNetworkError(e)) {
            "No internet connection"
        } else {
            e.message ?: fallback
        }
    }

    fun onQueryChange(query: String) {
        _uiState.value = _uiState.value.copy(query = query)
        performSearch(query)
    }

    private fun performSearch(query: String) {
        searchJob?.cancel()
        if (query.isBlank()) {
            _uiState.value = _uiState.value.copy(
                songs = emptyList(),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
                isLoading = false,
                error = null,
                isOfflineMode = !networkMonitor.isOnlineNow()
            )
            return
        }

        if (!networkMonitor.isOnlineNow()) {
            performOfflineSearch(query)
            return
        }

        searchJob = viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true, error = null, isOfflineMode = false)
            delay(400) // debounce
            if (!networkMonitor.isOnlineNow()) {
                performOfflineSearch(query)
                return@launch
            }
            val songsDeferred = async { musicRepository.searchSongs(query) }
            val albumsDeferred = async { musicRepository.searchAlbums(query) }
            val artistsDeferred = async { musicRepository.searchArtists(query) }
            val playlistsDeferred = async { musicRepository.searchPlaylists(query) }

            val songsResult = songsDeferred.await()
            val albumsResult = albumsDeferred.await()
            val artistsResult = artistsDeferred.await()
            val playlistsResult = playlistsDeferred.await()

            if (songsResult.isSuccess || albumsResult.isSuccess || artistsResult.isSuccess || playlistsResult.isSuccess) {
                val rawSongs = songsResult.getOrNull().orEmpty()
                val rawAlbums = albumsResult.getOrNull().orEmpty()
                val rawArtists = artistsResult.getOrNull().orEmpty()
                val rawPlaylists = playlistsResult.getOrNull().orEmpty()

                // Deduplicate and sort songs by playCount desc
                val cleanSongs = SongDeduplicator.deduplicate(rawSongs)
                    .sortedByDescending { it.playCount ?: 0 }

                // Deduplicate albums by ID
                val cleanAlbums = rawAlbums.distinctBy { it.id }

                // Deduplicate artists by ID
                val cleanArtists = rawArtists.distinctBy { it.id }

                // Deduplicate playlists by ID
                val cleanPlaylists = rawPlaylists.distinctBy { it.id }

                _uiState.value = _uiState.value.copy(
                    isLoading = false,
                    songs = cleanSongs,
                    albums = cleanAlbums,
                    artists = cleanArtists,
                    playlists = cleanPlaylists,
                    isOfflineMode = false
                )
            } else {
                val anyNetworkErr = !networkMonitor.isOnlineNow() ||
                    listOf(songsResult, albumsResult, artistsResult, playlistsResult)
                        .mapNotNull { it.exceptionOrNull() }
                        .any { NetworkMonitor.isNetworkError(it) }

                if (anyNetworkErr) {
                    performOfflineSearch(query)
                } else {
                    val errorMsg = songsResult.exceptionOrNull()?.message
                        ?: albumsResult.exceptionOrNull()?.message
                        ?: artistsResult.exceptionOrNull()?.message
                        ?: playlistsResult.exceptionOrNull()?.message
                        ?: "Search failed"
                    _uiState.value = _uiState.value.copy(isLoading = false, error = errorMsg)
                }
            }
        }
    }

    private fun performOfflineSearch(query: String) {
        val q = query.trim()
        if (q.isBlank()) {
            _uiState.value = _uiState.value.copy(
                songs = emptyList(),
                albums = emptyList(),
                artists = emptyList(),
                playlists = emptyList(),
                isLoading = false,
                error = null,
                isOfflineMode = true
            )
            return
        }

        val matchingSongs = downloadRepository.downloadedSongs.value.filter { ds ->
            ds.name.contains(q, ignoreCase = true) ||
            ds.artist.contains(q, ignoreCase = true) ||
            (ds.album?.contains(q, ignoreCase = true) == true)
        }.map { it.toSong() }

        _uiState.value = _uiState.value.copy(
            isLoading = false,
            songs = matchingSongs,
            albums = emptyList(),
            artists = emptyList(),
            playlists = emptyList(),
            error = null,
            isOfflineMode = true
        )
    }

    fun selectArtist(artistId: String) {
        if (musicRepository.getCachedArtist(artistId) == null) {
            _uiState.value = _uiState.value.copy(isArtistDetailLoading = true, selectedArtistDetail = null)
        }
        viewModelScope.launch {
            musicRepository.getArtistById(artistId)
                .onSuccess { detail ->
                    val songs = detail.topSongs?.let(SongDeduplicator::deduplicate)
                    _uiState.value = _uiState.value.copy(
                        isArtistDetailLoading = false,
                        selectedArtistDetail = detail.copy(topSongs = songs)
                    )
                }
                .onFailure { e ->
                    if (_uiState.value.selectedArtistDetail == null) {
                        _uiState.value = _uiState.value.copy(
                            isArtistDetailLoading = false,
                            error = sanitizeError(e, "Failed to load artist")
                        )
                    }
                }
        }
    }

    fun selectPlaylist(playlistId: String) {
        if (musicRepository.getCachedPlaylist(playlistId) == null) {
            _uiState.value = _uiState.value.copy(isPlaylistDetailLoading = true, selectedPlaylist = null)
        }
        viewModelScope.launch {
            musicRepository.getPlaylistById(playlistId)
                .onSuccess { detail ->
                    val songs = detail.songs?.let(SongDeduplicator::deduplicate)
                    _uiState.value = _uiState.value.copy(
                        isPlaylistDetailLoading = false,
                        selectedPlaylist = detail.copy(songs = songs)
                    )
                }
                .onFailure { e ->
                    if (_uiState.value.selectedPlaylist == null) {
                        _uiState.value = _uiState.value.copy(
                            isPlaylistDetailLoading = false,
                            error = sanitizeError(e, "Failed to load playlist")
                        )
                    }
                }
        }
    }

    fun selectAlbum(albumId: String) {
        if (musicRepository.getCachedAlbum(albumId) == null) {
            _uiState.value = _uiState.value.copy(isAlbumDetailLoading = true, selectedAlbum = null)
        }
        viewModelScope.launch {
            musicRepository.getAlbumById(albumId)
                .onSuccess { detail ->
                    val songs = detail.songs?.let(SongDeduplicator::deduplicate)
                    _uiState.value = _uiState.value.copy(
                        isAlbumDetailLoading = false,
                        selectedAlbum = detail.copy(songs = songs)
                    )
                }
                .onFailure { e ->
                    if (_uiState.value.selectedAlbum == null) {
                        _uiState.value = _uiState.value.copy(
                            isAlbumDetailLoading = false,
                            error = sanitizeError(e, "Failed to load album")
                        )
                    }
                }
        }
    }

    fun clearSelection() {
        _uiState.value = _uiState.value.copy(selectedPlaylist = null, selectedAlbum = null, selectedArtistDetail = null)
    }
}
