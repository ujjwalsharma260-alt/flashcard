package com.flashcards.app

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteQuery
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt
import kotlin.random.Random

@Entity
data class Deck(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val folder: String = "Uncategorized"
)

/** state: 0 New, 1 Learning, 2 Review, 3 Relearning */
@Entity(indices = [Index("deckId"), Index("due")])
data class Flashcard(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deckId: Long,
    val tags: String = "",
    val due: Long = 0,
    val interval: Double = 0.0,
    val ease: Double = 2.5,
    val reps: Int = 0,
    val lapses: Int = 0,
    val lastReview: Long = 0,
    @ColumnInfo(defaultValue = "0") val state: Int = 0,
    @ColumnInfo(defaultValue = "0") val step: Int = 0,
    @ColumnInfo(defaultValue = "0") val fav: Int = 0,
    @ColumnInfo(defaultValue = "0") val suspended: Int = 0,
    @ColumnInfo(defaultValue = "0") val created: Long = System.currentTimeMillis(),
    @ColumnInfo(defaultValue = "0") val bookmark: Int = 0,
    @ColumnInfo(defaultValue = "0") val streak: Int = 0,
    @ColumnInfo(defaultValue = "0") val misses: Int = 0,
    @ColumnInfo(defaultValue = "0") val wrongEligibleSet: Int = 0,
    @ColumnInfo(defaultValue = "0") val reminderAt: Long = 0
)

/** One piece of content on one face. type: TEXT, LATEX, IMAGE, AUDIO (data = file name for IMAGE/AUDIO). */
@Entity(indices = [Index("cardId")])
data class Item(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long, val face: Int, val pos: Int, val type: String, val data: String
)

@Entity data class ReviewLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val cardId: Long, val time: Long, val rating: Int, val interval: Double
)

data class DeckInfo(val id: Long, val name: String, val total: Int, val due: Int, val fresh: Int, val folder: String)
data class CardRow(val id: Long, val deckId: Long, val deckName: String, val preview: String?, val tags: String, val fav: Int, val suspended: Int, val state: Int, val due: Long, val bookmark: Int)
data class StudyCounts(val bookmarked: Int, val favorites: Int, val weak: Int, val missed: Int)
data class IdTags(val id: Long, val tags: String)

@Dao
interface AppDao {
    @Insert suspend fun insertDeck(d: Deck): Long
    @Query("DELETE FROM Deck WHERE id=:id") suspend fun deleteDeck(id: Long)
    @Query("UPDATE Deck SET name=:name WHERE id=:id") suspend fun renameDeck(id: Long, name: String)
    @Query("UPDATE Deck SET folder=:folder WHERE id=:id") suspend fun setDeckFolder(id: Long, folder: String)
    @Query("DELETE FROM Item WHERE cardId IN (SELECT id FROM Flashcard WHERE deckId=:deck)") suspend fun deleteDeckItems(deck: Long)
    @Query("DELETE FROM Flashcard WHERE deckId=:deck") suspend fun deleteDeckCards(deck: Long)

    @Query("SELECT d.id AS id, d.name AS name, d.folder AS folder, " +
        "(SELECT COUNT(*) FROM Flashcard c WHERE c.deckId=d.id) AS total, " +
        "(SELECT COUNT(*) FROM Flashcard c WHERE c.deckId=d.id AND c.suspended=0 AND c.misses>0) AS due, " +
        "(SELECT COUNT(*) FROM Flashcard c WHERE c.deckId=d.id AND c.state=0 AND c.suspended=0) AS fresh " +
        "FROM Deck d ORDER BY d.folder COLLATE NOCASE, d.name COLLATE NOCASE")
    fun decks(): Flow<List<DeckInfo>>

    @Insert suspend fun insertCard(c: Flashcard): Long
    @Update suspend fun updateCard(c: Flashcard)
    @Query("DELETE FROM Flashcard WHERE id=:id") suspend fun deleteCard(id: Long)
    @Query("SELECT * FROM Flashcard WHERE id=:id") suspend fun card(id: Long): Flashcard?

    @Insert suspend fun insertItems(l: List<Item>)
    @Query("DELETE FROM Item WHERE cardId=:id") suspend fun deleteItems(id: Long)
    @Query("SELECT * FROM Item WHERE cardId=:id ORDER BY face, pos") suspend fun items(id: Long): List<Item>
    @Query("SELECT i.* FROM Item i JOIN Flashcard c ON c.id=i.cardId WHERE c.deckId=:deck ORDER BY i.cardId, i.face, i.pos")
    suspend fun deckItems(deck: Long): List<Item>

    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND state<>0 AND due<=:now ORDER BY due LIMIT 200")
    suspend fun dueQueue(deck: Long, now: Long): List<Long>

    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND state=0 ORDER BY id LIMIT :limit")
    suspend fun newQueue(deck: Long, limit: Int): List<Long>

    /** Cards in this deck whose FIRST review log is at or after [since]. */
    @Query("SELECT COUNT(*) FROM Flashcard WHERE deckId=:deck " +
        "AND id IN (SELECT cardId FROM ReviewLog WHERE time>=:since) " +
        "AND id NOT IN (SELECT cardId FROM ReviewLog WHERE time<:since)")
    suspend fun newToday(deck: Long, since: Long): Int

    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND (state=0 OR due<=:now) ORDER BY (state=0), due LIMIT 200")
    suspend fun queue(deck: Long, now: Long): List<Long>

    /** Every card of the deck in creation order (used by Quick read). */
    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 ORDER BY id")
    suspend fun allIdsInOrder(deck: Long): List<Long>

    @Insert suspend fun log(r: ReviewLog): Long
    @Query("DELETE FROM ReviewLog WHERE id=:id") suspend fun deleteLog(id: Long)

