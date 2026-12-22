package app.bilume.core.database

/**
 * 缓存保留时长（秒），由调用方在读写时显式传入，数据库不隐式判断业务新鲜度。
 */
object DatabaseCacheTtl {
    const val FEED_SNAPSHOT_SEC = 24L * 60L * 60L

    const val TIMELINE_MARKS_SEC = 24L * 60L * 60L
}
