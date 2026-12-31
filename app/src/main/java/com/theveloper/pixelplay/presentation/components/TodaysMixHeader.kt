package com.theveloper.pixelplay.presentation.components

import android.text.format.DateUtils
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.mix.DailyMixBuilder
import com.theveloper.pixelplay.data.mix.MixKind
import com.theveloper.pixelplay.data.mix.MixPick
import com.theveloper.pixelplay.data.mix.MixReason
import com.theveloper.pixelplay.data.mix.TodaysMix
import com.theveloper.pixelplay.utils.formatTotalDuration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

/** The top of the home page: what today's mix is, and ways to start it. [mix] is null while there is only a preview. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TodaysMixHeader(
    mix: TodaysMix?,
    titleStyle: TextStyle,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onSpin: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = 40.dp)) {
        Column(
            Modifier.fillMaxWidth().then(
                if (mix == null) Modifier else Modifier.clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClickLabel = stringResource(R.string.todays_mix_open),
                    onClick = onOpen,
                ),
            ),
        ) {
            Text(
                stringResource(R.string.todays_mix_title),
                style = titleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                autoSize = TextAutoSize.StepBased(minFontSize = 32.sp, maxFontSize = titleStyle.fontSize),
                maxLines = 2,
                modifier = Modifier.height(128.dp),
            )
            if (mix != null) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    val songs = mix.songs
                    // Some streamed songs come without a length; a sum without them would be wrong.
                    val length = remember(mix) { formatTotalDuration(songs).takeIf { songs.all { it.duration > 0 } } }
                    val date = remember(mix.day) {
                        DateTimeFormatter.ofPattern(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEdMMM"))
                            .format(DailyMixBuilder.dateOf(mix.day))
                    }
                    Text(
                        "$date • " + if (length != null) pluralStringResource(R.plurals.daily_mix_songs_dot_duration, songs.size, songs.size, length)
                        else pluralStringResource(R.plurals.todays_mix_songs, songs.size, songs.size),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 6.dp).size(18.dp),
                    )
                }
                Text(
                    mixDescription(mix),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onPlay,
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 20.dp),
                modifier = Modifier.weight(1f).height(64.dp),
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.common_play), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            MixAction(Icons.Rounded.Shuffle, stringResource(R.string.common_shuffle_play), onShuffle)
            MixAction(Icons.Rounded.Casino, stringResource(R.string.spin_open), onSpin)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MixAction(icon: ImageVector, label: String, onClick: () -> Unit) =
    FilledTonalIconButton(onClick = onClick, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(64.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(28.dp))
    }

/** What the mix was made from, as it really turned out. */
@Composable
fun mixDescription(mix: TodaysMix): String {
    val base = when (mix.kind) {
        MixKind.PERSONAL -> {
            val artists = remember(mix) { mix.mainArtists }
            when (artists.size) {
                0 -> stringResource(R.string.todays_mix_from_history)
                1 -> stringResource(R.string.todays_mix_artists_1, artists[0])
                2 -> stringResource(R.string.todays_mix_artists_2, artists[0], artists[1])
                else -> stringResource(R.string.todays_mix_artists_3, artists[0], artists[1], artists[2])
            }
        }
        MixKind.LIBRARY -> stringResource(R.string.todays_mix_from_library)
        MixKind.ACCOUNT -> stringResource(R.string.todays_mix_from_account)
        MixKind.POPULAR -> stringResource(R.string.todays_mix_popular)
        MixKind.REQUESTED -> stringResource(R.string.todays_mix_requested)
    }
    val new = mix.picks.count { it.reason == MixReason.NEW }
    return if (new == 0 || mix.kind == MixKind.ACCOUNT || mix.kind == MixKind.POPULAR) base
    else base + " • " + pluralStringResource(R.plurals.todays_mix_new, new, new)
}

/** Why a song is in the mix, when that is not simply because it is often played. */
@Composable
fun pickReason(pick: MixPick): String? = when (pick.reason) {
    MixReason.NEW -> pick.becauseOf?.let { stringResource(R.string.todays_mix_because, it) } ?: stringResource(R.string.todays_mix_new_song)
    MixReason.REDISCOVERED -> pick.lastPlayed?.let { stringResource(R.string.todays_mix_not_since, monthOf(it)) }
        ?: stringResource(R.string.todays_mix_liked)
    MixReason.FAMILIAR, MixReason.LIBRARY -> null
}

private fun monthOf(time: Long): String {
    val zone = ZoneId.systemDefault()
    val date = Instant.ofEpochMilli(time).atZone(zone)
    val month = date.month.getDisplayName(DateTextStyle.FULL_STANDALONE, Locale.getDefault())
    // "December" would be read as last month when it was a year ago.
    val isRecent = System.currentTimeMillis() - time < 300 * DateUtils.DAY_IN_MILLIS
    return if (isRecent) month else "$month ${date.year}"
}
