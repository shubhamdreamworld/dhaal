package app.dhaal.reader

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

/**
 * One book (or saved web article) in the library. The file itself is a copy in the app's
 * private storage ([Library.dir]); nothing about it ever leaves the phone. Private tabs never
 * write here.
 */
@Entity(tableName = "books", indices = [Index("openedAt")])
data class BookEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val author: String = "",
    /** epub, pdf, mobi, azw3, fb2, cbz, txt, html */
    val format: String,
    /** File name inside [Library.dir]. */
    val file: String,
    /** The name the file had when it was added (foliate-js also uses it to tell formats apart). */
    val originalName: String,
    val size: Long = 0,
    val cover: String? = null,
    val addedAt: Long = System.currentTimeMillis(),
    val openedAt: Long = 0,
    /** Where you are: an EPUB CFI (foliate-js) and the fraction of the book read. */
    val cfi: String? = null,
    val fraction: Double = 0.0,
    val chapter: String = "",
    val readMs: Long = 0,
    val finished: Boolean = false,
    /** Collections, one per line. */
    val collections: String = "",
    /** Where it came from (a web address for articles and catalog downloads). */
    val source: String = "",
    val language: String = "",
)

/** Bookmarks and highlights (with notes). The id comes from the reader page. */
@Entity(tableName = "marks", indices = [Index("bookId")])
data class MarkEntity(
    @PrimaryKey val id: String,
    val bookId: Long,
    /** bookmark | highlight */
    val kind: String,
    val cfi: String,
    val text: String = "",
    val note: String = "",
    val color: String = "",
    val chapter: String = "",
    val created: Long = System.currentTimeMillis(),
)

/** Minutes read per day, for the reading stats. */
@Entity(tableName = "read_days")
data class ReadDayEntity(
    /** yyyy-MM-dd in the phone's time zone. */
    @PrimaryKey val day: String,
    val ms: Long,
)

@Dao
interface ReaderDao {
    @Query("SELECT * FROM books ORDER BY CASE WHEN openedAt > 0 THEN openedAt ELSE addedAt END DESC")
    fun books(): Flow<List<BookEntity>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun book(id: Long): BookEntity?

    @Query("SELECT * FROM books WHERE source = :source AND source != '' LIMIT 1")
    suspend fun bookFromSource(source: String): BookEntity?

    @Query("SELECT * FROM books WHERE openedAt > 0 AND finished = 0 ORDER BY openedAt DESC LIMIT :n")
    fun reading(n: Int = 3): Flow<List<BookEntity>>

    @Upsert
    suspend fun upsert(b: BookEntity): Long

    @Query("UPDATE books SET cfi = :cfi, fraction = :fraction, chapter = :chapter, openedAt = :at, finished = CASE WHEN :fraction >= 0.995 THEN 1 ELSE finished END WHERE id = :id")
    suspend fun setPosition(id: Long, cfi: String?, fraction: Double, chapter: String, at: Long = System.currentTimeMillis())

    @Query("UPDATE books SET readMs = readMs + :ms WHERE id = :id")
    suspend fun addTime(id: Long, ms: Long)

    @Query("UPDATE books SET openedAt = :at WHERE id = :id")
    suspend fun opened(id: Long, at: Long = System.currentTimeMillis())

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteBook(id: Long)

    @Query("SELECT * FROM marks WHERE bookId = :bookId ORDER BY created")
    suspend fun marks(bookId: Long): List<MarkEntity>

    @Upsert
    suspend fun upsertMark(m: MarkEntity)

    @Query("DELETE FROM marks WHERE id = :id")
    suspend fun deleteMark(id: String)

    @Query("DELETE FROM marks WHERE bookId = :bookId")
    suspend fun deleteMarks(bookId: Long)

    @Query("SELECT COUNT(*) FROM marks WHERE kind = 'highlight'")
    fun highlightCount(): Flow<Int>

    @Query("SELECT * FROM read_days WHERE day = :day")
    suspend fun day(day: String): ReadDayEntity?

    @Upsert
    suspend fun upsertDay(d: ReadDayEntity)

    @Query("SELECT * FROM read_days ORDER BY day DESC LIMIT 400")
    fun days(): Flow<List<ReadDayEntity>>
}

@Database(entities = [BookEntity::class, MarkEntity::class, ReadDayEntity::class], version = 1, exportSchema = false)
abstract class ReaderDb : RoomDatabase() {
    abstract fun dao(): ReaderDao

    companion object {
        @Volatile private var instance: ReaderDb? = null
        fun get(context: Context): ReaderDb = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, ReaderDb::class.java, "reader.db").build().also { instance = it }
        }
    }
}
