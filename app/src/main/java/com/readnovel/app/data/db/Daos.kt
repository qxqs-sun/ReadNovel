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
