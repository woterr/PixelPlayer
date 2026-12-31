package com.theveloper.pixelplay.presentation.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.DesignEffect
import com.theveloper.pixelplay.data.preferences.NewSettings
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.viewmodel.DesignViewModel
import com.theveloper.pixelplay.presentation.viewmodel.hasNew
import com.theveloper.pixelplay.ui.effects.Ripples
import com.theveloper.pixelplay.ui.theme.AppDesign

/** A switch for every entry of [DesignEffect]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffectsScreen(onBack: () -> Unit, viewModel: DesignViewModel = hiltViewModel()) {
    val seen by viewModel.seen.collectAsStateWithLifecycle()
    val design = AppDesign.design
    DisposableEffect(Unit) { onDispose { viewModel.markSeen(NewSettings.EFFECTS) } }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.effects_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.common_back))
                    }
                },
                actions = {
                    val allOff = design.enabled.isEmpty()
                    TextButton(onClick = { viewModel.setAllEffects(allOff) }) {
                        Text(stringResource(if (allOff) R.string.effects_all_on else R.string.effects_all_off))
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
                bottom = MiniPlayerHeight + 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
            ),
        ) {
            if (design.powerSave) {
                item {
                    Text(
                        stringResource(R.string.effects_power_save),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                    )
                }
            }
            items(DesignEffect.Group.entries, key = { it.name }) { group ->
                SettingsSubsection(title = stringResource(group.title)) {
                    DesignEffect.entries.filter { it.group == group }.forEach { effect ->
                        SwitchSettingItem(
                            title = stringResource(effect.title),
                            subtitle = stringResource(effect.text),
                            checked = effect in design.enabled,
                            onCheckedChange = { on ->
                                viewModel.setEffect(effect, on)
                                // Shows what was just switched on.
                                if (on && effect == DesignEffect.RIPPLE) Ripples.start()
                            },
                            isNew = seen.hasNew(effect.id),
                        )
                    }
                }
            }
        }
    }
}
