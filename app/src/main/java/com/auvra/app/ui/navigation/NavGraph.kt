package com.auvra.app.ui.navigation

import android.content.Intent
import android.util.Log
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.*
import com.auvra.app.ui.components.MiniPlayer
import com.auvra.app.ui.components.UpdateDialog
import com.auvra.app.ui.screens.home.HomeScreen
import com.auvra.app.ui.screens.library.LibraryScreen
import com.auvra.app.ui.screens.player.PlayerScreen
import com.auvra.app.ui.screens.player.PlayerViewModel
import com.auvra.app.ui.screens.search.SearchScreen
import com.auvra.app.ui.screens.update.AppUpdateViewModel
import dev.chrisbanes.haze.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Tab(val icon: ImageVector) {
    Home(Icons.Rounded.Home), Search(Icons.Rounded.Search), Library(Icons.Rounded.LibraryMusic)
}

@Composable
fun AuvraNavGraph(
    playerViewModel: PlayerViewModel = hiltViewModel(),
    updateViewModel: AppUpdateViewModel = hiltViewModel()
) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val selected = Tab.entries.firstOrNull { it.name == entry?.destination?.route } ?: Tab.Home
    val song by playerViewModel.currentSong.collectAsState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val haze = remember { HazeState() }
    val reselect = remember { MutableSharedFlow<Unit>(extraBufferCapacity = 1) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = constraints.maxHeight.toFloat()
        val sheet = remember { AnchoredDraggableState(false) }
        SideEffect {
            sheet.updateAnchors(DraggableAnchors { false at height; true at 0f }, sheet.targetValue)
        }
        val showSheet by remember(height) { derivedStateOf { sheet.offset < height } }
        val open: () -> Unit = {
            focus.clearFocus()
            scope.launch { sheet.animateTo(true, spring(.87f, 325f)) }
        }
        val bottom = WindowInsets.navigationBars.union(WindowInsets(bottom = 15.dp))
        val wide = maxWidth >= 700.dp
        val clearance = bottom.asPaddingValues().calculateBottomPadding() +
            if (song != null && !wide) 150.dp else 84.dp

        NavHost(
            navController = nav, startDestination = Tab.Home.name,
            modifier = Modifier.fillMaxSize().hazeSource(haze)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                .graphicsLayer {
                    val reveal = if (sheet.offset.isNaN()) 0f else (1f - sheet.offset / height).coerceIn(0f, 1f)
                    scaleX = 1f - reveal * .055f
                    scaleY = scaleX
                    alpha = 1f - reveal * .4f
                },
            enterTransition = { fadeIn(tween(210)) + scaleIn(tween(240), initialScale = .98f) },
            exitTransition = { fadeOut(tween(120)) }
        ) {
            composable(Tab.Home.name) { HomeScreen(open, clearance, playerViewModel, reselect) }
            composable(Tab.Search.name) { SearchScreen(open, clearance, playerViewModel, reselect) }
            composable(Tab.Library.name) { LibraryScreen(open, clearance, playerViewModel, reselect) }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(clearance + 12.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.background.copy(.94f)))))
        val dock = Modifier.align(Alignment.BottomCenter).windowInsetsPadding(bottom)
            .padding(start = 19.dp, end = 19.dp, bottom = 6.dp)
        val tabs = @Composable {
            FloatingTabs(selected, haze) { tab ->
                if (selected == tab) {
                    reselect.tryEmit(Unit)
                } else {
                    focus.clearFocus()
                    nav.navigate(tab.name) {
                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                }
            }
        }
        val mini = @Composable {
            AnimatedVisibility(song != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                MiniPlayer(playerViewModel, open, Modifier.frosted(haze).anchoredDraggable(sheet, Orientation.Vertical))
            }
        }
        if (wide) {
            Row(dock.widthIn(max = 910.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally)) {
                Box(Modifier.widthIn(max = 375.dp).weight(1f, fill = false)) { tabs() }
                if (song != null) Box(Modifier.weight(1f)) { mini() }
            }
        } else {
            Column(dock.widthIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                mini()
                tabs()
            }
        }
        if (showSheet) {
            val dismiss: () -> Unit = { scope.launch { sheet.animateTo(false, spring(.9f, 380f)) } }
            if (song == null) {
                LaunchedEffect(Unit) { sheet.snapTo(false) }
            } else {
                PlayerScreen(playerViewModel, dismiss,
                    Modifier.fillMaxSize().graphicsLayer {
                        translationY = sheet.requireOffset().coerceAtLeast(0f)
                        val corner = 28.dp.toPx() * (translationY / 130.dp.toPx()).coerceIn(0f, 1f)
                        shape = RoundedCornerShape(corner)
                        clip = true
                    }.anchoredDraggable(sheet, Orientation.Vertical)
                )
            }
        }
        val availableUpdate by updateViewModel.availableUpdate.collectAsState()
        availableUpdate?.let { release ->
            val context = LocalContext.current
            UpdateDialog(
                release = release,
                currentVersion = updateViewModel.installedVersion,
                onDownload = {
                    updateViewModel.dismissUpdate(release)
                    try {
                        val intent = Intent(Intent.ACTION_VIEW, release.downloadUrl.toUri()).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        Log.e("NavGraph", "Failed to launch download URL: ${e.message}", e)
                    }
                },
                onDismiss = {
                    updateViewModel.dismissForNow()
                }
            )
        }
    }
}

