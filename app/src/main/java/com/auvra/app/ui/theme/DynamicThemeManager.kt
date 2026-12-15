package com.auvra.app.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.ensureActive
import androidx.compose.ui.graphics.toArgb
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class DynamicColorPalette(
    val primaryContainer: Color = GlassPrimaryContainer,
    val mesh: ImageBitmap? = null
)

val DefaultDynamicPalette = DynamicColorPalette()

@Singleton
class DynamicThemeManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicPlayerManager: MusicPlayerManager
) {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val paletteCache = LruCache<String, DynamicColorPalette>(50)
    private var extractionJob: Job? = null

    private val _dynamicPalette = MutableStateFlow(DefaultDynamicPalette)
    val dynamicPalette: StateFlow<DynamicColorPalette> = _dynamicPalette.asStateFlow()

    init {
        scope.launch {
            musicPlayerManager.playbackState
                .map { it.currentSong }
                .distinctUntilChanged { old, new ->
                    old?.id == new?.id && old?.mediumQualityImageUrl == new?.mediumQualityImageUrl
                }
                .collect { song ->
                    updatePaletteForSong(song)
                }
        }
    }

    private fun updatePaletteForSong(song: Song?) {
        if (song == null) {
            extractionJob?.cancel()
            _dynamicPalette.value = DefaultDynamicPalette
            return
        }

        extractionJob?.cancel()
        val cacheKey = song.mediumQualityImageUrl ?: song.id
        val cached = paletteCache.get(cacheKey)
        if (cached != null) {
            _dynamicPalette.value = cached
            return
        }

        extractionJob = scope.launch(Dispatchers.IO) {
            val imageUrl = song.mediumQualityImageUrl
                ?: song.highQualityImageUrl
                ?: song.lowQualityImageUrl

            if (!imageUrl.isNullOrBlank()) {
                try {
                    val request = ImageRequest.Builder(context)
                        .data(imageUrl)
                        .size(128, 128)
                        .allowHardware(false)
                        .build()

                    val result = context.imageLoader.execute(request)
                    if (result is SuccessResult) {
                        val bitmap = result.image.toBitmap()
                        val extracted = ArtworkColorExtractor.extractDynamicPalette(bitmap)
                        ensureActive()
                        paletteCache.put(cacheKey, extracted)
                        _dynamicPalette.value = extracted
                        return@launch
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to extract palette for song ${song.name}: ${e.message}", e)
                }
            }

            // Fallback if extraction failed or image url was blank
            ensureActive()
            _dynamicPalette.value = DefaultDynamicPalette
        }
    }

    companion object {
        private const val TAG = "DynamicThemeManager"
    }
}

object ArtworkColorExtractor {
    val DEFAULT_ACCENT_COLOR = GlassPrimary.toArgb()

    fun extractAccentColor(bitmap: Bitmap): Int {
        return try {
            val palette = Palette.from(bitmap)
                .maximumColorCount(24)
                .clearFilters()
                .generate()

            val primaryInt = palette.vibrantSwatch?.rgb
                ?: palette.lightVibrantSwatch?.rgb
                ?: palette.dominantSwatch?.rgb
                ?: palette.mutedSwatch?.rgb
                ?: DEFAULT_ACCENT_COLOR

            tuneColorForDarkTheme(primaryInt)
        } catch (e: Exception) {
            DEFAULT_ACCENT_COLOR
        }
    }

    fun tuneColorForDarkTheme(colorInt: Int): Int {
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

    fun extractDynamicPalette(bitmap: Bitmap): DynamicColorPalette {
        val accent = extractAccentColor(bitmap)
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(accent, hsl)
        hsl[1] = (hsl[1] * .85f).coerceIn(.4f, 1f)
        hsl[2] = .22f
        return DynamicColorPalette(Color(ColorUtils.HSLToColor(hsl)), artworkMesh(bitmap))
    }
}
