package com.devfahim00.lambda.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devfahim00.lambda.data.Backup
import com.devfahim00.lambda.data.Codec
import com.devfahim00.lambda.data.Csv
import com.devfahim00.lambda.data.Student
import com.devfahim00.lambda.data.StudentIds
import com.devfahim00.lambda.data.StudentIndex
import com.devfahim00.lambda.data.StudentStore
import com.devfahim00.lambda.data.Exam
import com.devfahim00.lambda.data.Scoring
import com.devfahim00.lambda.data.ScanResult
import com.devfahim00.lambda.data.Store
import com.devfahim00.lambda.scan.ImageLoader
import com.devfahim00.lambda.scan.PyOmr
import com.devfahim00.lambda.scan.CornerMarks
import com.devfahim00.lambda.scan.CustomOmr
import com.devfahim00.lambda.scan.Profile
import com.devfahim00.lambda.scan.ProfileStore
import com.devfahim00.lambda.scan.OmrOutput
import com.devfahim00.lambda.scan.OmrException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

sealed interface ScanState {
    data object Idle : ScanState
    data object Running : ScanState
    class Adjust(val photo: Bitmap, val corners: FloatArray) : ScanState
    data class Failed(val message: String) : ScanState
    data class Done(val result: ScanResult, val image: Bitmap, val info: String) : ScanState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    val exams = mutableStateListOf<Exam>()
    val results = mutableStateListOf<ScanResult>()
    var scanState by mutableStateOf<ScanState>(ScanState.Idle)
        private set

    private val profileStore = ProfileStore(app.filesDir)
    val profiles = mutableStateListOf<Profile>()

    fun saveProfile(p: Profile) { profileStore.save(p); profiles.removeAll { it.id == p.id }; profiles.add(p) }
    fun deleteProfile(id: String) { profileStore.delete(id); profiles.removeAll { it.id == id } }

    private val studentStore = StudentStore(app.filesDir)
    val students = mutableStateListOf<Student>()
    val studentIndex by derivedStateOf { StudentIndex(students.toList()) }

    fun saveStudent(s: Student) {
        studentStore.save(s)
        val i = students.indexOfFirst { it.id == s.id }
        if (i >= 0) students[i] = s else students.add(s)
    }

    fun deleteStudent(id: String) { studentStore.delete(id); students.removeAll { it.id == id } }

    /** Adds or updates (same roll) students from CSV; blank roll / registration are generated. */
    fun importStudents(text: String): String {
        val rows = Csv.parse(text)
        val head = rows.firstOrNull()?.map { it.trim().lowercase() } ?: return "The file is empty"
        if ("name" !in head) return "The first row must have a 'name' column"
        var done = 0
        var skipped = 0
        rows.drop(1).forEach { row ->
            fun v(k: String) = head.indexOf(k).let { if (it < 0) "" else row.getOrElse(it) { "" }.trim() }
            val roll = v("roll")
            val old = students.firstOrNull { roll.isNotEmpty() && it.roll == roll }
            val s = (old ?: Student()).copy(
                name = v("name"),
                roll = roll.ifEmpty { StudentIds.nextRoll(students, results) },
                reg = v("registration").ifEmpty { old?.reg ?: StudentIds.nextReg(students, results) },
                phone = v("phone"), parentPhone = v("parent_phone"), batch = v("batch"), address = v("address"), note = v("note"),
            )
            if (StudentIds.check(s, students) == null) { saveStudent(s); done++ } else skipped++
        }
        return "$done students imported" + if (skipped > 0) ", $skipped rows skipped" else ""
    }

    fun exportBackup(out: OutputStream) = Backup.export(getApplication<Application>().filesDir, out)

    suspend fun restoreBackup(input: InputStream): Int {
        val app = getApplication<Application>()
        val n = withContext(Dispatchers.IO) { Backup.restore(app.filesDir, File(app.cacheDir, "restore"), input) }
        reload()
        return n
    }

    private fun reload() {
        profiles.clear(); profiles.addAll(profileStore.load())
        students.clear(); students.addAll(studentStore.load())
        exams.clear(); exams.addAll(store.loadExams().sortedByDescending { it.updatedAt })
        results.clear(); results.addAll(store.loadResults().sortedByDescending { it.time })
    }

    init {
        // load Python, OpenCV and the reader now, so the first scan does not wait for them
        viewModelScope.launch(Dispatchers.IO) { runCatching { PyOmr.warmUp(app) } }
        reload()
    }

