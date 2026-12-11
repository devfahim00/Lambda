@file:OptIn(ExperimentalMaterial3Api::class)

package com.devfahim00.lambda.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.devfahim00.lambda.scan.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Image with draggable points (fractions 0..1). A drag moves the nearest point by the finger's movement. */
@Composable
fun DragPoints(image: Bitmap, points: List<Offset>, onChange: (List<Offset>) -> Unit, overlay: DrawScope.() -> Unit = {}) {
    val current by rememberUpdatedState(points)
    val change by rememberUpdatedState(onChange)
    var active by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxWidth().aspectRatio(image.width.toFloat() / image.height)) {
        Image(image.asImageBitmap(), null, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize().pointerInput(image) {
            detectDragGestures(onDragStart = { at ->
                active = current.indices.minByOrNull {
                    (Offset(current[it].x * size.width, current[it].y * size.height) - at).getDistance()
                } ?: 0
            }) { c, d ->
                c.consume()
                change(current.mapIndexed { i, p ->
                    if (i != active) p
                    else Offset((p.x + d.x / size.width).coerceIn(0f, 1f), (p.y + d.y / size.height).coerceIn(0f, 1f))
                })
            }
        }) {
            overlay()
            points.forEach {
                val o = Offset(it.x * size.width, it.y * size.height)
                drawCircle(Color(0xFFFF3D71), 11.dp.toPx(), o, style = Stroke(2.dp.toPx()))
                drawCircle(Color(0xFFFF3D71), 2.dp.toPx(), o)
            }
        }
    }
}

/** corners are in photo pixels, order TL, TR, BR, BL */
@Composable
fun CornerPicker(photo: Bitmap, initial: FloatArray, action: String, onDone: (Bitmap, FloatArray) -> Unit) {
    var img by remember(photo) { mutableStateOf(photo) }
    var pts by remember(photo) {
        mutableStateOf(List(4) { Offset(initial[it * 2] / photo.width, initial[it * 2 + 1] / photo.height) })
    }
    Text("Drag the 4 circles onto the sheet corners (or its corner marks). Use the same points as in the profile.")
    DragPoints(img, pts, { pts = it }) {
        for (i in 0 until 4) {
            val a = pts[i]; val b = pts[(i + 1) % 4]
            drawLine(Color(0xFFFF3D71), Offset(a.x * size.width, a.y * size.height), Offset(b.x * size.width, b.y * size.height), 2.dp.toPx())
        }
    }
    OutlinedButton(onClick = {
        val m = android.graphics.Matrix().apply { postRotate(90f) }
        img = Bitmap.createBitmap(img, 0, 0, img.width, img.height, m, true)
        pts = listOf(Offset(0.05f, 0.05f), Offset(0.95f, 0.05f), Offset(0.95f, 0.95f), Offset(0.05f, 0.95f))
    }, Modifier.fillMaxWidth()) { Text("Rotate photo") }
    Button(onClick = {
        onDone(img, FloatArray(8) { if (it % 2 == 0) pts[it / 2].x * img.width else pts[it / 2].y * img.height })
    }, Modifier.fillMaxWidth().height(52.dp)) { Text(action) }
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        FilledTonalButton(onClick = { onChange(value - 1) }, enabled = value > range.first) { Text("−") }
        Text("$value", Modifier.padding(horizontal = 14.dp), fontWeight = FontWeight.Bold)
        FilledTonalButton(onClick = { onChange(value + 1) }, enabled = value < range.last) { Text("+") }
    }
}

