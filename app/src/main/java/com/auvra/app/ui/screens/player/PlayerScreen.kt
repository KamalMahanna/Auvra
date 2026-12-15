package com.auvra.app.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.first
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.Song
import com.auvra.app.ui.components.*
import com.auvra.app.ui.theme.LocalDynamicThemePalette
import com.auvra.app.ui.theme.SystemBarIcons

private enum class Panel { Cover, Lyrics, Queue }

@Composable
fun PlayerScreen(player: PlayerViewModel, onCollapse: () -> Unit, modifier: Modifier = Modifier) {
    val current by player.currentSong.collectAsState()
    val song = current ?: return
    val playing by player.isPlaying.collectAsState()
    val online by player.isOnline.collectAsState()
    var panel by remember { mutableStateOf(Panel.Cover) }
    val lyrics = key(song, online) {
        produceState<Lyrics?>(null) { value = player.loadLyrics(song) }.value
    }
    val back = { if (panel == Panel.Cover) onCollapse() else panel = Panel.Cover }
    BackHandler(onBack = back)
    SystemBarIcons(lightBackground = false)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(modifier.background(Color.Black)
            .pointerInput(Unit) { detectTapGestures {} }) {
            Backdrop()
            val topInset = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding() + 32.dp
            Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.zIndex(1f).width(96.dp).height(32.dp).clickable(onClickLabel = "Collapse player", onClick = onCollapse),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(38.dp, 5.dp).background(Color.White.copy(.45f), CircleShape))
                }
                BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 30.dp)) {
                    val wide = maxWidth >= 560.dp && maxWidth > maxHeight
                    val compact = maxHeight < 650.dp
                    val controls = @Composable {
                        PlayerControls(player, song, lyrics, panel, compact) { target ->
                            panel = if (target == panel) Panel.Cover else target
                        }
                    }
                    if (wide) {
                        Row(Modifier.fillMaxSize().padding(bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(36.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Cover(player, song, playing, Modifier.fillMaxSize())
                            }
                            Column(Modifier.weight(1f).widthIn(max = 560.dp),
                                verticalArrangement = Arrangement.Center) {
                                Credits(song, false)
                                if (panel != Panel.Cover) {
                                    PanelContent(panel, lyrics, player, Modifier.weight(1f))
                                }
                                controls()
                            }
                        }
                    } else {
                        Column(Modifier.align(Alignment.Center).widthIn(max = 560.dp).fillMaxSize()
                            .padding(bottom = if (compact) 4.dp else 16.dp)) {
                            PlayerTop(player, song, playing, panel, lyrics, topInset, Modifier.weight(1f)) { panel = Panel.Cover }
                            controls()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Backdrop() {
    val colors = LocalDynamicThemePalette.current
    Crossfade(colors, animationSpec = tween(750), label = "Artwork mesh") { palette ->
        Canvas(Modifier.fillMaxSize()) {
            drawRect(palette.primaryContainer)
            palette.mesh?.let {
                drawImage(it, dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.High, alpha = .84f)
            }
            drawRect(Brush.verticalGradient(listOf(Color.Black.copy(.28f), Color.Black.copy(.56f))))
        }
    }
}

@Composable
private fun PlayerTop(
    player: PlayerViewModel, song: Song, playing: Boolean, panel: Panel, lyrics: Lyrics?,
    topInset: Dp, modifier: Modifier, closePanel: () -> Unit
) {
    val progress by animateFloatAsState(if (panel == Panel.Cover) 0f else 1f,
        tween(430, easing = CubicBezierEasing(.32f, 0f, .16f, 1f)), label = "Fold cover")
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cover = minOf(maxWidth, (maxHeight - 94.dp).coerceAtLeast(54.dp))
        val top = ((maxHeight - cover - 76.dp) / 2).coerceAtLeast(0.dp)
        val side = lerp(cover, 54.dp, progress)
        AnimatedVisibility(
            panel != Panel.Cover,
            modifier = Modifier.padding(top = 74.dp),
            enter = fadeIn(tween(250, 160)) + slideInVertically(tween(380)) { it / 6 },
            exit = fadeOut(tween(130))
        ) {
            PanelContent(panel, lyrics, player, Modifier.fillMaxSize())
        }
        val thumbTap = if (panel == Panel.Cover) Modifier else Modifier.clickable(onClick = closePanel)
        if (maxWidth < 560.dp && song.highQualityImageUrl != null) {
            // The banner reaches behind the status bar and folds into the panel thumbnail.
            val bannerHeight = (maxHeight + topInset - 40.dp).coerceAtLeast(54.dp)
            val frame = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset {
                    IntOffset(lerp((-30).dp, 0.dp, progress).roundToPx(), lerp(-topInset, 4.dp, progress).roundToPx())
                }
                .size(lerp(maxWidth + 60.dp, 54.dp, progress), lerp(bannerHeight, 54.dp, progress))
                .then(thumbTap)
            Banner(player, song, progress, frame)
        } else {
            Cover(player, song, playing || panel != Panel.Cover,
                Modifier.offset {
                    IntOffset(lerp((maxWidth - cover) / 2, 0.dp, progress).roundToPx(), lerp(top, 4.dp, progress).roundToPx())
                }
                    .size(side).then(thumbTap))
        }
        Box(Modifier.padding(start = 68.dp * progress)
            .offset { IntOffset(0, lerp((maxHeight - 63.dp).coerceAtLeast(0.dp), 0.dp, progress).roundToPx()) }
            .height(62.dp), contentAlignment = Alignment.CenterStart) {
            Credits(song, panel != Panel.Cover)
        }
    }
}

@Composable
private fun Banner(player: PlayerViewModel, song: Song, folded: Float, modifier: Modifier) {
    val index by player.queueIndex.collectAsState()
    AnimatedContent(song to index, contentKey = { it.first.id },
        modifier = modifier.trackSwipes(player).clip(RoundedCornerShape(8.dp * folded))
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val opacity = 1f - folded
                drawRect(Brush.verticalGradient(listOf(Color.Black.copy(.36f * opacity), Color.Transparent),
                    endY = size.height * .25f))
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(opacity)),
                    startY = size.height * .58f), blendMode = BlendMode.DstOut)
            },
        transitionSpec = {
            val sign = if (targetState.second < initialState.second) -1 else 1
            (slideInHorizontally(tween(400)) { sign * it / 5 } + fadeIn(tween(360))) togetherWith
                (slideOutHorizontally(tween(400)) { -sign * it / 5 } + fadeOut(tween(360)))
        }, label = "Banner"
    ) { (item, _) ->
        AsyncImage(item.highQualityImageUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
private fun Cover(player: PlayerViewModel, song: Song, fullSize: Boolean, modifier: Modifier) {
    val scale by animateFloatAsState(if (fullSize) 1f else .84f, spring(.8f, 215f), label = "Sleeve")
    val shape = RoundedCornerShape(12.dp)
    val index by player.queueIndex.collectAsState()
    Box(modifier.trackSwipes(player), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = song to index, contentKey = { it.first.id },
            modifier = Modifier.aspectRatio(1f).graphicsLayer { scaleX = scale; scaleY = scale }
                .shadow(22.dp, shape).clip(shape),
            transitionSpec = {
                val sign = if (targetState.second < initialState.second) -1 else 1
                (slideInHorizontally(tween(355)) { it * sign } + fadeIn()) togetherWith
                    (slideOutHorizontally(tween(355)) { -it * sign } + fadeOut())
            }, label = "Change cover"
        ) { (item, _) -> Artwork(item.highQualityImageUrl, Modifier.fillMaxSize(), shape) }
    }
}

@Composable
private fun Credits(song: Song, small: Boolean) {
    val titleSize by animateFloatAsState(if (small) 17f else 23f, tween(340), label = "Title")
    Crossfade(song, label = "Credits") { item ->
        Column(Modifier.fillMaxWidth()) {
            Text(item.name, Modifier.basicMarquee(), maxLines = 1,
                fontSize = titleSize.sp, lineHeight = (titleSize + 5).sp, fontWeight = FontWeight.SemiBold)
            Text(item.primaryArtistNames, Modifier.basicMarquee(), maxLines = 1,
                fontSize = if (small) 15.sp else 19.sp, color = Color.White.copy(.72f))
        }
    }
}

@Composable
private fun PlayerControls(
    player: PlayerViewModel, song: Song, lyrics: Lyrics?, panel: Panel, compact: Boolean,
    toggle: (Panel) -> Unit
) {
    val shuffle by player.isShuffleEnabled.collectAsState()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(if (compact) 4.dp else 14.dp))
        Scrubber(player, song.id, lyrics, panel) { toggle(Panel.Lyrics) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            val skip = if (compact) 44.dp else 53.dp
            Skip(player, true, 60.dp, skip)
            PlayPause(player, if (compact) 72.dp else 92.dp, if (compact) 58.dp else 74.dp)
            Skip(player, false, 60.dp, skip)
        }
        Spacer(Modifier.height(if (compact) 4.dp else 18.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Action(Icons.Rounded.Lyrics, "Lyrics", panel == Panel.Lyrics) { toggle(Panel.Lyrics) }
            Row(Modifier.clip(CircleShape).background(Color.White.copy(.14f))
                .border(.7.dp, Color.White.copy(.22f), CircleShape).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                DownloadButton(song, player, Color.White)
                Box(Modifier.size(1.dp, 20.dp).background(Color.White.copy(.32f)))
                Action(Icons.Rounded.Shuffle, "Shuffle", shuffle, player::toggleShuffle)
            }
            Action(Icons.AutoMirrored.Rounded.QueueMusic, "Queue", panel == Panel.Queue) { toggle(Panel.Queue) }
        }
    }
}

