package com.readnovel.app.core.model

import androidx.compose.ui.graphics.Color
import kotlinx.serialization.Serializable

enum class BookFormat { TXT, EPUB }

@Serializable
data class IrSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strike: Boolean = false,
    val scale: Float = 1f,
)

@Serializable
enum class BlockType { PARAGRAPH, HEADING, IMAGE, DIVIDER }

@Serializable
data class BlockStyle(
    val align: Int = 0,                 // 0 start, 1 center, 2 end
    val firstLineIndentEm: Float? = null, // null = use user's default (2em for body, 0 for headings)
    val marginTopEm: Float = 0f,
    val marginBottomEm: Float? = null,
    val preserveWhitespace: Boolean = false,
    val breakBefore: Boolean = false,
    val headingLevel: Int = 0,
)

@Serializable
data class IrImage(
    val asset: String,
    val width: Int? = null,
    val height: Int? = null,
    val alt: String = "",
)

@Serializable
data class IrBlock(
    val type: BlockType,
    val spans: List<IrSpan> = emptyList(),
    val style: BlockStyle = BlockStyle(),
    val image: IrImage? = null,
)

/** One normalized chapter. All locators are UTF-16 offsets into [plainText]. */
@Serializable
data class ChapterIr(
    val blocks: List<IrBlock> = emptyList(),
    val plainText: String = "",
) {
    val charLen: Int get() = plainText.length
}

enum class ReadingStatus { UNREAD, READING, FINISHED }

/** A custom bookshelf. [UNSORTED_SHELF_ID] is a virtual shelf for books not assigned to any real shelf. */
const val UNSORTED_SHELF_ID = "__unsorted__"

data class Shelf(
    val id: String,
    val name: String,
    val createdAt: Long,
    val bookCount: Int,
)

data class BookWithProgress(
    val id: String,
    val title: String,
    val author: String,
    val format: BookFormat,
    val coverFile: String?,
    val totalChars: Int,
    val chapterCount: Int,
    val addedAt: Long,
    val lastOpenedAt: Long?,
    val isPlaceholder: Boolean,
    val progress: ReadingProgress?,
    val shelfIds: Set<String> = emptySet(),
) {
    val status: ReadingStatus
        get() = when {
            isPlaceholder -> ReadingStatus.UNREAD
            progress == null || progress.chapterIdx == 0 && progress.charOffset == 0 && progress.percent <= 0f -> ReadingStatus.UNREAD
            progress.percent >= 0.999f -> ReadingStatus.FINISHED
            else -> ReadingStatus.READING
        }
}

data class ReadingProgress(
    val chapterIdx: Int,
    val charOffset: Int,
    val excerpt: String,
    val percent: Float,
    val updatedAt: Long,
)

data class SearchHit(
    val chapterIdx: Int,
    val chapterTitle: String,
    val offset: Int,
    val snippet: String,
)

@Serializable
data class ReadingSettings(
    val fontSizeSp: Float = 19f,
    val lineHeight: Float = 1.6f,
    val paragraphSpacingEm: Float = 0.4f,
    val firstLineIndentEm: Float = 2f,
    val marginHorizontalDp: Float = 20f,
    val marginVerticalDp: Float = 16f,
    val themeId: String = "paper",
    val fontId: String = "",
    val pageTurn: String = "cover",
    val appBrightness: Float = -1f,
    val warmth: Float = 0f,
    /** Seconds between automatic page turns while 自动翻页 is running. */
    val autoTurnIntervalSec: Float = 15f,
    /** "scroll" = 上下滚动阅读（默认）; "paged" = 左右翻页. */
    val readingMode: String = "scroll",
    /** Animation direction for paged mode: "slide" = 旧页滑出（默认）; "cover" = 新页覆盖. */
    val pageTurnStyle: String = "slide",
)

data class ThemePalette(
    val id: String,
    val name: String,
    val bg: Color,
    val text: Color,
    val secondary: Color,
    val accent: Color,
)

object Palettes {
    val all: List<ThemePalette> = listOf(
        ThemePalette("paper", "纸质", Color(0xFFF7F1E3), Color(0xFF2A2622), Color(0xFF7A7267), Color(0xFF8A5A2B)),
        ThemePalette("parchment", "羊皮纸", Color(0xFFF1E3C6), Color(0xFF3A2E22), Color(0xFF7D6B57), Color(0xFF7A4E24)),
        ThemePalette("green", "护眼绿", Color(0xFFCCE8CF), Color(0xFF203325), Color(0xFF5B7561), Color(0xFF2F6B45)),
        ThemePalette("night", "夜间", Color(0xFF121212), Color(0xFFB9B9B9), Color(0xFF7D7D7D), Color(0xFFD0A26A)),
        ThemePalette("black", "纯黑", Color(0xFF000000), Color(0xFFA8A8A8), Color(0xFF707070), Color(0xFFC9975C)),
    )

    fun byId(id: String): ThemePalette = all.firstOrNull { it.id == id } ?: all.first()
}
