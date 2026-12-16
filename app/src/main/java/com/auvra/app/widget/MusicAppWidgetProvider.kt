package com.auvra.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import coil3.imageLoader
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.toBitmap
import coil3.transform.RoundedCornersTransformation
import com.auvra.app.MainActivity
import com.auvra.app.R
import com.auvra.app.player.MusicService
import com.auvra.app.player.PlaybackState

class MusicAppWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context.applicationContext, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        val views = RemoteViews(context.packageName, R.layout.widget_mini_player)
        views.fitWidth(context, options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH))
        manager.partiallyUpdateAppWidget(id, views)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (val action = intent.action) {
            ACTION_PLAY_PAUSE, ACTION_NEXT -> {
                try {
                    val service = Intent(context, MusicService::class.java).setAction(action)
                    ContextCompat.startForegroundService(context, service)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to send $action to MusicService", e)
                }
            }
        }
    }

    companion object {
        private const val TAG = "MusicAppWidget"
        const val ACTION_PLAY_PAUSE = "com.auvra.app.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.auvra.app.ACTION_NEXT"
        private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

        private var state = PlaybackState()
        private var artwork: Bitmap? = null
        private var artworkRequest: Disposable? = null

        fun updateAllWidgets(context: Context, playbackState: PlaybackState) {
            // Position ticks don't change the mini-player.
            if (state.currentSong == playbackState.currentSong && state.isPlaying == playbackState.isPlaying) return
            if (state.currentSong?.mediumQualityImageUrl != playbackState.currentSong?.mediumQualityImageUrl) {
                artworkRequest?.dispose()
                artworkRequest = null
                artwork = null
            }
            state = playbackState
            renderAll(context)
        }

        private fun renderAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, MusicAppWidgetProvider::class.java)
            render(context, manager, manager.getAppWidgetIds(component))
        }

        private fun render(context: Context, manager: AppWidgetManager, ids: IntArray) {
            if (ids.isEmpty()) return
            for (id in ids) {
                val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                manager.updateAppWidget(id, createRemoteViews(context, state, artwork, width))
            }

            val url = state.currentSong?.mediumQualityImageUrl ?: return
            if (artwork != null || artworkRequest != null) return
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(160)
                .allowHardware(false)
                // Match the 8dp corners of the 40dp cover.
                .transformations(RoundedCornersTransformation(32f))
                .target(
                    onError = { artworkRequest = null },
                    onSuccess = { image ->
                        artworkRequest = null
                        artwork = image.toBitmap()
                        // Playback may have changed while the image was loading.
                        renderAll(context)
                    }
                )
                .build()
            artworkRequest = context.imageLoader.enqueue(request)
        }

        private fun RemoteViews.fitWidth(context: Context, width: Int) {
            // Reserve at least 60dp for the labels. Zero means the host supplied no width.
            val compact = width in 1 until 232
            setViewVisibility(R.id.widget_artwork, if (compact) View.GONE else View.VISIBLE)
            val inset = if (compact) (8 * context.resources.displayMetrics.density).toInt() else 0
            setViewPadding(R.id.widget_text_container, inset, 0, inset, 0)
        }

        internal fun createRemoteViews(context: Context, state: PlaybackState, artwork: Bitmap?, width: Int): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_mini_player)
            views.fitWidth(context, width)
            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            views.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, launch, FLAGS))

            fun control(action: String, requestCode: Int): PendingIntent {
                val intent = Intent(context, MusicAppWidgetProvider::class.java).setAction(action)
                return PendingIntent.getBroadcast(context, requestCode, intent, FLAGS)
            }
            views.setOnClickPendingIntent(R.id.widget_btn_play_pause, control(ACTION_PLAY_PAUSE, 1))
            views.setOnClickPendingIntent(R.id.widget_btn_next, control(ACTION_NEXT, 2))
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            views.setContentDescription(
                R.id.widget_btn_play_pause,
                context.getString(if (state.isPlaying) R.string.widget_pause else R.string.widget_play)
            )

            val song = state.currentSong
            views.setTextViewText(R.id.widget_title, song?.name ?: context.getString(R.string.app_name))
            views.setTextViewText(
                R.id.widget_artist,
                song?.primaryArtistNames?.ifBlank { context.getString(R.string.widget_unknown_artist) }
                    ?: context.getString(R.string.widget_tap_to_play)
            )
            if (artwork != null) {
                views.setImageViewBitmap(R.id.widget_artwork, artwork)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_widget_music_note)
            }
            return views
        }
    }
}
