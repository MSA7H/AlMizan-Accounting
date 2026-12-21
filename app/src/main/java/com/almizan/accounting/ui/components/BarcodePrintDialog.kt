package com.almizan.accounting.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import com.almizan.accounting.data.local.entity.ProductEntity
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.theme.EmeraldDeep
import com.almizan.accounting.ui.theme.EmeraldPrimary
import com.almizan.accounting.util.*
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun BarcodePrintDialog(
    product: ProductEntity,
    settings: CompanySettingsEntity,
    initialCopies: Int = 1,
    onSaveDefaultSize: ((widthMm: Int, heightMm: Int, gapMm: Int) -> Unit)? = null,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var widthText by remember { mutableStateOf(settings.labelWidthMm.coerceIn(20, 110).toString()) }
    var heightText by remember { mutableStateOf(settings.labelHeightMm.coerceIn(15, 100).toString()) }
    var gapText by remember { mutableStateOf(settings.labelGapMm.coerceIn(1, 10).toString()) }
    var copiesText by remember { mutableStateOf(initialCopies.coerceAtLeast(1).toString()) }
    var showCompany by remember { mutableStateOf(true) }
    var showPrice by remember { mutableStateOf(true) }
    var useWholesalePrice by remember { mutableStateOf(false) }
    var useSecondaryCurrency by remember { mutableStateOf(false) }
    var isPrinting by remember { mutableStateOf(false) }

    val widthMm = (widthText.toIntOrNull() ?: settings.labelWidthMm).coerceIn(20, 110)
    val heightMm = (heightText.toIntOrNull() ?: settings.labelHeightMm).coerceIn(15, 100)
    val gapMm = (gapText.toIntOrNull() ?: settings.labelGapMm).coerceIn(1, 10)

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
        showPrice = showPrice
    )

    val rendered = remember(product.id, product.name, product.sku, displayPrice, spec) {
        TsplLabelRenderer.renderProductLabel(
            companyName = settings.companyName,
            productName = product.name,
            rawSku = product.sku,
            productId = product.id,
            priceFormatted = displayPrice,
            spec = spec
        )
    }

    AlertDialog(
        onDismissRequest = { if (!isPrinting) onDismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.QrCode2, contentDescription = null, tint = EmeraldPrimary)
                Text("طباعة ملصق باركود TSPL", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Live Thermal Label Preview
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "معاينة حية (${widthMm}×${heightMm} مم)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Surface(
                        color = EmeraldPrimary.copy(alpha = 0.12f),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.CenterFocusStrong, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(13.dp))
                            Text("توسيط تلقائي", style = MaterialTheme.typography.labelSmall, color = EmeraldPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFE2E8F0))
                        .padding(10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = rendered.previewBitmap.asImageBitmap(),
                        contentDescription = "معاينة ملصق الباركود",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 105.dp, max = 165.dp)
                    )
                }

                Text(
                    "Code128: ${rendered.barcodeCode} | TSPL: ${rendered.tsplBytes.size} بايت | إزاحة التوسيط X=${rendered.barcodeMetrics.barcodeX}",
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
                        placeholder = { Text("50") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { if (it.length <= 3) heightText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("الطول mm") },
                        placeholder = { Text("30") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = gapText,
                        onValueChange = { if (it.length <= 2) gapText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("فراغ mm") },
                        placeholder = { Text("2") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(0.85f)
                    )
                }

                if (onSaveDefaultSize != null && (widthMm != settings.labelWidthMm || heightMm != settings.labelHeightMm || gapMm != settings.labelGapMm)) {
                    OutlinedButton(
                        onClick = { onSaveDefaultSize(widthMm, heightMm, gapMm) },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(vertical = 4.dp, horizontal = 8.dp)
                    ) {
                        Icon(Icons.Default.BookmarkAdded, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("حفظ مقاس ${widthMm}×${heightMm} مم كافتراضي للتطبيق", style = MaterialTheme.typography.labelMedium)
                    }
                }

                // Quick Preset Label Sizes
                Text("مقاسات جاهزة سريعة (مم):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

                // Copies & Price Currency
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = copiesText,
                        onValueChange = { if (it.length <= 3) copiesText = it.filter { ch -> ch.isDigit() } },
                        label = { Text("عدد النسخ") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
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
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("إظهار اسم الشركة", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = showCompany, onCheckedChange = { showCompany = it })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("إظهار السعر", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = showPrice, onCheckedChange = { showPrice = it })
                }
                if (showPrice && product.wholesalePrice > 0.0) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = !useWholesalePrice, onClick = { useWholesalePrice = false }, label = { Text("سعر المفرد") })
                        FilterChip(selected = useWholesalePrice, onClick = { useWholesalePrice = true }, label = { Text("سعر الجملة") })
                    }
                }

                if (settings.bridgeHost.isBlank()) {
                    Text(
                        "تنبيه: لم يتم ضبط عنوان جسر ويندوز 7 بعد. اذهب إلى الإعدادات ← جسر الطباعة للبحث التلقائي، أو صدّر ملف TSPL الخام.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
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
                            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                            val f = File(dir, "Label_${rendered.barcodeCode}_${widthMm}x${heightMm}_${Formatters.fileTimestamp()}.tspl")
                            f.writeBytes(rendered.tsplBytes)
                            ShareHelper.shareFile(context, f, "application/octet-stream", "مشاركة ملف TSPL الخام")
                        }.onFailure { onMessage("تعذر حفظ ملف TSPL: ${it.message}") }
                    }
                ) {
                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ملف TSPL")
                }

                Button(
                    enabled = !isPrinting && settings.bridgeHost.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep),
                    onClick = {
                        isPrinting = true
                        scope.launch {
                            PrintBridgeClient.printTsplRawViaBridge(
                                host = settings.bridgeHost,
                                port = settings.bridgePort,
                                token = settings.bridgeToken,
                                printerName = settings.defaultTsplPrinter,
                                title = "Barcode ${product.name} (${rendered.barcodeCode})",
                                tsplBytes = rendered.tsplBytes
                            ).onSuccess { msg ->
                                onMessage("$msg ($copies ملصق • ${widthMm}×${heightMm} مم)")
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
                    Text("طباعة TSPL")
                }
            }
        },
        dismissButton = {
            TextButton(enabled = !isPrinting, onClick = onDismiss) { Text("إغلاق") }
        }
    )
}
