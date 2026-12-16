package com.auvra.app.ui.screens.player

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import com.auvra.app.data.model.LyricLine
import com.auvra.app.data.model.LyricSpan
import com.auvra.app.ui.components.softEdges
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun WordSyncedText(
    line: LyricLine,
    position: () -> Long,
    livePosition: (() -> Long)?,
    style: TextStyle,
    modifier: Modifier = Modifier,
    singleLine: Boolean = false
) {
    // The slider samples every 80 ms. Only this text's draw pass needs the intervening frames.
    val until = remember(line) { line.spans.maxOf { it.endMs } }
    val frame = remember(line, livePosition) { mutableLongStateOf(position()) }
    val sampled by rememberUpdatedState(position)
    val finished by remember(line) { derivedStateOf { sampled() >= until } }
    val running = livePosition != null && !finished
    if (running) {
        LaunchedEffect(line, livePosition) {
            while (true) withFrameNanos { frame.longValue = livePosition() }
        }
    }
    val clock = { if (running) frame.longValue else sampled() }
    var layout by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }
    val strip = if (singleLine) {
        Modifier.previewScroll(line.spans.first().startMs, until, clock) {
            layout?.getParagraphDirection(0) == ResolvedTextDirection.Rtl
        }
    } else Modifier
    Text(
        text = line.text,
        style = style,
        color = Color.White,
        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
        overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
        onTextLayout = { layout = it },
        modifier = modifier.then(strip)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                val result = layout ?: return@drawWithCache onDrawWithContent { drawContent() }
                val words = result.wordBounds(line)
                onDrawWithContent {
                    val now = clock()
                    val singing = if (singleLine) null else words.firstOrNull { now > it.start && now < it.end }
                    if (singing == null) drawContent() else drawLifted(result, singing, now)
                    for (word in words) {
                        for (part in word.parts) maskUnsung(part, now)
                    }
                }
            }
    )
}

@Composable
private fun Modifier.previewScroll(start: Long, end: Long, clock: () -> Long, rtl: () -> Boolean): Modifier {
    var overflow by remember { mutableIntStateOf(0) }
    val rtlLayout = LocalLayoutDirection.current == LayoutDirection.Rtl
    fun offset(): Float {
        if (overflow == 0) return 0f
        val progress = (clock() - start).toFloat() / (end - start).coerceAtLeast(1)
        val t = ((progress - .12f) / .7f).coerceIn(0f, 1f)
        val travel = t * t * (3f - 2f * t)
        return overflow * if (rtl()) 1f - travel else travel
    }
    fun distance(left: Boolean) = if (left) offset().toInt() else overflow - offset().toInt()
    return softEdges(horizontal = true, width = 20.dp, blur = false,
        start = { distance(!rtlLayout) }, end = { distance(rtlLayout) })
        .layout { measurable, constraints ->
            // Bound the offscreen layer for unusually long provider text.
            val child = measurable.measure(constraints.copy(maxWidth = maxOf(constraints.maxWidth, 4096)))
            val width = constraints.constrainWidth(child.width)
            overflow = (child.width - width).coerceAtLeast(0)
            layout(width, child.height) {
                child.placeWithLayer(0, 0) { translationX = -offset() }
            }
        }
}

private data class Piece(val span: LyricSpan, val bounds: Rect, val rtl: Boolean)
private data class Word(val parts: List<Piece>, val bounds: Rect, val start: Long, val end: Long)

// Use the original shaped paragraph for both passes. Rebuilding it as separate Texts would
// change kerning, script joining and wrapping. Cache geometry until the layout changes.
private fun TextLayoutResult.wordBounds(line: LyricLine): List<Word> = buildList {
    for (row in 0 until lineCount) {
        val first = getLineStart(row)
        val last = getLineEnd(row, visibleEnd = true)
        val parts = mutableListOf<Piece>()
        fun finishWord() {
            if (parts.isEmpty()) return
            val bounds = Rect(parts.minOf { it.bounds.left }, getLineTop(row),
                parts.maxOf { it.bounds.right }, getLineBottom(row))
            add(Word(parts.toList(), bounds, parts.first().span.startMs, parts.last().span.endMs))
            parts.clear()
        }
        for (span in line.spans) {
            val from = maxOf(first, span.start)
            val to = minOf(last, span.end)
            if (from >= to) continue
            if (parts.lastOrNull()?.span?.end != from) finishWord()
            // A long word may wrap. Give each visible piece its share of the original time.
            fun timeAt(offset: Int) = span.startMs +
                (span.endMs - span.startMs) * (offset - span.start) / (span.end - span.start)
            val segment = span.copy(start = from, end = to, startMs = timeAt(from), endMs = timeAt(to))
            val start = getBoundingBox(from)
            val end = getBoundingBox(to - 1)
            val rect = Rect(minOf(start.left, end.left), getLineTop(row),
                maxOf(start.right, end.right), getLineBottom(row))
            parts += Piece(segment, rect, getBidiRunDirection(from) == ResolvedTextDirection.Rtl)
        }
        finishWord()
    }
}

private fun ContentDrawScope.drawLifted(layout: TextLayoutResult, word: Word, now: Long) {
    val duration = word.end - word.start
    val strength = sin(PI * (now - word.start) / duration).toFloat()
    val lift = 2.dp.toPx() * strength
    val rect = word.bounds
    clipRect(rect.left, rect.top, rect.right, rect.bottom, ClipOp.Difference) { this@drawLifted.drawContent() }
    // A held note blooms gently. Short syllables share the word's lift without flashing.
    val glow = ((duration - 450) / 600f).coerceIn(0f, 1f) * strength
    clipRect(rect.left, rect.top - lift, rect.right, rect.bottom) {
        translate(top = -lift) {
            if (glow > 0) {
                drawText(layout, color = Color.White,
                    shadow = Shadow(Color.White.copy(alpha = .62f * glow), blurRadius = 7.dp.toPx()))
            } else this@drawLifted.drawContent()
        }
    }
}

private fun DrawScope.maskUnsung(piece: Piece, now: Long) {
    val progress = piece.span.progress(now)
    val rect = piece.bounds
    if (progress >= 1f || rect.width <= 0f) return
    val dim = Color.White.copy(alpha = .45f)
    if (progress <= 0f) {
        drawRect(dim, rect.topLeft, rect.size, blendMode = BlendMode.DstIn)
        return
    }
    val distance = rect.width * progress
    val edge = if (piece.rtl) rect.right - distance else rect.left + distance
    val feather = minOf(30.dp.toPx(), distance)
    val brush = if (piece.rtl) {
        Brush.horizontalGradient(listOf(dim, Color.White), edge - feather, edge)
    } else {
        Brush.horizontalGradient(listOf(Color.White, dim), edge, edge + feather)
    }
    drawRect(brush, rect.topLeft, rect.size, blendMode = BlendMode.DstIn)
}
