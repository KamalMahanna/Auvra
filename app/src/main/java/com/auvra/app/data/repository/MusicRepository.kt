package com.auvra.app.data.repository

import com.auvra.app.data.api.SaavnApi
import com.auvra.app.data.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Collections
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MusicRepository @Inject constructor(private val api: SaavnApi) {
    private val songCache = cache<Song>()
    private val suggestionCache = cache<List<Song>>()
    private val searchCache = cache<List<*>>()
    private val playlistCache = cache<Playlist>()
    private val albumCache = cache<Album>()
    private val artistCache = cache<ArtistDetail>()

    private data class Modules(val sections: List<ModuleSection>, val timestamp: Long)

    @Volatile
    private var modules: Modules? = null

    fun getCachedPlaylist(id: String): Playlist? = playlistCache[id]
    fun getCachedAlbum(id: String): Album? = albumCache[id]
    fun getCachedArtist(id: String): ArtistDetail? = artistCache[id]
    fun getCachedModules(): List<ModuleSection>? =
        modules?.takeIf { System.currentTimeMillis() - it.timestamp < 30 * 60 * 1000L }?.sections

    suspend fun searchSongs(query: String) =
        search(query, "Search failed", api::searchSongs, Song::clean)

    suspend fun searchArtists(query: String) =
        search(query, "Artist search failed", api::searchArtists, SearchArtist::clean)

    suspend fun searchAlbums(query: String) =
        search(query, "Album search failed", api::searchAlbums, Album::clean)

    suspend fun searchPlaylists(query: String) =
        search(query, "Playlist search failed", api::searchPlaylists, Playlist::clean)

    private suspend inline fun <reified T : Any> search(
        query: String,
        error: String,
        crossinline request: suspend (String) -> ApiResponse<List<T>>,
        crossinline clean: (T) -> T
    ): Result<List<T>> {
        // Each result type owns a namespace within the shared 50-entry search cache.
        val key = "${T::class.java.name}:$query"
        @Suppress("UNCHECKED_CAST")
        val cached = searchCache[key] as List<T>?
        if (cached != null) return Result.success(cached)
        return fetch(error, { request(query) }) { rows -> rows.map { clean(it) } }
            .onSuccess { searchCache[key] = it }
    }

    suspend fun getSongById(id: String) =
        cached(songCache, id, "Song not found", api::getSongById) { it.firstOrNull()?.clean() }

    suspend fun getSongSuggestions(songId: String) =
        cached(suggestionCache, songId, "No suggestions found", { api.getSongSuggestions(it) }) { songs ->
            songs.map(Song::clean)
        }

    suspend fun getArtistById(id: String) =
        cached(artistCache, id, "Artist not found", api::getArtistById, ArtistDetail::clean)

    suspend fun getAlbumById(id: String) =
        cached(albumCache, id, "Album not found", api::getAlbumById, Album::clean)

    suspend fun getPlaylistById(id: String) =
        cached(playlistCache, id, "Playlist not found", api::getPlaylistById, Playlist::clean)

    suspend fun getModules(): Result<List<ModuleSection>> {
        getCachedModules()?.let { return Result.success(it) }
        return fetch("Failed to load modules", api::getModules) { it.map(ModuleSection::clean) }
            .onSuccess { modules = Modules(it, System.currentTimeMillis()) }
    }

    private suspend fun <T : Any, R : Any> cached(
        cache: MutableMap<String, R>,
        id: String,
        error: String,
        request: suspend (String) -> ApiResponse<T>,
        clean: (T) -> R?
    ): Result<R> {
        cache[id]?.let { return Result.success(it) }
        return fetch(error, { request(id) }, clean).onSuccess { cache[id] = it }
    }

    // SaavnApiImpl retries the HTTP request before returning an unsuccessful response.
    private suspend fun <T : Any, R : Any> fetch(
        error: String,
        request: suspend () -> ApiResponse<T>,
        clean: (T) -> R?
    ): Result<R> = withContext(Dispatchers.IO) {
        try {
            val response = request()
            val value = if (response.success) response.data?.let(clean) else null
            if (value == null) Result.failure(Exception(error)) else Result.success(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun <T> cache(): MutableMap<String, T> = Collections.synchronizedMap(
        object : LinkedHashMap<String, T>(50, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, T>?): Boolean = size > 50
        }
    )
}
