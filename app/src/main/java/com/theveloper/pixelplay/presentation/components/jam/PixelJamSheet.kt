package com.theveloper.pixelplay.presentation.components.jam

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.jam.JamDeepLinks
import com.theveloper.pixelplay.data.jam.JamMode
import com.theveloper.pixelplay.data.jam.JamSession
import com.theveloper.pixelplay.data.jam.JamSessionState
import com.theveloper.pixelplay.presentation.viewmodel.PixelJamViewModel
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PixelJamSheet(
    initialCode: String? = null,
    playerViewModel: PlayerViewModel = hiltViewModel(),
    jamViewModel: PixelJamViewModel = hiltViewModel(),
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sessionState by jamViewModel.state.collectAsStateWithLifecycle()
    val displayName by jamViewModel.displayNameInput.collectAsStateWithLifecycle()
    val joinCode by jamViewModel.joinCode.collectAsStateWithLifecycle()
    val busy by jamViewModel.busy.collectAsStateWithLifecycle()
    val error by jamViewModel.error.collectAsStateWithLifecycle()
    val jamEnabled by jamViewModel.jamEnabled.collectAsStateWithLifecycle()
    val lastCode by jamViewModel.lastCode.collectAsStateWithLifecycle()

    LaunchedEffect(initialCode, lastCode) {
        val preferred = initialCode?.takeIf { it.isNotBlank() } ?: lastCode
        if (preferred.isNotBlank()) jamViewModel.setJoinCode(preferred)
    }

    LaunchedEffect(initialCode) {
        val invite = initialCode?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        if (jamViewModel.isConfigured && sessionState !is JamSessionState.Active) {
            jamViewModel.setJoinCode(invite)
            jamViewModel.joinJam()
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            JamHeader()

            if (!jamEnabled) {
                JamNotice(stringResource(R.string.jam_disabled))
            } else {
                when (val state = sessionState) {
                    is JamSessionState.Active -> JamActiveContent(
                        session = state.session,
                        playerViewModel = playerViewModel,
                        jamViewModel = jamViewModel,
                        onLeave = { jamViewModel.leave() },
                        onEnd = { jamViewModel.end() },
                    )

                    else -> JamHubContent(
                        displayName = displayName,
                        onDisplayNameChange = jamViewModel::onDisplayNameChange,
                        joinCode = joinCode,
                        onJoinCodeChange = jamViewModel::onJoinCodeChange,
                        busy = busy,
                        isConfigured = jamViewModel.isConfigured,
                        onStart = jamViewModel::startJam,
                        onJoin = jamViewModel::joinJam,
                    )
                }
            }

            error?.takeIf { it.isNotBlank() }?.let { message ->
                JamNotice(message, isError = true)
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}

@Composable
private fun JamHeader() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = painterResource(R.drawable.ic_pixel_jam),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(34.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                text = stringResource(R.string.jam_title),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = stringResource(R.string.jam_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun JamNotice(text: String, isError: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = if (isError) MaterialTheme.colorScheme.errorContainer
        else MaterialTheme.colorScheme.secondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = if (isError) MaterialTheme.colorScheme.onErrorContainer
            else MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun JamHubContent(
    displayName: String,
    onDisplayNameChange: (String) -> Unit,
    joinCode: String,
    onJoinCodeChange: (String) -> Unit,
    busy: Boolean,
    isConfigured: Boolean,
    onStart: () -> Unit,
    onJoin: () -> Unit,
) {
    OutlinedTextField(
        value = displayName,
        onValueChange = onDisplayNameChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(stringResource(R.string.jam_display_name)) },
    )

    Button(
        onClick = onStart,
        enabled = !busy,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(stringResource(R.string.jam_start))
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        HorizontalDivider(modifier = Modifier.weight(1f))
        Text(
            text = stringResource(R.string.jam_or),
            modifier = Modifier.padding(horizontal = 12.dp),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(modifier = Modifier.weight(1f))
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = joinCode,
            onValueChange = onJoinCodeChange,
            modifier = Modifier.weight(1f),
            singleLine = true,
            label = { Text(stringResource(R.string.jam_join_hint)) },
            textStyle = MaterialTheme.typography.titleMedium.copy(
                fontFamily = FontFamily.Monospace,
                letterSpacing = 4.sp,
            ),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                keyboardType = KeyboardType.Ascii,
            ),
        )
        FilledTonalButton(
            onClick = onJoin,
            enabled = !busy && joinCode.length == 6,
        ) {
            Text(stringResource(R.string.jam_join))
        }
    }

    if (!isConfigured) {
        JamNotice(stringResource(R.string.jam_not_configured), isError = true)
    }
}

@Composable
private fun JamActiveContent(
    session: JamSession,
    playerViewModel: PlayerViewModel,
    jamViewModel: PixelJamViewModel,
    onLeave: () -> Unit,
    onEnd: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val playerState by playerViewModel.stablePlayerState.collectAsStateWithLifecycle()
    val currentSong = playerState.currentSong
    val inviteText = "Join my Pixel Jam on PixelPlayer\nCode: ${session.code}\n${JamDeepLinks.jamUri(session.code)}"

    fun copyInvite() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Pixel Jam", inviteText))
    }

    fun shareInvite() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Pixel Jam")
            putExtra(Intent.EXTRA_TEXT, inviteText)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Pixel Jam"))
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.jam_code),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = session.code,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp,
                letterSpacing = 7.sp,
            )
        }
        IconButton(onClick = ::copyInvite) {
            Icon(Icons.Rounded.ContentCopy, contentDescription = stringResource(R.string.jam_copy))
        }
        IconButton(onClick = ::shareInvite) {
            Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.jam_share))
        }
    }

    PixelQrCard(code = session.code, link = JamDeepLinks.jamUri(session.code))

    Text(
        text = stringResource(R.string.jam_participants),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        session.members.forEach { member ->
            AssistChip(
                onClick = {},
                label = {
                    Text(
                        text = if (member.isHost) {
                            "${member.name} · ${stringResource(R.string.jam_host_badge)}"
                        } else {
                            member.name
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = if (member.isHost) {
                    { Icon(Icons.Rounded.Groups, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else {
                    null
                },
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(
            selected = session.mode == JamMode.COLLABORATIVE,
            onClick = { jamViewModel.setMode(JamMode.COLLABORATIVE) },
            enabled = session.isHost,
            label = { Text(stringResource(R.string.jam_mode_collaborative)) },
        )
        FilterChip(
            selected = session.mode == JamMode.HOST_ONLY,
            onClick = { jamViewModel.setMode(JamMode.HOST_ONLY) },
            enabled = session.isHost,
            label = { Text(stringResource(R.string.jam_mode_host_only)) },
        )
    }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Now playing",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = session.playback.track?.title?.takeIf { it.isNotBlank() }
                    ?: stringResource(R.string.jam_nothing_playing),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = session.playback.track?.artist.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilledTonalIconButton(
            onClick = playerViewModel::previousSong,
            enabled = session.isController,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous")
        }
        Spacer(Modifier.width(14.dp))
        FilledIconButton(
            onClick = playerViewModel::playPause,
            enabled = session.isController,
            modifier = Modifier.size(58.dp),
        ) {
            Icon(
                imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = "Play or pause",
            )
        }
        Spacer(Modifier.width(14.dp))
        FilledTonalIconButton(
            onClick = playerViewModel::nextSong,
            enabled = session.isController,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(Icons.Rounded.SkipNext, contentDescription = "Next")
        }
    }

    FilledTonalButton(
        onClick = {
            scope.launch {
                val track = session.playback.track ?: return@launch
                val song = jamViewModel.resolveTrack(track) ?: return@launch
                playerViewModel.showAndPlaySong(song)
                playerViewModel.seekTo(jamViewModel.expectedPositionMs(session.playback))
            }
        },
        modifier = Modifier.fillMaxWidth(),
        enabled = session.playback.track != null,
    ) {
        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.jam_sync_here))
    }

    FilledTonalButton(
        onClick = { currentSong?.let { jamViewModel.addSong(it) } },
        modifier = Modifier.fillMaxWidth(),
        enabled = currentSong != null,
    ) {
        Text(stringResource(R.string.jam_add_current))
    }

    Text(
        text = stringResource(R.string.jam_queue),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    session.queue.take(20).forEach { item ->
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.track.title.ifBlank { "Unknown track" },
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { jamViewModel.voteSkip(item.itemId) }) {
                Icon(Icons.Rounded.ThumbUp, contentDescription = stringResource(R.string.jam_vote_skip))
            }
            if (session.isController) {
                IconButton(onClick = { jamViewModel.removeQueueItem(item.itemId) }) {
                    Icon(Icons.Rounded.Delete, contentDescription = stringResource(R.string.jam_remove))
                }
            }
        }
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        OutlinedButton(onClick = onLeave, modifier = Modifier.weight(1f)) {
            Text(stringResource(R.string.jam_leave))
        }
        if (session.isHost) {
            Button(onClick = onEnd, modifier = Modifier.weight(1f)) {
                Text(stringResource(R.string.jam_end))
            }
        }
    }
}
