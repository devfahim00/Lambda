package com.devfahim00.lambda.scan

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Finds the 4 square corner marks of a sheet anywhere in a photo: any size, any rotation, with
 * clutter around it. Plain Kotlin on a grayscale array (use the green channel, so that red and
 * black print both come out dark).
 *
 * For the OMR-100 sheet a candidate quad is accepted only if its perspective puts the 40 side marks
 * where they belong, so background squares cannot fool it.
 */
object MarkDetector {
    // OMR-100 geometry in PDF points (same numbers as builtin_omr.py)
    const val PAGE_W = 595.28f
    const val PAGE_H = 841.89f
    const val INSET = 22f
    private const val SPAN_W = PAGE_W - 2 * INSET
    private const val SPAN_H = PAGE_H - 2 * INSET

    private const val SIDE_MARKS = 40
    /** score = side marks seen (0..40) + 2 x header landmarks seen (0..5) */
    private const val GOOD = 45
    private const val ENOUGH = 32
    private const val MIN_PER_COLUMN = 9
    private const val MAX_BLOBS = 420

    private class Blob(val x: Double, val y: Double, val area: Int) {
        val side = sqrt(area.toDouble())
    }

    /** radius and ratio set the adaptive threshold; contrast is how dark a mark must be against its paper. */
    private class Pass(val radius: Int, val ratio: Double, val contrast: Double)

    private class Image(val g: IntArray, val w: Int, val h: Int) {
        private val w1 = w + 1
        private val sum = IntArray(w1 * (h + 1)).also { s ->
            for (y in 0 until h) {
                var row = 0
                for (x in 0 until w) {
                    row += g[y * w + x]
                    s[(y + 1) * w1 + x + 1] = s[y * w1 + x + 1] + row
                }
            }
        }

        fun mean(x: Int, y: Int, r: Int): Double {
            val x0 = max(0, x - r); val x1 = min(w, x + r + 1)
            val y0 = max(0, y - r); val y1 = min(h, y + r + 1)
            val v = sum[y1 * w1 + x1] - sum[y0 * w1 + x1] - sum[y1 * w1 + x0] + sum[y0 * w1 + x0]
            return v.toDouble() / ((x1 - x0) * (y1 - y0)) + 1.0
        }
    }

    /**
     * Corners of the OMR-100 sheet as x0,y0..x3,y3 in the sheet's own order (top-left, top-right,
     * bottom-right, bottom-left), however the paper is turned in the photo. Null when not found.
     * [only] runs a single thresholding pass (0 until [PASSES]), to keep live frames fast.
     */
    fun findOmr(gray: IntArray, w: Int, h: Int, only: Int? = null): FloatArray? {
        val img = Image(smooth(gray, w, h), w, h)
        var best: FloatArray? = null
        var bestScore = ENOUGH - 1
        val all = passes(w, h)
        for (pass in if (only == null) all else listOf(all[only % all.size])) {
            val blobs = squares(img, pass)
            forEachQuad(blobs) { q, areas ->
                // try all 4 ways of turning the sheet
                for (turn in 0 until 4) {
                    val c = FloatArray(8) { q[((it / 2 + turn) % 4) * 2 + it % 2] }
                    val top = hypot(c[2] - c[0], c[3] - c[1]) + hypot(c[4] - c[6], c[5] - c[7])
                    val left = hypot(c[6] - c[0], c[7] - c[1]) + hypot(c[4] - c[2], c[5] - c[3])
                    if (top > left * 1.15f) continue          // the sheet is taller than wide
                    if (!cornerSizesFit(c, FloatArray(4) { areas[(it + turn) % 4] })) continue
                    val score = score(img, c, pass, bestScore)
                    if (score > bestScore) { bestScore = score; best = c }
                }
                bestScore < GOOD
            }
            if (bestScore >= GOOD) break
        }
        return best
    }

