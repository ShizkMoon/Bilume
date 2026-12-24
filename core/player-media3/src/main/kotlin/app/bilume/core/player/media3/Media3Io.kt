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
        fun create(): Media3Io = ExecutorMedia3Io()
    }
}

private class ExecutorMedia3Io : Media3Io {
    private val executor: ExecutorService = Executors.newSingleThreadExecutor(DaemonThreadFactory)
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

    private object DaemonThreadFactory : ThreadFactory {
        override fun newThread(runnable: Runnable): Thread =
            Thread(runnable, THREAD_NAME).apply { isDaemon = true }
    }

    private companion object {
        const val THREAD_NAME = "bilume-media3-io"
    }
}