    fun exam(id: String) = exams.firstOrNull { it.id == id }
    fun resultsFor(examId: String) = results.filter { it.examId == examId }
    fun result(id: String) = results.firstOrNull { it.id == id }

    fun upsert(e: Exam) {
        val ne = e.copy(updatedAt = System.currentTimeMillis())
        val i = exams.indexOfFirst { it.id == ne.id }
        if (i >= 0) exams[i] = ne else exams.add(0, ne)
        store.saveExam(ne)
    }

    fun newExam(title: String): Exam {
        val e = Exam(id = UUID.randomUUID().toString(), title = title.ifBlank { "New exam" })
        upsert(e)
        return e
    }

    /** Throws ImportException with a readable message if the JSON is bad. */
    fun importJson(text: String): Exam {
        val e = Codec.parseImport(text)
        upsert(e)
        return e
    }

    fun deleteExam(id: String) {
        results.filter { it.examId == id }.forEach { store.deleteResult(it); results.remove(it) }
        exams.removeAll { it.id == id }
        store.deleteExam(id)
    }

    fun deleteResult(r: ScanResult) {
        store.deleteResult(r)
        results.removeAll { it.id == r.id }
    }

    fun resultImage(r: ScanResult): android.graphics.Bitmap? =
        r.image?.let { runCatching { android.graphics.BitmapFactory.decodeFile(store.imageFile(it).absolutePath) }.getOrNull() }

    // ---------------- scanning ----------------

    fun resetScan() { scanState = ScanState.Idle }

    fun runScan(uri: Uri, exam: Exam) = work {
        val bmp = ImageLoader.load(getApplication(), uri)
        val p = profiles.firstOrNull { it.id == exam.profileId }
        if (p != null && p.script.isNotBlank()) done(exam, PyOmr.read(getApplication(), bmp, p, exam.key.take(exam.count)))
        else if (p != null) ScanState.Adjust(bmp, CustomOmr.detectCorners(bmp, p.aspect))
        else done(exam, PyOmr.readBuiltIn(getApplication(), CornerMarks.flattenOmr(bmp) ?: bmp, exam.key.take(exam.count)))
    }

    fun readCustom(photo: Bitmap, corners: FloatArray, exam: Exam) = work {
        val p = profiles.first { it.id == exam.profileId }
        done(exam, CustomOmr.read(photo, corners, p, exam.key))
    }

    private fun work(block: () -> ScanState) {
        scanState = ScanState.Running
        viewModelScope.launch(Dispatchers.Default) {
            val next: ScanState = try {
                block()
            } catch (e: OmrException) {
                ScanState.Failed(e.message ?: "Scan failed")
            } catch (e: OutOfMemoryError) {
                ScanState.Failed("Not enough memory to process this photo. Try a smaller image.")
            } catch (e: Exception) {
                ScanState.Failed("Scan failed: ${e.message}")
            }
            withContext(Dispatchers.Main) { scanState = next }
        }
    }

    private fun done(exam: Exam, out: OmrOutput): ScanState {
        val sc = Scoring.score(out.answers, exam.key, exam.count, exam.negative)
        val res = ScanResult(
            id = UUID.randomUUID().toString(), examId = exam.id,
            roll = out.roll, reg = out.reg, answers = out.answers, key = exam.key, count = exam.count,
            correct = sc.correct, wrong = sc.wrong, blank = sc.blank, multi = sc.multi, total = sc.total,
            marks = sc.marks, wrongList = sc.wrongList, time = System.currentTimeMillis(), image = null,
        )
        val info = "Sheet: ${out.mode}"
        return ScanState.Done(res, out.debug, info)
    }

    /** Fix roll / registration by hand before saving (e.g. when a digit shows '?'). */
    fun editScanIds(roll: String, reg: String) {
        val s = scanState
        if (s is ScanState.Done) scanState = s.copy(result = s.result.copy(roll = roll, reg = reg))
    }

    fun saveScan(onSaved: () -> Unit) {
        val s = scanState as? ScanState.Done ?: return
        viewModelScope.launch {
            val name = "${s.result.id}.jpg"
            withContext(Dispatchers.IO) {
                FileOutputStream(store.imageFile(name)).use { s.image.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            }
            val r = s.result.copy(image = name)
            store.saveResult(r)
            results.add(0, r)
            scanState = ScanState.Idle
            onSaved()
        }
    }
}
