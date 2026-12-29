package com.readnovel.app.format

import com.readnovel.app.core.model.BlockType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubParserTest {

    private fun buildEpub(extraChapter: String = "", encryptedUri: String? = null): File {
        val dir = File(System.getProperty("java.io.tmpdir"), "readnovel-epub-${System.nanoTime()}").apply { mkdirs() }
        val file = File(dir, "sample.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            fun putBytes(name: String, content: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content)
                zip.closeEntry()
            }
            put("mimetype", "application/epub+zip")
            put(
                "META-INF/container.xml",
                """<?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>""".trimIndent(),
            )
            if (encryptedUri != null) {
                put(
                    "META-INF/encryption.xml",
                    """<encryption xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><EncryptedData><CipherData><CipherReference URI="$encryptedUri"/></CipherData></EncryptedData></encryption>""",
                )
            }
            put(
                "OEBPS/content.opf",
                """<?xml version="1.0" encoding="UTF-8"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                    <dc:title>测试之书</dc:title>
                    <dc:creator>张三</dc:creator>
                    <dc:creator>李四</dc:creator>
                    <meta name="cover" content="cover-img"/>
                  </metadata>
                  <manifest>
                    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
                    <item id="css" href="styles/main.css" media-type="text/css"/>
                    <item id="c1" href="text/chapter1.xhtml" media-type="application/xhtml+xml"/>
                    <item id="c2" href="text/chapter2.xhtml" media-type="application/xhtml+xml"/>
                    <item id="img" href="images/pic.png" media-type="image/png"/>
                    <item id="cover-img" href="images/cover.jpg" media-type="image/jpeg" properties="cover-image"/>
                  </manifest>
                  <spine>
                    <itemref idref="c1"/>
                    <itemref idref="c2"/>
                  </spine>
                </package>""".trimIndent(),
            )
            put("OEBPS/images/pic.png", "FAKE-PNG-BYTES")
            put("OEBPS/images/cover.jpg", "FAKE-COVER-BYTES")
            put(
                "OEBPS/styles/main.css",
                """
                p { margin-bottom: 0.5em; }
                .center { text-align: center; text-indent: 0; }
                .bold { font-weight: bold; }
                .hidden { display: none; }
                @media screen { p { color: red; } }
                """.trimIndent(),
            )
            put(
                "OEBPS/nav.xhtml",
                """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><body>
                   <nav epub:type="toc"><ol>
                     <li><a href="text/chapter1.xhtml">第一章 初见</a></li>
                     <li><a href="text/chapter2.xhtml#end">第二章 再见</a></li>
                   </ol></nav></body></html>""",
            )
            put(
                "OEBPS/text/chapter1.xhtml",
                """<?xml version="1.0" encoding="utf-8"?>
                <html xmlns="http://www.w3.org/1999/xhtml"><head><title>c1</title></head><body>
                  <h1>第一章 初见</h1>
                  <p>第一段<strong>加粗</strong>文字。</p>
                  <p class="center">居中<em>段落</em></p>
                  <p class="hidden">不应出现的隐藏段落</p>
                  <p style="display:none">也不应出现</p>
                  <p><img src="../images/pic.png" width="100" alt="插图"/></p>
                  <hr/>
                  <p>带<span style="font-style: italic">斜体</span>和<span style="text-decoration: underline">下划线</span>，还有<u>下划二</u>。</p>
                  <blockquote><p>引用段落。</p></blockquote>
                  <ul><li>列表一</li><li>列表二</li></ul>
                  <table><tr><th>列A</th><th>列B</th></tr><tr><td>1</td><td>2</td></tr></table>
                </body></html>""",
            )
            put(
                "OEBPS/text/chapter2.xhtml",
                """<html xmlns="http://www.w3.org/1999/xhtml"><body>
                  <h2 id="end">第二章 再见</h2>
                  <p>全书完。</p>$extraChapter
                </body></html>""",
            )
        }
        file.deleteOnExit()
        return file
    }

    @Test
    fun parsesMetadataSpineTocCssImagesAndCover() {
        val parsed = EpubParser.parse(buildEpub(), "fallback.epub")
        assertEquals("测试之书", parsed.title)
        assertEquals("张三 / 李四", parsed.author)
        assertEquals(2, parsed.chapters.size)
        assertEquals(listOf("第一章 初见", "第二章 再见"), parsed.chapterTitles)
        assertEquals("FAKE-COVER-BYTES", String(parsed.coverBytes ?: ByteArray(0)))

        val c1 = parsed.chapters[0]
        val allText = c1.plainText
        assertTrue(allText.contains("第一段加粗文字。"))
        assertTrue(allText.contains("居中段落"))
        assertTrue(allText.contains("引用段落。"))
        assertTrue(allText.contains("列表一"))
        assertTrue(allText.contains("列A · 列B"))
        assertTrue(!allText.contains("不应出现"))
        assertTrue(!allText.contains("也不应出现"))

        // center paragraph: CSS class applied
        val center = c1.blocks.first { it.spans.joinToString("") { s -> s.text }.startsWith("居中") }
        assertEquals(1, center.style.align)
        assertEquals(0f, center.style.firstLineIndentEm)

        // bold span merged from <strong>
        val firstPara = c1.blocks.first { it.spans.joinToString("") { s -> s.text }.startsWith("第一段") }
        assertTrue(firstPara.spans.any { it.text.contains("加粗") && it.bold })
        val italicPara = c1.blocks.first { it.spans.joinToString("") { s -> s.text }.startsWith("带") }
        assertTrue(italicPara.spans.any { it.text.contains("斜体") && it.italic })
        assertTrue(italicPara.spans.any { it.text.contains("下划线") && it.underline })
        assertTrue(italicPara.spans.any { it.text.contains("下划二") && it.underline })

        // image + divider blocks, asset materialized
        val image = c1.blocks.first { it.type == BlockType.IMAGE }
        assertNotNull(image.image)
        val assetName = image.image!!.asset
        assertTrue(parsed.assets.containsKey(assetName))
        assertTrue(c1.blocks.any { it.type == BlockType.DIVIDER })
        assertTrue(c1.plainText.contains('\uFFFC'))
        assertEquals(c1.plainText.length, c1.charLen)

        assertTrue(parsed.chapters[1].plainText.contains("全书完。"))
    }

    @Test
    fun encryptedContentIsRejectedButFontObfuscationIsAllowed() {
        var rejected = false
        try {
            EpubParser.parse(buildEpub(encryptedUri = "OEBPS/text/chapter1.xhtml"), "x.epub")
        } catch (e: EpubParseException) {
            rejected = true
            assertTrue(e.message.orEmpty().contains("受保护"))
        }
        assertTrue(rejected)

        val fontOnly = EpubParser.parse(buildEpub(encryptedUri = "OEBPS/fonts/font.ttf"), "x.epub")
        assertEquals(2, fontOnly.chapters.size)
    }

    @Test
    fun epub2WithNcxAndNestedOpfIsParsed() {
        val dir = File(System.getProperty("java.io.tmpdir"), "readnovel-epub2-${System.nanoTime()}").apply { mkdirs() }
        val file = File(dir, "old.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            fun put(name: String, content: String) {
                zip.putNextEntry(ZipEntry(name)); zip.write(content.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            put("mimetype", "application/epub+zip")
            put("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="OPS/package.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            put(
                "OPS/package.opf",
                """<package xmlns="http://www.idpf.org/2007/opf" version="2.0" unique-identifier="uid">
                  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:title>旧书</dc:title><dc:creator>作者甲</dc:creator></metadata>
                  <manifest>
                    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
                    <item id="a" href="text/ch1.html" media-type="application/xhtml+xml"/>
                    <item id="b" href="text/ch2.html" media-type="application/xhtml+xml"/>
                    <item id="cv" href="images/cover.png" media-type="image/png"/>
                  </manifest>
                  <spine toc="ncx"><itemref idref="a"/><itemref idref="b"/></spine>
                  <guide><reference type="cover" href="images/cover.png" title="Cover"/></guide>
                </package>""",
            )
            put("OPS/images/cover.png", "EPUB2-COVER")
            put(
                "OPS/toc.ncx",
                """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><navMap>
                   <navPoint id="n1"><navLabel><text>第一回 开篇</text></navLabel><content src="text/ch1.html"/>
                     <navPoint id="n1a"><navLabel><text>小节</text></navLabel><content src="text/ch1.html#s"/></navPoint>
                   </navPoint>
                   <navPoint id="n2"><navLabel><text>第二回 继续</text></navLabel><content src="text/ch2.html"/></navPoint>
                 </navMap></ncx>""",
            )
            put("OPS/text/ch1.html", """<html xmlns="http://www.w3.org/1999/xhtml"><body><h1>第一回 开篇</h1><p>旧书第一章。</p></body></html>""")
            put("OPS/text/ch2.html", """<html xmlns="http://www.w3.org/1999/xhtml"><body><p>旧书第二章。</p></body></html>""")
        }
        file.deleteOnExit()
        val parsed = EpubParser.parse(file, "old.epub")
        assertEquals("旧书", parsed.title)
        assertEquals("作者甲", parsed.author)
        assertEquals(2, parsed.chapters.size)
        assertEquals(listOf("第一回 开篇", "第二回 继续"), parsed.chapterTitles)
        assertEquals("EPUB2-COVER", String(parsed.coverBytes ?: ByteArray(0)))
        assertTrue(parsed.chapters[1].plainText.contains("旧书第二章。"))
    }

    @Test
    fun brokenZipIsRejected() {
        val f = File.createTempFile("broken", ".epub")
        f.writeBytes("not a zip".toByteArray())
        f.deleteOnExit()
        var failed = false
        try {
            EpubParser.parse(f, "broken.epub")
        } catch (e: Exception) {
            failed = true
        }
        assertTrue(failed)
    }
}
