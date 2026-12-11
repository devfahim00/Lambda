package com.devfahim00.lambda.data

import android.content.Context
import org.json.JSONObject
import java.io.File

/** Plain JSON files under filesDir: exams/<id>.json, results/<id>.json, scans/<id>.jpg */
class Store(ctx: Context) {
    private val root = ctx.filesDir
    private val examDir = File(root, "exams").apply { mkdirs() }
    private val resultDir = File(root, "results").apply { mkdirs() }
    private val scanDir = File(root, "scans").apply { mkdirs() }

    fun loadExams(): List<Exam> = examDir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull {
        runCatching { Codec.examFromStored(JSONObject(it.readText())) }.getOrNull()
    }

    fun saveExam(e: Exam) = File(examDir, "${e.id}.json").writeText(Codec.examToJson(e).toString())

    fun deleteExam(id: String) { File(examDir, "$id.json").delete() }

    fun loadResults(): List<ScanResult> = resultDir.listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull {
        runCatching { Codec.resultFromJson(JSONObject(it.readText())) }.getOrNull()
    }

    fun saveResult(r: ScanResult) = File(resultDir, "${r.id}.json").writeText(Codec.resultToJson(r).toString())

    fun deleteResult(r: ScanResult) {
        File(resultDir, "${r.id}.json").delete()
        r.image?.let { File(scanDir, it).delete() }
    }

    fun imageFile(name: String) = File(scanDir, name)
}
