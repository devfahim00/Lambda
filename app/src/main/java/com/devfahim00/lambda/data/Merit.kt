package com.devfahim00.lambda.data

data class MeritRow(val rank: Int, val name: String, val result: ScanResult)

object Merit {
    /** One row per student (latest scan wins), ranked by marks, then fewer wrong answers. Ties share a rank. */
    fun rank(results: List<ScanResult>, index: StudentIndex): List<MeritRow> {
        val latest = results.filter { it.total > 0 }.sortedByDescending { it.time }.distinctBy { r ->
            index.find(r.roll, r.reg)?.id
                ?: r.roll.takeIf { s -> s.isNotEmpty() && s.all { it.isDigit() } }
                ?: r.id
        }
        val sorted = latest.sortedWith(compareByDescending<ScanResult> { it.marks }.thenBy { it.wrong }.thenBy { it.roll })
        var rank = 0
        return sorted.mapIndexed { i, r ->
            val p = sorted.getOrNull(i - 1)
            if (p == null || p.marks != r.marks || p.wrong != r.wrong) rank = i + 1
            MeritRow(rank, index.find(r.roll, r.reg)?.name.orEmpty(), r)
        }
    }

    fun csv(rows: List<MeritRow>): String = buildString {
        append("rank,name,roll,registration,marks,total,correct,wrong,blank\n")
        rows.forEach { m ->
            val r = m.result
            append("${m.rank},${Csv.cell(m.name)},${r.roll},${r.reg},${Scoring.fmt(r.marks)},${r.total},${r.correct},${r.wrong},${r.blank}\n")
        }
    }
}
