package com.auvra.app.ui.screens.home

import android.widget.Toast
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.flow.Flow
import com.auvra.app.ui.components.*
import com.auvra.app.ui.screens.player.PlayerViewModel

@Composable
fun HomeScreen(
    onPlaySong: () -> Unit,
    bottomPadding: Dp,
    player: PlayerViewModel,
    reselect: Flow<Unit>,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val list = rememberLazyListState()
    LaunchedEffect(list) { reselect.collect { list.animateScrollToItem(0) } }
    val online by player.isOnline.collectAsState()
    LaunchedEffect(state.error) {
        if (state.sections.isNotEmpty()) state.error?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }
    }
    Crossfade(state.isLoading, label = "Home shelves") { loading ->
        when {
            loading -> LoadingRows(shelves = true)
            state.sections.isEmpty() -> OfflineEmptyState(
                modifier = Modifier.padding(bottom = bottomPadding),
                title = state.error ?: "No music available",
                onRetry = viewModel::retry
            )
            else -> LazyColumn(Modifier.scrollEdges(list), state = list, contentPadding = PaddingValues(bottom = bottomPadding)) {
                item {
                    Text("Auvra", Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp),
                        style = MaterialTheme.typography.displayLarge)
                }
                items(state.sections, contentType = { "shelf" }) { section ->
                    val heading = when (section.source) {
                        "browse_discover" -> "Browse by mood"
                        "new_trending" -> "Trending now"
                        "new_albums" -> "New releases"
                        else -> section.title
                    }
                    Text(heading, Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.titleLarge)
                    val shelf = rememberLazyListState()
                    LazyRow(
                        state = shelf, modifier = Modifier.scrollEdges(shelf, horizontal = true),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        items(section.data) { item ->
                            ShelfCard(item.name, item.subtitle, item.highQualityImageUrl,
                                item.type == "artist", Modifier.width(150.dp)) {
                                viewModel.playModuleItem(item)
                                if (item.type == "song" && online) onPlaySong()
                            }
                        }
                    }
                }
            }
        }
    }
    CollectionSheet(
        state.selectedPlaylist, state.selectedAlbum, state.selectedArtistDetail, player,
        onDismiss = {
            viewModel.clearSelectedPlaylist()
            viewModel.clearSelectedAlbum()
            viewModel.clearSelectedArtist()
        }, onPlaySong = onPlaySong
    )
}
