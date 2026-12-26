package com.auvra.app.ui.components

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.roundToInt

// Use the actual distance to each boundary. Estimated list lengths can jump as
// variable-height rows enter the viewport, especially in the lyrics panel.
private fun ScrollableState.distanceToStart(): Int {
    if (!canScrollBackward) return 0
    return when (this) {
        is ScrollState -> value
        is LazyListState -> if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset else Int.MAX_VALUE
        is LazyGridState -> if (firstVisibleItemIndex == 0) firstVisibleItemScrollOffset else Int.MAX_VALUE
        else -> Int.MAX_VALUE
    }
}

private fun ScrollableState.distanceToEnd(): Int {
    if (!canScrollForward) return 0
    return when (this) {
        is ScrollState -> maxValue - value
        is LazyListState -> with(layoutInfo) {
            val last = visibleItemsInfo.lastOrNull() ?: return 0
            if (last.index < totalItemsCount - 1) Int.MAX_VALUE
            else last.offset + last.size + afterContentPadding - viewportEndOffset
        }
        is LazyGridState -> with(layoutInfo) {
            val last = visibleItemsInfo.lastOrNull() ?: return 0
            if (last.index < totalItemsCount - 1) Int.MAX_VALUE
            else visibleItemsInfo.maxOf { it.offset.y + it.size.height } + afterContentPadding - viewportEndOffset
        }
        else -> Int.MAX_VALUE
    }
}

fun Modifier.scrollEdges(state: ScrollableState, horizontal: Boolean = false, width: Dp = 28.dp, blur: Boolean = true): Modifier =
    softEdges(horizontal, width, blur = blur, start = state::distanceToStart, end = state::distanceToEnd)

private fun smootherStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * x * (10f + x * (6f * x - 15f))
}

internal fun Modifier.softEdges(
    horizontal: Boolean,
    width: Dp,
    blur: Boolean,
    start: () -> Int,
    end: () -> Int
): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val length = if (horizontal) size.width else size.height
        val band = minOf(width.toPx(), length / 2f)
        if (band <= 0f) return@drawWithCache onDrawWithContent { drawContent() }
        val rtl = horizontal && layoutDirection == LayoutDirection.Rtl
        val stops = Array(17) { i ->
            val t = i / 16f
            t to Color.Black.copy(alpha = 1f - smootherStep(t))
        }
        fun gradient(from: Float, to: Float) = if (horizontal) {
            Brush.horizontalGradient(*stops, startX = from, endX = to)
        } else {
            Brush.verticalGradient(*stops, startY = from, endY = to)
        }
        val leading = gradient(0f, band)
        val trailing = gradient(length, length - band)
        val strip = if (horizontal) Size(band, size.height) else Size(size.width, band)
        val farEdge = Offset(size.width - strip.width, size.height - strip.height)

        // Record once and blur only half-resolution strips. Text uses just the
        // eased mask so moving glyphs stay sharp and the background shows through.
        val source = if (blur && Build.VERSION.SDK_INT >= 31) obtainGraphicsLayer() else null
        val radius = 4.dp.toPx()
        val strips = source?.let {
            List(2) {
                obtainGraphicsLayer().apply {
                    renderEffect = BlurEffect(radius / 2, radius / 2, TileMode.Clamp)
                    // Add back the fraction erased from the sharp layer.
                    blendMode = BlendMode.Plus
                }
            }
        }
        val stripSize = IntSize(ceil(strip.width / 2).toInt(), ceil(strip.height / 2).toInt())
        // Cover the entire rounded-up layer so Clamp can't repeat an unmasked edge pixel.
        val maskSize = Size(stripSize.width * 2f, stripSize.height * 2f)
        onDrawWithContent {
            val left = ((if (rtl) end() else start()) / band).coerceIn(0f, 1f)
            val right = ((if (rtl) start() else end()) / band).coerceIn(0f, 1f)
            if (left == 0f && right == 0f) {
                drawContent()
                return@onDrawWithContent
            }
            if (source != null) {
                source.record { this@onDrawWithContent.drawContent() }
                drawLayer(source)
            } else {
                drawContent()
            }
            fun drawEdge(index: Int, origin: Offset, mask: Brush, fraction: Float) {
                if (fraction == 0f) return
                if (source != null && strips != null) {
                    val strength = smootherStep(fraction)
                    val layer = strips[index]
                    layer.record(size = stripSize) {
                        scale(.5f, .5f, Offset.Zero) {
                            translate(-origin.x, -origin.y) {
                                drawLayer(source)
                                drawRect(mask, origin, maskSize, blendMode = BlendMode.DstIn)
                            }
                        }
                    }
                    drawRect(mask, origin, strip, alpha = strength, blendMode = BlendMode.DstOut)
                    layer.alpha = strength
                    translate(origin.x, origin.y) {
                        scale(2f, 2f, Offset.Zero) { drawLayer(layer) }
                    }
                }
                // Lists always vanish at the clip. Grow the width as the first row
                // scrolls away. Marquees keep a fixed width and ease in opacity.
                if (blur) {
                    val pivot = if (index == 0) Offset.Zero else Offset(size.width, size.height)
                    val scaleX = if (horizontal) fraction else 1f
                    val scaleY = if (horizontal) 1f else fraction
                    scale(scaleX, scaleY, pivot) {
                        drawRect(mask, origin, strip, blendMode = BlendMode.DstOut)
                    }
                } else {
                    drawRect(mask, origin, strip, alpha = fraction, blendMode = BlendMode.DstOut)
                }
            }
            drawEdge(0, Offset.Zero, leading, left)
            drawEdge(1, farEdge, trailing, right)
        }
    }

/** Scroll one full copy past the viewport, then rest with the first word visible. */
@Composable
fun Modifier.trackMarquee(): Modifier {
    var viewport by remember { mutableIntStateOf(0) }
    var textWidth by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val gap = with(density) { 48.dp.toPx() }
    val speed = with(density) { 26.dp.toPx() }
    val travel = if (viewport > 0 && textWidth > viewport) textWidth + gap else 0f
    val offset = remember(travel) { Animatable(0f) }
    LaunchedEffect(travel, speed) {
        if (travel <= 0f) return@LaunchedEffect
        val motion = tween<Float>((1000f * travel / speed).roundToInt(), easing = LinearEasing)
        delay(1400)
        while (true) {
            offset.animateTo(travel, motion)
            offset.snapTo(0f)
            delay(5000)
        }
    }
    val window = onSizeChanged { viewport = it.width }.clipToBounds()
    val moving = if (travel > 0f) window.softEdges(
        horizontal = true, width = 36.dp, blur = false,
        start = { minOf(offset.value, travel - offset.value).roundToInt() },
        end = { Int.MAX_VALUE }
    ).drawWithContent {
        val direction = if (layoutDirection == LayoutDirection.Ltr) 1f else -1f
        val moved = offset.value
        translate(left = -direction * moved) { this@drawWithContent.drawContent() }
        if (travel - moved < size.width) {
            translate(left = direction * (travel - moved)) { this@drawWithContent.drawContent() }
        }
    } else window
    return moving.wrapContentWidth(Alignment.Start, unbounded = true).onSizeChanged { textWidth = it.width }
}
