package org.tomasino.stutter.epub

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.util.zip.ZipFile

/**
 * Reads EPUB 2 and EPUB 3 files. Features are detected rather than inferred from the declared
 * version, because hybrid and mislabeled files are common.
 */
class EpubParser(private val limits: EpubLimits = EpubLimits()) {

    fun parse(file: File): EpubResult {
        if (file.length() > limits.maxFileBytes) return EpubResult.Error(EpubError.TooLarge)
        return try {
            ZipFile(file).use { zip -> EpubResult.Success(Reader(zip).read()) }
        } catch (ex: EpubException) {
            EpubResult.Error(ex.reason, ex)
        } catch (ex: IOException) {
            EpubResult.Error(EpubError.NotAnEpub, ex)
        } catch (ex: IllegalArgumentException) {
            // Malformed entry names.
            EpubResult.Error(EpubError.NotAnEpub, ex)
        }
    }

    private class EpubException(val reason: EpubError) : Exception(reason.name)

    private class ManifestItem(
        val id: String,
        val path: String,
        val mediaType: String,
        val properties: Set<String>,
        val fallback: String?,
    )

    private class TocEntry(val title: String, val path: String, val fragment: String?)

    private class SpineSection(val path: String, val content: ExtractedSection, val firstBlock: Int)

