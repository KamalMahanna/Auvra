package com.auvra.app.download

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.auvra.app.data.model.Song
import com.auvra.app.data.repository.DownloadRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.logging.Logger
import javax.inject.Inject
import javax.inject.Singleton
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory

sealed interface DownloadState {
    data class Transferring(val progress: Float?) : DownloadState
    data object Saving : DownloadState
    data class Failed(val message: String) : DownloadState

    val isDownloading: Boolean get() = this !is Failed
}

@Singleton
class SongDownloader @Inject constructor(
    @ApplicationContext private val context: Context,
    private val downloadRepository: DownloadRepository,
    private val okHttpClient: OkHttpClient
) {
    private val _downloadStates = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val downloadStates: StateFlow<Map<String, DownloadState>> = _downloadStates.asStateFlow()

    private val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    init {
        createNotificationChannel()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Auvra Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Music download progress"
            }
            notificationManager.createNotificationChannel(channel)
        }
    }

    suspend fun downloadSong(song: Song): Boolean = withContext(Dispatchers.IO) {
        Log.d(TAG, "downloadSong: songId='${song.id}', name='${song.name}'")
        val downloadUrl = song.highQualityDownloadUrl
        if (downloadUrl == null) {
            Log.e(TAG, "downloadSong: highQualityDownloadUrl is null for song='${song.name}'")
            return@withContext false
        }
        val file = downloadRepository.getFileForSong(song)

        val tempFile = File(context.cacheDir, "temp_download_${song.id}.m4a")
        val existing = file.exists() && file.canRead()
        try {
            if (!existing) {
                _downloadStates.update { it + (song.id to DownloadState.Transferring(null)) }
                transfer(song, downloadUrl, tempFile)
            }

            _downloadStates.update { it + (song.id to DownloadState.Saving) }
            updateNotification(song.name, null, saving = true)
            if (!existing) {
                writeMetadataTags(tempFile, song)
                file.parentFile?.mkdirs()
                try {
                    tempFile.copyTo(file, overwrite = true)
                } catch (e: Exception) {
                    file.delete()
                    throw e
                }
            }

            downloadRepository.indexDownload(file)
            _downloadStates.update { it - song.id }
            showCompleteNotification(song.name)
            true
        } catch (e: CancellationException) {
            _downloadStates.update { it - song.id }
            notificationManager.cancel(NOTIFICATION_ID)
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "downloadSong: Error downloading or saving song", e)
            _downloadStates.update { it + (song.id to DownloadState.Failed(e.message ?: "Download failed")) }
            notificationManager.cancel(NOTIFICATION_ID)
            false
        } finally {
            tempFile.delete()
        }
    }

    private fun transfer(song: Song, url: String, tempFile: File) {
        val request = Request.Builder().url(url).build()
        okHttpClient.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Download failed: ${response.code}" }
            val body = checkNotNull(response.body) { "Empty response body" }
            val totalBytes = body.contentLength()
            var downloadedBytes = 0L
            var lastPercent = -1
            updateNotification(song.name, null)
            FileOutputStream(tempFile).use { output ->
                val input = body.byteStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val bytesRead = input.read(buffer)
                    if (bytesRead == -1) break
                    output.write(buffer, 0, bytesRead)
                    downloadedBytes += bytesRead
                    if (totalBytes <= 0 || downloadedBytes >= totalBytes) continue

                    val progress = downloadedBytes.toFloat() / totalBytes
                    val percent = (progress * 100).toInt()
                    if (percent != lastPercent) {
                        lastPercent = percent
                        _downloadStates.update { it + (song.id to DownloadState.Transferring(progress)) }
                        updateNotification(song.name, percent)
                    }
                }
            }
        }
    }

    private fun updateNotification(songName: String, progress: Int?, saving: Boolean = false) {
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(if (saving) "Saving" else "Downloading")
            .setContentText(songName)
            .setProgress(100, progress ?: 0, progress == null)
            .setOngoing(true)
            .setSilent(true)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
    }

    private fun showCompleteNotification(songName: String) {
        notificationManager.cancel(NOTIFICATION_ID)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Download Complete")
            .setContentText(songName)
            .setAutoCancel(true)
            .build()

        notificationManager.notify(NOTIFICATION_ID + 1, notification)
    }

    private fun writeMetadataTags(file: File, song: Song) {
        try {
            // Suppress verbose jaudiotagger logging
            Logger.getLogger("org.jaudiotagger").level = java.util.logging.Level.OFF

            Log.d(TAG, "writeMetadataTags: Reading audio file: ${file.absolutePath}")
            val audioFile = AudioFileIO.read(file)
            val tag = audioFile.tagOrCreateAndSetDefault

            Log.d(TAG, "writeMetadataTags: Setting metadata: Title='${song.name}', Artist='${song.primaryArtistNames}', Album='${song.album.name}'")
            tag.setField(FieldKey.TITLE, song.name)
            tag.setField(FieldKey.ARTIST, song.primaryArtistNames)
            tag.setField(FieldKey.ALBUM, song.album.name ?: "")

            // Download and embed cover art
            val imageBytes = downloadArtworkBytes(song.highQualityImageUrl)
            if (imageBytes != null) {
                try {
                    Log.d(TAG, "writeMetadataTags: Embedding artwork bytes (size=${imageBytes.size} bytes)")
                    // Write image to a temp file in cache for ArtworkFactory
                    val tempImageFile = File(context.cacheDir, "temp_artwork_${song.id}.jpg")
                    tempImageFile.writeBytes(imageBytes)
                    val artwork = ArtworkFactory.createArtworkFromFile(tempImageFile)
                    tag.deleteArtworkField()
                    tag.setField(artwork)
                    tempImageFile.delete()
                    Log.d(TAG, "writeMetadataTags: Artwork successfully embedded in tag")
                } catch (artEx: Exception) {
                    Log.e(TAG, "writeMetadataTags: Failed to embed artwork tag", artEx)
                }
            } else {
                Log.w(TAG, "writeMetadataTags: No artwork bytes downloaded")
            }

            Log.d(TAG, "writeMetadataTags: Committing audio file...")
            audioFile.commit()
            Log.d(TAG, "writeMetadataTags: Successfully committed tags to file.")
        } catch (e: Exception) {
            Log.e(TAG, "writeMetadataTags: Failed to write metadata tags", e)
        }
    }

    private fun downloadArtworkBytes(url: String?): ByteArray? {
        if (url.isNullOrEmpty()) {
            Log.d(TAG, "downloadArtworkBytes: URL is null or empty")
            return null
        }
        return try {
            Log.d(TAG, "downloadArtworkBytes: Downloading from $url")
            val request = Request.Builder().url(url).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    response.body?.bytes()
                } else {
                    Log.w(TAG, "downloadArtworkBytes: Failed, HTTP response code ${response.code}")
                    null
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "downloadArtworkBytes: Error fetching artwork from $url: ${e.message}", e)
            null
        }
    }

    companion object {
        private const val TAG = "SongDownloader"
        private const val CHANNEL_ID = "auvra_downloads"
        private const val NOTIFICATION_ID = 1001
    }
}
