package com.readnovel.app.reader

import android.content.res.Resources
import android.util.TypedValue
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.model.Palettes
import com.readnovel.app.core.model.ReadingSettings
import com.readnovel.app.core.model.ThemePalette
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.db.BookEntity
import com.readnovel.app.data.db.BookmarkEntity
import com.readnovel.app.data.db.ChapterEntity
import com.readnovel.app.data.db.ProgressEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToLong

data class TextHighlight(
    val chapterIdx: Int,
    val start: Int,
    val end: Int,
)

data class ReaderUiState(
    val loading: Boolean = true,
    val book: BookEntity? = null,
    val chapters: List<ChapterEntity> = emptyList(),
    val settings: ReadingSettings = ReadingSettings(),
    val palette: ThemePalette = Palettes.byId("paper"),
    val chapterIdx: Int = 0,
    val paginated: PaginatedChapter? = null,
    val pageIdx: Int = 0,
    val percent: Float = 0f,
    val bookmarks: List<BookmarkEntity> = emptyList(),
    val error: String? = null,
    val layoutError: String? = null,
    val message: String? = null,
    val highlight: TextHighlight? = null,
    val autoTurn: Boolean = false,
    /** Scroll mode chapter-to-chapter transition: +1 forward (next chapter), -1 backward (previous), 0 none. */
    val chapterTransition: Int = 0,
)

/** Countdown shown while automatic page turning is active. Updated on its own flow to avoid recomposing the reader. */
data class AutoTurnUi(
    val remainingMs: Long = 0L,
    val intervalMs: Long = 15_000L,
) {
    val remainingSec: Int get() = kotlin.math.ceil(remainingMs / 1000.0).toInt().coerceAtLeast(0)
    val fraction: Float get() = if (intervalMs <= 0L) 0f else (remainingMs.toFloat() / intervalMs.toFloat()).coerceIn(0f, 1f)
}

data class SearchUiState(
    val query: String = "",
    val searching: Boolean = false,
    val results: List<com.readnovel.app.core.model.SearchHit>? = null,
    val failed: Boolean = false,
)

