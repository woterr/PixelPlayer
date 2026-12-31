package com.theveloper.pixelplay.presentation.screens.search.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.links.AppLinkOpener
import com.theveloper.pixelplay.presentation.components.links.LinkShareButton
import com.theveloper.pixelplay.data.youtube.YouTubeCollection
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.SmartImageListTargetSize
import com.theveloper.pixelplay.presentation.components.subcomps.EnhancedSongListItem

private val YouTubeCollection.coverShape
    get() = if (kind == YouTubeCollection.Kind.ARTIST) CircleShape else RoundedCornerShape(16.dp)

@Composable
fun YouTubeCollectionRow(collection: YouTubeCollection, onOpen: () -> Unit, onPlay: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SmartImage(
                model = collection.artworkUrl,
                contentDescription = null,
                targetSize = SmartImageListTargetSize,
                modifier = Modifier.size(56.dp).clip(collection.coverShape),
            )
            Column(Modifier.weight(1f)) {
                Text(
                    text = collection.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = collection.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledIconButton(onClick = onPlay, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.search_cd_play_named, collection.title),
                )
            }
        }
    }
}

/** The songs of a YouTube Music album, artist or playlist. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YouTubeCollectionSheet(
    collection: YouTubeCollection,
    currentSongId: String?,
    isPlaying: Boolean,
    loadSongs: suspend (YouTubeCollection) -> List<Song>,
    onPlay: (songs: List<Song>, start: Song) -> Unit,
    onShuffle: (List<Song>) -> Unit,
    onSongOptions: (Song) -> Unit,
    onDismiss: () -> Unit,
) {
    var songs by remember(collection) { mutableStateOf<List<Song>?>(null) }
    var attempt by remember(collection) { mutableIntStateOf(0) }
    LaunchedEffect(collection, attempt) {
        songs = null
        songs = loadSongs(collection)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "header", contentType = "header") {
                Row(
                    modifier = Modifier.padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    SmartImage(
                        model = collection.artworkUrl,
                        contentDescription = null,
                        modifier = Modifier.size(96.dp).clip(collection.coverShape),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = collection.title,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = collection.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    LinkShareButton { AppLinkOpener.linkFor(collection) }
                }
            }
            val loaded = songs
            when {
                loaded == null -> item(key = "loading", contentType = "status") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        LoadingIndicator(Modifier.size(56.dp))
                    }
                }

                loaded.isEmpty() -> item(key = "failed", contentType = "status") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(stringResource(R.string.search_collection_empty), style = MaterialTheme.typography.bodyLarge)
                        FilledTonalButton(onClick = { attempt++ }) { Text(stringResource(R.string.search_try_again)) }
                    }
                }

                else -> {
                    item(key = "actions", contentType = "actions") {
                        Row(
                            modifier = Modifier.padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Button(onClick = { onPlay(loaded, loaded.first()) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Text(stringResource(R.string.common_play), Modifier.padding(start = 8.dp))
                            }
                            FilledTonalButton(onClick = { onShuffle(loaded) }, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Rounded.Shuffle, contentDescription = null)
                                Text(stringResource(R.string.common_shuffle), Modifier.padding(start = 8.dp))
                            }
                        }
                    }
                    items(loaded, key = { it.id }, contentType = { "song" }) { song ->
                        EnhancedSongListItem(
                            song = song,
                            isPlaying = isPlaying,
                            isCurrentSong = song.id == currentSongId,
                            onMoreOptionsClick = onSongOptions,
                            onClick = { onPlay(loaded, song) },
                        )
                    }
                }
            }
        }
    }
}
