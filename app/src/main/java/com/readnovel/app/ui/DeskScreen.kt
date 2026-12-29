package com.readnovel.app.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.util.TextUtil

/** How many recently opened books the desk keeps in view. */
internal const val DESK_RECENT_LIMIT = 12

/** 书桌：最近翻开过的书。按最后打开时间倒序，最多保留 [DESK_RECENT_LIMIT] 本。 */
@Composable
fun DeskScreen(
    container: AppContainer,
    onOpenBook: (String) -> Unit,
    onGoStudy: () -> Unit,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val books by vm.books.collectAsStateWithLifecycle()
    val shelves by vm.shelves.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var classifyBook by remember { mutableStateOf<BookWithProgress?>(null) }
    var pendingDelete by remember { mutableStateOf<BookWithProgress?>(null) }

    val recent = remember(books) {
        books.filter { !it.isPlaceholder && it.lastOpenedAt != null }
            .sortedByDescending { it.lastOpenedAt ?: 0L }
            .take(DESK_RECENT_LIMIT)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        SimpleTopBar(title = "书桌")
        if (recent.isEmpty()) {
            DeskEmpty(hasBooks = books.isNotEmpty(), onGoStudy = onGoStudy)
        } else {
            val current = recent.first()
            val rest = recent.drop(1)
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        Text("书桌", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "最近翻开的书会留在这里（最多 $DESK_RECENT_LIMIT 本），方便接着读或找书。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(12.dp))
                        DeskContinueCard(book = current, container = container, onClick = { onOpenBook(current.id) })
                    }
                }
                if (rest.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("最近翻过", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                            Spacer(Modifier.width(8.dp))
                            Text("${rest.size} 本", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    items(rest, key = { it.id }) { book ->
                        GridBookCard(
                            book = book,
                            container = container,
                            onClick = { onOpenBook(book.id) },
                            onClassify = { classifyBook = book },
                            onDelete = { pendingDelete = book },
                        )
                    }
                }
            }
        }
    }

    classifyBook?.let { selected ->
        val live = books.firstOrNull { it.id == selected.id } ?: selected
        ShelfPickerDialog(
            book = live,
            shelves = shelves,
            onDismiss = { classifyBook = null },
            onConfirm = { ids ->
                vm.setBookShelves(live.id, ids)
                classifyBook = null
                Toast.makeText(
                    context,
                    if (ids.isEmpty()) "已移出全部书柜" else "已加入 ${ids.size} 个书柜",
                    Toast.LENGTH_SHORT,
                ).show()
            },
            onCreateShelf = { name, onResult -> vm.createShelf(name, onResult) },
        )
    }

    pendingDelete?.let { book ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除《${book.title}》？") },
            text = { Text("将同时删除本书的阅读进度、书签与书柜归类，且无法恢复。原文件不受影响。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteBook(book.id)
                    pendingDelete = null
                    Toast.makeText(context, "已删除", Toast.LENGTH_SHORT).show()
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun DeskEmpty(hasBooks: Boolean, onGoStudy: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text("书桌上还没有书", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(
            if (hasBooks) {
                "翻开一本书之后，它就会留在书桌上。下次想接着读时，不必再去书房里翻找。"
            } else {
                "书房里还没有书。先导入一本 TXT 或 EPUB，翻开后它就会留在书桌上。"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        Button(onClick = onGoStudy, modifier = Modifier.fillMaxWidth().height(48.dp)) {
            Text(if (hasBooks) "去书房挑一本" else "去书房导入")
        }
    }
}

@Composable
private fun DeskContinueCard(book: BookWithProgress, container: AppContainer, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(14.dp)) {
            BookCover(book, container, Modifier.width(86.dp).height(122.dp))
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text("继续阅读", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text(book.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(book.author, style = MaterialTheme.typography.bodyMedium, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                val excerpt = book.progress?.excerpt?.trim().orEmpty()
                if (excerpt.isNotEmpty()) {
                    Text(
                        "上次读到：$excerpt",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                val p = book.progress?.percent ?: 0f
                LinearProgressIndicator(
                    progress = { p.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (book.progress == null) "尚未开始" else "${TextUtil.formatPercent(p)} · ${book.chapterCount} 章",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("接着读 ›", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}
