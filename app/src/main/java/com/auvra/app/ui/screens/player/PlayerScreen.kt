package com.auvra.app.ui.screens.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.auvra.app.data.model.LyricLine
import com.auvra.app.data.model.Lyrics
import com.auvra.app.data.model.Song
import com.auvra.app.ui.components.*
import com.auvra.app.ui.theme.LocalDynamicThemePalette
import com.auvra.app.ui.theme.Shuffle
import com.auvra.app.ui.theme.SystemBarIcons

private enum class Panel { Cover, Lyrics, Queue }
private val playerGutter = 30.dp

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
    val show: (Panel) -> Unit = { panel = it }
    val lyrics = key(song, online) {
        produceState<Lyrics?>(null) { value = player.loadLyrics(song) { value = it } }.value
    }
    BackHandler { if (panel == Panel.Cover) onCollapse() else show(Panel.Cover) }
    SystemBarIcons(lightBackground = false, hideStatusBar = true)
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(modifier.background(Color.Black)
            .panelSwipes(panel, show)
            .pointerInput(Unit) { detectTapGestures {} }) {
            Backdrop()
            val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
            PlayerBody(player, song, playing, panel, lyrics, safeTop + 32.dp, show)
        }
    }
}

@Composable
private fun PlayerBody(
    player: PlayerViewModel, song: Song, playing: Boolean, panel: Panel, lyrics: Lyrics?,
    topInset: Dp, show: (Panel) -> Unit
) {
    val safeEdges = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(safeEdges)) {
        // Keep the banner inside the fade layer, including the area above the player controls.
        val contentInset = Modifier.padding(horizontal = playerGutter).padding(top = topInset)
        val contentHeight = maxHeight - topInset
        val contentWidth = maxWidth - playerGutter * 2
        val wide = contentWidth >= 560.dp && contentWidth > contentHeight
        val compact = contentHeight < 650.dp
        val controls: @Composable ColumnScope.(Panel) -> Unit = { page ->
            AnimatedVisibility(
                visible = page == Panel.Cover,
                enter = expandVertically(tween(360)) + fadeIn(tween(220, 120)),
                exit = shrinkVertically(tween(320)) + fadeOut(tween(140))
            ) {
                PlayerControls(player, song, lyrics, compact) { show(Panel.Lyrics) }
            }
        }
        val pages = @Composable { modifier: Modifier ->
            AnimatedContent(
                targetState = panel,
                modifier = modifier,
                contentAlignment = Alignment.TopCenter,
                contentKey = { it == Panel.Queue },
                transitionSpec = {
                    val direction = if (targetState == Panel.Queue) 1 else -1
                    val enter = slideInVertically(tween(380)) { direction * it / 3 } +
                        fadeIn(tween(250, 70))
                    val exit = slideOutVertically(tween(290)) { -direction * it / 4 } +
                        fadeOut(tween(180))
                    val transition = enter togetherWith exit
                    if (wide) transition else transition.using(null)
                },
                label = "Playing next"
            ) { page ->
                val credits = @Composable {
                    Credits(player, song, small = !wide && page != Panel.Cover) { show(Panel.Queue) }
                }
                if (page == Panel.Queue) {
                    Queue(player, panel == Panel.Queue, sidePanel = wide,
                        modifier = if (wide) Modifier else contentInset) { show(Panel.Cover) }
                } else if (wide) {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                        credits()
                        if (page == Panel.Lyrics) {
                            LyricsContent(lyrics, player, playing, Modifier.weight(1f))
                        }
                        controls(page)
                    }
                } else {
                    Column(contentInset.widthIn(max = 560.dp).fillMaxSize()
                        .padding(bottom = if (compact) 8.dp else 32.dp)) {
                        PlayerTop(player, song, playing, page, lyrics, topInset, Modifier.weight(1f), credits) {
                            show(Panel.Cover)
                        }
                        controls(page)
                    }
                }
            }
        }
        if (wide) {
            Row(contentInset.fillMaxSize().padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(36.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Cover(player, song, playing, Modifier.weight(1f).fillMaxHeight())
                pages(Modifier.weight(1f).widthIn(max = 560.dp).fillMaxHeight())
            }
        } else {
            pages(Modifier.fillMaxSize())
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
        AnimatedVisibility(
            panel != Panel.Cover,
            modifier = Modifier.padding(top = 74.dp),
            enter = fadeIn(tween(250, 160)) + slideInVertically(tween(380)) { it / 6 },
            exit = fadeOut(tween(130))
        ) {
            LyricsContent(lyrics, player, playing, Modifier.fillMaxSize())
        }
        val thumbTap = if (panel == Panel.Cover) Modifier else Modifier.clickable(onClick = closePanel)
        if (maxWidth < 560.dp && song.highQualityImageUrl != null) {
            // The banner reaches behind the status bar and folds into the panel thumbnail.
            val bannerHeight = (maxHeight + topInset - 40.dp).coerceAtLeast(54.dp)
            val frame = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                .offset {
                    IntOffset(lerp(-playerGutter, 0.dp, progress).roundToPx(), lerp(-topInset, 4.dp, progress).roundToPx())
                }
                .size(lerp(maxWidth + playerGutter * 2, 54.dp, progress), lerp(bannerHeight, 54.dp, progress))
                .then(thumbTap)
            Banner(player, song, progress, frame)
        } else {
            val cover = minOf(maxWidth, (maxHeight - 94.dp).coerceAtLeast(54.dp))
            val top = ((maxHeight - cover - 76.dp) / 2).coerceAtLeast(0.dp)
            val side = lerp(cover, 54.dp, progress)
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
    player: PlayerViewModel, song: Song, small: Boolean, openQueue: () -> Unit
) {
    val titleSize by animateFloatAsState(if (small) 17f else 23f, tween(340), label = "Title")
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Crossfade(song, modifier = Modifier.weight(1f).semantics {
            customActions = listOf(CustomAccessibilityAction("Open Playing next") {
                openQueue()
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
        DownloadButton(song, player, Color.White)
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
        lyrics == null -> LyricLine(null, "Loading lyrics…")
        lyrics.lines.isEmpty() -> LyricLine(null, "")
        !lyrics.synced -> lyrics.lines.first()
        else -> lyrics.lines.getOrNull(lyrics.activeIndex(position))?.takeIf { it.text.isNotBlank() }
            ?: LyricLine(null, "♪")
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
            if (it.spans.isEmpty()) {
                Text(it.text, color = Color.White.copy(.8f), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                val live = playback.isPlaying && !playback.isBuffering && drag == null
                WordSyncedText(it, { position }, if (live) player::lyricPositionMs else null,
                    MaterialTheme.typography.titleMedium, singleLine = true)
            }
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
private fun LyricsContent(
    lyrics: Lyrics?, player: PlayerViewModel, playing: Boolean, modifier: Modifier
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        when {
            lyrics == null -> Text("Loading lyrics…")
            lyrics.lines.isNotEmpty() -> key(lyrics) {
                LyricsPanel(
                    lyrics = lyrics,
                    playback = player.playhead.collectAsStateWithLifecycle(),
                    playing = playing,
                    livePosition = player::lyricPositionMs,
                    onSeek = player::seekTo
                )
            }
        }
    }
}

@Composable
private fun Queue(
    player: PlayerViewModel, visible: Boolean,
    sidePanel: Boolean, modifier: Modifier, close: () -> Unit
) {
    val songs by player.queue.collectAsState()
    val index by player.queueIndex.collectAsState()
    val edge = 28.dp
    // Compose the current row immediately and keep the tapped row still as the queue exits.
    val list = rememberLazyListState(initialFirstVisibleItemIndex = index.coerceAtLeast(0))
    LaunchedEffect(index, visible) {
        if (visible && index in songs.indices) list.animateScrollToItem(index)
    }
    Column(modifier.fillMaxSize().wrapContentWidth().widthIn(max = 560.dp)) {
        val shuffle by player.isShuffleEnabled.collectAsState()
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Playing next", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            ShuffleButton(shuffle, player::toggleShuffle)
        }
        // Keep the current artwork clear of the blur as the queue slides in.
        LazyColumn(Modifier.fillMaxWidth().scrollEdges(list, width = edge), state = list,
            contentPadding = PaddingValues(top = edge, bottom = if (sidePanel) 0.dp else 24.dp)) {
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
                    SongListItem(song, player, {
                        player.playQueueIndex(i)
                        close()
                    },
                        ink = Color.White, muted = Color.White.copy(.7f))
                }
            }
        }
    }
}
