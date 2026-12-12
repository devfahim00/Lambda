@file:OptIn(ExperimentalMaterial3Api::class)

package com.devfahim00.lambda.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.devfahim00.lambda.R
import com.devfahim00.lambda.data.Codec
import com.devfahim00.lambda.data.Exam
import com.devfahim00.lambda.data.KeyParser
import com.devfahim00.lambda.data.MAX_Q
import com.devfahim00.lambda.data.Question
import com.devfahim00.lambda.data.Scoring
import com.devfahim00.lambda.pdf.PdfExporter
import com.devfahim00.lambda.pdf.PdfMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
fun ExamScreen(
    vm: AppViewModel,
    id: String,
    onBack: () -> Unit,
    onScan: (String) -> Unit,
    onOpenResult: (String) -> Unit,
    onMerit: (String) -> Unit,
) {
    val exam = vm.exam(id)
    if (exam == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableIntStateOf(0) }
    var menu by remember { mutableStateOf(false) }
    var showEdit by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showPdf by remember { mutableStateOf(false) }
    var pdfMode by remember { mutableStateOf(PdfMode.BOTH) }

    fun writePdf(file: File) {
        file.outputStream().use { PdfExporter.write(exam, pdfMode, it) }
    }

    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { PdfExporter.write(exam, pdfMode, it) } }
            }
            toast(ctx, if (r.isSuccess) "PDF saved" else "Could not save PDF: ${r.exceptionOrNull()?.message}")
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(exam.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = {
                        when {
                            exam.questions.isNotEmpty() -> showPdf = true
                            exam.keyed > 0 -> { pdfMode = PdfMode.KEY; showPdf = true }
                            else -> toast(ctx, "Add questions or an answer key first")
                        }
                    }) { Ic(R.drawable.ic_doc) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Edit details") }, onClick = { menu = false; showEdit = true })
                            DropdownMenuItem(text = { Text("Share as JSON") }, onClick = {
                                menu = false
                                val f = File(ctx.cacheDir, "${safeName(exam.title)}.json")
                                f.writeText(Codec.examToExportJson(exam))
                                shareFile(ctx, f, "application/json")
                            })
                            DropdownMenuItem(text = { Text("Delete exam") }, onClick = { menu = false; showDelete = true })
                        }
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { onScan(exam.id) },
                icon = { Ic(R.drawable.ic_camera) },
                text = { Text("Scan OMR") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.background) {
                Tab(tab == 0, { tab = 0 }, text = { Text("Questions") })
                Tab(tab == 1, { tab = 1 }, text = { Text("Answer key") })
                Tab(tab == 2, { tab = 2 }, text = { Text("Results") })
            }
            when (tab) {
                0 -> QuestionsTab(exam, vm)
                1 -> KeyTab(exam, vm)
                else -> ResultsTab(exam, vm, onOpenResult) { onMerit(exam.id) }
            }
        }
    }

    if (showEdit) EditDetailsDialog(exam, { showEdit = false }) { vm.upsert(it); showEdit = false }

    if (showDelete) {
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Delete exam?") },
            text = { Text("This also deletes its ${vm.resultsFor(exam.id).size} saved scan results.") },
            confirmButton = { TextButton(onClick = { showDelete = false; vm.deleteExam(exam.id) }) { Text("Delete", color = Bad) } },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } },
        )
    }

    if (showPdf) {
        AlertDialog(
            onDismissRequest = { showPdf = false },
            title = { Text("Export PDF") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (m in PdfMode.values()) {
                        val enabled = m == PdfMode.KEY || exam.questions.isNotEmpty()
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = enabled) { pdfMode = m },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = pdfMode == m, onClick = { pdfMode = m }, enabled = enabled)
                            Text(m.label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline)
                        }
                    }
                    FilledTonalButton(
                        onClick = { showPdf = false; savePdf.launch("${safeName(exam.title)}_${pdfMode.suffix}.pdf") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save to device") }
                    OutlinedButton(
                        onClick = {
                            showPdf = false
                            scope.launch {
                                val f = File(ctx.cacheDir, "${safeName(exam.title)}_${pdfMode.suffix}.pdf")
                                val r = withContext(Dispatchers.IO) { runCatching { writePdf(f) } }
                                if (r.isSuccess) shareFile(ctx, f, "application/pdf") else toast(ctx, "PDF failed: ${r.exceptionOrNull()?.message}")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Share") }
                }
            },
            confirmButton = { TextButton(onClick = { showPdf = false }) { Text("Close") } },
        )
    }
}

// ------------------------------------------------------------------ Questions

