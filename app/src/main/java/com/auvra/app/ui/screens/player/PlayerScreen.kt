package com.auvra.app.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import com.auvra.app.ui.theme.Shuffle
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
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.Song
import com.auvra.app.ui.components.*
import com.auvra.app.ui.theme.LocalDynamicThemePalette
import com.auvra.app.ui.theme.SystemBarIcons

private enum class Panel { Cover, Lyrics, Queue }

// Let the sheet handle downward drags on the cover and scrollable lists consume their own drags.
private fun Modifier.panelSwipes(panel: Panel, show: (Panel) -> Unit): Modifier =
    pointerInput(panel) {
        val threshold = 48.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            var distance = 0f
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                if (panel != Panel.Cover || overSlop < 0f) {
                    distance = overSlop
                    change.consume()
                }
            } ?: return@awaitEachGesture
            val released = verticalDrag(start.id) { change ->
                distance += change.positionChange().y
                change.consume()
            }
            if (released) {
                when {
                    distance < -threshold -> show(Panel.Queue)
                    distance > threshold -> show(Panel.Cover)
                }
            }
        }
    }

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
            .panelSwipes(panel) { panel = it }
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
                    val credits = @Composable {
                        Credits(player, song, panel, small = !wide && panel != Panel.Cover) {
                            panel = if (panel == Panel.Queue) Panel.Cover else Panel.Queue
                        }
                    }
                    val controls: @Composable ColumnScope.() -> Unit = {
                        AnimatedVisibility(
                            visible = panel == Panel.Cover,
                            enter = expandVertically(tween(360)) + fadeIn(tween(220, 120)),
                            exit = shrinkVertically(tween(320)) + fadeOut(tween(140))
                        ) {
                            PlayerControls(player, song, lyrics, compact) { panel = Panel.Lyrics }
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
                                credits()
                                if (panel != Panel.Cover) {
                                    PanelContent(panel, lyrics, player, Modifier.weight(1f))
                                }
                                controls()
                            }
                        }
                    } else {
                        Column(Modifier.align(Alignment.Center).widthIn(max = 560.dp).fillMaxSize()
                            .padding(bottom = if (compact) 8.dp else 32.dp)) {
                            PlayerTop(player, song, playing, panel, lyrics, topInset, Modifier.weight(1f), credits) {
                                panel = Panel.Cover
                            }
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
    topInset: Dp, modifier: Modifier, credits: @Composable () -> Unit, closePanel: () -> Unit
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
            credits()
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
private fun Credits(
    player: PlayerViewModel, song: Song, panel: Panel, small: Boolean, toggleQueue: () -> Unit
) {
    val titleSize by animateFloatAsState(if (small) 17f else 23f, tween(340), label = "Title")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Crossfade(song, modifier = Modifier.weight(1f).semantics {
            val label = if (panel == Panel.Queue) "Close Playing next" else "Open Playing next"
            customActions = listOf(CustomAccessibilityAction(label) {
                toggleQueue()
                true
            })
        }, label = "Credits") { item ->
            Column(Modifier.fillMaxWidth()) {
                Text(item.name, Modifier.trackMarquee(), maxLines = 1,
                    fontSize = titleSize.sp, lineHeight = (titleSize + 5).sp, fontWeight = FontWeight.SemiBold)
                Text(item.primaryArtistNames, Modifier.trackMarquee(), maxLines = 1,
                    fontSize = if (small) 15.sp else 19.sp, color = Color.White.copy(.72f))
            }
        }
        Spacer(Modifier.width(8.dp))
        if (panel == Panel.Queue) {
            val shuffle by player.isShuffleEnabled.collectAsState()
            ShuffleButton(shuffle, player::toggleShuffle)
        } else {
            DownloadButton(song, player, Color.White)
        }
    }
}

@Composable
private fun PlayerControls(
    player: PlayerViewModel, song: Song, lyrics: Lyrics?, compact: Boolean,
    openLyrics: () -> Unit
) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(if (compact) 4.dp else 14.dp))
        Scrubber(player, song.id, lyrics, openLyrics)
        Spacer(Modifier.height(if (compact) 4.dp else 16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically) {
            val skip = if (compact) 44.dp else 53.dp
            Skip(player, true, 60.dp, skip)
            PlayPause(player, if (compact) 72.dp else 92.dp, if (compact) 58.dp else 74.dp)
            Skip(player, false, 60.dp, skip)
        }
    }
}

@Composable
private fun ShuffleButton(active: Boolean, click: () -> Unit) {
    val fill by animateFloatAsState(if (active) 1f else 0f, tween(180), label = "Shuffle")
    Box(
        Modifier.size(48.dp).toggleable(
            value = active, role = Role.Switch, onValueChange = { click() },
            interactionSource = remember { MutableInteractionSource() }, indication = null
        ),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(36.dp).background(Color.White.copy(fill * .9f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Shuffle, "Shuffle", Modifier.size(24.dp),
                tint = androidx.compose.ui.graphics.lerp(Color.White, Color.Black, fill))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Scrubber(player: PlayerViewModel, id: String, lyrics: Lyrics?, openLyrics: () -> Unit) {
    val playback by player.playbackState.collectAsState()
    val duration = playback.duration.coerceAtLeast(0)
    var drag by remember(id) { mutableStateOf<Float?>(null) }
    val playhead by player.playhead.collectAsStateWithLifecycle()
    val position = drag?.let { (it * duration).toLong() } ?: playhead
    val progress = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val source = remember { MutableInteractionSource() }
    val dragging by source.collectIsDraggedAsState()
    val thickness by animateDpAsState(if (dragging) 11.dp else 6.dp, spring(.8f, 450f), label = "Seek")
    val preview = when {
        lyrics == null -> "Loading lyrics…"
        lyrics.lines.isEmpty() -> ""
        !lyrics.synced -> lyrics.lines.first().text
        else -> lyrics.lines.getOrNull(lyrics.activeIndex(position))?.text?.takeIf { it.isNotBlank() } ?: "♪"
    }
    Box(
        modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp)
            .clickable(
                enabled = lyrics?.lines?.isNotEmpty() == true,
                interactionSource = null, indication = null, onClick = openLyrics
            ),
        contentAlignment = Alignment.BottomStart
    ) {
        // Tuck the line into the slider's upper padding without shrinking its touch target.
        AnimatedContent(
            preview, modifier = Modifier.offset(y = 7.dp),
            transitionSpec = {
                (fadeIn(tween(250)) + slideInVertically { it / 2 }) togetherWith
                    (fadeOut(tween(170)) + slideOutVertically { -it / 2 })
            }, label = "Lyric"
        ) {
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
                when {
                    lyrics == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Loading lyrics…")
                    }
                    lyrics.lines.isEmpty() -> Box(Modifier.fillMaxSize())
                    else -> key(lyrics) { LyricsPanel(player, lyrics) }
                }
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
        LazyColumn(Modifier.fillMaxSize().scrollEdges(list, width = 46.dp), state = list,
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
    val edge = 28.dp
    val inset = with(LocalDensity.current) { edge.roundToPx() }
    LaunchedEffect(index, inset) {
        if (index in songs.indices) list.animateScrollToItem(index, scrollOffset = -inset)
    }
    Column(Modifier.fillMaxSize()) {
        Text("Playing next", Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleLarge)
        LazyColumn(Modifier.fillMaxWidth().scrollEdges(list, width = edge), state = list) {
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
