package com.auvra.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.auvra.app.data.model.Song
import com.auvra.app.player.MusicPlayerManager
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class DynamicColorPalette(
    val primaryContainer: Color = Color(0xFF312E81),
    val mesh: ImageBitmap? = null
)

val DefaultDynamicPalette = DynamicColorPalette()

@Singleton
class DynamicThemeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    musicPlayerManager: MusicPlayerManager
) {
    private val paletteCache = LruCache<String, DynamicColorPalette>(50)
    private val _dynamicPalette = MutableStateFlow(DefaultDynamicPalette)
    val dynamicPalette: StateFlow<DynamicColorPalette> = _dynamicPalette.asStateFlow()

    init {
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            musicPlayerManager.playbackState
                .map { it.currentSong }
                .distinctUntilChanged { old, new ->
                    old?.id == new?.id && old?.mediumQualityImageUrl == new?.mediumQualityImageUrl
                }
                .collectLatest { song ->
                    val palette = song?.let { paletteFor(it) }
                    currentCoroutineContext().ensureActive()
                    _dynamicPalette.value = palette ?: DefaultDynamicPalette
                }
        }
    }

    private suspend fun paletteFor(song: Song): DynamicColorPalette? {
        val url = song.mediumQualityImageUrl?.takeIf { it.isNotBlank() } ?: return null
        paletteCache.get(url)?.let { return it }
        return try {
            val request = ImageRequest.Builder(context)
                .data(url)
                .size(128)
                .allowHardware(false)
                .build()
            val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
            extractDynamicPalette(result.image.toBitmap()).also { paletteCache.put(url, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("DynamicThemeManager", "Failed to extract palette for ${song.name}", e)
            null
        }
    }
}

private val defaultAccent = 0xFF818CF8.toInt()

private fun extractAccentColor(bitmap: Bitmap): Int {
    return try {
        val palette = Palette.from(bitmap)
            .maximumColorCount(24)
            .clearFilters()
            .generate()

        val primaryInt = palette.vibrantSwatch?.rgb
            ?: palette.lightVibrantSwatch?.rgb
            ?: palette.dominantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: defaultAccent

        tuneColorForDarkTheme(primaryInt)
    } catch (e: Exception) {
        defaultAccent
    }
}

private fun tuneColorForDarkTheme(colorInt: Int): Int {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(colorInt, hsl)

    // Boost saturation slightly if it's too washed out
    if (hsl[1] < 0.40f && hsl[1] > 0.05f) {
        hsl[1] = 0.55f
    }

    // Clamp lightness in the ideal range for dark mode UI
    hsl[2] = hsl[2].coerceIn(0.55f, 0.78f)

    return ColorUtils.HSLToColor(hsl)
}

// Average small areas of the cover once, then let the GPU interpolate between them.
private fun artworkMesh(bitmap: Bitmap): ImageBitmap {
    val thumbnail = bitmap.scale(48, 48)
    val pixels = IntArray(48 * 48)
    thumbnail.getPixels(pixels, 0, 48, 0, 0, 48, 48)
    val cells = IntArray(36) { cell ->
        val x = (cell % 6) * 8
        val y = (5 - cell / 6) * 8
        var red = 0
        var green = 0
        var blue = 0
        for (row in y until y + 8) for (column in x until x + 8) {
            val pixel = pixels[row * 48 + column]
            red += pixel shr 16 and 255
            green += pixel shr 8 and 255
            blue += pixel and 255
        }
        android.graphics.Color.rgb(red / 64, green / 64, blue / 64)
    }
    return Bitmap.createBitmap(cells, 6, 6, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private fun extractDynamicPalette(bitmap: Bitmap): DynamicColorPalette {
    val accent = extractAccentColor(bitmap)
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(accent, hsl)
    hsl[1] = (hsl[1] * .85f).coerceIn(.4f, 1f)
    hsl[2] = .22f
    return DynamicColorPalette(Color(ColorUtils.HSLToColor(hsl)), artworkMesh(bitmap))
}
