package com.almizan.accounting.ui.screens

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
    var stockText by remember {
        mutableStateOf(existing?.stockQuantity?.let { Formatters.formatNumber(it).replace(",", "") } ?: "0")
    }
    var minStockText by remember {
        mutableStateOf(existing?.minStockLevel?.let { Formatters.formatNumber(it).replace(",", "") } ?: "5")
    }

    var showScanner by remember { mutableStateOf(false) }
    var showQuickImporterDialog by remember { mutableStateOf(false) }

    val costVal = costText.toDoubleOrNull() ?: 0.0
    val wholesaleVal = wholesaleText.toDoubleOrNull() ?: 0.0
    val retailVal = retailText.toDoubleOrNull() ?: 0.0
    val wholesaleProfit = AccountingCalculator.round2(wholesaleVal - costVal)
    val retailProfit = AccountingCalculator.round2(retailVal - costVal)
    val wholesaleMargin = AccountingCalculator.calculateProfitMarginPercent(costVal, wholesaleVal)
    val retailMargin = AccountingCalculator.calculateProfitMarginPercent(costVal, retailVal)

    val barcodePreview = remember(sku) {
        if (sku.isNotBlank()) QrCodeGenerator.generateCode128Bitmap(sku, 540, 96) else null
    }

    val quickCategories = listOf("عام", "حواسيب", "إلكترونيات", "موبايلات", "ملابس", "مواد غذائية", "أجهزة منزلية", "عطور وتجميل", "قطع غيار")
    val quickUnits = listOf("قطعة", "كرتون", "درزن", "جهاز", "طقم", "علبة", "كغم", "متر")

    fun buildProduct(): ProductEntity? {
        if (name.isBlank()) {
            viewModel.emitMessage("يرجى إدخال اسم المنتج")
            return null
        }
        val finalSku = sku.trim().ifBlank { AccountingCalculator.generateNextSerialBarcode(state.products.map { it.sku }) }
        val resolvedWholesale = if (wholesaleVal > 0.0) wholesaleVal else retailVal
        return (existing ?: ProductEntity(name = name.trim())).copy(
            sku = finalSku,
            name = name.trim(),
            category = category.trim().ifBlank { "عام" },
            unit = unit.trim().ifBlank { "قطعة" },
            purchasePrice = costVal,
            wholesalePrice = resolvedWholesale,
            salePrice = retailVal,
            importerId = selectedImporter?.id,
            importerName = selectedImporter?.name ?: "",
            importCostUsd = costUsdText.toDoubleOrNull() ?: 0.0,
            stockQuantity = if (existing == null) (stockText.toDoubleOrNull() ?: 0.0) else existing.stockQuantity,
            minStockLevel = minStockText.toDoubleOrNull() ?: 5.0,
            imagePath1 = imagePath1,
            imagePath2 = imagePath2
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

                    // Category & Quick Chips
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
                    }

                    // Unit & Quick Chips
                    OutlinedTextField(
                        value = unit,
                        onValueChange = { unit = it },
                        label = { Text("الوحدة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(quickUnits) { u ->
                            FilterChip(selected = unit == u, onClick = { unit = u }, label = { Text(u) })
                        }
                    }
                }
            }

            // Card 1B: Product Photo Studio (1 or 2 high-clarity photos with full-screen zoom)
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

                    // Optional USD quick cost converter into base currency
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
                            label = { Text("سعر الاستيراد بالـ $secCur (يحسب السعر علينا تلقائياً بسعر ${Formatters.formatNumber(rate)})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            leadingIcon = { Icon(Icons.Default.AttachMoney, contentDescription = null, tint = GoldAccent) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // Card 3: 3-Tier Smart Pricing (Cost / Wholesale / Retail)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Sell, contentDescription = null, tint = ProfitGreen)
                        Text("التسعير الذكي (علينا / جملة / مفرد)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }

                    // 1. السعر علينا (Cost Price)
                    OutlinedTextField(
                        value = costText,
                        onValueChange = { costText = it },
                        label = { Text("السعر علينا / سعر الشراء ($baseCur) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()

                    // 2. سعر البيع بالجملة (Wholesale)
                    OutlinedTextField(
                        value = wholesaleText,
                        onValueChange = { wholesaleText = it },
                        label = { Text("سعر البيع بالجملة ($baseCur)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (costVal > 0.0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(10, 15, 20).forEach { pct ->
                                    AssistChip(
                                        onClick = {
                                            val calc = AccountingCalculator.round2(costVal * (1.0 + pct / 100.0))
                                            wholesaleText = Formatters.formatNumber(calc).replace(",", "")
                                        },
                                        label = { Text("+$pct%") }
                                    )
                                }
                            }
                            if (wholesaleVal > 0.0) {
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
                        label = { Text("سعر البيع بالمفرد ($baseCur) *") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (costVal > 0.0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(20, 30, 50).forEach { pct ->
                                    AssistChip(
                                        onClick = {
                                            val calc = AccountingCalculator.round2(costVal * (1.0 + pct / 100.0))
                                            retailText = Formatters.formatNumber(calc).replace(",", "")
                                        },
                                        label = { Text("+$pct%") }
                                    )
                                }
                            }
                            if (retailVal > 0.0) {
                                StatusBadge(
                                    text = if (retailProfit >= 0) "ربح ${Formatters.formatCompactMoney(retailProfit, baseCur)} ($retailMargin%)" else "أقل من التكلفة!",
                                    color = if (retailProfit >= 0) ProfitGreen else LossRed
                                )
                            }
                        }
                    }
                }
            }

            // Card 4: Stock & Alerts
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface), elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("المخزون وحد التنبيه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (existing == null) {
                            OutlinedTextField(
                                value = stockText,
                                onValueChange = { stockText = it },
                                label = { Text("الكمية الافتتاحية") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = minStockText,
                            onValueChange = { minStockText = it },
                            label = { Text("حد التنبيه المنخفض") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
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
}
