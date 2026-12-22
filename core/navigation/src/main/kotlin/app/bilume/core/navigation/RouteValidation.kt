package app.bilume.core.navigation

internal object RouteValidation {
    const val MAX_ROUTE_LENGTH = 2_048
    const val MAX_STACK_LENGTH = 65_536
    const val MAX_RETURN_TO_LENGTH = 1_024
    const val MAX_ROUTE_ID_LENGTH = 128

    val BVID_REGEX = Regex("^BV[0-9A-Za-z]{10}$")

    /** Route identifiers must already be trimmed, non-empty, bounded and free of whitespace/control characters. */
    fun isValidRouteId(value: String): Boolean =
        value.isNotEmpty() &&
            value.length <= MAX_ROUTE_ID_LENGTH &&
            value == value.trim() &&
            value.none { it.isISOControl() || it.isWhitespace() }
}
