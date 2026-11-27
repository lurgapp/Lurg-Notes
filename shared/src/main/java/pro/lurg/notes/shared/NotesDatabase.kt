package pro.lurg.notes.shared

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "notes", primaryKeys = ["owner", "id"], indices = [Index("owner", "deletedAt", "pinned", "updatedAt")])
data class NoteEntity(
    val owner: String,
    val id: String,
    val title: String,
    val markdown: String,
    val pinned: Boolean,
    val updatedAt: String,
    val deletedAt: String?,
    val version: Int,
    val mutation: String,
    val pending: String?,
    val lurgDocument: String? = null,
) {
    internal fun toChange() = Change(
        id, title, markdown, pinned, updatedAt, deletedAt, version + 1, requireNotNull(pending),
    )
}

@Entity(tableName = "sync_cursors", primaryKeys = ["owner"])
internal data class Cursor(val owner: String, val timestamp: String)

data class NoteSummary(val id: String, val title: String, val preview: String, val pinned: Boolean)

@Dao
internal interface NotesDao {
    @Query("SELECT * FROM notes WHERE owner = :owner AND deletedAt IS NULL ORDER BY pinned DESC, updatedAt DESC, id")
    fun observe(owner: String): Flow<List<NoteEntity>>

    @Query("SELECT id, title, substr(markdown, 1, 180) AS preview, pinned FROM notes WHERE owner = :owner AND deletedAt IS NULL ORDER BY pinned DESC, updatedAt DESC, id")
    fun summaries(owner: String): Flow<List<NoteSummary>>

    @Query("SELECT * FROM notes WHERE owner = :owner AND id = :id AND deletedAt IS NULL")
    fun observeNote(owner: String, id: String): Flow<NoteEntity?>

    @Query("SELECT * FROM notes WHERE owner = :owner AND id = :id")
    suspend fun note(owner: String, id: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE owner = :owner AND pending IS NOT NULL ORDER BY updatedAt, id LIMIT 25")
    suspend fun pending(owner: String): List<NoteEntity>

    @Upsert suspend fun put(note: NoteEntity)
    @Upsert suspend fun put(cursor: Cursor)
    @Query("SELECT timestamp FROM sync_cursors WHERE owner = :owner")
    suspend fun cursor(owner: String): String?
}

internal val notesMigration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE notes ADD COLUMN lurgDocument TEXT")
    }
}

@Database(entities = [NoteEntity::class, Cursor::class], version = 2)
internal abstract class NotesDatabase : RoomDatabase() {
    abstract fun notes(): NotesDao
}

internal fun Change.toEntity(owner: String) = NoteEntity(
    owner, id, title, markdown, pinned, updatedAt, deletedAt, version, mutation, null,
)
