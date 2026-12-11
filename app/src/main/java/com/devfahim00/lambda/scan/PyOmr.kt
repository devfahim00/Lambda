package com.devfahim00.lambda.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONObject
import java.io.File

object PyOmr {
    val TEMPLATE = """
import cv2

def scan(image_path):
    img = cv2.imread(image_path)
    # put your detection code here
    answers = ["A", "B", None, ["A", "C"]]   # None = blank, list = multiple
    return {"answers": answers, "roll": "", "reg": "", "debug": img}
""".trimStart()

    private fun runner(ctx: Context): com.chaquo.python.PyObject {
        synchronized(this) { if (!Python.isStarted()) Python.start(AndroidPlatform(ctx.applicationContext)) }
        return Python.getInstance().getModule("runner")
    }

    fun check(ctx: Context, code: String): String = runner(ctx).callAttr("check", code).toString()

    fun read(ctx: Context, photo: Bitmap, p: Profile, key: String): OmrOutput {
        val input = File(ctx.cacheDir, "py_input.jpg")
        input.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        val debug = File(ctx.cacheDir, "py_debug.jpg").apply { delete() }
        val o = JSONObject(runner(ctx).callAttr("run", p.script, input.absolutePath, debug.absolutePath, key).toString())
        val image = o.getString("debug").takeIf { it.isNotEmpty() }?.let { BitmapFactory.decodeFile(it) } ?: photo
        return OmrOutput(o.getString("answers"), o.getString("roll"), o.getString("reg"), p.name, 0, 0, image)
    }
}
