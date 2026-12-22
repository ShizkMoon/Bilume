package app.bilume.core.data.support

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import app.bilume.core.common.DispatcherProvider
import app.bilume.core.datastore.AppPreferences
import app.bilume.core.datastore.SettingsRepository
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal val dataJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

internal fun parseJsonObject(text: String): JsonObject? = try {
    dataJson.parseToJsonElement(text) as? JsonObject
} catch (_: Exception) {
    null
}

internal fun JsonObject.stringOrNull(key: String): String? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    if (!primitive.isString) return null
    return primitive.content
}

internal fun JsonObject.stringOr(key: String, default: String = ""): String = stringOrNull(key) ?: default

internal fun JsonObject.longOrNull(key: String): Long? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return primitive.content.toLongOrNull()
    return primitive.longOrNull
}

internal fun JsonObject.longOr(key: String, default: Long = 0L): Long = longOrNull(key) ?: default

internal fun JsonObject.intOr(key: String, default: Int = 0): Int = longOrNull(key)?.toInt() ?: default

internal fun JsonObject.boolOr(key: String, default: Boolean = false): Boolean {
    val element = this[key] ?: return default
    if (element is JsonNull) return default
    val primitive = element as? JsonPrimitive ?: return default
    return primitive.booleanOrNull ?: default
}

internal fun JsonObject.doubleOrNull(key: String): Double? {
    val element = this[key] ?: return null
    if (element is JsonNull) return null
    val primitive = element as? JsonPrimitive ?: return null
    if (primitive.isString) return primitive.content.toDoubleOrNull()
    return primitive.doubleOrNull
}

internal fun JsonObject.objOrNull(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.arrOrNull(key: String): JsonArray? = this[key] as? JsonArray

internal fun JsonObject.objOrEmpty(key: String): JsonObject = objOrNull(key) ?: JsonObject(emptyMap())

internal fun JsonObject.arrOrEmpty(key: String): JsonArray = arrOrNull(key) ?: JsonArray(emptyList())

internal fun JsonObject.intList(key: String): List<Int> =
    arrOrEmpty(key).mapNotNull { (it as? JsonPrimitive)?.content?.toIntOrNull() }

internal fun JsonObject.stringList(key: String): List<String> =
    arrOrEmpty(key).mapNotNull { element ->
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
    }

internal fun JsonElement.asStringOrNull(): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/**
 * 读取设置；未注入 [SettingsRepository] 或读取失败时回退产品默认值。
 */
internal suspend fun SettingsRepository?.currentOrDefault(): AppPreferences = try {
    this?.current() ?: AppPreferences()
} catch (cancellation: kotlinx.coroutines.CancellationException) {
    throw cancellation
} catch (_: Exception) {
    AppPreferences()
}

internal suspend fun <T> withIo(
    dispatcherProvider: DispatcherProvider,
    block: suspend () -> AppResult<T>,
): AppResult<T> = kotlinx.coroutines.withContext(dispatcherProvider.io) { block() }

internal fun unsupportedEndpoint(message: String): AppError =
    AppError.Api(code = -1, message = message, kind = app.bilume.core.common.ApiErrorKind.Unknown)
