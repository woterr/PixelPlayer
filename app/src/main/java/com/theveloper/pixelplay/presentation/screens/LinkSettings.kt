package com.theveloper.pixelplay.presentation.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.theveloper.pixelplay.R

/**
 * Since Android 12 a web link only opens in an app that owns the website, unless the user allows
 * another one on a system page. An app cannot do that by itself; this row leads there.
 */
@Composable
internal fun YouTubeLinkSetting(isNew: Boolean) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
    val context = LocalContext.current
    var opensLinks by remember { mutableStateOf(opensYouTubeLinks(context)) }
    LifecycleResumeEffect(Unit) {
        opensLinks = opensYouTubeLinks(context)
        onPauseOrDispose { }
    }
    SettingsItem(
        title = stringResource(R.string.link_open_here_title),
        subtitle = stringResource(if (opensLinks) R.string.link_open_here_on else R.string.link_open_here_off),
        leadingIcon = { Icon(Icons.Rounded.Link, null, tint = MaterialTheme.colorScheme.secondary) },
        isNew = isNew,
        onClick = {
            val app = "package:${context.packageName}".toUri()
            try {
                context.startActivity(Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, app))
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
            }
        },
    )
}

@RequiresApi(Build.VERSION_CODES.S)
private fun opensYouTubeLinks(context: Context): Boolean {
    val state = context.getSystemService(DomainVerificationManager::class.java)
        ?.getDomainVerificationUserState(context.packageName) ?: return false
    return state.isLinkHandlingAllowed &&
        state.hostToStateMap["music.youtube.com"].let {
            it == DomainVerificationUserState.DOMAIN_STATE_SELECTED || it == DomainVerificationUserState.DOMAIN_STATE_VERIFIED
        }
}
