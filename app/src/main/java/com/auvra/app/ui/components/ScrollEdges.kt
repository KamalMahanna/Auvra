package com.auvra.app.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Keep the first and last items sharp when they are fully in view. */
@Composable
fun Modifier.scrollEdges(state: ScrollableState, horizontal: Boolean = false, width: Dp = 28.dp): Modifier {
    val rtl = horizontal && LocalLayoutDirection.current == LayoutDirection.Rtl
    val start = if (rtl) state.canScrollForward else state.canScrollBackward
    val end = if (rtl) state.canScrollBackward else state.canScrollForward
    if (!start && !end) return this

    val px = with(LocalDensity.current) { width.toPx() }
    if (Build.VERSION.SDK_INT >= 33) return blurredEdges(horizontal, px, start, end)

    // Older Android versions can still feather the same edges with an alpha mask.
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val length = if (horizontal) size.width else size.height
        val fraction = (px / length.coerceAtLeast(1f)).coerceAtMost(.5f)
        val stops = arrayOf(
            0f to if (start) Color.Transparent else Color.Black,
            fraction to Color.Black, 1f - fraction to Color.Black,
            1f to if (end) Color.Transparent else Color.Black
        )
        val mask = if (horizontal) Brush.horizontalGradient(*stops) else Brush.verticalGradient(*stops)
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }
}

@RequiresApi(33)
@Composable
private fun Modifier.blurredEdges(horizontal: Boolean, width: Float, start: Boolean, end: Boolean): Modifier {
    var length by remember { mutableIntStateOf(0) }
    val shader = remember { RuntimeShader(EDGE_SHADER) }
    val effect = remember(length, horizontal, width, start, end) {
        val band = minOf(width, length / 2f)
        shader.setFloatUniform("axis", if (horizontal) 1f else 0f, if (horizontal) 0f else 1f)
        shader.setFloatUniform("limits", if (start) 0f else -band, if (end) length.toFloat() else length + band)
        shader.setFloatUniform("band", band.coerceAtLeast(1f))
        android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
    }
    return onSizeChanged { length = if (horizontal) it.width else it.height }
        .graphicsLayer { renderEffect = effect.takeIf { length > 0 } }
}

// Only sample the surrounding pixels inside the edge bands. Increase the radius
// as the content approaches the clip and fade its premultiplied color to zero.
private const val EDGE_SHADER = """
    uniform shader content;
    uniform float2 axis;
    uniform float2 limits;
    uniform float band;

    half4 main(float2 p) {
        float pos = dot(p, axis);
        float d = min(pos - limits.x, limits.y - pos);
        half4 center = content.eval(p);
        if (d >= band) return center;
        float visibility = smoothstep(0.0, band, d);
        float r = band * 0.13 * (1.0 - visibility);
        float2 x = float2(r, 0.0);
        float2 y = float2(0.0, r);
        half4 blur = center * 4.0;
        blur += (content.eval(p+x) + content.eval(p-x) + content.eval(p+y) + content.eval(p-y)) * 2.0;
        blur += content.eval(p+x+y) + content.eval(p-x-y) + content.eval(p+x-y) + content.eval(p-x+y);
        return blur * (visibility / 16.0);
    }
"""

/** Pause at both ends so the first and last words are readable before reversing. */
@Composable
fun Modifier.trackMarquee(): Modifier {
    val scroll = rememberScrollState()
    val speed = with(LocalDensity.current) { 32.dp.toPx() }
    val distance = scroll.maxValue
    LaunchedEffect(distance, speed) {
        if (distance <= 0 || distance == Int.MAX_VALUE) return@LaunchedEffect
        scroll.scrollTo(0)
        val motion = tween<Float>((1000f * distance / speed).toInt().coerceAtLeast(1), easing = LinearEasing)
        while (true) {
            delay(1400)
            scroll.animateScrollTo(distance, motion)
            delay(1400)
            scroll.animateScrollTo(0, motion)
        }
    }
    return scrollEdges(scroll, horizontal = true, width = 16.dp).horizontalScroll(scroll, enabled = false)
}
