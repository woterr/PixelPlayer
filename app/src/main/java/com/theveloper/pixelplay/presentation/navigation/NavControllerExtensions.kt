package com.theveloper.pixelplay.presentation.navigation

import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder

private fun NavController.isReadyForNavigation(): Boolean {
    return runCatching {
        // We allow navigation if the current entry is at least STARTED.
        // This is safer than strictly RESUMED as transitions can sometimes delay RESUMED state.
        currentBackStackEntry?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true
    }.getOrDefault(false)
}

/**
 * Whether [route] is the page shown now, but for something else, like another artist. Single top
 * would then keep the page and what it had loaded.
 */
private fun NavController.opensAnother(route: String): Boolean {
    val entry = currentBackStackEntry ?: return false
    val pattern = entry.destination.route?.takeIf { '{' in it } ?: return false
    val arguments = entry.arguments ?: return false
    val shown = Regex("""\{(\w+)\}""").findAll(pattern.substringBefore('?')).mapNotNull { arguments.getString(it.groupValues[1]) }
    val filled = shown.fold(pattern.substringBefore('?')) { path, value -> path.replaceFirst(Regex("""\{\w+\}"""), Regex.escapeReplacement(value)) }
    return Uri.decode(route.substringBefore('?')) != Uri.decode(filled) || '?' in route
}

fun NavController.navigateSafely(route: String): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = !opensAnother(route)
    }
    return true
}

fun NavController.navigateSafely(
    route: String,
    builder: NavOptionsBuilder.() -> Unit
): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = !opensAnother(route)
        builder()
    }
    return true
}

fun NavController.navigateSafelyReplacing(
    route: String,
    patternToPop: String,
    builder: NavOptionsBuilder.() -> Unit = {}
): Boolean {
    if (!isReadyForNavigation()) return false
    navigate(route) {
        launchSingleTop = false
        popUpTo(patternToPop) {
            inclusive = true
        }
        builder()
    }
    return true
}

fun NavController.navigateToTopLevelSafely(route: String): Boolean {
    val startDestinationId = runCatching { graph.startDestinationId }.getOrNull() ?: return false
    navigate(route) {
        popUpTo(startDestinationId) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
    return true
}