    /** Fallback for sheets with unknown layout: the largest sheet-shaped group of 4 equal squares. */
    fun findAny(gray: IntArray, w: Int, h: Int, aspect: Float): FloatArray? {
        val img = Image(smooth(gray, w, h), w, h)
        val want = min(aspect, 1f / aspect)
        for (pass in passes(w, h)) {
            var best: FloatArray? = null
            var bestArea = 0.06f * w * h                      // ignore tiny groups such as bubbles
            forEachQuad(squares(img, pass)) { q, _ ->
                val d = FloatArray(4) { hypot(q[it * 2] - q[(it + 1) % 4 * 2], q[it * 2 + 1] - q[(it + 1) % 4 * 2 + 1]) }
                val a = d[0] + d[2]
                val b = d[1] + d[3]
                var area = 0f
                for (i in 0 until 4) area += q[i * 2] * q[(i + 1) % 4 * 2 + 1] - q[(i + 1) % 4 * 2] * q[i * 2 + 1]
                area = abs(area) / 2
                if (area > bestArea && abs(min(a, b) / max(a, b) - want) < 0.12f) { best = q.copyOf(); bestArea = area }
                true
            }
            val found = best ?: continue
            val first = (0 until 4).minByOrNull { found[it * 2] + found[it * 2 + 1] }!!
            return FloatArray(8) { found[((it / 2 + first) % 4) * 2 + it % 2] }
        }
        return null
    }

