package com.almizan.accounting.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.almizan.accounting.ui.theme.EmeraldDeep
import com.almizan.accounting.ui.theme.GoldAccent
import com.almizan.accounting.ui.theme.ProfitGreen
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

/**
 * Full-screen offline CameraX + ML Kit barcode scanner dialog with flashlight toggle,
 * POS beep feedback, continuous scan mode (for rapid cart scanning), and manual/USB scanner fallback.
 */
@androidx.annotation.OptIn(ExperimentalGetImage::class)
@Composable
fun BarcodeScannerDialog(
    title: String = "مسح الباركود بالكاميرا",
    continuousMode: Boolean = false,
    lastFeedbackText: String = "",
    onBarcodeScanned: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasCameraPerm = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPerm) {
            permLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var manualCode by remember { mutableStateOf("") }
    val lastScanRef = remember { mutableStateOf("" to 0L) }
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val toneGen = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 85) }.getOrNull()
    }

    DisposableEffect(Unit) {
        onDispose {
            cameraExecutor.shutdown()
            runCatching { toneGen?.release() }
        }
    }

    fun handleDetected(code: String) {
        val clean = code.trim()
        if (clean.isEmpty()) return
        val now = System.currentTimeMillis()
        val (prevCode, prevTime) = lastScanRef.value
        if (clean == prevCode && now - prevTime < 1400L) return
        lastScanRef.value = clean to now
        runCatching { toneGen?.startTone(ToneGenerator.TONE_PROP_BEEP, 110) }
        onBarcodeScanned(clean)
        if (!continuousMode) {
            onDismiss()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color(0xFF0B1318)
        ) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EmeraldDeep)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = null, tint = GoldAccent)
                        Text(title, style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Row {
                        if (hasCameraPerm && boundCamera?.cameraInfo?.hasFlashUnit() == true) {
                            IconButton(onClick = {
                                torchEnabled = !torchEnabled
                                boundCamera?.cameraControl?.enableTorch(torchEnabled)
                            }) {
                                Icon(
                                    if (torchEnabled) Icons.Default.FlashOn else Icons.Default.FlashOff,
                                    contentDescription = "فلاش",
                                    tint = if (torchEnabled) GoldAccent else Color.White
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = Color.White)
                        }
                    }
                }

                // Live Camera Viewport
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    if (hasCameraPerm) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                val previewView = PreviewView(ctx).apply {
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                }
                                val providerFuture = ProcessCameraProvider.getInstance(ctx)
                                providerFuture.addListener({
                                    runCatching {
                                        val provider = providerFuture.get()
                                        val preview = Preview.Builder().build().also {
                                            it.setSurfaceProvider(previewView.surfaceProvider)
                                        }
                                        val scanner = BarcodeScanning.getClient()
                                        val analysis = ImageAnalysis.Builder()
                                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                            .build()
                                            .also { imageAnalysis ->
                                                imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                                    val mediaImg = imageProxy.image
                                                    if (mediaImg != null) {
                                                        val input = InputImage.fromMediaImage(mediaImg, imageProxy.imageInfo.rotationDegrees)
                                                        scanner.process(input)
                                                            .addOnSuccessListener { barcodes ->
                                                                val rawVal = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                                                if (!rawVal.isNullOrBlank()) {
                                                                    previewView.post { handleDetected(rawVal) }
                                                                }
                                                            }
                                                            .addOnCompleteListener {
                                                                imageProxy.close()
                                                            }
                                                    } else {
                                                        imageProxy.close()
                                                    }
                                                }
                                            }

                                        provider.unbindAll()
                                        boundCamera = provider.bindToLifecycle(
                                            lifecycleOwner,
                                            CameraSelector.DEFAULT_BACK_CAMERA,
                                            preview,
                                            analysis
                                        )
                                    }
                                }, ContextCompat.getMainExecutor(ctx))
                                previewView
                            }
                        )

                        // Glowing Reticle Overlay
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val boxW = size.width * 0.78f
                            val boxH = (size.height * 0.30f).coerceIn(180f, 340f)
                            val left = (size.width - boxW) / 2f
                            val top = (size.height - boxH) / 2f

                            drawRoundRect(
                                color = Color(0xFF2DD4BF),
                                topLeft = Offset(left, top),
                                size = Size(boxW, boxH),
                                cornerRadius = CornerRadius(24f, 24f),
                                style = Stroke(width = 6f)
                            )
                            drawLine(
                                color = Color(0xFFF59E0B),
                                start = Offset(left + 20f, top + boxH / 2f),
                                end = Offset(left + boxW - 20f, top + boxH / 2f),
                                strokeWidth = 3f
                            )
                        }

                        // Hint & Feedback pills
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (lastFeedbackText.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = ProfitGreen.copy(alpha = 0.92f)
                                ) {
                                    Text(
                                        text = lastFeedbackText,
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = Color.Black.copy(alpha = 0.65f)
                            ) {
                                Text(
                                    text = if (continuousMode) "وجّه الكاميرا على الباركود لإضافة الأصناف تباعاً" else "وجّه الكاميرا نحو باركود المنتج (Code 128 / EAN / QR)",
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, tint = GoldAccent, modifier = Modifier.size(56.dp))
                            Text("يرجى منح إذن الكاميرا لمسح الباركود", color = Color.White, fontWeight = FontWeight.Bold)
                            Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) {
                                Text("منح إذن الكاميرا")
                            }
                        }
                    }
                }

                // Manual / USB / Bluetooth Scanner Quick Input Footer
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = manualCode,
                                onValueChange = { manualCode = it },
                                label = { Text("أو أدخل/امسح الكود بقارئ USB/Bluetooth") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    if (manualCode.isNotBlank()) {
                                        handleDetected(manualCode)
                                        manualCode = ""
                                    }
                                }),
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    if (manualCode.isNotBlank()) {
                                        handleDetected(manualCode)
                                        manualCode = ""
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep),
                                modifier = Modifier.height(54.dp)
                            ) {
                                Text("إيجاد")
                            }
                        }
                        if (continuousMode) {
                            Button(
                                onClick = onDismiss,
                                modifier = Modifier.fillMaxWidth(),
                                colors = ButtonDefaults.buttonColors(containerColor = ProfitGreen)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("إنهاء المسح والعودة للفاتورة", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
