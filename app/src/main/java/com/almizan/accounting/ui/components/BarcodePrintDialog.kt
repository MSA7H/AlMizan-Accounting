package com.almizan.accounting.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.CompanySettingsEntity
import com.almizan.accounting.data.local.entity.LabelPrintAlgorithm
import com.almizan.accounting.data.local.entity.ProductEntity
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.theme.EmeraldDeep
import com.almizan.accounting.ui.theme.EmeraldPrimary
import com.almizan.accounting.ui.theme.InfoBlue
import com.almizan.accounting.util.*
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun BarcodePrintDialog(
    product: ProductEntity,
    settings: CompanySettingsEntity,
    initialCopies: Int = 1,
    onSaveDefaultSize: ((widthMm: Int, heightMm: Int, gapMm: Int, algorithm: String, textScale: Float) -> Unit)? = null,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeAlgorithm by remember(settings.labelPrintAlgorithm) {
        mutableStateOf(LabelPrintAlgorithm.normalize(settings.labelPrintAlgorithm))
    }
    var widthText by remember { mutableStateOf(settings.labelWidthMm.coerceIn(20, 110).toString()) }
    var heightText by remember { mutableStateOf(settings.labelHeightMm.coerceIn(15, 100).toString()) }
    var gapText by remember { mutableStateOf(settings.labelGapMm.coerceIn(1, 10).toString()) }
    var copiesText by remember { mutableStateOf(initialCopies.coerceAtLeast(1).toString()) }
    var textScale by remember(settings.labelTextScale) {
        mutableStateOf(settings.labelTextScale.coerceIn(0.65f, 1.60f))
    }
    // مقفول افتراضياً: لا يُطبع اسم المحل أو السعر إلا إذا فتحه المستخدم يدوياً
    var showCompany by remember { mutableStateOf(false) }
    var showPrice by remember { mutableStateOf(false) }
    var useWholesalePrice by remember { mutableStateOf(false) }
    var useSecondaryCurrency by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }

    val widthMm = (widthText.toIntOrNull() ?: settings.labelWidthMm).coerceIn(20, 110)
    val heightMm = (heightText.toIntOrNull() ?: settings.labelHeightMm).coerceIn(15, 100)
    val gapMm = (gapText.toIntOrNull() ?: settings.labelGapMm).coerceIn(1, 10)
    val safeTextScale = textScale.coerceIn(0.65f, 1.60f)
    val textScalePct = kotlin.math.round(safeTextScale * 100f).toInt()

    val selectedBasePrice = if (useWholesalePrice && product.wholesalePrice > 0.0) product.wholesalePrice else product.salePrice
    val displayPrice = remember(selectedBasePrice, useSecondaryCurrency, settings) {
        if (useSecondaryCurrency) {
            val secAmt = AccountingCalculator.fromBaseCurrency(
                selectedBasePrice,
                settings.secondaryCurrency,
                settings.baseCurrency,
                settings.exchangeRate
            )
            Formatters.formatMoney(secAmt, settings.secondaryCurrency)
        } else {
            Formatters.formatMoney(selectedBasePrice, settings.baseCurrency)
        }
    }

    val copies = copiesText.toIntOrNull()?.coerceIn(1, 200) ?: 1
    val spec = TsplLabelSpec(
        widthMm = widthMm,
        heightMm = heightMm,
        gapMm = gapMm,
        density = settings.labelDensity.coerceIn(1, 15),
        copies = copies,
        showCompanyName = showCompany,
        showPrice = showPrice,
        textScale = safeTextScale
    )

    val isVectorPdf = activeAlgorithm == LabelPrintAlgorithm.VECTOR_PDF

    val tsplRendered = remember(product.id, product.name, product.sku, displayPrice, spec, isVectorPdf) {
        if (!isVectorPdf) {
            TsplLabelRenderer.renderProductLabel(
                companyName = settings.companyName,
                productName = product.name,
                rawSku = product.sku,
                productId = product.id,
                priceFormatted = displayPrice,
                spec = spec
            )
        } else null
    }

    val vectorRendered = remember(product.id, product.name, product.sku, displayPrice, spec, isVectorPdf) {
        if (isVectorPdf) {
            VectorLabelPdfExporter.renderProductVectorLabel(
                context = context,
                companyName = settings.companyName,
                productName = product.name,
                rawSku = product.sku,
                productId = product.id,
                priceFormatted = displayPrice,
                spec = spec
            )
        } else null
    }

    val previewBmp = vectorRendered?.previewBitmap ?: tsplRendered?.previewBitmap
    val barcodeCode = vectorRendered?.barcodeCode ?: tsplRendered?.barcodeCode ?: product.sku

    AlertDialog(
        onDismissRequest = { if (!isPrinting) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(
                    if (isVectorPdf) Icons.Default.PictureAsPdf else Icons.Default.QrCode2,
                    contentDescription = null,
                    tint = if (isVectorPdf) InfoBlue else EmeraldPrimary
                )
                Text("طباعة ملصق باركود احترافي", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Algorithm Switcher (TSPL vs Vector PDF)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val options = listOf(
                        Triple(LabelPrintAlgorithm.TSPL, "TSPL خام", Icons.Default.Memory),
                        Triple(LabelPrintAlgorithm.VECTOR_PDF, "PDF متجهي", Icons.Default.PictureAsPdf)
                    )
                    options.forEach { (algoKey, label, icon) ->
                        val selected = activeAlgorithm == algoKey
                        val accent = if (algoKey == LabelPrintAlgorithm.VECTOR_PDF) InfoBlue else EmeraldDeep
                        Surface(
                            shape = RoundedCornerShape(11.dp),
                            color = if (selected) accent else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .clickable { activeAlgorithm = algoKey }
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    icon,
                                    contentDescription = null,
                                    tint = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                // Live Preview Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "معاينة (${widthMm}×${heightMm} مم • ${LabelPrintAlgorithm.shortBadgeAr(activeAlgorithm)})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = (if (isVectorPdf) InfoBlue else EmeraldPrimary).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                Icons.Default.CenterFocusStrong,
                                contentDescription = null,
                                tint = if (isVectorPdf) InfoBlue else EmeraldPrimary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                "منتصف تام 100%",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isVectorPdf) InfoBlue else EmeraldPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (previewBmp != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFE2E8F0))
                            .padding(10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            bitmap = previewBmp.asImageBitmap(),
                            contentDescription = "معاينة ملصق الباركود",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 105.dp, max = 165.dp)
                        )
                    }
                }

                Text(
                    text = if (vectorRendered != null) {
                        "Code128: ${vectorRendered.barcodeCode} | نص ${textScalePct}% | ${vectorRendered.pageWidthPt}×${vectorRendered.pageHeightPt} pt | توسيط تام"
                    } else if (tsplRendered != null) {
                        "Code128: ${tsplRendered.barcodeCode} | نص ${textScalePct}% | TSPL نقطي موحّد (${tsplRendered.tsplBytes.size} بايت)"
                    } else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Manual Width x Height x Gap (mm) Controls
                Text("ضبط حجم الملصق يدوياً (بالمليمتر mm):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { if (it.length <= 3) widthText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("العرض mm") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { if (it.length <= 3) heightText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("الطول mm") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = gapText,
                        onValueChange = { if (it.length <= 2) gapText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("فراغ mm") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.85f)
                    )
                }

                // Quick Preset Label Sizes
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(TsplLabelRenderer.presetSizes) { (w, h) ->
                        FilterChip(
                            selected = widthMm == w && heightMm == h,
                            onClick = {
                                widthText = w.toString()
                                heightText = h.toString()
                            },
                            label = { Text("${w}×${h}") }
                        )
                    }
                }

                // Text Size Control (Slider + Quick Presets)
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "حجم النص على الملصق",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = EmeraldPrimary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    "${textScalePct}%",
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldDeep
                                )
                            }
                        }
                        Slider(
                            value = safeTextScale,
                            onValueChange = { textScale = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.65f, 1.60f) },
                            valueRange = 0.65f..1.60f,
                            steps = 18
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val textPresets = listOf(
                                0.80f to "صغير 80%",
                                1.00f to "متوسط 100%",
                                1.25f to "كبير 125%",
                                1.50f to "أكبر 150%"
                            )
                            items(textPresets) { (presetVal, presetLabel) ->
                                FilterChip(
                                    selected = kotlin.math.abs(safeTextScale - presetVal) < 0.03f,
                                    onClick = { textScale = presetVal },
                                    label = { Text(presetLabel, style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }
                }

                val hasPrefDiff = widthMm != settings.labelWidthMm ||
                    heightMm != settings.labelHeightMm ||
                    gapMm != settings.labelGapMm ||
                    activeAlgorithm != LabelPrintAlgorithm.normalize(settings.labelPrintAlgorithm) ||
                    kotlin.math.abs(safeTextScale - settings.labelTextScale.coerceIn(0.65f, 1.60f)) > 0.02f

                if (onSaveDefaultSize != null && hasPrefDiff) {
                    OutlinedButton(
                        onClick = { onSaveDefaultSize(widthMm, heightMm, gapMm, activeAlgorithm, safeTextScale) },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "تثبيت (${widthMm}×${heightMm} مم • نص ${textScalePct}% • ${LabelPrintAlgorithm.shortBadgeAr(activeAlgorithm)}) كافتراضي",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                // Copies
                OutlinedTextField(
                    value = copiesText,
                    onValueChange = { if (it.length <= 3) copiesText = it.filter { ch -> ch.isDigit() } },
                    label = { Text("عدد النسخ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Locked OFF by default unless user explicitly unlocks/enables them
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إظهار اسم المحل / الشركة", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (showCompany) "مفعّل لهذا الملصق" else "مقفول افتراضياً",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = showCompany, onCheckedChange = { showCompany = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("إظهار السعر على الملصق", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Text(
                            if (showPrice) "مفعّل: $displayPrice" else "مقفول افتراضياً",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = showPrice, onCheckedChange = { showPrice = it })
                }
                if (showPrice) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            selected = !useSecondaryCurrency,
                            onClick = { useSecondaryCurrency = false },
                            label = { Text(settings.baseCurrency) }
                        )
                        FilterChip(
                            selected = useSecondaryCurrency,
                            onClick = { useSecondaryCurrency = true },
                            label = { Text(settings.secondaryCurrency) }
                        )
                        if (product.wholesalePrice > 0.0) {
                            FilterChip(selected = !useWholesalePrice, onClick = { useWholesalePrice = false }, label = { Text("مفرد") })
                            FilterChip(selected = useWholesalePrice, onClick = { useWholesalePrice = true }, label = { Text("جملة") })
                        }
                    }
                }

                // Direct Android System Print / Share action strip when in Vector PDF mode
                if (isVectorPdf) {
                    FilledTonalButton(
                        enabled = !isPrinting,
                        onClick = {
                            runCatching {
                                val (multiPagePdf, _) = VectorLabelPdfExporter.generateVectorLabelPdfFile(
                                    context = context,
                                    companyName = settings.companyName,
                                    productName = product.name,
                                    rawSku = product.sku,
                                    productId = product.id,
                                    priceFormatted = displayPrice,
                                    spec = spec,
                                    pageCopies = copies
                                )
                                AndroidSystemPrintHelper.printVectorLabelPdf(
                                    context = context,
                                    pdfFile = multiPagePdf,
                                    jobTitle = "Label_${barcodeCode}_${widthMm}x${heightMm}mm",
                                    widthMm = widthMm,
                                    heightMm = heightMm
                                ).getOrThrow()
                            }.onFailure { onMessage("تعذرت الطباعة المباشرة من أندرويد: ${it.message}") }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("طباعة مباشرة من أندرويد (Wi-Fi / OTG PDF متجهي)", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (settings.bridgeHost.isBlank()) {
                    Text(
                        if (isVectorPdf) "يمكنك الطباعة مباشرة من أندرويد بالأعلى أو مشاركة ملف الـ PDF المتجهي، أو ربط جسر ويندوز 7 من الإعدادات."
                        else "تنبيه: لم يتم ضبط عنوان جسر ويندوز 7 بعد. اذهب إلى الإعدادات ← الطباعة والملصقات، أو بدّل إلى «PDF متجهي» للطباعة المباشرة من أندرويد.",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isVectorPdf) InfoBlue else MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        "الجسر: ${settings.bridgeHost}:${settings.bridgePort} | الطابعة: ${settings.defaultTsplPrinter.ifBlank { "الافتراضية" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = EmeraldPrimary
                    )
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = !isPrinting,
                    onClick = {
                        runCatching {
                            if (isVectorPdf) {
                                val (multiPdf, _) = VectorLabelPdfExporter.generateVectorLabelPdfFile(
                                    context = context,
                                    companyName = settings.companyName,
                                    productName = product.name,
                                    rawSku = product.sku,
                                    productId = product.id,
                                    priceFormatted = displayPrice,
                                    spec = spec,
                                    pageCopies = copies
                                )
                                ShareHelper.shareFile(context, multiPdf, "application/pdf", "مشاركة ملصق الباركود PDF متجهي")
                            } else if (tsplRendered != null) {
                                val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                                val f = File(dir, "Label_${tsplRendered.barcodeCode}_${widthMm}x${heightMm}_${Formatters.fileTimestamp()}.tspl")
                                f.writeBytes(tsplRendered.tsplBytes)
                                ShareHelper.shareFile(context, f, "application/octet-stream", "مشاركة ملف TSPL الخام")
                            }
                        }.onFailure { onMessage("تعذر تصدير الملصق: ${it.message}") }
                    }
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isVectorPdf) "PDF" else "TSPL")
                }

                Button(
                    enabled = !isPrinting && settings.bridgeHost.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = if (isVectorPdf) InfoBlue else EmeraldDeep),
                    onClick = {
                        isPrinting = true
                        scope.launch {
                            val result = if (isVectorPdf && vectorRendered != null) {
                                PrintBridgeClient.printVectorLabelPdfViaBridge(
                                    host = settings.bridgeHost,
                                    port = settings.bridgePort,
                                    token = settings.bridgeToken,
                                    printerName = settings.defaultTsplPrinter,
                                    title = "VectorLabel ${product.name} ($barcodeCode)",
                                    vectorPdfFile = vectorRendered.pdfFile,
                                    widthMm = widthMm,
                                    heightMm = heightMm,
                                    copies = copies,
                                    archivePdf = settings.bridgeArchivePdf
                                )
                            } else if (tsplRendered != null) {
                                PrintBridgeClient.printTsplRawViaBridge(
                                    host = settings.bridgeHost,
                                    port = settings.bridgePort,
                                    token = settings.bridgeToken,
                                    printerName = settings.defaultTsplPrinter,
                                    title = "Barcode ${product.name} ($barcodeCode)",
                                    tsplBytes = tsplRendered.tsplBytes
                                )
                            } else {
                                Result.failure(IllegalStateException("الملصق غير جاهز"))
                            }

                            result.onSuccess { msg ->
                                onMessage("$msg ($copies نسخة • ${widthMm}×${heightMm} مم)")
                                onDismiss()
                            }.onFailure { err ->
                                onMessage(err.message ?: "تعذرت الطباعة عبر الجسر")
                            }
                            isPrinting = false
                        }
                    }
                ) {
                    if (isPrinting) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (isVectorPdf) "طباعة PDF متجهي" else "طباعة TSPL")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isPrinting, onClick = onDismiss) { Text("إغلاق") }
        }
    )
}
