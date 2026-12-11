package com.devfahim00.lambda.scan

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import java.util.stream.IntStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class OmrException(message: String) : Exception(message)

class OmrOutput(
    /** 100 chars: A..D, '-' blank, '*' multiple marks */
    val answers: String,
    val roll: String,
    val reg: String,
    val mode: String,
    val sideMarks: Int,
    val rotation: Int,
    /** Cropped sheet with rings drawn on the answers. */
    val debug: Bitmap,
)

/**
 * Kotlin port of final.py: finds the 4 corner marks, warps the sheet to a flat A4 crop (3 px / pt),
 * refines the fit with the 40 side marks, then measures the ink in each bubble.
 */
object Omr {
    private const val PW = 595.28
    private const val PH = 841.89
    private const val SC = 3.0
    private val CW = (PW * SC).toInt()
    private val CH = (PH * SC).toInt()

    private const val FILL_T = 0.5
    private const val R_IN = 11
    private const val SHIFT = 4

    private val CORNERS = arrayOf(
        doubleArrayOf(22.0, 22.0), doubleArrayOf(PW - 22.0, 22.0),
        doubleArrayOf(PW - 22.0, PH - 22.0), doubleArrayOf(22.0, PH - 22.0),
    )
    private val SIDE_X = doubleArrayOf(31.2, 559.2)
    private val SIDE_Y = DoubleArray(20) { 396.9 + 17.389 * it }
    private val ANS_X = arrayOf(
        doubleArrayOf(68.67, 86.27, 103.87, 121.47),
        doubleArrayOf(174.26, 191.69, 209.11, 226.53),
        doubleArrayOf(279.33, 296.23, 313.12, 330.02),
        doubleArrayOf(381.76, 399.01, 416.26, 433.50),
        doubleArrayOf(486.30, 503.72, 521.15, 538.57),
    )
    private const val ANS_Y0 = 396.85
    private const val ANS_Y1 = 727.31
    // x first col, x last col, y digit0, y digit9, columns
    private val ROLL = doubleArrayOf(345.86, 451.98, 187.67, 345.63, 7.0)
    private val REG = doubleArrayOf(478.91, 568.67, 185.02, 343.98, 6.0)

    private fun p(v: Double) = Math.round(v * SC).toInt()

    private class Photo(val w: Int, val h: Int, val px: IntArray)
    private class Blob(val x: Double, val y: Double, val n: Int)
    /** photo (u,v) <-> crop (x,y) */
    private class Pair4(val u: Double, val v: Double, val x: Double, val y: Double)
    private class Hit(val x: Double, val y: Double, val ex: Double, val ey: Double)
    private class Found(val co: DoubleArray, val mode: String, val cpairs: List<Pair4>, val sides: Int, val rot: Int)

    private fun photoOf(b: Bitmap): Photo {
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        return Photo(b.width, b.height, px)
    }

    // ---------------------------------------------------------------- masks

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

    private fun colorMask(px: IntArray, w: Int, h: Int, mode: String, blur: Int): BooleanArray {
        if (mode != "red") return darkMask(px, w, h, blur, 0.62)
        val m = BooleanArray(w * h)
        for (i in m.indices) {
            val c = px[i]
            val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
            m[i] = r > 110 && (r - g) > 65 && (r - b) > 35
        }
        return m
    }

    private fun makeInk(wp: IntArray, mode: String): BooleanArray {
        if (mode != "red") return darkMask(wp, CW, CH, 80, 0.5)
        val m = BooleanArray(CW * CH)
        for (i in m.indices) {
            val c = wp[i]
            val r = (c shr 16) and 255; val g = (c shr 8) and 255
            m[i] = r < 130 && (r - g) < 30
        }
        return m
    }

    // ---------------------------------------------------------------- blobs / quad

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