@Composable
private fun QuestionsTab(exam: Exam, vm: AppViewModel) {
    var editing by remember { mutableStateOf<Int?>(null) }   // -1 = new
    LazyColumn(
        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = { editing = -1 },
                    enabled = exam.questions.size < MAX_Q,
                    modifier = Modifier.weight(1f),
                ) { Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Add question") }
            }
        }
        if (exam.questions.isEmpty()) {
            item {
                EmptyState(
                    R.drawable.ic_doc, "No questions",
                    "Add questions here, or import a JSON paper from the home screen. You can also just fill the Answer key tab and scan sheets without a paper.",
                )
            }
        }
        itemsIndexed(exam.questions) { i, q ->
            val ans = exam.key.getOrElse(i) { '-' }
            Card(
                onClick = { editing = i },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.medium,
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.Top) {
                        Text("${i + 1}.", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.width(32.dp))
                        Text(q.text.ifBlank { "(empty question)" }, fontWeight = FontWeight.Medium)
                    }
                    q.options.forEachIndexed { k, t ->
                        if (t.isNotBlank()) {
                            val right = ans == "ABCD"[k]
                            Row(Modifier.padding(start = 32.dp)) {
                                Text(
                                    "${"ABCD"[k]}.  $t",
                                    color = if (right) Good else MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = if (right) FontWeight.SemiBold else FontWeight.Normal,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    if (ans !in 'A'..'D') Pill("No answer set", Warn, Modifier.padding(start = 32.dp))
                }
            }
        }
    }

    editing?.let { idx ->
        val isNew = idx < 0
        QuestionDialog(
            number = if (isNew) exam.questions.size + 1 else idx + 1,
            initial = if (isNew) null else exam.questions[idx],
            initialAns = if (isNew) '-' else exam.key.getOrElse(idx) { '-' },
            onDismiss = { editing = null },
            onSave = { q, a ->
                if (isNew) {
                    val n = exam.questions.size
                    vm.upsert(exam.copy(questions = exam.questions + q, count = maxOf(exam.count, n + 1).coerceAtMost(MAX_Q)).withKey(n, a))
                } else {
                    vm.upsert(exam.copy(questions = exam.questions.toMutableList().also { it[idx] = q }).withKey(idx, a))
                }
                editing = null
            },
            onDelete = if (isNew) null else {
                {
                    val qs = exam.questions.toMutableList().also { it.removeAt(idx) }
                    val k = exam.key.removeRange(idx, idx + 1) + "-"
                    vm.upsert(exam.copy(questions = qs, key = k, count = qs.size.coerceAtLeast(1)))
                    editing = null
                }
            },
        )
    }
}

