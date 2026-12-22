package org.tomasino.stutter.reader

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import android.util.Log
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import androidx.core.content.res.ResourcesCompat
import org.tomasino.stutter.R
import org.tomasino.stutter.settings.AppearanceOptions
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

class ReaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {
    private val leftPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val centerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val flankerPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val widthCache = mutableMapOf<String, Float>()
    private val layoutCalculator = WordLayoutCalculator()

    private var appearance = AppearanceOptions.DEFAULT
    private var currentText: String = ""
    private var nextText: String? = null
    private var showFlankers: Boolean = false
    private var isRtl: Boolean = false

    init {
        applyAppearance(appearance)
    }

    fun setAppearance(options: AppearanceOptions) {
        appearance = options
        applyAppearance(options)
        widthCache.clear()
        invalidate()
    }

    /**
     * Where the middle of the word goes, in pixels from the top of this view. Null centres it in the
     * view. Lets the reading line stay at the middle of the screen while the controls around it change.
     */
    fun setCenterY(centerY: Float?) {
        if (centerY == this.centerY) return
        this.centerY = centerY
        invalidate()
    }

    private var centerY: Float? = null

    fun setShowFlankers(show: Boolean) {
        showFlankers = show
        invalidate()
    }

    fun setWord(current: String, next: String?) {
        currentText = current
        nextText = next
        invalidate()
    }

