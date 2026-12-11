package com.devfahim00.lambda.data

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

class ImportException(message: String) : Exception(message)

object Codec {

    val SAMPLE_JSON = """{
  "title": "Physics Model Test",
  "subject": "Physics",
  "info": "Time: 30 min | Full marks: 20",
  "negative": 0.25,
  "questions": [
    {
      "q": "What is the SI unit of force?",
      "options": ["Joule", "Newton", "Watt", "Pascal"],
      "answer": "B"
    },
    {
      "q": "Speed of light in vacuum is about?",
      "options": ["3x10^6 m/s", "3x10^7 m/s", "3x10^8 m/s", "3x10^9 m/s"],
      "answer": 3
    }
  ]
}"""

    // ---------- storage format (same shape as the import format) ----------

    fun examToJson(e: Exam): JSONObject {
        val qs = JSONArray()
        e.questions.forEachIndexed { i, q ->
            qs.put(JSONObject().apply {
                put("q", q.text)
                put("options", JSONArray(q.options))
                val a = e.key.getOrElse(i) { '-' }
                if (a in 'A'..'D') put("answer", a.toString())
            })
        }
        return JSONObject().apply {
            put("id", e.id)
            put("profileId", e.profileId)
            put("title", e.title)
            put("subject", e.subject)
            put("info", e.info)
            put("negative", e.negative)
            put("count", e.count)
            put("key", e.key)
            put("updatedAt", e.updatedAt)
            put("questions", qs)
        }
    }

    fun examFromStored(o: JSONObject): Exam {
        val qs = o.optJSONArray("questions") ?: JSONArray()
        val list = (0 until qs.length()).map { i ->
            val q = qs.getJSONObject(i)
            val opts = q.optJSONArray("options") ?: JSONArray()
            Question(q.optString("q"), (0 until 4).map { opts.optString(it, "") })
        }
        return Exam(
            id = o.getString("id"),
            profileId = o.optString("profileId"),
            title = o.optString("title", "Untitled"),
            subject = o.optString("subject"),
            info = o.optString("info"),
            negative = o.optDouble("negative", 0.0),
            count = o.optInt("count", list.size.coerceAtLeast(1)).coerceIn(1, MAX_Q),
            questions = list,
            key = o.optString("key", "").padEnd(MAX_Q, '-').take(MAX_Q),
            updatedAt = o.optLong("updatedAt", System.currentTimeMillis()),
        )
    }

    /** Export as a clean, re-importable JSON (no internal ids). */
    fun examToExportJson(e: Exam): String {
        val o = examToJson(e)
        o.remove("id"); o.remove("profileId"); o.remove("updatedAt"); o.remove("count")
        if (e.questions.isNotEmpty()) o.remove("key")
        else o.put("key", e.key.take(e.count))
        return o.toString(2)
    }

    fun resultToJson(r: ScanResult) = JSONObject().apply {
        put("id", r.id); put("examId", r.examId); put("roll", r.roll); put("reg", r.reg)
        put("answers", r.answers); put("key", r.key); put("count", r.count)
        put("correct", r.correct); put("wrong", r.wrong); put("blank", r.blank); put("multi", r.multi)
        put("total", r.total); put("marks", r.marks); put("time", r.time)
        put("wrongList", JSONArray(r.wrongList))
        put("image", r.image ?: JSONObject.NULL)
    }

    fun resultFromJson(o: JSONObject): ScanResult {
        val wl = o.optJSONArray("wrongList") ?: JSONArray()
        return ScanResult(
            id = o.getString("id"), examId = o.getString("examId"),
            roll = o.optString("roll"), reg = o.optString("reg"),
            answers = o.optString("answers"), key = o.optString("key"), count = o.optInt("count", 100),
            correct = o.optInt("correct"), wrong = o.optInt("wrong"), blank = o.optInt("blank"),
            multi = o.optInt("multi"), total = o.optInt("total"), marks = o.optDouble("marks", 0.0),
            wrongList = (0 until wl.length()).map { wl.getInt(it) },
            time = o.optLong("time"),
            image = if (o.isNull("image")) null else o.optString("image"),
        )
    }

    // ---------- import ----------

