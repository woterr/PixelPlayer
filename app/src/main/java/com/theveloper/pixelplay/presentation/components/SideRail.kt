package com.theveloper.pixelplay.presentation.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.automirrored.rounded.MenuOpen
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.material3.rememberWideNavigationRailState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import com.theveloper.pixelplay.BottomNavItem
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.navigation.navigateToTopLevelSafely
import kotlinx.coroutines.launch

/** The tabs on the left edge, for wide screens. Its button shows or hides the names beside the icons. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SideRail(
    navController: NavHostController,
    items: List<BottomNavItem>,
    currentRoute: String?,
    onSearchAgain: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state = rememberWideNavigationRailState()
    val scope = rememberCoroutineScope()
    val expanded = state.targetValue == WideNavigationRailValue.Expanded
    WideNavigationRail(
        modifier = modifier,
        state = state,
        header = {
            IconButton(onClick = { scope.launch { state.toggle() } }) {
                Icon(
                    if (expanded) Icons.AutoMirrored.Rounded.MenuOpen else Icons.Rounded.Menu,
                    contentDescription = stringResource(R.string.side_rail_toggle),
                )
            }
        },
    ) {
        items.forEach { item ->
            val selected = currentRoute == item.screen.route
            WideNavigationRailItem(
                railExpanded = expanded,
                selected = selected,
                onClick = {
                    when {
                        !selected -> navController.navigateToTopLevelSafely(item.screen.route)
                        item.screen.route == Screen.Search.route -> onSearchAgain()
                    }
                },
                icon = {
                    Icon(
                        painterResource(item.selectedIconResId?.takeIf { selected && it != 0 } ?: item.iconResId),
                        contentDescription = null,
                    )
                },
                label = { Text(stringResource(item.labelResId)) },
            )
        }
    }
}
