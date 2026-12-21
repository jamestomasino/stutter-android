package org.tomasino.stutter.library

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream

private const val MAX_COVER_PX = 1_000

/** Shrinks a cover to a JPEG no larger than needed on screen. Null when it cannot be decoded. */
fun scaleCover(bytes: ByteArray): ByteArray? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val longestSide = maxOf(bounds.outWidth, bounds.outHeight)
    if (longestSide <= 0) return null

    val decodeOptions = BitmapFactory.Options().apply {
        inSampleSize = 1
        while (longestSide / (inSampleSize * 2) >= MAX_COVER_PX) inSampleSize *= 2
    }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions) ?: return null
    return ByteArrayOutputStream().use { output ->
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)
        bitmap.recycle()
        output.toByteArray()
    }
}
