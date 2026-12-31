package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.youtube.YouTubeCollection
import com.theveloper.pixelplay.data.youtube.YouTubeRepository
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.subcomps.EnhancedSongListItem
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape

internal class ArtistPageActions(
    val onPlay: (song: Song, queue: List<Song>) -> Unit,
    val onSongOptions: (Song) -> Unit,
    val onOpen: (YouTubeCollection) -> Unit,
)

private const val SHORT_LIST = 5

/** What YouTube Music tells about the artist; the library's own albums follow below. */
internal fun LazyListScope.artistPageSections(
    page: YouTubeRepository.ArtistPage,
    topSongs: List<Song>,
    showAllSongs: Boolean,
    onShowAllSongs: () -> Unit,
    currentSongId: String?,
    isPlaying: Boolean,
    actions: ArtistPageActions,
) {
    if (page.audience != null || page.subscribers != null || page.about != null) {
        item(key = "artist_about", contentType = "artist_about") { About(page) }
    }
    if (topSongs.isNotEmpty()) {
        item(key = "artist_top_title", contentType = "artist_title") {
            ArtistSectionTitle(stringResource(R.string.artist_top_songs))
        }
        val shown = if (showAllSongs) topSongs else topSongs.take(SHORT_LIST)
        itemsIndexed(shown, key = { _, song -> "artist_top_${song.id}" }, contentType = { _, _ -> "artist_top_song" }) { index, song ->
            EnhancedSongListItem(
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                song = song,
                isCurrentSong = song.id == currentSongId,
                isPlaying = isPlaying,
                customShape = groupShape(index, shown.size),
                onMoreOptionsClick = actions.onSongOptions,
                onClick = { actions.onPlay(song, topSongs) },
            )
        }
        if (!showAllSongs && topSongs.size > SHORT_LIST) {
            item(key = "artist_top_more", contentType = "artist_more") {
                TextButton(onClick = onShowAllSongs) {
                    Text(stringResource(R.string.artist_show_all_songs, topSongs.size))
                }
            }
        }
    }
    page.shelves.forEachIndexed { index, shelf ->
        item(key = "artist_shelf_$index", contentType = "artist_shelf") {
            Column {
                ArtistSectionTitle(shelf.title)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(shelf.collections, key = { it.browseId }) { collection ->
                        val isArtist = collection.kind == YouTubeCollection.Kind.ARTIST
                        Card(
                            image = collection.artworkUrl,
                            title = collection.title,
                            subtitle = collection.subtitle,
                            width = if (isArtist) 116.dp else 140.dp,
                            shape = if (isArtist) CircleShape else RoundedCornerShape(18.dp),
                            align = if (isArtist) TextAlign.Center else TextAlign.Start,
                            onClick = { actions.onOpen(collection) },
                        )
                    }
                    items(shelf.videos, key = { it.id }) { song ->
                        Card(
                            image = song.albumArtUriString,
                            title = song.title,
                            subtitle = song.displayArtist,
                            width = 220.dp,
                            height = 124.dp,
                            shape = RoundedCornerShape(18.dp),
                            onClick = { actions.onPlay(song, shelf.videos) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ArtistSectionTitle(text: String) = Text(
    text = text,
    style = MaterialTheme.typography.titleLarge,
    fontWeight = FontWeight.Bold,
    color = MaterialTheme.colorScheme.onSurface,
    modifier = Modifier.padding(start = 4.dp, top = 24.dp, bottom = 10.dp).semantics { heading() },
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ArtistPageLoading() = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
    LoadingIndicator()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(page: YouTubeRepository.ArtistPage) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOfNotNull(page.audience, page.subscribers).forEach { fact ->
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(
                        text = fact,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }
        page.about?.let { about ->
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).clickable { expanded = !expanded },
            ) {
                Column(Modifier.animateContentSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = about,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stringResource(if (expanded) R.string.artist_about_less else R.string.artist_about_more),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun Card(
    image: String?,
    title: String,
    subtitle: String,
    width: Dp,
    shape: Shape,
    onClick: () -> Unit,
    height: Dp = width,
    align: TextAlign = TextAlign.Start,
) {
    Column(Modifier.width(width).clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick)) {
        SmartImage(model = image, contentDescription = null, modifier = Modifier.size(width, height).clip(shape))
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = align,
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp),
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = align,
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
        )
    }
}

private fun groupShape(index: Int, count: Int): Shape {
    val top = if (index == 0) 20.dp else 4.dp
    val bottom = if (index == count - 1) 20.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}
