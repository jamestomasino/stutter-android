package org.tomasino.stutter.epub

class EpubBook(
    val title: String?,
    val author: String?,
    val languageTag: String?,
    val chapters: List<EpubChapter>,
    val cover: ByteArray?,
)

data class EpubChapter(
    val title: String?,
    val text: String,
)

enum class EpubError {
    NotAnEpub,
    DrmProtected,
    NoReadableText,
    TooLarge,
}

sealed class EpubResult {
    data class Success(val book: EpubBook) : EpubResult()
    data class Error(val reason: EpubError, val cause: Throwable? = null) : EpubResult()
}

data class EpubLimits(
    val maxFileBytes: Long = 200_000_000L,
    val maxEntryBytes: Long = 20_000_000L,
    val maxTotalTextBytes: Long = 100_000_000L,
)
