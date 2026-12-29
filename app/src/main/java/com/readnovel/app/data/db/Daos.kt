package com.readnovel.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query(
        "SELECT b.*, p.chapterIdx AS pChapter, p.charOffset AS pOffset, p.excerpt AS pExcerpt, " +
            "p.percent AS pPercent, p.updatedAt AS pUpdatedAt " +
            "FROM books b LEFT JOIN progress p ON p.bookId = b.id",
    )
    fun observeLibrary(): Flow<List<BookRow>>

    @Query("SELECT * FROM books WHERE id = :id")
    suspend fun getBook(id: String): BookEntity?

    @Query("SELECT * FROM books WHERE sourceHash = :hash LIMIT 1")
    suspend fun findByHash(hash: String): BookEntity?

    @Query("SELECT * FROM books ORDER BY addedAt")
    suspend fun getAll(): List<BookEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(book: BookEntity)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun deleteBook(id: String)

    @Query("UPDATE books SET lastOpenedAt = :ts WHERE id = :id")
    suspend fun touch(id: String, ts: Long)

    @Query(
        "UPDATE books SET title = :title, author = :author, format = :format, sourceHash = :hash, " +
            "fileSize = :size, totalChars = :chars, chapterCount = :count, coverFile = :cover, " +
            "sourceName = :sourceName, lastOpenedAt = :lastOpened, isPlaceholder = 0 WHERE id = :id",
    )
    suspend fun fillPlaceholder(
        id: String,
        title: String,
        author: String,
        format: String,
        hash: String,
        size: Long,
        chars: Int,
        count: Int,
        cover: String?,
        sourceName: String,
        lastOpened: Long?,
    )
}

@Dao
interface ChapterDao {
    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY idx")
    suspend fun getChapters(bookId: String): List<ChapterEntity>

    @Query("SELECT * FROM chapters WHERE bookId = :bookId ORDER BY idx")
    fun observeChapters(bookId: String): Flow<List<ChapterEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(chapters: List<ChapterEntity>)

    @Query("DELETE FROM chapters WHERE bookId = :bookId")
    suspend fun deleteForBook(bookId: String)
}

@Dao
interface ProgressDao {
    @Query("SELECT * FROM progress WHERE bookId = :bookId")
    fun observe(bookId: String): Flow<ProgressEntity?>

    @Query("SELECT * FROM progress WHERE bookId = :bookId")
    suspend fun get(bookId: String): ProgressEntity?

    @Query("SELECT * FROM progress")
    suspend fun getAll(): List<ProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(progress: ProgressEntity)
}

@Dao
interface BookmarkDao {
    @Query("SELECT * FROM bookmarks WHERE bookId = :bookId ORDER BY chapterIdx, charOffset")
    fun observe(bookId: String): Flow<List<BookmarkEntity>>

    @Query("SELECT * FROM bookmarks ORDER BY bookId, chapterIdx, charOffset")
    suspend fun getAll(): List<BookmarkEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ShelfDao {
    @Query(
        "SELECT s.id AS id, s.name AS name, s.createdAt AS createdAt, COUNT(bs.bookId) AS bookCount " +
            "FROM shelves s LEFT JOIN book_shelves bs ON bs.shelfId = s.id " +
            "GROUP BY s.id, s.name, s.createdAt ORDER BY s.createdAt ASC, s.name COLLATE NOCASE ASC",
    )
    fun observeShelves(): Flow<List<ShelfSummary>>

    @Query("SELECT * FROM shelves ORDER BY createdAt ASC, name COLLATE NOCASE ASC")
    suspend fun getAll(): List<ShelfEntity>

    @Query("SELECT * FROM shelves WHERE id = :id")
    suspend fun get(id: String): ShelfEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shelf: ShelfEntity)

    @Query("DELETE FROM shelves WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT bookId, shelfId FROM book_shelves")
    fun observeMemberships(): Flow<List<BookShelfEntity>>

    @Query("SELECT bookId, shelfId FROM book_shelves")
    suspend fun getMemberships(): List<BookShelfEntity>

    @Query("SELECT shelfId FROM book_shelves WHERE bookId = :bookId ORDER BY shelfId")
    suspend fun shelfIdsForBook(bookId: String): List<String>

    @Query("SELECT bookId FROM book_shelves WHERE shelfId = :shelfId")
    suspend fun bookIdsInShelf(shelfId: String): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMemberships(rows: List<BookShelfEntity>): List<Long>

    @Query("DELETE FROM book_shelves WHERE bookId = :bookId")
    suspend fun deleteMembershipsForBook(bookId: String)

    @Query("DELETE FROM book_shelves WHERE bookId = :bookId AND shelfId = :shelfId")
    suspend fun deleteMembership(bookId: String, shelfId: String)

    @Query("DELETE FROM book_shelves WHERE shelfId = :shelfId")
    suspend fun deleteMembershipsForShelf(shelfId: String)
}
