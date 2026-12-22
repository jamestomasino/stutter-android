package org.tomasino.stutter.tokenizer

data class Token(
    val text: String,
    val isSentenceEnd: Boolean,
    val isOtherPunctuation: Boolean,
    val isNumeric: Boolean,
    val isShortWord: Boolean,
    val isLongWord: Boolean,
    val isParagraphEnd: Boolean = false,
    /** Ordinal of the source word before hyphenation. Stable when max word length changes. */
    val wordIndex: Int = 0,
)

interface Tokenizer {
    fun tokenize(text: String, languageTag: String?): List<Token>
}
