package com.almizan.accounting.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.almizan.accounting.ui.theme.*
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

object ProductPhotoStorage {
    private fun dir(context: Context): File = File(context.filesDir, "product_images").apply { mkdirs() }

    fun createTempCameraFile(context: Context): Pair<File, Uri> {
        val file = File(dir(context), "cam_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        return file to uri
    }

    fun compressAndPersistUri(context: Context, sourceUri: Uri): String? = runCatching {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxSide / sampleSize > 1400) sampleSize *= 2

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val bmp = context.contentResolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        val outFile = File(dir(context), "prod_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
        FileOutputStream(outFile).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
        }
        bmp.recycle()
        outFile.absolutePath
    }.getOrNull()

    fun compressExistingFile(file: File): String? = runCatching {
        if (!file.exists() || file.length() == 0L) return null
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        val maxSide = max(boundsOpts.outWidth, boundsOpts.outHeight).coerceAtLeast(1)
        var sampleSize = 1
        while (maxSide / sampleSize > 1400) sampleSize *= 2

        val bmp = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            ?: return null
        FileOutputStream(file).use { fos ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, fos)
        }
        bmp.recycle()
        file.absolutePath
    }.getOrNull()

    fun loadBitmap(path: String, maxDimension: Int = 1200): Bitmap? {
        if (path.isBlank()) return null
        val f = File(path)
        if (!f.exists() || f.length() == 0L) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val maxSide = max(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
            var sample = 1
            while (maxSide / sample > maxDimension) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
    }
}

@Composable
fun ProductThumbnail(
    imagePath1: String,
    imagePath2: String = "",
    productName: String,
    size: Dp = 54.dp,
    modifier: Modifier = Modifier
) {
    var showViewer by remember { mutableStateOf(false) }
    val primaryPath = imagePath1.ifBlank { imagePath2 }
    val bmp = remember(primaryPath) { ProductPhotoStorage.loadBitmap(primaryPath, 240) }
    val allPaths = remember(imagePath1, imagePath2) { listOf(imagePath1, imagePath2).filter { it.isNotBlank() } }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(12.dp))
            .background(EmeraldLight.copy(alpha = 0.45f))
            .then(if (allPaths.isNotEmpty()) Modifier.clickable { showViewer = true } else Modifier),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = productName,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (allPaths.size > 1) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color.Black.copy(alpha = 0.65f),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(2.dp)
                ) {
                    Text("2", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        } else {
            Icon(Icons.Default.Inventory, contentDescription = null, tint = EmeraldPrimary.copy(alpha = 0.6f), modifier = Modifier.size(size * 0.48f))
        }
    }

    if (showViewer && allPaths.isNotEmpty()) {
        FullScreenProductImageViewer(
            productName = productName,
            imagePaths = allPaths,
            onDismiss = { showViewer = false }
        )
    }
}

@Composable
fun ProductPhotoStudioCard(
    imagePath1: String,
    imagePath2: String,
    productName: String,
    onImage1Change: (String) -> Unit,
    onImage2Change: (String) -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var activeSlot by remember { mutableStateOf(1) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }
    var viewerStartIndex by remember { mutableStateOf<Int?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val saved = ProductPhotoStorage.compressAndPersistUri(context, uri)
            if (saved != null) {
                if (activeSlot == 1) onImage1Change(saved) else onImage2Change(saved)
            } else {
                onMessage("تعذر استيراد الصورة من المعرض")
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val file = pendingCameraFile
        if (success && file != null) {
            val saved = ProductPhotoStorage.compressExistingFile(file)
            if (saved != null) {
                if (activeSlot == 1) onImage1Change(saved) else onImage2Change(saved)
            }
        }
        pendingCameraFile = null
    }

    val cameraPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            val (file, uri) = ProductPhotoStorage.createTempCameraFile(context)
            pendingCameraFile = file
            cameraLauncher.launch(uri)
        } else {
            onMessage("يرجى منح إذن الكاميرا لالتقاط صورة المنتج")
        }
    }

    fun launchCamera(slot: Int) {
        activeSlot = slot
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val (file, uri) = ProductPhotoStorage.createTempCameraFile(context)
            pendingCameraFile = file
            cameraLauncher.launch(uri)
        } else {
            cameraPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(2.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.PhotoCamera, contentDescription = null, tint = EmeraldPrimary)
                Text("استوديو صور المنتج (صورة أو صورتان)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                "التقط صورة للمنتج بالكاميرا أو اختر من المعرض واضغط عليها لعرضها بوضوح كامل وتكبيرها.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                PhotoSlotBox(
                    label = "صورة 1 (الرئيسية)",
                    path = imagePath1,
                    modifier = Modifier.weight(1f),
                    onCapture = { launchCamera(1) },
                    onPickGallery = {
                        activeSlot = 1
                        galleryLauncher.launch("image/*")
                    },
                    onClear = { onImage1Change("") },
                    onPreview = { viewerStartIndex = 0 }
                )
                PhotoSlotBox(
                    label = "صورة 2 (إضافية)",
                    path = imagePath2,
                    modifier = Modifier.weight(1f),
                    onCapture = { launchCamera(2) },
                    onPickGallery = {
                        activeSlot = 2
                        galleryLauncher.launch("image/*")
                    },
                    onClear = { onImage2Change("") },
                    onPreview = { viewerStartIndex = if (imagePath1.isNotBlank()) 1 else 0 }
                )
            }
        }
    }

    val availablePaths = remember(imagePath1, imagePath2) { listOf(imagePath1, imagePath2).filter { it.isNotBlank() } }
    if (viewerStartIndex != null && availablePaths.isNotEmpty()) {
        FullScreenProductImageViewer(
            productName = productName.ifBlank { "صورة المنتج" },
            imagePaths = availablePaths,
            initialIndex = viewerStartIndex!!.coerceIn(0, availablePaths.lastIndex),
            onDismiss = { viewerStartIndex = null }
        )
    }
}

