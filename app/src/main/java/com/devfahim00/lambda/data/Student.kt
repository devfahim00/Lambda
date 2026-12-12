package com.devfahim00.lambda.data

import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.UUID

const val ROLL_DIGITS = 7
const val REG_DIGITS = 6

data class Student(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val roll: String = "",
    val reg: String = "",
    val phone: String = "",
    val parentPhone: String = "",
    val batch: String = "",
    val address: String = "",
    val note: String = "",
)

private fun norm(s: String): String = if (s.isNotEmpty() && s.all { it.isDigit() }) s.trimStart('0') else ""

/** Finds the student of a scanned sheet: by roll first, then by registration. */
class StudentIndex(students: List<Student>) {
    private val byRoll = students.filter { norm(it.roll).isNotEmpty() }.associateBy { norm(it.roll) }
    private val byReg = students.filter { norm(it.reg).isNotEmpty() }.associateBy { norm(it.reg) }
    fun find(roll: String, reg: String): Student? = byRoll[norm(roll)] ?: byReg[norm(reg)]
}

object StudentIds {
    /** Next free number after the highest one of the series (also looks at old results, so ids are not reused). */
    private fun next(first: Long, last: Long, used: List<String>): String =
        ((used.mapNotNull { it.toLongOrNull() }.filter { it in first..last }.maxOrNull() ?: (first - 1)) + 1).toString()

    fun nextRoll(students: List<Student>, results: List<ScanResult>): String {
        val yy = Calendar.getInstance().get(Calendar.YEAR) % 100
        return next(yy * 100000L + 1, yy * 100000L + 99999, students.map { it.roll } + results.map { it.roll })
    }

    fun nextReg(students: List<Student>, results: List<ScanResult>): String =
        next(100001, 999999, students.map { it.reg } + results.map { it.reg })

    /** Error message, or null if the student can be saved. */
    fun check(s: Student, others: List<Student>): String? = when {
        s.name.isBlank() -> "Name is required"
        norm(s.roll).isEmpty() || s.roll.length > ROLL_DIGITS -> "Roll must be 1-$ROLL_DIGITS digits"
        norm(s.reg).isEmpty() || s.reg.length > REG_DIGITS -> "Registration must be 1-$REG_DIGITS digits"
        others.any { it.id != s.id && norm(it.roll) == norm(s.roll) } -> "Another student has this roll"
        others.any { it.id != s.id && norm(it.reg) == norm(s.reg) } -> "Another student has this registration"
        else -> null
    }
}

class StudentStore(filesDir: File) {
    private val dir = File(filesDir, "students").apply { mkdirs() }

    fun load(): List<Student> = dir.listFiles().orEmpty().mapNotNull { f ->
        runCatching {
            val o = JSONObject(f.readText())
            Student(
                o.getString("id"), o.optString("name"), o.optString("roll"), o.optString("reg"), o.optString("phone"),
                o.optString("parentPhone"), o.optString("batch"), o.optString("address"), o.optString("note"),
            )
        }.getOrNull()
    }.sortedBy { it.roll }

    fun save(s: Student) {
        File(dir, "${s.id}.json").writeText(
            JSONObject().put("id", s.id).put("name", s.name).put("roll", s.roll).put("reg", s.reg).put("phone", s.phone)
                .put("parentPhone", s.parentPhone).put("batch", s.batch).put("address", s.address).put("note", s.note).toString(),
        )
    }

    fun delete(id: String) { File(dir, "$id.json").delete() }
}

object Csv {
    fun cell(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"${s.replace("\"", "\"\"")}\"" else s

    fun parse(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        val t = text.removePrefix("\uFEFF")
        while (i < t.length) {
            val c = t[i]
            if (quoted) {
                if (c != '"') cur.append(c)
                else if (t.getOrNull(i + 1) == '"') { cur.append('"'); i++ }
                else quoted = false
            } else when (c) {
                '"' -> quoted = true
                ',' -> { row.add(cur.toString()); cur.clear() }
                '\r' -> {}
                '\n' -> { row.add(cur.toString()); cur.clear(); rows.add(row); row = ArrayList() }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row.add(cur.toString()); rows.add(row) }
        return rows.filter { r -> r.any { it.isNotBlank() } }
    }

    fun students(list: List<Student>): String = buildString {
        append("name,roll,registration,phone,parent_phone,batch,address,note\n")
        list.forEach { s ->
            append(listOf(s.name, s.roll, s.reg, s.phone, s.parentPhone, s.batch, s.address, s.note).joinToString(",") { cell(it) })
            append('\n')
        }
    }
}
