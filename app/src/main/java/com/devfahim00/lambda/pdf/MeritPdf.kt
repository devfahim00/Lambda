package com.devfahim00.lambda.pdf

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import android.text.TextUtils
import com.devfahim00.lambda.data.MeritRow
import com.devfahim00.lambda.data.Scoring
import java.io.OutputStream

object MeritPdf {
    private val ACCENT = Color.rgb(67, 56, 202)
    private val INK = Color.rgb(17, 24, 39)
    private const val PER_PAGE = 30

    private fun text(size: Float, color: Int = INK, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    fun write(title: String, rows: List<MeritRow>, out: OutputStream) {
        val doc = PdfDocument()
        try {
            val pages = rows.chunked(PER_PAGE).ifEmpty { listOf(emptyList()) }
            pages.forEachIndexed { n, chunk ->
                val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, n + 1).create())
                val c = page.canvas
                val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
                c.drawRoundRect(RectF(34f, 30f, 561f, 88f), 12f, 12f, fill)
                c.drawText("MERIT LIST", 50f, 49f, text(8f, Color.rgb(199, 210, 254), true))
                val tp = text(18f, Color.WHITE, true)
                c.drawText(TextUtils.ellipsize(title, tp, 495f, TextUtils.TruncateAt.END).toString(), 50f, 74f, tp)

                val head = text(8.5f, ACCENT, true)
                val cols = listOf("RANK" to 42f, "NAME" to 82f, "ROLL" to 310f, "CORRECT" to 385f, "WRONG" to 443f, "MARKS" to 498f)
                cols.forEach { (label, x) -> c.drawText(label, x, 110f, head) }
                chunk.forEachIndexed { i, m ->
                    val y = 118f + i * 22f
                    if (i % 2 == 0) c.drawRoundRect(RectF(34f, y, 561f, y + 22f), 5f, 5f, Paint().apply { color = Color.rgb(245, 246, 251) })
                    val p = text(10f)
                    val base = y + 15f
                    c.drawText("${m.rank}", 46f, base, text(10f, INK, true))
                    c.drawText(TextUtils.ellipsize(m.name.ifBlank { "-" }, p, 220f, TextUtils.TruncateAt.END).toString(), 82f, base, p)
                    c.drawText(m.result.roll, 310f, base, p)
                    c.drawText("${m.result.correct}", 385f, base, p)
                    c.drawText("${m.result.wrong}", 443f, base, p)
                    c.drawText("${Scoring.fmt(m.result.marks)}/${m.result.total}", 498f, base, text(10f, ACCENT, true))
                }
                c.drawText("Page ${n + 1} of ${pages.size}", 500f, 820f, text(8f, Color.GRAY))
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }
}
