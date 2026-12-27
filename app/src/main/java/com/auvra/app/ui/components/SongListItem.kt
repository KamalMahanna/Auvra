package com.auvra.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.auvra.app.data.model.Song
import com.auvra.app.download.DownloadState
import com.auvra.app.ui.screens.player.PlayerViewModel
import com.auvra.app.ui.theme.ArrowCircleDown
import com.auvra.app.ui.theme.MusicNote

@Composable
fun Modifier.pressScale(scale: Float = 0.96f, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val factor by animateFloatAsState(if (pressed) scale else 1f, spring(0.7f, 500f), label = "Press")
    return graphicsLayer { scaleX = factor; scaleY = factor }
        .clickable(source, indication = null, onClick = onClick)
}

@Composable
fun Artwork(url: String?, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(8.dp)) {
    Box(
        modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(0.5.dp, MaterialTheme.colorScheme.onSurface.copy(0.1f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.MusicNote, null, Modifier.fillMaxSize(.42f), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        AsyncImage(url, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun PlayingBars(playing: Boolean) {
    Row(
        Modifier.fillMaxSize().background(Color.Black.copy(.45f)),
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val pulse = rememberInfiniteTransition(label = "Playing")
        repeat(3) { i ->
            val height = if (playing) {
                val beat by pulse.animateFloat(4f, 19f,
                    infiniteRepeatable(tween(250 + i * 89), RepeatMode.Reverse), label = "Level")
                beat
            } else 5f
            Box(Modifier.size(3.dp, height.dp).background(Color.White, CircleShape))
        }
    }
}

@Composable
fun DownloadButton(song: Song, player: PlayerViewModel, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    val states by player.downloadStates.collectAsState()
    val downloads by player.downloadedSongs.collectAsState()
    val state = states[song.id]
    Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
        if (state?.isDownloading == true) {
            val progress = (state as? DownloadState.Transferring)?.progress
            if (progress == null) {
                CircularProgressIndicator(Modifier.size(21.dp), color = tint, strokeWidth = 2.dp)
            } else {
                CircularProgressIndicator({ progress }, Modifier.size(21.dp), color = tint, strokeWidth = 2.dp)
            }
        } else {
            val downloaded = remember(song, downloads) {
                song.url.startsWith("/") || song.url.startsWith("file:") || player.isSongDownloaded(song)
            }
            IconButton(
                enabled = !downloaded && song.highQualityDownloadUrl != null,
                onClick = { player.downloadSong(song) }
            ) {
                Icon(
                    when {
                        downloaded -> Icons.Rounded.CheckCircle
                        state is DownloadState.Failed -> Icons.Rounded.Refresh
                        else -> Icons.Rounded.ArrowCircleDown
                    },
                    when {
                        downloaded -> "Downloaded"
                        state is DownloadState.Failed -> "Download failed, retry"
                        else -> "Download"
                    }, Modifier.size(23.dp), tint = tint
                )
            }
        }
    }
}

@Composable
fun SongListItem(
    song: Song,
    player: PlayerViewModel,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    ink: Color = MaterialTheme.colorScheme.onSurface,
    muted: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailingContent: @Composable () -> Unit = { DownloadButton(song, player, muted) }
) {
    val current by player.currentSongId.collectAsState()
    Column(modifier.fillMaxWidth().pressScale(.985f, onClick)) {
        Row(
            Modifier.padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp))) {
                Artwork(song.mediumQualityImageUrl, Modifier.fillMaxSize())
                if (current == song.id) {
                    val playing by player.isPlaying.collectAsState()
                    PlayingBars(playing)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(song.name, color = ink, style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.primaryArtistNames, color = muted, style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            trailingContent()
        }
        HorizontalDivider(Modifier.padding(start = 82.dp, end = 16.dp), thickness = .5.dp, color = ink.copy(.12f))
    }
}