class ReaderViewModel(
    private val container: AppContainer,
    private val bookId: String,
) : ViewModel() {
    private val repo = container.libraryRepository
    private val settingsRepo = container.settingsRepository
    private val fontManager = container.fontManager
    private val resources: Resources = container.appContext.resources

    private val _state = MutableStateFlow(ReaderUiState())
    val state: StateFlow<ReaderUiState> = _state.asStateFlow()

    private val _searchState = MutableStateFlow(SearchUiState())
    val searchState: StateFlow<SearchUiState> = _searchState.asStateFlow()
    private var searchJob: Job? = null

    private val _autoTurnUi = MutableStateFlow(AutoTurnUi())
    val autoTurnUi: StateFlow<AutoTurnUi> = _autoTurnUi.asStateFlow()
    private var autoTurnJob: Job? = null
    /** Bumped on every page / chapter change so the auto-turn countdown restarts on manual turns. */
    private var pageSerial = 0L
    private var layoutPending = false

    private var viewportW = 0
    private var viewportH = 0
    private var density = 0f
    private var initialized = false
    private var pendingChapter = 0
    private var pendingOffset = 0
    private var pendingHighlight: TextHighlight? = null
    private var pendingAnimateChapter = false
    private var generation = 0
    private var layoutJob: Job? = null
    private var currentIr: ChapterIr? = null
    private var pendingProgress: ProgressEntity? = null
    private var saveJob: Job? = null

    init {
        viewModelScope.launch { loadInitial() }
        viewModelScope.launch {
            settingsRepo.settings.collect { newSettings -> onSettingsChanged(newSettings) }
        }
        viewModelScope.launch {
            repo.observeBookmarks(bookId).collect { marks ->
                _state.update { it.copy(bookmarks = marks) }
            }
        }
    }

    private suspend fun loadInitial() {
        try {
            val book = repo.getBook(bookId)
            if (book == null) {
                _state.update { it.copy(loading = false, error = "书籍不存在") }
                return
            }
            if (book.isPlaceholder) {
                _state.update { it.copy(loading = false, error = "请先重新导入原书文件，再继续阅读") }
                return
            }
            val chapters = repo.getChapters(bookId)
            if (chapters.isEmpty()) {
                _state.update { it.copy(loading = false, error = "没有可阅读的章节，请重新导入") }
                return
            }
            val progress = repo.getProgress(bookId)
            val chIdx = (progress?.chapterIdx ?: 0).coerceIn(0, chapters.lastIndex)
            val off = (progress?.charOffset ?: 0).coerceAtLeast(0)
            pendingChapter = chIdx
            pendingOffset = off
            val settings = settingsRepo.current()
            initialized = true
            _state.update {
                it.copy(
                    loading = false,
                    book = book,
                    chapters = chapters,
                    settings = settings,
                    palette = Palettes.byId(settings.themeId),
                    chapterIdx = chIdx,
                    error = null,
                )
            }
            repo.touchOpened(bookId)
            maybeStartLayout()
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.message ?: "加载书籍失败") }
        }
    }

    private fun onSettingsChanged(newSettings: ReadingSettings) {
        if (!initialized) return
        val oldState = _state.value
        if (newSettings == oldState.settings) return
        val hadPages = oldState.paginated != null
        val targetChapter = if (hadPages) oldState.chapterIdx else pendingChapter
        val targetOffset = if (hadPages) currentPageStartOffset(oldState) else pendingOffset
        // Drop the old layout immediately: its StaticLayouts were measured with the previous font metrics/colours.
        _state.update {
            it.copy(
                settings = newSettings,
                palette = Palettes.byId(newSettings.themeId),
                paginated = null,
                layoutError = null,
            )
        }
        requestLayoutAt(targetChapter, targetOffset)
    }

    fun onViewport(widthPx: Int, heightPx: Int, densityValue: Float) {
        if (widthPx <= 0 || heightPx <= 0) return
        if (widthPx == viewportW && heightPx == viewportH && densityValue == density) return
        val hadViewport = viewportW > 0
        val oldState = _state.value
        val hadPages = oldState.paginated != null
        val targetChapter = if (hadPages) oldState.chapterIdx else pendingChapter
        val targetOffset = if (hadPages) currentPageStartOffset(oldState) else pendingOffset
        viewportW = widthPx
        viewportH = heightPx
        density = densityValue
        if (!initialized) return
        if (hadViewport && hadPages) {
            // Page geometry changed; clear the stale layout until the re-layout completes.
            _state.update { it.copy(paginated = null) }
        }
        requestLayoutAt(targetChapter, targetOffset)
    }

    private fun currentPageStartOffset(s: ReaderUiState): Int {
        val pg = s.paginated ?: return pendingOffset
        val page = pg.pages.getOrNull(s.pageIdx.coerceIn(0, pg.pages.lastIndex.coerceAtLeast(0)))
        return page?.startOffset ?: pendingOffset
    }

    private fun maybeStartLayout() {
        if (!initialized || viewportW <= 0 || viewportH <= 0) return
        requestLayoutAt(pendingChapter, pendingOffset)
    }

    private fun requestLayoutAt(
        chapterIdx: Int,
        offset: Int,
        highlight: TextHighlight? = null,
        animateChapter: Boolean = false,
    ) {
        val s = _state.value
        if (s.chapters.isEmpty()) return
        val ch = chapterIdx.coerceIn(0, s.chapters.lastIndex)
        pendingChapter = ch
        pendingOffset = offset.coerceAtLeast(0)
        pendingHighlight = highlight
        pendingAnimateChapter = animateChapter
        if (viewportW <= 0 || viewportH <= 0) return
        val gen = ++generation
        layoutJob?.cancel()
        layoutPending = true
        val animate = pendingAnimateChapter
        pendingAnimateChapter = false
        layoutJob = viewModelScope.launch {
            performLayout(gen, ch, pendingOffset, animate)
        }
    }

    private suspend fun performLayout(gen: Int, chapterIdx: Int, targetOffset: Int, animateChapter: Boolean = false) {
        val snapshot = _state.value
        val meta = snapshot.chapters.getOrNull(chapterIdx) ?: return
        val settings = snapshot.settings
        val palette = Palettes.byId(settings.themeId)
        try {
            val ir = repo.loadChapter(bookId, chapterIdx)
            val geometry = PageGeometryFactory.compute(
                viewportW, viewportH, density, settings.marginHorizontalDp, settings.marginVerticalDp,
            )
            val style = buildStyle(settings, palette, density)
            val paginated = withContext(Dispatchers.Default) {
                PaginationEngine.paginate(
                    chapterIdx = chapterIdx,
                    chapter = ir,
                    assetsDir = repo.assetsDir(bookId),
                    geometry = geometry,
                    style = style,
                    defaultIndentPx = settings.firstLineIndentEm * style.fontSizePx,
                )
            }
            if (gen != generation) return
            val clampedOffset = targetOffset.coerceIn(0, ir.charLen)
            val pageIdx = findPageForOffset(paginated, clampedOffset)
            val appliedHighlight = pendingHighlight?.takeIf { it.chapterIdx == chapterIdx }?.let {
                val s = it.start.coerceIn(0, ir.charLen)
                TextHighlight(chapterIdx, s, it.end.coerceIn(s, ir.charLen))
            }
            pendingHighlight = null
            currentIr = ir
            layoutPending = false
            // Only adjacent-chapter navigation (scroll end / start, paged prev-next crossing a chapter) animates.
            // Jumping from the TOC / search / slider and re-layouts keep the immediate switch.
            val previousChapter = snapshot.chapterIdx
            val transition = if (animateChapter && snapshot.paginated != null && previousChapter != chapterIdx) {
                if (chapterIdx > previousChapter) 1 else -1
            } else 0
            _state.update {
                it.copy(
                    chapterIdx = chapterIdx,
                    paginated = paginated,
                    pageIdx = pageIdx,
                    layoutError = null,
                    highlight = appliedHighlight,
                    chapterTransition = transition,
                )
            }
            afterPageChanged()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            if (gen == generation) {
                layoutPending = false
                _state.update { it.copy(layoutError = e.message ?: "本章排版失败") }
            }
        }
    }

    private fun buildStyle(settings: ReadingSettings, palette: ThemePalette, densityValue: Float): ReaderStyle =
        buildReaderStyle(settings, palette, resources, fontManager)

    private fun afterPageChanged() {
        pageSerial++
        val s = _state.value
        val pg = s.paginated ?: return
        val page = pg.pages.getOrNull(s.pageIdx) ?: return
        val meta = s.chapters.getOrNull(s.chapterIdx) ?: return
        val total = (s.book?.totalChars ?: 1).coerceAtLeast(1)
        // +1 accounts for the paragraph separator that follows the last character of a page, so the
        // last page of the last chapter reaches exactly 100%. Clamp at the chapter end for empty chapters.
        val absEnd = (meta.charStart + page.endOffset + 1).coerceAtMost(meta.charStart + meta.charLen).coerceAtMost(total)
        val percent = (absEnd.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        _state.update { it.copy(percent = percent) }
        scheduleProgressSave(meta, page.startOffset, percent)
    }

    private fun scheduleProgressSave(meta: ChapterEntity, offset: Int, percent: Float) {
        val ir = currentIr ?: return
        val excerpt = TextUtil.excerptBefore(ir.plainText, offset)
        val entity = ProgressEntity(
            bookId = bookId,
            chapterIdx = meta.idx,
            charOffset = offset,
            excerpt = excerpt,
            percent = percent,
            updatedAt = System.currentTimeMillis(),
        )
        pendingProgress = entity
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(220)
            persistPending(entity)
        }
    }

    private suspend fun persistPending(expected: ProgressEntity? = pendingProgress) {
        val p = expected ?: return
        try {
            repo.upsertProgress(p)
            if (pendingProgress === p || pendingProgress == p) pendingProgress = null
        } catch (_: Exception) {
            // Keep pendingProgress so it can be retried on flush.
        }
    }

    /** Writes the latest progress immediately (safe to call from lifecycle callbacks and onCleared). */
    fun flushProgress() {
        val p = pendingProgress ?: return
        container.appScope.launch { persistPending(p) }
    }

    /** Advances one page (or into the next chapter). Returns false when the book has ended or no page is ready. */
    fun onNext(): Boolean {
        val s = _state.value
        val pg = s.paginated ?: return false
        if (s.layoutError != null) {
            requestLayoutAt(s.chapterIdx, currentPageStartOffset(s))
            return true
        }
        return if (s.pageIdx + 1 < pg.pageCount) {
            _state.update { it.copy(pageIdx = it.pageIdx + 1, layoutError = null, highlight = null) }
            afterPageChanged()
            true
        } else if (s.chapterIdx + 1 < s.chapters.size) {
            requestLayoutAt(s.chapterIdx + 1, 0, animateChapter = true)
            true
        } else {
            stopAutoTurn()
            _state.update { it.copy(message = "已读到全书末尾") }
            false
        }
    }

    fun onPrev() {
        val s = _state.value
        val pg = s.paginated ?: return
        if (s.layoutError != null) {
            requestLayoutAt(s.chapterIdx, currentPageStartOffset(s))
            return
        }
        if (s.pageIdx > 0) {
            _state.update { it.copy(pageIdx = (it.pageIdx - 1).coerceAtLeast(0), layoutError = null, highlight = null) }
            afterPageChanged()
        } else if (s.chapterIdx > 0) {
            requestLayoutAt(s.chapterIdx - 1, Int.MAX_VALUE, animateChapter = true)
        } else {
            _state.update { it.copy(message = "已经是第一页") }
        }
    }

    fun jumpToChapter(chapterIdx: Int) {
        requestLayoutAt(chapterIdx, 0, highlight = null)
    }

    fun jumpToOffset(chapterIdx: Int, offset: Int, highlightLength: Int = 0) {
        val s = _state.value
        val pg = s.paginated
        val hl = if (highlightLength > 0) TextHighlight(chapterIdx, offset.coerceAtLeast(0), offset.coerceAtLeast(0) + highlightLength) else null
        if (pg != null && s.chapterIdx == chapterIdx && s.chapters.getOrNull(chapterIdx) != null) {
            val pageIdx = findPageForOffset(pg, offset.coerceAtLeast(0))
            _state.update { it.copy(pageIdx = pageIdx, highlight = hl) }
            afterPageChanged()
        } else {
            requestLayoutAt(chapterIdx, offset, highlight = hl)
        }
    }

    fun jumpToPercent(percent: Float) {
        val s = _state.value
        val book = s.book ?: return
        val chapters = s.chapters
        if (chapters.isEmpty()) return
        val total = (book.totalChars.coerceAtLeast(1)).toFloat()
        val target = (percent.coerceIn(0f, 1f) * total).toInt().coerceIn(0, (book.totalChars - 1).coerceAtLeast(0))
        var idx = chapters.lastIndex
        for (i in chapters.indices) {
            val c = chapters[i]
            if (target < c.charStart + c.charLen || i == chapters.lastIndex) {
                idx = i
                break
            }
        }
        val meta = chapters[idx]
        val offset = (target - meta.charStart).coerceIn(0, meta.charLen.coerceAtLeast(0))
        jumpToOffset(idx, offset)
    }

    fun currentPageContainsBookmark(s: ReaderUiState = _state.value): Boolean {
        val pg = s.paginated ?: return false
        val page = pg.pages.getOrNull(s.pageIdx) ?: return false
        return s.bookmarks.any { it.chapterIdx == s.chapterIdx && it.charOffset >= page.startOffset && it.charOffset <= page.endOffset }
    }

    fun toggleBookmark() {
        val s = _state.value
        val book = s.book ?: return
        val pg = s.paginated ?: return
        val page = pg.pages.getOrNull(s.pageIdx) ?: return
        val meta = s.chapters.getOrNull(s.chapterIdx) ?: return
        val existing = s.bookmarks.filter { it.chapterIdx == s.chapterIdx && it.charOffset >= page.startOffset && it.charOffset <= page.endOffset }
        viewModelScope.launch {
            if (existing.isNotEmpty()) {
                existing.forEach { repo.removeBookmark(it.id) }
                _state.update { it.copy(message = "已移除书签") }
            } else {
                val excerpt = TextUtil.excerptBefore(currentIr?.plainText.orEmpty(), page.startOffset)
                repo.addBookmark(book, s.chapterIdx, meta.title, page.startOffset, excerpt.ifBlank { meta.title })
                _state.update { it.copy(message = "已添加书签") }
            }
        }
    }

    fun removeBookmark(id: String) {
        viewModelScope.launch { repo.removeBookmark(id) }
    }

    /**
     * Adds a bookmark for the current page when triggered by a gesture (swipe down in paged mode,
     * swipe left in scroll mode). Never removes an existing bookmark.
     */
    fun markBookmarkFromGesture() {
        val s = _state.value
        val book = s.book ?: return
        val pg = s.paginated ?: return
        val page = pg.pages.getOrNull(s.pageIdx) ?: return
        val meta = s.chapters.getOrNull(s.chapterIdx) ?: return
        val existing = s.bookmarks.filter { it.chapterIdx == s.chapterIdx && it.charOffset >= page.startOffset && it.charOffset <= page.endOffset }
        if (existing.isNotEmpty()) {
            _state.update { it.copy(message = "本页已有书签") }
            return
        }
        viewModelScope.launch {
            val excerpt = TextUtil.excerptBefore(currentIr?.plainText.orEmpty(), page.startOffset)
            repo.addBookmark(book, s.chapterIdx, meta.title, page.startOffset, excerpt.ifBlank { meta.title })
            _state.update { it.copy(message = "已添加书签") }
        }
    }

    /**
     * Continuous-scroll mode: the user tapped the inline "上一章" button at the top of the chapter.
     * Chapter changes in scroll mode are always manual and never triggered by reaching the boundary.
     */
    fun onScrollReachStart() {
        val s = _state.value
        if (s.paginated == null) return
        if (s.chapterIdx > 0) {
            requestLayoutAt(s.chapterIdx - 1, Int.MAX_VALUE, animateChapter = true)
        } else {
            _state.update { it.copy(message = "已经是第一章") }
        }
    }

    /** Continuous-scroll mode: the page at the top of the viewport changed while the user scrolled. */
    fun onScrolledToPage(page: Int) {
        val s = _state.value
        val pg = s.paginated ?: return
        if (page !in pg.pages.indices || page == s.pageIdx) return
        _state.update { it.copy(pageIdx = page, highlight = null) }
        afterPageChanged()
    }

    fun updateSearchQuery(query: String) {
        _searchState.value = SearchUiState(query = query)
        searchJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) return
        searchJob = viewModelScope.launch {
            delay(240)
            _searchState.update { if (it.query == query) it.copy(searching = true) else it }
            val hits: List<com.readnovel.app.core.model.SearchHit>? = try {
                withContext(Dispatchers.IO) { repo.searchBook(bookId, q, 100) }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                null
            }
            if (_searchState.value.query == query) {
                _searchState.update { it.copy(searching = false, results = hits, failed = hits == null) }
            }
        }
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchJob = null
        _searchState.value = SearchUiState()
    }

    fun updateSettings(transform: (ReadingSettings) -> ReadingSettings) {
        viewModelScope.launch { settingsRepo.update(transform) }
    }

    fun retryLayout() {
        requestLayoutAt(pendingChapter, pendingOffset)
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    // ----- automatic page turning (自动翻页) -----

    private fun autoTurnIntervalMs(): Long =
        (_state.value.settings.autoTurnIntervalSec.coerceIn(MIN_AUTO_TURN_SEC, MAX_AUTO_TURN_SEC) * 1000f).roundToLong()

    fun toggleAutoTurn() {
        if (_state.value.autoTurn) stopAutoTurn() else startAutoTurn()
    }

    fun startAutoTurn() {
        val s = _state.value
        if (s.autoTurn || s.loading || s.book == null || s.error != null) return
        val interval = autoTurnIntervalMs()
        val scrollMode = s.settings.readingMode == "scroll"
        _state.update {
            it.copy(
                autoTurn = true,
                message = if (scrollMode) {
                    "自动滚动已开启：每 ${interval / 1000L} 秒向下滚动一屏，点击屏幕中央可暂停"
                } else {
                    "自动翻页已开启：每 ${interval / 1000L} 秒一页，点击屏幕中央可暂停"
                },
            )
        }
        _autoTurnUi.value = AutoTurnUi(interval, interval)
        autoTurnJob?.cancel()
        autoTurnJob = null
        // Scroll mode is driven by ReaderPageView as a continuous, frame-by-frame downward scroll instead of a
        // per-interval page jump. The view stops at the end of the chapter and calls onAutoScrollReachedEnd().
        if (scrollMode) return
        autoTurnJob = viewModelScope.launch {
            var seenSerial = pageSerial
            var remaining = autoTurnIntervalMs()
            while (isActive && _state.value.autoTurn) {
                val cur = _state.value
                if (cur.layoutError != null) {
                    stopAutoTurn()
                    break
                }
                if (cur.paginated == null || layoutPending) {
                    // Layout is in flight (chapter switch, rotation, theme change): hold the countdown.
                    seenSerial = pageSerial
                    remaining = autoTurnIntervalMs()
                    _autoTurnUi.value = AutoTurnUi(remaining, remaining)
                    delay(AUTO_TURN_TICK_MS)
                    continue
                }
                if (pageSerial != seenSerial) {
                    // A manual turn or jump happened; restart the countdown on the new page.
                    seenSerial = pageSerial
                    remaining = autoTurnIntervalMs()
                }
                val interval = autoTurnIntervalMs().coerceAtLeast(1000L)
                _autoTurnUi.value = AutoTurnUi(remaining.coerceIn(0L, interval), interval)
                delay(AUTO_TURN_TICK_MS)
                remaining -= AUTO_TURN_TICK_MS
                if (remaining > 0L) continue
                if (!_state.value.autoTurn) break
                val advanced = onNext()
                if (!advanced) break
                seenSerial = pageSerial
                remaining = autoTurnIntervalMs()
            }
        }
    }

    fun stopAutoTurn() {
        autoTurnJob?.cancel()
        autoTurnJob = null
        if (_state.value.autoTurn) _state.update { it.copy(autoTurn = false) }
        _autoTurnUi.value = AutoTurnUi()
    }

    /** Scroll mode: the continuous auto scroll reached the end of the chapter (it never jumps chapters by itself). */
    fun onAutoScrollReachedEnd() {
        val s = _state.value
        if (!s.autoTurn) return
        stopAutoTurn()
        flushProgress()
        val hasNext = s.chapterIdx + 1 < s.chapters.size
        _state.update {
            it.copy(message = if (hasNext) "已到本章末尾，点“下一章”继续" else "已读到全书末尾")
        }
    }

    fun pageTextForAccessibility(s: ReaderUiState = _state.value): String {
        val pg = s.paginated ?: return ""
        val page = pg.pages.getOrNull(s.pageIdx) ?: return ""
        val ir = currentIr ?: return ""
        val start = page.startOffset.coerceIn(0, ir.plainText.length)
        val end = page.endOffset.coerceIn(start, ir.plainText.length)
        return ir.plainText.substring(start, end).replace(TextUtil.IMAGE_PLACEHOLDER, ' ').replace('\n', ' ')
    }

    override fun onCleared() {
        autoTurnJob?.cancel()
        flushProgress()
        super.onCleared()
    }

    companion object {
        const val AUTO_TURN_TICK_MS = 200L
        const val MIN_AUTO_TURN_SEC = 3f
        const val MAX_AUTO_TURN_SEC = 120f

        fun factory(container: AppContainer, bookId: String): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T =
                    ReaderViewModel(container, bookId) as T

                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    ReaderViewModel(container, bookId) as T
            }
    }
}
