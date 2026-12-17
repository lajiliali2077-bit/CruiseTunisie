package tn.cruisetunisie.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tn.cruisetunisie.data.local.dao.CommentDao
import tn.cruisetunisie.data.local.dao.EventDao
import tn.cruisetunisie.data.local.dao.FriendLocationDao
import tn.cruisetunisie.data.local.dao.FriendshipDao
import tn.cruisetunisie.data.local.dao.GroupDao
import tn.cruisetunisie.data.local.dao.MessageDao
import tn.cruisetunisie.data.local.dao.PendingOpDao
import tn.cruisetunisie.data.local.dao.PostDao
import tn.cruisetunisie.data.local.dao.ReportDao
import tn.cruisetunisie.data.local.dao.UserDao
import tn.cruisetunisie.data.local.entities.CommentEntity
import tn.cruisetunisie.data.local.entities.EventEntity
import tn.cruisetunisie.data.local.entities.FriendLocationEntity
import tn.cruisetunisie.data.local.entities.FriendshipEntity
import tn.cruisetunisie.data.local.entities.GroupEntity
import tn.cruisetunisie.data.local.entities.GroupMemberEntity
import tn.cruisetunisie.data.local.entities.MessageEntity
import tn.cruisetunisie.data.local.entities.PendingOpEntity
import tn.cruisetunisie.data.local.entities.PostEntity
import tn.cruisetunisie.data.local.entities.ReportEntity
import tn.cruisetunisie.data.local.entities.UserEntity

/** Local cache (single source of truth for the UI) mirroring the Firestore collections. */
@Database(
    entities = [
        UserEntity::class,
        FriendshipEntity::class,
        GroupEntity::class,
        GroupMemberEntity::class,
        MessageEntity::class,
        EventEntity::class,
        PostEntity::class,
        CommentEntity::class,
        FriendLocationEntity::class,
        ReportEntity::class,
        PendingOpEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun userDao(): UserDao
    abstract fun friendshipDao(): FriendshipDao
    abstract fun groupDao(): GroupDao
    abstract fun messageDao(): MessageDao
    abstract fun eventDao(): EventDao
    abstract fun postDao(): PostDao
    abstract fun commentDao(): CommentDao
    abstract fun friendLocationDao(): FriendLocationDao
    abstract fun pendingOpDao(): PendingOpDao
    abstract fun reportDao(): ReportDao

    /** Wipes every table (logout), so the next user never sees the previous user's cache. */
    suspend fun clearUserData() = withContext(Dispatchers.IO) { clearAllTables() }

    companion object {
        private const val DATABASE_NAME = "cruise_tunisie.db"

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME,
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
