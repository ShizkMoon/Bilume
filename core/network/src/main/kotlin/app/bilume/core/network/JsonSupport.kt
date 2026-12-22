package app.bilume.core.network

import app.bilume.core.common.AppError
import app.bilume.core.common.AppResult
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * 宽容 JSON 配置：未知字段忽略，容忍字符串/数字混用；异构结构由 JsonObject 分派。
 */
internal val BiliJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    coerceInputValues = true
}

internal fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

internal fun JsonElement?.asArrayOrNull(): JsonArray? = this as? JsonArray

internal fun JsonElement?.asStringOrNull(): String? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return primitive.content
}

internal fun JsonElement?.asLongOrNull(): Long? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    val content = primitive.content
    content.toLongOrNull()?.let { return it }
    content.toDoubleOrNull()?.let { return it.toLong() }
    return null
}

internal fun JsonElement?.asIntOrNull(): Int? = asLongOrNull()?.toInt()

internal fun JsonElement?.asBooleanOrNull(): Boolean? {
    val primitive = this as? JsonPrimitive ?: return null
    if (primitive is JsonNull) return null
    return when (primitive.content.lowercase()) {
        "true", "1" -> true
        "false", "0" -> false
        else -> null
    }
}

internal fun JsonObject.stringOrNull(name: String): String? = this[name].asStringOrNull()

internal fun JsonObject.string(name: String, default: String = ""): String = stringOrNull(name) ?: default

internal fun JsonObject.intOrNull(name: String): Int? = this[name].asIntOrNull()

internal fun JsonObject.int(name: String, default: Int = 0): Int = intOrNull(name) ?: default

internal fun JsonObject.longOrNull(name: String): Long? = this[name].asLongOrNull()

internal fun JsonObject.long(name: String, default: Long = 0L): Long = longOrNull(name) ?: default

internal fun JsonObject.doubleOrNull(name: String): Double? = this[name].asStringOrNull()?.toDoubleOrNull()

internal fun JsonObject.boolOrNull(name: String): Boolean? = this[name].asBooleanOrNull()

internal fun JsonObject.bool(name: String, default: Boolean = false): Boolean = boolOrNull(name) ?: default

internal fun JsonObject.obj(name: String): JsonObject? = this[name].asObjectOrNull()

internal fun JsonObject.arrayOrNull(name: String): JsonArray? = this[name].asArrayOrNull()

internal fun JsonObject.objects(name: String): List<JsonObject> =
    arrayOrNull(name)?.mapNotNull { it as? JsonObject } ?: emptyList()

internal fun JsonObject.strings(name: String): List<String> =
    arrayOrNull(name)?.mapNotNull { it.asStringOrNull() } ?: emptyList()

internal fun JsonObject.ints(name: String): List<Int> =
    arrayOrNull(name)?.mapNotNull { it.asIntOrNull() } ?: emptyList()

internal fun JsonObject.longs(name: String): List<Long> =
    arrayOrNull(name)?.mapNotNull { it.asLongOrNull() } ?: emptyList()

/**
 * 统一响应壳：`{ "code": 0, "message": "0", "ttl": 1, "data": {...} }`，
 * PGC 等少数接口使用 `result`；未知字段全部忽略。
 */
internal data class BiliEnvelope(
    val code: Int,
    val message: String,
    val ttl: Int? = null,
    val data: JsonElement? = null,
    val result: JsonElement? = null,
) {
    val payload: JsonElement?
        get() = data ?: result

    val payloadObject: JsonObject?
        get() = payload as? JsonObject
}

internal object BiliEnvelopeParser {
    fun parse(text: String, path: String): AppResult<BiliEnvelope> {
        if (text.isBlank()) {
            return AppResult.Failure(AppError.Parse(path, "响应体为空"))
        }
        return try {
            val root = BiliJson.parseToJsonElement(text) as? JsonObject
                ?: return AppResult.Failure(AppError.Parse(path, "响应体不是 JSON 对象"))
            val code = root.intOrNull("code")
                ?: return AppResult.Failure(AppError.Parse(path, "响应缺少 code"))
            AppResult.Success(
                BiliEnvelope(
                    code = code,
                    message = root.string("message"),
                    ttl = root.intOrNull("ttl"),
                    data = root["data"]?.takeUnless { it is JsonNull },
                    result = root["result"]?.takeUnless { it is JsonNull },
                ),
            )
        } catch (t: Throwable) {
            AppResult.Failure(AppError.Parse(path, t.message ?: t::class.simpleName.orEmpty()))
        }
    }
}
