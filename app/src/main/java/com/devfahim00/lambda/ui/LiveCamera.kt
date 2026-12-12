package com.devfahim00.lambda.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.devfahim00.lambda.scan.CornerMarks
import com.devfahim00.lambda.scan.MarkDetector
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Full screen camera: finds the 4 corner marks anywhere in the frame and takes the photo by itself.
 * [customAspect] is set for custom sheet profiles (width / height of their marks).
 */
@Composable
fun LiveCamera(customAspect: Float?, onCaptured: (Uri) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx as ComponentActivity
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    BackHandler(onBack = onClose)
    DisposableEffect(Unit) {
        val before = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { activity.requestedOrientation = before }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        if (granted) {
            CameraContent(activity, customAspect, onCaptured)
        } else {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Camera permission is needed for live scanning. If the button does nothing, allow it in the phone's app settings.", color = Color.White, textAlign = TextAlign.Center)
                Button(onClick = { ask.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
            }
        }
        TextButton(onClick = onClose, Modifier.align(Alignment.TopStart)) { Text("Close", color = Color.White) }
    }
}

@Composable
private fun BoxScope.CameraContent(activity: ComponentActivity, customAspect: Float?, onCaptured: (Uri) -> Unit) {
    var auto by remember { mutableStateOf(true) }
    var torch by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var quad by remember { mutableStateOf<List<Offset>?>(null) }
    var camera by remember { mutableStateOf<Camera?>(null) }
    val done by rememberUpdatedState(onCaptured)
    val preview = remember {
        PreviewView(activity).apply {
            scaleType = PreviewView.ScaleType.FIT_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val main = remember { ContextCompat.getMainExecutor(activity) }
    val capture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
            .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build())
            .build()
    }

    fun shoot() {
        if (capturing || camera == null) return
        capturing = true
        val dir = File(activity.cacheDir, "images").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "live_${System.currentTimeMillis()}.jpg")
        capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), main, object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) = done(Uri.fromFile(file))
            override fun onError(e: ImageCaptureException) {
                capturing = false
                toast(activity, "Could not take the photo: ${e.message}")
            }
        })
    }

    DisposableEffect(Unit) {
        val worker = Executors.newSingleThreadExecutor()
        var disposed = false
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(activity)
        var last: FloatArray? = null
        var pass = 0
        var misses = 0
        val started = SystemClock.elapsedRealtime()

        fun analyze(image: ImageProxy) {
            try {
                val raw = image.toBitmap()
                val m = Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }
                val up = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                // one threshold per frame; stay with the one that works
                var q = CornerMarks.findOmr(up, pass)
                if (q == null && customAspect != null) q = CornerMarks.findAny(up, customAspect)
                if (q == null) {
                    // keep the last quad over one bad frame so that a single flicker does not restart
                    if (++misses > MarkDetector.PASSES) last = null
                    pass++
                }
                val prev = last
                // two sightings at about the same place = the hand is steady enough
                val still = q != null && prev != null && (0 until 8).all { abs(q[it] - prev[it]) < up.width * 0.03f }
                if (q != null) { last = q; misses = 0 }
                val points = q?.let { c -> List(4) { Offset(c[it * 2] / up.width, c[it * 2 + 1] / up.height) } }
                // let focus and exposure settle right after opening
                val ready = still && SystemClock.elapsedRealtime() - started > 700
                main.execute {
                    if (disposed) return@execute
                    quad = points
                    if (ready && auto) shoot()
                }
            } catch (e: Exception) {
                // a bad frame is skipped, the shutter button still works
            } finally {
                image.close()
            }
        }

        future.addListener({
            if (disposed) return@addListener
            runCatching {
                val p = future.get()
                provider = p
                val use = Preview.Builder()
                    .setResolutionSelector(ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build())
                    .build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
                            .setResolutionStrategy(ResolutionStrategy(android.util.Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                            .build(),
                    )
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(worker) { analyze(it) }
                p.unbindAll()
                camera = p.bindToLifecycle(activity, CameraSelector.DEFAULT_BACK_CAMERA, use, analysis, capture)
            }.onFailure { toast(activity, "Camera could not start: ${it.message}") }
        }, main)

        onDispose {
            disposed = true
            provider?.unbindAll()
            worker.shutdown()
        }
    }

    Box(Modifier.align(Alignment.Center).fillMaxWidth().aspectRatio(3f / 4f)) {
        AndroidView({ preview }, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            quad?.let { q ->
                for (i in 0 until 4) {
                    val a = Offset(q[i].x * size.width, q[i].y * size.height)
                    val b = Offset(q[(i + 1) % 4].x * size.width, q[(i + 1) % 4].y * size.height)
                    drawLine(Color(0xFF22C55E), a, b, 3.dp.toPx())
                    drawCircle(Color(0xFF22C55E), 9.dp.toPx(), a)
                }
            }
        }
    }

    Column(Modifier.align(Alignment.BottomCenter).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            if (capturing) "Capturing…" else if (quad != null) "4 corners found" else "Keep all 4 corner squares visible",
            color = Color.White,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(auto, { auto = !auto }, { Text("Auto", color = if (auto) Color.Unspecified else Color.White) })
            Button(onClick = { shoot() }, enabled = !capturing) { Text("Capture") }
            if (camera?.cameraInfo?.hasFlashUnit() == true) {
                FilterChip(torch, { torch = !torch; camera?.cameraControl?.enableTorch(torch) }, { Text("Light", color = if (torch) Color.Unspecified else Color.White) })
            }
        }
    }
}