    /** 3x3 average: closes the dots of a halftone print so that a grey mark stays one solid blob. */
    private fun smooth(g: IntArray, w: Int, h: Int): IntArray {
        val row = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val i = y * w + x
            row[i] = g[if (x > 0) i - 1 else i] + g[i] + g[if (x < w - 1) i + 1 else i]
        }
        return IntArray(w * h) { (row[if (it >= w) it - w else it] + row[it] + row[if (it < w * (h - 1)) it + w else it]) / 9 }
    }

    const val PASSES = 5

    private fun passes(w: Int, h: Int): List<Pass> {
        val u = max(w, h)
        return listOf(
            Pass(u / 24, 0.62, 0.72),
            Pass(u / 110, 0.90, 0.90),
            Pass(u / 50, 0.75, 0.72),
            Pass(u / 70, 0.90, 0.90),
            Pass(u / 50, 0.87, 0.84),
        )
    }

    /** Solid, roughly square dark blobs with light paper around them. */
    private fun squares(img: Image, pass: Pass): List<Blob> {
        val w = img.w; val h = img.h
        val dark = BooleanArray(w * h) { img.g[it] < img.mean(it % w, it / w, pass.radius) * pass.ratio }
        val u = max(w, h)
        val minArea = max(10, (u * 0.0035 * u * 0.0035).toInt())
        val maxArea = (u * 0.05 * u * 0.05).toInt()
        val stack = IntArray(w * h)
        val out = ArrayList<Blob>()
        for (start in 0 until w * h) {
            if (!dark[start]) continue
            var sp = 0
            stack[sp++] = start
            dark[start] = false
            var n = 0
            var sx = 0.0; var sy = 0.0; var sxx = 0.0; var syy = 0.0; var sxy = 0.0
            var edge = false
            var ink = 0L
            while (sp > 0) {
                val i = stack[--sp]
                val y = i / w; val x = i - y * w
                n++; ink += img.g[i]; sx += x; sy += y; sxx += x.toDouble() * x; syy += y.toDouble() * y; sxy += x.toDouble() * y
                if (x == 0 || y == 0 || x == w - 1 || y == h - 1) edge = true
                if (x + 1 < w && dark[i + 1]) { dark[i + 1] = false; stack[sp++] = i + 1 }
                if (x > 0 && dark[i - 1]) { dark[i - 1] = false; stack[sp++] = i - 1 }
                if (y + 1 < h && dark[i + w]) { dark[i + w] = false; stack[sp++] = i + w }
                if (y > 0 && dark[i - w]) { dark[i - w] = false; stack[sp++] = i - w }
            }
            if (edge || n < minArea || n > maxArea) continue
            val cx = sx / n; val cy = sy / n
            val mxx = sxx / n - cx * cx + 1.0 / 12
            val myy = syy / n - cy * cy + 1.0 / 12
            val mxy = sxy / n - cx * cy
            val mid = (mxx + myy) / 2
            val dev = sqrt((mxx - myy) * (mxx - myy) / 4 + mxy * mxy)
            val l1 = mid + dev; val l2 = mid - dev
            if (l2 <= 0 || l1 / l2 > 2.8) continue
            // a filled rectangle, at any angle, has area = 12 * sqrt(l1 * l2)
            val solid = n / (12 * sqrt(l1 * l2))
            if (solid < 0.8 || solid > 1.2) continue
            // paper all around
            val reach = sqrt(n.toDouble()) * 1.1 + 1
            var light = 0
            var paper = 0
            for (k in 0 until 8) {
                val x = (cx + reach * DIR_X[k]).toInt(); val y = (cy + reach * DIR_Y[k]).toInt()
                if (x in 0 until w && y in 0 until h && img.g[y * w + x] >= img.mean(x, y, pass.radius) * pass.ratio) {
                    light++
                    paper += img.g[y * w + x]
                }
            }
            // ink is darker than the paper next to it, grain and texture hardly are
            if (light >= 6 && ink * light < paper.toLong() * n * pass.contrast) out.add(Blob(cx, cy, n))
        }
        return if (out.size <= MAX_BLOBS) out else out.sortedByDescending { it.area }.take(MAX_BLOBS)
    }

    private val DIR_X = doubleArrayOf(1.0, 0.707, 0.0, -0.707, -1.0, -0.707, 0.0, 0.707)
    private val DIR_Y = doubleArrayOf(0.0, 0.707, 1.0, 0.707, 0.0, -0.707, -1.0, -0.707)

    /**
     * Calls [use] for every 4 blobs that could be the corners of one sheet (in clockwise order on
     * screen) until it returns false. Blob pairs are tried as diagonals, so the search stays small.
     */
    private fun forEachQuad(blobs: List<Blob>, use: (FloatArray, FloatArray) -> Boolean) {
        val list = blobs.sortedByDescending { it.area }
        var budget = 1_500_000
        for (i in list.indices) {
            val a = list[i]
            for (j in i + 1 until list.size) {
                val c = list[j]
                if (a.area > c.area * 1.8) break              // sorted: the rest are smaller still
                val s = (a.side + c.side) / 2
                val diag = hypot(c.x - a.x, c.y - a.y)
                // corner squares are 12 pt, the sheet diagonal is about 80 squares long
                if (diag < 50 * s || diag > 125 * s) continue
                val left = ArrayList<Blob>()
                val right = ArrayList<Blob>()
                for (k in i + 1 until list.size) {
                    if (k == j) continue
                    val b = list[k]
                    if (a.area > b.area * 1.8) break
                    val da = hypot(b.x - a.x, b.y - a.y)
                    val dc = hypot(b.x - c.x, b.y - c.y)
                    if (min(da, dc) < 0.3 * diag || max(da, dc) > 0.95 * diag) continue
                    val cross = (c.x - a.x) * (b.y - a.y) - (c.y - a.y) * (b.x - a.x)
                    if (cross < -0.2 * diag * diag) left.add(b) else if (cross > 0.2 * diag * diag) right.add(b)
                }
                for (b in left) for (d in right) {
                    val q = floatArrayOf(
                        a.x.toFloat(), a.y.toFloat(), b.x.toFloat(), b.y.toFloat(),
                        c.x.toFloat(), c.y.toFloat(), d.x.toFloat(), d.y.toFloat(),
                    )
                    if (!plausible(q)) continue
                    val areas = floatArrayOf(a.area.toFloat(), b.area.toFloat(), c.area.toFloat(), d.area.toFloat())
                    if (--budget < 0 || !use(q, areas)) return
                }
            }
        }
    }

    /** Convex, with opposite sides of similar length and no very sharp corner. */
    private fun plausible(q: FloatArray): Boolean {
        val len = FloatArray(4)
        for (i in 0 until 4) {
            val ax = q[(i + 1) % 4 * 2] - q[i * 2]
            val ay = q[(i + 1) % 4 * 2 + 1] - q[i * 2 + 1]
            val bx = q[(i + 3) % 4 * 2] - q[i * 2]
            val by = q[(i + 3) % 4 * 2 + 1] - q[i * 2 + 1]
            len[i] = hypot(ax, ay)
            val sin = (ax * by - ay * bx) / (len[i] * hypot(bx, by))
            if (sin < 0.75f) return false                     // also rejects the wrong winding
        }
        return max(len[0], len[2]) < 1.4f * min(len[0], len[2]) && max(len[1], len[3]) < 1.4f * min(len[1], len[3])
    }

    /** Perspective map from the corner-mark rectangle (u, v in 0..1) to the photo. */
    fun project(c: FloatArray): Projection {
        val x0 = c[0]; val y0 = c[1]; val x1 = c[2]; val y1 = c[3]
        val x2 = c[4]; val y2 = c[5]; val x3 = c[6]; val y3 = c[7]
        val dx1 = x1 - x2; val dx2 = x3 - x2; val dx3 = x0 - x1 + x2 - x3
        val dy1 = y1 - y2; val dy2 = y3 - y2; val dy3 = y0 - y1 + y2 - y3
        val den = dx1 * dy2 - dx2 * dy1
        val g = (dx3 * dy2 - dx2 * dy3) / den
        val k = (dx1 * dy3 - dx3 * dy1) / den
        val a = x1 - x0 + g * x1; val b = x3 - x0 + k * x3
        val d = y1 - y0 + g * y1; val e = y3 - y0 + k * y3
        return Projection(a, b, x0, d, e, y0, g, k)
    }

    class Projection(
        private val a: Float, private val b: Float, private val c: Float,
        private val d: Float, private val e: Float, private val f: Float,
        private val g: Float, private val h: Float,
    ) {
        fun x(u: Float, v: Float) = (a * u + b * v + c) / (g * u + h * v + 1)
        fun y(u: Float, v: Float) = (d * u + e * v + f) / (g * u + h * v + 1)
    }

    /** Each corner blob must be as big as a 12 pt square would look at that spot. */
    private fun cornerSizesFit(c: FloatArray, areas: FloatArray): Boolean {
        val at = project(c)
        val du = 6f / SPAN_W
        val dv = 6f / SPAN_H
        for (i in 0 until 4) {
            val u = if (i == 1 || i == 2) 1f else 0f
            val v = if (i >= 2) 1f else 0f
            val px = at.x(u - du, v - dv)
            val py = at.y(u - du, v - dv)
            val want = abs(
                (at.x(u + du, v - dv) - px) * (at.y(u - du, v + dv) - py) -
                    (at.y(u + du, v - dv) - py) * (at.x(u - du, v + dv) - px),
            )
            if (areas[i] < want * 0.55f || areas[i] > want * 1.7f + 6) return false
        }
        return true
    }

    /**
     * Side marks plus a few solid spots of the header that the OMR-100 sheet has, so that a wrong
     * top corner is noticed too. Returns early (with a low score) when [mustBeat] is out of reach.
     */
    private fun score(img: Image, c: FloatArray, pass: Pass, mustBeat: Int): Int {
        val at = project(c)
        val w = img.w
        val h = img.h
        fun value(xPt: Float, yPt: Float, radius: Int = pass.radius): Double {
            val u = (xPt - INSET) / SPAN_W
            val v = (yPt - INSET) / SPAN_H
            val px = at.x(u, v).toInt()
            val py = at.y(u, v).toInt()
            if (px !in 0 until w || py !in 0 until h) return -1.0
            return img.g[py * w + px] / img.mean(px, py, radius)
        }
        val limit = min(0.92, pass.ratio + 0.05)
        // quick rejection: most wrong quads have no ink at all where a few side marks should be
        var quick = 0
        for (row in 1 until 20 step 4) {
            val y = 396.9f + 17.389f * row
            if (value(31.2f, y) in 0.0..limit) quick++
            if (value(559.2f, y) in 0.0..limit) quick++
            if (quick + 2 * (4 - row / 4) < 5) return 0
        }
        var hits = 0
        var left = SIDE_MARKS
        for (column in 0 until 2) {
            val x = if (column == 0) 31.2f else 559.2f
            var inColumn = 0
            for (row in 0 until 20) {
                left--
                val y = 396.9f + 17.389f * row
                val core = value(x, y)
                if (core >= 0 && core < limit && value(x - 2.5f, y) in 0.0..limit && value(x + 2.5f, y) in 0.0..limit) {
                    var light = 0
                    if (value(x - 8.8f, y) > core * 1.15) light++
                    if (value(x + 8.8f, y) > core * 1.15) light++
                    if (value(x, y - 7.5f) > core * 1.15) light++
                    if (value(x, y + 7.5f) > core * 1.15) light++
                    if (light >= 3) { hits++; inColumn++ }
                }
                if (hits + left + 10 <= mustBeat) return 0    // cannot win any more
            }
            if (inColumn < MIN_PER_COLUMN) return 0
        }
        // header: logo block (3 spots) and the filled "correct" example bubble, each against paper nearby
        val wide = max(w, h) / 14
        fun solid(x: Float, y: Float, paperX: Float, paperY: Float): Int {
            val ink = value(x, y, wide)
            return if (ink >= 0 && value(paperX, paperY, wide) > ink * 1.18) 2 else 0
        }
        return hits +
            solid(48f, 29f, 48f, 17f) +
            solid(48f, 55f, 48f, 68f) +
            solid(34.5f, 42f, 23f, 46f) +
            solid(424.8f, 109.8f, 413f, 109.8f) +
            solid(424.8f, 109.8f, 437f, 109.8f)
    }
}
