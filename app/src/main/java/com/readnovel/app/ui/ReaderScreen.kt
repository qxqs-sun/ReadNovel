package com.readnovel.app.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.Palettes
import com.readnovel.app.core.model.ReadingSettings
import com.readnovel.app.core.model.SearchHit
import com.readnovel.app.core.model.ThemePalette
import com.readnovel.app.core.util.TextUtil
import com.readnovel.app.data.FontItem
import com.readnovel.app.reader.PageGeometryFactory
import com.readnovel.app.reader.ReaderPageView
import com.readnovel.app.reader.ReaderUiState
import com.readnovel.app.reader.ReaderViewModel
import com.readnovel.app.reader.buildReaderStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private enum class ReaderSheet { TOC, TYPOGRAPHY }

private fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun clockText(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

private data class BatteryInfo(val percent: Int = -1, val charging: Boolean = false)

private fun parseBatteryIntent(intent: Intent?): BatteryInfo? {
    intent ?: return null
    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
    if (level < 0 || scale <= 0) return null
    val percent = ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
    val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
    return BatteryInfo(percent, charging)
}

/** Live battery level for the reader header. Uses only the sticky system broadcast, no permission needed. */
@Composable
private fun rememberBatteryInfo(): BatteryInfo {
    val context = LocalContext.current
    var info by remember { mutableStateOf(BatteryInfo()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                parseBatteryIntent(intent)?.let { info = it }
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val sticky = try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } catch (_: Exception) {
            null
        }
        val parsed = parseBatteryIntent(sticky)
        if (parsed != null) {
            info = parsed
        } else {
            val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
            if (bm != null) {
                val pct = try {
                    bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                } catch (_: Exception) {
                    -1
                }
                if (pct in 0..100) info = BatteryInfo(pct, bm.isCharging)
            }
        }
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }
    return info
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    container: AppContainer,
    bookId: String,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val vm: ReaderViewModel = viewModel(factory = ReaderViewModel.factory(container, bookId))
    val state by vm.state.collectAsStateWithLifecycle()
    val searchState by vm.searchState.collectAsStateWithLifecycle()
    val autoTurnUi = vm.autoTurnUi.collectAsStateWithLifecycle()
    val palette = state.palette
    val density = LocalDensity.current.density
    val pageView = remember { ReaderPageView(context) }

    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var menuVisible by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<ReaderSheet?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    val clock by produceState(initialValue = clockText()) {
        while (true) {
            delay(20_000)
            value = clockText()
        }
    }
    val battery = rememberBatteryInfo()

    val geometry = remember(viewport, density, state.settings.marginHorizontalDp, state.settings.marginVerticalDp) {
        if (viewport.width > 0 && viewport.height > 0) {
            PageGeometryFactory.compute(
                viewport.width, viewport.height, density,
                state.settings.marginHorizontalDp, state.settings.marginVerticalDp,
            )
        } else null
    }

    LaunchedEffect(viewport, density) {
        if (viewport.width > 0 && viewport.height > 0) vm.onViewport(viewport.width, viewport.height, density)
    }

    // Immersive reading: hide system bars while in the reader, keep screen on, restore on exit.
    DisposableEffect(Unit) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (window != null) {
                WindowCompat.getInsetsController(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val attrs = window.attributes
                attrs.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = attrs
            }
        }
    }

    LaunchedEffect(state.settings.appBrightness) {
        val window = activity?.window ?: return@LaunchedEffect
        val attrs = window.attributes
        attrs.screenBrightness = if (state.settings.appBrightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            state.settings.appBrightness.coerceIn(0.01f, 1f)
        }
        window.attributes = attrs
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                vm.stopAutoTurn()
                vm.flushProgress()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            vm.stopAutoTurn()
            vm.flushProgress()
        }
    }

    // Any overlay (menu, TOC, typography, search) pauses automatic page turning.
    LaunchedEffect(menuVisible, sheet, showSearch) {
        if (menuVisible || sheet != null || showSearch) vm.stopAutoTurn()
    }

    LaunchedEffect(state.message) {
        val m = state.message
        if (m != null) {
            Toast.makeText(context, m, Toast.LENGTH_SHORT).show()
            vm.consumeMessage()
        }
    }

    BackHandler(enabled = showSearch || sheet != null || menuVisible) {
        when {
            showSearch -> {
                showSearch = false
                vm.clearSearch()
            }
            sheet != null -> sheet = null
            else -> menuVisible = false
        }
    }

    Box(Modifier.fillMaxSize().background(palette.bg)) {
        when {
            state.loading || (state.book == null && state.error == null) -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = palette.accent)
                }
            }
            state.error != null -> {
                Column(
                    Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(state.error ?: "无法打开书籍", color = palette.text, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = { vm.flushProgress(); onBack() },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    ) { Text("返回书房") }
                }
            }
            else -> {
                Box(Modifier.fillMaxSize().background(palette.bg)) {
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        AndroidView(
                            factory = { pageView },
                            modifier = Modifier.fillMaxSize().onSizeChanged { viewport = it },
                            update = { v ->
                                v.onPrev = { vm.onPrev() }
                                v.onNext = { vm.onNext() }
                                v.onCenterTap = { menuVisible = !menuVisible }
                                v.onScrollPage = { page -> vm.onScrolledToPage(page) }
                                v.onScrollEnd = { vm.onNext() }
                                v.onScrollStart = { vm.onScrollReachStart() }
                                v.onBookmarkSwipe = { vm.markBookmarkFromGesture() }
                                v.onAutoScrollEnd = { vm.onAutoScrollReachedEnd() }
                                val pg = state.paginated
                                val geo = geometry
                                if (pg == null || geo == null) {
                                    v.clearPage()
                                } else {
                                    val style = buildReaderStyle(state.settings, palette, context.resources, container.fontManager)
                                    val title = state.chapters.getOrNull(state.chapterIdx)?.title ?: state.book?.title.orEmpty()
                                    val auto = autoTurnUi.value
                                    v.setPage(
                                        paginated = pg,
                                        pageIndex = state.pageIdx,
                                        geometry = geo,
                                        style = style,
                                        palette = palette,
                                        headerTitle = title,
                                        clockText = clock,
                                        percentText = TextUtil.formatPercent(state.percent),
                                        isBookmarked = vm.currentPageContainsBookmark(state),
                                        animate = state.settings.pageTurn != "none",
                                        warmth = state.settings.warmth,
                                        highlight = state.highlight,
                                        accessibilityPageText = vm.pageTextForAccessibility(state),
                                        autoTurnActive = state.autoTurn,
                                        autoTurnRemainingMs = auto.remainingMs,
                                        autoTurnTotalMs = auto.intervalMs,
                                        batteryPercent = battery.percent,
                                        batteryCharging = battery.charging,
                                        readingMode = state.settings.readingMode,
                                        pageTurnStyle = state.settings.pageTurnStyle,
                                        chapterTransition = state.chapterTransition,
                                        hasPrevChapter = state.chapterIdx > 0,
                                        hasNextChapter = state.chapterIdx < state.chapters.lastIndex,
                                    )
                                }
                            },
                        )
                        if (state.paginated == null && state.layoutError == null) {
                            CircularProgressIndicator(Modifier.align(Alignment.Center), color = palette.accent)
                        }
                        state.layoutError?.let { err ->
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp).fillMaxWidth(),
                            ) {
                                Row(Modifier.padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text("排版失败：$err", color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                    TextButton(onClick = { vm.retryLayout() }) { Text("重试") }
                                }
                            }
                        }
                    }

                    if (menuVisible && !showSearch && sheet == null) {
                        ReaderMenuOverlay(
                            state = state,
                            palette = palette,
                            bookmarked = vm.currentPageContainsBookmark(state),
                            autoTurn = state.autoTurn,
                            onBack = { vm.flushProgress(); onBack() },
                            onToggleBookmark = { vm.toggleBookmark() },
                            onOpenToc = { sheet = ReaderSheet.TOC },
                            onOpenSearch = { menuVisible = false; vm.clearSearch(); showSearch = true },
                            onOpenTypography = { sheet = ReaderSheet.TYPOGRAPHY },
                            onToggleAutoTurn = {
                                vm.toggleAutoTurn()
                                menuVisible = false
                            },
                            onJumpPercent = { v -> vm.jumpToPercent(v); menuVisible = false },
                            onDismiss = { menuVisible = false },
                        )
                    }

                    if (showSearch) {
                        SearchOverlay(
                            palette = palette,
                            searchState = searchState,
                            onQueryChange = { vm.updateSearchQuery(it) },
                            onPick = { hit ->
                                val highlightLength = searchState.query.trim().length
                                showSearch = false
                                vm.clearSearch()
                                vm.jumpToOffset(hit.chapterIdx, hit.offset, highlightLength)
                            },
                            onClose = {
                                showSearch = false
                                vm.clearSearch()
                            },
                        )
                    }
                }
            }
        }
    }

    when (sheet) {
        ReaderSheet.TOC -> {
            ModalBottomSheet(
                onDismissRequest = { sheet = null },
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                TocSheetContent(
                    state = state,
                    onSelectChapter = { idx ->
                        sheet = null
                        menuVisible = false
                        vm.jumpToChapter(idx)
                    },
                    onSelectBookmark = { ch, off ->
                        sheet = null
                        menuVisible = false
                        vm.jumpToOffset(ch, off)
                    },
                    onDeleteBookmark = { id -> vm.removeBookmark(id) },
                )
            }
        }
        ReaderSheet.TYPOGRAPHY -> {
            ModalBottomSheet(
                onDismissRequest = { sheet = null },
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                TypographySheetContent(
                    container = container,
                    settings = state.settings,
                    onUpdate = { transform -> vm.updateSettings(transform) },
                )
            }
        }
        null -> Unit
    }
}