    @Query("SELECT * FROM Deck") suspend fun allDecks(): List<Deck>
    @Query("SELECT * FROM Flashcard") suspend fun allCards(): List<Flashcard>
    @Query("SELECT * FROM Item") suspend fun allItems(): List<Item>

    @Query("SELECT tags FROM Flashcard WHERE (:deck=0 OR deckId=:deck) AND tags<>''")
    fun tagLists(deck: Long): Flow<List<String>>

    @Query("UPDATE Flashcard SET bookmark=:v WHERE id IN (:ids)") suspend fun setBookmark(ids: List<Long>, v: Int)
    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND bookmark=1 ORDER BY RANDOM() LIMIT :lim")
    suspend fun bookmarkedIds(deck: Long, lim: Int): List<Long>
    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND fav=1 ORDER BY RANDOM() LIMIT :lim")
    suspend fun favoriteIds(deck: Long, lim: Int): List<Long>
    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND misses>0 AND streak<:n ORDER BY RANDOM() LIMIT :lim")
    suspend fun weakIds(deck: Long, n: Int, lim: Int): List<Long>
    @Query("SELECT id FROM Flashcard WHERE deckId=:deck AND suspended=0 AND id IN (SELECT cardId FROM ReviewLog WHERE rating=0 AND time>=:since) ORDER BY RANDOM() LIMIT :lim")
    suspend fun missedIds(deck: Long, since: Long, lim: Int): List<Long>
    @Query("SELECT " +
        "(SELECT COUNT(*) FROM Flashcard WHERE deckId=:deck AND suspended=0 AND bookmark=1) AS bookmarked, " +
        "(SELECT COUNT(*) FROM Flashcard WHERE deckId=:deck AND suspended=0 AND fav=1) AS favorites, " +
        "(SELECT COUNT(*) FROM Flashcard WHERE deckId=:deck AND suspended=0 AND misses>0 AND streak<:n) AS weak, " +
        "(SELECT COUNT(*) FROM Flashcard WHERE deckId=:deck AND suspended=0 AND id IN (SELECT cardId FROM ReviewLog WHERE rating=0 AND time>=:since)) AS missed")
    fun studyCounts(deck: Long, n: Int, since: Long): Flow<StudyCounts>

    @RawQuery(observedEntities = [Flashcard::class, Item::class, Deck::class])
    fun browse(query: SupportSQLiteQuery): Flow<List<CardRow>>

    @Query("UPDATE Flashcard SET fav=:v WHERE id IN (:ids)") suspend fun setFav(ids: List<Long>, v: Int)
    @Query("UPDATE Flashcard SET suspended=:v WHERE id IN (:ids)") suspend fun setSusp(ids: List<Long>, v: Int)
    @Query("UPDATE Flashcard SET reminderAt=:at WHERE id IN (:ids)") suspend fun setReminder(ids: List<Long>, at: Long)
    @Query("UPDATE Flashcard SET reminderAt=0 WHERE id IN (:ids)") suspend fun clearReminder(ids: List<Long>)
    @Query("SELECT * FROM Flashcard WHERE deckId=:deck AND reminderAt=:at AND reminderAt>0") suspend fun cardsWithReminderAt(deck: Long, at: Long): List<Flashcard>
    @Query("SELECT * FROM Flashcard WHERE reminderAt>0 ORDER BY reminderAt") suspend fun allReminderCards(): List<Flashcard>
    @Query("SELECT * FROM Flashcard WHERE reminderAt>:after ORDER BY reminderAt") suspend fun futureReminders(after: Long): List<Flashcard>
    @Query("SELECT * FROM Deck WHERE id=:id") suspend fun deck(id: Long): Deck?
    @Query("UPDATE Flashcard SET deckId=:deck WHERE id IN (:ids)") suspend fun setDeck(ids: List<Long>, deck: Long)
    @Query("SELECT id, tags FROM Flashcard WHERE id IN (:ids)") suspend fun tagsOf(ids: List<Long>): List<IdTags>
    @Query("UPDATE Flashcard SET tags=:tags WHERE id=:id") suspend fun setTags(id: Long, tags: String)
    @Query("DELETE FROM Item WHERE cardId IN (:ids)") suspend fun deleteItemsOf(ids: List<Long>)
    @Query("DELETE FROM Flashcard WHERE id IN (:ids)") suspend fun deleteCards(ids: List<Long>)
    @Query("UPDATE Flashcard SET deckId=:dst WHERE deckId=:src") suspend fun moveAll(src: Long, dst: Long)
    @Query("SELECT * FROM Flashcard WHERE deckId=:deck") suspend fun cardsOfDeck(deck: Long): List<Flashcard>
    @Query("SELECT * FROM Item WHERE cardId IN (:ids) ORDER BY cardId, face, pos") suspend fun itemsOf(ids: List<Long>): List<Item>
}

val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN state INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN step INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE Flashcard SET state=2 WHERE reps>0")
    }
}

val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN fav INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN suspended INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN created INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE Flashcard SET created=" + System.currentTimeMillis())
    }
}

val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN bookmark INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN streak INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN misses INTEGER NOT NULL DEFAULT 0")
    }
}

val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Deck ADD COLUMN folder TEXT NOT NULL DEFAULT 'Uncategorized'")
    }
}

val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN wrongEligibleSet INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE Flashcard ADD COLUMN reminderAt INTEGER NOT NULL DEFAULT 0")
    }
}

@Database(entities = [Deck::class, Flashcard::class, Item::class, ReviewLog::class], version = 6, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun dao(): AppDao
    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, Db::class.java, "flashcards.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6).build().also { inst = it }
        }
    }
}

/**
 * Data migrations.
 */
