package org.tomasino.stutter.epub

import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeFilter
import org.jsoup.select.NodeFilter.FilterResult

/** Text of one content document. [anchors] maps element ids to the index of the block they start. */
internal class ExtractedSection(
    val blocks: List<String>,
    val anchors: Map<String, Int>,
    val firstHeading: String?,
)

/** Emits every text block of a content document exactly once, in reading order. */
internal object EpubTextExtractor {
    fun extract(document: Document): ExtractedSection {
        val collector = Collector()
        document.filter(collector)
        collector.flush()
        return ExtractedSection(collector.blocks, collector.anchors, collector.firstHeading)
    }

    private class Collector : NodeFilter {
        val blocks = mutableListOf<String>()
        val anchors = mutableMapOf<String, Int>()
        var firstHeading: String? = null
        private val buffer = StringBuilder()

        override fun head(node: Node, depth: Int): FilterResult {
            when (node) {
                is TextNode -> buffer.append(node.wholeText)
                is Element -> {
                    val name = node.localName()
                    if (name in BLOCKS) flush()
                    // Ids are recorded even on skipped elements: page markers are common link targets.
                    node.id().takeIf { it.isNotEmpty() }?.let { anchors.putIfAbsentCompat(it) }
                    if (name == "a") {
                        node.attr("name").takeIf { it.isNotEmpty() }?.let { anchors.putIfAbsentCompat(it) }
                    }
                    if (name in SKIPPED || node.isNonReadingContent()) return FilterResult.SKIP_ENTIRELY
                    if (name in SPACED) buffer.append(' ')
                    if (name == "img") buffer.append(node.dropCap())
                }
            }
            return FilterResult.CONTINUE
        }

        override fun tail(node: Node, depth: Int): FilterResult {
            if (node is Element) {
                val name = node.localName()
                if (name in BLOCKS) {
                    val before = blocks.size
                    flush()
                    if (firstHeading == null && name in HEADINGS && blocks.size > before) {
                        firstHeading = blocks.last()
                    }
                } else if (name in SPACED) {
                    buffer.append(' ')
                }
            }
            return FilterResult.CONTINUE
        }

        fun flush() {
            val text = normalize(buffer)
            buffer.setLength(0)
            if (text.isNotEmpty()) blocks.add(text)
        }

        private fun MutableMap<String, Int>.putIfAbsentCompat(id: String) {
            if (id !in this) this[id] = blocks.size
        }
    }

    private fun Element.isNonReadingContent(): Boolean {
        if (hasAttr("hidden")) return true
        val types = (attr("epub:type") + " " + attr("role")).split(' ')
        if (types.any { it in SKIPPED_TYPES }) return true
        return classNames().any { it.lowercase() in SKIPPED_CLASSES }
    }

    /** Illustrated initials: `<img alt="M"/>r. Bennet`. Longer alt texts describe a picture. */
    private fun Element.dropCap(): String {
        val alt = attr("alt").trim()
        return alt.takeIf { it.length <= 2 && it.count(Char::isLetter) == 1 }.orEmpty()
    }

    private fun normalize(raw: CharSequence): String {
        val out = StringBuilder(raw.length)
        var pendingSpace = false
        for (char in raw) {
            when {
                // Soft hyphens and zero-width spaces would corrupt word lengths. ZWJ and ZWNJ stay:
                // they are meaningful in Persian and Indic scripts.
                char == '\u00AD' || char == '\u200B' || char == '\uFEFF' -> Unit
                char.isWhitespace() -> pendingSpace = out.isNotEmpty()
                else -> {
                    if (pendingSpace) out.append(' ')
                    pendingSpace = false
                    out.append(char)
                }
            }
        }
        return out.toString()
    }

    private val HEADINGS = setOf("h1", "h2", "h3", "h4", "h5", "h6", "hd", "doctitle")
    private val BLOCKS = HEADINGS + setOf(
        "html", "body", "p", "div", "section", "article", "aside", "main", "header", "footer", "nav",
        "figure", "figcaption", "blockquote", "pre", "ul", "ol", "li", "dl", "dt", "dd", "table",
        "caption", "thead", "tbody", "tfoot", "tr", "hr", "address", "center", "details", "summary",
        // DTBook
        "book", "frontmatter", "bodymatter", "rearmatter", "level", "level1", "level2", "level3",
        "level4", "level5", "level6", "docauthor", "poem", "linegroup", "sidebar", "prodnote", "list",
    )
    private val SPACED = setOf("br", "td", "th", "line")
    private val SKIPPED = setOf(
        "head", "script", "style", "noscript", "iframe", "svg", "audio", "video", "template",
        "rt", "rp", "pagenum", "noteref", "annotation", "annotation-xml",
    )
    private val SKIPPED_TYPES = setOf("pagebreak", "noteref", "doc-pagebreak", "doc-noteref")
    private val SKIPPED_CLASSES = setOf("pagenum", "pageno", "pagebreak")
}

/** Tag name without its namespace prefix, so that `opf:item` and `item` are treated alike. */
internal fun Element.localName(): String = tagName().substringAfterLast(':').lowercase()