@Composable
private fun QuestionDialog(
    number: Int,
    initial: Question?,
    initialAns: Char,
    onDismiss: () -> Unit,
    onSave: (Question, Char) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var text by remember { mutableStateOf(initial?.text ?: "") }
    val opts = remember { mutableStateListOf("", "", "", "").also { l -> initial?.options?.forEachIndexed { i, s -> if (i < 4) l[i] = s } } }
    var ans by remember { mutableStateOf(initialAns) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Question $number") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text("Question") }, minLines = 2, modifier = Modifier.fillMaxWidth())
                Text("Tap a letter to mark the correct option", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                for (k in 0 until 4) {
                    val l = "ABCD"[k]
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            Modifier.size(38.dp).clip(CircleShape)
                                .background(if (ans == l) Good else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { ans = if (ans == l) '-' else l },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                l.toString(), fontWeight = FontWeight.Bold,
                                color = if (ans == l) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        OutlinedTextField(opts[k], { opts[k] = it }, singleLine = true, modifier = Modifier.weight(1f), placeholder = { Text("Option $l") })
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(Question(text.trim(), opts.map { it.trim() }), ans) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = Bad) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

// ------------------------------------------------------------------ Key

@Composable
private fun KeyTab(exam: Exam, vm: AppViewModel) {
    var showPaste by remember { mutableStateOf(false) }
    val minCount = exam.questions.size.coerceAtLeast(1)
    LazyColumn(
        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Ic(R.drawable.ic_key, MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Answer key", fontWeight = FontWeight.Bold)
                            Text("${exam.keyed} of ${exam.count} set", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Pill(
                            if (exam.keyed == exam.count) "Complete" else "Incomplete",
                            if (exam.keyed == exam.count) Good else Warn,
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Questions", Modifier.weight(1f))
                        OutlinedButton(
                            onClick = { vm.upsert(exam.copy(count = exam.count - 1)) },
                            enabled = exam.count > minCount,
                        ) { Text("-") }
                        Text("${exam.count}", Modifier.padding(horizontal = 14.dp), fontWeight = FontWeight.Bold)
                        OutlinedButton(
                            onClick = { vm.upsert(exam.copy(count = exam.count + 1)) },
                            enabled = exam.count < MAX_Q && exam.questions.isEmpty(),
                        ) { Text("+") }
                    }
                    if (exam.questions.isNotEmpty()) {
                        Text(
                            "Question count follows the questions list.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { showPaste = true }) { Text("Paste key") }
                        OutlinedButton(onClick = { vm.upsert(exam.copy(key = "-".repeat(MAX_Q))) }) { Text("Clear all") }
                    }
                }
            }
        }
        items((0 until exam.count).toList()) { i ->
            val a = exam.key.getOrElse(i) { '-' }
            Row(
                Modifier.fillMaxWidth().padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${i + 1}", Modifier.width(40.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (c in "ABCD") {
                        val sel = a == c
                        Box(
                            Modifier.size(46.dp).clip(CircleShape)
                                .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { vm.upsert(exam.withKey(i, if (sel) '-' else c)) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                c.toString(), fontWeight = FontWeight.Bold,
                                color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPaste) {
        var t by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPaste = false },
            title = { Text("Paste answer key") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Examples: ABCDDCBA...  or  1-A 2-C 3-B", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(t, { t = it }, minLines = 4, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val parsed = KeyParser.parse(t)
                    if (parsed.isNotEmpty()) {
                        val n = if (exam.questions.isEmpty()) parsed.length.coerceIn(1, MAX_Q) else exam.count
                        vm.upsert(exam.copy(key = parsed.padEnd(MAX_Q, '-').take(MAX_Q), count = n))
                    }
                    showPaste = false
                }) { Text("Apply") }
            },
            dismissButton = { TextButton(onClick = { showPaste = false }) { Text("Cancel") } },
        )
    }
}

// ------------------------------------------------------------------ Results

@Composable
private fun ResultsTab(exam: Exam, vm: AppViewModel, onOpen: (String) -> Unit, onMerit: () -> Unit) {
    val ctx = LocalContext.current
    val list = vm.resultsFor(exam.id)
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    LazyColumn(
        contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (list.isNotEmpty()) {
            item { FilledTonalButton(onClick = onMerit, modifier = Modifier.fillMaxWidth()) { Text("Merit list") } }
            item {
                OutlinedButton(onClick = {
                    val sb = StringBuilder("Name,Roll,Registration,Correct,Wrong,Blank,Multiple,Marks,Total,Scanned at\n")
                    list.sortedBy { it.roll }.forEach {
                        sb.append("${com.devfahim00.lambda.data.Csv.cell(vm.studentIndex.find(it.roll, it.reg)?.name.orEmpty())},${it.roll},${it.reg},${it.correct},${it.wrong},${it.blank},${it.multi},${Scoring.fmt(it.marks)},${it.total},\"${df.format(Date(it.time))}\"\n")
                    }
                    val f = File(ctx.cacheDir, "${safeName(exam.title)}_results.csv")
                    f.writeText(sb.toString())
                    shareFile(ctx, f, "text/csv")
                }, modifier = Modifier.fillMaxWidth()) { Text("Export results as CSV") }
            }
        }
        if (list.isEmpty()) {
            item {
                EmptyState(R.drawable.ic_camera, "No scans yet", "Tap Scan OMR to read a sheet. Saved results appear here.")
            }
        }
        items(list, key = { it.id }) { r ->
            Card(
                onClick = { onOpen(r.id) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(vm.studentIndex.find(r.roll, r.reg)?.name ?: "Roll ${r.roll}", fontWeight = FontWeight.Bold)
                        Text("Roll ${r.roll}  ·  Reg ${r.reg}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(df.format(Date(r.time)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Scoring.fmt(r.marks), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text("of ${r.total}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Details dialog

@Composable
private fun EditDetailsDialog(exam: Exam, onDismiss: () -> Unit, onSave: (Exam) -> Unit) {
    var title by remember { mutableStateOf(exam.title) }
    var subject by remember { mutableStateOf(exam.subject) }
    var info by remember { mutableStateOf(exam.info) }
    var neg by remember { mutableStateOf(if (exam.negative == 0.0) "" else Scoring.fmt(exam.negative)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Exam details") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(subject, { subject = it }, label = { Text("Subject") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(info, { info = it }, label = { Text("Info line (time, marks...)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    neg, { neg = it }, label = { Text("Negative marking per wrong answer") },
                    placeholder = { Text("0.25") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(exam.copy(title = title.ifBlank { exam.title }, subject = subject.trim(), info = info.trim(), negative = neg.replace(',', '.').toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0))
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