@Composable
fun ProfileScreen(vm: AppViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Pair<Bitmap, FloatArray>?>(null) }
    var flat by remember { mutableStateOf<Bitmap?>(null) }
    val blocks = remember { mutableStateListOf<Block>() }
    var type by remember { mutableStateOf("ans") }
    var rows by remember { mutableIntStateOf(25) }
    var cols by remember { mutableIntStateOf(4) }
    var digits by remember { mutableIntStateOf(6) }
    var pts by remember { mutableStateOf(listOf(Offset(0.15f, 0.3f), Offset(0.35f, 0.8f))) }
    var radius by remember { mutableFloatStateOf(0.008f) }
    var fill by remember { mutableFloatStateOf(0.5f) }
    var red by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }

    var code by remember { mutableStateOf<String?>(null) }
    var editId by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }

    fun reset() { photo = null; flat = null; blocks.clear(); name = ""; code = null; error = "" }
    BackHandler(photo != null || code != null) { reset() }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }
            .onSuccess { code = it; error = "" }.onFailure { toast(ctx, "Could not read the file") }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            runCatching {
                withContext(Dispatchers.Default) {
                    val b = ImageLoader.load(ctx, uri)
                    b to CustomOmr.detectCorners(b)
                }
            }.onSuccess { reset(); photo = it }.onFailure { toast(ctx, "Could not open the image") }
        }
    }

    fun block() = Block(type, pts[0].x, pts[0].y, pts[1].x, pts[1].y,
        if (type == "ans") rows else 10, if (type == "ans") cols else digits)

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Sheet profiles", fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = { if (photo != null || code != null) reset() else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val f = flat
            val ph = photo
            val src = code
            if (src != null) {
                Text("Paste your Python code. It must define scan(image_path) and return the answers. numpy, cv2 and PIL are available. Only use code you trust.")
                OutlinedTextField(name, { name = it }, label = { Text("Profile name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    src, { code = it; error = "" }, label = { Text("Python code") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                    modifier = Modifier.fillMaxWidth().height(360.dp),
                )
                if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = { openFile.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth()) { Text("Choose .py file") }
                Button(onClick = {
                    scope.launch {
                        error = withContext(Dispatchers.Default) {
                            runCatching { PyOmr.check(ctx, src) }.getOrElse { it.message ?: "Python could not start" }
                        }
                        if (error.isEmpty()) {
                            vm.saveProfile(Profile(editId, name.trim(), 1f, false, 0.5f, 0.008f, emptyList(), src))
                            reset()
                        }
                    }
                }, enabled = name.isNotBlank() && src.isNotBlank(), modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Save profile") }
            } else if (ph == null) {
                Button(onClick = { editId = UUID.randomUUID().toString(); name = ""; code = PyOmr.TEMPLATE },
                    Modifier.fillMaxWidth().height(52.dp)) { Text("Add profile from Python code") }
                Text("No code? You can also mark bubbles on a photo of a blank sheet.")
                OutlinedButton(onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    Modifier.fillMaxWidth()) { Text("Add profile from a photo") }
                vm.profiles.forEach { p ->
                    ElevatedCard(
                        onClick = { if (p.script.isNotBlank()) { editId = p.id; name = p.name; code = p.script } },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(Modifier.padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(p.name, fontWeight = FontWeight.Bold)
                                Text(if (p.script.isNotBlank()) "Python code, tap to edit" else "${p.questions} questions", style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { vm.deleteProfile(p.id) }) { Icon(Icons.Default.Delete, "Delete ${p.name}") }
                        }
                    }
                }
            } else if (f == null) {
                CornerPicker(ph.first, ph.second, "Next: mark bubbles") { img, c ->
                    flat = CustomOmr.flatten(img, c, CustomOmr.aspectOf(c))
                }
            } else {
                Text("Add one block at a time. Put one circle on the first bubble and the other on the last bubble of the block. Add answer blocks in question order.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("ans" to "Answers", "roll" to "Roll", "reg" to "Registration").forEach { (id, label) ->
                        FilterChip(type == id, { type = id }, { Text(label) })
                    }
                }
                if (type == "ans") {
                    Stepper("Questions in block", rows, 1..100) { rows = it }
                    Stepper("Options", cols, 2..4) { cols = it }
                } else {
                    Stepper("Digits (0 to 9 top to bottom)", digits, 1..12) { digits = it }
                }
                DragPoints(f, pts, { pts = it }) {
                    (blocks + block()).forEach { b ->
                        for (r in 0 until b.rows) for (c in 0 until b.cols)
                            drawCircle(Color(0xFF0066FF), radius * size.width, Offset(b.x(c) * size.width, b.y(r) * size.height), style = Stroke(1.dp.toPx()))
                    }
                }
                Text("Bubble size (circles should sit inside the printed bubbles)")
                Slider(radius, { radius = it }, valueRange = 0.003f..0.025f)
                val used = blocks.filter { it.type == "ans" }.sumOf { it.rows }
                OutlinedButton(onClick = {
                    if (type == "ans" && used + rows > 100) toast(ctx, "A sheet can have at most 100 questions")
                    else { if (type != "ans") blocks.removeAll { it.type == type }; blocks.add(block()) }
                }, Modifier.fillMaxWidth()) { Text("Add this block") }
                Text("${blocks.size} blocks added, $used questions")
                if (blocks.isNotEmpty()) TextButton(onClick = { blocks.removeAt(blocks.lastIndex) }) { Text("Remove last block") }
                Text("Fill threshold: ${(fill * 100).toInt()}% (lower it if light marks are missed)")
                Slider(fill, { fill = it }, valueRange = 0.25f..0.8f)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Sheet is printed in red or pink", Modifier.weight(1f))
                    Switch(red, { red = it })
                }
                OutlinedTextField(name, { name = it }, label = { Text("Profile name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Button(
                    onClick = {
                        vm.saveProfile(Profile(UUID.randomUUID().toString(), name.trim(), f.width.toFloat() / f.height, red, fill, radius, blocks.toList()))
                        reset()
                    },
                    enabled = name.isNotBlank() && used > 0, modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Save profile") }
            }
        }
    }
}
