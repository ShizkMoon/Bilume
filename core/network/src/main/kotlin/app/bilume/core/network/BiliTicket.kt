package app.bilume.core.network

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * bili_ticket 签名与解析工具（docs/technical-design.md §5.1 启动引导、
 * docs/bilibili-client-research.md §5.2）。
 *
 * 参数：`key_id=ec02`、`hexsign=HMAC-SHA256("XgwSnGZ1p", "ts"+ts)`、
 * `context[ts]=ts`、`csrf`（游客为空）。返回值的 ttl 为 3 天。
 */
object BiliTicket {
    fun hexSign(tsEpochSeconds: Long): String =
        hmacSha256Hex(ProtocolConfig.BILI_TICKET_HMAC_SECRET, "ts$tsEpochSeconds")

    fun params(tsEpochSeconds: Long, csrf: String = ""): Map<String, String> = linkedMapOf(
        "key_id" to ProtocolConfig.BILI_TICKET_KEY_ID,
        "hexsign" to hexSign(tsEpochSeconds),
        "context[ts]" to tsEpochSeconds.toString(),
        "csrf" to csrf,
    )

    fun hmacSha256Hex(secret: String, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(message.toByteArray(Charsets.UTF_8)).toHex()
    }

    internal fun parsePayload(payload: JsonElement?): BiliTicketResult? {
        val obj = payload as? JsonObject ?: return null
        val ticket = obj.stringOrNull("ticket") ?: return null
        val nav = obj.obj("nav")
        return BiliTicketResult(
            ticket = ticket,
            createdAtSec = obj.longOrNull("created_at"),
            ttlSec = obj.longOrNull("ttl"),
            navImgKey = nav?.stringOrNull("img")?.let(::extractWbiKey),
            navSubKey = nav?.stringOrNull("sub")?.let(::extractWbiKey),
        )
    }
}

internal fun ByteArray.toHex(): String {
    val out = StringBuilder(size * 2)
    for (byte in this) {
        val value = byte.toInt() and 0xFF
        out.append(HEX_CHARS[value shr 4]).append(HEX_CHARS[value and 0x0F])
    }
    return out.toString()
}

private const val HEX_CHARS = "0123456789abcdef"
