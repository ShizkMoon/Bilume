package app.bilume.core.network

import java.security.MessageDigest

/**
 * WBI 签名 key（来自 nav 的 `data.wbi_img.img_url/sub_url`，取最后一段文件名并去扩展名）。
 */
data class WbiKeys(
    val imgKey: String,
    val subKey: String,
    val fetchedAtEpochMs: Long = 0L,
) {
    /**
     * 缓存是否在有效期内（默认 24h，docs/technical-design.md §5.1）。
     * 过期 key 仍可用于签名，但调用方应后台刷新 nav。
     */
    fun isFresh(nowMs: Long, maxAgeMs: Long = ProtocolConfig.WBI_KEY_TTL_MS): Boolean =
        fetchedAtEpochMs > 0L && nowMs >= fetchedAtEpochMs && nowMs - fetchedAtEpochMs <= maxAgeMs
}

/**
 * WBI key 缓存契约；core:datastore 可提供持久化实现，内存实现供测试/进程内使用。
 */
interface WbiKeyStore {
    fun get(): WbiKeys?

    fun save(keys: WbiKeys)

    fun clear()
}

class InMemoryWbiKeyStore(initial: WbiKeys? = null) : WbiKeyStore {
    @Volatile
    private var keys: WbiKeys? = initial

    override fun get(): WbiKeys? = keys

    override fun save(keys: WbiKeys) {
        this.keys = keys
    }

    override fun clear() {
        keys = null
    }
}

/**
 * WBI 签名实现（docs/technical-design.md §5.1、docs/bilibili-client-research.md §5.2）。
 *
 * 流程：追加 `wts` → 过滤 `!'()*` → 按 key 升序 → RFC3986 百分号编码（空格为 `%20`）→
 * 拼接 query → `w_rid = md5(query + mixinKey)` 小写 → 追加 `w_rid`。
 */
class WbiSigner(
    private val keyStore: WbiKeyStore,
) {
    /**
     * 用 [keyStore] 当前缓存的 key 签名；没有缓存 key 时返回 null，调用方应先刷新 nav。
     */
    fun sign(url: String, params: Map<String, String>, wtsEpochSeconds: Long): String? {
        val keys = keyStore.get() ?: return null
        return sign(url, params, wtsEpochSeconds, keys)
    }

    companion object {
        private const val FILTERED_CHARS = "!'()*"

        /**
         * 用 64 项重排表重排 `imgKey + subKey`，取前 32 位。
         */
        fun mixinKey(imgKey: String, subKey: String): String {
            val raw = imgKey + subKey
            val table = ProtocolConfig.WBI_MIXIN_KEY_ENC_TAB
            return buildString(32) {
                for (index in 0 until 32) {
                    val sourceIndex = table[index]
                    if (sourceIndex < raw.length) append(raw[sourceIndex])
                }
            }
        }

        /**
         * 对 [url] 与 [params] 生成带 `wts`、`w_rid` 的完整 URL。
         *
         * [url] 应为不含 query 的端点地址；已存在的 query 不受支持。
         */
        fun sign(
            url: String,
            params: Map<String, String>,
            wtsEpochSeconds: Long,
            keys: WbiKeys,
        ): String {
            val signedQuery = signQuery(params, wtsEpochSeconds, keys)
            val separator = if (url.contains('?')) "&" else "?"
            return url + separator + signedQuery
        }

        /**
         * 返回 `...&wts=...&w_rid=...` 形式的签名 query（不含前导 `?`）。
         */
        fun signQuery(params: Map<String, String>, wtsEpochSeconds: Long, keys: WbiKeys): String {
            val filtered = LinkedHashMap<String, String>(params.size + 1)
            for ((key, value) in params) {
                if (key == "w_rid" || key == "wts") continue
                filtered[key] = filterChars(value)
            }
            filtered["wts"] = wtsEpochSeconds.toString()

            val query = filtered.keys.sorted()
                .joinToString("&") { key ->
                    percentEncode(key) + "=" + percentEncode(filtered.getValue(key))
                }
            val wRid = md5Hex(query + mixinKey(keys.imgKey, keys.subKey))
            return "$query&w_rid=$wRid"
        }

        fun filterChars(value: String): String = value.filterNot { it in FILTERED_CHARS }

        /**
         * RFC3986 百分号编码：仅保留 `A-Z a-z 0-9 - . _ ~`，其余字节编码为大写十六进制。
         */
        fun percentEncode(value: String): String {
            val bytes = value.toByteArray(Charsets.UTF_8)
            val out = StringBuilder(bytes.size * 3)
            for (byte in bytes) {
                val unsigned = byte.toInt() and 0xFF
                val char = unsigned.toChar()
                if (unsigned < 0x80 && (char.isLetterOrDigit() || char == '-' || char == '.' || char == '_' || char == '~')) {
                    out.append(char)
                } else {
                    out.append('%')
                    out.append(HEX_UPPER[unsigned shr 4])
                    out.append(HEX_UPPER[unsigned and 0x0F])
                }
            }
            return out.toString()
        }

        internal fun md5Hex(text: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(text.toByteArray(Charsets.UTF_8))
            val out = StringBuilder(digest.size * 2)
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                out.append(HEX[value shr 4]).append(HEX[value and 0x0F])
            }
            return out.toString()
        }

        private const val HEX = "0123456789abcdef"
        private const val HEX_UPPER = "0123456789ABCDEF"
    }
}

/**
 * 从 `https://i0.hdslb.com/bfs/wbi/<key>.png` 提取 `<key>`。
 */
internal fun extractWbiKey(url: String): String? {
    val fileName = url.substringBefore('?').substringAfterLast('/', "")
    if (fileName.isBlank()) return null
    return fileName.substringBeforeLast('.', fileName).ifBlank { null }
}
