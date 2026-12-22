package org.tomasino.stutter.library

import java.io.File

enum class ItemKind { Epub, Text, Article }

/** A place in a document that survives changes to hyphenation settings. */
data class ReadingPosition(val chapterIndex: Int = 0, val wordIndex: Int = 0)

data class ChapterInfo(val title: String?, val length: Int)

data class ChapterContent(val title: String?, val text: String)

data class Bookmark(
    val id: String,
    val position: ReadingPosition,
    val progress: Float,
    val snippet: String,
    val createdAt: Long,
)

/** Content that is fully in memory: either about to be saved or read without being saved. */
class DocumentContent(
    /** Hash of the source, so that adding the same thing twice finds the existing entry. */
    val id: String,
    val title: String?,
    val author: String?,
    val languageTag: String?,
    val kind: ItemKind,
    val chapters: List<ChapterContent>,
    val cover: ByteArray? = null,
    /** Where a sample came from, for example `gutenberg:84`. */
    val sourceId: String? = null,
    /** Who provided it, for example "Project Gutenberg" or the name of a feed. */
    val origin: String? = null,
)

data class LibraryItem(
    val id: String,
    val title: String?,
    val author: String?,
    val languageTag: String?,
    val kind: ItemKind,
    val sourceId: String?,
    val origin: String?,
    val chapters: List<ChapterInfo>,
    val coverFile: File?,
    val position: ReadingPosition,
    val progress: Float,
    val lastOpenedAt: Long,
    val bookmarks: List<Bookmark>,
)