@Composable
private fun PhotoSlotBox(
    label: String,
    path: String,
    modifier: Modifier = Modifier,
    onCapture: () -> Unit,
    onPickGallery: () -> Unit,
    onClear: () -> Unit,
    onPreview: () -> Unit
) {
    val bmp = remember(path) { ProductPhotoStorage.loadBitmap(path, 420) }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f))
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(106.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFE2E8F0))
                .clickable(enabled = bmp != null, onClick = onPreview),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                IconButton(
                    onClick = onClear,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(LossRed.copy(alpha = 0.85f))
                ) {
                    Icon(Icons.Default.Close, contentDescription = "حذف", tint = Color.White, modifier = Modifier.size(14.dp))
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(4.dp)
                ) {
                    Text("اضغط للتكبير", color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            } else {
                Icon(Icons.Default.AddAPhoto, contentDescription = null, tint = EmeraldPrimary.copy(alpha = 0.55f), modifier = Modifier.size(34.dp))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(
                onClick = onCapture,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.weight(1f).height(34.dp)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text("كاميرا", style = MaterialTheme.typography.labelSmall)
            }
            OutlinedButton(
                onClick = onPickGallery,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.weight(1f).height(34.dp)
            ) {
                Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(3.dp))
                Text("معرض", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
fun FullScreenProductImageViewer(
    productName: String,
    imagePaths: List<String>,
    initialIndex: Int = 0,
    onDismiss: () -> Unit
) {
    var selectedIdx by remember { mutableStateOf(initialIndex.coerceIn(0, imagePaths.lastIndex.coerceAtLeast(0))) }
    var scale by remember(selectedIdx) { mutableStateOf(1f) }
    var offset by remember(selectedIdx) { mutableStateOf(Offset.Zero) }
    val currentBmp = remember(selectedIdx, imagePaths) {
        imagePaths.getOrNull(selectedIdx)?.let { ProductPhotoStorage.loadBitmap(it, 1600) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = Color.Black) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.8f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(productName, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("اسحب بإصبعين للتكبير (${selectedIdx + 1} من ${imagePaths.size})", color = Color(0xFF94A3B8), style = MaterialTheme.typography.labelSmall)
                    }
                    Row {
                        if (scale > 1.05f) {
                            IconButton(onClick = { scale = 1f; offset = Offset.Zero }) {
                                Icon(Icons.Default.Refresh, contentDescription = "إعادة الحجم", tint = GoldAccent)
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "إغلاق", tint = Color.White)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .pointerInput(selectedIdx) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val nextScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = nextScale
                                offset = if (nextScale > 1f) offset + pan else Offset.Zero
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    if (currentBmp != null) {
                        Image(
                            bitmap = currentBmp.asImageBitmap(),
                            contentDescription = productName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y
                                )
                        )
                    }
                }

                if (imagePaths.size > 1) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        imagePaths.forEachIndexed { idx, p ->
                            val thumb = remember(p) { ProductPhotoStorage.loadBitmap(p, 160) }
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 6.dp)
                                    .size(62.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .border(
                                        width = if (idx == selectedIdx) 2.5.dp else 1.dp,
                                        color = if (idx == selectedIdx) GoldAccent else Color.Gray,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable { selectedIdx = idx }
                            ) {
                                if (thumb != null) {
                                    Image(
                                        bitmap = thumb.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
