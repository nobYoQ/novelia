package cc.novelia.app.files

import cc.novelia.app.data.model.ReaderSettings
import cc.novelia.app.data.model.readingChapter
import cc.novelia.app.reader.PageLine
import cc.novelia.app.reader.chapterHeading
import cc.novelia.app.reader.paginateLines
import cc.novelia.app.reader.projectParagraphs
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubChapterPackagingTest {
    /** 同一章的两种封装。文件名、资源标题和 manifest ID 与目录章名互不相关。 */
    fun sample(version: Int, split: Boolean): ByteArray {
        val lang = if (version == 2) "en" else "es"
        val title = if (version == 2) "Northern passage" else "Travesía del norte"
        val unique = UUID.nameUUIDFromBytes("$version/$split".toByteArray()).toString()
        val blocks = listOf("<h1>$title</h1><p>Atlas.</p>", "<p><img src='art.svg' alt='Map'/></p>",
            "<p>Delta.</p><h2>Interlude</h2><p>Fin.</p>")
        val bodies = (if (split) blocks else listOf(blocks.joinToString(""))) + "<h1>Coda</h1><p>End.</p>"
        val ids = bodies.indices.map { "r" + UUID.nameUUIDFromBytes("$unique/$it".toByteArray()) }
        val paths = ids.map { "${it.reversed()}.xhtml" }
        fun html(head: String, body: String) = """<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$lang">
            <head><title>$head</title></head><body>$body</body></html>"""
        val nav = if (version == 2) "index.ncx" else "map.xhtml"
        val files = mutableMapOf(
            "META-INF/container.xml" to """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                <rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""",
            "book.opf" to """<package xmlns="http://www.idpf.org/2007/opf" version="$version.0" unique-identifier="uid">
                <metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="uid">urn:uuid:$unique</dc:identifier>
                <dc:title>Atlas $lang</dc:title><dc:language>$lang</dc:language>
                ${if (version == 3) "<meta property='dcterms:modified'>2025-01-01T00:00:00Z</meta>" else ""}</metadata>
                <manifest><item id="art" href="art.svg" media-type="image/svg+xml"/>
                <item id="directory" href="$nav" ${if (version == 3) "properties='nav' media-type='application/xhtml+xml'" else "media-type='application/x-dtbncx+xml'"}/>
                ${ids.indices.joinToString("") { "<item id='${ids[it]}' href='${paths[it]}' media-type='application/xhtml+xml'/>" }}</manifest>
                <spine ${if (version == 2) "toc='directory'" else ""}>${ids.joinToString("") { "<itemref idref='$it'/>" }}</spine></package>""",
            "art.svg" to """<svg xmlns="http://www.w3.org/2000/svg" version="1.1" width="20" height="20">
                <title>Map</title><rect width="20" height="20" fill="blue"/></svg>""",
        )
        val entries = listOf(title to paths.first(), "Coda" to paths.last())
        files[nav] = if (version == 3) html("Contents", """<nav xmlns:epub="http://www.idpf.org/2007/ops" epub:type="toc">
            <h1>Contents</h1><ol>${entries.joinToString("") { (t, p) -> "<li><a href='$p'>$t</a></li>" }}</ol></nav>""")
        else """<ncx xmlns="http://www.daisy.org/z3986/2005/ncx/" version="2005-1"><head>
            <meta name="dtb:uid" content="urn:uuid:$unique"/><meta name="dtb:depth" content="1"/>
            <meta name="dtb:totalPageCount" content="0"/><meta name="dtb:maxPageNumber" content="0"/></head>
            <docTitle><text>Atlas</text></docTitle><navMap>${entries.mapIndexed { i, (t, p) ->
                "<navPoint id='point$i' playOrder='${i + 1}'><navLabel><text>$t</text></navLabel><content src='$p'/></navPoint>"
            }.joinToString("")}</navMap></ncx>"""
        paths.forEachIndexed { i, path -> files[path] = html("Resource $i", bodies[i]) }
        return ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                val type = "application/epub+zip".toByteArray()
                zip.putNextEntry(ZipEntry("mimetype").apply {
                    method = ZipEntry.STORED; size = type.size.toLong(); crc = CRC32().apply { update(type) }.value
                })
                zip.write(type); zip.closeEntry()
                for ((path, content) in files) {
                    zip.putNextEntry(ZipEntry(path)); zip.write(content.toByteArray()); zip.closeEntry()
                }
            }
        }.toByteArray()
    }

    @Test fun sameChapterProducesTheSameTextHeadingAndPagesInBothPackageLayouts() {
        for (edition in listOf(2, 3)) {
            val views = listOf(false, true).map { split ->
                val book = DocumentTools.parse("sample.epub", sample(edition, split))
                assertEquals(if (split) 4 else 2, book.chapters.size)
                assertEquals(2, book.epubNavigation.size)
                val lookup = book.chapters.associateBy { it.id }
                val next = book.epubNavigation.last().target!!.chapterId
                val chapter = book.readingChapter(book.chapters[if (split) 2 else 0].id, lookup::getValue)
                assertEquals(next, chapter.nextId)
                assertEquals(book.epubNavigation.first().title, chapter.title)
                val view = projectParagraphs(chapter, ReaderSettings())
                assertEquals(1, view.count { it.localImageId != null })
                val lines = view.mapIndexed { i, p -> PageLine(i, 0, 1, 1, image = p.localImageId != null) }
                Triple(view, chapterHeading(chapter.title, view), paginateLines(lines, 3, 0))
            }
            assertEquals(views.first(), views.last())
        }
    }
}
