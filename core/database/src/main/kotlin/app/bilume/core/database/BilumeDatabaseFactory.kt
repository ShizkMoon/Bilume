package app.bilume.core.database

import android.content.Context
import androidx.room.Room

/**
 * 无 Hilt 依赖的数据库构造入口，供 app/data 调用或自行接管配置。
 */
object BilumeDatabaseFactory {
    fun create(
        context: Context,
        name: String = BilumeDatabase.DEFAULT_NAME,
    ): BilumeDatabase = Room.databaseBuilder(
        context.applicationContext,
        BilumeDatabase::class.java,
        name,
    ).addMigrations(BilumeDatabase.MIGRATION_1_2).build()

    fun createInMemory(context: Context): BilumeDatabase = Room.inMemoryDatabaseBuilder(
        context.applicationContext,
        BilumeDatabase::class.java,
    ).build()
}
