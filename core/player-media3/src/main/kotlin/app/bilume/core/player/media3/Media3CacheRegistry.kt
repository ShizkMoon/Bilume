package app.bilume.core.player.media3

import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 同一目录的一个共享缓存槽位租约。
 *
 * [close] 幂等；只有最后一个租约释放时才会关闭 [Media3CacheSlot]。
 */
internal class Media3CacheLease internal constructor(
    internal val entry: Media3CacheRegistry.Entry,
) {
    private val released = AtomicBoolean(false)

    internal val slot: Media3CacheSlot
        get() = entry.slot

    fun cacheOrNull() = entry.slot.cacheOrNull()

    fun release(io: Media3Io) {
        if (!released.compareAndSet(false, true)) return
        Media3CacheRegistry.release(entry, io)
    }
}

/**
 * 进程级、线程安全的 Media3 缓存注册表：以规范路径为键引用计数共享 [Media3CacheSlot]。
 *
 * - 同目录多个引擎共享同一槽位，避免 SimpleCache 目录锁冲突；
 * - 最后一个引用释放后关闭缓存；关闭进行期间的新请求排队，等旧缓存真正释放后再初始化，
 *   防止新旧 SimpleCache 在目录锁上竞态；
 * - 初始化失败不会锁死条目，后续获取会重新尝试；
 * - 不同目录互不影响，测试之间通过不同目录隔离。
 */
internal object Media3CacheRegistry {
    private val lock = Any()
    private val states = HashMap<String, KeyState>()

    internal class Entry(
        val key: String,
        val slot: Media3CacheSlot,
    ) {
        var references: Int = 0
    }

    private class KeyState {
        var active: Entry? = null
        var closing: Boolean = false
        var pending: Entry? = null
        var pendingIo: Media3Io? = null
    }

    fun acquire(
        directory: File,
        io: Media3Io,
        createHandle: () -> Media3CacheHandle?,
    ): Media3CacheLease {
        val key = canonicalPath(directory)
        var entryToStart: Entry? = null
        var ioToStart: Media3Io? = null
        val lease: Media3CacheLease
        synchronized(lock) {
            val state = states.getOrPut(key) { KeyState() }
            if (state.closing) {
                val pending = state.pending?.also { it.references++ }
                    ?: Entry(key, Media3CacheSlot(createHandle)).also {
                        it.references = 1
                        state.pending = it
                    }
                state.pendingIo = io
                lease = Media3CacheLease(pending)
            } else {
                val active = state.active?.also { it.references++ }
                    ?: Entry(key, Media3CacheSlot(createHandle)).also {
                        it.references = 1
                        state.active = it
                    }
                entryToStart = active
                ioToStart = io
                lease = Media3CacheLease(active)
            }
        }
        entryToStart?.let { entry -> ioToStart?.let { entry.slot.start(it) } }
        return lease
    }

    internal fun release(entry: Entry, io: Media3Io) {
        var toClose: Entry? = null
        synchronized(lock) {
            if (entry.references <= 0) return
            entry.references--
            if (entry.references > 0) return
            val state = states[entry.key] ?: return
            if (state.pending === entry) {
                state.pending = null
                state.pendingIo = null
                return
            }
            if (state.active !== entry || state.closing) return
            state.closing = true
            toClose = entry
        }
        toClose?.let { closing ->
            closing.slot.requestClose(io) { onClosed(closing) }
        }
    }

    private fun onClosed(entry: Entry) {
        var promoted: Entry? = null
        var promotedIo: Media3Io? = null
        synchronized(lock) {
            val state = states[entry.key] ?: return
            if (state.active === entry) state.active = null
            state.closing = false
            val pending = state.pending
            if (pending != null) {
                state.pending = null
                val pendingIo = state.pendingIo
                state.pendingIo = null
                if (pending.references > 0) {
                    state.active = pending
                    promoted = pending
                    promotedIo = pendingIo
                }
            }
            if (state.active == null && state.pending == null) {
                states.remove(entry.key, state)
            }
        }
        promoted?.let { next ->
            promotedIo?.let { io -> next.slot.start(io) }
        }
    }

    private fun canonicalPath(directory: File): String = try {
        directory.canonicalPath
    } catch (_: IOException) {
        directory.absoluteFile.normalize().path
    }

    /** 把一个新上限同步到所有活跃/等待中的缓存槽位。 */
    internal fun updateMaxBytes(maxBytes: Long) {
        val slots = synchronized(lock) {
            states.values
                .flatMap { state -> listOfNotNull(state.active, state.pending) }
                .map { it.slot }
                .distinct()
        }
        slots.forEach { slot -> slot.updateMaxBytes(maxBytes) }
    }

    /**
     * 在没有任何活跃/等待槽位时删除缓存目录。
     * 有缓存正在初始化、使用或关闭时返回 false，避免破坏活跃读取。
     */
    internal fun clearDirectory(directory: File): Boolean {
        val key = canonicalPath(directory)
        synchronized(lock) {
            val state = states[key]
            if (state != null && (state.active != null || state.pending != null || state.closing)) {
                return false
            }
            states.remove(key)
            return deleteRecursively(directory)
        }
    }

    private fun deleteRecursively(directory: File): Boolean {
        if (!directory.exists()) return true
        var ok = true
        directory.walkBottomUp().forEach { entry ->
            if (entry.isFile) {
                if (!entry.delete()) ok = false
            } else if (entry.isDirectory) {
                if (!entry.delete()) ok = false
            }
        }
        return ok || !directory.exists()
    }
}
