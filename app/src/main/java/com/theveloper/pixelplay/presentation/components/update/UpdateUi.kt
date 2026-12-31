package com.theveloper.pixelplay.presentation.components.update

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import com.theveloper.pixelplay.ui.theme.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.BuildConfig
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.update.AppUpdate
import com.theveloper.pixelplay.data.update.AppUpdater
import com.theveloper.pixelplay.data.update.UpdateState
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class UpdateViewModel @Inject constructor(val updater: AppUpdater) : ViewModel() {
    val automatic = updater.automatic.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    fun check() {
        viewModelScope.launch { updater.check() }
    }

    fun setAutomatic(on: Boolean) {
        viewModelScope.launch { updater.setAutomatic(on) }
    }
}

/** Checks when the app opens and offers a new version once per launch. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdatePrompt(viewModel: UpdateViewModel = hiltViewModel()) {
    if (!viewModel.updater.isSupported) return
    val state by viewModel.updater.state.collectAsStateWithLifecycle()
    var dismissed by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        if (viewModel.updater.state.value == UpdateState.Unknown) viewModel.check()
    }
    val update = state.update ?: return
    if (dismissed == update.versionCode) return

    ModalBottomSheet(
        onDismissRequest = { dismissed = update.versionCode },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                stringResource(R.string.update_available_title, update.versionName),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
            if (update.notes.isNotBlank()) Text(update.notes, style = MaterialTheme.typography.bodyMedium)
            Progress(state)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { dismissed = update.versionCode }) { Text(stringResource(R.string.update_later)) }
                InstallButton(state, update, viewModel.updater)
            }
        }
    }
}

/** The update section at the top of Settings. */
@Composable
fun UpdateCard(modifier: Modifier = Modifier, viewModel: UpdateViewModel = hiltViewModel()) {
    if (!viewModel.updater.isSupported) return
    val state by viewModel.updater.state.collectAsStateWithLifecycle()
    val automatic by viewModel.automatic.collectAsStateWithLifecycle()
    val update = state.update
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = if (update != null) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Rounded.SystemUpdate, contentDescription = null)
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (update != null) stringResource(R.string.update_available_title, update.versionName)
                        else stringResource(R.string.update_section),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = when (state) {
                            UpdateState.Checking -> stringResource(R.string.update_checking)
                            UpdateState.UpToDate -> stringResource(R.string.update_latest, BuildConfig.VERSION_NAME)
                            is UpdateState.Failed -> stringResource(
                                if (update == null) R.string.update_check_failed else R.string.update_failed
                            )
                            else -> stringResource(R.string.update_installed_version, BuildConfig.VERSION_NAME)
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                if (update != null) InstallButton(state, update, viewModel.updater)
                else FilledTonalButton(onClick = viewModel::check, enabled = state != UpdateState.Checking) {
                    Text(stringResource(R.string.update_check))
                }
            }
            Progress(state)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.update_automatic), style = MaterialTheme.typography.bodyLarge)
                    Text(stringResource(R.string.update_automatic_text), style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = automatic, onCheckedChange = viewModel::setAutomatic)
            }
        }
    }
}

private val UpdateState.update: AppUpdate?
    get() = when (this) {
        is UpdateState.Available -> update
        is UpdateState.Downloading -> update
        is UpdateState.Installing -> update
        is UpdateState.Failed -> update
        else -> null
    }

@Composable
private fun Progress(state: UpdateState) {
    if (state is UpdateState.Downloading) {
        LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun InstallButton(state: UpdateState, update: AppUpdate, updater: AppUpdater) {
    val context = LocalContext.current
    // Android wants the one-time "install apps" permission first; the update goes on after it.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (updater.canInstall()) updater.start(update)
    }
    Button(
        enabled = state is UpdateState.Available || state is UpdateState.Failed,
        onClick = {
            if (updater.canInstall()) updater.start(update)
            else permission.launch(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())
            )
        },
    ) {
        Text(
            when (state) {
                is UpdateState.Downloading -> stringResource(R.string.update_downloading, (state.progress * 100).toInt())
                is UpdateState.Installing -> stringResource(R.string.update_installing)
                is UpdateState.Failed -> stringResource(R.string.search_try_again)
                else -> stringResource(R.string.update_now)
            }
        )
    }
}