@Composable
private fun Modifier.frosted(haze: HazeState): Modifier {
    val colors = MaterialTheme.colorScheme
    return clip(CircleShape)
        .hazeEffect(haze, HazeStyle(
            backgroundColor = colors.background,
            tint = HazeTint(colors.surface.copy(.72f)),
            blurRadius = 28.dp,
            fallbackTint = HazeTint(colors.surface.copy(.95f))
        ))
        .border(.8.dp, colors.onSurface.copy(.16f), CircleShape)
}

@Composable
private fun FloatingTabs(selected: Tab, haze: HazeState, select: (Tab) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val latestSelect by rememberUpdatedState(select)
    val motion = spring<Float>(.72f, 320f)
    var drag by remember(selected) { mutableFloatStateOf(0f) }
    val target = (selected.ordinal + drag).coerceIn(0f, Tab.entries.lastIndex.toFloat())
    val position by animateFloatAsState(target, motion, label = "Tab position")
    BoxWithConstraints(Modifier.fillMaxWidth().frosted(haze).padding(4.dp)) {
        val step = (maxWidth + 6.dp) / Tab.entries.size
        Box(Modifier.width(step - 6.dp).height(54.dp).graphicsLayer {
            translationX = step.toPx() * position
            val stretch = abs(position - target).coerceAtMost(1f) * .16f
            scaleX = 1f + stretch
            scaleY = 1f - stretch * .5f
        }.background(MaterialTheme.colorScheme.primary.copy(.14f), CircleShape))

        Row(Modifier.fillMaxWidth().pointerInput(selected, step) {
            detectHorizontalDragGestures(
                onDragCancel = { drag = 0f },
                onDragEnd = {
                    val index = (selected.ordinal + drag).roundToInt().coerceIn(Tab.entries.indices)
                    latestSelect(Tab.entries[index])
                    drag = 0f
                }
            ) { change, delta ->
                change.consume()
                drag += delta / step.toPx()
            }
        }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Tab.entries.forEach { tab ->
                val active = tab == selected
                val tint by animateColorAsState(
                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    tween(170), label = "Tab tint")
                val scale by animateFloatAsState(if (active) 1f else .9f, motion, label = "Tab glyph")
                Column(
                    Modifier.weight(1f).height(54.dp).clip(CircleShape)
                        .selectable(active, role = Role.Tab, onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            select(tab)
                        }),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(tab.icon, null, Modifier.size(28.dp).graphicsLayer { scaleX = scale; scaleY = scale }, tint)
                    Text(tab.name, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, maxLines = 1, color = tint)
                }
            }
        }
    }
}
