package com.readnovel.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.readnovel.app.AppContainer
import com.readnovel.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showLicenses by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            busy = "正在导出备份…"
            scope.launch {
                val result = container.backupManager.export(context.contentResolver, uri)
                busy = null
                notice = result.fold(
                    onSuccess = {
                        "已导出：${it.bookCount} 本书、${it.progressCount} 条进度、${it.bookmarkCount} 个书签" +
                            (if (it.shelfCount > 0) "、${it.shelfCount} 个书柜（${it.membershipCount} 条归类）" else "") +
                            "，以及排版设置。\n备份不含书籍正文。"
                    },
                    onFailure = { "导出失败：${it.message}" },
                )
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            busy = "正在恢复备份…"
            scope.launch {
                val result = container.backupManager.restore(context.contentResolver, uri)
                busy = null
                notice = result.fold(
                    onSuccess = {
                        buildString {
                            append("恢复完成：匹配本机书籍 ${it.matchedBooks} 本")
                            if (it.placeholders > 0) append("，待重新导入 ${it.placeholders} 本")
                            append("；恢复进度 ${it.progressRestored} 条、书签 ${it.bookmarksRestored} 个")
                            if (it.shelvesRestored > 0 || it.membershipsRestored > 0) {
                                append("、书柜 ${it.shelvesRestored} 个（归类 ${it.membershipsRestored} 条）")
                            }
                            if (it.settingsRestored) append("、排版设置")
                            append("。")
                            if (it.placeholders > 0) append("\n标有“待导入原书”的书，导入同一文件后会自动合并进度与书签。")
                        }
                    },
                    onFailure = { "恢复失败：${it.message}" },
                )
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        SimpleTopBar(title = "设置", onBack = onBack)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
        ) {
            SectionTitle("数据与备份")
            SettingCard {
                ActionRow(
                    title = "导出备份",
                    subtitle = "书目信息、阅读进度、书签、书柜归类、排版设置；不含书籍正文",
                    onClick = {
                        val name = "readnovel-backup-${SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())}.zip"
                        exportLauncher.launch(name)
                    },
                )
                ActionRow(
                    title = "导入备份",
                    subtitle = "按文件指纹合并；找不到原书的会先保留为“待重新导入”",
                    onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                )
            }
            Hint("系统自动备份已关闭，卸载应用会清除全部本地数据。换机或卸载前，请先手动导出备份。")

            SectionTitle("纯净承诺")
            SettingCard {
                InfoRow("权限", "不声明任何权限")
                InfoRow("网络", "无 INTERNET 权限，无法联网")
                InfoRow("广告与统计", "无广告、无账号、无统计与崩溃上报 SDK")
                InfoRow("文件", "只处理你主动选择或分享给本应用的文件")
                InfoRow("系统备份", "已关闭云备份与设备迁移")
            }
            Hint("“纯净”由构建期门禁 verifyPureRelease 校验：权限列表、合并清单与依赖图任何一项不符合都会让发布构建失败。")

            SectionTitle("关于")
            SettingCard {
                InfoRow("版本", "ReadNovel ${BuildConfig.VERSION_NAME}")
                ActionRow(title = "开源许可", subtitle = "GPL-3.0-or-later 及第三方组件声明", onClick = { showLicenses = true })
                InfoRow("支持格式", "TXT（UTF-8 / UTF-16 / GB18030）、EPUB 2 / 3 重排")
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    if (busy != null) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(busy ?: "") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(0.dp))
                    Text("请稍候，不要关闭应用", modifier = Modifier.padding(start = 16.dp))
                }
            },
            confirmButton = {},
        )
    }

    notice?.let { msg ->
        AlertDialog(
            onDismissRequest = { notice = null },
            title = { Text(if (msg.startsWith("导出失败") || msg.startsWith("恢复失败")) "操作未完成" else "完成") },
            text = { Text(msg) },
            confirmButton = { TextButton(onClick = { notice = null }) { Text("知道了") } },
        )
    }

    if (showLicenses) {
        AlertDialog(
            onDismissRequest = { showLicenses = false },
            title = { Text("开源许可") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "ReadNovel 以 GNU General Public License v3.0 或更高版本发布。你可以获取、修改并再分发源代码；再分发时须以相同许可开放源代码。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "第三方组件：\n" +
                            "· AndroidX / Jetpack Compose / Room / DataStore / Navigation — Apache-2.0\n" +
                            "· Kotlin 与 kotlinx.coroutines / kotlinx.serialization — Apache-2.0\n" +
                            "· jsoup — MIT\n" +
                            "· 系统组件：StaticLayout、PdfRenderer、TextToSpeech、MediaSession（Android 平台）\n\n" +
                            "本应用不包含广告、统计、云服务或网络请求 SDK。完整许可文本见源码仓库的 LICENSE 与 THIRD_PARTY_NOTICES.md。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showLicenses = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 8.dp),
    )
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun ActionRow(title: String, subtitle: String, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(2.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(end = 14.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun Hint(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 12.sp,
        lineHeight = 18.sp,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 10.dp),
    )
}
