package app.bilume.core.network

import java.security.MessageDigest

/**
 * App 端接口的 appkey 签名（PiliPlus / biliup 同款）：参数按键字典序排序，
 * 每项按 encodeURIComponent 规则编码后拼接，末尾接 appsec 再做 MD5。
 *
 * 空值按 `key=` 形式参与签名（biliup serde_urlencoded 行为），与表单编码一致。
 */
internal object AppSign {
    const val APP_KEY_ANDROID_HD = "dfca71928277209b"
    const val APP_SEC_ANDROID_HD = "b5475a8825547a4fc26c7d518eaaa02e"
    const val APP_KEY_ANDROID = "783bbb7264451d82"
    const val APP_SEC_ANDROID = "2653583c8873dea268ab9386918b1d65"

    fun sign(
        params: Map<String, String>,
        appKey: String,
        appSec: String,
        ts: Long,
    ): Map<String, String> {
        val signed = LinkedHashMap<String, String>()
        params.filterKeys { it != "sign" }.forEach { (key, value) -> signed[key] = value }
        signed["appkey"] = appKey
        signed["ts"] = ts.toString()
        val canonical = signed.keys.sorted().joinToString("&") { key ->
            "${encode(key)}=${encode(signed.getValue(key))}"
        }
        signed["sign"] = md5Hex(canonical + appSec)
        return signed
    }

    /** 与 JS encodeURIComponent 一致的编码：保留 A-Z a-z 0-9 - _ . ~，空格为 %20，十六进制大写。 */
    fun encode(value: String): String = buildString {
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt().toChar()
            if ((c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c in "-_.~") {
                append(c)
            } else {
                append('%').append("%02X".format(byte.toInt() and 0xFF))
            }
        }
    }

    private fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}
