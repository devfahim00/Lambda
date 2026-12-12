@file:OptIn(ExperimentalMaterial3Api::class)

package com.devfahim00.lambda.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.devfahim00.lambda.R
import com.devfahim00.lambda.data.ScanResult
import com.devfahim00.lambda.data.Scoring
import com.devfahim00.lambda.scan.ResultImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ScanScreen(vm: AppViewModel, examId: String, onBack: () -> Unit) {
    val exam = vm.exam(examId)
    if (exam == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        vm.resetScan()
        onDispose { vm.resetScan() }
    }

    var showCamera by rememberSaveable { mutableStateOf(false) }
    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) vm.runScan(uri, exam)
    }
    fun launchCamera() { showCamera = true }

    if (showCamera) {
        // null = only the OMR-100 sheet; a custom profile may use another layout
        val aspect = vm.profiles.firstOrNull { it.id == exam.profileId }?.aspect
        LiveCamera(aspect, onCaptured = { showCamera = false; vm.runScan(it, exam) }, onClose = { showCamera = false })
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Scan  ·  ${exam.title}", maxLines = 1, fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (val s = vm.scanState) {
                is ScanState.Idle -> {
                    Text("Sheet type", fontWeight = FontWeight.Bold)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val known = vm.profiles.any { it.id == exam.profileId }
                        FilterChip(!known, { vm.upsert(exam.copy(profileId = "")) }, { Text("Lambda OMR-100") })
                        vm.profiles.forEach { p ->
                            FilterChip(exam.profileId == p.id, { vm.upsert(exam.copy(profileId = p.id)) }, { Text(p.name) })
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = MaterialTheme.shapes.large) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Pill("Key ${exam.keyed}/${exam.count}", if (exam.keyed == exam.count) Good else if (exam.keyed == 0) Bad else Warn)
                                if (exam.negative > 0) Pill("-${Scoring.fmt(exam.negative)} per wrong", MaterialTheme.colorScheme.secondary)
                            }
                            if (exam.keyed == 0) {
                                Text(
                                    "No answer key set. The sheet will still be read, but no marks can be calculated.",
                                    color = Bad, style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer), shape = MaterialTheme.shapes.large) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("For a good scan", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            for (t in listOf(
                                "Keep the whole sheet in frame, all 4 corner squares visible",
                                "Lay it flat, shoot from straight above",
                                "Even light, no shadow across the bubbles",
                                "Sheet can be turned any way, it is detected automatically",
                            )) Text("•  $t", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Button(onClick = { launchCamera() }, modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp)) {
                        Ic(R.drawable.ic_camera); Spacer(Modifier.width(10.dp)); Text("Live camera", style = MaterialTheme.typography.titleMedium)
                    }
                    FilledTonalButton(
                        onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth().height(56.dp), shape = RoundedCornerShape(18.dp),
                    ) { Ic(R.drawable.ic_gallery); Spacer(Modifier.width(10.dp)); Text("Choose from gallery", style = MaterialTheme.typography.titleMedium) }
                }

                is ScanState.Adjust -> CornerPicker(s.photo, s.corners, "Read sheet") { img, c -> vm.readCustom(img, c, exam) }

                is ScanState.Running -> Column(
                    Modifier.fillMaxWidth().padding(vertical = 80.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text("Reading the sheet…", style = MaterialTheme.typography.titleMedium)
                    Text("Finding corners, straightening, measuring bubbles", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                is ScanState.Failed -> {
                    Card(colors = CardDefaults.cardColors(containerColor = Bad.copy(alpha = 0.12f)), shape = MaterialTheme.shapes.large) {
                        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Scan failed", fontWeight = FontWeight.Bold, color = Bad)
                            Text(s.message)
                        }
                    }
                    Button(onClick = { launchCamera() }, modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(18.dp)) { Text("Try again with camera") }
                    FilledTonalButton(
                        onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        modifier = Modifier.fillMaxWidth().height(52.dp), shape = RoundedCornerShape(18.dp),
                    ) { Text("Choose another image") }
                }

                is ScanState.Done -> {
                    ResultView(
                        title = exam.title,
                        name = vm.studentIndex.find(s.result.roll, s.result.reg)?.name,
                        r = s.result, image = s.image, info = s.info,
                        editable = true, onEditIds = { roll, reg -> vm.editScanIds(roll, reg) },
                    )
                    Button(
                        onClick = { vm.saveScan { toast(ctx, "Result saved") } },
                        modifier = Modifier.fillMaxWidth().height(54.dp), shape = RoundedCornerShape(18.dp),
                    ) { Text("Save result", style = MaterialTheme.typography.titleMedium) }
                    OutlinedButton(
                        onClick = { vm.resetScan() },
                        modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp),
                    ) { Text("Discard & scan again") }
                }
            }
        }
    }
}

