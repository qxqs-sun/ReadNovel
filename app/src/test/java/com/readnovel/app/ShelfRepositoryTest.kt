package com.readnovel.app

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.model.ReadingSettings
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.ChapterEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ShelfRepositoryTest {
    private fun app(): ReadNovelApp = ApplicationProvider.getApplicationContext()

    private fun seedBook(bookId: String, title: String, hash: String) {
        val repo = app().container.libraryRepository
        val ch = TextUtil.chapter(listOf(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("$title 的正文内容。")))))
        runBlocking {
            repo.writeChapter(bookId, 0, ch)
            val book = BookEntity(
                id = bookId,
                title = title,
                author = "作者",
                format = "TXT",
                sourceHash = hash,
                fileSize = 128,
                totalChars = ch.charLen,
                chapterCount = 1,
                coverFile = null,
                sourceName = "$bookId.txt",
                addedAt = 1000L,
                lastOpenedAt = null,
                isPlaceholder = false,
            )
            repo.commitImportedBook(book, listOf(ChapterEntity(bookId, 0, "第一章", 0, ch.charLen)), replacePlaceholder = false)
        }
    }

    @Test
    fun shelvesValidationMembershipAndCascades() = runBlocking {
        val repo = app().container.libraryRepository
        seedBook("shelf-book-1", "书一", "hash-shelf-1")
        seedBook("shelf-book-2", "书二", "hash-shelf-2")

        // Create + validation
        val fantasy = repo.createShelf("  玄幻  ").getOrThrow()
        assertEquals("玄幻", fantasy.name)
        assertTrue(repo.createShelf("   ").isFailure)
        assertTrue(repo.createShelf("玄".repeat(21)).isFailure)
        assertTrue(repo.createShelf("玄幻").isFailure)
        val scifi = repo.createShelf("SciFi").getOrThrow()
        assertTrue(repo.createShelf("scifi").isFailure) // case-insensitive duplicate

        // Rename
        assertTrue(repo.renameShelf(scifi.id, "科幻").isSuccess)
        assertTrue(repo.renameShelf(scifi.id, "玄幻").isFailure) // duplicate
        assertTrue(repo.renameShelf(scifi.id, "").isFailure)
        assertTrue(repo.renameShelf("missing-id", "任意").isFailure)
        assertEquals("科幻", repo.getShelf(scifi.id)?.name)

        // A book can live on several shelves at once.
        repo.setBookShelves("shelf-book-1", setOf(fantasy.id, scifi.id))
        repo.setBookShelves("shelf-book-2", setOf(fantasy.id))
        assertEquals(setOf(fantasy.id, scifi.id), repo.shelfIdsForBook("shelf-book-1").toSet())
        assertEquals(setOf(fantasy.id), repo.shelfIdsForBook("shelf-book-2").toSet())

        val summaries = repo.observeShelves().first()
        assertEquals(2, summaries.first { it.id == fantasy.id }.bookCount)
        assertEquals(1, summaries.first { it.id == scifi.id }.bookCount)

        // observeLibrary carries the shelf ids with each book
        val library = repo.observeLibrary().first()
        assertEquals(setOf(fantasy.id, scifi.id), library.first { it.id == "shelf-book-1" }.shelfIds)
        assertEquals(setOf(fantasy.id), library.first { it.id == "shelf-book-2" }.shelfIds)

        // addBookToShelf is idempotent: the first insert succeeds, the duplicate is ignored.
        assertTrue(repo.addBookToShelf("shelf-book-2", scifi.id))
        assertFalse(repo.addBookToShelf("shelf-book-2", scifi.id))
        repo.setBookShelves("shelf-book-2", setOf(fantasy.id))

        // removeBookFromShelf only touches that pair
        repo.removeBookFromShelf("shelf-book-1", fantasy.id)
        assertEquals(setOf(scifi.id), repo.shelfIdsForBook("shelf-book-1").toSet())

        // setShelfBooks replaces the whole shelf membership
        repo.setShelfBooks(fantasy.id, setOf("shelf-book-2"))
        assertEquals(setOf(fantasy.id), repo.shelfIdsForBook("shelf-book-2").toSet())
        assertEquals(setOf(scifi.id), repo.shelfIdsForBook("shelf-book-1").toSet())

        // Deleting a shelf removes its memberships but keeps the book itself.
        repo.deleteShelf(scifi.id)
        assertEquals(emptySet<String>(), repo.shelfIdsForBook("shelf-book-1").toSet())
        assertNotNull(repo.getBook("shelf-book-1"))

        // Deleting a book removes its memberships.
        repo.setBookShelves("shelf-book-1", setOf(fantasy.id))
        repo.deleteBook("shelf-book-1")
        assertTrue(repo.getMembershipsAll().none { it.bookId == "shelf-book-1" })
    }

    @Test
    fun backupRoundTripsShelvesAndMemberships() = runBlocking {
        val app = app()
        val repo = app.container.libraryRepository
        seedBook("backup-book-1", "备份之书", "hash-backup-1")
        val history = repo.createShelf("历史").getOrThrow()
        val todo = repo.createShelf("待读").getOrThrow()
        repo.setBookShelves("backup-book-1", setOf(history.id, todo.id))

        val file = File(app.cacheDir, "shelves-backup.zip")
        val exported = app.container.backupManager.export(app.contentResolver, Uri.fromFile(file)).getOrThrow()
        assertEquals(2, exported.shelfCount)
        assertEquals(2, exported.membershipCount)
        assertTrue(file.length() > 0)

        // Lose the shelves locally, then restore from the backup.
        repo.deleteShelf(history.id)
        repo.deleteShelf(todo.id)
        assertTrue(repo.getShelvesAll().isEmpty())

        val report = app.container.backupManager.restore(app.contentResolver, Uri.fromFile(file)).getOrThrow()
        assertEquals(1, report.matchedBooks)
        assertEquals(2, report.shelvesRestored)
        assertEquals(2, report.membershipsRestored)
        val restored = repo.getShelvesAll()
        assertEquals(setOf("历史", "待读"), restored.map { it.name }.toSet())
        val restoredNames = repo.shelfIdsForBook("backup-book-1").mapNotNull { id -> restored.firstOrNull { it.id == id }?.name }.toSet()
        assertEquals(setOf("历史", "待读"), restoredNames)

        // Delete the created test book so nothing leaks into other tests.
        repo.deleteBook("backup-book-1")
        restored.forEach { repo.deleteShelf(it.id) }
        runBlocking { app.container.settingsRepository.replace(ReadingSettings()) }
    }
}
