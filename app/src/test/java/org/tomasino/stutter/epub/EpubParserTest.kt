package org.tomasino.stutter.epub

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tomasino.stutter.epub.EpubBuilder.Companion.JPEG

class EpubParserTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun parse(limits: EpubLimits = EpubLimits(), configure: EpubBuilder.() -> Unit): EpubResult {
        val file = EpubBuilder().apply(configure).build(folder.newFile())
        return EpubParser(limits).parse(file)
    }

    private fun book(configure: EpubBuilder.() -> Unit) = (parse(configure = configure) as EpubResult.Success).book

    private fun error(limits: EpubLimits = EpubLimits(), configure: EpubBuilder.() -> Unit) =
        (parse(limits, configure) as EpubResult.Error).reason

    @Test
    fun readsEpub2WithNcx() {
        val book = book {
            versionAttribute = "version=\"2.0\""
            chapter("a", "<p>First text.</p>")
            chapter("b", "<p>Second text.</p>")
            ncx("One" to "a.xhtml", "Two" to "b.xhtml")
        }

        assertEquals("Test Book", book.title)
        assertEquals("Ann Author", book.author)
        assertEquals("en-GB", book.languageTag)
        assertEquals(
            listOf(EpubChapter("One", "First text."), EpubChapter("Two", "Second text.")),
            book.chapters,
        )
    }

    @Test
    fun readsEpub3NavAndSkipsNavDocumentInSpine() {
        val book = book {
            chapter("a", "<p>First.</p>")
            chapter("b", "<p>Second.</p>")
            nav("<li><a href=\"a.xhtml\">One</a></li><li><a href=\"b.xhtml\">Two</a></li>")
            spine = "<itemref idref=\"nav\"/>$spine"
        }

        assertEquals(listOf("One", "Two"), book.chapters.map { it.title })
        assertEquals("First.", book.chapters.first().text)
    }

    @Test
    fun hybridBookPrefersNavAndIgnoresDeclaredVersion() {
        for (version in listOf("version=\"2.0\"", "version=\"3.3\"", "version=\"banana\"", "")) {
            val book = book {
                versionAttribute = version
                chapter("a", "<p>First.</p>")
                chapter("b", "<p>Second.</p>")
                nav("<li><a href=\"a.xhtml\">Nav 1</a></li><li><a href=\"b.xhtml\">Nav 2</a></li>")
                ncx("Ncx 1" to "a.xhtml", "Ncx 2" to "b.xhtml")
            }
            assertEquals(version, listOf("Nav 1", "Nav 2"), book.chapters.map { it.title })
        }
    }

    @Test
    fun splitsOneFileAtTocFragments() {
        val book = book {
            chapter(
                "a",
                "<p>Preface.</p><h2><a id=\"c1\"></a>I</h2><p>One.</p><div id=\"c2\"><h2>II</h2><p>Two.</p></div>",
            )
            ncx("Chapter 1" to "a.xhtml#c1", "Chapter 2" to "a.xhtml#c2")
        }

        assertEquals(
            listOf(
                EpubChapter(null, "Preface."),
                EpubChapter("Chapter 1", "I\n\nOne."),
                EpubChapter("Chapter 2", "II\n\nTwo."),
            ),
            book.chapters,
        )
    }

    @Test
    fun filesMissingFromTocJoinThePreviousChapter() {
        val book = book {
            chapter("a", "<p>A.</p>")
            chapter("a2", "<p>A continued.</p>")
            chapter("b", "<p>B.</p>")
            ncx("One" to "a.xhtml", "Two" to "b.xhtml")
        }

        assertEquals(listOf("A.\n\nA continued.", "B."), book.chapters.map { it.text })
    }

    @Test
    fun withoutTocEachFileIsAChapterNamedByItsHeading() {
        val book = book {
            chapter("a", "<h1>Alpha</h1><p>A.</p>")
            chapter("empty", "<div><img src=\"x.png\"/></div>")
            chapter("b", "<p>B.</p>")
        }

        assertEquals(listOf("Alpha", null), book.chapters.map { it.title })
    }

    @Test
    fun partAndItsFirstChapterDoNotCreateAnEmptyChapter() {
        val book = book {
            chapter("a", "<p>A.</p>")
            chapter("b", "<p>B.</p>")
            nav(
                "<li><a href=\"a.xhtml\">Part I</a><ol><li><a href=\"a.xhtml\">Chapter 1</a></li>" +
                    "<li><a href=\"b.xhtml\">Chapter 2</a></li></ol></li>",
            )
        }

        assertEquals(listOf("Chapter 1", "Chapter 2"), book.chapters.map { it.title })
    }

    @Test
    fun skipsNonLinearItems() {
        val book = book {
            chapter("a", "<p>A.</p>")
            item("notes", "notes.xhtml")
            file("notes.xhtml", EpubBuilder.xhtml("<p>Note.</p>"))
            spine += "<itemref idref=\"notes\" linear=\"no\"/>"
        }

        assertEquals("A.", book.chapters.single().text)
    }

    @Test
    fun nestedBlocksAreNotDuplicated() {
        val book = book {
            chapter("a", "<blockquote><p>Quoted.</p></blockquote><ul><li><p>Item</p></li></ul>Loose <b>text</b>")
        }

        assertEquals("Quoted.\n\nItem\n\nLoose text", book.chapters.single().text)
    }

    @Test
    fun dropsPageNumbersNoteMarkersAndSoftHyphens() {
        val book = book {
            chapter(
                "a",
                "<p>A<span epub:type=\"pagebreak\">12</span> hy­phen<a epub:type=\"noteref\" href=\"#n\">1</a>" +
                    "<span class=\"pagenum\">[13]</span>&nbsp;end<br/>line</p>",
            )
        }

        assertEquals("A hyphen end line", book.chapters.single().text)
    }

    @Test
    fun readsIllustratedInitialsButNotPictureDescriptions() {
        val book = book {
            chapter("a", "<p><span>\n<img alt=\"M\" src=\"m.png\"/></span>R. BENNET <img alt=\"A house\" src=\"h.png\"/>ran.</p>")
        }

        assertEquals("MR. BENNET ran.", book.chapters.single().text)
    }

    @Test
    fun resolvesEncodedAndRelativePaths() {
        val book = book {
            item("a", "../Text%20Files/ch%201.xhtml")
            spine = "<itemref idref=\"a\"/>"
            file("/Text Files/ch 1.xhtml", EpubBuilder.xhtml("<p>Found.</p>"))
        }

        assertEquals("Found.", book.chapters.single().text)
    }

    @Test
    fun readsUtf16Content() {
        val book = book {
            chapter("a", "")
            file(
                "a.xhtml",
                "<?xml version=\"1.0\" encoding=\"UTF-16\"?><html><body><p>Žluťoučký kůň</p></body></html>"
                    .toByteArray(Charsets.UTF_16),
            )
        }

        assertEquals("Žluťoučký kůň", book.chapters.single().text)
    }

    @Test
    fun readsDtbookAndFallbackContent() {
        val book = book {
            item("d", "d.xml", "application/x-dtbook+xml")
            file("d.xml", "<dtbook><head><meta/></head><book><level1><h1>T</h1><p>Body.</p></level1></book></dtbook>")
            item("odd", "odd.bin", "application/x-odd", "fallback=\"real\"")
            item("real", "real.xhtml")
            file("real.xhtml", EpubBuilder.xhtml("<p>Fallback.</p>"))
            spine = "<itemref idref=\"d\"/><itemref idref=\"odd\"/>"
        }

        assertEquals(listOf("T\n\nBody.", "Fallback."), book.chapters.map { it.text })
    }

    @Test
    fun readsPrefixedPackageElements() {
        val book = book {
            file("a.xhtml", EpubBuilder.xhtml("<p>A.</p>"))
            opfOverride = """<opf:package xmlns:opf="http://www.idpf.org/2007/opf"><opf:metadata>
                <dc:title>Prefixed</dc:title></opf:metadata><opf:manifest>
                <opf:item id="a" href="a.xhtml" media-type="application/xhtml+xml"/></opf:manifest>
                <opf:spine><opf:itemref idref="a"/></opf:spine></opf:package>"""
        }

        assertEquals("Prefixed", book.title)
        assertNull(book.author)
        assertEquals("A.", book.chapters.single().text)
    }

    @Test
    fun findsCoverInEveryDeclaredLocation() {
        val setups = mapOf<String, EpubBuilder.() -> Unit>(
            "epub3 property" to {
                item("img", "c.jpg", "image/jpeg", "properties=\"cover-image\"")
                file("c.jpg", JPEG)
            },
            "epub2 meta" to {
                item("img", "c.jpg", "image/jpeg")
                metadata += "<meta name=\"cover\" content=\"img\"/>"
                file("c.jpg", JPEG)
            },
            "guide page with svg wrapper" to {
                file("img/c.jpg", JPEG)
                file("cover.xhtml", EpubBuilder.xhtml("<svg><image xlink:href=\"img/c.jpg\"/></svg>"))
                guide = "<guide><reference type=\"cover\" href=\"cover.xhtml\"/></guide>"
            },
        )
        setups.forEach { (name, setup) ->
            val book = book {
                chapter("a", "<p>A.</p>")
                setup()
            }
            assertArrayEquals(name, JPEG, book.cover)
        }
    }

    @Test
    fun missingOrUnsupportedCoverDoesNotFailImport() {
        assertNull(book { chapter("a", "<p>A.</p>") }.cover)
        val vector = book {
            chapter("a", "<p>A.</p>")
            item("img", "c.svg", "image/svg+xml", "properties=\"cover-image\"")
            file("c.svg", "<svg/>")
        }
        assertNull(vector.cover)
    }

    @Test
    fun rejectsDrmButAllowsObfuscatedFonts() {
        fun encryption(algorithm: String, uri: String) = "<encryption><enc:EncryptedData>" +
            "<enc:EncryptionMethod Algorithm=\"$algorithm\"/><enc:CipherData><enc:CipherReference URI=\"$uri\"/>" +
            "</enc:CipherData></enc:EncryptedData></encryption>"

        val drm = error {
            chapter("a", "<p>A.</p>")
            file("/META-INF/encryption.xml", encryption("http://www.w3.org/2001/04/xmlenc#aes128-cbc", "OEBPS/a.xhtml"))
        }
        assertEquals(EpubError.DrmProtected, drm)

        val fontsOnly = parse {
            chapter("a", "<p>A.</p>")
            file("/META-INF/encryption.xml", encryption("http://www.idpf.org/2008/embedding", "OEBPS/f.otf"))
        }
        assertTrue(fontsOnly is EpubResult.Success)
    }

    @Test
    fun reportsUnreadableFiles() {
        val garbage = folder.newFile().apply { writeText("not a zip") }
        assertEquals(EpubError.NotAnEpub, (EpubParser().parse(garbage) as EpubResult.Error).reason)
        assertEquals(EpubError.NoReadableText, error { chapter("a", "<img src=\"x.jpg\"/>") })
    }

    @Test
    fun enforcesSizeLimitsOnUncompressedData() {
        val body = "<p>" + "a ".repeat(50_000) + "</p>"
        assertEquals(EpubError.TooLarge, error(EpubLimits(maxEntryBytes = 10_000)) { chapter("a", body) })
        assertEquals(
            EpubError.TooLarge,
            error(EpubLimits(maxTotalTextBytes = 150_000)) {
                chapter("a", body)
                chapter("b", body)
            },
        )
        assertEquals(EpubError.TooLarge, error(EpubLimits(maxFileBytes = 10)) { chapter("a", body) })
    }
}