// ---------------------------------------------------------------------------------------------
// Reading menu overlay
// ---------------------------------------------------------------------------------------------

@Composable
private fun ReaderMenuOverlay(
    state: ReaderUiState,
    palette: ThemePalette,
    bookmarked: Boolean,
    autoTurn: Boolean,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenToc: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenTypography: () -> Unit,
    onToggleAutoTurn: () -> Unit,
    onJumpPercent: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val chapterTitle = state.chapters.getOrNull(state.chapterIdx)?.title ?: state.book?.title.orEmpty()
    val bookTitle = state.book?.title.orEmpty()
    val pageCount = state.paginated?.pageCount ?: 0
    var dragValue by remember { mutableFloatStateOf(-1f) }
    val noIndication = remember { MutableInteractionSource() }
    val compactButton = PaddingValues(horizontal = 8.dp, vertical = 4.dp)

    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f))) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Surface(
                color = palette.bg,
                shadowElevation = 6.dp,
                shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回书房", tint = palette.text) }
                    Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(chapterTitle, color = palette.text, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            "$bookTitle · ${TextUtil.formatPercent(state.percent)}",
                            color = palette.secondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onToggleBookmark, colors = ButtonDefaults.textButtonColors(contentColor = if (bookmarked) palette.accent else palette.text)) {
                        Text(if (bookmarked) "已加书签" else "书签", fontWeight = if (bookmarked) FontWeight.Bold else FontWeight.Normal)
                    }
                    TextButton(onClick = onOpenToc, colors = ButtonDefaults.textButtonColors(contentColor = palette.text)) { Text("目录") }
                }
            }
            Spacer(Modifier.weight(1f).fillMaxWidth().clickable(interactionSource = noIndication, indication = null) { onDismiss() })
            Surface(
                color = palette.bg,
                shadowElevation = 8.dp,
                shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = onOpenSearch, contentPadding = compactButton, colors = ButtonDefaults.textButtonColors(contentColor = palette.text)) { Text("搜索本书") }
                        TextButton(onClick = onOpenTypography, contentPadding = compactButton, colors = ButtonDefaults.textButtonColors(contentColor = palette.text)) { Text("排版与主题") }
                        val scrollReading = state.settings.readingMode == "scroll"
                        TextButton(onClick = onToggleAutoTurn, contentPadding = compactButton, colors = ButtonDefaults.textButtonColors(contentColor = palette.text)) {
                            Text(
                                when {
                                    scrollReading && autoTurn -> "停止滚动"
                                    scrollReading -> "自动滚动"
                                    autoTurn -> "停止翻页"
                                    else -> "自动翻页"
                                },
                                fontWeight = if (autoTurn) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "第 ${(state.pageIdx + 1).coerceAtMost(pageCount.coerceAtLeast(1))} / ${pageCount.coerceAtLeast(1)} 页 · 第 ${state.chapterIdx + 1} / ${state.chapters.size.coerceAtLeast(1)} 章",
                            color = palette.secondary,
                            fontSize = 12.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        Text("全书 ${TextUtil.formatPercent(state.percent)}", color = palette.secondary, fontSize = 12.sp)
                    }
                    Slider(
                        value = if (dragValue >= 0f) dragValue else state.percent,
                        onValueChange = { dragValue = it },
                        onValueChangeFinished = {
                            val v = dragValue
                            dragValue = -1f
                            if (v >= 0f) onJumpPercent(v)
                        },
                        valueRange = 0f..1f,
                        colors = SliderDefaults.colors(
                            thumbColor = palette.accent,
                            activeTrackColor = palette.accent,
                            inactiveTrackColor = palette.secondary.copy(alpha = 0.25f),
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val scrollReading = state.settings.readingMode == "scroll"
                        Text(
                            if (scrollReading) "上下滚动 · 左滑书签 · 章末点“下一章”"
                            else "点击/左右滑动翻页 · 下滑加书签",
                            color = palette.secondary.copy(alpha = 0.75f),
                            fontSize = 11.sp,
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            if (scrollReading) "每 ${state.settings.autoTurnIntervalSec.roundToInt()} 秒自动滚动"
                            else "每 ${state.settings.autoTurnIntervalSec.roundToInt()} 秒自动翻页",
                            color = palette.secondary.copy(alpha = 0.75f),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// TOC / Bookmarks sheet
// ---------------------------------------------------------------------------------------------

@Composable
private fun TocSheetContent(
    state: ReaderUiState,
    onSelectChapter: (Int) -> Unit,
    onSelectBookmark: (Int, Int) -> Unit,
    onDeleteBookmark: (String) -> Unit,
) {
    var tab by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    val chapters = state.chapters
    LaunchedEffect(tab) {
        if (tab == 0 && chapters.isNotEmpty()) {
            listState.scrollToItem(state.chapterIdx.coerceIn(0, chapters.lastIndex))
        }
    }
    Column(
        Modifier.fillMaxWidth().fillMaxHeight(0.72f).padding(horizontal = 16.dp).navigationBarsPadding(),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetPill("目录 · ${chapters.size} 章", tab == 0) { tab = 0 }
            SheetPill("书签 · ${state.bookmarks.size}", tab == 1) { tab = 1 }
        }
        if (tab == 0) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 20.dp)) {
                itemsIndexed(chapters, key = { _, c -> c.idx }) { idx, ch ->
                    val current = idx == state.chapterIdx
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (current) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp).clip(RoundedCornerShape(10.dp)).clickable { onSelectChapter(idx) },
                    ) {
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "%02d".format(idx + 1),
                                color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontSize = 12.sp,
                                modifier = Modifier.width(34.dp),
                            )
                            Text(
                                ch.title,
                                color = MaterialTheme.colorScheme.onSurface,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (current) Text("在读", color = MaterialTheme.colorScheme.primary, fontSize = 11.sp)
                        }
                    }
                }
            }
        } else {
            if (state.bookmarks.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text(
                        "还没有书签。\n阅读时点击屏幕中央，再点“书签”即可添加。",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 20.dp)) {
                    items(state.bookmarks, key = { it.id }) { bm ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { onSelectBookmark(bm.chapterIdx, bm.charOffset) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(bm.chapterTitle, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(2.dp))
                                Text(bm.excerpt.ifBlank { "书签" }, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onDeleteBookmark(bm.id) }) {
                                Icon(Icons.Default.Delete, contentDescription = "删除书签", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clip(CircleShape).clickable(onClick = onClick),
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp))
    }
}

// ---------------------------------------------------------------------------------------------
// Typography sheet
// ---------------------------------------------------------------------------------------------

@Composable
private fun TypographySheetContent(
    container: AppContainer,
    settings: ReadingSettings,
    onUpdate: ((ReadingSettings) -> ReadingSettings) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var fonts by remember { mutableStateOf(container.fontManager.listFonts()) }
    var fontMessage by remember { mutableStateOf<String?>(null) }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val r = container.fontManager.importFont(context.contentResolver, uri)
                r.onSuccess { id ->
                    fonts = container.fontManager.listFonts()
                    fontMessage = null
                    onUpdate { it.copy(fontId = id) }
                }.onFailure { e ->
                    fontMessage = e.message ?: "导入字体失败"
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.86f)
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
    ) {
        Text("主题", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Palettes.all.forEach { p ->
                val selected = p.id == settings.themeId
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onUpdate { it.copy(themeId = p.id) } }.padding(4.dp),
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(p.bg)
                            .border(if (selected) 2.5.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) { Text("文", color = p.text, fontSize = 17.sp, fontWeight = FontWeight.Medium) }
                    Spacer(Modifier.height(4.dp))
                    Text(p.name, fontSize = 12.sp, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }

        Text("排版", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
        SheetSlider(
            label = "字号",
            value = settings.fontSizeSp,
            range = 12f..36f,
            valueText = { "${it.roundToInt()} sp" },
            onCommit = { v -> onUpdate { it.copy(fontSizeSp = v.roundToInt().toFloat()) } },
        )
        SheetSlider(
            label = "行距",
            value = settings.lineHeight,
            range = 1.2f..2.2f,
            valueText = { "%.2f×".format(it) },
            onCommit = { v -> onUpdate { it.copy(lineHeight = (v * 20f).roundToInt() / 20f) } },
        )
        SheetSlider(
            label = "段间距",
            value = settings.paragraphSpacingEm,
            range = 0f..1.5f,
            valueText = { "%.1f em".format(it) },
            onCommit = { v -> onUpdate { it.copy(paragraphSpacingEm = (v * 10f).roundToInt() / 10f) } },
        )
        SheetSlider(
            label = "首行缩进",
            value = settings.firstLineIndentEm,
            range = 0f..4f,
            valueText = { "${it.roundToInt()} em" },
            onCommit = { v -> onUpdate { it.copy(firstLineIndentEm = v.roundToInt().toFloat()) } },
        )
        SheetSlider(
            label = "页边距",
            value = settings.marginHorizontalDp,
            range = 8f..40f,
            valueText = { "${it.roundToInt()} dp" },
            onCommit = { v -> onUpdate { it.copy(marginHorizontalDp = v.roundToInt().toFloat()) } },
        )

        Text("阅读方式", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetPill("上下滚动", settings.readingMode == "scroll") { onUpdate { it.copy(readingMode = "scroll") } }
            SheetPill("左右翻页", settings.readingMode == "paged") { onUpdate { it.copy(readingMode = "paged") } }
        }
        Text("翻页动画", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetPill("覆盖", settings.pageTurn != "none") { onUpdate { it.copy(pageTurn = "cover") } }
            SheetPill("无动画", settings.pageTurn == "none") { onUpdate { it.copy(pageTurn = "none") } }
        }
        Text("覆盖方向（左右翻页时）", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 14.dp, bottom = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetPill("旧页滑出", settings.pageTurnStyle != "cover") { onUpdate { it.copy(pageTurnStyle = "slide") } }
            SheetPill("新页覆盖", settings.pageTurnStyle == "cover") { onUpdate { it.copy(pageTurnStyle = "cover") } }
        }
        val scrollReading = settings.readingMode == "scroll"
        SheetSlider(
            label = if (scrollReading) "自动滚动速度" else "自动翻页间隔",
            value = settings.autoTurnIntervalSec.coerceIn(3f, 120f),
            range = 3f..120f,
            valueText = { if (scrollReading) "${it.roundToInt()} 秒 / 屏" else "${it.roundToInt()} 秒" },
            onCommit = { v -> onUpdate { it.copy(autoTurnIntervalSec = v.roundToInt().toFloat()) } },
        )
        Text(
            "上下滚动：连续拖动、松手带惯性；章节切换以手动为准——滚到章末出现“下一章”按钮、滚到章首出现“上一章”按钮，点击后才换章（滚动与惯性不会自动跳章）；向左滑动给当前页加书签，也可以点屏幕右侧 / 左侧区域滚一屏。" +
                "左右翻页：点击/左右滑动翻页，下滑可加书签；“旧页滑出”为当前页沿阅读方向滑走，“新页覆盖”为下一页从右侧覆上来。" +
                "自动翻页：滚动模式下是连续自动向下滚动（每 N 秒滚一屏的速度，到本章末尾自动暂停，不会自动跳章）；翻页模式下每 N 秒翻一页；点击屏幕中央可暂停。",
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("字体", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 18.dp, bottom = 8.dp))
        val fontItems = remember(fonts, settings.fontId) { fonts }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetPill("系统默认", settings.fontId.isEmpty()) { onUpdate { it.copy(fontId = "") } }
            fontItems.forEach { f: FontItem ->
                SheetPill(f.name, settings.fontId == f.id) { onUpdate { it.copy(fontId = f.id) } }
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = { fontPicker.launch(arrayOf("*/*")) }) { Text("导入字体（TTF / OTF）") }
        fontMessage?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp)) }
        Text(
            "字体文件只保存在本机，单个不超过 20 MB。请确保你拥有所导入字体的使用授权。",
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        Text("亮度与护眼", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 18.dp, bottom = 2.dp))
        SheetSlider(
            label = "应用内亮度",
            value = if (settings.appBrightness < 0f) 0.5f else settings.appBrightness,
            range = 0.01f..1f,
            valueText = { if (settings.appBrightness < 0f) "跟随系统" else "${(it * 100).roundToInt()}%" },
            onCommit = { v -> onUpdate { it.copy(appBrightness = v.coerceIn(0.01f, 1f)) } },
        )
        if (settings.appBrightness >= 0f) {
            TextButton(onClick = { onUpdate { it.copy(appBrightness = -1f) } }, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("改回跟随系统亮度") }
        }
        SheetSlider(
            label = "暖色",
            value = settings.warmth,
            range = 0f..0.2f,
            valueText = { if (it <= 0.005f) "关闭" else "${(it * 100).roundToInt()}%" },
            onCommit = { v -> onUpdate { it.copy(warmth = (v * 100f).roundToInt() / 100f) } },
        )
        Text(
            "所有设置即时生效并自动保存；修改字号、字体、行距或边距后会从当前位置重新分页，不会丢失阅读位置。",
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun SheetSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: (Float) -> String,
    onCommit: (Float) -> Unit,
) {
    var local by remember(value) { mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive)) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.weight(1f))
            Text(valueText(local), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onCommit(local) },
            valueRange = range,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Search overlay