    private inner class Reader(private val zip: ZipFile) {
        private val entriesByLowercaseName by lazy {
            zip.entries().asSequence().associateBy { it.name.lowercase() }
        }
        private var textBytesRead = 0L

        fun read(): EpubBook {
            val container = readXml(CONTAINER_PATH) ?: throw EpubException(EpubError.NotAnEpub)
            val opfPath = container.elements("rootfile")
                .map { it.attr("full-path") }
                .firstOrNull { it.isNotBlank() }
                ?.let { resolvePath("", it) }
                ?: throw EpubException(EpubError.NotAnEpub)
            rejectDrm()

            val opf = readXml(opfPath) ?: throw EpubException(EpubError.NotAnEpub)
            val manifest = readManifest(opf, opfPath)
            val nav = manifest.values.firstOrNull { "nav" in it.properties }
            val sections = readSpine(opf, manifest, nav)
            val chapters = buildChapters(sections, readToc(opf, manifest, nav))
            if (chapters.isEmpty()) throw EpubException(EpubError.NoReadableText)

            val metadata = opf.elements("metadata").firstOrNull() ?: opf
            return EpubBook(
                title = metadata.firstText("title"),
                author = metadata.elements("creator")
                    .map { it.text().trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString(", ")
                    .ifEmpty { null },
                languageTag = metadata.firstText("language"),
                chapters = chapters,
                cover = findCover(opf, opfPath, manifest),
            )
        }

        private fun rejectDrm() {
            if (findEntry("META-INF/license.lcpl") != null) throw EpubException(EpubError.DrmProtected)
            val encryption = readXml("META-INF/encryption.xml") ?: return
            val hasEncryptedContent = encryption.elements("encrypteddata").any { data ->
                val algorithm = data.elements("encryptionmethod").firstOrNull()?.attr("Algorithm").orEmpty()
                val uri = data.elements("cipherreference").firstOrNull()?.attr("URI").orEmpty().lowercase()
                algorithm !in FONT_OBFUSCATION && FONT_EXTENSIONS.none { uri.endsWith(it) }
            }
            if (hasEncryptedContent) throw EpubException(EpubError.DrmProtected)
        }

        private fun readManifest(opf: Document, opfPath: String): Map<String, ManifestItem> {
            return opf.elements("item")
                .filter { it.attr("id").isNotEmpty() && it.attr("href").isNotEmpty() }
                .map {
                    ManifestItem(
                        id = it.attr("id"),
                        path = resolvePath(opfPath, it.attr("href")),
                        mediaType = it.attr("media-type").lowercase(),
                        properties = it.attr("properties").split(' ').filter(String::isNotEmpty).toSet(),
                        fallback = it.attr("fallback").ifEmpty { null },
                    )
                }
                .associateBy { it.id }
        }

        private fun readSpine(
            opf: Document,
            manifest: Map<String, ManifestItem>,
            nav: ManifestItem?,
        ): List<SpineSection> {
            val refs = opf.elements("itemref")
            val linear = refs.filter { it.attr("linear").lowercase() != "no" }.ifEmpty { refs }
            val sections = mutableListOf<SpineSection>()
            var blockCount = 0
            for (ref in linear) {
                val item = manifest[ref.attr("idref")]?.readable(manifest) ?: continue
                if (item === nav) continue
                val content = readSection(item) ?: continue
                sections.add(SpineSection(item.path, content, blockCount))
                blockCount += content.blocks.size
            }
            return sections
        }

        private fun ManifestItem.readable(manifest: Map<String, ManifestItem>): ManifestItem? {
            var candidate: ManifestItem? = this
            val visited = mutableSetOf<String>()
            while (candidate != null && visited.add(candidate.id)) {
                if (candidate.mediaType in CONTENT_TYPES) return candidate
                candidate = candidate.fallback?.let { manifest[it] }
            }
            // Mislabeled media types: trust the extension.
            return takeIf { CONTENT_EXTENSIONS.any { path.lowercase().endsWith(it) } }
        }

        private fun readSection(item: ManifestItem): ExtractedSection? {
            val bytes = readTextEntry(item.path) ?: return null
            // XHTML allows self-closed <title/> and <script/>, which an HTML parser would treat as
            // unclosed and swallow the whole body.
            val primary = if (item.mediaType == "text/html") Parser.htmlParser() else Parser.xmlParser()
            val section = EpubTextExtractor.extract(parse(bytes, primary))
            if (section.blocks.isNotEmpty() || item.mediaType == "text/html") return section
            return EpubTextExtractor.extract(parse(bytes, Parser.htmlParser()))
        }

        private fun readToc(
            opf: Document,
            manifest: Map<String, ManifestItem>,
            nav: ManifestItem?,
        ): List<TocEntry> {
            val fromNav = nav?.let { readNav(it) }.orEmpty()
            if (fromNav.isNotEmpty()) return fromNav

            val ncxId = opf.elements("spine").firstOrNull()?.attr("toc")
            val ncx = manifest[ncxId] ?: manifest.values.firstOrNull { it.mediaType == NCX_TYPE }
            return ncx?.let { readNcx(it) }.orEmpty()
        }

        private fun readNav(item: ManifestItem): List<TocEntry> {
            val document = readXml(item.path) ?: return emptyList()
            val navs = document.elements("nav")
            val toc = navs.firstOrNull { "toc" in it.attr("epub:type").split(' ') }
                ?: navs.firstOrNull { it.attr("role") == "doc-toc" }
                ?: navs.firstOrNull { it.attr("epub:type").isEmpty() }
                ?: return emptyList()
            return toc.elements("a")
                .filter { it.attr("href").isNotEmpty() }
                .filter { link -> link.parents().count { it.localName() == "ol" } <= MAX_TOC_DEPTH }
                .map { tocEntry(it.text(), item.path, it.attr("href")) }
        }

        private fun readNcx(item: ManifestItem): List<TocEntry> {
            val document = readXml(item.path) ?: return emptyList()
            return document.elements("navpoint")
                .filter { point -> point.parents().count { it.localName() == "navpoint" } < MAX_TOC_DEPTH }
                .mapNotNull { point ->
                    val label = point.children().firstOrNull { it.localName() == "navlabel" }?.text().orEmpty()
                    val source = point.children().firstOrNull { it.localName() == "content" }?.attr("src")
                    if (source.isNullOrEmpty()) null else tocEntry(label, item.path, source)
                }
        }

        private fun tocEntry(title: String, basePath: String, href: String) = TocEntry(
            title = title.trim(),
            path = resolvePath(basePath, href),
            fragment = href.substringAfter('#', "").let(::percentDecode).ifEmpty { null },
        )

        private fun buildChapters(sections: List<SpineSection>, toc: List<TocEntry>): List<EpubChapter> {
            val blocks = sections.flatMap { it.content.blocks }
            val sectionsByPath = sections.associateBy { it.path }
            val titlesByStart = sortedMapOf<Int, String?>()
            for (entry in toc) {
                val section = sectionsByPath[entry.path] ?: continue
                val offset = entry.fragment?.let { section.content.anchors[it] } ?: 0
                // A part and its first chapter often share a start; the later, more specific one wins.
                titlesByStart[section.firstBlock + offset] = entry.title.ifEmpty { null }
            }
            if (titlesByStart.size < 2 && sections.size > 1) {
                titlesByStart.clear()
                sections.forEach { titlesByStart[it.firstBlock] = it.content.firstHeading }
            }
            if (0 !in titlesByStart) {
                titlesByStart[0] = if (titlesByStart.isEmpty()) sections.firstOrNull()?.content?.firstHeading else null
            }

            val starts = titlesByStart.keys.toList()
            return starts.mapIndexedNotNull { index, start ->
                val end = starts.getOrElse(index + 1) { blocks.size }.coerceAtMost(blocks.size)
                if (start >= end) return@mapIndexedNotNull null
                EpubChapter(
                    title = titlesByStart[start],
                    text = blocks.subList(start, end).joinToString("\n\n"),
                )
            }
        }

        private fun findCover(
            opf: Document,
            opfPath: String,
            manifest: Map<String, ManifestItem>,
        ): ByteArray? {
            val candidates = sequence {
                manifest.values.firstOrNull { "cover-image" in it.properties }?.let { yield(it.path) }
                opf.elements("meta")
                    .filter { it.attr("name").lowercase() == "cover" }
                    .map { it.attr("content") }
                    .filter { it.isNotEmpty() }
                    .forEach { yield(manifest[it]?.path ?: resolvePath(opfPath, it)) }
                opf.elements("reference")
                    .filter { it.attr("type").lowercase() == "cover" }
                    .forEach { yield(resolvePath(opfPath, it.attr("href"))) }
                COVER_IDS.forEach { id -> manifest[id]?.let { yield(it.path) } }
            }
            // A broken cover must never fail the import.
            return candidates.firstNotNullOfOrNull { path ->
                try {
                    readCover(path)
                } catch (_: IOException) {
                    null
                } catch (_: EpubException) {
                    null
                }
            }
        }

        private fun readCover(path: String): ByteArray? {
            val bytes = readEntry(path) ?: return null
            if (isRasterImage(bytes)) return bytes
            if (CONTENT_EXTENSIONS.none { path.lowercase().endsWith(it) }) return null
            val page = parse(bytes, Parser.xmlParser())
            return page.allElements.asSequence()
                .mapNotNull { element ->
                    when (element.localName()) {
                        "img" -> element.attr("src")
                        "image" -> element.attr("xlink:href").ifEmpty { element.attr("href") }
                        else -> null
                    }
                }
                .filter { it.isNotEmpty() }
                .mapNotNull { readEntry(resolvePath(path, it)) }
                .firstOrNull(::isRasterImage)
        }

        private fun readXml(path: String): Document? {
            return readTextEntry(path)?.let { parse(it, Parser.xmlParser()) }
        }

        private fun readTextEntry(path: String): ByteArray? {
            val bytes = readEntry(path) ?: return null
            textBytesRead += bytes.size
            if (textBytesRead > limits.maxTotalTextBytes) throw EpubException(EpubError.TooLarge)
            return bytes
        }

        private fun findEntry(path: String) = zip.getEntry(path) ?: entriesByLowercaseName[path.lowercase()]

        /** Counts real bytes: the size declared in a zip header can lie. */
        private fun readEntry(path: String): ByteArray? {
            val entry = findEntry(path)?.takeUnless { it.isDirectory } ?: return null
            zip.getInputStream(entry).use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(16_384)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    if (out.size() > limits.maxEntryBytes) throw EpubException(EpubError.TooLarge)
                }
                return out.toByteArray()
            }
        }
    }

    private companion object {
        const val CONTAINER_PATH = "META-INF/container.xml"
        const val NCX_TYPE = "application/x-dtbncx+xml"
        const val MAX_TOC_DEPTH = 3
        val CONTENT_TYPES = setOf(
            "application/xhtml+xml",
            "application/x-dtbook+xml",
            "text/html",
            "text/x-oeb1-document",
        )
        val CONTENT_EXTENSIONS = listOf(".xhtml", ".html", ".htm")
        val COVER_IDS = listOf("cover-image", "cover", "coverimage")
        val FONT_OBFUSCATION = setOf(
            "http://www.idpf.org/2008/embedding",
            "http://ns.adobe.com/pdf/enc#RC",
        )
        val FONT_EXTENSIONS = listOf(".ttf", ".otf", ".woff", ".woff2")

        fun parse(bytes: ByteArray, parser: Parser): Document {
            return Jsoup.parse(ByteArrayInputStream(bytes), null, "", parser)
        }

        fun Element.elements(localName: String): List<Element> {
            return allElements.asSequence().filter { it.localName() == localName }.toList()
        }

        fun Element.firstText(localName: String): String? {
            return elements(localName).map { it.text().trim() }.firstOrNull { it.isNotEmpty() }
        }

        /** Resolves a possibly percent-encoded href against the zip path of the referring file. */
        fun resolvePath(basePath: String, href: String): String {
            val path = percentDecode(href.substringBefore('#').substringBefore('?'))
            if (path.isEmpty()) return basePath
            val segments = ArrayDeque<String>()
            if (!path.startsWith('/')) {
                basePath.substringBeforeLast('/', "").split('/').filterTo(segments) { it.isNotEmpty() }
            }
            for (segment in path.split('/')) {
                when (segment) {
                    "", "." -> Unit
                    ".." -> segments.removeLastOrNull()
                    else -> segments.addLast(segment)
                }
            }
            return segments.joinToString("/")
        }

        fun percentDecode(value: String): String {
            if ('%' !in value) return value
            return try {
                URLDecoder.decode(value.replace("+", "%2B"), "UTF-8")
            } catch (_: IllegalArgumentException) {
                value
            }
        }

        fun isRasterImage(bytes: ByteArray): Boolean {
            fun matches(offset: Int, vararg magic: Int): Boolean {
                return bytes.size >= offset + magic.size &&
                    magic.indices.all { bytes[offset + it] == magic[it].toByte() }
            }
            val isJpeg = matches(0, 0xFF, 0xD8, 0xFF)
            val isPng = matches(0, 0x89, 0x50, 0x4E, 0x47)
            val isGif = matches(0, 0x47, 0x49, 0x46, 0x38)
            val isWebp = matches(0, 0x52, 0x49, 0x46, 0x46) && matches(8, 0x57, 0x45, 0x42, 0x50)
            return isJpeg || isPng || isGif || isWebp
        }
    }
}
