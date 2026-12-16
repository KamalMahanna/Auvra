package com.auvra.app.ui.screens.player

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.auvra.app.data.model.Lyrics
import com.auvra.app.ui.components.scrollEdges
import kotlinx.coroutines.delay
import kotlin.math.abs

private const val ScrollLeadMs = 350
private val lyricEasing = CubicBezierEasing(.41f, 0f, .12f, .99f)
private val settle = tween<Float>(400, easing = lyricEasing)
private val opacityByDistance = floatArrayOf(1f, .74f, .6f, .48f, .4f, .34f)
private val blurByDistance = floatArrayOf(0f, 1f, 1f, 1.7f, 2.4f)

@Composable
internal fun LyricsPanel(
    lyrics: Lyrics, playback: State<Long>, playing: Boolean,
    livePosition: (() -> Long)? = null, onSeek: (Long) -> Unit
) {
    // Scroll into position ahead of the beat, but light the line only at its timestamp.
    val active by remember(lyrics, playback) { derivedStateOf { lyrics.activeIndex(playback.value) } }
    val target by remember(lyrics, playback, playing) {
        val lead = if (playing) ScrollLeadMs else 0
        derivedStateOf { lyrics.activeIndex(playback.value + lead).coerceAtLeast(0) }
    }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = active.coerceAtLeast(0))
    val dragging by list.interactionSource.collectIsDraggedAsState()
    var browsing by remember { mutableStateOf(false) }
    LaunchedEffect(dragging, list.isScrollInProgress, playing, browsing) {
        if (dragging) {
            browsing = true
        } else if (browsing && playing && !list.isScrollInProgress) {
            val nearby = list.layoutInfo.visibleItemsInfo.any { it.index == active }
            delay(if (nearby) 600 else 5_000)
            browsing = false
        }
    }
    LaunchedEffect(target, browsing) {
        if (!lyrics.synced || browsing) return@LaunchedEffect
        // Visible offsets include wrapped text, so the next line lands at the same inset.
        val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == target }
        if (row == null) {
            list.animateScrollToItem(target)
        } else if (row.offset != 0) {
            list.animateScrollBy(row.offset.toFloat(), tween(ScrollLeadMs, easing = lyricEasing))
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().scrollEdges(list, width = 46.dp), state = list,
            contentPadding = PaddingValues(top = maxHeight * if (lyrics.synced) .25f else .08f,
                bottom = maxHeight * if (lyrics.synced) .65f else .1f)) {
            itemsIndexed(lyrics.lines) { index, line ->
                val time = line.timeMs
                val sweep = index == active && line.spans.isNotEmpty()
                val highlight = if (time == null) Modifier else Modifier.lyricHighlight(index, active, browsing, sweep) {
                    browsing = false
                    onSeek(time)
                }
                val modifier = Modifier.fillMaxWidth().then(highlight).padding(vertical = 9.dp)
                val style = LocalTextStyle.current.copy(fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp)
                if (sweep) {
                    WordSyncedText(line, { playback.value }, if (playing) livePosition else null, style, modifier)
                } else {
                    Text(line.text.ifBlank { "♪" }, modifier, style = style)
                }
            }
        }
    }
}

@Composable
private fun Modifier.lyricHighlight(index: Int, active: Int, browsing: Boolean, sweep: Boolean, onClick: () -> Unit): Modifier {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val current = index == active
    val distance = if (active < 0) 0 else abs(index - active)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        when {
            pressed -> .96f
            current -> 1f
            else -> .98f
        }, if (pressed) tween(120, easing = lyricEasing) else settle, label = "Lyric scale"
    )
    val focus by animateFloatAsState(
        when {
            current -> 1f
            browsing -> .8f
            else -> opacityByDistance[distance.coerceAtMost(opacityByDistance.lastIndex)]
        }, settle, label = "Lyric focus"
    )
    val lit by animateFloatAsState(
        if (index <= active || browsing) 1f else .45f, label = "Lyric highlight"
    )
    val blur by animateFloatAsState(
        if (Build.VERSION.SDK_INT < 31 || browsing) 0f
        else blurByDistance[distance.coerceAtMost(blurByDistance.lastIndex)],
        settle, label = "Lyric blur"
    )
    return this
        .semantics { selected = current }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
        .graphicsLayer {
            alpha = if (sweep) focus else focus * lit
            scaleX = scale
            scaleY = scale
            transformOrigin = TransformOrigin(if (rtl) 1f else 0f, .5f)
            val radius = blur.dp.toPx()
            renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
        }
}
