@file:OptIn(ExperimentalMaterial3Api::class)

package com.devfahim00.lambda.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devfahim00.lambda.R
import com.devfahim00.lambda.data.Codec
import com.devfahim00.lambda.data.ImportException

@Composable
fun HomeScreen(vm: AppViewModel, onOpen: (String) -> Unit, onProfiles: () -> Unit, onStudents: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var showBackup by remember { mutableStateOf(false) }
    var restoreUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri)!!.use { vm.exportBackup(it) } } }
            toast(ctx, if (r.isSuccess) "Backup saved" else "Backup failed: ${r.exceptionOrNull()?.message}")
        }
    }
    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { restoreUri = it }
    var showNew by remember { mutableStateOf(false) }
    var showImport by remember { mutableStateOf(false) }
    var showSheet by remember { mutableStateOf(false) }
    var pendingAsset by remember { mutableStateOf("omr_red.pdf") }

    val saveSheet = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        if (uri != null) {
            runCatching {
                ctx.assets.open(pendingAsset).use { i ->
                    ctx.contentResolver.openOutputStream(uri)!!.use { o -> i.copyTo(o) }
                }
            }.onSuccess { toast(ctx, "OMR sheet saved") }.onFailure { toast(ctx, "Could not save: ${it.message}") }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showNew = true },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("New exam") },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad),
            contentPadding = PaddingValues(16.dp, 12.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brand).padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Ic(R.drawable.ic_lambda, Color.White, 30.dp)
                        Text("Lambda", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, color = Color.White, fontWeight = FontWeight.Bold)
                        // a row of answer bubbles with one filled
                        repeat(4) {
                            Box(Modifier.size(14.dp).clip(CircleShape).background(if (it == 1) Color(0xFF5EEAD4) else Color.White.copy(alpha = 0.22f)))
                        }
                    }
                    Row {
                        Stat("${vm.exams.size}", "Exams", Modifier.weight(1f))
                        Stat("${vm.results.size}", "Scanned", Modifier.weight(1f))
                        Stat("${vm.students.size}", "Students", Modifier.weight(1f))
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile(R.drawable.ic_upload, "Import JSON", Modifier.weight(1f)) { showImport = true }
                    QuickTile(R.drawable.ic_doc, "Print sheet", Modifier.weight(1f)) { showSheet = true }
                    QuickTile(R.drawable.ic_camera, "Custom sheets", Modifier.weight(1f), onProfiles)
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickTile(R.drawable.ic_key, "Students", Modifier.weight(1f), onStudents)
                    QuickTile(R.drawable.ic_upload, "Backup / Restore", Modifier.weight(1f)) { showBackup = true }
                }
            }
            if (vm.exams.isNotEmpty()) item { Text("Your exams", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            if (vm.exams.isEmpty()) {
                item {
                    EmptyState(
                        R.drawable.ic_lambda, "No exams yet",
                        "Create an exam or import a question paper from JSON, set the answer key, then scan OMR sheets.",
                    )
                }
            }
            items(vm.exams, key = { it.id }) { e ->
                val n = vm.resultsFor(e.id).size
                Card(
                    onClick = { onOpen(e.id) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    shape = MaterialTheme.shapes.large,
                ) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(e.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        val sub = listOf(e.subject, "${e.count} questions").filter { it.isNotBlank() }.joinToString("  ·  ")
                        Text(sub, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { e.keyed.toFloat() / e.count.coerceAtLeast(1) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val full = e.keyed == e.count
                            Pill("Key ${e.keyed}/${e.count}", if (full) Good else if (e.keyed == 0) Bad else Warn)
                            Pill("$n scanned", MaterialTheme.colorScheme.primary)
                            if (e.negative > 0) Pill("-${com.devfahim00.lambda.data.Scoring.fmt(e.negative)} neg", MaterialTheme.colorScheme.secondary)
                        }
                    }
                }
            }
        }
    }

    if (showBackup) {
        AlertDialog(
            onDismissRequest = { showBackup = false },
            title = { Text("Backup / Restore") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("One zip file with all exams, results, scanned images, students and custom sheets. It contains phone numbers, so keep it safe.")
                    FilledTonalButton(onClick = { showBackup = false; exportBackup.launch("Lambda_backup.zip") }, modifier = Modifier.fillMaxWidth()) { Text("Export backup") }
                    OutlinedButton(
                        onClick = { showBackup = false; pickBackup.launch(arrayOf("application/zip", "application/octet-stream")) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Restore from backup") }
                }
            },
            confirmButton = { TextButton(onClick = { showBackup = false }) { Text("Close") } },
        )
    }

    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null },
            title = { Text("Restore this backup?") },
            text = { Text("Items with the same id are replaced, the rest is kept. Custom sheets can contain Python code that runs on your phone, so only restore your own backups.") },
            confirmButton = {
                TextButton(onClick = {
                    restoreUri = null
                    scope.launch {
                        val r = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { vm.restoreBackup(it) } }
                        toast(ctx, if (r.isSuccess) "Backup restored" else "Restore failed: ${r.exceptionOrNull()?.message}")
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { restoreUri = null }) { Text("Cancel") } },
        )
    }

    if (showNew) {
        var title by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNew = false },
            title = { Text("New exam") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Exam title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { showNew = false; showImport = true }, modifier = Modifier.fillMaxWidth()) {
                        Ic(R.drawable.ic_upload, size = 18.dp); Spacer(Modifier.width(8.dp)); Text("Import from JSON instead")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { val e = vm.newExam(title); showNew = false; onOpen(e.id) }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNew = false }) { Text("Cancel") } },
        )
    }

    if (showImport) {
        ImportDialog(
            onDismiss = { showImport = false },
            onImport = { text ->
                try {
                    val e = vm.importJson(text)
                    showImport = false
                    onOpen(e.id)
                    null
                } catch (ex: ImportException) {
                    ex.message
                }
            },
        )
    }

    if (showSheet) {
        AlertDialog(
            onDismissRequest = { showSheet = false },
            title = { Text("Printable OMR sheet") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "100 questions, A4. Print it at 100% scale (no \"fit to page\"). The red version scans best; use black & white if you only have a mono printer.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FilledTonalButton(
                        onClick = { pendingAsset = "omr_red.pdf"; showSheet = false; saveSheet.launch("Lambda_OMR_red.pdf") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save red version (recommended)") }
                    OutlinedButton(
                        onClick = { pendingAsset = "omr_bw.pdf"; showSheet = false; saveSheet.launch("Lambda_OMR_bw.pdf") },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Save black & white version") }
                }
            },
            confirmButton = { TextButton(onClick = { showSheet = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineMedium)
        Text(label, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun QuickTile(icon: Int, label: String, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        shape = MaterialTheme.shapes.medium,
    ) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp, horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Ic(icon, MaterialTheme.colorScheme.primary, 26.dp)
            Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun ImportDialog(onDismiss: () -> Unit, onImport: (String) -> String?) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
                .onSuccess { text = it; error = null }
                .onFailure { error = "Could not read file" }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import question paper") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Paste JSON or choose a .json file. Each question can carry its correct answer (\"answer\": \"B\" or 1-4), which becomes the answer key.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    text, { text = it; error = null },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    placeholder = { Text("{ \"title\": \"...\", \"questions\": [ ... ] }") },
                    isError = error != null,
                    supportingText = { error?.let { Text(it) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { pick.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Choose file") }
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Lambda sample", Codec.SAMPLE_JSON))
                        toast(ctx, "Sample JSON copied")
                    }) { Text("Copy sample") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { error = onImport(text) }) { Text("Import") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
