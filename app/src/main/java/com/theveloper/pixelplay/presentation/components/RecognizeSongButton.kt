package com.theveloper.pixelplay.presentation.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.theveloper.pixelplay.R

/** Hands over to an installed recognizer, as there is no free recognition service to build in. */
@Composable
fun RecognizeSongButton() {
    val context = LocalContext.current
    FilledTonalIconButton(onClick = { recognizeSong(context) }) {
        Icon(Icons.Rounded.GraphicEq, contentDescription = stringResource(R.string.recognize_action))
    }
}

private fun recognizeSong(context: Context) {
    val recognizers = listOfNotNull(
        Intent("com.google.android.googlequicksearchbox.MUSIC_SEARCH"),
        context.packageManager.getLaunchIntentForPackage("com.shazam.android"),
    )
    for (intent in recognizers) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: ActivityNotFoundException) {
            // Try the next one.
        } catch (_: SecurityException) {
            // Installed, but not open to other apps.
        }
    }
    Toast.makeText(context, R.string.recognize_missing, Toast.LENGTH_LONG).show()
}
