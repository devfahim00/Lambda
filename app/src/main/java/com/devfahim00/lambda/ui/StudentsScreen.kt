@file:OptIn(ExperimentalMaterial3Api::class)

package com.devfahim00.lambda.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.devfahim00.lambda.R
import com.devfahim00.lambda.data.Csv
import com.devfahim00.lambda.data.REG_DIGITS
import com.devfahim00.lambda.data.ROLL_DIGITS
import com.devfahim00.lambda.data.Scoring
import com.devfahim00.lambda.data.Student
import com.devfahim00.lambda.data.StudentIds
import java.io.File

@Composable
fun StudentsScreen(vm: AppViewModel, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf<Student?>(null) }
    var menu by remember { mutableStateOf(false) }
    val importCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { vm.importStudents(ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }) }
                .onSuccess { toast(ctx, it) }.onFailure { toast(ctx, "Could not import: ${it.message}") }
        }
    }
    val list = vm.students.filter { s ->
        query.isBlank() || listOf(s.name, s.roll, s.reg, s.phone, s.parentPhone, s.batch).any { it.contains(query.trim(), ignoreCase = true) }
    }.sortedBy { it.roll }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Students (${vm.students.size})", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                        DropdownMenu(menu, { menu = false }) {
                            DropdownMenuItem(text = { Text("Import CSV") }, onClick = { menu = false; importCsv.launch(arrayOf("text/*", "application/vnd.ms-excel")) })
                            DropdownMenuItem(text = { Text("Export CSV") }, onClick = {
                                menu = false
                                val f = File(ctx.cacheDir, "students.csv")
                                f.writeText(Csv.students(vm.students.sortedBy { it.roll }))
                                shareFile(ctx, f, "text/csv")
                            })
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = {
                    adding = Student(roll = StudentIds.nextRoll(vm.students, vm.results), reg = StudentIds.nextReg(vm.students, vm.results))
                },
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Add student") },
            )
        },
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).fillMaxSize(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                OutlinedTextField(query, { query = it }, label = { Text("Search name, roll, phone, batch") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            if (list.isEmpty()) item { EmptyState(R.drawable.ic_lambda, "No students", "Add a student to get a roll and registration number.") }
            items(list, key = { it.id }) { s ->
                Card(onClick = { onOpen(s.id) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp)) {
                        Text(s.name, fontWeight = FontWeight.Bold)
                        Text(
                            "Roll ${s.roll}  ·  Reg ${s.reg}" + if (s.batch.isNotBlank()) "  ·  ${s.batch}" else "",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
    adding?.let { s -> StudentDialog(vm, s, "New student", { adding = null }) { vm.saveStudent(it); adding = null } }
}

@Composable
private fun StudentDialog(vm: AppViewModel, initial: Student, title: String, onDismiss: () -> Unit, onSave: (Student) -> Unit) {
    var s by remember { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }

    @Composable
    fun field(label: String, value: String, type: KeyboardType = KeyboardType.Text, set: (String) -> Unit) {
        OutlinedTextField(
            value, { set(it); error = null }, label = { Text(label) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = type), modifier = Modifier.fillMaxWidth(),
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                error?.let { Text(it, color = Bad) }
                field("Name", s.name) { s = s.copy(name = it) }
                field("Roll ($ROLL_DIGITS digits)", s.roll, KeyboardType.Number) { s = s.copy(roll = it) }
                field("Registration ($REG_DIGITS digits)", s.reg, KeyboardType.Number) { s = s.copy(reg = it) }
                field("Student phone", s.phone, KeyboardType.Phone) { s = s.copy(phone = it) }
                field("Parent phone", s.parentPhone, KeyboardType.Phone) { s = s.copy(parentPhone = it) }
                field("Class / batch", s.batch) { s = s.copy(batch = it) }
                field("Address", s.address) { s = s.copy(address = it) }
                field("Other details", s.note) { s = s.copy(note = it) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val clean = s.copy(name = s.name.trim(), roll = s.roll.trim(), reg = s.reg.trim(), phone = s.phone.trim(), parentPhone = s.parentPhone.trim())
                error = StudentIds.check(clean, vm.students)
                if (error == null) onSave(clean)
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun dial(ctx: Context, number: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) }
        .onFailure { toast(ctx, "No phone app found") }
}

@Composable
fun StudentScreen(vm: AppViewModel, id: String, onBack: () -> Unit, onOpenResult: (String) -> Unit) {
    val s = vm.students.firstOrNull { it.id == id }
    if (s == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val ctx = LocalContext.current
    var editing by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val results = vm.results.filter { vm.studentIndex.find(it.roll, it.reg)?.id == s.id }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(s.name, maxLines = 1, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { editing = true }) { Icon(Icons.Default.Edit, "Edit") }
                    IconButton(onClick = { deleting = true }) { Icon(Icons.Default.Delete, "Delete") }
                },
            )
        },
    ) { pad ->
        LazyColumn(Modifier.padding(pad).fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Roll" to s.roll, "Registration" to s.reg, "Class / batch" to s.batch, "Address" to s.address, "Other details" to s.note)
                            .filter { it.second.isNotBlank() }
                            .forEach { (label, value) -> Detail(label, value) }
                        listOf("Student phone" to s.phone, "Parent phone" to s.parentPhone).filter { it.second.isNotBlank() }.forEach { (label, value) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { Detail(label, value) }
                                FilledTonalIconButton(onClick = { dial(ctx, value) }) { Icon(Icons.Default.Call, "Call") }
                            }
                        }
                    }
                }
            }
            item { Text("Exam results (${results.size})", fontWeight = FontWeight.Bold) }
            items(results, key = { it.id }) { r ->
                Card(onClick = { onOpenResult(r.id) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(14.dp)) {
                        Text(vm.exam(r.examId)?.title.orEmpty(), Modifier.weight(1f))
                        Text("${Scoring.fmt(r.marks)} / ${r.total}", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
    if (editing) StudentDialog(vm, s, "Edit student", { editing = false }) { vm.saveStudent(it); editing = false }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("Delete this student?") },
            text = { Text("Saved exam results are kept.") },
            confirmButton = { TextButton(onClick = { deleting = false; vm.deleteStudent(s.id) }) { Text("Delete", color = Bad) } },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}
