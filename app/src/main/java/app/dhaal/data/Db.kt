package app.dhaal.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

/** One row per visited page (normal tabs only; private tabs never write here). */
@Entity(tableName = "history", indices = [Index("url", unique = true), Index("visitedAt")])
data class HistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val title: String,
    val visitedAt: Long,
    val visits: Int = 1,
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val url: String,
    val title: String,
    val createdAt: Long = System.currentTimeMillis(),
    /** "" = in no folder. */
    @androidx.room.ColumnInfo(defaultValue = "") val folder: String = "",
)

/** Normal (non-private) tabs, restored on the next launch. */
@Entity(tableName = "tabs")
data class TabEntity(
    @PrimaryKey val id: Long,
    val url: String,
    val title: String,
    val position: Int,
    val selected: Boolean,
)

@Dao
interface BrowserDao {
    @Query("SELECT * FROM history WHERE url = :url")
    suspend fun historyFor(url: String): HistoryEntity?

    @Upsert
    suspend fun upsertHistory(h: HistoryEntity)

    @Query("UPDATE history SET title = :title WHERE url = :url")
    suspend fun setHistoryTitle(url: String, title: String)

    @Query("SELECT * FROM history ORDER BY visitedAt DESC LIMIT :limit")
    fun recentHistory(limit: Int = 500): Flow<List<HistoryEntity>>

    @Query("SELECT * FROM history WHERE url LIKE '%' || :q || '%' OR title LIKE '%' || :q || '%' ORDER BY visits DESC, visitedAt DESC LIMIT :limit")
    suspend fun searchHistory(q: String, limit: Int = 6): List<HistoryEntity>

    /** Most visited sites for the new-tab shortcuts. */
    @Query("SELECT * FROM history ORDER BY visits DESC, visitedAt DESC LIMIT :limit")
    fun topSites(limit: Int = 24): Flow<List<HistoryEntity>>

    @Query("SELECT url FROM history WHERE url IN (:urls)")
    suspend fun visitedAmong(urls: List<String>): List<String>

    @Query("DELETE FROM history WHERE id = :id")
    suspend fun deleteHistory(id: Long)

    /** Every visit to one site (with or without www, and its subdomains). */
    @Query("DELETE FROM history WHERE url LIKE '%://' || :host || '/%' OR url LIKE '%://' || :host OR url LIKE '%.' || :host || '/%' OR url LIKE '%.' || :host")
    suspend fun deleteSite(host: String)

    @Query("DELETE FROM history WHERE visitedAt >= :since")
    suspend fun clearHistorySince(since: Long)

    @Query("SELECT * FROM bookmarks ORDER BY createdAt DESC")
    fun bookmarks(): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks WHERE url LIKE '%' || :q || '%' OR title LIKE '%' || :q || '%' LIMIT :limit")
    suspend fun searchBookmarks(q: String, limit: Int = 4): List<BookmarkEntity>

    @Upsert
    suspend fun upsertBookmark(b: BookmarkEntity)

    @androidx.room.Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    suspend fun addBookmarks(list: List<BookmarkEntity>): List<Long>

    @androidx.room.Transaction
    suspend fun changeBookmark(old: String, b: BookmarkEntity) { if (old != b.url) deleteBookmark(old); upsertBookmark(b) }

    @Query("DELETE FROM bookmarks WHERE url = :url")
    suspend fun deleteBookmark(url: String)

    @Query("SELECT * FROM tabs ORDER BY position")
    suspend fun savedTabs(): List<TabEntity>

    @Query("DELETE FROM tabs")
    suspend fun clearTabs()

    @Upsert
    suspend fun saveTabs(tabs: List<TabEntity>)

    /** In one go: ended in between, Dhaal would open with no tabs. */
    @androidx.room.Transaction
    suspend fun replaceTabs(tabs: List<TabEntity>) { clearTabs(); saveTabs(tabs) }

    /** Dhaal's own pages and empty windows, which versions up to 0.3.0 counted as sites. */
    @Query("DELETE FROM history WHERE url NOT LIKE 'http%'")
    suspend fun tidyHistory()
}

@Database(entities = [HistoryEntity::class, BookmarkEntity::class, TabEntity::class], version = 2, exportSchema = false)
abstract class BrowserDb : RoomDatabase() {
    abstract fun dao(): BrowserDao

    companion object {
        /** 0.4.0: bookmarks have folders. */
        private val toTwo = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = db.execSQL("ALTER TABLE bookmarks ADD COLUMN folder TEXT NOT NULL DEFAULT ''")
        }
        @Volatile private var instance: BrowserDb? = null
        fun get(context: Context): BrowserDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, BrowserDb::class.java, "dhaal.db").addMigrations(toTwo).build().also { instance = it }
        }
    }
}
