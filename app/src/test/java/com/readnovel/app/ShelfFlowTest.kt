package com.readnovel.app

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.ChapterEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/**
 * End-to-end UI flows for 书桌 (recent books) and 书柜 (custom shelves): tabs, desk ordering,
 * creating / validating shelves, adding books to a shelf, classifying from the book menu and
 * the 未分类 virtual shelf.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xhdpi")
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class ShelfFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun app(): ReadNovelApp = ApplicationProvider.getApplicationContext()

    private fun seedBook(id: String, title: String, hash: String, lastOpenedAt: Long?) {
        val repo = app().container.libraryRepository
        val blocks = ArrayList<IrBlock>()
        blocks.add(IrBlock(BlockType.HEADING, listOf(IrSpan("第一章")), BlockStyle(headingLevel = 1, firstLineIndentEm = 0f)))
        repeat(6) { i -> blocks.add(IrBlock(BlockType.PARAGRAPH, listOf(IrSpan("第 ${i + 1} 段：$title 的正文。".repeat(2))))) }
        val ch = TextUtil.chapter(blocks)
        runBlocking {
            repo.writeChapter(id, 0, ch)
            val book = BookEntity(
                id = id,
                title = title,
                author = "作者$title",
                format = "TXT",
                sourceHash = hash,
                fileSize = 512,
                totalChars = ch.charLen,
                chapterCount = 1,
                coverFile = null,
                sourceName = "$id.txt",
                addedAt = 1000L,
                lastOpenedAt = lastOpenedAt,
                isPlaceholder = false,
            )
            repo.commitImportedBook(book, listOf(ChapterEntity(id, 0, "第一章", 0, ch.charLen)), replacePlaceholder = false)
        }
    }

    private fun pump() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(320))
        rule.waitForIdle()
    }

    private fun waitFor(timeoutMs: Long, message: String = "", condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            pump()
            if (condition()) return
            Thread.sleep(40)
        }
        pump()
        if (!condition()) {
            println("SHELF_TEST_TIMEOUT: $message\n" + rule.onRoot(useUnmergedTree = true).printToString(maxDepth = 15))
            throw AssertionError("condition not met within ${timeoutMs}ms: $message")
        }
    }

    private fun hasText(text: String): Boolean = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    private fun waitText(text: String, timeoutMs: Long = 8_000) {
        waitFor(timeoutMs, "text '$text'") { hasText(text) }
    }

    private fun switchTab(label: String) {
        rule.onNodeWithContentDescription(label, useUnmergedTree = true).performClick()
        pump()
    }

    @Test
    fun deskShowsRecentBooksAndShelvesClassifyThem() {
        seedBook("desk-book-a", "甲书", "hash-desk-a", 3000L)
        seedBook("desk-book-b", "乙书", "hash-desk-b", 2000L)
        seedBook("desk-book-c", "丙书", "hash-desk-c", null)
        val repo = app().container.libraryRepository

        waitText("甲书", 10_000)

        // ---- 书桌：最近翻开的书 ----
        switchTab("书桌")
        waitText("继续阅读")
        waitText("最近翻过")
        assertTrue(hasText("甲书"))
        assertTrue(hasText("乙书"))
        assertFalse("unopened books must not be on the desk", hasText("丙书"))

        // ---- 书柜：新建、重名校验 ----
        switchTab("书柜")
        waitText("把书按自己的方式分类")
        waitText("还没有书柜")
        rule.onNodeWithText("新建书柜").performClick()
        pump()
        rule.onNode(hasSetTextAction()).performTextInput("玄幻")
        rule.onNodeWithText("创建").performClick()
        waitText("玄幻")
        waitText("0 本书")

        rule.onNodeWithContentDescription("新建书柜").performClick()
        pump()
        rule.onNode(hasSetTextAction()).performTextInput("科幻")
        rule.onNodeWithText("创建").performClick()
        waitText("科幻")

        // Duplicate names are rejected with a readable message.
        rule.onNodeWithContentDescription("新建书柜").performClick()
        pump()
        rule.onNode(hasSetTextAction()).performTextInput("玄幻")
        rule.onNodeWithText("创建").performClick()
        waitText("已经有同名书柜了")
        rule.onNodeWithText("取消").performClick()
        pump()

        // ---- 进入书柜详情，添加书籍 ----
        rule.onNodeWithText("玄幻").performClick()
        pump()
        waitFor(8_000, "shelf detail") { hasText("这个书柜还是空的") && rule.onAllNodesWithContentDescription("添加书籍").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("添加书籍").performClick()
        pump()
        waitText("勾选要放在这个书柜里的书")
        rule.onNodeWithText("甲书").performClick()
        rule.onNodeWithText("乙书").performClick()
        rule.onNodeWithText("保存").performClick()
        waitText("2 本书 · 点右上角的 + 添加或移出书籍")
        assertTrue(hasText("甲书"))
        assertTrue(hasText("乙书"))

        // ---- 返回书柜列表：数量与未分类 ----
        rule.onNodeWithContentDescription("返回").performClick()
        pump()
        waitText("未分类")
        waitText("还有 1 本书没有放进书柜")
        waitText("2 本书")

        // ---- 书房：从书籍菜单把丙书加入“科幻” ----
        switchTab("书房")
        waitText("甲书")
        val menus = rule.onAllNodesWithContentDescription("更多操作")
        assertEquals(3, menus.fetchSemanticsNodes().size)
        menus[2].performClick()
        pump()
        waitText("加入书柜")
        rule.onNodeWithText("加入书柜").performClick()
        pump()
        waitText("《丙书》可以同时放进多个书柜")
        rule.onNodeWithText("科幻").performClick()
        rule.onNodeWithText("保存").performClick()
        val scifi = runBlocking { repo.getShelvesAll().first { it.name == "科幻" } }
        waitFor(10_000, "book C assigned to 科幻") {
            runBlocking { repo.shelfIdsForBook("desk-book-c").contains(scifi.id) }
        }
        // 甲书 stays only on 玄幻; adding 丙书 to 科幻 did not move it.
        val fantasy = runBlocking { repo.getShelvesAll().first { it.name == "玄幻" } }
        assertEquals(setOf(fantasy.id), runBlocking { repo.shelfIdsForBook("desk-book-a").toSet() })

        // ---- 未分类现在为空 ----
        switchTab("书柜")
        waitText("所有书都已经放进书柜了")
    }
}
