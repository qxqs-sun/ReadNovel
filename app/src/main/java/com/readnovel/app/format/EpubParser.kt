package com.readnovel.app.format

import com.readnovel.app.core.model.BlockStyle
import com.readnovel.app.core.model.BlockType
import com.readnovel.app.core.model.ChapterIr
import com.readnovel.app.core.model.IrBlock
import com.readnovel.app.core.model.IrImage
import com.readnovel.app.core.model.IrSpan
import com.readnovel.app.core.util.TextUtil
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URLDecoder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class EpubParseException(message: String) : Exception(message)

data class ParsedEpub(
    val title: String,
    val author: String,
    val chapters: List<ChapterIr>,
    val chapterTitles: List<String>,
    val coverBytes: ByteArray?,
    val assets: Map<String, ByteArray>,
)

/**
 * A deliberately small EPUB 2/3 (reflowable) reader. It extracts readable blocks, a flat TOC, cover and
 * referenced images. It never loads remote resources and rejects content that needs decryption.
 */
object EpubParser {
    private const val MAX_ENTRIES = 10_000
    private const val MAX_TOTAL_UNCOMPRESSED = 500L * 1024 * 1024
    private const val MAX_SINGLE_ENTRY = 50L * 1024 * 1024
    private const val MAX_XHTML = 8L * 1024 * 1024
    private const val MAX_ASSET_TOTAL = 220L * 1024 * 1024
    private const val MAX_CSS_FILES = 64
    private const val MAX_CSS_SIZE = 1L * 1024 * 1024

    private data class ManifestItem(val id: String, val href: String, val mediaType: String, val properties: String)
    private data class ChapterRef(val path: String, val title: String?)

