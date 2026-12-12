package com.devfahim00.lambda.scan

import android.graphics.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.*

/** type: "ans" (rows = questions, cols = options), "roll" / "reg" (rows = digits 0-9, cols = digit count).
 *  (x0,y0) = first bubble centre, (x1,y1) = last bubble centre, as fractions of the flattened sheet. */
data class Block(val type: String, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val rows: Int, val cols: Int) {
    fun x(c: Int) = if (cols < 2) x0 else x0 + (x1 - x0) * c / (cols - 1)
    fun y(r: Int) = if (rows < 2) y0 else y0 + (y1 - y0) * r / (rows - 1)
}

data class Profile(
    val id: String, val name: String, val aspect: Float, val red: Boolean,
    val fill: Float, val radius: Float, val blocks: List<Block>,
    /** Python source; when set, it does the detection instead of the blocks. */
    val script: String = "",
) {
    val questions get() = blocks.filter { it.type == "ans" }.sumOf { it.rows }
}

class ProfileStore(filesDir: File) {
    private val dir = File(filesDir, "profiles").apply { mkdirs() }

    fun load(): List<Profile> = dir.listFiles().orEmpty().mapNotNull { f ->
        runCatching {
            val o = JSONObject(f.readText())
            val a = o.getJSONArray("blocks")
            fun JSONObject.fl(k: String) = getDouble(k).toFloat()
            Profile(o.getString("id"), o.getString("name"), o.fl("aspect"), o.getBoolean("red"), o.fl("fill"), o.fl("radius"),
                (0 until a.length()).map { a.getJSONObject(it) }.map {
                    Block(it.getString("type"), it.fl("x0"), it.fl("y0"), it.fl("x1"), it.fl("y1"), it.getInt("rows"), it.getInt("cols"))
                }, o.optString("script"))
        }.getOrNull()
    }.sortedBy { it.name }

    fun save(p: Profile) {
        val a = JSONArray()
        p.blocks.forEach {
            a.put(JSONObject().put("type", it.type).put("x0", it.x0.toDouble()).put("y0", it.y0.toDouble())
                .put("x1", it.x1.toDouble()).put("y1", it.y1.toDouble()).put("rows", it.rows).put("cols", it.cols))
        }
        File(dir, "${p.id}.json").writeText(
            JSONObject().put("id", p.id).put("name", p.name).put("aspect", p.aspect.toDouble()).put("red", p.red)
                .put("fill", p.fill.toDouble()).put("radius", p.radius.toDouble()).put("blocks", a).put("script", p.script).toString())
    }

    fun delete(id: String) { File(dir, "$id.json").delete() }
}

object CustomOmr {
    private const val W = 1400

    /** Corners are x0,y0..x3,y3 in photo pixels: top-left, top-right, bottom-right, bottom-left. */
    fun aspectOf(c: FloatArray): Float {
        fun d(a: Int, b: Int) = hypot(c[a * 2] - c[b * 2], c[a * 2 + 1] - c[b * 2 + 1])
        return ((d(0, 1) + d(3, 2)) / (d(0, 3) + d(1, 2))).coerceIn(0.3f, 3f)
    }

