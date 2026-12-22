package org.tomasino.stutter.scheduler

import org.tomasino.stutter.settings.PlaybackOptions
import org.tomasino.stutter.tokenizer.Token
import kotlin.math.max

/** How long [token] stays on screen when it is word number [index] of its chapter. */
internal fun wordDelayMs(token: Token, options: PlaybackOptions, index: Int): Long {
    var delayMs = 60000f / options.wpm.toFloat()
    if (token.isParagraphEnd) delayMs *= options.paragraphDelay
    if (token.isSentenceEnd) delayMs *= options.sentenceDelay
    if (token.isOtherPunctuation) delayMs *= options.otherPuncDelay
    if (token.isShortWord) delayMs *= options.shortWordDelay
    if (token.isLongWord) delayMs *= options.longWordDelay
    if (token.isNumeric) delayMs *= options.numericDelay

    if (options.slowStartCount > 1) {
        val slowStartRemaining = max(1, options.slowStartCount - index)
        delayMs *= slowStartRemaining
    }

    return delayMs.toLong()
}
