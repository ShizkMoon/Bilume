package app.bilume.core.offline

import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** 持久化的下载元数据：不包含易变的进度/状态，这些以 Media3 下载索引为准。 */
data class DownloadMetadata(
    val id: String,
    val bvid: String,
    val cid: Long,
    val qn: Int,
    val title: String,
    val coverUrl: String,
    val upName: String,
    val page: Int,
    val pageTitle: String,
    val durationMs: Long,
    val estimatedBytes: Long,
    val requestUri: String,
    val mimeType: String,
    val manifestPath: String?,
    val createdAtMs: Long,
)

/**
 * 下载元数据 JSON 存储：写入采用临时文件 + 原子替换，损坏文件按空列表处理避免崩溃。
 */
class DownloadRecordStore(private val file: File) {
    private val lock = Any()

    fun read(): List<DownloadMetadata> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        try {
            val root = json.parseToJsonElement(file.readText(Charsets.UTF_8)).jsonObject
            val items = root["items"] as? JsonArray ?: return emptyList()
            items.mapNotNull { element -> (element as? JsonObject)?.let(::decodeItem) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun write(items: List<DownloadMetadata>): Boolean = synchronized(lock) {
        try {
            val parent = file.parentFile
            if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
                return false
            }
            val root = buildJsonObject {
                put("version", 1)
                put(
                    "items",
                    buildJsonArray {
                        items.forEach { item -> add(encodeItem(item)) }
                    },
                )
            }
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.encodeToString(JsonObject.serializer(), root), Charsets.UTF_8)
            try {
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            true
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun upsert(item: DownloadMetadata): Boolean {
        val current = read().toMutableList()
        val index = current.indexOfFirst { it.id == item.id }
        if (index >= 0) {
            current[index] = item
        } else {
            current.add(item)
        }
        return write(current)
    }

    fun remove(id: String): Boolean {
        val current = read()
        val next = current.filterNot { it.id == id }
        if (next.size == current.size) return true
        return write(next)
    }

    private fun encodeItem(item: DownloadMetadata): JsonObject = buildJsonObject {
        put("id", item.id)
        put("bvid", item.bvid)
        put("cid", item.cid)
        put("qn", item.qn)
        put("title", item.title)
        put("coverUrl", item.coverUrl)
        put("upName", item.upName)
        put("page", item.page)
        put("pageTitle", item.pageTitle)
        put("durationMs", item.durationMs)
        put("estimatedBytes", item.estimatedBytes)
        put("requestUri", item.requestUri)
        put("mimeType", item.mimeType)
        put("manifestPath", item.manifestPath)
        put("createdAtMs", item.createdAtMs)
    }

    private fun decodeItem(element: JsonObject): DownloadMetadata? {
        val id = element["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: return null
        val bvid = element["bvid"]?.jsonPrimitive?.contentOrNull ?: return null
        val cid = element["cid"]?.jsonPrimitive?.longOrNull ?: return null
        val qn = element["qn"]?.jsonPrimitive?.intOrNull ?: return null
        val uri = element["requestUri"]?.jsonPrimitive?.contentOrNull ?: return null
        val mime = element["mimeType"]?.jsonPrimitive?.contentOrNull ?: return null
        return DownloadMetadata(
            id = id,
            bvid = bvid,
            cid = cid,
            qn = qn,
            title = element["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            coverUrl = element["coverUrl"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            upName = element["upName"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            page = element["page"]?.jsonPrimitive?.intOrNull ?: 0,
            pageTitle = element["pageTitle"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            durationMs = element["durationMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            estimatedBytes = element["estimatedBytes"]?.jsonPrimitive?.longOrNull ?: 0L,
            requestUri = uri,
            mimeType = mime,
            manifestPath = element["manifestPath"]?.jsonPrimitive?.contentOrNull,
            createdAtMs = element["createdAtMs"]?.jsonPrimitive?.longOrNull ?: 0L,
        )
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}