// ---------------------------------------------------------------------------------------------

@Composable
private fun SearchOverlay(
    palette: ThemePalette,
    searchState: com.readnovel.app.reader.SearchUiState,
    onQueryChange: (String) -> Unit,
    onPick: (SearchHit) -> Unit,
    onClose: () -> Unit,
) {
    val query = searchState.query
    val results = searchState.results
    val searching = searchState.searching
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    Surface(color = palette.bg, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().background(palette.bg).windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "关闭搜索", tint = palette.text) }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f).focusRequester(focusRequester),
                    placeholder = { Text("搜索本书内容", color = palette.secondary.copy(alpha = 0.8f)) },
                    singleLine = true,
                    textStyle = TextStyle(color = palette.text, fontSize = 16.sp),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.text,
                        unfocusedTextColor = palette.text,
                        cursorColor = palette.accent,
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.secondary.copy(alpha = 0.45f),
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                    ),
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, contentDescription = "清除", tint = palette.secondary) }
                }
            }
            when {
                query.isBlank() -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("输入关键词，在当前书籍中查找。\n支持中文与英文，英文不区分大小写。", color = palette.secondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                searching -> {
                    Column(Modifier.fillMaxWidth()) {
                        LinearProgressIndicator(Modifier.fillMaxWidth(), color = palette.accent, trackColor = palette.secondary.copy(alpha = 0.2f))
                        Spacer(Modifier.height(14.dp))
                        Text("正在搜索…", color = palette.secondary, modifier = Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                searchState.failed -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("搜索失败，请重试。", color = palette.secondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                results.isNullOrEmpty() -> {
                    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                        Text("没有找到“${query.trim()}”", color = palette.secondary, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                else -> {
                    val list = results.orEmpty()
                    Text(
                        "找到 ${list.size} 处" + if (list.size >= 100) "（仅显示前 100 处，可输入更具体的关键词）" else "",
                        color = palette.secondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 4.dp),
                    )
                    LazyColumn(Modifier.fillMaxSize().navigationBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(list) { hit ->
                            Column(
                                Modifier.fillMaxWidth().clickable { onPick(hit) }.padding(horizontal = 20.dp, vertical = 10.dp),
                            ) {
                                Text(hit.chapterTitle, color = palette.accent, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(2.dp))
                                Text(hit.snippet, color = palette.text, fontSize = 15.sp, lineHeight = 22.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