    /**
     * Flexible import. Accepts {"title":..,"questions":[...]} or a bare array of questions.
     * A question: "q"|"question"|"text", "options"|"choices" (array, or {A:..}) or a/b/c/d keys,
     * and the key as "answer"|"key"|"correct"|"ans" = "B" or 1..4 (1 = A).
     */
    fun parseImport(raw: String): Exam {
        val text = raw.trim().removePrefix("\uFEFF")
        if (text.isEmpty()) throw ImportException("JSON is empty")
        val root = try { JSONTokener(text).nextValue() } catch (e: Exception) {
            throw ImportException("Invalid JSON: ${e.message}")
        }
        val obj = when (root) {
            is JSONArray -> JSONObject().put("questions", root)
            is JSONObject -> root
            else -> throw ImportException("Invalid JSON")
        }
        val qs = obj.optJSONArray("questions") ?: obj.optJSONArray("mcq") ?: obj.optJSONArray("items") ?: JSONArray()
        val topKey = obj.opt("key") ?: obj.opt("answers") ?: obj.opt("answerKey")
        if (qs.length() == 0 && topKey == null) throw ImportException("No \"questions\" array found")

        val questions = ArrayList<Question>()
        val key = CharArray(MAX_Q) { '-' }
        for (i in 0 until minOf(qs.length(), MAX_Q)) {
            val q = qs.optJSONObject(i) ?: continue
            val idx = questions.size
            val opts = readOptions(q)
            questions.add(Question(firstString(q, "q", "question", "text", "title"), opts))
            key[idx] = readAnswer(q, opts)
        }
        var count = questions.size
        if (topKey != null) {
            val parsed = when (topKey) {
                is JSONArray -> (0 until topKey.length()).map { letterOf(topKey.opt(it)?.toString().orEmpty()) }
                else -> KeyParser.parse(topKey.toString()).take(MAX_Q).toList()
            }
            parsed.forEachIndexed { i, c -> if (i < MAX_Q && (key[i] == '-' || i >= questions.size)) key[i] = c }
            if (questions.isEmpty()) count = parsed.size.coerceAtMost(MAX_Q)
        }
        return Exam(
            id = java.util.UUID.randomUUID().toString(),
            title = firstString(obj, "title", "name").ifBlank { "Imported exam" },
            subject = firstString(obj, "subject"),
            info = firstString(obj, "info", "description", "instructions"),
            negative = listOf("negative", "negativeMarking", "neg").firstNotNullOfOrNull { n ->
                obj.optDouble(n, Double.NaN).takeIf { !it.isNaN() }
            } ?: 0.0,
            count = count.coerceIn(1, MAX_Q),
            questions = questions,
            key = String(key),
        )
    }

    private fun firstString(o: JSONObject, vararg names: String): String {
        for (n in names) if (o.has(n) && !o.isNull(n)) return o.get(n).toString().trim()
        return ""
    }

    private fun readOptions(q: JSONObject): List<String> {
        val out = MutableList(4) { "" }
        val arr = q.optJSONArray("options") ?: q.optJSONArray("choices")
        val objOpts = q.optJSONObject("options") ?: q.optJSONObject("choices")
        when {
            arr != null -> for (i in 0 until minOf(4, arr.length())) {
                val v = arr.opt(i)
                out[i] = if (v is JSONObject) firstString(v, "text", "label", "value") else v?.toString().orEmpty()
            }
            else -> {
                val src = objOpts ?: q
                for ((i, l) in "ABCD".withIndex()) {
                    out[i] = listOf(l.toString(), l.lowercase(), "option_${l.lowercase()}", "option${l}", "opt${i + 1}", "option${i + 1}")
                        .firstOrNull { src.has(it) && !src.isNull(it) }?.let { src.get(it).toString() }.orEmpty()
                }
            }
        }
        return out.map { it.trim() }
    }

    private fun letterOf(s: String): Char {
        val t = s.trim()
        if (t.length == 1 && t[0].uppercaseChar() in 'A'..'D') return t[0].uppercaseChar()
        t.toIntOrNull()?.let { if (it in 1..4) return 'A' + (it - 1) }
        return '-'
    }

    private fun readAnswer(q: JSONObject, opts: List<String>): Char {
        for (n in listOf("answer", "key", "correct", "ans", "correct_answer", "correctAnswer")) {
            if (!q.has(n) || q.isNull(n)) continue
            val s = q.get(n).toString().trim()
            val l = letterOf(s)
            if (l != '-') return l
            val byText = opts.indexOfFirst { it.isNotEmpty() && it.equals(s, ignoreCase = true) }
            if (byText >= 0) return 'A' + byText
        }
        return '-'
    }
}

object KeyParser {
    /** "ABCD..." / "A,B,C" / "1-A 2-C 3.B" -> string of A..D or '-'. */
    fun parse(text: String): String {
        val t = text.trim()
        val pairs = Regex("(\\d{1,3})\\s*[-.:)=]*\\s*([A-Da-d])").findAll(t).toList()
        if (pairs.isNotEmpty() && t.any { it.isDigit() }) {
            val arr = CharArray(MAX_Q) { '-' }
            var max = 0
            for (m in pairs) {
                val n = m.groupValues[1].toInt()
                if (n in 1..MAX_Q) { arr[n - 1] = m.groupValues[2].uppercase()[0]; max = maxOf(max, n) }
            }
            return String(arr).take(max)
        }
        return t.filter { it.uppercaseChar() in 'A'..'D' || it == '-' }.uppercase().take(MAX_Q)
    }
}
