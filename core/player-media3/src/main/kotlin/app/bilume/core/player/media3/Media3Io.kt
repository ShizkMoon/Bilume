package app.bilume.core.player.media3

import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 媒体层阻塞 I/O（缓存初始化与释放、MPD 清单写入）的后台调度入口。
 *
 * 生产实现为单线程守护线程，按提交顺序串行执行磁盘工作；测试可注入同步或手动实现。
 * 缓存初始化与清单读写使用彼此独立的实例，避免慢缓存初始化阻塞首播清单解析。
 */
internal interface Media3Io {
    /**
     * 提交任务。
     *
     * @throws RejectedExecutionException [shutdown] 后继续提交时抛出。
     */
    fun submit(task: Runnable)

    /** 停止接收新任务；已提交任务继续执行直至完成。 */
    fun shutdown()

    companion object {
        /** 缓存初始化与释放专用的单线程调度器。 */
        fun create(): Media3Io = ExecutorMedia3Io(CACHE_THREAD_NAME)

        /** DASH 清单 inspect/write 专用的单线程调度器，与缓存 I/O 隔离。 */
        fun createManifest(): Media3Io = ExecutorMedia3Io(MANIFEST_THREAD_NAME)

        private const val CACHE_THREAD_NAME = "bilume-media3-io"
        private const val MANIFEST_THREAD_NAME = "bilume-media3-manifest"
    }
}

private class ExecutorMedia3Io(threadName: String) : Media3Io {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(
        DaemonThreadFactory(threadName),
    )
    private val closed = AtomicBoolean(false)

    override fun submit(task: Runnable) {
        if (closed.get()) {
            throw RejectedExecutionException("Media3 IO is shut down")
        }
        executor.execute(task)
    }

    override fun shutdown() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdown()
        }
    }

    private class DaemonThreadFactory(
        private val threadName: String,
    ) : ThreadFactory {
        override fun newThread(runnable: Runnable): Thread =
            Thread(runnable, threadName).apply { isDaemon = true }
    }
}