@Composable
fun SavedResultScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val r = vm.result(id)
    if (r == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var confirm by remember { mutableStateOf(false) }
    val img by produceState<Bitmap?>(null, r.id) { value = withContext(Dispatchers.IO) { vm.resultImage(r) } }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Roll ${r.roll}", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = { IconButton(onClick = { confirm = true }) { Icon(Icons.Default.Delete, "Delete") } },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
            ResultView(title = vm.exam(r.examId)?.title.orEmpty(), name = vm.studentIndex.find(r.roll, r.reg)?.name, r = r, image = img, info = null, editable = false, onEditIds = { _, _ -> })
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Delete this result?") },
            confirmButton = { TextButton(onClick = { confirm = false; vm.deleteResult(r); onBack() }) { Text("Delete", color = Bad) } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun ResultView(
    title: String,
    name: String?,
    r: ScanResult,
    image: Bitmap?,
    info: String?,
    editable: Boolean,
    onEditIds: (String, String) -> Unit,
) {
    var zoom by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val stamped = remember(image, r.roll, r.reg, title, name) { image?.let { ResultImage.stamp(it, r, title, name) } }
    val pickTarget = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri != null && stamped != null) scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { ResultImage.write(ctx, stamped, uri) } }
            toast(ctx, if (res.isSuccess) "Image saved" else "Could not save: ${res.exceptionOrNull()?.message}")
        }
    }
    fun saveImage(bmp: Bitmap) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            pickTarget.launch(ResultImage.fileName(r))
            return
        }
        scope.launch {
            val res = withContext(Dispatchers.IO) { runCatching { ResultImage.saveToGallery(ctx, bmp, ResultImage.fileName(r)) } }
            toast(ctx, if (res.isSuccess) "Saved to Pictures/Lambda" else "Could not save: ${res.exceptionOrNull()?.message}")
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // score card
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Brand).padding(20.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r.total > 0) {
                    Text("Marks", color = Color.White.copy(alpha = 0.85f))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(Scoring.fmt(r.marks), color = Color.White, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                        Text("  / ${r.total}", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 8.dp))
                    }
                } else {
                    Text("Sheet read", color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("No answer key set, so no marks.", color = Color.White.copy(alpha = 0.85f))
                }
                if (r.total > 0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("${r.correct} correct"); Chip("${r.wrong} wrong"); Chip("${r.blank} blank")
                        if (r.multi > 0) Chip("${r.multi} multi")
                    }
                }
            }
        }

        name?.let { Text(it, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }

        // roll / registration
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editable) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            r.roll, { onEditIds(it, r.reg) }, label = { Text("Roll") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = r.roll.any { !it.isDigit() },
                        )
                        OutlinedTextField(
                            r.reg, { onEditIds(r.roll, it) }, label = { Text("Registration") }, singleLine = true, modifier = Modifier.weight(1f),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            isError = r.reg.any { !it.isDigit() },
                        )
                    }
                    if (r.roll.any { !it.isDigit() } || r.reg.any { !it.isDigit() }) {
                        Text("'?' = digit not filled, '*' = more than one filled. Correct them by hand if needed.", style = MaterialTheme.typography.bodySmall, color = Warn)
                    }
                } else {
                    Row {
                        Column(Modifier.weight(1f)) { Text("Roll", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(r.roll, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
                        Column(Modifier.weight(1f)) { Text("Registration", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant); Text(r.reg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium) }
                    }
                }
                info?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }

        // annotated sheet
        if (stamped != null) {
            Card(onClick = { zoom = true }, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = MaterialTheme.shapes.large) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Scanned sheet (tap to zoom)", fontWeight = FontWeight.SemiBold)
                    Image(stamped.asImageBitmap(), null, Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.FillWidth)
                    Text(
                        "Green ring = correct, red = wrong (small green ring shows the right option), orange = left blank.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            FilledTonalButton(
                onClick = { saveImage(stamped) },
                modifier = Modifier.fillMaxWidth().height(50.dp), shape = RoundedCornerShape(18.dp),
            ) { Text("Save image to device") }
        }

        // answers grid
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Answers", fontWeight = FontWeight.Bold)
                val n = r.count.coerceIn(1, 100)
                (0 until n).chunked(5).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (i in row) {
                            val a = r.answers.getOrElse(i) { '-' }
                            val k = r.key.getOrElse(i) { '-' }
                            val color = when {
                                k !in 'A'..'D' -> MaterialTheme.colorScheme.onSurfaceVariant
                                a == k -> Good
                                a in 'A'..'D' -> Bad
                                a == '*' -> Warn
                                else -> MaterialTheme.colorScheme.outline
                            }
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(color.copy(alpha = 0.13f)).padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("${i + 1}: $a", color = color, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                            }
                        }
                        repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                Text("'-' blank   '*' more than one bubble", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    if (zoom && stamped != null) {
        Dialog(onDismissRequest = { zoom = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }
            Box(
                Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) {
                    detectTransformGestures { _, pan, z, _ ->
                        scale = (scale * z).coerceIn(1f, 6f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                },
            ) {
                Image(
                    stamped.asImageBitmap(), null,
                    Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
                    contentScale = ContentScale.Fit,
                )
                IconButton(onClick = { zoom = false }, Modifier.align(Alignment.TopEnd).padding(16.dp)) {
                    Icon(Icons.Default.Close, "Close", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun Chip(text: String) {
    Text(
        text, color = Color.White, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 12.dp, vertical = 6.dp),
    )
}
