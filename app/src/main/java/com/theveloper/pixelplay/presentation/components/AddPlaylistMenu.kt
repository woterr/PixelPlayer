package com.theveloper.pixelplay.presentation.components

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.theveloper.pixelplay.R

/** A + that opens into every way to get a new playlist. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AddPlaylistMenu(
    onNew: () -> Unit,
    onAi: () -> Unit,
    onFile: () -> Unit,
    onSpotify: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    BackHandler(open) { open = false }

    FloatingActionButtonMenu(
        expanded = open,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(checked = open, onCheckedChange = { open = it }) {
                Icon(
                    Icons.Rounded.Add,
                    contentDescription = stringResource(if (open) R.string.add_menu_close else R.string.add_menu_open),
                    modifier = Modifier
                        .animateIcon({ checkedProgress })
                        // The + turns into an x.
                        .graphicsLayer { rotationZ = checkedProgress * 135f },
                )
            }
        },
    ) {
        @Composable
        fun Entry(label: Int, icon: ImageVector, onClick: () -> Unit) = FloatingActionButtonMenuItem(
            onClick = {
                open = false
                onClick()
            },
            icon = { Icon(icon, contentDescription = null) },
            text = { Text(stringResource(label)) },
        )
        Entry(R.string.add_menu_new, Icons.AutoMirrored.Rounded.PlaylistAdd, onNew)
        Entry(R.string.add_menu_ai, Icons.Rounded.AutoAwesome, onAi)
        Entry(R.string.add_menu_file, Icons.Rounded.UploadFile, onFile)
        Entry(R.string.add_menu_spotify, Icons.Rounded.CloudDownload, onSpotify)
    }
}
