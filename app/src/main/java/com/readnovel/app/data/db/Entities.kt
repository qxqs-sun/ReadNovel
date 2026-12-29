package com.readnovel.app.data.db

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "books", indices = [Index(value = ["sourceHash"], unique = true)])
data class BookEntity(
    @PrimaryKey val id: String,
    val title: String,
    val author: String,
    val format: String,
    val sourceHash: String,
    val fileSize: Long,
    val totalChars: Int,
    val chapterCount: Int,
    val coverFile: String?,
    val sourceName: String,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val isPlaceholder: Boolean = false,
)

@Entity(
    tableName = "chapters",
    primaryKeys = ["bookId", "idx"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId")],
)
data class ChapterEntity(
    val bookId: String,
    val idx: Int,
    val title: String,
    val charStart: Int,
    val charLen: Int,
    val level: Int = 0,
)

@Entity(
    tableName = "progress",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ProgressEntity(
    @PrimaryKey val bookId: String,
    val chapterIdx: Int,
    val charOffset: Int,
    val excerpt: String,
    val percent: Float,
    val updatedAt: Long,
)

@Entity(
    tableName = "bookmarks",
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId")],
)
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val bookId: String,
    val chapterIdx: Int,
    val charOffset: Int,
    val excerpt: String,
    val chapterTitle: String,
    val createdAt: Long,
)

/** Projection used by the shelf list: shelf plus how many books it holds. */
data class ShelfSummary(
    val id: String,
    val name: String,
    val createdAt: Long,
    val bookCount: Int,
)

/** Projection used by the library screen: book plus a flattened progress row (if any). */
data class BookRow(
    @Embedded val book: BookEntity,
    val pChapter: Int?,
    val pOffset: Int?,
    val pExcerpt: String?,
    val pPercent: Float?,
    val pUpdatedAt: Long?,
)

/** A user-defined bookshelf (书柜). Books are linked through [BookShelfEntity]. */
@Entity(tableName = "shelves")
data class ShelfEntity(
    @PrimaryKey val id: String,
    val name: String,
    val createdAt: Long,
)

@Entity(
    tableName = "book_shelves",
    primaryKeys = ["bookId", "shelfId"],
    foreignKeys = [
        ForeignKey(
            entity = BookEntity::class,
            parentColumns = ["id"],
            childColumns = ["bookId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ShelfEntity::class,
            parentColumns = ["id"],
            childColumns = ["shelfId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("bookId"), Index("shelfId")],
)
data class BookShelfEntity(
    val bookId: String,
    val shelfId: String,
)
