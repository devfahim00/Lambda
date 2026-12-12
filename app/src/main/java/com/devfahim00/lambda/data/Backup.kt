package com.devfahim00.lambda.data

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Everything the app stores, as one zip file. */
object Backup {
    private const val MARKER = "lambda-backup.json"
    private val DIRS = listOf("exams", "results", "students", "profiles", "scans")
    private val JSON_NAME = Regex("(exams|results|students|profiles)/([A-Za-z0-9_-]{1,80})\\.json")
    private val SCAN_NAME = Regex("scans/[A-Za-z0-9_-]{1,80}\\.jpg")

    fun export(filesDir: File, out: OutputStream) {
        ZipOutputStream(out.buffered()).use { z ->
            z.putNextEntry(ZipEntry(MARKER))
            z.write("""{"version":1}""".toByteArray())
            z.closeEntry()
            for (d in DIRS) File(filesDir, d).listFiles().orEmpty().filter { it.isFile }.forEach { f ->
                z.putNextEntry(ZipEntry("$d/${f.name}"))
                f.inputStream().use { it.copyTo(z) }
                z.closeEntry()
            }
        }
    }

    /**
     * Merges a backup into the app data (same ids are replaced). Everything is unpacked and checked in [tmp]
     * first, so a broken file changes nothing. Returns the number of files restored.
     */
    fun restore(filesDir: File, tmp: File, input: InputStream): Int {
        tmp.deleteRecursively()
        try {
            var marker = false
            var total = 0L
            val names = ArrayList<String>()
            ZipInputStream(input.buffered()).use { z ->
                while (true) {
                    val e = z.nextEntry ?: break
                    if (e.name == MARKER) { marker = true; continue }
                    val json = JSON_NAME.matchEntire(e.name)
                    if (json == null && !SCAN_NAME.matches(e.name)) continue
                    val f = File(tmp, e.name).apply { parentFile?.mkdirs() }
                    f.outputStream().use { o ->
                        val buf = ByteArray(65536)
                        var size = 0L
                        while (true) {
                            val n = z.read(buf)
                            if (n < 0) break
                            size += n; total += n
                            require(size <= 30_000_000 && total <= 2_000_000_000L) { "Backup is too large" }
                            o.write(buf, 0, n)
                        }
                    }
                    if (json != null) {
                        val o = JSONObject(f.readText())
                        val id = json.groupValues[2]
                        require(o.getString("id") == id) { "Damaged backup: ${e.name}" }
                        if (json.groupValues[1] == "results" && !o.isNull("image")) {
                            require(o.getString("image") == "$id.jpg") { "Damaged backup: ${e.name}" }
                        }
                    }
                    names.add(e.name)
                }
            }
            require(marker) { "This is not a Lambda backup file" }
            names.forEach { File(tmp, it).copyTo(File(filesDir, it).apply { parentFile?.mkdirs() }, overwrite = true) }
            return names.size
        } finally {
            tmp.deleteRecursively()
        }
    }
}