    fun flatten(src: Bitmap, c: FloatArray, aspect: Float): Bitmap {
        val h = (W / aspect).roundToInt()
        val m = Matrix()
        val dst = floatArrayOf(0f, 0f, W.toFloat(), 0f, W.toFloat(), h.toFloat(), 0f, h.toFloat())
        if (!m.setPolyToPoly(c, 0, dst, 0, 4)) throw OmrException("Corner positions are not valid.")
        val out = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        Canvas(out).apply { drawColor(Color.WHITE); drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG)) }
        return out
    }

    /** Best guess for the 4 corners: square corner marks, else the bright paper outline, else the image edges. */
    fun detectCorners(src: Bitmap, aspect: Float = 0.69f): FloatArray {
        // corner marks first; they work on any background
        (CornerMarks.findOmr(src) ?: CornerMarks.findAny(src, aspect))?.let { return it }
        val w = 600
        val h = (src.height * w.toFloat() / src.width).roundToInt()
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val gray = IntArray(w * h) { (Color.red(px[it]) * 3 + Color.green(px[it]) * 6 + Color.blue(px[it])) / 10 }
        val s = src.width.toFloat() / w

        // paper outline: threshold between dark and bright means, take extreme points
        var t = gray.average()
        repeat(5) {
            val lo = gray.filter { it <= t }.average()
            val hi = gray.filter { it > t }.average()
            if (!lo.isNaN() && !hi.isNaN()) t = (lo + hi) / 2
        }
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        var best = 0
        var quad = floatArrayOf(0f, 0f, w - 1f, 0f, w - 1f, h - 1f, 0f, h - 1f)
        for (start in gray.indices) {
            if (seen[start] || gray[start] <= t) continue
            var sp = 0; var n = 0
            stack[sp++] = start; seen[start] = true
            val ext = intArrayOf(start, start, start, start)
            fun sum(i: Int) = i % w + i / w
            fun dif(i: Int) = i % w - i / w
            while (sp > 0) {
                val i = stack[--sp]; n++
                if (sum(i) < sum(ext[0])) ext[0] = i
                if (dif(i) > dif(ext[1])) ext[1] = i
                if (sum(i) > sum(ext[2])) ext[2] = i
                if (dif(i) < dif(ext[3])) ext[3] = i
                for (j in intArrayOf(if (i % w > 0) i - 1 else -1, if (i % w < w - 1) i + 1 else -1, i - w, i + w)) {
                    if (j >= 0 && j < w * h && !seen[j] && gray[j] > t) { seen[j] = true; stack[sp++] = j }
                }
            }
            if (n > best && n > w * h / 5) {
                best = n
                quad = FloatArray(8) { val e = ext[it / 2]; (if (it % 2 == 0) e % w else e / w).toFloat() }
            }
        }
        small.recycle()
        return quad.map { it * s }.toFloatArray()
    }

    fun read(src: Bitmap, corners: FloatArray, p: Profile, key: String): OmrOutput {
        val img = flatten(src, corners, p.aspect)
        val w = img.width; val h = img.height
        val px = IntArray(w * h)
        img.getPixels(px, 0, w, 0, 0, w, h)
        // red channel only makes red/pink print disappear, pencil and pen stay dark
        val gray = IntArray(w * h) {
            if (p.red) Color.red(px[it]) else (Color.red(px[it]) * 3 + Color.green(px[it]) * 6 + Color.blue(px[it])) / 10
        }
        val r = max(3, (p.radius * w).roundToInt())
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f }
        val canvas = Canvas(img)

        fun ratio(fx: Float, fy: Float): Double {
            val cx = (fx * w).roundToInt(); val cy = (fy * h).roundToInt()
            // local paper brightness around the bubble
            val around = ArrayList<Int>()
            for (y in cy - r * 3..cy + r * 3 step 3) for (x in cx - r * 3..cx + r * 3 step 3)
                if (x in 0 until w && y in 0 until h) around.add(gray[y * w + x])
            if (around.isEmpty()) return 0.0
            around.sort()
            val limit = around[around.size * 9 / 10] * 0.65
            var best = 0.0
            val step = max(1, r / 3)
            for (sy in -step..step step step) for (sx in -step..step step step) {
                var n = 0; var dark = 0
                for (dy in -r..r) for (dx in -r..r) {
                    val x = cx + sx + dx; val y = cy + sy + dy
                    if (dx * dx + dy * dy <= r * r && x in 0 until w && y in 0 until h) { n++; if (gray[y * w + x] < limit) dark++ }
                }
                if (n > 0) best = max(best, dark.toDouble() / n)
            }
            return best
        }

        fun marked(v: List<Double>): List<Int> {
            val low = v.minOrNull() ?: 0.0
            return v.indices.filter { v[it] > p.fill && v[it] - low > 0.15 }
        }

        fun ring(fx: Float, fy: Float, color: Int) {
            paint.color = color
            canvas.drawCircle(fx * w, fy * h, r * 1.5f, paint)
        }

        val ans = StringBuilder()
        var roll = ""; var reg = ""
        for (b in p.blocks) {
            if (b.type == "ans") {
                for (row in 0 until b.rows) {
                    val m = marked((0 until b.cols).map { ratio(b.x(it), b.y(row)) })
                    val ch = when (m.size) { 0 -> '-'; 1 -> "ABCD"[m[0]]; else -> '*' }
                    val k = key.getOrElse(ans.length) { '-' }
                    if (m.size == 1) ring(b.x(m[0]), b.y(row), if (k !in 'A'..'D' || k == ch) Color.rgb(0, 190, 0) else Color.RED)
                    if (k in 'A'..'D' && k != ch && "ABCD".indexOf(k) < b.cols) ring(b.x("ABCD".indexOf(k)), b.y(row), Color.rgb(255, 170, 0))
                    ans.append(ch)
                }
            } else {
                val digits = (0 until b.cols).joinToString("") { c ->
                    val m = marked((0 until b.rows).map { ratio(b.x(c), b.y(it)) })
                    m.forEach { ring(b.x(c), b.y(it), Color.BLUE) }
                    when (m.size) { 0 -> "?"; 1 -> m[0].toString(); else -> "*" }
                }
                if (b.type == "roll") roll = digits else reg = digits
            }
        }
        return OmrOutput(ans.toString().padEnd(100, '-').take(100), roll, reg, p.name, img)
    }
}
