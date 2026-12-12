package com.devfahim00.lambda.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.max
import kotlin.math.roundToInt

class OmrException(message: String) : Exception(message)

class OmrOutput(
    /** 100 chars: A..D, '-' blank, '*' multiple marks */
    val answers: String,
    val roll: String,
    val reg: String,
    val mode: String,
    /** Cropped sheet with rings drawn on the answers. */
    val debug: Bitmap,
)

/** Bitmap front end of [MarkDetector]. Corners are x0,y0..x3,y3 in photo pixels: TL, TR, BR, BL. */
object CornerMarks {
    private const val LONG_SIDE = 1280

    /** The OMR-100 sheet's corner marks, or null. */
    fun findOmr(photo: Bitmap, only: Int? = null): FloatArray? = detect(photo) { g, w, h -> MarkDetector.findOmr(g, w, h, only) }

    /** Corner marks of a sheet with another layout. */
    fun findAny(photo: Bitmap, aspect: Float): FloatArray? = detect(photo) { g, w, h -> MarkDetector.findAny(g, w, h, aspect) }

    private fun detect(photo: Bitmap, find: (IntArray, Int, Int) -> FloatArray?): FloatArray? {
        val scale = minOf(1f, LONG_SIDE.toFloat() / max(photo.width, photo.height))
        val w = (photo.width * scale).roundToInt()
        val h = (photo.height * scale).roundToInt()
        val small = if (scale < 1f) Bitmap.createScaledBitmap(photo, w, h, true) else photo
        val gray = IntArray(w * h)
        small.getPixels(gray, 0, w, 0, 0, w, h)
        if (small !== photo) small.recycle()
        // green channel: red print and black print are both dark in it
        for (i in gray.indices) gray[i] = (gray[i] shr 8) and 255
        return find(gray, w, h)?.let { c -> FloatArray(8) { c[it] / scale } }
    }

    /**
     * Cuts the OMR-100 sheet out of the photo and lays it flat on a full A4 page, so the reader
     * never sees the background. Null when the corners are not found.
     */
    fun flattenOmr(photo: Bitmap): Bitmap? {
        val c = findOmr(photo) ?: return null
        val w = 2000
        val k = w / MarkDetector.PAGE_W
        val h = (MarkDetector.PAGE_H * k).roundToInt()
        val l = MarkDetector.INSET * k
        val r = (MarkDetector.PAGE_W - MarkDetector.INSET) * k
        val b = (MarkDetector.PAGE_H - MarkDetector.INSET) * k
        val m = Matrix()
        if (!m.setPolyToPoly(c, 0, floatArrayOf(l, l, r, l, r, b, l, b), 0, 4)) return null
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(photo, m, Paint(Paint.FILTER_BITMAP_FLAG)) }
        return out
    }
}
