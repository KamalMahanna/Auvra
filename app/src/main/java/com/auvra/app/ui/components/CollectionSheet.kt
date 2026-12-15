package com.auvra.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.auvra.app.data.model.*
import com.auvra.app.ui.screens.player.PlayerViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CollectionSheet(
    playlist: Playlist?,
    album: Album?,
    artist: ArtistDetail?,
    player: PlayerViewModel,
    onDismiss: () -> Unit,
    onPlaySong: () -> Unit
) {
    val title = playlist?.name ?: album?.name ?: artist?.name ?: return
    val image = playlist?.highQualityImageUrl ?: album?.highQualityImageUrl ?: artist?.highQualityImageUrl
    val songs = playlist?.songs ?: album?.songs ?: artist?.topSongs
    val subtitle = when {
        artist != null -> artist.followerCount?.let { "%,d followers".format(it) } ?: "Artist"
        album != null -> album.description?.takeIf { it.isNotBlank() } ?: "Album"
        else -> playlist?.description?.takeIf { it.isNotBlank() } ?: "Playlist"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground
    ) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().scrollEdges(list), state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Artwork(image, Modifier.size(196.dp), if (artist != null) CircleShape else RoundedCornerShape(14.dp))
                    Spacer(Modifier.height(16.dp))
                    Text(title, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineMedium)
                    Text(subtitle, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            when {
                songs == null -> item { LoadingRows() }
                songs.isEmpty() -> item { Text("No songs found", Modifier.padding(16.dp)) }
                else -> {
                    item {
                        Text(if (artist != null) "Top songs" else if (songs.size == 1) "1 song" else "${songs.size} songs",
                            Modifier.padding(16.dp), style = MaterialTheme.typography.titleLarge)
                    }
                    itemsIndexed(songs) { index, song ->
                        SongListItem(song, player, onClick = {
                            player.playSongFromList(songs, index)
                            onDismiss()
                            onPlaySong()
                        })
                    }
                }
            }
        }
    }
}
