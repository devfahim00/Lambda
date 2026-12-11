package com.devfahim00.lambda.pdf

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.StyleSpan
import com.devfahim00.lambda.data.Exam
import com.devfahim00.lambda.data.Scoring
import java.io.OutputStream

/** Two-column A4 question paper (+ optional answer key page) using the platform PdfDocument. */
object PdfExporter {
    private const val PW = 595
    private const val PH = 842
    private const val M = 36f
    private const val GAP = 22f
    private const val COL_W = (PW - 2 * M - GAP) / 2

    private fun paint(size: Float, bold: Boolean = false, color: Int = Color.BLACK) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun layout(text: CharSequence, p: TextPaint, width: Int, align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL) =
        StaticLayout.Builder.obtain(text, 0, text.length, p, width)
            .setAlignment(align)
            .setLineSpacing(0f, 1.12f)
            .build()

    private class Writer(val doc: PdfDocument) {
        var pageNo = 0
        var page: PdfDocument.Page? = null
        lateinit var c: Canvas
        var col = 0
        var y = M
        var top = M
        val bottom = PH - 44f

        fun newPage() {
            finish()
            pageNo++
            page = doc.startPage(PdfDocument.PageInfo.Builder(PW, PH, pageNo).create())
            c = page!!.canvas
            col = 0; top = M; y = M
        }

        fun finish() {
            page?.let {
                val p = paint(8f, color = Color.GRAY)
                p.textAlign = Paint.Align.CENTER
                c.drawText("Lambda  -  page $pageNo", PW / 2f, PH - 20f, p)
                doc.finishPage(it)
            }
            page = null
        }

        fun drawColumnDivider() {
            val p = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.6f }
            val x = M + COL_W + GAP / 2
            c.drawLine(x, top, x, bottom, p)
        }

        fun place(height: Float, draw: (Canvas, Float, Float) -> Unit) {
            if (y + height > bottom) {
                if (col == 0) { col = 1; y = top } else { newPage(); drawColumnDivider() }
            }
            val x = M + col * (COL_W + GAP)
            draw(c, x, y)
            y += height
        }
    }

    fun write(exam: Exam, withKey: Boolean, out: OutputStream) {
        val doc = PdfDocument()
        val w = Writer(doc)
        w.newPage()

        // ---- header ----
        val titleL = layout(exam.title, paint(18f, true), (PW - 2 * M).toInt(), Layout.Alignment.ALIGN_CENTER)
        w.c.save(); w.c.translate(M, w.y); titleL.draw(w.c); w.c.restore()
        w.y += titleL.height + 4f
        val sub = listOf(exam.subject, exam.info).filter { it.isNotBlank() }.joinToString("   |   ")
        if (sub.isNotEmpty()) {
            val l = layout(sub, paint(10f, color = Color.DKGRAY), (PW - 2 * M).toInt(), Layout.Alignment.ALIGN_CENTER)
            w.c.save(); w.c.translate(M, w.y); l.draw(w.c); w.c.restore()
            w.y += l.height + 4f
        }
        val meta = buildString {
            append("Total questions: ${exam.questions.size}")
            if (exam.negative > 0) append("   |   Negative marking: ${Scoring.fmt(exam.negative)} per wrong answer")
        }
        val ml = layout(meta, paint(9f, color = Color.DKGRAY), (PW - 2 * M).toInt(), Layout.Alignment.ALIGN_CENTER)
        w.c.save(); w.c.translate(M, w.y); ml.draw(w.c); w.c.restore()
        w.y += ml.height + 8f
        val line = Paint().apply { color = Color.BLACK; strokeWidth = 1f }
        w.c.drawText("Name: ______________________________     Roll: ______________     Date: ______________", M, w.y + 8f, paint(9.5f))
        w.y += 18f
        w.c.drawLine(M, w.y, PW - M, w.y, line)
        w.y += 10f
        w.top = w.y
        w.drawColumnDivider()

        // ---- questions ----
        val qp = paint(10f)
        val op = paint(9.5f)
        val indent = 16f
        exam.questions.forEachIndexed { i, q ->
            val qt = SpannableStringBuilder("${i + 1}. ${q.text}")
            val numLen = "${i + 1}.".length
            qt.setSpan(StyleSpan(Typeface.BOLD), 0, numLen, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val ql = layout(qt, qp, COL_W.toInt())
            val opts = q.options.mapIndexedNotNull { k, t ->
                if (t.isBlank()) null else layout("${"ABCD"[k]}.  $t", op, (COL_W - indent).toInt())
            }
            val h = ql.height + 2f + opts.sumOf { it.height + 1 } + 9f
            w.place(h) { c, x, y ->
                c.save(); c.translate(x, y); ql.draw(c); c.restore()
                var yy = y + ql.height + 2f
                for (o in opts) {
                    c.save(); c.translate(x + indent, yy); o.draw(c); c.restore()
                    yy += o.height + 1
                }
            }
        }

        // ---- answer key page ----
        if (withKey) {
            w.newPage()
            val tl = layout("Answer Key - ${exam.title}", paint(15f, true), (PW - 2 * M).toInt())
            w.c.save(); w.c.translate(M, w.y); tl.draw(w.c); w.c.restore()
            w.y += tl.height + 14f
            val n = exam.count
            val perRow = 5
            val cellW = (PW - 2 * M) / perRow
            val kp = paint(11f)
            val kb = paint(11f, true)
            var row = 0
            var i = 0
            while (i < n) {
                var yy = w.y + row * 20f
                if (yy > w.bottom) { w.newPage(); w.y = M; row = 0; yy = w.y }
                for (c in 0 until perRow) {
                    val idx = i + c
                    if (idx >= n) break
                    val a = exam.key.getOrElse(idx) { '-' }
                    val x = M + c * cellW
                    w.c.drawText("${idx + 1}.", x, yy + 12f, kp)
                    w.c.drawText(if (a in 'A'..'D') a.toString() else "-", x + 30f, yy + 12f, kb)
                }
                i += perRow
                row++
            }
        }
        w.finish()
        doc.writeTo(out)
        doc.close()
    }
}