@Composable
private fun Action(icon: ImageVector, label: String, active: Boolean, click: () -> Unit) {
    val fill by animateFloatAsState(if (active) 1f else 0f, spring(.8f, 400f), label = label)
    IconToggleButton(checked = active, onCheckedChange = { click() }) {
        Box(Modifier.size(36.dp).background(Color.White.copy(fill * .9f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(27.dp), tint = androidx.compose.ui.graphics.lerp(Color.White, Color.Black, fill))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Scrubber(player: PlayerViewModel, id: String, lyrics: Lyrics?, panel: Panel, openLyrics: () -> Unit) {
    val playback by player.playbackState.collectAsState()
    val duration = playback.duration.coerceAtLeast(0)
    var drag by remember(id) { mutableStateOf<Float?>(null) }
    val playhead by player.playhead.collectAsStateWithLifecycle()
    val position = drag?.let { (it * duration).toLong() } ?: playhead
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val source = remember { MutableInteractionSource() }
    val dragging by source.collectIsDraggedAsState()
    val thickness by animateDpAsState(if (dragging) 11.dp else 6.dp, spring(.8f, 450f), label = "Seek")
    if (panel != Panel.Lyrics) {
        val preview = when {
            lyrics == null -> "Loading lyrics…"
            lyrics.lines.isEmpty() -> "Lyrics unavailable"
            !lyrics.synced -> lyrics.lines.first().text
            else -> lyrics.lines.getOrNull(lyrics.activeIndex(position))?.text?.takeIf { it.isNotBlank() } ?: "♪"
        }
        AnimatedContent(preview, modifier = Modifier.fillMaxWidth().height(32.dp)
            .clickable(enabled = lyrics?.lines?.isNotEmpty() == true, onClick = openLyrics),
            contentAlignment = Alignment.CenterStart,
            transitionSpec = {
                (fadeIn(tween(250)) + slideInVertically { it / 2 }) togetherWith
                    (fadeOut(tween(170)) + slideOutVertically { -it / 2 })
            }, label = "Lyric") {
            Text(it, color = Color.White.copy(.8f), style = MaterialTheme.typography.titleMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Slider(
        value = progress, onValueChange = { drag = it },
        onValueChangeFinished = {
            drag?.let { player.seekTo((it * duration).toLong()) }
            drag = null
        },
        enabled = duration > 0, interactionSource = source,
        modifier = Modifier.fillMaxWidth().height(32.dp),
        thumb = {},
        track = {
            Box(Modifier.fillMaxWidth().height(thickness).clip(CircleShape).background(Color.White.copy(.26f))) {
                Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White.copy(.92f), CircleShape))
            }
        }
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(time(position), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(.7f))
        Text("−" + time(duration - position), style = MaterialTheme.typography.labelMedium, color = Color.White.copy(.7f))
    }
}

private fun time(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

@Composable
private fun PanelContent(panel: Panel, lyrics: Lyrics?, player: PlayerViewModel, modifier: Modifier) {
    Crossfade(panel, modifier, label = "Player content") {
        when (it) {
            Panel.Cover -> Unit
            Panel.Queue -> Queue(player)
            Panel.Lyrics -> {
                if (lyrics == null || lyrics.lines.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(if (lyrics == null) "Loading lyrics…" else "Lyrics unavailable")
                    }
                } else key(lyrics) { LyricsPanel(player, lyrics) }
            }
        }
    }
}

@Composable
private fun LyricsPanel(player: PlayerViewModel, lyrics: Lyrics) {
    val playback = player.playhead.collectAsStateWithLifecycle()
    val active by remember(lyrics) { derivedStateOf { lyrics.activeIndex(playback.value) } }
    val list = rememberLazyListState()
    val dragging by list.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(active, dragging) {
        if (!dragging && lyrics.synced) {
            snapshotFlow { list.isScrollInProgress }.first { !it }
            list.animateScrollToItem(active.coerceAtLeast(0))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(
                    0f to Color.Transparent, .08f to Color.Black, .9f to Color.Black, 1f to Color.Transparent
                ), blendMode = BlendMode.DstIn)
            }, state = list,
            contentPadding = PaddingValues(top = if (lyrics.synced) maxHeight * .25f else maxHeight * .08f,
                bottom = maxHeight * if (lyrics.synced) .65f else .1f)) {
            itemsIndexed(lyrics.lines) { index, line ->
                val emphasis by animateFloatAsState(if (active == index || !lyrics.synced) 1f else .48f,
                    tween(390), label = "Verse focus")
                Text(line.text.ifBlank { "♪" }, Modifier.fillMaxWidth()
                    .clickable(enabled = line.timeMs != null) { line.timeMs?.let(player::seekTo) }
                    .padding(vertical = 9.dp).graphicsLayer {
                        alpha = emphasis
                        scaleX = .93f + emphasis * .07f
                        scaleY = scaleX
                        transformOrigin = TransformOrigin(0f, .5f)
                    }, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp)
            }
        }
    }
}

@Composable
private fun Queue(player: PlayerViewModel) {
    val songs by player.queue.collectAsState()
    val index by player.queueIndex.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(index) { if (index in songs.indices) list.animateScrollToItem(index) }
    Column(Modifier.fillMaxSize()) {
        Text("Playing next", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.fillMaxWidth(), state = list) {
            itemsIndexed(songs, key = { i, song -> "$i-${song.id}" }) { i, song ->
                val dismiss = rememberSwipeToDismissBoxState()
                SwipeToDismissBox(
                    state = dismiss, enableDismissFromEndToStart = false,
                    backgroundContent = {
                        if (dismiss.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                            Box(Modifier.fillMaxHeight().width(52.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Delete, "Remove from queue")
                            }
                        }
                    },
                    onDismiss = { player.removeFromQueue(i) }
                ) {
                    SongListItem(song, player, { player.playQueueIndex(i) },
                        ink = Color.White, muted = Color.White.copy(.7f))
                }
            }
        }
    }
}
