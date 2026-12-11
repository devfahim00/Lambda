package com.devfahim00.lambda.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.devfahim00.lambda.data.Codec
import com.devfahim00.lambda.data.Exam
import com.devfahim00.lambda.data.Scoring
import com.devfahim00.lambda.data.ScanResult
import com.devfahim00.lambda.data.Store
import com.devfahim00.lambda.scan.ImageLoader
import com.devfahim00.lambda.scan.Omr
import com.devfahim00.lambda.scan.PyOmr
import com.devfahim00.lambda.scan.CustomOmr
import com.devfahim00.lambda.scan.Profile
import com.devfahim00.lambda.scan.ProfileStore
import com.devfahim00.lambda.scan.OmrOutput
import com.devfahim00.lambda.scan.OmrException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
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

    init {
        profiles.addAll(profileStore.load())
        exams.addAll(store.loadExams().sortedByDescending { it.updatedAt })
        results.addAll(store.loadResults().sortedByDescending { it.time })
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
        if (p != null && p.script.isNotBlank()) done(exam, PyOmr.read(getApplication(), bmp, p, exam.key.take(exam.count)), false)
        else if (p != null) ScanState.Adjust(bmp, CustomOmr.detectCorners(bmp))
        else done(exam, try { Omr.scan(bmp, exam.key) } finally { bmp.recycle() }, true)
    }

    fun readCustom(photo: Bitmap, corners: FloatArray, exam: Exam) = work {
        val p = profiles.first { it.id == exam.profileId }
        done(exam, CustomOmr.read(photo, corners, p, exam.key), false)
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

    private fun done(exam: Exam, out: OmrOutput, builtIn: Boolean): ScanState {
        val sc = Scoring.score(out.answers, exam.key, exam.count, exam.negative)
        val res = ScanResult(
            id = UUID.randomUUID().toString(), examId = exam.id,
            roll = out.roll, reg = out.reg, answers = out.answers, key = exam.key, count = exam.count,
            correct = sc.correct, wrong = sc.wrong, blank = sc.blank, multi = sc.multi, total = sc.total,
            marks = sc.marks, wrongList = sc.wrongList, time = System.currentTimeMillis(), image = null,
        )
        val info = if (builtIn) "${out.mode} mode, ${out.sideMarks}/40 side marks, rotated ${out.rotation} deg" else "Profile: ${out.mode}"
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
