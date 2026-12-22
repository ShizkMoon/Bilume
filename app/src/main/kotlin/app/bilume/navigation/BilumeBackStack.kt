package app.bilume.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey
import app.bilume.core.navigation.BilumeRoute
import app.bilume.core.navigation.NavigationStack
import app.bilume.core.navigation.RouteCodec
import app.bilume.core.navigation.saveState

/**
 * Creates the navigation back stack and persists it across configuration changes and process
 * death with [RouteCodec] through `rememberSaveable`.
 *
 * Restored state wins over [initialStack]. Every mutation must go through the navigation stack
 * extensions in `core:navigation` so the saved snapshot stays valid.
 */
@Composable
fun rememberBilumeBackStack(initialStack: List<BilumeRoute>): NavBackStack<NavKey> {
    var savedStack by rememberSaveable { mutableStateOf("") }
    val backStack = remember {
        val restored = RouteCodec.decodeStack(savedStack)
        val start = restored
            ?: initialStack.takeIf(NavigationStack::isValid)
            ?: NavigationStack.initial()
        NavBackStack<NavKey>().apply { addAll(start) }
    }
    LaunchedEffect(backStack) {
        snapshotFlow { backStack.saveState() }.collect { encoded -> savedStack = encoded }
    }
    return backStack
}
