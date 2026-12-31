package com.theveloper.pixelplay.presentation.components.links

import androidx.compose.ui.geometry.Offset
import com.theveloper.pixelplay.ui.effects.Ripples
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Nfc
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import com.theveloper.pixelplay.data.jam.SongShareLinks
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.DesignEffect
import kotlinx.coroutines.flow.drop
import com.theveloper.pixelplay.ui.theme.AppDesign
import com.theveloper.pixelplay.data.links.AppLinkOpener
import com.theveloper.pixelplay.data.links.NfcTagWriter
import com.theveloper.pixelplay.data.links.ShareLink
import com.theveloper.pixelplay.data.links.TapToShare
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.jam.PixelQrCode
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
class LinkShareViewModel @Inject constructor(val links: AppLinkOpener) : ViewModel()

/** Opens [LinkShareSheet] for the thing [link] describes. */
@Composable
fun LinkShareButton(modifier: Modifier = Modifier, link: suspend AppLinkOpener.() -> ShareLink) {
    var open by remember { mutableStateOf(false) }
    FilledIconButton(
        onClick = { open = true },
        modifier = modifier,
        colors = IconButtonDefaults.filledIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(Icons.Rounded.QrCode2, contentDescription = stringResource(R.string.link_share_action))
    }
    if (open) {
        val links = hiltViewModel<LinkShareViewModel>().links
        var ready by remember { mutableStateOf<ShareLink?>(null) }
        LaunchedEffect(Unit) { ready = links.link() }
        ready?.let { LinkShareSheet(it, onDismiss = { open = false }) }
    }
}

/** QR code, NFC tag and link for a song, album, artist or playlist. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LinkShareSheet(link: ShareLink, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var startsPlaying by remember { mutableStateOf(false) }
    val appLink = link.playLink?.takeIf { startsPlaying } ?: link.appLink

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                SmartImage(
                    model = link.artworkUrl,
                    contentDescription = null,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.size(64.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        text = link.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (link.subtitle.isNotBlank()) {
                        Text(
                            text = link.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PixelQrCode(content = appLink, modifier = Modifier.size(196.dp))
                    Text(
                        text = stringResource(
                            if (link.thisPhoneOnly) R.string.link_this_phone_only else R.string.share_scan_to_play
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (link.playLink != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.link_play_when_opened), Modifier.weight(1f))
                    Switch(checked = startsPlaying, onCheckedChange = { startsPlaying = it })
                }
            }

            NfcWriteButton(appLink, tapLink = appLink.takeUnless { link.thisPhoneOnly }, tapWebLink = link.webUrl)

            if (link.webUrl != null) {
                ActionButton(Icons.Rounded.Share, stringResource(R.string.share_youtube_link)) {
                    context.shareText("${link.title}\n${link.webUrl}", link.title)
                }
            }
            OutlinedButton(
                onClick = {
                    (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                        .setPrimaryClip(ClipData.newPlainText(link.title, link.webUrl ?: appLink))
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Text(stringResource(R.string.share_copy_link), Modifier.padding(start = 8.dp))
            }
        }
    }
}

/**
 * Writes [link] to a tag. Until that starts, another phone can be held against this one to open
 * [tapLink] in PixelPlayer or [tapWebLink] in whatever opens YouTube links there.
 * Nothing is shown on phones without NFC.
 */
@Composable
fun NfcWriteButton(link: String?, tapLink: String?, tapWebLink: String?) {
    val activity = LocalActivity.current ?: return
    val context = LocalContext.current
    val writer = remember(activity) { NfcTagWriter(activity) }
    if (!writer.isSupported) return

    DisposableEffect(Unit) {
        openShareSheets++
        onDispose { openShareSheets-- }
    }
    var writing by remember { mutableStateOf(false) }
    var result by remember(link) { mutableStateOf<NfcTagWriter.Result?>(null) }
    // Android cannot look for a tag and be one at the same time.
    if (!writing) TapToShareHint(activity, tapLink, tapWebLink)
    if (link == null) return
    if (writing) {
        DisposableEffect(link) {
            writer.start(link) { outcome ->
                activity.runOnUiThread {
                    result = outcome
                    if (outcome == NfcTagWriter.Result.WRITTEN) {
                        writing = false
                        Ripples.start(Offset(0.5f, 0f))
                    }
                }
            }
            onDispose { writer.stop() }
        }
    }

    val label = when {
        result == NfcTagWriter.Result.WRITTEN -> R.string.nfc_written
        result == NfcTagWriter.Result.READ_ONLY -> R.string.nfc_read_only
        result == NfcTagWriter.Result.TOO_SMALL -> R.string.nfc_too_small
        result == NfcTagWriter.Result.FAILED -> R.string.nfc_failed
        writing -> R.string.nfc_hold_tag
        else -> R.string.nfc_write
    }
    ActionButton(Icons.Rounded.Nfc, stringResource(label)) {
        result = null
        when {
            writing -> writing = false
            writer.isOn -> writing = true
            else -> runCatching { context.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }
        }
    }
}

/** Sheets that use NFC themselves, to share by tap or to write a tag; the player then leaves it to them. */
private var openShareSheets by mutableIntStateOf(0)

/** While the player is [open], holding another phone against this one opens [song] there. */
@Composable
fun TapToShareFromPlayer(song: Song, open: Boolean, onSent: () -> Unit) {
    val activity = LocalActivity.current ?: return
    if (!open || openShareSheets > 0 || !AppDesign.has(DesignEffect.PLAYER_TAP_SHARE)) return
    val sharing = remember(activity) { TapToShare(activity) }
    // The file of a local song is not on the other phone, but the song can be searched there.
    val link = SongShareLinks.appLink(song)?.takeIf { SongShareLinks.youtubeUrl(song) != null }
        ?: SongShareLinks.youtubeSearchUrl(song)
    val currentLink by rememberUpdatedState(link)
    val currentOnSent by rememberUpdatedState(onSent)
    LifecycleResumeEffect(sharing) {
        if (sharing.isReady) sharing.start(currentLink)
        onPauseOrDispose { sharing.stop() }
    }
    LaunchedEffect(link) { sharing.change(link) }
    LaunchedEffect(Unit) { TapToShare.timesRead.drop(1).collect { currentOnSent() } }
}

@Composable
private fun TapToShareHint(activity: Activity, appLink: String?, webLink: String?) {
    val sharing = remember(activity) { TapToShare(activity) }
    var hasApp by remember { mutableStateOf(true) }
    val link = (if (hasApp) appLink ?: webLink else webLink) ?: return
    // Again after a visit to the settings, where NFC may have been switched on.
    var ready by remember { mutableStateOf(false) }
    LifecycleResumeEffect(link) {
        ready = sharing.isReady
        if (ready) sharing.start(link)
        onPauseOrDispose { sharing.stop() }
    }
    if (!ready) return

    val timesRead by TapToShare.timesRead.collectAsStateWithLifecycle()
    val before = remember(link) { TapToShare.timesRead.value }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.Nfc, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(if (timesRead > before) R.string.tap_share_sent else R.string.tap_share_hint),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
    if (appLink != null && webLink != null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.tap_share_has_app), Modifier.weight(1f))
            Switch(checked = hasApp, onCheckedChange = { hasApp = it })
        }
    }
}

@Composable
private fun ActionButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    FilledTonalButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 8.dp))
    }
}

private fun Context.shareText(text: String, subject: String) {
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, subject)
        .putExtra(Intent.EXTRA_TEXT, text)
    startActivity(Intent.createChooser(send, subject))
}
