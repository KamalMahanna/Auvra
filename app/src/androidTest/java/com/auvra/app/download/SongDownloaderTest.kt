package com.auvra.app.download

import androidx.test.platform.app.InstrumentationRegistry
import com.auvra.app.data.local.DownloadedSongDao
import com.auvra.app.data.model.DownloadLink
import com.auvra.app.data.model.DownloadedSong
import com.auvra.app.data.model.Song
import com.auvra.app.data.repository.DownloadRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

class SongDownloaderTest {
    @Test
    fun staysBusyUntilLibraryPublishesSavedSong() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString().replace("-", "")
        val song = Song(id, id, downloadUrl = listOf(DownloadLink("320kbps", "https://example.invalid/test")))
        val library = MutableStateFlow(List(1000) {
            DownloadedSong("$it", "Title", "Artist", null, null, "/test/$it.m4a", null)
        })
        val inserted = CompletableDeferred<DownloadedSong>()
        val dao = object : DownloadedSongDao {
            override fun getAllDownloadedSongs() = library
            override suspend fun getAllDownloadedSongsList() = emptyList<DownloadedSong>()
            override suspend fun deleteDownloadedSong(song: DownloadedSong) = Unit
            override suspend fun insertDownloadedSongs(songs: List<DownloadedSong>) {
                songs.firstOrNull { id in it.filePath }?.let { inserted.complete(it) }
            }
        }
        val repository = DownloadRepository(context, dao)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(ByteArray(16384).toResponseBody()).build()
        }.build()
        val downloader = SongDownloader(context, repository, client)
        val file = repository.getFileForSong(song)
        try {
            withTimeout(10_000) {
                repository.downloadedSongs.first { it.isNotEmpty() }
                val result = async { downloader.downloadSong(song) }
                val saved = inserted.await()
                assertTrue(file.exists())
                assertFalse(repository.isSongDownloaded(song))
                assertEquals(DownloadState.Saving, downloader.downloadStates.value[id])
                assertFalse(result.isCompleted)

                library.value += saved
                assertTrue(result.await())
                assertTrue(repository.isSongDownloaded(song))
                assertFalse(id in downloader.downloadStates.value)
            }
        } finally {
            file.delete()
        }
        Unit
    }
}
