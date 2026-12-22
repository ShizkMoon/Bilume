package app.bilume.core.navigation

import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavKey

/**
 * Pure back-stack rules shared by the app shell and unit tests.
 *
 * Invariants:
 * - A stack is never empty and always starts with a root destination.
 * - Root destinations only appear at index 0.
 * - Switching roots clears every secondary destination.
 * - Popping never removes the root destination.
 */
object NavigationStack {
    const val MAX_DEPTH: Int = 32

    fun initial(destination: NavigationDestination = NavigationDestination.DEFAULT): List<BilumeRoute> =
        listOf(destination.route)

    fun isRoot(route: BilumeRoute): Boolean = NavigationDestination.fromRoute(route) != null

    fun isValid(stack: List<BilumeRoute>): Boolean {
        if (stack.isEmpty() || stack.size > MAX_DEPTH) return false
        if (!isRoot(stack.first())) return false
        return stack.subList(1, stack.size).none(::isRoot)
    }

    fun switchRoot(
        current: List<BilumeRoute>,
        destination: NavigationDestination,
    ): List<BilumeRoute> = listOf(destination.route)

    fun switchRoot(destination: NavigationDestination): List<BilumeRoute> = listOf(destination.route)

    fun navigate(stack: List<BilumeRoute>, route: BilumeRoute): List<BilumeRoute> {
        val destination = NavigationDestination.fromRoute(route)
        if (destination != null) return switchRoot(stack, destination)
        val current = sanitize(stack)
        if (current.last() == route) return current
        if (current.size >= MAX_DEPTH) return current
        return current + route
    }

    fun pop(stack: List<BilumeRoute>): List<BilumeRoute> {
        val current = sanitize(stack)
        if (current.size <= 1) return current
        return current.dropLast(1)
    }

    fun popToRoot(stack: List<BilumeRoute>): List<BilumeRoute> = sanitize(stack).take(1)

    fun restoreOrInitial(
        encoded: String?,
        destination: NavigationDestination = NavigationDestination.DEFAULT,
    ): List<BilumeRoute> = RouteCodec.decodeStack(encoded.orEmpty()) ?: initial(destination)

    private fun sanitize(stack: List<BilumeRoute>): List<BilumeRoute> {
        if (stack.isEmpty()) return initial()
        val root = NavigationDestination.fromRoute(stack.first()) ?: return initial()
        val result = ArrayList<BilumeRoute>(minOf(stack.size, MAX_DEPTH))
        result += root.route
        for (index in 1 until stack.size) {
            if (result.size >= MAX_DEPTH) break
            val route = stack[index]
            if (isRoot(route)) break
            result += route
        }
        return result
    }
}

/** Snapshot of the stack as [BilumeRoute] values. Unknown NavKeys fail loudly instead of vanishing. */
fun NavBackStack<NavKey>.bilumeRoutes(): List<BilumeRoute> =
    map { key ->
        key as? BilumeRoute
            ?: throw IllegalArgumentException("Unsupported navigation key: ${key::class.qualifiedName}")
    }

/** Navigates using the same rules as [NavigationStack.navigate]. */
fun NavBackStack<NavKey>.navigate(route: BilumeRoute) {
    replaceAll(NavigationStack.navigate(bilumeRoutes(), route))
}

/** Switches the root destination and clears secondary destinations. */
fun NavBackStack<NavKey>.switchRoot(destination: NavigationDestination) {
    replaceAll(NavigationStack.switchRoot(bilumeRoutes(), destination))
}

/** Pops one destination unless only the root remains. Returns `true` when the stack changed. */
fun NavBackStack<NavKey>.popOrStay(): Boolean {
    val current = bilumeRoutes()
    val next = NavigationStack.pop(current)
    if (next == current) return false
    replaceAll(next)
    return true
}

/** Serializes the stack with [RouteCodec] for `rememberSaveable` or a `SavedStateHandle`. */
fun NavBackStack<NavKey>.saveState(): String = RouteCodec.encodeStack(bilumeRoutes())

/**
 * Restores a saved stack. Invalid or missing state is ignored and the current stack is kept.
 *
 * @return `true` when the stack was replaced.
 */
fun NavBackStack<NavKey>.restoreState(encoded: String?): Boolean {
    val restored = RouteCodec.decodeStack(encoded.orEmpty()) ?: return false
    replaceAll(restored)
    return true
}

private fun NavBackStack<NavKey>.replaceAll(routes: List<BilumeRoute>) {
    clear()
    addAll(routes)
}
