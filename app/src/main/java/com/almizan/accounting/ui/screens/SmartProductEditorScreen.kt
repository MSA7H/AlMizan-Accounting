package com.almizan.accounting.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.ContactEntity
import com.almizan.accounting.data.local.entity.ContactType
import com.almizan.accounting.data.local.entity.ProductEntity
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.domain.UnitPackHelper
import com.almizan.accounting.ui.components.BarcodeScannerDialog
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.ProductPhotoStudioCard
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters
import com.almizan.accounting.util.QrCodeGenerator

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmartProductEditorScreen(
    existing: ProductEntity?,
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit,
    onSavedAndPrintBarcode: (ProductEntity) -> Unit
) {
    BackHandler { onBack() }

    val baseCur = state.settings.baseCurrency
    val secCur = state.settings.secondaryCurrency
    val rate = state.settings.exchangeRate

    val importersAndSuppliers = remember(state.contacts) {
        state.contacts.filter { ContactType.isVendor(it.type) }
            .sortedBy { if (it.type == ContactType.IMPORTER) 0 else 1 }
    }

    val initialAutoSku = remember(existing, state.products) {
        existing?.sku?.ifBlank { AccountingCalculator.generateNextSerialBarcode(state.products.map { it.sku }) }
            ?: AccountingCalculator.generateNextSerialBarcode(state.products.map { it.sku })
    }

    var name by remember { mutableStateOf(existing?.name ?: "") }
    var sku by remember { mutableStateOf(initialAutoSku) }
    var category by remember { mutableStateOf(existing?.category ?: "عام") }
    var unit by remember { mutableStateOf(existing?.unit ?: "قطعة") }
    var imagePath1 by remember { mutableStateOf(existing?.imagePath1 ?: "") }
    var imagePath2 by remember { mutableStateOf(existing?.imagePath2 ?: "") }

    // 3-Level Packaging Hierarchy (Base -> Mid -> Large)
    var enableMidUnit by remember { mutableStateOf((existing?.midUnitFactor ?: 0.0) > 1.0 && !existing?.midUnitName.isNullOrBlank()) }
    var midUnitName by remember { mutableStateOf(existing?.midUnitName?.ifBlank { "درزن" } ?: "درزن") }
    var midUnitFactorText by remember {
        mutableStateOf(
            existing?.midUnitFactor?.takeIf { it > 1.0 }?.let { Formatters.formatNumber(it).replace(",", "") } ?: "12"
        )
    }

    var enableLargeUnit by remember { mutableStateOf((existing?.largeUnitFactor ?: 0.0) > 1.0 && !existing?.largeUnitName.isNullOrBlank()) }
    var largeUnitName by remember { mutableStateOf(existing?.largeUnitName?.ifBlank { "كارتون" } ?: "كارتون") }
    var largeRelativeToMid by remember {
        mutableStateOf(
            if (existing != null && existing.largeUnitFactor > 1.0) {
                existing.largeUnitContainsMid > 0.0 && existing.midUnitFactor > 1.0
            } else true
        )
    }
    var largeRatioText by remember {
        mutableStateOf(
            when {
                existing == null -> "25"
                existing.largeUnitContainsMid > 0.0 -> Formatters.formatNumber(existing.largeUnitContainsMid).replace(",", "")
                existing.largeUnitFactor > 1.0 -> Formatters.formatNumber(existing.largeUnitFactor).replace(",", "")
                else -> "25"
            }
        )
    }

    val resolvedMidName = if (enableMidUnit) midUnitName.trim() else ""
    val resolvedMidFactor = if (enableMidUnit) (midUnitFactorText.toDoubleOrNull()?.takeIf { it > 1.0 } ?: 0.0) else 0.0
    val resolvedLargeName = if (enableLargeUnit) largeUnitName.trim() else ""
    val largeRatioVal = largeRatioText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
    val resolvedLargeContainsMid = if (enableLargeUnit && enableMidUnit && largeRelativeToMid && resolvedMidFactor > 1.0) largeRatioVal else 0.0
    val resolvedLargeFactor = if (enableLargeUnit) {
        UnitPackHelper.computeLargeFactor(
            ratioInput = largeRatioVal,
            relativeToMid = enableMidUnit && largeRelativeToMid && resolvedMidFactor > 1.0,
            midFactor = resolvedMidFactor
        )
    } else 0.0

    val previewPackProduct = ProductEntity(
        name = name.ifBlank { "منتج" },
        unit = unit.trim().ifBlank { "قطعة" },
        midUnitName = resolvedMidName,
        midUnitFactor = resolvedMidFactor,
        largeUnitName = resolvedLargeName,
        largeUnitFactor = resolvedLargeFactor,
        largeUnitContainsMid = resolvedLargeContainsMid
    )

    // Price Entry Basis: 0 = Base Unit (قطعة), 1 = Mid Unit (درزن), 2 = Large Unit (كارتون)
    var priceEntryLevel by remember { mutableStateOf(0) }
    LaunchedEffect(resolvedMidFactor, resolvedLargeFactor) {
        if (priceEntryLevel == 1 && resolvedMidFactor <= 1.0) priceEntryLevel = 0
        if (priceEntryLevel == 2 && resolvedLargeFactor <= 1.0) priceEntryLevel = 0
    }
    val activePriceFactor = when (priceEntryLevel) {
        1 -> resolvedMidFactor.takeIf { it > 1.0 } ?: 1.0
        2 -> resolvedLargeFactor.takeIf { it > 1.0 } ?: 1.0
        else -> 1.0
    }
    val activePriceUnitLabel = when (priceEntryLevel) {
        1 -> resolvedMidName.ifBlank { unit }
        2 -> resolvedLargeName.ifBlank { unit }
        else -> unit.trim().ifBlank { "قطعة" }
    }

    var selectedImporter by remember(importersAndSuppliers) {
        mutableStateOf(
            existing?.importerId?.let { id -> importersAndSuppliers.find { it.id == id } }
        )
    }

    var costUsdText by remember {
        mutableStateOf(
            existing?.importCostUsd?.takeIf { it > 0.0 }?.let { Formatters.formatNumber(it).replace(",", "") } ?: ""
        )
    }
    var costText by remember {
        mutableStateOf(
            existing?.purchasePrice?.takeIf { it > 0.0 }?.let { Formatters.formatNumber(it).replace(",", "") } ?: ""
        )
    }
    var wholesaleText by remember {
        mutableStateOf(
            existing?.wholesalePrice?.takeIf { it > 0.0 }?.let { Formatters.formatNumber(it).replace(",", "") } ?: ""
        )
    }
    var retailText by remember {
        mutableStateOf(
            existing?.salePrice?.takeIf { it > 0.0 }?.let { Formatters.formatNumber(it).replace(",", "") } ?: ""
        )
    }

    // Opening Stock (supports direct mixed-unit entry: Large + Mid + Base)
    var openLargeStockText by remember { mutableStateOf("0") }
    var openMidStockText by remember { mutableStateOf("0") }
    var openBaseStockText by remember {
        mutableStateOf(existing?.stockQuantity?.let { Formatters.formatNumber(it).replace(",", "") } ?: "0")
    }
    var minStockText by remember {
        mutableStateOf(existing?.minStockLevel?.let { Formatters.formatNumber(it).replace(",", "") } ?: "5")
    }

    var showScanner by remember { mutableStateOf(false) }
    var showQuickImporterDialog by remember { mutableStateOf(false) }

    // Switch price entry unit smoothly while preserving exact per-base-unit prices!
    fun switchPriceEntryLevel(newLevel: Int) {
        if (newLevel == priceEntryLevel) return
        val oldFactor = activePriceFactor
        val newFactor = when (newLevel) {
            1 -> resolvedMidFactor.takeIf { it > 1.0 } ?: 1.0
            2 -> resolvedLargeFactor.takeIf { it > 1.0 } ?: 1.0
            else -> 1.0
        }
        fun rescale(txt: String): String {
            val v = txt.toDoubleOrNull() ?: return txt
            if (v <= 0.0) return txt
            val baseVal = v / oldFactor
            val scaled = AccountingCalculator.round2(baseVal * newFactor)
            return Formatters.formatNumber(scaled).replace(",", "")
        }
        costText = rescale(costText)
        wholesaleText = rescale(wholesaleText)
        retailText = rescale(retailText)
        priceEntryLevel = newLevel
    }

    val enteredCost = costText.toDoubleOrNull() ?: 0.0
    val enteredWholesale = wholesaleText.toDoubleOrNull() ?: 0.0
    val enteredRetail = retailText.toDoubleOrNull() ?: 0.0

    val costPerBase = if (activePriceFactor > 0.0) AccountingCalculator.round2(enteredCost / activePriceFactor) else enteredCost
    val wholesalePerBase = if (activePriceFactor > 0.0) AccountingCalculator.round2(enteredWholesale / activePriceFactor) else enteredWholesale
    val retailPerBase = if (activePriceFactor > 0.0) AccountingCalculator.round2(enteredRetail / activePriceFactor) else enteredRetail

    val wholesaleProfit = AccountingCalculator.round2(enteredWholesale - enteredCost)
    val retailProfit = AccountingCalculator.round2(enteredRetail - enteredCost)
    val wholesaleMargin = AccountingCalculator.calculateProfitMarginPercent(enteredCost, enteredWholesale)
    val retailMargin = AccountingCalculator.calculateProfitMarginPercent(enteredCost, enteredRetail)

    val computedOpeningStockBase = UnitPackHelper.toBaseQuantity(
        largeCount = openLargeStockText.toDoubleOrNull() ?: 0.0,
        midCount = openMidStockText.toDoubleOrNull() ?: 0.0,
        baseCount = openBaseStockText.toDoubleOrNull() ?: 0.0,
        product = previewPackProduct
    )

    val barcodePreview = remember(sku) {
        if (sku.isNotBlank()) QrCodeGenerator.generateCode128Bitmap(sku, 540, 96) else null
    }

    val quickCategories = remember(state.settings.productCategoriesCsv, existing?.category) {
        val base = com.almizan.accounting.data.local.entity.ProductCategoryHelper.parseCategories(state.settings.productCategoriesCsv)
        val cur = existing?.category?.trim().orEmpty()
        if (cur.isNotBlank() && base.none { it.equals(cur, ignoreCase = true) }) base + cur else base
    }
    var showQuickAddCategoryDialog by remember { mutableStateOf(false) }
    val quickBaseUnits = listOf("قطعة", "علبة", "حبة", "جهاز", "طقم", "كغم", "متر")

    fun buildProduct(): ProductEntity? {
        if (name.isBlank()) {
            viewModel.emitMessage("يرجى إدخال اسم المنتج")
            return null
        }
        val finalSku = sku.trim().ifBlank { AccountingCalculator.generateNextSerialBarcode(state.products.map { it.sku }) }
        val resolvedWholesale = if (wholesalePerBase > 0.0) wholesalePerBase else retailPerBase
        return (existing ?: ProductEntity(name = name.trim())).copy(
            sku = finalSku,
            name = name.trim(),
            category = category.trim().ifBlank { "عام" },
            unit = unit.trim().ifBlank { "قطعة" },
            purchasePrice = costPerBase,
            wholesalePrice = resolvedWholesale,
            salePrice = retailPerBase,
            importerId = selectedImporter?.id,
            importerName = selectedImporter?.name ?: "",
            importCostUsd = costUsdText.toDoubleOrNull() ?: 0.0,
            stockQuantity = if (existing == null) computedOpeningStockBase else existing.stockQuantity,
            minStockLevel = minStockText.toDoubleOrNull() ?: 5.0,
            imagePath1 = imagePath1,
            imagePath2 = imagePath2,
            midUnitName = resolvedMidName,
            midUnitFactor = resolvedMidFactor,
            largeUnitName = resolvedLargeName,
            largeUnitFactor = resolvedLargeFactor,
            largeUnitContainsMid = resolvedLargeContainsMid
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (existing == null) "إضافة منتج ذكي" else "تعديل بيانات المنتج", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Card 1: Smart Barcode & Basic Identity
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, tint = EmeraldPrimary)
                        Text("هوية المنتج والباركود التوليدي", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("اسم المنتج / الصنف *") },
                        leadingIcon = { Icon(Icons.Default.Inventory, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = sku,
                        onValueChange = { sku = it },
                        label = { Text("الباركود التسلسلي (Code 128)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = {
                                val next = AccountingCalculator.generateNextSerialBarcode(
                                    state.products.map { it.sku } + listOf(sku)
                                )
                                sku = next
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("توليد رقم تسلسلي")
                        }
                        OutlinedButton(
                            onClick = { showScanner = true },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("مسح بالكاميرا")
                        }
                    }

                    if (barcodePreview != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.White)
                                .padding(vertical = 8.dp, horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Image(
                                bitmap = barcodePreview.asImageBitmap(),
                                contentDescription = "معاينة الباركود",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().height(54.dp)
                            )
                            Text(sku, style = MaterialTheme.typography.labelSmall, color = Color(0xFF0F172A), fontWeight = FontWeight.Bold)
                        }
                    }

                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("التصنيف") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickCategories) { cat ->
                            FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat) })
                        }
                        item {
                            AssistChip(
                                onClick = { showQuickAddCategoryDialog = true },
                                label = { Text("+ تصنيف جديد") },
                                leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }

            // Card 1B: Multi-Level Packaging / Unit Hierarchy Definition (قطعة -> درزن -> كارتون)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Layers, contentDescription = null, tint = EmeraldPrimary)
                        Text("تعريف نوع الكمية والوحدات (قطعة / درزن / كارتون)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "حدّد الوحدات ونسبة كل وحدة للأخرى (مثال: قطعة = 1، درزن = 12 قطعة، كارتون = 25 درزن) لتفعيل البيع المختلط (مثل: درزن و 4 قطع).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // 1-Tap Quick Packaging Templates
                    Text("قوالب سريعة جاهزة:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(UnitPackHelper.presets) { preset ->
                            AssistChip(
                                onClick = {
                                    unit = preset.baseUnit
                                    enableMidUnit = preset.midUnitFactor > 1.0
                                    if (preset.midUnitName.isNotBlank()) midUnitName = preset.midUnitName
                                    if (preset.midUnitFactor > 1.0) midUnitFactorText = Formatters.formatNumber(preset.midUnitFactor).replace(",", "")
                                    enableLargeUnit = preset.largeUnitFactor > 1.0
                                    if (preset.largeUnitName.isNotBlank()) largeUnitName = preset.largeUnitName
                                    largeRelativeToMid = preset.largeContainsMid > 0.0
                                    if (preset.largeContainsMid > 0.0) {
                                        largeRatioText = Formatters.formatNumber(preset.largeContainsMid).replace(",", "")
                                    } else if (preset.largeUnitFactor > 1.0) {
                                        largeRatioText = Formatters.formatNumber(preset.largeUnitFactor).replace(",", "")
                                    }
                                },
                                label = { Text(preset.labelAr) }
                            )
                        }
                    }

                    // Level 1: Base Unit (= 1)
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("1) الوحدة الأساسية (تساوي 1 دائماً)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickBaseUnits) { u ->
                            FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) })
                        }
                    }

                    HorizontalDivider()

                    // Level 2: Mid Unit (e.g., درزن = 12 قطعة)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("2) وحدة متوسطة (مثال: درزن / باكيت / علبة)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Switch(checked = enableMidUnit, onCheckedChange = { enableMidUnit = it })
                    }
                    if (enableMidUnit) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = midUnitName,
                                onValueChange = { midUnitName = it },
                                label = { Text("اسم الوحدة") },
                                placeholder = { Text("درزن") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = midUnitFactorText,
                                onValueChange = { midUnitFactorText = it },
                                label = { Text("تساوي كم ${unit.ifBlank { "قطعة" }}؟") },
                                placeholder = { Text("12") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("درزن" to "12", "نصف درزن" to "6", "باكيت" to "10", "سيت" to "4", "علبة" to "6")) { (nm, fac) ->
                                AssistChip(
                                    onClick = { midUnitName = nm; midUnitFactorText = fac },
                                    label = { Text("$nm = $fac") }
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    // Level 3: Large Unit (e.g., كارتون = 25 درزن = 300 قطعة)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("3) وحدة كبرى (مثال: كارتون / صندوق / بالة)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Switch(checked = enableLargeUnit, onCheckedChange = { enableLargeUnit = it })
                    }
                    if (enableLargeUnit) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = largeUnitName,
                                onValueChange = { largeUnitName = it },
                                label = { Text("اسم الوحدة الكبرى") },
                                placeholder = { Text("كارتون") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = largeRatioText,
                                onValueChange = { largeRatioText = it },
                                label = {
                                    Text(
                                        if (enableMidUnit && largeRelativeToMid && resolvedMidName.isNotBlank()) "كم $resolvedMidName؟"
                                        else "كم ${unit.ifBlank { "قطعة" }}؟"
                                    )
                                },
                                placeholder = { Text("25") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (enableMidUnit && resolvedMidFactor > 1.0) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("النسبة إلى:", style = MaterialTheme.typography.labelSmall)
                                FilterChip(
                                    selected = largeRelativeToMid,
                                    onClick = { largeRelativeToMid = true },
                                    label = { Text("إلى $resolvedMidName") }
                                )
                                FilterChip(
                                    selected = !largeRelativeToMid,
                                    onClick = { largeRelativeToMid = false },
                                    label = { Text("مباشرة إلى ${unit.ifBlank { "قطعة" }}") }
                                )
                            }
                        }
                    }

                    // Live Conversion Equation Banner
                    val packSummary = UnitPackHelper.formatPackagingSummary(previewPackProduct)
                    if (packSummary.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldLight.copy(alpha = 0.55f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("معادلة تحويل الكميات المفعّلة:", style = MaterialTheme.typography.labelSmall, color = EmeraldDeep, fontWeight = FontWeight.Bold)
                                Text(
                                    "1 ${unit.ifBlank { "قطعة" }} = 1 • $packSummary",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldDeep,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            // Card 1C: Product Photo Studio (1 or 2 high-clarity photos with full-screen zoom)
            ProductPhotoStudioCard(
                imagePath1 = imagePath1,
                imagePath2 = imagePath2,
                productName = name,
                onImage1Change = { imagePath1 = it },
                onImage2Change = { imagePath2 = it },
                onMessage = { viewModel.emitMessage(it) }
            )

            // Card 2: Importer / Source Selection + Import Price
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.LocalShipping, contentDescription = null, tint = InfoBlue)
                            Text("المستورد / مصدر البضاعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        TextButton(onClick = { showQuickImporterDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("مستورد جديد")
                        }
                    }

                    DropdownPickerField(
                        label = "اختر المستورد أو المورد",
                        selectedText = selectedImporter?.let { "${it.name} (${ContactType.labelAr(it.type)})" } ?: "غير محدد (اختياري)",
                        options = listOf<ContactEntity?>(null) + importersAndSuppliers,
                        itemLabel = { c ->
                            c?.let { "${it.name} — ${ContactType.labelAr(it.type)}" } ?: "بدون مستورد محدد"
                        },
                        onSelect = { selectedImporter = it }
                    )

                    if (!baseCur.equals(secCur, ignoreCase = true)) {
                        OutlinedTextField(
                            value = costUsdText,
                            onValueChange = { newUsd ->
                                costUsdText = newUsd
                                val usd = newUsd.toDoubleOrNull()
                                if (usd != null && usd > 0.0) {
                                    val baseCost = AccountingCalculator.toBaseCurrency(usd, secCur, baseCur, rate)
                                    costText = Formatters.formatNumber(baseCost).replace(",", "")
                                }
                            },
                            label = { Text("سعر الاستيراد بالـ $secCur لكل $activePriceUnitLabel (يحول بسعر ${Formatters.formatNumber(rate)})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            leadingIcon = { Icon(Icons.Default.AttachMoney, contentDescription = null, tint = GoldAccent) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Card 3: 3-Tier Smart Pricing (Cost / Wholesale / Retail) with Unit Basis Selector
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Sell, contentDescription = null, tint = ProfitGreen)
                        Text("التسعير الذكي (علينا / جملة / مفرد)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    if (UnitPackHelper.hasPackaging(previewPackProduct)) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("أدخل الأسعار بناءً على:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilterChip(
                                    selected = priceEntryLevel == 0,
                                    onClick = { switchPriceEntryLevel(0) },
                                    label = { Text("1 ${unit.ifBlank { "قطعة" }}") }
                                )
                                if (resolvedMidFactor > 1.0 && resolvedMidName.isNotBlank()) {
                                    FilterChip(
                                        selected = priceEntryLevel == 1,
                                        onClick = { switchPriceEntryLevel(1) },
                                        label = { Text("1 $resolvedMidName (${Formatters.formatNumber(resolvedMidFactor)})") }
                                    )
                                }
                                if (resolvedLargeFactor > 1.0 && resolvedLargeName.isNotBlank()) {
                                    FilterChip(
                                        selected = priceEntryLevel == 2,
                                        onClick = { switchPriceEntryLevel(2) },
                                        label = { Text("1 $resolvedLargeName") }
                                    )
                                }
                            }
                        }
                    }

                    // 1. السعر علينا (Cost Price)
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = { Text("السعر علينا لكل $activePriceUnitLabel ($baseCur) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()

                    // 2. سعر البيع بالجملة (Wholesale)
                    OutlinedTextField(
                        value = wholesaleText,
                        onValueChange = { wholesaleText = it },
                        label = { Text("سعر البيع بالجملة لكل $activePriceUnitLabel ($baseCur)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (enteredCost > 0.0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(10, 15, 20).forEach { pct ->
                                    AssistChip(
                                        onClick = {
                                            val calc = AccountingCalculator.round2(enteredCost * (1.0 + pct / 100.0))
                                            wholesaleText = Formatters.formatNumber(calc).replace(",", "")
                                        },
                                        label = { Text("+$pct%") }
                                    )
                                }
                            }
                            if (enteredWholesale > 0.0) {
                                StatusBadge(
                                    text = if (wholesaleProfit >= 0) "ربح ${Formatters.formatCompactMoney(wholesaleProfit, baseCur)} ($wholesaleMargin%)" else "أقل من التكلفة!",
                                    color = if (wholesaleProfit >= 0) InfoBlue else LossRed
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    // 3. سعر البيع بالمفرد (Retail)
                    OutlinedTextField(
                        value = retailText,
                        onValueChange = { retailText = it },
                        label = { Text("سعر البيع بالمفرد لكل $activePriceUnitLabel ($baseCur) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (enteredCost > 0.0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(20, 30, 50).forEach { pct ->
                                    AssistChip(
                                        onClick = {
                                            val calc = AccountingCalculator.round2(enteredCost * (1.0 + pct / 100.0))
                                            retailText = Formatters.formatNumber(calc).replace(",", "")
                                        },
                                        label = { Text("+$pct%") }
                                    )
                                }
                            }
                            if (enteredRetail > 0.0) {
                                StatusBadge(
                                    text = if (retailProfit >= 0) "ربح ${Formatters.formatCompactMoney(retailProfit, baseCur)} ($retailMargin%)" else "أقل من التكلفة!",
                                    color = if (retailProfit >= 0) ProfitGreen else LossRed
                                )
                            }
                        }
                    }

                    // Live Per-Unit Price Table when packaging is enabled
                    if (UnitPackHelper.hasPackaging(previewPackProduct) && (wholesalePerBase > 0.0 || retailPerBase > 0.0)) {
                        val effectiveW = if (wholesalePerBase > 0.0) wholesalePerBase else retailPerBase
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("ملخص الأسعار المحسوبة تلقائياً:", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                                Text(
                                    "• ${unit.ifBlank { "قطعة" }}: جملة ${Formatters.formatCompactMoney(effectiveW, baseCur)} | مفرد ${Formatters.formatCompactMoney(retailPerBase, baseCur)}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                                if (resolvedMidFactor > 1.0 && resolvedMidName.isNotBlank()) {
                                    Text(
                                        "• $resolvedMidName (${Formatters.formatNumber(resolvedMidFactor)}): جملة ${Formatters.formatCompactMoney(effectiveW * resolvedMidFactor, baseCur)} | مفرد ${Formatters.formatCompactMoney(retailPerBase * resolvedMidFactor, baseCur)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = InfoBlue,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (resolvedLargeFactor > 1.0 && resolvedLargeName.isNotBlank()) {
                                    Text(
                                        "• $resolvedLargeName (${Formatters.formatNumber(resolvedLargeFactor)}): جملة ${Formatters.formatCompactMoney(effectiveW * resolvedLargeFactor, baseCur)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldDeep,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 4: Stock & Alerts (supports Mixed-Unit Opening Stock!)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("المخزون وحد التنبيه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (existing == null) {
                        if (UnitPackHelper.hasPackaging(previewPackProduct)) {
                            Text("الكمية الافتتاحية (يمكنك إدخالها بالكارتون والدرزن والقطعة معاً):", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (resolvedLargeFactor > 1.0 && resolvedLargeName.isNotBlank()) {
                                    OutlinedTextField(
                                        value = openLargeStockText,
                                        onValueChange = { openLargeStockText = it },
                                        label = { Text(resolvedLargeName) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (resolvedMidFactor > 1.0 && resolvedMidName.isNotBlank()) {
                                    OutlinedTextField(
                                        value = openMidStockText,
                                        onValueChange = { openMidStockText = it },
                                        label = { Text(resolvedMidName) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                OutlinedTextField(
                                    value = openBaseStockText,
                                    onValueChange = { openBaseStockText = it },
                                    label = { Text(unit.ifBlank { "قطعة" }) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Text(
                                "إجمالي المخزون الافتتاحي: ${UnitPackHelper.formatMixedQuantityAr(computedOpeningStockBase, previewPackProduct, includeBaseTotalIfPacked = true)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        } else {
                            OutlinedTextField(
                                value = openBaseStockText,
                                onValueChange = { openBaseStockText = it },
                                label = { Text("الكمية الافتتاحية (${unit.ifBlank { "قطعة" }})") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    OutlinedTextField(
                        value = minStockText,
                        onValueChange = { minStockText = it },
                        label = { Text("حد التنبيه المنخفض (بالـ ${unit.ifBlank { "قطعة" }})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Action Buttons
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val prod = buildProduct() ?: return@Button
                        viewModel.saveProduct(prod) { onBack() }
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                ) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("حفظ المنتج", fontWeight = FontWeight.Bold)
                }
                OutlinedButton(
                    onClick = {
                        val prod = buildProduct() ?: return@OutlinedButton
                        viewModel.saveProduct(prod) { saved ->
                            onSavedAndPrintBarcode(saved)
                        }
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("حفظ + باركود TSPL", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }

    if (showScanner) {
        BarcodeScannerDialog(
            title = "مسح باركود المنتج",
            continuousMode = false,
            onBarcodeScanned = { scanned -> sku = scanned },
            onDismiss = { showScanner = false }
        )
    }

    if (showQuickImporterDialog) {
        var impName by remember { mutableStateOf("") }
        var impPhone by remember { mutableStateOf("") }
        var impAddress by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showQuickImporterDialog = false },
            title = { Text("إضافة مستورد جديد بسرعة", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = impName, onValueChange = { impName = it }, label = { Text("اسم المستورد / الشركة *") }, singleLine = true)
                    OutlinedTextField(value = impPhone, onValueChange = { impPhone = it }, label = { Text("رقم الهاتف / واتساب") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
                    OutlinedTextField(value = impAddress, onValueChange = { impAddress = it }, label = { Text("بلد أو عنوان الاستيراد (دبي / الصين / بغداد...)") }, singleLine = true)
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (impName.isBlank()) return@Button
                    viewModel.saveContact(
                        ContactEntity(
                            name = impName.trim(),
                            type = ContactType.IMPORTER,
                            phone = impPhone.trim(),
                            address = impAddress.trim()
                        )
                    ) { saved ->
                        selectedImporter = saved
                        showQuickImporterDialog = false
                    }
                }) { Text("حفظ واختيار") }
            },
            dismissButton = { TextButton(onClick = { showQuickImporterDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showQuickAddCategoryDialog) {
        var newCatName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showQuickAddCategoryDialog = false },
            title = { Text("إضافة تصنيف منتج جديد", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "سيتم حفظ التصنيف الجديد في الإعدادات ومزامنته ليظهر في فلاتر المخزون وإضافة المنتجات.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = newCatName,
                        onValueChange = { newCatName = it },
                        label = { Text("اسم التصنيف (مثال: كماليات، أجهزة منزلية...)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleaned = newCatName.trim()
                        if (cleaned.isNotEmpty()) {
                            viewModel.addProductCategory(cleaned) { added ->
                                category = added
                                showQuickAddCategoryDialog = false
                            }
                        }
                    },
                    enabled = newCatName.isNotBlank()
                ) { Text("حفظ واختيار") }
            },
            dismissButton = {
                TextButton(onClick = { showQuickAddCategoryDialog = false }) { Text("إلغاء") }
            }
        )
    }
}
