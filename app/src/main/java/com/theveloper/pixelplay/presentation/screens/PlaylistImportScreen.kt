package com.theveloper.pixelplay.presentation.screens

import androidx.compose.runtime.LaunchedEffect
import com.theveloper.pixelplay.ui.effects.Ripples
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.playlist.imports.PlaylistImporter
import com.theveloper.pixelplay.data.playlist.imports.SpotifyClient
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.viewmodel.PlaylistImportViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistImportScreen(onBack: () -> Unit, viewModel: PlaylistImportViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val savedId by viewModel.clientId.collectAsStateWithLifecycle()
    val connected by viewModel.isConnected.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()
    val loadFailed by viewModel.loadFailed.collectAsStateWithLifecycle()
    var typedId by rememberSaveable { mutableStateOf<String?>(null) }
    var chosen by remember { mutableStateOf(emptySet<String>()) }
    val busy = state is PlaylistImporter.State.Working
    var wasBusy by remember { mutableStateOf(false) }
    LaunchedEffect(state) {
        if (wasBusy && state is PlaylistImporter.State.Finished) Ripples.start()
        wasBusy = busy
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { file ->
        file?.let(viewModel::importFile)
    }
    fun openPage(address: android.net.Uri) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, address)) }
    }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.import_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                    }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = MiniPlayerHeight + 24.dp +
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state != PlaylistImporter.State.Idle) {
                item { ImportResult(state, onCancel = viewModel::cancel, onClose = viewModel::dismissResult) }
            }
            item {
                SettingsSubsection(title = stringResource(R.string.import_file)) {
                    SettingsItem(
                        title = stringResource(R.string.import_file_choose),
                        subtitle = stringResource(R.string.import_file_text),
                        leadingIcon = { Icon(Icons.Rounded.UploadFile, null, tint = MaterialTheme.colorScheme.secondary) },
                        onClick = { if (!busy) filePicker.launch(arrayOf("text/*", "application/*")) },
                    )
                }
            }
            item {
                Text(stringResource(R.string.import_spotify), style = MaterialTheme.typography.titleMedium)
            }
            if (!connected) {
                item {
                    val id = typedId ?: savedId
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectionContainer {
                            Text(stringResource(R.string.import_spotify_steps, SpotifyClient.REDIRECT))
                        }
                        TextButton(onClick = { openPage("https://developer.spotify.com/dashboard".toUri()) }) {
                            Text(stringResource(R.string.import_spotify_dashboard))
                        }
                        OutlinedTextField(
                            value = id,
                            onValueChange = { typedId = it.trim() },
                            label = { Text(stringResource(R.string.import_spotify_client)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(onClick = { viewModel.connect(id, ::openPage) }, enabled = id.length >= 20) {
                            Text(stringResource(R.string.import_spotify_connect))
                        }
                    }
                }
            } else {
                val found = playlists
                when {
                    loadFailed -> item {
                        Column {
                            Text(stringResource(R.string.import_spotify_refused))
                            TextButton(onClick = viewModel::reload) { Text(stringResource(R.string.import_retry)) }
                        }
                    }
                    found == null -> item { CircularProgressIndicator() }
                    found.isEmpty() -> item { Text(stringResource(R.string.import_spotify_none)) }
                    else -> {
                        items(found, key = { it.id }) { playlist ->
                            val selected = playlist.id in chosen
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(selected, role = Role.Checkbox) {
                                        chosen = if (it) chosen + playlist.id else chosen - playlist.id
                                    },
                            ) {
                                Checkbox(checked = selected, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                                Column {
                                    Text(playlist.name)
                                    Text(
                                        pluralStringResource(R.plurals.import_songs, playlist.trackCount, playlist.trackCount),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        item {
                            Button(
                                onClick = {
                                    viewModel.import(found.filter { it.id in chosen })
                                    chosen = emptySet()
                                },
                                enabled = !busy && chosen.isNotEmpty(),
                            ) { Text(stringResource(R.string.import_start)) }
                        }
                    }
                }
                item {
                    SettingsItem(
                        title = stringResource(R.string.import_spotify_disconnect),
                        subtitle = stringResource(R.string.import_spotify_disconnect_text),
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Rounded.Logout, null, tint = MaterialTheme.colorScheme.error)
                        },
                        onClick = viewModel::disconnect,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImportResult(state: PlaylistImporter.State, onCancel: () -> Unit, onClose: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (state) {
                PlaylistImporter.State.Idle -> Unit
                is PlaylistImporter.State.Working -> {
                    Text(stringResource(R.string.import_working, state.name))
                    if (state.total > 0) {
                        LinearProgressIndicator(
                            progress = { state.done / state.total.toFloat() },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text("${state.done} / ${state.total}")
                    } else {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    TextButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
                }
                is PlaylistImporter.State.Finished -> {
                    Text(pluralStringResource(R.plurals.import_done, state.imported, state.imported))
                    if (state.missing.isNotEmpty()) {
                        Text(stringResource(R.string.import_missing), style = MaterialTheme.typography.titleSmall)
                        Text(
                            state.missing.take(SHOWN_MISSING).joinToString("\n") { "${it.title} – ${it.artist}" } +
                                if (state.missing.size > SHOWN_MISSING) "\n+${state.missing.size - SHOWN_MISSING}" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    TextButton(onClick = onClose) { Text(stringResource(android.R.string.ok)) }
                }
                is PlaylistImporter.State.Failed -> {
                    Text(
                        stringResource(
                            when (state.reason) {
                                PlaylistImporter.Reason.OFFLINE -> R.string.import_offline
                                PlaylistImporter.Reason.NOT_A_PLAYLIST -> R.string.import_not_a_playlist
                                PlaylistImporter.Reason.SPOTIFY_REFUSED -> R.string.import_spotify_refused
                                PlaylistImporter.Reason.NOTHING_FOUND -> R.string.import_nothing_found
                            }
                        )
                    )
                    TextButton(onClick = onClose) { Text(stringResource(android.R.string.ok)) }
                }
            }
        }
    }
}

private const val SHOWN_MISSING = 20