    private fun pickQuad(blobs: List<Blob>, w: Int, checkShape: Boolean = true): List<DoubleArray>? {
        val c = blobs.sortedByDescending { it.n }.take(28)
        val want = (CORNERS[1][0] - CORNERS[0][0]) / (CORNERS[3][1] - CORNERS[0][1])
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
            val r = min(a, b) / max(a, b)
            if (checkShape && abs(r - want) > 0.2 * want) continue
            if (max(d[0], d[2]) > 1.5 * min(d[0], d[2]) || max(d[1], d[3]) > 1.5 * min(d[1], d[3])) continue
            var area = 0.0
            for (t in 0 until 4) area += pt[t][0] * pt[(t + 1) % 4][1] - pt[(t + 1) % 4][0] * pt[t][1]
            area = 0.5 * abs(area)
            if (area > bestArea) { best = pt; bestArea = area }
        }
        return best
    }

    // ---------------------------------------------------------------- perspective maths

    /** Least squares fit of the 8 perspective coefficients (crop -> photo), coordinates normalised for stability. */
    private fun solve(pairs: List<Pair4>): DoubleArray {
        val sc = 1000.0
        val ata = Array(8) { DoubleArray(8) }
        val atb = DoubleArray(8)
        fun add(row: DoubleArray, b: Double) {
            for (i in 0 until 8) {
                atb[i] += row[i] * b
                for (j in 0 until 8) ata[i][j] += row[i] * row[j]
            }
        }
        for (pr in pairs) {
            val x = pr.x / sc; val y = pr.y / sc; val u = pr.u / sc; val v = pr.v / sc
            add(doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y), u)
            add(doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y), v)
        }
        val s = gauss(ata, atb)
        return doubleArrayOf(s[0], s[1], s[2] * sc, s[3], s[4], s[5] * sc, s[6] / sc, s[7] / sc)
    }

    private fun gauss(a: Array<DoubleArray>, b: DoubleArray): DoubleArray {
        val n = b.size
        for (c in 0 until n) {
            var piv = c
            for (r in c + 1 until n) if (abs(a[r][c]) > abs(a[piv][c])) piv = r
            if (abs(a[piv][c]) < 1e-12) throw OmrException("Could not align the sheet. Try a clearer photo.")
            val tr = a[c]; a[c] = a[piv]; a[piv] = tr
            val tb = b[c]; b[c] = b[piv]; b[piv] = tb
            for (r in c + 1 until n) {
                val f = a[r][c] / a[c][c]
                if (f == 0.0) continue
                for (k in c until n) a[r][k] -= f * a[c][k]
                b[r] -= f * b[c]
            }
        }
        val x = DoubleArray(n)
        for (r in n - 1 downTo 0) {
            var s = b[r]
            for (k in r + 1 until n) s -= a[r][k] * x[k]
            x[r] = s / a[r][r]
        }
        return x
    }

    private fun apply(co: DoubleArray, x: Double, y: Double): DoubleArray {
        val d = co[6] * x + co[7] * y + 1
        return doubleArrayOf((co[0] * x + co[1] * y + co[2]) / d, (co[3] * x + co[4] * y + co[5]) / d)
    }

    /** photo -> flat crop (CW x CH), bilinear, multi-threaded. */
    private fun warp(src: Photo, co: DoubleArray): IntArray {
        val out = IntArray(CW * CH)
        val sw = src.w; val sh = src.h; val sp = src.px
        IntStream.range(0, CH).parallel().forEach { y ->
            for (x in 0 until CW) {
                val den = co[6] * x + co[7] * y + 1.0
                val u = (co[0] * x + co[1] * y + co[2]) / den
                val v = (co[3] * x + co[4] * y + co[5]) / den
                val x0 = floor(u).toInt(); val y0 = floor(v).toInt()
                if (x0 < 0 || y0 < 0 || x0 >= sw - 1 || y0 >= sh - 1) { out[y * CW + x] = -1; continue }
                val fx = ((u - x0) * 256).toInt(); val fy = ((v - y0) * 256).toInt()
                val i = y0 * sw + x0
                val c00 = sp[i]; val c10 = sp[i + 1]; val c01 = sp[i + sw]; val c11 = sp[i + sw + 1]
                val w00 = (256 - fx) * (256 - fy); val w10 = fx * (256 - fy)
                val w01 = (256 - fx) * fy; val w11 = fx * fy
                val r = (((c00 shr 16) and 255) * w00 + ((c10 shr 16) and 255) * w10 + ((c01 shr 16) and 255) * w01 + ((c11 shr 16) and 255) * w11) shr 16
                val g = (((c00 shr 8) and 255) * w00 + ((c10 shr 8) and 255) * w10 + ((c01 shr 8) and 255) * w01 + ((c11 shr 8) and 255) * w11) shr 16
                val b = ((c00 and 255) * w00 + (c10 and 255) * w10 + (c01 and 255) * w01 + (c11 and 255) * w11) shr 16
                out[y * CW + x] = (255 shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }

    // ---------------------------------------------------------------- sheet detection

    private fun sideHits(wp: IntArray, mode: String): List<Hit> {
        val m = colorMask(wp, CW, CH, mode, 60)
        val found = ArrayList<Hit>()
        val hw = 5.4 * SC; val hh = 3.7 * SC
        for (sx in SIDE_X) for (sy in SIDE_Y) {
            val cx = p(sx); val cy = p(sy)
            val wx0 = max(0, cx - (10 * SC).toInt()); val wx1 = min(CW, cx + (10 * SC).toInt())
            val wy0 = max(0, cy - (8 * SC).toInt()); val wy1 = min(CH, cy + (8 * SC).toInt())
            if (wy1 - wy0 < 5 || wx1 - wx0 < 5) continue
            val cx0 = max(0, (cx - hw * .6).toInt()); val cx1 = min(CW, (cx + hw * .6).toInt() + 1)
            val cy0 = max(0, (cy - hh * .6).toInt()); val cy1 = min(CH, (cy + hh * .6).toInt() + 1)
            var coreN = 0; var coreHit = 0
            for (y in cy0 until cy1) for (x in cx0 until cx1) { coreN++; if (m[y * CW + x]) coreHit++ }
            if (coreN == 0 || coreHit.toDouble() / coreN <= 0.7) continue
            var n = 0; var sxm = 0.0; var sym = 0.0
            for (y in wy0 until wy1) for (x in wx0 until wx1) if (m[y * CW + x]) { n++; sxm += x; sym += y }
            if (n > 0) found.add(Hit(sxm / n, sym / n, cx.toDouble(), cy.toDouble()))
        }
        return found
    }

    private fun findSheet(img: Photo, small: Photo): Found {
        val s = img.w / 900.0
        for (mode in arrayOf("red", "dark")) {
            val m = colorMask(small.px, small.w, small.h, mode, 25)
            val c = findBlobs(m, small.w, small.h)
            if (c.size < 4) continue
            val q0 = pickQuad(c, small.w) ?: continue
            val q = q0.map { doubleArrayOf(it[0] * s, it[1] * s) }
            var best: Found? = null
            for (rot in 0 until 4) {
                val pr = (0 until 4).map { i ->
                    val pt = q[(i + rot) % 4]
                    Pair4(pt[0], pt[1], CORNERS[i][0], CORNERS[i][1])
                }
                val co = solve(pr.map { Pair4(it.u, it.v, it.x * SC, it.y * SC) })
                val n = sideHits(warp(img, co), mode).size
                if (best == null || n > best.sides) best = Found(co, mode, pr, n, rot)
            }
            val b = best!!
            if (b.sides < 10) continue
            return b
        }
        throw OmrException("Could not find the 4 corner marks. Capture the whole sheet (all 4 corners), flat and well lit, then try again.")
    }

    private fun refine(img: Photo, f: Found): DoubleArray {
        var co = f.co
        repeat(2) {
            val wp = warp(img, co)
            val hits = sideHits(wp, f.mode)
            if (hits.size < 16) return co
            val pairs = ArrayList<Pair4>()
            for (h in hits) {
                val uv = apply(co, h.x, h.y)
                pairs.add(Pair4(uv[0], uv[1], h.ex, h.ey))
            }
            repeat(4) { f.cpairs.forEach { pairs.add(Pair4(it.u, it.v, it.x * SC, it.y * SC)) } }
            co = solve(pairs)
        }
        return co
    }

    /** The 4 square corner marks of any sheet (TL, TR, BR, BL), or null. */
    fun cornerMarks(small: Bitmap): FloatArray? {
        val ph = photoOf(small)
        val q = pickQuad(findBlobs(darkMask(ph.px, ph.w, ph.h, 25, 0.62), ph.w, ph.h), ph.w, false) ?: return null
        // reject quads that cover too little of the photo (usually bubbles, not corner marks)
        if ((q[1][0] - q[0][0]) < 0.5 * ph.w || (q[3][1] - q[0][1]) < 0.4 * ph.h) return null
        return FloatArray(8) { q[it / 2][it % 2].toFloat() }
    }

    // ---------------------------------------------------------------- main entry

    fun scan(src: Bitmap, key: String): OmrOutput {
        val img = photoOf(src)
        val smallBmp = Bitmap.createScaledBitmap(src, 900, (src.height * 900.0 / src.width).roundToInt(), true)
        val small = photoOf(smallBmp)
        smallBmp.recycle()

        val found = findSheet(img, small)
        val co = refine(img, found)
        val wp = warp(img, co)
        val ink = makeInk(wp, found.mode)

        val offs = ArrayList<Int>()
        for (dy in -R_IN..R_IN) for (dx in -R_IN..R_IN) if (dx * dx + dy * dy <= R_IN * R_IN) offs.add(dy * CW + dx)
        val circ = offs.toIntArray()
        val shifts = intArrayOf(-SHIFT, 0, SHIFT)

        fun ratio(cx: Int, cy: Int): Double {
            var best = 0.0
            for (sy in shifts) for (sx in shifts) {
                val y = cy + sy; val x = cx + sx
                if (y - R_IN < 0 || x - R_IN < 0 || y + R_IN >= CH || x + R_IN >= CW) continue
                val base = y * CW + x
                var cnt = 0
                for (o in circ) if (ink[base + o]) cnt++
                val r = cnt.toDouble() / circ.size
                if (r > best) best = r
            }
            return best
        }

        val dbg = Bitmap.createBitmap(CW, CH, Bitmap.Config.ARGB_8888)
        dbg.setPixels(wp, 0, CW, 0, 0, CW, CH)
        val canvas = Canvas(dbg)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        fun dot(cx: Int, cy: Int) {
            stroke.color = Color.rgb(0, 90, 255); stroke.strokeWidth = 1.5f
            canvas.drawCircle(cx.toFloat(), cy.toFloat(), 3f, stroke)
        }
        fun ring(cx: Int, cy: Int, color: Int, r: Float = 19f, w: Float = 4f) {
            stroke.color = color; stroke.strokeWidth = w
            canvas.drawCircle(cx.toFloat(), cy.toFloat(), r, stroke)
        }
        stroke.color = Color.rgb(0, 160, 255); stroke.strokeWidth = 3f
        for (c in CORNERS) {
            val cx = p(c[0]); val cy = p(c[1])
            canvas.drawRect((cx - 22).toFloat(), (cy - 22).toFloat(), (cx + 22).toFloat(), (cy + 22).toFloat(), stroke)
        }

        val green = Color.rgb(0, 200, 0)
        val red = Color.rgb(255, 0, 0)
        val ans = StringBuilder()
        for (q in 0 until 100) {
            val row = q % 20
            val cy = p(ANS_Y0 + (ANS_Y1 - ANS_Y0) * row / 19)
            val xs = ANS_X[q / 20].map { p(it) }
            val ratios = xs.map { cx -> ratio(cx, cy).also { dot(cx, cy) } }
            val marked = ratios.indices.filter { ratios[it] > FILL_T }
            val ch = when {
                marked.size == 1 -> "ABCD"[marked[0]]
                marked.isEmpty() -> '-'
                else -> '*'
            }
            ans.append(ch)
            val k = key.getOrElse(q) { '-' }
            if (ch in 'A'..'D') {
                val ok = k !in 'A'..'D' || k == ch
                ring(xs["ABCD".indexOf(ch)], cy, if (ok) green else red)
                if (!ok) ring(xs["ABCD".indexOf(k)], cy, green, 12f, 3f)
            } else if (k in 'A'..'D') {
                ring(xs["ABCD".indexOf(k)], cy, Color.rgb(255, 170, 0), 12f, 3f)
            }
        }

        fun readDigits(cfg: DoubleArray): String {
            val n = cfg[4].toInt()
            val sb = StringBuilder()
            for (c in 0 until n) {
                val cx = p(cfg[0] + (cfg[1] - cfg[0]) * c / (n - 1))
                val rs = (0 until 10).map { dg ->
                    val cy = p(cfg[2] + (cfg[3] - cfg[2]) * dg / 9)
                    ratio(cx, cy).also { dot(cx, cy) }
                }
                val m = rs.indices.filter { rs[it] > FILL_T }
                if (m.size == 1) {
                    sb.append(m[0])
                    ring(cx, p(cfg[2] + (cfg[3] - cfg[2]) * m[0] / 9), green)
                } else sb.append(if (m.isEmpty()) '?' else '*')
            }
            return sb.toString()
        }

        val roll = readDigits(ROLL)
        val reg = readDigits(REG)

        val outBmp = Bitmap.createScaledBitmap(dbg, (CW * 0.6).toInt(), (CH * 0.6).toInt(), true)
        dbg.recycle()
        return OmrOutput(ans.toString(), roll, reg, if (found.mode == "red") "red" else "dark (B&W)", found.sides, found.rot * 90, outBmp)
    }
}
