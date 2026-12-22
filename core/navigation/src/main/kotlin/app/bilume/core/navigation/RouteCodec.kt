package app.bilume.core.navigation

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Serializes individual routes and full back stacks to a compact JSON form.
 *
 * The discriminator is the stable [RouteKeys] value, never a class name, so persisted state and
 * deep-link hand-offs survive class or package renames. Decoding is strict and returns `null` for
 * malformed or malicious input.
 */
object RouteCodec {
    private const val CLASS_DISCRIMINATOR = "type"
    private const val MAX_NESTED_RETURN_TO_DEPTH = 2

    private val json = Json {
        classDiscriminator = CLASS_DISCRIMINATOR
        encodeDefaults = false
        explicitNulls = false
        ignoreUnknownKeys = false
        isLenient = false
        coerceInputValues = false
        allowSpecialFloatingPointValues = false
    }

    fun encode(route: BilumeRoute): String {
        require(validateRoute(route, depth = 0)) { "Route is not valid for encoding: $route" }
        return json.encodeToString(BilumeRoute.serializer(), route)
    }

    fun decode(encoded: String): BilumeRoute? = decodeInternal(encoded, depth = 0)

    fun encodeStack(stack: List<BilumeRoute>): String {
        require(NavigationStack.isValid(stack)) { "Back stack must start with a root route and contain no other roots" }
        require(stack.all { validateRoute(it, depth = 0) }) { "Back stack contains an invalid route" }
        return json.encodeToString(ListSerializer(BilumeRoute.serializer()), stack)
    }

    fun decodeStack(encoded: String): List<BilumeRoute>? {
        if (encoded.isEmpty() || encoded.length > RouteValidation.MAX_STACK_LENGTH) return null
        val stack = try {
            json.decodeFromString(ListSerializer(BilumeRoute.serializer()), encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (!NavigationStack.isValid(stack)) return null
        if (stack.any { !validateRoute(it, depth = 0) }) return null
        return stack
    }

    private fun decodeInternal(encoded: String, depth: Int): BilumeRoute? {
        if (encoded.isEmpty() || encoded.length > RouteValidation.MAX_ROUTE_LENGTH) return null
        val route = try {
            json.decodeFromString(BilumeRoute.serializer(), encoded)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (!validateRoute(route, depth)) return null
        return route
    }

    private fun validateRoute(route: BilumeRoute, depth: Int): Boolean = when (route) {
        is LoginRoute -> route.returnTo == null || isValidReturnTo(route.returnTo, depth)
        else -> true
    }

    private fun isValidReturnTo(returnTo: String, depth: Int): Boolean {
        if (returnTo.isEmpty() || returnTo.length > RouteValidation.MAX_RETURN_TO_LENGTH) return false
        if (returnTo.any { it.isISOControl() }) return false
        if (returnTo.contains("://") || returnTo.contains("//")) return false
        if (returnTo in RouteKeys.ALL) return returnTo != RouteKeys.LOGIN
        if (depth >= MAX_NESTED_RETURN_TO_DEPTH || !returnTo.startsWith("{")) return false
        val nested = decodeInternal(returnTo, depth + 1) ?: return false
        return nested !is LoginRoute
    }
}
