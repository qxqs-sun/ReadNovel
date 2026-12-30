package com.readnovel.app

import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToString
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.ChapterEntity
import com.readnovel.app.reader.PageGeometryFactory
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ReaderFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val bookId = "test-book-1"

    private fun seedBook() {
        val app = ApplicationProvider.getApplicationContext<ReadNovelApp>()
        val repo = app.container.libraryRepository
        val ch1Blocks = ArrayList<IrBlock>()
        ch1Blocks.add(IrBlock(BlockType.HEADING, listOf(IrSpan("第一章 开端")), BlockStyle(headingLevel = 1, firstLineIndentEm = 0f)))
        repeat(18) { i ->
            ch1Blocks.add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第一章第 ${i + 1} 段：山雨欲来风满楼，故事从这里开始。".repeat(2)))))
        }
        val ch2Blocks = ArrayList<IrBlock>()
        ch2Blocks.add(IrBlock(BlockType.HEADING, listOf(IrSpan("第二章 继续")), BlockStyle(headingLevel = 1, firstLineIndentEm = 0f)))
        repeat(10) { i ->
            ch2Blocks.add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第二章第 ${i + 1} 段：新的旅程已经展开。".repeat(2)))))
        }
        val ch1 = TextUtil.chapter(ch1Blocks)
        val ch2 = TextUtil.chapter(ch2Blocks)
        runBlocking {
            repo.writeChapter(bookId, 0, ch1)
            repo.writeChapter(bookId, 1, ch2)
            val book = BookEntity(
                id = bookId,
                title = "测试之书",
                author = "测试作者",
                format = "TXT",
                sourceHash = "hash-test-book-1",
                fileSize = 2048,
                totalChars = ch1.charLen + ch2.charLen,
                chapterCount = 2,
                coverFile = null,
                sourceName = "test.txt",
                addedAt = 1000L,
                lastOpenedAt = null,
                isPlaceholder = false,
            )
            val chapters = listOf(
                ChapterEntity(bookId, 0, "第一章 开端", 0, ch1.charLen),
                ChapterEntity(bookId, 1, "第二章 继续", ch1.charLen, ch2.charLen),
            )
            repo.commitImportedBook(book, chapters, replacePlaceholder = false)
        }
    }

    private fun pumpOnce() {
        // Advance Robolectric's paused main looper clock so delayed coroutines (search debounce, progress debounce,
        // page-turn animations) actually run, then let Compose settle.
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(320))
        rule.waitForIdle()
    }

    private fun waitFor(timeoutMs: Long, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            pumpOnce()
            if (condition()) return
            Thread.sleep(40)
        }
        pumpOnce()
        if (!condition()) {
            println("TREE_ON_TIMEOUT:\n" + rule.onRoot(useUnmergedTree = true).printToString(maxDepth = 15))
            throw AssertionError("condition not met within ${timeoutMs}ms")
        }
    }

    /** The app now starts on 书桌; seeded books have never been opened, so they only appear in 书房. */
    private fun openStudyTab() {
        rule.onNodeWithContentDescription("书房", useUnmergedTree = true).performClick()
        pumpOnce()
    }

    @Test
    fun openBookShowsReaderTurnsPageOpensTocAndSavesProgress() {
        seedBook()
        openStudyTab()
        waitFor(10_000) { rule.onAllNodesWithText("测试之书").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("测试之书").performClick()
        // Let the reader load its chapter and paginate. Each pump also drains the Android main looper.
        repeat(25) {
            pumpOnce()
            Thread.sleep(60)
        }

        // Tap the centre of the page to reveal the reader menu. This exercises ReaderPageView's touch handling
        // and the Compose <-> AndroidView bridge.
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(8_000) { rule.onAllNodesWithText("目录").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("目录").assertExists()
        rule.onNodeWithText("搜索本书").assertExists()
        rule.onNodeWithText("排版与主题").assertExists()

        rule.onNodeWithText("目录").performClick()
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("第二章 继续").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("第二章 继续").performClick()
        pumpOnce()

        waitFor(15_000) {
            runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx == 1 }
        }
        val saved = runBlocking { app().container.libraryRepository.getProgress(bookId) }
        assertEquals(1, saved?.chapterIdx)
        assertEquals("测试之书", runBlocking { app().container.libraryRepository.getBook(bookId)?.title })
    }

    private fun app(): ReadNovelApp = ApplicationProvider.getApplicationContext()

    private fun openBookReady(readingMode: String = "paged", pageTurnStyle: String = "slide") {
        seedBook()
        openStudyTab()
        runBlocking {
            app().container.settingsRepository.update { it.copy(readingMode = readingMode, pageTurnStyle = pageTurnStyle) }
        }
        waitFor(10_000) { rule.onAllNodesWithText("测试之书").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("测试之书").performClick()
        repeat(25) {
            pumpOnce()
            Thread.sleep(50)
        }
    }

    @Test
    fun pagedSwipeDownMarksBookmarkAndVerticalSwipeNoLongerTurnsPages() {
        openBookReady("paged")
        // Swiping up in paged mode no longer turns the page.
        rule.onRoot().performTouchInput { swipeUp() }
        repeat(4) { pumpOnce(); Thread.sleep(30) }
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.charOffset ?: 0 })
        assertEquals(0, runBlocking { app().container.libraryRepository.getBookmarksAll().count { it.bookId == bookId } })

        // Swiping down marks the current page with a bookmark.
        rule.onRoot().performTouchInput { swipeDown() }
        pumpOnce()
        waitFor(8_000) { runBlocking { app().container.libraryRepository.getBookmarksAll().any { it.bookId == bookId } } }
        val marks = runBlocking { app().container.libraryRepository.getBookmarksAll().filter { it.bookId == bookId } }
        assertEquals(1, marks.size)
        assertEquals(0, marks.first().charOffset)

        // A second swipe down neither duplicates the bookmark nor turns the page.
        rule.onRoot().performTouchInput { swipeDown() }
        repeat(4) { pumpOnce(); Thread.sleep(30) }
        assertEquals(1, runBlocking { app().container.libraryRepository.getBookmarksAll().count { it.bookId == bookId } })
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.charOffset ?: 0 })
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }

    /** Clicks the inline "上一章" / "下一章" panel button drawn by ReaderPageView at the chapter boundary. */
    private fun tapChapterPanelButton(top: Boolean) {
        val density = rule.activity.resources.displayMetrics.density
        val bounds = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val geo = PageGeometryFactory.compute(bounds.width.toInt(), bounds.height.toInt(), density, 20f, 16f)
        val panelH = (84f * density).roundToInt()
        val x = geo.contentLeft + geo.contentWidth / 2f
        val y = if (top) geo.contentTop + panelH / 2f else geo.contentTop + geo.contentHeight - panelH / 2f
        rule.onRoot().performTouchInput { click(Offset(x, y)) }
        pumpOnce()
    }

    @Test
    fun scrollModeChapterChangeIsManualAndPullDownDoesNotLeaveChapter() {
        openBookReady("scroll")
        // Pulling down at the top of chapter 1 neither marks a bookmark nor leaves the book.
        rule.onRoot().performTouchInput {
            swipe(start = Offset(width * 0.5f, height * 0.3f), end = Offset(width * 0.5f, height * 0.85f), durationMillis = 500)
        }
        repeat(4) { pumpOnce(); Thread.sleep(30) }
        assertEquals(0, runBlocking { app().container.libraryRepository.getBookmarksAll().count { it.bookId == bookId } })
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx ?: 0 })

        // Jump to chapter 2 from the table of contents.
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("目录").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("目录").performClick()
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("第二章 继续").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("第二章 继续").performClick()
        pumpOnce()
        waitFor(10_000) { runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx == 1 } }
        repeat(6) { pumpOnce(); Thread.sleep(30) }

        // Pulling down at the top only reveals the "上一章" panel; chapter 2 stays open until the button is tapped.
        rule.onRoot().performTouchInput {
            swipe(start = Offset(width * 0.5f, height * 0.3f), end = Offset(width * 0.5f, height * 0.85f), durationMillis = 500)
        }
        repeat(4) { pumpOnce(); Thread.sleep(30) }
        assertEquals(1, runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx })

        // Tapping the panel button manually returns to the end of chapter 1, with no bookmark created.
        tapChapterPanelButton(top = true)
        waitFor(12_000) { runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx == 0 } }
        assertEquals(0, runBlocking { app().container.libraryRepository.getBookmarksAll().count { it.bookId == bookId } })
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }

    @Test
    fun scrollModeReachingChapterEndStaysUntilNextChapterIsTapped() {
        openBookReady("scroll")
        // Scroll to the bottom of chapter 1: reaching the end must never switch chapters by itself.
        repeat(10) {
            rule.onRoot().performTouchInput {
                swipe(start = Offset(width * 0.5f, height * 0.9f), end = Offset(width * 0.5f, height * 0.1f), durationMillis = 500)
            }
            pumpOnce()
            Thread.sleep(20)
        }
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx ?: 0 })

        // Only tapping the "下一章" panel button advances to chapter 2.
        tapChapterPanelButton(top = false)
        waitFor(12_000) { runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx == 1 } }
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }

    @Test
    fun scrollModeSwipeLeftMarksBookmark() {
        openBookReady("scroll")
        rule.onRoot().performTouchInput { swipeLeft() }
        pumpOnce()
        waitFor(8_000) { runBlocking { app().container.libraryRepository.getBookmarksAll().any { it.bookId == bookId } } }
        val marks = runBlocking { app().container.libraryRepository.getBookmarksAll().filter { it.bookId == bookId } }
        assertEquals(1, marks.size)
        assertEquals(0, marks.first().charOffset)

        // Repeating the gesture neither duplicates the bookmark nor scrolls the content.
        rule.onRoot().performTouchInput { swipeLeft() }
        repeat(4) { pumpOnce(); Thread.sleep(30) }
        assertEquals(1, runBlocking { app().container.libraryRepository.getBookmarksAll().count { it.bookId == bookId } })
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.charOffset ?: 0 })
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }

    @Test
    fun searchInBookJumpsToHitChapter() {
        openBookReady()
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("搜索本书").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("搜索本书").performClick()
        pumpOnce()
        val field = rule.onNode(androidx.compose.ui.test.hasSetTextAction())
        field.performTextInput("第二章第 1 段")
        waitFor(10_000) { rule.onAllNodesWithText("第二章 继续").fetchSemanticsNodes().isNotEmpty() }
        rule.onAllNodesWithText("第二章 继续")[0].performClick()
        pumpOnce()
        waitFor(10_000) {
            runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx == 1 }
        }
        assertEquals(1, runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx })
    }

    @Test
    fun bookmarkToggleAndTypographySettingPersist() {
        openBookReady()
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("书签").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("书签").performClick()
        waitFor(8_000) { runBlocking { app().container.libraryRepository.getBookmarksAll().any { it.bookId == bookId } } }
        waitFor(5_000) { rule.onAllNodesWithText("已加书签").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("已加书签").performClick()
        waitFor(8_000) { runBlocking { app().container.libraryRepository.getBookmarksAll().none { it.bookId == bookId } } }

        waitFor(5_000) { rule.onAllNodesWithText("排版与主题").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("排版与主题").performClick()
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("无动画").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("无动画").performScrollTo().performClick()
        waitFor(8_000) { runBlocking { app().container.settingsRepository.current().pageTurn == "none" } }
        // Restore defaults so other tests in the same JVM are not affected by DataStore's singleton.
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }

    @Test
    fun autoTurnAdvancesPageAndPausesWhenMenuOpens() {
        openBookReady()
        runBlocking {
            app().container.settingsRepository.update { it.copy(autoTurnIntervalSec = 3f) }
        }
        // Settings changes trigger a re-layout; let it finish before starting auto turn.
        repeat(12) {
            pumpOnce()
            Thread.sleep(40)
        }
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("自动翻页").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("自动翻页").performClick()

        // After the 3 second interval the page turns by itself and progress moves past the first page.
        waitFor(20_000) {
            runBlocking { (app().container.libraryRepository.getProgress(bookId)?.charOffset ?: 0) > 0 }
        }

        // Tapping the centre opens the menu and pauses automatic page turning (the action reverts to 自动翻页).
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("自动翻页").fetchSemanticsNodes().isNotEmpty() }
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }

    @Test
    fun autoTurnScrollsDownOneScreenInScrollMode() {
        openBookReady("scroll")
        runBlocking {
            app().container.settingsRepository.update { it.copy(autoTurnIntervalSec = 3f) }
        }
        repeat(12) {
            pumpOnce()
            Thread.sleep(40)
        }
        rule.onRoot().performTouchInput { click(center) }
        pumpOnce()
        waitFor(5_000) { rule.onAllNodesWithText("自动滚动").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("自动滚动").performClick()

        // Scroll mode auto-turn is a continuous downward scroll: the top page advances while the chapter stays manual.
        waitFor(25_000) {
            runBlocking { (app().container.libraryRepository.getProgress(bookId)?.charOffset ?: 0) > 0 }
        }
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx ?: 0 })
        // At the end of the chapter it pauses with a hint instead of jumping to the next chapter by itself.
        waitFor(40_000) {
            org.robolectric.shadows.ShadowToast.getTextOfLatestToast()?.contains("已到本章末尾") == true
        }
        assertEquals(0, runBlocking { app().container.libraryRepository.getProgress(bookId)?.chapterIdx ?: 0 })
        runBlocking { app().container.settingsRepository.replace(com.readnovel.app.core.model.ReadingSettings()) }
    }
}
