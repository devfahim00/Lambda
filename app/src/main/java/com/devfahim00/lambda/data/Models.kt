package com.devfahim00.lambda.data

const val MAX_Q = 100

data class Question(val text: String, val options: List<String>)

data class Exam(
    val id: String,
    val title: String,
    val subject: String = "",
    val info: String = "",
    val negative: Double = 0.0,
    /** How many questions this exam has (rows used in the answer key). */
    val count: Int = 20,
    val questions: List<Question> = emptyList(),
    /** Always MAX_Q chars: 'A'..'D' or '-' for not set. */
    val key: String = "-".repeat(MAX_Q),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Custom sheet profile id, empty = built-in OMR-100. */
    val profileId: String = "",
) {
    val keyed: Int get() = key.take(count).count { it in 'A'..'D' }

    fun withKey(index: Int, c: Char): Exam {
        if (index !in 0 until MAX_Q) return this
        val sb = StringBuilder(key.padEnd(MAX_Q, '-'))
        sb.setCharAt(index, c)
        return copy(key = sb.toString())
    }
}

data class ScanResult(
    val id: String,
    val examId: String,
    val roll: String,
    val reg: String,
    val answers: String,
    val key: String,
    val count: Int,
    val correct: Int,
    val wrong: Int,
    val blank: Int,
    val multi: Int,
    val total: Int,
    val marks: Double,
    val wrongList: List<Int>,
    val time: Long,
    val image: String?,
)

data class Score(
    val correct: Int,
    val wrong: Int,
    val blank: Int,
    val multi: Int,
    val total: Int,
    val marks: Double,
    val wrongList: List<Int>,
)

object Scoring {
    /** Only questions that have a key are scored. '*' = more than one bubble, '-' = blank. */
    fun score(answers: String, key: String, count: Int, negative: Double): Score {
        var c = 0; var w = 0; var b = 0; var m = 0; var total = 0
        var marks = 0.0
        val wl = ArrayList<Int>()
        for (i in 0 until minOf(count, MAX_Q)) {
            val k = key.getOrElse(i) { '-' }
            if (k !in 'A'..'D') continue
            total++
            val a = answers.getOrElse(i) { '-' }
            when {
                a == k -> { c++; marks += 1.0 }
                a in 'A'..'D' -> { w++; marks -= negative; wl.add(i + 1) }
                a == '*' -> m++
                else -> b++
            }
        }
        return Score(c, w, b, m, total, marks, wl)
    }

    fun fmt(v: Double): String =
        if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
}
