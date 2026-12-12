package com.devfahim00.lambda.scan

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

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

/** Finds the 4 square corner marks of a sheet, used to pre-place corners for custom profiles. */
object CornerMarks {
    private class Photo(val w: Int, val h: Int, val px: IntArray)

    private class Blob(val x: Double, val y: Double, val n: Int)

    private fun photoOf(b: Bitmap): Photo {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return Photo(b.width, b.height, px)
    }

    private fun darkMask(px: IntArray, w: Int, h: Int, blur: Int, thr: Double): BooleanArray {
        val gray = IntArray(w * h) {
            val c = px[it]
            (((c shr 16) and 255) * 299 + ((c shr 8) and 255) * 587 + (c and 255) * 114) / 1000
        }
        val w1 = w + 1
        val integ = IntArray(w1 * (h + 1))
        for (y in 0 until h) {
            var row = 0
            val base = (y + 1) * w1
            val prev = y * w1
            for (x in 0 until w) {
                row += gray[y * w + x]
                integ[base + x + 1] = integ[prev + x + 1] + row
            }
        }
        val m = BooleanArray(w * h)
        for (y in 0 until h) {
            val y0 = max(0, y - blur); val y1 = min(h, y + blur + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - blur); val x1 = min(w, x + blur + 1)
                val sum = integ[y1 * w1 + x1] - integ[y0 * w1 + x1] - integ[y1 * w1 + x0] + integ[y0 * w1 + x0]
                val mean = sum.toDouble() / ((x1 - x0) * (y1 - y0)) + 1.0
                m[y * w + x] = gray[y * w + x] / mean < thr
            }
        }
        return m
    }

    private fun findBlobs(mask: BooleanArray, w: Int, h: Int): List<Blob> {
        val seen = BooleanArray(mask.size)
        val stack = IntArray(mask.size)
        val out = ArrayList<Blob>()
        for (start in mask.indices) {
            if (!mask[start] || seen[start]) continue
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            var n = 0; var sx = 0.0; var sy = 0.0
            var minX = Int.MAX_VALUE; var maxX = -1; var minY = Int.MAX_VALUE; var maxY = -1
            while (sp > 0) {
                val idx = stack[--sp]
                val cy = idx / w; val cx = idx - cy * w
                n++; sx += cx; sy += cy
                if (cx < minX) minX = cx; if (cx > maxX) maxX = cx
                if (cy < minY) minY = cy; if (cy > maxY) maxY = cy
                if (cy + 1 < h) { val j = idx + w; if (mask[j] && !seen[j]) { seen[j] = true; stack[sp++] = j } }
                if (cy > 0) { val j = idx - w; if (mask[j] && !seen[j]) { seen[j] = true; stack[sp++] = j } }
                if (cx + 1 < w) { val j = idx + 1; if (mask[j] && !seen[j]) { seen[j] = true; stack[sp++] = j } }
                if (cx > 0) { val j = idx - 1; if (mask[j] && !seen[j]) { seen[j] = true; stack[sp++] = j } }
            }
            if (n in 20..3000) {
                val bw = maxX - minX + 1; val bh = maxY - minY + 1
                val ar = bw.toDouble() / bh
                if (ar > 0.7 && ar < 1.43 && n.toDouble() / (bw * bh) > 0.8) out.add(Blob(sx / n, sy / n, n))
            }
        }
        return out
    }

    private fun pickQuad(blobs: List<Blob>, w: Int): List<DoubleArray>? {
        val c = blobs.sortedByDescending { it.n }.take(28)
        var best: List<DoubleArray>? = null
        var bestArea = 0.0
        for (i in c.indices) for (j in i + 1 until c.size) for (k in j + 1 until c.size) for (l in k + 1 until c.size) {
            val q = listOf(c[i], c[j], c[k], c[l])
            if (q.maxOf { it.n } > 2.2 * q.minOf { it.n }) continue
            val cx = q.sumOf { it.x } / 4
            val cy = q.sumOf { it.y } / 4
            val s = q.sortedBy { atan2(it.y - cy, it.x - cx) }
            val pt = s.map { doubleArrayOf(it.x, it.y) }
            val d = DoubleArray(4) { hypot(pt[it][0] - pt[(it + 1) % 4][0], pt[it][1] - pt[(it + 1) % 4][1]) }
            val a = (d[0] + d[2]) / 2
            val b = (d[1] + d[3]) / 2
            if (min(a, b) < 0.1 * w) continue
            if (max(d[0], d[2]) > 1.5 * min(d[0], d[2]) || max(d[1], d[3]) > 1.5 * min(d[1], d[3])) continue
            var area = 0.0
            for (t in 0 until 4) area += pt[t][0] * pt[(t + 1) % 4][1] - pt[(t + 1) % 4][0] * pt[t][1]
            area = 0.5 * abs(area)
            if (area > bestArea) { best = pt; bestArea = area }
        }
        return best
    }

    /** The 4 square corner marks of any sheet (TL, TR, BR, BL), or null. */
    fun find(small: Bitmap): FloatArray? {
        val ph = photoOf(small)
        val q = pickQuad(findBlobs(darkMask(ph.px, ph.w, ph.h, 25, 0.62), ph.w, ph.h), ph.w) ?: return null
        // reject quads that cover too little of the photo (usually bubbles, not corner marks)
        if ((q[1][0] - q[0][0]) < 0.5 * ph.w || (q[3][1] - q[0][1]) < 0.4 * ph.h) return null
        return FloatArray(8) { q[it / 2][it % 2].toFloat() }
    }
}