    fun setLanguageTag(languageTag: String?) {
        isRtl = resolveIsRtl(languageTag)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (currentText.isEmpty()) return

        val parts = layoutCalculator.split(currentText)
        val leftText = if (isRtl) parts.right else parts.left
        val rightText = if (isRtl) parts.left else parts.right
        val leftPaintUsed = if (isRtl) rightPaint else leftPaint
        val rightPaintUsed = if (isRtl) leftPaint else rightPaint
        val contentLeft = paddingLeft.toFloat()
        val contentRight = (width - paddingRight).toFloat()
        val contentWidth = max(0f, contentRight - contentLeft)
        val anchorRatio = if (isRtl) 2f / 3f else 1f / 3f
        val centerX = contentLeft + contentWidth * anchorRatio
        val middle = centerY ?: (paddingTop + (height - paddingTop - paddingBottom) / 2f)
        val baselineCenter = middle - (centerPaint.ascent() + centerPaint.descent()) / 2f
        val baselineLeft = baselineCenter + baselineDelta(centerPaint, leftPaintUsed)
        val baselineRight = baselineCenter + baselineDelta(centerPaint, rightPaintUsed)
        val baselineFlanker = baselineCenter + baselineDelta(centerPaint, flankerPaint)

        val leftWidth = measureText(leftPaintUsed, leftText)
        val centerWidth = measureText(centerPaint, parts.center)
        val rightWidth = measureText(rightPaintUsed, rightText)

        val leftStart = centerX - leftWidth - centerWidth / 2f
        canvas.drawText(leftText, leftStart, baselineLeft, leftPaintUsed)
        canvas.drawText(parts.center, leftStart + leftWidth, baselineCenter, centerPaint)
        canvas.drawText(rightText, leftStart + leftWidth + centerWidth, baselineRight, rightPaintUsed)

        if (showFlankers && !nextText.isNullOrEmpty()) {
            val flankerText = nextText ?: ""
            val flankerWidth = measureText(flankerPaint, flankerText)
            val gapPx = TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                12f,
                resources.displayMetrics,
            )
            val remainderStart = if (isRtl) leftStart else leftStart + leftWidth + centerWidth
            val remainderWidth = if (isRtl) leftWidth else rightWidth
            val remainderEnd = remainderStart + remainderWidth
            val flankerStart = if (isRtl) {
                remainderStart - gapPx - flankerWidth
            } else {
                remainderEnd + gapPx
            }
            canvas.drawText(flankerText, flankerStart, baselineFlanker, flankerPaint)
        }
    }

    private fun applyAppearance(options: AppearanceOptions) {
        val baseSizePx = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            options.baseTextSizeSp,
            resources.displayMetrics,
        )
        leftPaint.textSize = baseSizePx
        centerPaint.textSize = baseSizePx * options.centerScale
        rightPaint.textSize = baseSizePx
        flankerPaint.textSize = baseSizePx

        leftPaint.color = options.leftColor
        centerPaint.color = options.centerColor
        rightPaint.color = options.remainderColor
        flankerPaint.color = options.flankerColor

        val typeface = resolveTypeface(options.fontFamilyName)
        if (options.fontFamilyName != null) {
            Log.d("ReaderView", "Font '${options.fontFamilyName}' resolved=${typeface != null}")
        }
        leftPaint.typeface = typeface
        rightPaint.typeface = typeface
        flankerPaint.typeface = typeface
        centerPaint.typeface = if (options.boldCenter) {
            Typeface.create(typeface, Typeface.BOLD)
        } else {
            typeface
        }

        leftPaint.letterSpacing = options.letterSpacingEm
        centerPaint.letterSpacing = options.letterSpacingEm
        rightPaint.letterSpacing = options.letterSpacingEm
        flankerPaint.letterSpacing = options.letterSpacingEm

        val paddingPx = (options.paddingDp * resources.displayMetrics.density).toInt()
        setPadding(paddingPx, paddingPx, paddingPx, paddingPx)
        setBackgroundColor(options.backgroundColor)
    }

    private fun measureText(paint: Paint, text: String): Float {
        if (text.isEmpty()) return 0f
        val key = "${paint.textSize}:${paint.typeface?.style}:${paint.color}:${paint.letterSpacing}:$text"
        return widthCache.getOrPut(key) { paint.measureText(text) }
    }

    private fun resolveTypeface(name: String?): Typeface? {
        val normalized = name?.trim()?.lowercase(Locale.ROOT)
        return when (normalized) {
            null, "" -> null
            "atkinson-hyperlegible", "atkinson hyperlegible" ->
                loadFont(
                    primary = R.font.atkinson_hyperlegible,
                    fallback = R.font.atkinson_hyperlegible_regular,
                )
            "ibm-plex-sans", "ibm plex sans" ->
                loadFont(
                    primary = R.font.ibm_plex_sans_regular,
                    fallback = R.font.ibm_plex_sans_regular,
                )
            "source-sans-3", "source sans 3" ->
                loadFont(
                    primary = R.font.source_sans_3_regular,
                    fallback = R.font.source_sans_3_regular,
                )
            "source-serif-4", "source serif 4" ->
                loadFont(
                    primary = R.font.source_serif_4_regular,
                    fallback = R.font.source_serif_4_regular,
                )
            "noto-sans", "noto sans" ->
                loadFont(
                    primary = R.font.noto_sans_regular,
                    fallback = R.font.noto_sans_regular,
                )
            "noto-serif", "noto serif" ->
                loadFont(
                    primary = R.font.noto_serif_regular,
                    fallback = R.font.noto_serif_regular,
                )
            "literata" ->
                loadFont(
                    primary = R.font.literata_regular,
                    fallback = R.font.literata_regular,
                )
            "merriweather-sans", "merriweather sans" ->
                loadFont(
                    primary = R.font.merriweather_sans_regular,
                    fallback = R.font.merriweather_sans_regular,
                )
            "fira-sans", "fira sans" ->
                loadFont(
                    primary = R.font.fira_sans_regular,
                    fallback = R.font.fira_sans_regular,
                )
            "iosevka" ->
                loadFont(
                    primary = R.font.iosevka_regular,
                    fallback = R.font.iosevka_regular,
                )
            "lexend" ->
                loadFont(
                    primary = R.font.lexend_regular,
                    fallback = R.font.lexend_regular,
                )
            "opendyslexic" ->
                loadFont(
                    primary = R.font.opendyslexic,
                    fallback = R.font.opendyslexic_regular,
                )
            else -> Typeface.create(name, Typeface.NORMAL)
        }
    }

    private fun loadFont(primary: Int, fallback: Int): Typeface? {
        return runCatching { ResourcesCompat.getFont(context, primary) }.getOrNull()
            ?: runCatching { ResourcesCompat.getFont(context, fallback) }.getOrNull()
    }

    private fun baselineDelta(reference: Paint, target: Paint): Float {
        val referenceCenter = (reference.ascent() + reference.descent()) / 2f
        val targetCenter = (target.ascent() + target.descent()) / 2f
        return referenceCenter - targetCenter
    }

    private fun resolveIsRtl(languageTag: String?): Boolean {
        val locale = languageTag
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { Locale.forLanguageTag(it) }
            ?: Locale.getDefault()
        return TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
    }
}
