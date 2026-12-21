package com.almizan.accounting.ui.screens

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
import com.almizan.accounting.data.local.entity.ProductEntity
import com.almizan.accounting.data.local.entity.StockMovementType
import com.almizan.accounting.ui.components.BarcodePrintDialog
import com.almizan.accounting.ui.components.BarcodeScannerDialog
import com.almizan.accounting.ui.components.EmptyStateCard
import com.almizan.accounting.ui.components.ProductThumbnail
import com.almizan.accounting.ui.components.StatusBadge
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
    var lowStockOnly by remember { mutableStateOf(false) }
    var editorMode by remember { mutableStateOf<Pair<Boolean, ProductEntity?>>(false to null) } // (isOpen, existing)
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
    val totalCostVal = remember(state.products) { state.products.sumOf { it.stockQuantity * it.purchasePrice } }
    val totalRetailVal = remember(state.products) { state.products.sumOf { it.stockQuantity * it.salePrice } }

    val filteredProducts = remember(state.products, search, lowStockOnly) {
        state.products.filter { p ->
            val lowOk = !lowStockOnly || p.stockQuantity <= p.minStockLevel
            val qOk = search.isBlank() ||
                p.name.contains(search, true) ||
                p.sku.contains(search, true) ||
                p.category.contains(search, true) ||
                p.importerName.contains(search, true)
            lowOk && qOk
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("المخزون والمنتجات", fontWeight = FontWeight.Bold) },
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
                    text = { Text("إضافة منتج ذكي") }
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
            // Valuation Summary Strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("رأس مال المخزون (علينا)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatMoney(totalCostVal, baseCur), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp,
                    modifier = Modifier.weight(1f)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("القيمة البيعية (مفرد)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatMoney(totalRetailVal, baseCur), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ProfitGreen)
                    }
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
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

                LazyColumn(
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (filteredProducts.isEmpty()) {
                        item {
                            EmptyStateCard(
                                icon = Icons.Default.Inventory,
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
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ProductThumbnail(
                                        imagePath1 = prod.imagePath1,
                                        imagePath2 = prod.imagePath2,
                                        productName = prod.name,
                                        size = 56.dp
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${prod.category} ${if (prod.sku.isNotBlank()) "• ${prod.sku}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        val packInfo = com.almizan.accounting.domain.UnitPackHelper.formatPackagingSummary(prod)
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
                                        text = com.almizan.accounting.domain.UnitPackHelper.formatMixedQuantityAr(prod.stockQuantity, prod),
                                        color = if (isLow) LossRed else ProfitGreen
                                    )
                                }

                                Spacer(Modifier.height(10.dp))

                                // 3-Tier Price Strip (علينا / جملة / مفرد)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PriceMiniPill("علينا", Formatters.formatCompactMoney(prod.purchasePrice, baseCur), MaterialTheme.colorScheme.onSurfaceVariant, Modifier.weight(1f))
                                    PriceMiniPill("جملة", Formatters.formatCompactMoney(if (prod.wholesalePrice > 0) prod.wholesalePrice else prod.salePrice, baseCur), InfoBlue, Modifier.weight(1f))
                                    PriceMiniPill("مفرد", Formatters.formatCompactMoney(prod.salePrice, baseCur), ProfitGreen, Modifier.weight(1f))
                                }

                                Spacer(Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    TextButton(onClick = { barcodeProduct = prod }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp), tint = EmeraldPrimary)
                                        Spacer(Modifier.width(4.dp))
                                        Text("باركود TSPL", color = EmeraldPrimary)
                                    }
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
                    item { Spacer(Modifier.height(76.dp)) }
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
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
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
            onSaveDefaultSize = { w, h, g -> viewModel.saveDefaultLabelSize(w, h, g) },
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
        val hasPack = com.almizan.accounting.domain.UnitPackHelper.hasPackaging(prod)
        val totalBaseDelta = com.almizan.accounting.domain.UnitPackHelper.toBaseQuantity(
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
                        "الرصيد الحالي: ${com.almizan.accounting.domain.UnitPackHelper.formatMixedQuantityAr(prod.stockQuantity, prod, includeBaseTotalIfPacked = true)}",
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldPrimary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("زيادة (+)") })
                        FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("عجز / تلف (-)") })
                    }
                    if (hasPack) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (com.almizan.accounting.domain.UnitPackHelper.hasLargeUnit(prod)) {
                                OutlinedTextField(
                                    value = largeDeltaText,
                                    onValueChange = { largeDeltaText = it },
                                    label = { Text(prod.largeUnitName) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (com.almizan.accounting.domain.UnitPackHelper.hasMidUnit(prod)) {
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
                                "إجمالي التسوية: ${com.almizan.accounting.domain.UnitPackHelper.formatMixedQuantityAr(totalBaseDelta, prod, includeBaseTotalIfPacked = true)}",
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
