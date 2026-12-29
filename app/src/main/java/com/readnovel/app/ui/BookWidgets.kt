package com.readnovel.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readnovel.app.AppContainer
import com.readnovel.app.core.model.BookWithProgress
import com.readnovel.app.core.model.ReadingStatus
import com.readnovel.app.core.model.Shelf
import com.readnovel.app.core.util.TextUtil

internal fun statusLabel(status: ReadingStatus): String = when (status) {
    ReadingStatus.UNREAD -> "未读"
    ReadingStatus.READING -> "在读"
    ReadingStatus.FINISHED -> "已读完"
}

@Composable
internal fun PillChip(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        color = bg,
        contentColor = fg,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
internal fun GridBookCard(
    book: BookWithProgress,
    container: AppContainer,
    onClick: () -> Unit,
    onClassify: () -> Unit,
    onDelete: () -> Unit,
    onRemoveFromShelf: (() -> Unit)? = null,
) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(0.68f)) {
            BookCover(book, container, Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.TopEnd)) {
                BookMenu(onClassify = onClassify, onRemoveFromShelf = onRemoveFromShelf, onDelete = onDelete)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(book.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onBackground)
        Text(
            book.author,
            style = MaterialTheme.typography.bodyMedium,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        if (book.isPlaceholder) {
            Text("待导入原书", fontSize = 11.sp, color = MaterialTheme.colorScheme.error)
        } else {
            val p = book.progress?.percent ?: 0f
            LinearProgressIndicator(
                progress = { p.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(2.dp)),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                if (book.progress == null) "未读" else "${TextUtil.formatPercent(p)} · ${statusLabel(book.status)}",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ListBookRow(
    book: BookWithProgress,
    container: AppContainer,
    onClick: () -> Unit,
    onClassify: () -> Unit,
    onDelete: () -> Unit,
    onRemoveFromShelf: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            BookCover(book, container, Modifier.width(58.dp).height(84.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(book.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(book.author, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                if (book.isPlaceholder) {
                    Text("待导入原书 · 导入同一文件后恢复进度", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                } else {
                    val p = book.progress?.percent ?: 0f
                    LinearProgressIndicator(
                        progress = { p.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (book.progress == null) "未读" else "${TextUtil.formatPercent(p)} · ${statusLabel(book.status)} · ${book.chapterCount} 章",
                        style = MaterialTheme.typography.bodyMedium,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            BookMenu(onClassify = onClassify, onRemoveFromShelf = onRemoveFromShelf, onDelete = onDelete)
        }
    }
}

@Composable
internal fun BookMenu(
    onClassify: (() -> Unit)?,
    onRemoveFromShelf: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Default.MoreVert, contentDescription = "更多操作", tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (onClassify != null) {
                DropdownMenuItem(text = { Text("加入书柜") }, onClick = { open = false; onClassify() })
            }
            if (onRemoveFromShelf != null) {
                DropdownMenuItem(text = { Text("移出本柜") }, onClick = { open = false; onRemoveFromShelf() })
            }
            if (onDelete != null) {
                DropdownMenuItem(text = { Text("删除书籍") }, onClick = { open = false; onDelete() })
            }
        }
    }
}

/**
 * Lets the user pick which shelves a single book belongs to, and create a new shelf inline.
 * [shelves] is expected to be live state from the repository so newly created shelves appear immediately.
 */
@Composable
internal fun ShelfPickerDialog(
    book: BookWithProgress,
    shelves: List<Shelf>,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
    onCreateShelf: (String, (Result<Shelf>) -> Unit) -> Unit,
) {
    var selected by remember(book.id) { mutableStateOf(book.shelfIds) }
    var creating by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("加入书柜") },
        text = {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "《${book.title}》可以同时放进多个书柜。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                if (shelves.isEmpty() && !creating) {
                    Text(
                        "还没有书柜，先新建一个吧。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
                shelves.forEach { shelf ->
                    val checked = shelf.id in selected
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            selected = if (checked) selected - shelf.id else selected + shelf.id
                        }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { on ->
                                selected = if (on) selected + shelf.id else selected - shelf.id
                            },
                        )
                        Column(Modifier.weight(1f)) {
                            Text(shelf.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${shelf.bookCount} 本",
                                style = MaterialTheme.typography.bodyMedium,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                if (creating) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { if (it.length <= 20) { newName = it; error = null } },
                        singleLine = true,
                        label = { Text("新书柜名称") },
                        supportingText = { Text("${newName.trim().length}/20") },
                        // Fixed width: fillMaxWidth() inside AlertDialog makes Compose remeasure forever.
                        modifier = Modifier.width(248.dp),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        TextButton(onClick = { creating = false; error = null }) { Text("取消") }
                        TextButton(onClick = {
                            val name = newName.trim()
                            onCreateShelf(name) { result ->
                                result.onSuccess { shelf ->
                                    selected = selected + shelf.id
                                    newName = ""
                                    creating = false
                                    error = null
                                }.onFailure { error = it.message ?: "创建失败" }
                            }
                        }) { Text("创建") }
                    }
                } else {
                    TextButton(
                        onClick = { creating = true; error = null; newName = "" },
                        contentPadding = PaddingValues(horizontal = 0.dp),
                    ) { Text("＋ 新建书柜") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(selected) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** Create / rename dialog for a shelf with local validation. */
@Composable
internal fun ShelfNameDialog(
    title: String,
    confirmLabel: String,
    initialName: String = "",
    existingNames: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var error by remember { mutableStateOf<String?>(null) }
    val trimmed = name.trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 20) { name = it; error = null } },
                    singleLine = true,
                    label = { Text("书柜名称") },
                    supportingText = { Text("${trimmed.length}/20") },
                    // Fixed width: fillMaxWidth() inside AlertDialog makes Compose remeasure forever.
                    modifier = Modifier.width(248.dp),
                )
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = when {
                    trimmed.isEmpty() -> "请输入书柜名称"
                    trimmed.length > 20 -> "书柜名称不能超过 20 个字"
                    trimmed != initialName.trim() && existingNames.any { it.equals(trimmed, ignoreCase = true) } -> "已经有同名书柜了"
                    else -> null
                }
                if (problem != null) error = problem else onConfirm(trimmed)
            }) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
