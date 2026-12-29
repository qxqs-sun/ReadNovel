package com.readnovel.app

import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.ChapterEntity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class RepositoryTest {
    @Test
    fun repositorySearchAndSettingsUpdateWork() {
        val app = ApplicationProvider.getApplicationContext<ReadNovelApp>()
        val repo = app.container.libraryRepository
        val settings = app.container.settingsRepository
        val id = "repo-test-book"
        val ch1 = TextUtil.chapter(listOf(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第一章内容")))))
        val ch2 = TextUtil.chapter(listOf(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第二章第 1 段：新的旅程已经展开。")))))
        val englishCh = TextUtil.chapter(listOf(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("Hello ReadNovel World")))))
        runBlocking {
            repo.writeChapter(id, 0, ch1)
            repo.writeChapter(id, 1, ch2)
            repo.writeChapter(id, 2, englishCh)
            val total = ch1.charLen + ch2.charLen + englishCh.charLen
            val book = BookEntity(id, "调试书", "作者", "TXT", "hash-repo-test-book", 10, total, 3, null, "debug.txt", 1L, null, false)
            repo.commitImportedBook(
                book,
                listOf(
                    ChapterEntity(id, 0, "第一章", 0, ch1.charLen),
                    ChapterEntity(id, 1, "第二章", ch1.charLen, ch2.charLen),
                    ChapterEntity(id, 2, "Chapter Three", ch1.charLen + ch2.charLen, englishCh.charLen),
                ),
                false,
            )
        }
        val hits = runBlocking { withTimeout(5000) { repo.searchBook(id, "第二章第 1 段", 50) } }
        assertTrue(hits.isNotEmpty())
        assertEquals(1, hits.first().chapterIdx)

        // English search is case-insensitive and locates hits in later chapters.
        val enHits = runBlocking { withTimeout(5000) { repo.searchBook(id, "readnovel", 50) } }
        assertEquals(1, enHits.size)
        assertEquals(2, enHits.first().chapterIdx)

        runBlocking {
            withTimeout(5000) {
                settings.update { it.copy(pageTurn = "none", fontSizeSp = 23f) }
            }
        }
        val s = runBlocking { withTimeout(5000) { settings.current() } }
        assertEquals("none", s.pageTurn)
        assertEquals(23f, s.fontSizeSp)
        // Leave defaults behind for other tests in the same JVM (DataStore is a process-wide singleton).
        runBlocking { settings.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }
}
