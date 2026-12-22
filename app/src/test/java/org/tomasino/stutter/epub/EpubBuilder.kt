package org.tomasino.stutter.epub

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Builds small EPUB files for tests. Paths are relative to `OEBPS/` unless they start with `/`. */
class EpubBuilder {
    private val files = linkedMapOf<String, ByteArray>()
    var metadata = "<dc:title>Test Book</dc:title><dc:creator>Ann Author</dc:creator><dc:language>en-GB</dc:language>"
    var manifest = ""
    var spine = ""
    var spineAttributes = ""
    var guide = ""
    var versionAttribute = "version=\"3.0\""
    var opfOverride: String? = null

    fun file(path: String, text: String) = file(path, text.toByteArray())

    fun file(path: String, bytes: ByteArray) = apply {
        files[if (path.startsWith("/")) path.drop(1) else "OEBPS/$path"] = bytes
    }

    fun item(id: String, href: String, type: String = XHTML, extra: String = "") = apply {
        manifest += """<item id="$id" href="$href" media-type="$type" $extra/>"""
    }

    fun chapter(id: String, body: String, href: String = "$id.xhtml") = apply {
        item(id, href)
        spine += """<itemref idref="$id"/>"""
        file(href, xhtml(body))
    }

    fun ncx(vararg points: Pair<String, String>) = apply {
        item("ncx", "toc.ncx", "application/x-dtbncx+xml")
        spineAttributes = "toc=\"ncx\""
        val navPoints = points.joinToString("") { (label, src) ->
            "<navPoint><navLabel><text>$label</text></navLabel><content src=\"$src\"/></navPoint>"
        }
        file("toc.ncx", "<?xml version=\"1.0\"?><ncx><navMap>$navPoints</navMap></ncx>")
    }

    fun nav(listItems: String) = apply {
        item("nav", "nav.xhtml", extra = "properties=\"nav\"")
        file("nav.xhtml", xhtml("<nav epub:type=\"landmarks\"><ol><li><a href=\"x\">No</a></li></ol></nav><nav epub:type=\"toc\"><ol>$listItems</ol></nav>"))
    }

    fun build(target: File): File {
        val opf = opfOverride ?: """<?xml version="1.0"?>
            <package xmlns="http://www.idpf.org/2007/opf" $versionAttribute>
            <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">$metadata</metadata>
            <manifest>$manifest</manifest><spine $spineAttributes>$spine</spine>$guide</package>"""
        ZipOutputStream(target.outputStream()).use { zip ->
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            put("mimetype", "application/epub+zip".toByteArray())
            put(
                "META-INF/container.xml",
                """<?xml version="1.0"?><container><rootfiles>
                <rootfile full-path="OEBPS/content.opf"/><rootfile full-path="other.opf"/>
                </rootfiles></container>""".toByteArray(),
            )
            put("OEBPS/content.opf", opf.toByteArray())
            files.forEach { (name, bytes) -> put(name, bytes) }
        }
        return target
    }

    companion object {
        const val XHTML = "application/xhtml+xml"
        val JPEG = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

        fun xhtml(body: String) = """<?xml version="1.0" encoding="utf-8"?><!DOCTYPE html>
            <html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
            <head><title/><script src="x.js"/></head><body>$body</body></html>"""
    }
}
