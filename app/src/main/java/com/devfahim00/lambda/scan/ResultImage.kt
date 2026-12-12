package com.devfahim00.lambda.scan

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import com.devfahim00.lambda.data.ScanResult
import com.devfahim00.lambda.data.Scoring
import kotlin.math.max
import kotlin.math.roundToInt

/** The processed sheet with the obtained marks written above it, and saving it to the device. */
object ResultImage {
    fun stamp(sheet: Bitmap, r: ScanResult, title: String, name: String? = null): Bitmap {
        val w = max(sheet.width, 1000)
        val u = w / 1000f
        val head = (170 * u).roundToInt()
        val sheetH = (sheet.height * (w.toFloat() / sheet.width)).roundToInt()
        val out = Bitmap.createBitmap(w, head + sheetH, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(Color.WHITE)
        c.drawBitmap(sheet, null, RectF(0f, head.toFloat(), w.toFloat(), out.height.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))

        fun paint(size: Float, color: Int, bold: Boolean = false) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size * u
            this.color = color
            typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
        val accent = Color.rgb(67, 56, 202)
        val ink = Color.rgb(17, 24, 39)
        val box = RectF(690 * u, 18 * u, 976 * u, 152 * u)
        c.drawRoundRect(box, 20 * u, 20 * u, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent })

        val tp = paint(34f, ink, true)
        c.drawText(TextUtils.ellipsize(title, tp, 640 * u, TextUtils.TruncateAt.END).toString(), 28 * u, 52 * u, tp)
        val ids = (name?.let { "$it    " } ?: "") + "Roll: ${r.roll.ifBlank { "-" }}    Reg: ${r.reg.ifBlank { "-" }}"
        val ip = paint(26f, ink)
        c.drawText(TextUtils.ellipsize(ids, ip, 640 * u, TextUtils.TruncateAt.END).toString(), 28 * u, 98 * u, ip)
        val stats = if (r.total > 0) {
            "Correct ${r.correct}    Wrong ${r.wrong}    Blank ${r.blank}" + if (r.multi > 0) "    Multiple ${r.multi}" else ""
        } else "No answer key set"
        c.drawText(stats, 28 * u, 140 * u, paint(23f, Color.DKGRAY))

        val label = paint(21f, Color.WHITE).apply { textAlign = Paint.Align.CENTER }
        val big = paint(58f, Color.WHITE, true).apply { textAlign = Paint.Align.CENTER }
        val score = if (r.total > 0) "${Scoring.fmt(r.marks)} / ${r.total}" else "-"
        while (big.measureText(score) > box.width() - 24 * u) big.textSize *= 0.92f
        c.drawText("OBTAINED MARKS", box.centerX(), 55 * u, label)
        c.drawText(score, box.centerX(), 122 * u, big)
        return out
    }

    fun fileName(r: ScanResult): String {
        val roll = r.roll.filter { it.isDigit() }.ifEmpty { "sheet" }
        return "Lambda_${roll}_${r.id.take(6)}.jpg"
    }

    fun write(ctx: Context, bmp: Bitmap, uri: Uri) {
        val stream = ctx.contentResolver.openOutputStream(uri) ?: error("Could not open the file")
        stream.use { if (!bmp.compress(Bitmap.CompressFormat.JPEG, 92, it)) error("Could not write the image") }
    }

    /** Android 10+: saves into Pictures/Lambda without any permission. */
    fun saveToGallery(ctx: Context, bmp: Bitmap, name: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) error("Needs Android 10")
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Lambda")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create the image")
        try {
            write(ctx, bmp, uri)
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            ctx.contentResolver.delete(uri, null, null)
            throw e
        }
    }
}