    fun parse(file: File, fallbackTitle: String): ParsedEpub {
        ZipFile(file).use { zip ->
            validateZip(zip)
            val entries = zip.entries().toList().associateBy { it.name }
            if (entries.containsKey("META-INF/encryption.xml")) {
                val enc = readEntryText(zip, entries["META-INF/encryption.xml"]!!)
                val encryptedRefs = Regex("""<(?:\w+:)?CipherReference[^>]*URI\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .findAll(enc).map { it.groupValues[1] }.toList()
                val nonFontEncrypted = encryptedRefs.any { ref ->
                    val lower = ref.lowercase()
                    !lower.endsWith(".ttf") && !lower.endsWith(".otf") && !lower.endsWith(".ttc")
                }
                if (nonFontEncrypted) throw EpubParseException("受保护（加密）的 EPUB 暂不支持")
            }
            val container = entries["META-INF/container.xml"]
                ?: throw EpubParseException("不是有效的 EPUB：缺少 META-INF/container.xml")
            val containerDoc = JsoupXml.parse(readEntryText(zip, container))
            val opfPath = containerDoc.byLocal("rootfile").firstOrNull()?.attr("full-path")?.let { normalizePath(it) }
                ?: throw EpubParseException("EPUB 缺少 OPF 路径")
            val opfEntry = entries[opfPath] ?: throw EpubParseException("EPUB 的 OPF 文件缺失")
            val opf = JsoupXml.parse(readEntryText(zip, opfEntry))
            val opfDir = opfPath.substringBeforeLast('/', "")

            val metadata = opf.byLocal("metadata").firstOrNull()
            var title = metadata?.byLocal("title")?.firstOrNull()?.text()?.trim().orEmpty()
            if (title.isBlank()) title = fallbackTitle
            val authors = metadata?.byLocal("creator")?.map { it.text().trim() }?.filter { it.isNotBlank() }?.distinct().orEmpty()
            val author = if (authors.isEmpty()) "未知作者" else authors.joinToString(" / ")

            val manifest = LinkedHashMap<String, ManifestItem>()
            for (item in opf.byLocal("item")) {
                val id = item.attr("id").trim()
                val href = item.attr("href").trim()
                if (id.isEmpty() || href.isEmpty()) continue
                val resolved = resolvePath(opfDir, href) ?: continue
                manifest[id] = ManifestItem(id, resolved, item.attr("media-type").trim().lowercase(), item.attr("properties"))
            }

            val spineEl = opf.byLocal("spine").firstOrNull()
            val spine = ArrayList<ChapterRef>()
            if (spineEl != null) {
                for (ref in spineEl.byLocal("itemref")) {
                    if (ref.attr("linear").equals("no", ignoreCase = true)) continue
                    val item = manifest[ref.attr("idref").trim()] ?: continue
                    if (item.mediaType == "application/xhtml+xml" || item.mediaType == "text/html" || item.href.endsWith(".xhtml", true) || item.href.endsWith(".html", true) || item.href.endsWith(".htm", true)) {
                        spine.add(ChapterRef(item.href, null))
                    }
                }
            }
            if (spine.isEmpty()) throw EpubParseException("EPUB 没有可阅读的正文")

            // TOC (nav or NCX), mapped onto spine indices.
            val spineIndex = spine.mapIndexed { i, it -> it.path to i }.toMap()
            val tocTitles = HashMap<Int, String>()
            val navItem = manifest.values.firstOrNull { it.properties.split(' ', '\t').contains("nav") }
            if (navItem != null) {
                val navText = readZipText(zip, entries[navItem.href], MAX_XHTML)
                if (navText != null) {
                    for ((label, href) in parseNav(navText)) {
                        val target = resolvePath(navItem.href.substringBeforeLast('/', ""), href) ?: continue
                        val idx = spineIndex[target] ?: continue
                        if (!tocTitles.containsKey(idx)) tocTitles[idx] = label
                    }
                }
            }
            if (tocTitles.isEmpty()) {
                val ncxId = spineEl?.attr("toc")?.trim().orEmpty()
                val ncxItem = manifest[ncxId]?.takeIf { it.mediaType == "application/x-dtbncx+xml" }
                    ?: manifest.values.firstOrNull { it.mediaType == "application/x-dtbncx+xml" }
                if (ncxItem != null) {
                    val ncxText = readZipText(zip, entries[ncxItem.href], MAX_XHTML)
                    if (ncxText != null) {
                        for ((label, src) in parseNcx(ncxText)) {
                            val target = resolvePath(ncxItem.href.substringBeforeLast('/', ""), src) ?: continue
                            val idx = spineIndex[target] ?: continue
                            if (!tocTitles.containsKey(idx)) tocTitles[idx] = label
                        }
                    }
                }
            }

            // Cover image.
            val coverBytes = findCover(zip, entries, opf, manifest, opfDir)

            // Book-level CSS (simple selectors only).
            val rules = ArrayList<CssRule>()
            var order = 0
            var cssCount = 0
            for (item in manifest.values) {
                if (item.mediaType != "text/css") continue
                if (++cssCount > MAX_CSS_FILES) break
                val cssText = readZipText(zip, entries[item.href], MAX_CSS_SIZE) ?: continue
                order = parseCss(cssText, rules, order)
            }

            val assets = LinkedHashMap<String, ByteArray>()
            var assetTotal = 0L
            val chapters = ArrayList<ChapterIr>()
            val chapterTitles = ArrayList<String>()
            for ((spineIdx, ref) in spine.withIndex()) {
                val entry = entries[ref.path] ?: continue
                if (entry.size > MAX_XHTML) throw EpubParseException("EPUB 章节文件过大")
                val html = readEntryText(zip, entry)
                val doc = JsoupHtml.parse(html)
                val styleText = doc.byLocal("style").joinToString("\n") { it.data() }
                val localRules = ArrayList<CssRule>()
                if (styleText.isNotBlank()) {
                    order = parseCss(styleText, localRules, order)
                }
                val chapterRules = rules + localRules
                val body = doc.body() ?: doc
                val chapterAssets = LinkedHashMap<String, ByteArray>()
                val builder = BlockBuilder(
                    rules = chapterRules,
                    xhtmlPath = ref.path,
                    assets = chapterAssets,
                    zip = zip,
                    entries = entries,
                )
                builder.run(body)
                var blocks = builder.finish()
                if (blocks.isEmpty()) continue
                val remaining = MAX_ASSET_TOTAL - assetTotal
                for ((k, v) in chapterAssets) {
                    if (assets.containsKey(k)) continue
                    if (v.size > remaining) continue
                    assets[k] = v
                    assetTotal += v.size
                }
                val titleFromToc = tocTitles[spineIdx]?.trim()?.takeIf { it.isNotEmpty() }
                val firstHeading = blocks.firstOrNull { it.type == BlockType.HEADING }?.spans?.joinToString("") { it.text }?.trim()
                val chapterTitle = (titleFromToc ?: firstHeading?.takeIf { it.isNotEmpty() }?.take(48) ?: "第 ${chapters.size + 1} 章")
                chapters.add(TextUtil.chapter(blocks))
                chapterTitles.add(chapterTitle)
            }
            if (chapters.isEmpty()) throw EpubParseException("EPUB 中没有可显示的文字内容")
            return ParsedEpub(title, author, chapters, chapterTitles, coverBytes, assets)
        }
    }

    // ----- container / zip helpers -----

    private fun validateZip(zip: ZipFile) {
        var count = 0
        var files = 0
        var total = 0L
        val e = zip.entries()
        while (e.hasMoreElements()) {
            val entry = e.nextElement()
            count++
            if (count > MAX_ENTRIES) throw EpubParseException("EPUB 内文件数量过多")
            if (entry.isDirectory) continue
            files++
            if (entry.size > MAX_SINGLE_ENTRY) throw EpubParseException("EPUB 内存在过大的文件")
            // ZipEntry.size may be -1 when unknown; the actual stream copy also enforces limits.
            if (entry.size > 0) {
                total += entry.size
                if (total > MAX_TOTAL_UNCOMPRESSED) throw EpubParseException("EPUB 解压后体积过大")
                if (entry.compressedSize > 0 && entry.size / entry.compressedSize > 200) {
                    throw EpubParseException("EPUB 压缩比异常")
                }
            }
        }
        if (files == 0) throw EpubParseException("EPUB 文件为空或损坏")
    }

    private fun readEntryBytes(zip: ZipFile, entry: ZipEntry, limit: Long): ByteArray {
        if (entry.size > limit) throw EpubParseException("EPUB 内文件超出大小限制")
        zip.getInputStream(entry).use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > limit) throw EpubParseException("EPUB 内文件超出大小限制")
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }

    private fun readEntryText(zip: ZipFile, entry: ZipEntry, limit: Long = MAX_XHTML): String =
        String(readEntryBytes(zip, entry, limit), Charsets.UTF_8).removePrefix("\uFEFF")

    private fun readZipText(zip: ZipFile, entry: ZipEntry?, limit: Long): String? {
        if (entry == null || entry.size > limit) return null
        return try {
            readEntryText(zip, entry, limit)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeHref(href: String): String =
        try {
            URLDecoder.decode(href.replace("+", "%2B"), "UTF-8")
        } catch (_: Exception) {
            href
        }

    private fun normalizePath(path: String): String? {
        val clean = decodeHref(path.substringBefore('#').substringBefore('?')).replace('\\', '/')
        val parts = ArrayList<String>()
        for (seg in clean.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isEmpty()) return null else parts.removeAt(parts.size - 1)
                else -> parts.add(seg)
            }
        }
        if (parts.isEmpty()) return null
        return parts.joinToString("/")
    }

    private fun resolvePath(baseDir: String, href: String): String? {
        val raw = decodeHref(href.substringBefore('#').substringBefore('?'))
        if (raw.isBlank()) return null
        val lower = raw.lowercase()
        if (lower.startsWith("http:") || lower.startsWith("https:") || lower.startsWith("//") || lower.startsWith("data:") || lower.startsWith("mailto:")) return null
        val combined = if (raw.startsWith("/")) raw.trimStart('/') else if (baseDir.isBlank()) raw else "$baseDir/$raw"
        return normalizePath(combined)
    }

    private fun findCover(
        zip: ZipFile,
        entries: Map<String, ZipEntry>,
        opf: org.jsoup.nodes.Document,
        manifest: Map<String, ManifestItem>,
        opfDir: String,
    ): ByteArray? {
        val candidates = ArrayList<String>()
        manifest.values.firstOrNull { it.properties.split(' ', '\t').contains("cover-image") }?.let { candidates.add(it.href) }
        val metaCover = opf.byLocal("meta").firstOrNull { it.attr("name").equals("cover", true) }?.attr("content")?.trim()
        if (!metaCover.isNullOrEmpty()) manifest[metaCover]?.let { candidates.add(it.href) }
        val guideCover = opf.byLocal("reference").firstOrNull { it.attr("type").equals("cover", true) }?.attr("href")
        if (!guideCover.isNullOrEmpty()) {
            resolvePath(opfDir, guideCover)?.let { candidates.add(it) }
        }
        manifest.values.firstOrNull {
            it.mediaType.startsWith("image/") && (it.id.contains("cover", true) || it.href.contains("cover", true))
        }?.let { candidates.add(it.href) }
        for (path in candidates.distinct()) {
            val entry = entries[path] ?: continue
            val bytes = try {
                readEntryBytes(zip, entry, 12L * 1024 * 1024)
            } catch (_: Exception) {
                null
            }
            if (bytes != null && bytes.isNotEmpty()) return bytes
        }
        return null
    }

    private fun parseNav(html: String): List<Pair<String, String>> {
        val doc = JsoupHtml.parse(html)
        val navs = doc.byLocal("nav")
        val toc = navs.firstOrNull { it.attr("epub:type").contains("toc", true) || it.attr("type").contains("toc", true) } ?: navs.firstOrNull() ?: return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (a in toc.select("a[href]")) {
            val label = a.text().trim()
            val href = a.attr("href").trim()
            if (label.isNotEmpty() && href.isNotEmpty()) out.add(label to href)
        }
        return out
    }

    private fun parseNcx(xml: String): List<Pair<String, String>> {
        val doc = JsoupXml.parse(xml)
        val out = ArrayList<Pair<String, String>>()
        for (point in doc.byLocal("navPoint")) {
            val label = point.byLocal("navLabel").firstOrNull()?.byLocal("text")?.firstOrNull()?.text()?.trim().orEmpty()
            val src = point.byLocal("content").firstOrNull()?.attr("src")?.trim().orEmpty()
            if (label.isNotEmpty() && src.isNotEmpty()) out.add(label to src)
        }
        return out
    }

    // ----- CSS subset -----

    private data class CssRule(val selector: SimpleSelector, val decls: Map<String, String>, val specificity: Int, val order: Int)
    private data class SimpleSelector(val tag: String?, val id: String?, val classes: List<String>) {
        fun matches(el: org.jsoup.nodes.Element): Boolean {
            if (tag != null && !el.tagName().substringAfter(':').equals(tag, true)) return false
            if (id != null && el.id() != id) return false
            if (classes.isNotEmpty()) {
                val have = el.classNames()
                if (!classes.all { have.contains(it) }) return false
            }
            return true
        }
    }

    private fun parseCss(css: String, out: MutableList<CssRule>, startOrder: Int): Int {
        var order = startOrder
        val cleaned = css.replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
        var i = 0
        while (i < cleaned.length) {
            val open = cleaned.indexOf('{', i)
            if (open < 0) break
            val close = cleaned.indexOf('}', open + 1)
            if (close < 0) break
            val prelude = cleaned.substring(i, open).trim()
            val body = cleaned.substring(open + 1, close)
            i = close + 1
            if (prelude.startsWith("@") || prelude.isEmpty()) continue
            val decls = parseDeclarations(body)
            if (decls.isEmpty()) continue
            for (sel in prelude.split(',')) {
                val simple = parseSimpleSelector(sel.trim()) ?: continue
                val specificity = (if (simple.id != null) 100 else 0) + simple.classes.size * 10 + (if (simple.tag != null) 1 else 0)
                out.add(CssRule(simple, decls, specificity, order++))
            }
        }
        return order
    }

    private fun parseSimpleSelector(raw: String): SimpleSelector? {
        if (raw.isEmpty()) return null
        if (raw.any { it.isWhitespace() || it in ">+~:*[]()" }) return null
        var rest = raw
        var tag: String? = null
        var id: String? = null
        val classes = ArrayList<String>()
        val firstDot = rest.indexOfFirst { it == '.' || it == '#' }
        if (firstDot != 0) {
            val end = if (firstDot < 0) rest.length else firstDot
            tag = rest.substring(0, end)
            rest = rest.substring(end)
        }
        while (rest.isNotEmpty()) {
            val marker = rest[0]
            if (marker != '.' && marker != '#') return null
            val rel = rest.substring(1).indexOfFirst { it == '.' || it == '#' }
            val next = if (rel < 0) rest.length else 1 + rel
            val name = rest.substring(1, next)
            if (name.isEmpty()) return null
            if (marker == '#') {
                if (id != null) return null
                id = name
            } else {
                classes.add(name)
            }
            rest = rest.substring(next)
        }
        if (tag == null && id == null && classes.isEmpty()) return null
        return SimpleSelector(tag, id, classes)
    }

    private val supportedProps = setOf(
        "font-weight", "font-style", "text-decoration", "font-size", "text-align", "text-indent",
        "margin-top", "margin-bottom", "display", "visibility", "page-break-before", "break-before", "white-space",
    )

    private fun parseDeclarations(body: String): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (part in body.split(';')) {
            val idx = part.indexOf(':')
            if (idx <= 0) continue
            val key = part.substring(0, idx).trim().lowercase()
            val value = part.substring(idx + 1).trim().lowercase().removeSuffix("!important").trim()
            if (key in supportedProps && value.isNotEmpty()) out[key] = value
        }
        return out
    }

    // ----- DOM to IR -----

    private data class InlineStyle(
        val bold: Boolean = false,
        val italic: Boolean = false,
        val underline: Boolean = false,
        val strike: Boolean = false,
        val scale: Float = 1f,
        val hidden: Boolean = false,
        val preserveWhitespace: Boolean = false,
        val align: Int = 0,
        val textIndentEm: Float? = null,
        val marginTopEm: Float? = null,
        val marginBottomEm: Float? = null,
        val breakBefore: Boolean = false,
    )

    private class BlockBuilder(
        private val rules: List<CssRule>,
        private val xhtmlPath: String,
        private val assets: MutableMap<String, ByteArray>,
        private val zip: ZipFile,
        private val entries: Map<String, ZipEntry>,
    ) {
        private val blocks = ArrayList<IrBlock>()

        fun run(body: org.jsoup.nodes.Element) {
            processContainer(body, InlineStyle())
        }

        fun finish(): List<IrBlock> = blocks

        private fun matchedDecls(el: org.jsoup.nodes.Element): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            val matched = rules.filter { it.selector.matches(el) }.sortedWith(compareBy<CssRule> { it.specificity }.thenBy { it.order })
            for (r in matched) out.putAll(r.decls)
            val inline = el.attr("style")
            if (inline.isNotBlank()) out.putAll(parseDeclarations(inline))
            return out
        }

        private fun applyStyle(parent: InlineStyle, el: org.jsoup.nodes.Element): InlineStyle {
            val tag = el.tagName().substringAfter(':').lowercase()
            var s = parent
            // Semantic defaults first.
            s = when (tag) {
                "b", "strong" -> s.copy(bold = true)
                "i", "em", "cite" -> s.copy(italic = true)
                "u", "ins" -> s.copy(underline = true)
                "s", "strike", "del" -> s.copy(strike = true)
                "small" -> s.copy(scale = s.scale * 0.85f)
                "big" -> s.copy(scale = s.scale * 1.2f)
                "sub", "sup" -> s.copy(scale = s.scale * 0.75f)
                "h1" -> s.copy(bold = true, scale = 1.5f)
                "h2" -> s.copy(bold = true, scale = 1.35f)
                "h3" -> s.copy(bold = true, scale = 1.22f)
                "h4" -> s.copy(bold = true, scale = 1.12f)
                "h5", "h6" -> s.copy(bold = true, scale = 1.05f)
                else -> s
            }
            val decls = matchedDecls(el)
            if (decls.isEmpty()) return s
            decls["font-weight"]?.let { v -> s = s.copy(bold = when (v) { "bold", "bolder", "600", "700", "800", "900" -> true; "normal", "lighter", "100", "200", "300", "400", "500" -> false; else -> s.bold }) }
            decls["font-style"]?.let { v -> if (v == "italic" || v == "oblique") s = s.copy(italic = true); if (v == "normal") s = s.copy(italic = false) }
            decls["text-decoration"]?.let { v -> s = s.copy(underline = v.contains("underline"), strike = v.contains("line-through")) }
            decls["font-size"]?.let { v -> lengthToEm(v)?.let { s = s.copy(scale = (s.scale * it).coerceIn(0.7f, 1.8f)) } }
            decls["text-align"]?.let { v -> s = s.copy(align = when (v) { "center" -> 1; "right", "end" -> 2; else -> 0 }) }
            decls["text-indent"]?.let { v -> lengthToEm(v)?.let { s = s.copy(textIndentEm = it.coerceIn(0f, 4f)) } }
            decls["margin-top"]?.let { v -> lengthToEm(v)?.let { s = s.copy(marginTopEm = it.coerceIn(0f, 2f)) } }
            decls["margin-bottom"]?.let { v -> lengthToEm(v)?.let { s = s.copy(marginBottomEm = it.coerceIn(0f, 2f)) } }
            if (decls["display"] == "none" || decls["visibility"] == "hidden") s = s.copy(hidden = true)
            decls["white-space"]?.let { v -> if (v == "pre" || v == "pre-wrap" || v == "pre-line") s = s.copy(preserveWhitespace = true) }
            (decls["page-break-before"] ?: decls["break-before"])?.let { v -> if (v == "always" || v == "page" || v == "left" || v == "right") s = s.copy(breakBefore = true) }
            return s
        }

        private fun lengthToEm(raw: String): Float? {
            val v = raw.trim().lowercase().replace("!important", "").trim()
            val m = Regex("""^(-?\d+(?:\.\d+)?)\s*(em|rem|px|pt|%|pc|in|cm|mm)?$""").find(v) ?: return null
            val num = m.groupValues[1].toFloatOrNull() ?: return null
            return when (m.groupValues[2]) {
                "em", "rem", "" -> num
                "px" -> num / 16f
                "pt" -> num / 12f
                "pc" -> num
                "in" -> num * 6f
                "cm" -> num * 2.36f
                "mm" -> num * 0.236f
                "%" -> num / 100f
                else -> null
            }
        }

        private fun processContainer(el: org.jsoup.nodes.Element, inherited: InlineStyle) {
            val own = applyStyle(inherited, el)
            if (own.hidden) return
            val buffer = ArrayList<IrSpan>()
            fun flush(style: InlineStyle, indentEm: Float? = null) {
                val spans = mergeSpans(buffer)
                buffer.clear()
                if (spans.isEmpty()) return
                val indent = when {
                    style.align == 1 -> 0f
                    indentEm != null -> indentEm
                    else -> style.textIndentEm
                }
                blocks.add(
                    IrBlock(
                        type = BlockType.PARAGRAPH,
                        spans = spans,
                        style = BlockStyle(
                            align = style.align,
                            firstLineIndentEm = indent,
                            marginTopEm = style.marginTopEm ?: 0f,
                            marginBottomEm = style.marginBottomEm,
                            preserveWhitespace = style.preserveWhitespace,
                            breakBefore = style.breakBefore,
                        ),
                    ),
                )
            }
            for (node in el.childNodes()) {
                when (node) {
                    is org.jsoup.nodes.TextNode -> addText(buffer, node.wholeText, own, first = buffer.isEmpty())
                    is org.jsoup.nodes.Element -> {
                        val tag = node.tagName().substringAfter(':').lowercase()
                        if (tag == "script" || tag == "style" || tag == "head" || tag == "noscript" || tag == "svg") continue
                        if (tag == "br") {
                            appendText(buffer, "\n", own, force = true)
                            continue
                        }
                        if (tag == "img") {
                            if (buffer.isNotEmpty()) flush(own)
                            addImage(node, applyStyle(own, node))
                            continue
                        }
                        if (tag == "hr") {
                            if (buffer.isNotEmpty()) flush(own)
                            blocks.add(IrBlock(type = BlockType.DIVIDER, style = BlockStyle(align = 1, firstLineIndentEm = 0f, marginTopEm = 0.8f, marginBottomEm = 0.8f)))
                            continue
                        }
                        if (tag in setOf("h1", "h2", "h3", "h4", "h5", "h6")) {
                            if (buffer.isNotEmpty()) flush(own)
                            val hs = applyStyle(own, node)
                            if (hs.hidden) continue
                            val spans = collectInline(node, hs)
                            if (spans.isNotEmpty()) {
                                blocks.add(
                                    IrBlock(
                                        type = BlockType.HEADING,
                                        spans = spans,
                                        style = BlockStyle(
                                            align = hs.align,
                                            firstLineIndentEm = 0f,
                                            marginTopEm = hs.marginTopEm ?: 0.8f,
                                            marginBottomEm = hs.marginBottomEm ?: 0.5f,
                                            headingLevel = tag[1].digitToIntOrNull() ?: 1,
                                            breakBefore = hs.breakBefore,
                                        ),
                                    ),
                                )
                            }
                            continue
                        }
                        if (tag in setOf("p", "li", "pre")) {
                            if (buffer.isNotEmpty()) flush(own)
                            val ps = applyStyle(own, node)
                            if (ps.hidden) continue
                            // A paragraph that wraps an image (very common in EPUBs) must be traversed as a container
                            // so the image becomes its own block instead of being swallowed by inline collection.
                            if (tag == "p" && node.byLocal("img").isNotEmpty()) {
                                processContainer(node, own)
                                continue
                            }
                            val spans = if (tag == "pre") listOf(IrSpan(node.wholeText().trim('\n'), scale = 0.92f)) else collectInline(node, ps)
                            if (spans.isNotEmpty()) {
                                buffer.addAll(spans)
                                flush(ps, indentEm = if (tag == "pre") 0f else null)
                            }
                            continue
                        }
                        if (tag == "table") {
                            if (buffer.isNotEmpty()) flush(own)
                            addTable(node, own)
                            continue
                        }
                        if (tag == "blockquote") {
                            if (buffer.isNotEmpty()) flush(own)
                            val qs = applyStyle(own, node)
                            if (qs.hidden) continue
                            processContainer(node, qs)
                            continue
                        }
                        if (tag in setOf("ul", "ol")) {
                            if (buffer.isNotEmpty()) flush(own)
                            val ls = applyStyle(own, node)
                            if (ls.hidden) continue
                            var n = 1
                            for (li in node.children()) {
                                if (li.tagName().substringAfter(':').equals("li", true)) {
                                    val lis = applyStyle(ls, li)
                                    if (lis.hidden) continue
                                    val spans = ArrayList<IrSpan>()
                                    if (tag == "ol") spans.add(IrSpan("${n++}. ", bold = false))
                                    else spans.add(IrSpan("· "))
                                    spans.addAll(collectInline(li, lis))
                                    if (spans.isNotEmpty()) {
                                        buffer.addAll(spans)
                                        flush(lis, indentEm = 0f)
                                    }
                                }
                            }
                            continue
                        }
                        if (tag in blockTags) {
                            if (buffer.isNotEmpty()) flush(own)
                            val child = applyStyle(own, node)
                            if (child.hidden) continue
                            if (hasBlockChildren(node)) {
                                processContainer(node, own)
                            } else {
                                val spans = collectInline(node, child)
                                if (spans.isNotEmpty()) {
                                    buffer.addAll(spans)
                                    flush(child)
                                }
                            }
                            continue
                        }
                        // Inline element.
                        addInlineElement(node, own, buffer)
                    }
                }
            }
            if (buffer.isNotEmpty()) flush(own)
        }

        private fun hasBlockChildren(el: org.jsoup.nodes.Element): Boolean =
            el.children().any {
                val t = it.tagName().substringAfter(':').lowercase()
                t in blockTags || t in setOf("p", "li", "pre", "table", "blockquote", "ul", "ol", "h1", "h2", "h3", "h4", "h5", "h6", "hr", "div", "img")
            }

        private fun addTable(table: org.jsoup.nodes.Element, inherited: InlineStyle) {
            val rows = table.byLocal("tr")
            if (rows.isEmpty()) {
                val spans = collectInline(table, inherited)
                if (spans.isNotEmpty()) blocks.add(IrBlock(BlockType.PARAGRAPH, spans, BlockStyle(firstLineIndentEm = 0f)))
                return
            }
            for (tr in rows) {
                val cells = tr.children().filter { it.tagName().substringAfter(':').lowercase() in setOf("td", "th") }
                val parts = cells.map { collectInline(it, applyStyle(inherited, it)).joinToString("") { s -> s.text }.trim() }.filter { it.isNotEmpty() }
                if (parts.isEmpty()) continue
                blocks.add(
                    IrBlock(
                        type = BlockType.PARAGRAPH,
                        spans = listOf(IrSpan(parts.joinToString(" · "))),
                        style = BlockStyle(firstLineIndentEm = 0f, marginBottomEm = 0.2f),
                    ),
                )
            }
        }

        private fun addImage(el: org.jsoup.nodes.Element, inherited: InlineStyle) {
            val src = el.attr("src").trim()
            if (src.isEmpty() || src.startsWith("data:", true)) return
            val target = resolvePath(xhtmlPath.substringBeforeLast('/', ""), src) ?: return
            val entry = entries[target] ?: return
            if (entry.size > 20L * 1024 * 1024) return
            val bytes = try {
                zip.getInputStream(entry).use { it.readBytes() }
            } catch (_: Exception) {
                null
            } ?: return
            if (bytes.isEmpty()) return
            val ext = target.substringAfterLast('.', "img").lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "img" }
            val asset = TextUtil.sha256(bytes).take(20) + "." + ext
            assets[asset] = bytes
            val w = el.attr("width").trim().removeSuffix("px").toIntOrNull()
            val h = el.attr("height").trim().removeSuffix("px").toIntOrNull()
            blocks.add(
                IrBlock(
                    type = BlockType.IMAGE,
                    image = IrImage(asset = asset, width = w, height = h, alt = el.attr("alt")),
                    style = BlockStyle(
                        align = if (inherited.align == 1) 1 else 0,
                        firstLineIndentEm = 0f,
                        marginTopEm = inherited.marginTopEm ?: 0.5f,
                        marginBottomEm = inherited.marginBottomEm ?: 0.5f,
                        breakBefore = inherited.breakBefore,
                    ),
                ),
            )
        }

        private fun collectInline(el: org.jsoup.nodes.Element, inherited: InlineStyle): List<IrSpan> {
            val out = ArrayList<IrSpan>()
            for (node in el.childNodes()) {
                when (node) {
                    is org.jsoup.nodes.TextNode -> addText(out, node.wholeText, inherited, first = out.isEmpty())
                    is org.jsoup.nodes.Element -> {
                        val tag = node.tagName().substringAfter(':').lowercase()
                        if (tag == "br") {
                            appendText(out, "\n", inherited, force = true)
                        } else {
                            addInlineElement(node, inherited, out)
                        }
                    }
                }
            }
            return mergeSpans(out)
        }

        private fun addInlineElement(el: org.jsoup.nodes.Element, inherited: InlineStyle, out: ArrayList<IrSpan>) {
            val tag = el.tagName().substringAfter(':').lowercase()
            if (tag == "script" || tag == "style" || tag == "svg" || tag == "img" || tag == "video" || tag == "audio") return
            val s = applyStyle(inherited, el)
            if (s.hidden) return
            for (node in el.childNodes()) {
                when (node) {
                    is org.jsoup.nodes.TextNode -> addText(out, node.wholeText, s, first = out.isEmpty())
                    is org.jsoup.nodes.Element -> {
                        if (node.tagName().substringAfter(':').equals("br", true)) appendText(out, "\n", s, force = true)
                        else addInlineElement(node, s, out)
                    }
                }
            }
        }

        private fun normalizeWhitespace(text: String, preserve: Boolean): String =
            if (preserve) text.replace("\r\n", "\n").replace('\r', '\n')
            else text.replace(Regex("[ \\t\\n\\r\\f\\u00A0]+"), " ")

        private fun addText(out: ArrayList<IrSpan>, text: String, style: InlineStyle, first: Boolean) {
            var t = normalizeWhitespace(text, style.preserveWhitespace)
            if (!style.preserveWhitespace) {
                if (out.isEmpty() && first) t = t.trimStart()
                if (t.isEmpty()) return
            }
            appendText(out, t, style, force = false)
        }

        private fun appendText(out: ArrayList<IrSpan>, text: String, style: InlineStyle, force: Boolean) {
            if (text.isEmpty() && !force) return
            val last = out.lastOrNull()
            if (last != null && last.bold == style.bold && last.italic == style.italic && last.underline == style.underline && last.strike == style.strike && last.scale == style.scale) {
                out[out.size - 1] = last.copy(text = last.text + text)
            } else {
                out.add(IrSpan(text = text, bold = style.bold, italic = style.italic, underline = style.underline, strike = style.strike, scale = style.scale))
            }
        }

        private fun mergeSpans(spans: List<IrSpan>): List<IrSpan> {
            val out = ArrayList<IrSpan>()
            for (s in spans) {
                if (s.text.isEmpty()) continue
                val last = out.lastOrNull()
                if (last != null && last.bold == s.bold && last.italic == s.italic && last.underline == s.underline && last.strike == s.strike && last.scale == s.scale) {
                    out[out.size - 1] = last.copy(text = last.text + s.text)
                } else {
                    out.add(s)
                }
            }
            // Trim trailing whitespace, remove blank paragraphs.
            if (out.isNotEmpty()) {
                val last = out.last()
                val trimmed = last.text.trimEnd()
                if (trimmed.length != last.text.length) {
                    if (trimmed.isEmpty()) out.removeAt(out.size - 1) else out[out.size - 1] = last.copy(text = trimmed)
                }
            }
            return out.filter { it.text.isNotEmpty() }
        }
    }

    private val blockTags = setOf(
        "div", "section", "article", "main", "header", "footer", "aside", "figure", "figcaption", "center",
        "body", "dl", "dt", "dd", "address", "details", "summary", "fieldset", "form",
    )
}

// Jsoup helpers kept private to the parser.
private fun org.jsoup.nodes.Document.byLocal(name: String): List<org.jsoup.nodes.Element> =
    allElements.filter { it.tagName().substringAfter(':').equals(name, ignoreCase = true) }

private fun org.jsoup.nodes.Element.byLocal(name: String): List<org.jsoup.nodes.Element> =
    allElements.filter { it.tagName().substringAfter(':').equals(name, ignoreCase = true) }

private object JsoupXml {
    fun parse(xml: String): org.jsoup.nodes.Document = org.jsoup.Jsoup.parse(xml, "", org.jsoup.parser.Parser.xmlParser())
}

private object JsoupHtml {
    fun parse(html: String): org.jsoup.nodes.Document = org.jsoup.Jsoup.parse(html, "", org.jsoup.parser.Parser.htmlParser())
}
