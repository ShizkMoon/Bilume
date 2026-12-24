@file:Suppress("UnstableApiUsage")

package app.bilume.core.player.media3

import android.net.Uri
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * 把 [app.bilume.core.player.PlayableMedia.Dash.manifestXml] 解析成可交给 Media3 的 URI。
 *
 * - 以 `<` 开头的原始 MPD 文本写入 `directory/{cacheKey}.mpd`：先写临时文件，再原子重命名；
 * - 其余内容按 URI 处理（带 scheme 直接使用，无 scheme 视为本地路径）。
 *
 * 清单只落在应用私有缓存目录，不经过网络。
 */
internal class Media3DashManifestStore(
    private val directory: File,
) {
    /**
     * 清单解析结果：URI 可直接交给播放器，原始 MPD 文本需要先落盘。
     */
    sealed interface Target {
        data class Ready(val uri: Uri) : Target
        data class WriteFile(val file: File, val xml: String) : Target
    }

    fun resolveUri(manifestXml: String, cacheKey: String): Uri =
        when (val target = inspect(manifestXml, cacheKey)) {
            is Target.Ready -> target.uri
            is Target.WriteFile -> write(target)
        }

    /**
     * 校验清单并计算落盘目标，不访问磁盘；原始 MPD 文本由调用方在后台执行 [write]。
     */
    fun inspect(manifestXml: String, cacheKey: String): Target {
        val normalized = manifestXml.replace("\uFEFF", "").trim()
        require(normalized.isNotEmpty()) { "manifestXml must not be blank" }
        if (!normalized.startsWith("<")) {
            if (!normalized.contains("://")) {
                val absoluteFile = File(normalized)
                if (absoluteFile.isAbsolute) {
                    return Target.Ready(Uri.fromFile(absoluteFile))
                }
            }
            val parsed = Uri.parse(normalized)
            if (!parsed.scheme.isNullOrBlank()) {
                return Target.Ready(parsed)
            }
            return Target.Ready(Uri.fromFile(File(directory, normalized)))
        }
        return Target.WriteFile(manifestFile(cacheKey, normalized), normalized)
    }

    fun write(target: Target.WriteFile): Uri {
        writeAtomically(target.file, target.xml.toByteArray(Charsets.UTF_8))
        return Uri.fromFile(target.file)
    }

    private fun manifestFile(cacheKey: String, manifestXml: String): File {
        val candidate = cacheKey.trim()
        val safeName = if (SAFE_KEY.matches(candidate)) {
            candidate
        } else {
            sha256(manifestXml).take(HASH_KEY_LENGTH)
        }
        return File(directory, "$safeName.mpd")
    }

    private fun writeAtomically(file: File, bytes: ByteArray) {
        val parent = file.parentFile ?: throw IOException("Manifest directory is missing")
        if (!parent.exists() && !parent.mkdirs()) {
            throw IOException("Cannot create manifest directory")
        }
        if (file.isFile && file.length() == bytes.size.toLong() &&
            file.readBytes().contentEquals(bytes)
        ) {
            return
        }
        val temp = File.createTempFile(TEMP_PREFIX, TEMP_SUFFIX, parent)
        try {
            temp.writeBytes(bytes)
            val target = file.toPath()
            val source = temp.toPath()
            try {
                Files.move(
                    source,
                    target,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temp.exists()) {
                temp.delete()
            }
        }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
    }

    private companion object {
        val SAFE_KEY = Regex("[A-Za-z0-9_-]{1,64}")
        const val HASH_KEY_LENGTH = 24
        const val TEMP_PREFIX = "manifest-"
        const val TEMP_SUFFIX = ".tmp"
    }
}
