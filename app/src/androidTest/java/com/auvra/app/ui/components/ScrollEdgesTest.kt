package com.auvra.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@SdkSuppress(minSdkVersion = 31)
class ScrollEdgesTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun fractionalBlurBandDoesNotBrightenTheTopEdge() {
        compose.setContent {
            with(LocalDensity.current) {
                // Force a partial pixel in the half-resolution layer on any density.
                Box(
                    Modifier.size(100f.toDp(), 280f.toDp())
                        .testTag("edges")
                        .background(Color.Black)
                        .softEdges(
                            horizontal = false, width = 92.5f.toDp(), blur = true,
                            start = { Int.MAX_VALUE }, end = { Int.MAX_VALUE }
                        )
                        .background(Color.White.copy(alpha = 0.7f))
                )
            }
        }
        val pixels = compose.onNodeWithTag("edges").captureToImage().toPixelMap()
        val x = pixels.width / 2
        val center = pixels[x, pixels.height / 2].red
        assertTrue(pixels[x, 0].red < center / 4)
        assertTrue(pixels[x, 46].red in center * 0.4f..center * 0.6f)
        for (y in 0 until pixels.height / 2) {
            assertTrue("Bright seam at row $y", pixels[x, y].red <= center + 0.025f)
        }
    }
}
