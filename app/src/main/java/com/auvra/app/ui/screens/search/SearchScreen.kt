package com.auvra.app.ui.screens.search

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.flow.Flow
import com.auvra.app.ui.components.*
import com.auvra.app.ui.screens.player.PlayerViewModel

private enum class Category(val title: String) {
    Songs("Songs"), Albums("Albums"), Artists("Artists"), Playlists("Playlists")
}

@Composable
fun SearchScreen(
    onPlaySong: () -> Unit,
    bottomPadding: Dp,
    player: PlayerViewModel,
    reselect: Flow<Unit>,
    viewModel: SearchViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val online by player.isOnline.collectAsState()
    var selected by rememberSaveable { mutableStateOf(Category.Songs) }
    val categories = buildList {
        if (state.songs.isNotEmpty()) add(Category.Songs)
        if (state.albums.isNotEmpty()) add(Category.Albums)
        if (state.artists.isNotEmpty()) add(Category.Artists)
        if (state.playlists.isNotEmpty()) add(Category.Playlists)
    }
    val active = selected.takeIf { it in categories } ?: categories.firstOrNull()
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        requester.requestFocus()
        reselect.collect { requester.requestFocus() }
    }
    Column(Modifier.fillMaxSize()) {
        Text("Search", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.displayLarge)
        SearchField(state.query, if (online) "Songs, artists, albums and playlists" else "Search downloads", {
            if (it.isBlank()) selected = Category.Songs
            viewModel.onQueryChange(it)
        }, Modifier.focusRequester(requester))

        when {
            state.query.isBlank() -> Unit
            state.isLoading -> LoadingRows()
            state.error != null -> OfflineEmptyState(
                title = "Search failed", description = state.error.orEmpty(), onRetry = viewModel::retry
            )
            active == null -> Text(
                if (state.isOfflineMode) "No matching downloads" else "No results for “${state.query}”",
                Modifier.fillMaxWidth().padding(24.dp), textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            else -> {
                if (categories.size > 1) CategoryPicker(categories, active) { selected = it }
                if (state.isOfflineMode) Text("Downloads · ${state.songs.size}",
                    Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                Crossfade(active, label = "Result category") { category ->
                    val grid = key(state.query) { rememberLazyGridState() }
                    LaunchedEffect(grid) { reselect.collect { grid.animateScrollToItem(0) } }
                    LaunchedEffect(grid.isScrollInProgress) { if (grid.isScrollInProgress) focus.clearFocus() }
                    val tracks = category == Category.Songs
                    val inset = if (tracks) 0.dp else 16.dp
                    LazyVerticalGrid(
                        columns = GridCells.Adaptive(if (tracks) 340.dp else 142.dp),
                        state = grid, modifier = Modifier.fillMaxSize().scrollEdges(grid),
                        contentPadding = PaddingValues(inset, 8.dp, inset, bottomPadding),
                        horizontalArrangement = Arrangement.spacedBy(if (tracks) 0.dp else 14.dp),
                        verticalArrangement = Arrangement.spacedBy(if (tracks) 0.dp else 18.dp)
                    ) {
                        when (category) {
                            Category.Songs -> itemsIndexed(state.songs, key = { _, s -> s.id }) { index, song ->
                                SongListItem(song, player, onClick = {
                                    if (state.isOfflineMode) player.playSongFromList(state.songs, index)
                                    else player.playSongWithRecommendations(song)
                                    onPlaySong()
                                }, modifier = Modifier.animateItem())
                            }
                            Category.Albums -> items(state.albums, key = { it.id }) { album ->
                                ShelfCard(album.name, album.year?.toString(), album.highQualityImageUrl,
                                    false, Modifier.animateItem()) {
                                    focus.clearFocus()
                                    viewModel.selectAlbum(album.id)
                                }
                            }
                            Category.Artists -> items(state.artists, key = { it.id }) { artist ->
                                ShelfCard(artist.name, null, artist.highQualityImageUrl,
                                    true, Modifier.animateItem()) {
                                    focus.clearFocus()
                                    viewModel.selectArtist(artist.id)
                                }
                            }
                            Category.Playlists -> items(state.playlists, key = { it.id }) { playlist ->
                                ShelfCard(playlist.name, playlist.songCount?.let { "$it songs" },
                                    playlist.highQualityImageUrl, false, Modifier.animateItem()) {
                                    focus.clearFocus()
                                    viewModel.selectPlaylist(playlist.id)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (state.isAlbumDetailLoading || state.isArtistDetailLoading || state.isPlaylistDetailLoading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Surface(shape = CircleShape, shadowElevation = 8.dp) {
                CircularProgressIndicator(Modifier.padding(18.dp).size(26.dp), strokeWidth = 2.dp)
            }
        }
    }
    CollectionSheet(state.selectedPlaylist, state.selectedAlbum, state.selectedArtistDetail, player, {
        viewModel.clearSelectedAlbum()
        viewModel.clearSelectedArtist()
        viewModel.clearSelectedPlaylist()
    }, onPlaySong)
}

@Composable
private fun CategoryPicker(categories: List<Category>, selected: Category, onSelect: (Category) -> Unit) {
    BoxWithConstraints(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
        .fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(3.dp)) {
        val width = maxWidth / categories.size
        val x by animateDpAsState(width * categories.indexOf(selected), spring(.8f, 400f), label = "Category")
        Box(Modifier.matchParentSize().offset { IntOffset(x.roundToPx(), 0) }) {
            Box(Modifier.width(width).fillMaxHeight().background(MaterialTheme.colorScheme.background, CircleShape))
        }
        Row {
            categories.forEach { category ->
                Box(Modifier.weight(1f).heightIn(min = 34.dp)
                    .selectable(
                        selected == category, role = Role.Tab, onClick = { onSelect(category) },
                        interactionSource = remember { MutableInteractionSource() }, indication = null
                    ),
                    contentAlignment = Alignment.Center) {
                    Text(category.title, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}
