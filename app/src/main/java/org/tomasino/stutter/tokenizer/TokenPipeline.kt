package org.tomasino.stutter.tokenizer

import org.tomasino.stutter.hyphenation.Hyphenator

fun buildTokensForText(
    text: String,
    languageTag: String?,
    maxWordLength: Int,
    tokenizer: Tokenizer,
    hyphenator: Hyphenator,
): List<Token> {
    if (text.isBlank()) return emptyList()
    val paragraphs = splitParagraphs(text)
    if (paragraphs.isEmpty()) return emptyList()

    val combined = mutableListOf<Token>()
    val classifier = TokenClassifier()
    var nextWordIndex = 0
    paragraphs.forEach { paragraph ->
        val rawTokens = tokenizer.tokenize(paragraph, languageTag)
        if (rawTokens.isEmpty()) return@forEach
        val splitTokens = rawTokens.flatMap { rawToken ->
            val sourceWordIndex = nextWordIndex++
            splitLongTokens(
                tokens = listOf(rawToken),
                languageTag = languageTag,
                maxWordLength = maxWordLength,
                hyphenator = hyphenator,
                classifier = classifier,
            ).map { it.copy(wordIndex = sourceWordIndex) }
        }
        if (splitTokens.isEmpty()) return@forEach
        splitTokens.forEachIndexed { index, token ->
            combined.add(token.copy(isParagraphEnd = index == splitTokens.lastIndex))
        }
    }
    return combined
}

/** Index of the first token belonging to [wordIndex], or the nearest one available. */
fun tokenIndexForWord(tokens: List<Token>, wordIndex: Int): Int {
    if (tokens.isEmpty()) return 0
    val found = tokens.binarySearchBy(wordIndex) { it.wordIndex }
    var index = if (found >= 0) found else (-found - 1).coerceAtMost(tokens.lastIndex)
    while (index > 0 && tokens[index - 1].wordIndex == tokens[index].wordIndex) index--
    return index
}

private fun splitParagraphs(text: String): List<String> {
    return text
        .split(PARAGRAPH_SEPARATOR)
        .map { it.trim() }
        .filter { it.isNotBlank() }
}

private val PARAGRAPH_SEPARATOR = Regex("""(?:\r?\n)[ \t\f]*\r?\n+""")
