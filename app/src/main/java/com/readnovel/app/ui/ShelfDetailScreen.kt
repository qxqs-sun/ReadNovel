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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.UNSORTED_SHELF_ID
import kotlinx.coroutines.delay

/** 单个书柜的详情页；[shelfId] 为 [UNSORTED_SHELF_ID] 时展示尚未归类的书。 */
@Composable
fun ShelfDetailScreen(
    container: AppContainer,
    shelfId: String,
    onOpenBook: (String) -> Unit,
    onBack: () -> Unit,
) {
    val vm: LibraryViewModel = viewModel(factory = LibraryViewModel.factory(container))
    val books by vm.books.collectAsStateWithLifecycle()
    val shelves by vm.shelves.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val isUnsorted = shelfId == UNSORTED_SHELF_ID
    val shelf = shelves.firstOrNull { it.id == shelfId }

    var missing by remember(shelfId) { mutableStateOf(false) }
    LaunchedEffect(shelf, shelfId) {
        if (shelf == null) {
            delay(400)
            missing = true
        } else {
            missing = false
        }
    }

    var showManage by remember { mutableStateOf(false) }
    var classifyBook by remember { mutableStateOf<BookWithProgress?>(null) }
    var pendingDelete by remember { mutableStateOf<BookWithProgress?>(null) }
    var placeholderTip by remember { mutableStateOf<BookWithProgress?>(null) }

    val shelfBooks = remember(books, shelfId, isUnsorted) {
        val collator = java.text.Collator.getInstance(java.util.Locale.CHINA)
        val list = if (isUnsorted) books.filter { it.shelfIds.isEmpty() } else books.filter { shelfId in it.shelfIds }
        list.sortedWith(
            compareByDescending<BookWithProgress> { it.lastOpenedAt ?: Long.MIN_VALUE }
                .thenComparator { a, b -> collator.compare(a.title, b.title) },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding(),
    ) {
        SimpleTopBar(
            title = if (isUnsorted) "未分类" else (shelf?.name ?: "书柜"),
            onBack = onBack,
            actions = {
                if (!isUnsorted) {
                    IconButton(onClick = { showManage = true }) {
                        Icon(Icons.Default.Add, contentDescription = "添加书籍")
                    }
                }
            },
        )
        if (!isUnsorted && shelf == null && missing) {
            Column(
                Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text("书柜不存在或已被删除", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                Spacer(Modifier.height(16.dp))
                Button(onClick = onBack) { Text("返回书柜") }
            }
        } else {
            Text(
                if (isUnsorted) "还没有放进任何书柜的书会显示在这里。点书封右上角的菜单可以为它选择书柜。"
                else "${shelfBooks.size} 本书 · 点右上角的 + 添加或移出书籍",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 8.dp),
            )
            if (shelfBooks.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        if (isUnsorted) "没有未分类的书。\n所有书都已经放进书柜了。"
                        else "这个书柜还是空的。\n点右上角的 + 把书房里的书放进来。",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(shelfBooks, key = { it.id }) { book ->
                        GridBookCard(
                            book = book,
                            container = container,
                            onClick = {
                                if (book.isPlaceholder) placeholderTip = book else onOpenBook(book.id)
                            },
                            onClassify = { classifyBook = book },
                            onDelete = { pendingDelete = book },
                            onRemoveFromShelf = if (isUnsorted) null else {
                                {
                                    vm.removeBookFromShelf(book.id, shelfId)
                                    Toast.makeText(context, "已从《${shelf?.name ?: "书柜"}》移出", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    if (showManage && !isUnsorted) {
        ManageShelfBooksDialog(
            shelfName = shelf?.name ?: "书柜",
            books = books,
            initialSelected = remember { shelfBooks.map { it.id }.toSet() },
            onDismiss = { showManage = false },
            onConfirm = { ids ->
                vm.setShelfBooks(shelfId, ids)
                showManage = false
                Toast.makeText(context, "已更新《${shelf?.name ?: "书柜"}》", Toast.LENGTH_SHORT).show()
            },
        )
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

    placeholderTip?.let { book ->
        AlertDialog(
            onDismissRequest = { placeholderTip = null },
            title = { Text("待重新导入原书") },
            text = { Text("《${book.title}》来自备份，阅读进度和书签已经保留。请在书房重新导入同一本书的 TXT / EPUB 文件，导入后会自动合并。") },
            confirmButton = { TextButton(onClick = { placeholderTip = null }) { Text("知道了") } },
        )
    }
}

/** Check-list dialog for adding / removing books on one shelf. */
@Composable
private fun ManageShelfBooksDialog(
    shelfName: String,
    books: List<BookWithProgress>,
    initialSelected: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var selected by remember { mutableStateOf(initialSelected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("管理《$shelfName》", maxLines = 1, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    "勾选要放在这个书柜里的书，再次点击可取消勾选。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                if (books.isEmpty()) {
                    Text(
                        "书房里还没有书，先去导入一本吧。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                }
                books.forEach { book ->
                    val checked = book.id in selected
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            selected = if (checked) selected - book.id else selected + book.id
                        }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on -> selected = if (on) selected + book.id else selected - book.id },
                        )
                        Spacer(Modifier.width(4.dp))
                        Column(Modifier.weight(1f)) {
                            Text(book.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                if (book.isPlaceholder) "${book.author} · 待导入原书" else "${book.author} · ${book.chapterCount} 章",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selected) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
