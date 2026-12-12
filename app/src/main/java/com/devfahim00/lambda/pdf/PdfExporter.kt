package com.devfahim00.lambda.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.devfahim00.lambda.data.Exam
import com.devfahim00.lambda.data.Scoring
import java.io.OutputStream

enum class PdfMode(val label: String, val suffix: String) {
    QUESTIONS("Question only", "questions"),
    KEY("Answer key only", "answer_key"),
    BOTH("Question + Key", "with_key"),
}

/** Modern A4 question paper and answer key using the platform PdfDocument. */
object PdfExporter {
    private const val PW = 595
    private const val PH = 842
    private const val M = 34f
    private const val GAP = 24f
    private const val FULL_W = PW - 2 * M
    private const val COL_W = (FULL_W - GAP) / 2
    private const val BOTTOM = PH - 42f

    private val ACCENT = Color.rgb(67, 56, 202)
    private val INK = Color.rgb(17, 24, 39)
    private val MUTED = Color.rgb(107, 114, 128)
    private val SOFT = Color.rgb(238, 242, 255)
    private val LINE = Color.rgb(216, 219, 228)

    private fun text(size: Float, color: Int = INK, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }

    private fun stroke(color: Int, width: Float = 0.8f) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.STROKE
        strokeWidth = width
    }

    private fun layout(s: CharSequence, p: TextPaint, width: Float) =
        StaticLayout.Builder.obtain(s, 0, s.length, p, width.toInt()).setLineSpacing(0f, 1.12f).build()

    private fun Canvas.drawAt(l: StaticLayout, x: Float, y: Float) {
        save(); translate(x, y); l.draw(this); restore()
    }

    private class Pages(val doc: PdfDocument, val title: String) {
        private var number = 0
        private var page: PdfDocument.Page? = null
        lateinit var c: Canvas
        var y = M
        var col = 0
        var top = M

        fun newPage(runningHead: Boolean) {
            finish()
            number++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(PW, PH, number).create())
            page = p
            c = p.canvas
            col = 0
            y = M
            if (runningHead) {
                c.drawText(fit(title, text(8.5f, MUTED), FULL_W), M, y + 4f, text(8.5f, MUTED))
                c.drawLine(M, y + 11f, PW - M, y + 11f, stroke(LINE))
                y += 24f
            }
            top = y
        }

        fun fit(s: String, p: TextPaint, width: Float) =
            TextUtils.ellipsize(s, p, width, TextUtils.TruncateAt.END).toString()

        fun finish() {
            val p = page ?: return
            c.drawLine(M, PH - 30f, PW - M, PH - 30f, stroke(LINE))
            c.drawText(fit(title, text(8f, MUTED), FULL_W - 80f), M, PH - 17f, text(8f, MUTED))
            val right = text(8f, ACCENT, true).apply { textAlign = Paint.Align.RIGHT }
            c.drawText("Page $number", PW - M, PH - 17f, right)
            doc.finishPage(p)
            page = null
        }

        fun divider() {
            val x = M + COL_W + GAP / 2
            c.drawLine(x, top, x, BOTTOM, stroke(LINE))
        }

        /** Two-column flow: moves to the next column / page when the block does not fit. */
        fun place(height: Float, draw: (Canvas, Float, Float) -> Unit) {
            if (y + height > BOTTOM && y > top) {
                if (col == 0) { col = 1; y = top } else { newPage(true); divider() }
            }
            draw(c, M + col * (COL_W + GAP), y)
            y += height
        }
    }

    fun write(exam: Exam, mode: PdfMode, out: OutputStream) {
        val doc = PdfDocument()
        try {
            val pages = Pages(doc, exam.title)
            if (mode != PdfMode.KEY) questions(pages, exam)
            if (mode != PdfMode.QUESTIONS) answerKey(pages, exam)
            pages.finish()
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    /** Coloured title card at the top of a section. */
    private fun banner(pages: Pages, kicker: String, exam: Exam) {
        val inner = FULL_W - 36f
        val title = layout(exam.title, text(19f, Color.WHITE, true), inner)
        val sub = listOf(exam.subject, exam.info).filter { it.isNotBlank() }.joinToString("   \u2022   ")
        val subL = if (sub.isEmpty()) null else layout(sub, text(9.5f, Color.rgb(224, 231, 255)), inner)
        val h = 30f + title.height + (subL?.let { it.height + 4f } ?: 0f) + 12f
        val c = pages.c
        c.drawRoundRect(RectF(M, pages.y, PW - M, pages.y + h), 12f, 12f, fill(ACCENT))
        c.drawText(kicker, M + 18f, pages.y + 20f, text(8f, Color.rgb(199, 210, 254), true).apply { letterSpacing = 0.12f })
        c.drawAt(title, M + 18f, pages.y + 28f)
        subL?.let { c.drawAt(it, M + 18f, pages.y + 32f + title.height) }
        pages.y += h + 10f
    }

    private fun questions(pages: Pages, exam: Exam) {
        pages.newPage(false)
        banner(pages, "QUESTION PAPER", exam)
        val c = pages.c

        // info chips
        val total = exam.questions.size
        val chips = mutableListOf("$total questions", "Full marks: $total")
        if (exam.negative > 0) chips.add("Negative: ${Scoring.fmt(exam.negative)} per wrong answer")
        val cp = text(8.5f, ACCENT, true)
        var x = M
        for (chip in chips) {
            val w = cp.measureText(chip) + 18f
            c.drawRoundRect(RectF(x, pages.y, x + w, pages.y + 18f), 9f, 9f, fill(SOFT))
            c.drawText(chip, x + 9f, pages.y + 12.2f, cp)
            x += w + 6f
        }
        pages.y += 27f

        // candidate boxes
        var bx = M
        for ((label, share) in listOf("Name" to 0.56f, "Roll" to 0.22f, "Date" to 0.22f)) {
            val w = (FULL_W - 12f) * share
            c.drawRoundRect(RectF(bx, pages.y, bx + w, pages.y + 28f), 6f, 6f, stroke(LINE))
            c.drawText(label, bx + 8f, pages.y + 11f, text(7.5f, MUTED))
            bx += w + 6f
        }
        pages.y += 40f
        pages.top = pages.y
        pages.divider()

        val indent = 24f
        val body = COL_W - indent
        val qp = text(10f, INK, true)
        val op = text(9.5f)
        val letter = text(7.5f, ACCENT, true).apply { textAlign = Paint.Align.CENTER }
        val numberPaint = text(8.5f, ACCENT, true).apply { textAlign = Paint.Align.CENTER }
        val bubble = 16f

        exam.questions.forEachIndexed { i, q ->
            val qt = layout(q.text, qp, body)
            val opts = q.options.mapIndexedNotNull { k, t -> if (t.isBlank()) null else "ABCD"[k] to t }
            // short options sit side by side, long ones one per line
            val half = body / 2
            val perRow = if (opts.all { '\n' !in it.second && op.measureText(it.second) <= half - bubble - 4f }) 2 else 1
            val cell = body / perRow
            val rows = opts.chunked(perRow).map { row -> row.map { it.first to layout(it.second, op, cell - bubble - 2f) } }
            val heights = rows.map { row -> maxOf(14f, row.maxOf { it.second.height.toFloat() }) + 3f }
            val qh = maxOf(qt.height.toFloat(), 15f)
            val h = qh + 5f + heights.sum() + 11f

            pages.place(h) { canvas, px, py ->
                canvas.drawRoundRect(RectF(px, py - 0.5f, px + 18f, py + 14f), 4f, 4f, fill(SOFT))
                canvas.drawText("${i + 1}", px + 9f, py + 9.8f, numberPaint)
                canvas.drawAt(qt, px + indent, py)
                var oy = py + qh + 5f
                rows.forEachIndexed { r, row ->
                    row.forEachIndexed { k, (l, ol) ->
                        val ox = px + indent + k * cell
                        canvas.drawCircle(ox + 6f, oy + 6.2f, 5.8f, stroke(ACCENT, 0.7f))
                        canvas.drawText(l.toString(), ox + 6f, oy + 8.9f, letter)
                        canvas.drawAt(ol, ox + bubble, oy)
                    }
                    oy += heights[r]
                }
            }
        }
    }

    /** OMR-like key: 5 columns of 20, the right option filled. */
    private fun answerKey(pages: Pages, exam: Exam) {
        pages.newPage(false)
        banner(pages, "ANSWER KEY", exam)
        val c = pages.c
        val n = exam.count.coerceIn(1, 100)
        val set = (0 until n).count { exam.key.getOrElse(it) { '-' } in 'A'..'D' }
        c.drawText("$set of $n answers set", M, pages.y + 9f, text(9f, MUTED))
        pages.y += 22f

        val perCol = (n + 4) / 5
        val colW = FULL_W / 5
        val rowH = 27f
        val num = text(8.5f, MUTED, true).apply { textAlign = Paint.Align.RIGHT }
        val on = text(8f, Color.WHITE, true).apply { textAlign = Paint.Align.CENTER }
        val off = text(7.5f, MUTED).apply { textAlign = Paint.Align.CENTER }
        for (row in 0 until perCol step 2) {
            val ry = pages.y + row * rowH
            c.drawRoundRect(RectF(M, ry, PW - M, ry + rowH), 6f, 6f, fill(Color.rgb(247, 248, 252)))
        }
        for (i in 0 until n) {
            val x = M + (i / perCol) * colW
            val cy = pages.y + (i % perCol) * rowH + rowH / 2
            c.drawText("${i + 1}", x + 20f, cy + 3f, num)
            val answer = exam.key.getOrElse(i) { '-' }
            for ((k, l) in "ABCD".withIndex()) {
                val cx = x + 32f + k * 18.5f
                if (l == answer) {
                    c.drawCircle(cx, cy, 7.5f, fill(ACCENT))
                    c.drawText(l.toString(), cx, cy + 2.9f, on)
                } else {
                    c.drawCircle(cx, cy, 7.2f, stroke(LINE))
                    c.drawText(l.toString(), cx, cy + 2.7f, off)
                }
            }
        }
    }
}
