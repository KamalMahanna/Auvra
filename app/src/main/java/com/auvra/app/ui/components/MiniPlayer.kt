package com.auvra.app.ui.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.auvra.app.ui.screens.player.PlayerViewModel
import kotlin.math.abs

@Composable
fun Modifier.trackSwipes(player: PlayerViewModel): Modifier {
    var distance by remember { mutableFloatStateOf(0f) }
    val offset by animateFloatAsState(distance * .46f, spring(.78f, 580f), label = "Track drag")
    return pointerInput(player) {
        detectHorizontalDragGestures(
            onDragCancel = { distance = 0f },
            onDragEnd = {
                if (abs(distance) > 72.dp.toPx()) {
                    if (distance < 0f) player.playNext() else player.playPrevious()
                }
                distance = 0f
            }
        ) { change, dx ->
            change.consume()
            distance += dx
        }
    }.graphicsLayer { translationX = offset }
}

@Composable
fun MiniPlayer(player: PlayerViewModel, open: () -> Unit, modifier: Modifier = Modifier) {
    val current by player.currentSong.collectAsState()
    val song = current ?: return
    Row(
        modifier.fillMaxWidth().clickable(onClick = open).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Crossfade(song, modifier = Modifier.weight(1f).trackSwipes(player), label = "Mini track") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Artwork(it.mediumQualityImageUrl, Modifier.size(40.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(it.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(it.primaryArtistNames, style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        PlayPause(player, 40.dp, 32.dp)
        Spacer(Modifier.width(8.dp))
        Skip(player, false, 40.dp, 32.dp)
    }
}

@Composable
fun PlayPause(player: PlayerViewModel, touch: Dp, glyph: Dp) {
    val playing by player.isPlaying.collectAsState()
    val buffering by player.isBuffering.collectAsState()
    val ink = LocalContentColor.current
    val fraction by animateFloatAsState(if (playing) 1f else 0f, tween(260), label = "Play to pause")
    Box(Modifier.size(touch).clip(CircleShape)
        .semantics { contentDescription = if (playing) "Pause" else "Play" }
        .pressScale(.82f, player::togglePlayPause), contentAlignment = Alignment.Center) {
        if (buffering) {
            CircularProgressIndicator(Modifier.size(glyph * .6f), color = ink, strokeWidth = 2.5.dp)
        } else {
            Canvas(Modifier.size(glyph)) {
                val t = fraction
                val unit = size.width / 24
                // Two halves of a triangle separate into parallel pause bars.
                fun half(left: Float, right: Float, heightLeft: Float, heightRight: Float) {
                    val outline = Path().apply {
                        moveTo(left * unit, (12 - heightLeft) * unit)
                        lineTo(right * unit, (12 - heightRight) * unit)
                        lineTo(right * unit, (12 + heightRight) * unit)
                        lineTo(left * unit, (12 + heightLeft) * unit)
                        close()
                    }
                    drawPath(outline, ink)
                    drawPath(outline, ink, style = Stroke(1.6f * unit, join = StrokeJoin.Round))
                }
                half(6f - .5f*t, 12.7f - 3.4f*t, 7.4f, 3.7f + 3.7f*t)
                half(12.7f + 2f*t, 19.4f - .9f*t, 3.7f + 3.7f*t, 7.4f*t)
            }
        }
    }
}

@Composable
fun Skip(player: PlayerViewModel, previous: Boolean, touch: Dp, glyph: Dp) {
    val ink = LocalContentColor.current
    var clicks by remember { mutableIntStateOf(0) }
    val travel by animateFloatAsState(clicks.toFloat(), tween(310), label = "Skip")
    Box(Modifier.size(touch).clip(CircleShape)
        .semantics { contentDescription = if (previous) "Previous" else "Next" }
        .pressScale(.8f) {
            clicks++
            if (previous) player.playPrevious() else player.playNext()
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(glyph)) {
            val unit = size.width / 24
            val phase = travel % 1f
            val triangle = Path().apply {
                moveTo(-4.3f * unit, -5.5f * unit)
                lineTo(4.3f * unit, 0f)
                lineTo(-4.3f * unit, 5.5f * unit)
                close()
            }
            scale(if (previous) -1f else 1f, 1f) {
                for (index in -1..1) {
                    val weight = when (index) { -1 -> phase; 1 -> 1f - phase; else -> 1f }
                    if (weight <= 0f) continue
                    translate(center.x + (index + phase - .5f) * 9.2f * unit, center.y) {
                        scale(weight, pivot = androidx.compose.ui.geometry.Offset.Zero) {
                            drawPath(triangle, ink)
                            drawPath(triangle, ink, style = Stroke(1.5f * unit, join = StrokeJoin.Round))
                        }
                    }
                }
            }
        }
    }
}
