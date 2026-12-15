package com.auvra.app.ui.screens.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import kotlinx.coroutines.flow.Flow
import com.auvra.app.data.model.toSong
import com.auvra.app.ui.components.scrollEdges
import com.auvra.app.ui.components.SearchField
import com.auvra.app.ui.components.SongListItem
import com.auvra.app.ui.screens.player.PlayerViewModel

@Composable
fun LibraryScreen(
    onPlaySong: () -> Unit,
    bottomPadding: Dp,
    player: PlayerViewModel,
    reselect: Flow<Unit>,
    viewModel: LibraryViewModel = hiltViewModel()
) {
    val downloads by viewModel.downloadedSongs.collectAsState()
    val updating by viewModel.isUpdating.collectAsState()
    val songs = remember(downloads) { downloads.map { it.toSong() } }
    var query by rememberSaveable { mutableStateOf("") }
    val indices = remember(query, songs) {
        songs.indices.filter { songs[it].name.contains(query, true) || songs[it].primaryArtistNames.contains(query, true) }
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(grid) { reselect.collect { grid.animateScrollToItem(0) } }
    val focus = LocalFocusManager.current
    LaunchedEffect(grid.isScrollInProgress) { if (grid.isScrollInProgress) focus.clearFocus() }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(340.dp), state = grid,
        modifier = Modifier.fillMaxSize().scrollEdges(grid), contentPadding = PaddingValues(bottom = bottomPadding)
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text("Library", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.displayLarge)
                SearchField(query, "Search downloads", { query = it })
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Downloads", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    Text(indices.size.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (updating) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (indices.isEmpty() && !updating) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(Modifier.fillMaxWidth().padding(top = 60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Rounded.Download, null, Modifier.size(52.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Text(if (query.isEmpty()) "No downloads yet" else "No matching downloads",
                        style = MaterialTheme.typography.titleLarge)
                    if (query.isEmpty()) Text("Songs you save for offline listening appear here.",
                        Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        items(indices, key = { songs[it].id }) { index ->
            SongListItem(songs[index], player, onClick = {
                player.playSongFromList(songs, index)
                onPlaySong()
            }, modifier = Modifier.animateItem()) {
                IconButton({ viewModel.deleteSong(downloads[index]) }) {
                    Icon(Icons.Rounded.DeleteOutline, "Delete download", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
