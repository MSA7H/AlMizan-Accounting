package com.almizan.accounting.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.LabelPrintAlgorithm
import com.almizan.accounting.data.local.entity.ProductEntity
import com.almizan.accounting.data.local.entity.StockMovementType
import com.almizan.accounting.domain.UnitPackHelper
import com.almizan.accounting.ui.components.*
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    state: AppUiState,
    viewModel: AccountingViewModel
) {
    var selectedTab by remember { mutableStateOf(0) } // 0 = Products, 1 = Stock Movements
    var search by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("ALL") }
    var lowStockOnly by remember { mutableStateOf(false) }
    var editorMode by remember { mutableStateOf<Pair<Boolean, ProductEntity?>>(false to null) }
    var adjustingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var barcodeProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var showSearchScanner by remember { mutableStateOf(false) }

    if (editorMode.first) {
        SmartProductEditorScreen(
            existing = editorMode.second,
            state = state,
            viewModel = viewModel,
            onBack = { editorMode = false to null },
            onSavedAndPrintBarcode = { saved ->
                editorMode = false to null
                barcodeProduct = saved
            }
        )
        return
    }

    val baseCur = state.settings.baseCurrency
    val labelAlgoBadge = LabelPrintAlgorithm.shortBadgeAr(state.settings.labelPrintAlgorithm)
    val totalCostVal = remember(state.products) { state.products.sumOf { (it.stockQuantity.coerceAtLeast(0.0)) * it.purchasePrice } }
    val totalRetailVal = remember(state.products) { state.products.sumOf { (it.stockQuantity.coerceAtLeast(0.0)) * it.salePrice } }
    val expectedProfitVal = (totalRetailVal - totalCostVal).coerceAtLeast(0.0)

    val categoryPills = remember(state.products, state.settings.productCategoriesCsv) {
        val grouped = state.products.groupingBy { it.category.trim().ifBlank { "عام" } }.eachCount()
        val managed = com.almizan.accounting.data.local.entity.ProductCategoryHelper.parseCategories(state.settings.productCategoriesCsv)
        val allNames = (managed + grouped.keys).distinct()
        buildList {
            add(CategoryPillItem("ALL", "كل الأصناف", badgeCount = state.products.size))
            allNames.forEach { cat ->
                val cnt = grouped[cat] ?: 0
                if (cnt > 0 || managed.contains(cat)) {
                    add(CategoryPillItem(cat, cat, badgeCount = cnt))
                }
            }
        }
    }

    val filteredProducts = remember(state.products, search, selectedCategory, lowStockOnly) {
        state.products.filter { p ->
            val catOk = selectedCategory == "ALL" || p.category.trim().ifBlank { "عام" } == selectedCategory
            val lowOk = !lowStockOnly || p.stockQuantity <= p.minStockLevel
            val qOk = search.isBlank() ||
                p.name.contains(search, true) ||
                p.sku.contains(search, true) ||
                p.category.contains(search, true) ||
                p.importerName.contains(search, true)
            catOk && lowOk && qOk
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("المخزون والمنتجات والباركود", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = { showSearchScanner = true }) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "بحث بالباركود")
                    }
                }
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                ExtendedFloatingActionButton(
                    onClick = { editorMode = true to null },
                    containerColor = EmeraldDeep,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("إضافة منتج ذكي", fontWeight = FontWeight.Bold) }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // 3-Column Valuation & Margin Summary Strip
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                MetricSummaryStrip(
                    cells = listOf(
                        SummaryMetricCell("رأس المال (علينا)", Formatters.formatCompactMoney(totalCostVal, baseCur), EmeraldPrimary),
                        SummaryMetricCell("القيمة البيعية", Formatters.formatCompactMoney(totalRetailVal, baseCur), InfoBlue),
                        SummaryMetricCell("الربح المتوقع", Formatters.formatCompactMoney(expectedProfitVal, baseCur), ProfitGreen)
                    )
                )
            }

            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("المنتجات (${state.products.size})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("حركة المخزون (${state.stockMovements.size})") })
            }

            if (selectedTab == 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = search,
                        onValueChange = { search = it },
                        placeholder = { Text("بحث بالاسم، الباركود، المستورد...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (search.isNotBlank()) {
                                IconButton(onClick = { search = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "مسح")
                                }
                            } else {
                                IconButton(onClick = { showSearchScanner = true }) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود", tint = EmeraldPrimary)
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = lowStockOnly,
                        onClick = { lowStockOnly = !lowStockOnly },
                        label = { Text("منخفض") },
                        leadingIcon = { Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }

                if (categoryPills.size > 2) {
                    CategoryPillBar(
                        items = categoryPills,
                        selectedKey = selectedCategory,
                        onSelect = { selectedCategory = it },
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }

                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredProducts.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Default.Inventory2,
                                title = "لا توجد أصناف مطابقة",
                                subtitle = "أضف أصنافك مع باركود تسلسلي، اسم المستورد، والسعر علينا والجملة والمفرد.",
                                actionLabel = "إضافة منتج ذكي",
                                onAction = { editorMode = true to null }
                            )
                        }
                    }
                    items(filteredProducts, key = { it.id }) { prod ->
                        val isLow = prod.stockQuantity <= prod.minStockLevel
                        Card(
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, if (isLow) LossRed.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ProductThumbnail(
                                        imagePath1 = prod.imagePath1,
                                        imagePath2 = prod.imagePath2,
                                        productName = prod.name,
                                        size = 58.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${prod.category} ${if (prod.sku.isNotBlank()) "• ${prod.sku}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        val packInfo = UnitPackHelper.formatPackagingSummary(prod)
                                        if (packInfo.isNotBlank()) {
                                            Text(
                                                packInfo,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = EmeraldPrimary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                        if (prod.importerName.isNotBlank()) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                modifier = Modifier.padding(top = 3.dp)
                                            ) {
                                                Icon(Icons.Default.LocalShipping, contentDescription = null, tint = InfoBlue, modifier = Modifier.size(14.dp))
                                                Text(
                                                    "المستورد: ${prod.importerName}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = InfoBlue,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                    StatusBadge(
                                        text = UnitPackHelper.formatMixedQuantityAr(prod.stockQuantity, prod),
                                        color = if (isLow) LossRed else ProfitGreen
                                    )
                                }

                                Spacer(Modifier.height(10.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PriceMiniPill("علينا", Formatters.formatCompactMoney(prod.purchasePrice, baseCur), MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f))
                                    PriceMiniPill("جملة", Formatters.formatCompactMoney(if (prod.wholesalePrice > 0) prod.wholesalePrice else prod.salePrice, baseCur), InfoBlue, Modifier.weight(1f))
                                    PriceMiniPill("مفرد", Formatters.formatCompactMoney(prod.salePrice, baseCur), ProfitGreen, Modifier.weight(1f))
                                }

                                Spacer(Modifier.height(8.dp))
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilledTonalButton(
                                        onClick = { barcodeProduct = prod },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(
                                            if (state.settings.labelPrintAlgorithm == LabelPrintAlgorithm.VECTOR_PDF) Icons.Default.PictureAsPdf else Icons.Default.QrCode2,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(5.dp))
                                        Text("ملصق ($labelAlgoBadge)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = { adjustingProduct = prod }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("جرد")
                                        }
                                        IconButton(onClick = { editorMode = true to prod }) {
                                            Icon(Icons.Default.Edit, contentDescription = "تعديل", tint = InfoBlue)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(80.dp)) }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.stockMovements.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Default.SwapHoriz,
                                title = "لا توجد حركات مخزنية بعد",
                                subtitle = "ستظهر هنا كل عمليات الإدخال والإخراج والتسويات المخزنية تلقائياً."
                            )
                        }
                    }
                    items(state.stockMovements, key = { it.id }) { mv ->
                        val isIn = mv.quantityDelta >= 0
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(13.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(mv.productName, fontWeight = FontWeight.Bold)
                                    Text(
                                        "${StockMovementType.labelAr(mv.type)} • ${mv.referenceNumber} • ${Formatters.formatDate(mv.dateMillis)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (mv.notes.isNotBlank()) {
                                        Text(mv.notes, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                StatusBadge(
                                    text = "${if (isIn) "+" else ""}${Formatters.formatNumber(mv.quantityDelta)}",
                                    color = if (isIn) ProfitGreen else LossRed
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSearchScanner) {
        BarcodeScannerDialog(
            title = "إيجاد منتج بالباركود",
            continuousMode = false,
            onBarcodeScanned = { scanned -> search = scanned },
            onDismiss = { showSearchScanner = false }
        )
    }

    barcodeProduct?.let { prod ->
        BarcodePrintDialog(
            product = prod,
            settings = state.settings,
            initialCopies = 1,
            onSaveDefaultSize = { w, h, g, algo, scale -> viewModel.saveDefaultLabelSize(w, h, g, algo, scale) },
            onDismiss = { barcodeProduct = null },
            onMessage = { viewModel.emitMessage(it) }
        )
    }

    adjustingProduct?.let { prod ->
        var largeDeltaText by remember(prod.id) { mutableStateOf("0") }
        var midDeltaText by remember(prod.id) { mutableStateOf("0") }
        var baseDeltaText by remember(prod.id) { mutableStateOf("") }
        var isIncrease by remember(prod.id) { mutableStateOf(true) }
        var notes by remember(prod.id) { mutableStateOf("") }
        val hasPack = UnitPackHelper.hasPackaging(prod)
        val totalBaseDelta = UnitPackHelper.toBaseQuantity(
            largeCount = largeDeltaText.toDoubleOrNull() ?: 0.0,
            midCount = midDeltaText.toDoubleOrNull() ?: 0.0,
            baseCount = baseDeltaText.toDoubleOrNull() ?: 0.0,
            product = prod
        )

        AlertDialog(
            onDismissRequest = { adjustingProduct = null },
            title = { Text("تسوية جرد: ${prod.name}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "الرصيد الحالي: ${UnitPackHelper.formatMixedQuantityAr(prod.stockQuantity, prod, includeBaseTotalIfPacked = true)}",
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("زيادة (+)") })
                        FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("عجز / تلف (-)") })
                    }
                    if (hasPack) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (UnitPackHelper.hasLargeUnit(prod)) {
                                OutlinedTextField(
                                    value = largeDeltaText,
                                    onValueChange = { largeDeltaText = it },
                                    label = { Text(prod.largeUnitName) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (UnitPackHelper.hasMidUnit(prod)) {
                                OutlinedTextField(
                                    value = midDeltaText,
                                    onValueChange = { midDeltaText = it },
                                    label = { Text(prod.midUnitName) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedTextField(
                                value = baseDeltaText,
                                onValueChange = { baseDeltaText = it },
                                label = { Text(prod.unit) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (totalBaseDelta > 0.0) {
                            Text(
                                "إجمالي التسوية: ${UnitPackHelper.formatMixedQuantityAr(totalBaseDelta, prod, includeBaseTotalIfPacked = true)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = InfoBlue,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = baseDeltaText,
                            onValueChange = { baseDeltaText = it },
                            label = { Text("الكمية (${prod.unit})") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("سبب التسوية") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (totalBaseDelta <= 0.0) return@Button
                    val signed = if (isIncrease) totalBaseDelta else -totalBaseDelta
                    viewModel.adjustStock(prod.id, signed, notes) { adjustingProduct = null }
                }) { Text("اعتماد التسوية") }
            },
            dismissButton = { TextButton(onClick = { adjustingProduct = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun PriceMiniPill(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.09f),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
            Text(value, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color)
        }
    }
}
