package com.auvra.app.data.api

import com.auvra.app.data.model.*

interface SaavnApi {
    suspend fun searchSongs(query: String): ApiResponse<List<Song>>
    suspend fun searchArtists(query: String): ApiResponse<List<SearchArtist>>
    suspend fun searchAlbums(query: String): ApiResponse<List<Album>>
    suspend fun searchPlaylists(query: String): ApiResponse<List<Playlist>>

    suspend fun getSongById(id: String): ApiResponse<List<Song>>
    suspend fun getSongSuggestions(songId: String, limit: Int = 20): ApiResponse<List<Song>>
    suspend fun getArtistById(id: String): ApiResponse<ArtistDetail>
    suspend fun getAlbumById(id: String): ApiResponse<Album>
    suspend fun getPlaylistById(id: String): ApiResponse<Playlist>
    suspend fun getModules(): ApiResponse<List<ModuleSection>>
}
