@file:OptIn(ExperimentalMaterial3Api::class)

package com.devfahim00.lambda.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devfahim00.lambda.R
import com.devfahim00.lambda.data.Merit
import com.devfahim00.lambda.data.Scoring
import com.devfahim00.lambda.pdf.MeritPdf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun MeritScreen(vm: AppViewModel, examId: String, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val exam = vm.exam(examId)
    if (exam == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val rows = Merit.rank(vm.resultsFor(examId), vm.studentIndex)
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { MeritPdf.write(exam.title, rows, it) } } }
            toast(ctx, if (r.isSuccess) "PDF saved" else "Could not save PDF: ${r.exceptionOrNull()?.message}")
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Merit list", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rows.isEmpty()) {
                item { EmptyState(R.drawable.ic_doc, "Nothing to rank", "Save scan results of an exam that has an answer key.") }
            } else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "${rows.size} students  ·  Highest ${Scoring.fmt(rows.first().result.marks)}  ·  Average ${Scoring.fmt(rows.map { it.result.marks }.average())}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { savePdf.launch("${safeName(exam.title)}_merit.pdf") }) { Text("Save PDF") }
                            OutlinedButton(onClick = {
                                val f = File(ctx.cacheDir, "${safeName(exam.title)}_merit.csv")
                                f.writeText(Merit.csv(rows))
                                shareFile(ctx, f, "text/csv")
                            }) { Text("Share CSV") }
                        }
                    }
                }
            }
            items(rows, key = { it.result.id }) { m ->
                Card(onClick = { onOpen(m.result.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${m.rank}", Modifier.width(44.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(m.name.ifBlank { "Unknown student" }, fontWeight = FontWeight.SemiBold)
                            Text("Roll ${m.result.roll}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("${Scoring.fmt(m.result.marks)} / ${m.result.total}", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
