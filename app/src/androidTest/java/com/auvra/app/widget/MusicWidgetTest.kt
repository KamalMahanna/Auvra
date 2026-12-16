package com.auvra.app.widget

import android.graphics.Bitmap
import android.graphics.Color
import android.util.TypedValue
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import androidx.test.platform.app.InstrumentationRegistry
import com.auvra.app.R
import com.auvra.app.data.model.Song
import com.auvra.app.player.PlaybackState
import com.auvra.app.ui.theme.Typography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicWidgetTest {
    @Test
    fun widgetKeepsMiniPlayerTypeAndNeutralColorsAcrossUpdates() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        fun sp(size: Float) = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, size, context.resources.displayMetrics
        )
        instrumentation.runOnMainSync {
            val idle = MusicAppWidgetProvider.createRemoteViews(context, PlaybackState(), null, 200)
            val root = idle.apply(context, FrameLayout(context))
            val title = root.findViewById<TextView>(R.id.widget_title)
            val artist = root.findViewById<TextView>(R.id.widget_artist)
            val control = root.findViewById<ImageButton>(R.id.widget_btn_play_pause)
            val cover = root.findViewById<View>(R.id.widget_artwork)
            assertEquals(View.GONE, cover.visibility)
            assertEquals(context.getString(R.string.widget_play), control.contentDescription)

            val art = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            val state = PlaybackState(currentSong = Song("1", "Track"), isPlaying = true)
            MusicAppWidgetProvider.createRemoteViews(context, state, art, 320).reapply(context, root)
            assertEquals(View.VISIBLE, cover.visibility)
            assertEquals("Track", title.text.toString())
            assertEquals(context.getString(R.string.widget_pause), control.contentDescription)
            assertTrue(control.hasOnClickListeners())
            assertTrue(root.findViewById<View>(R.id.widget_btn_next).hasOnClickListeners())
            assertEquals(sp(Typography.titleMedium.fontSize.value), title.textSize, 1f)
            assertEquals(sp(Typography.bodyMedium.fontSize.value), artist.textSize, 1f)
            assertEquals(context.getColor(R.color.widget_text), title.currentTextColor)
            assertEquals(context.getColor(R.color.widget_text_secondary), artist.currentTextColor)
        }
    }
}
