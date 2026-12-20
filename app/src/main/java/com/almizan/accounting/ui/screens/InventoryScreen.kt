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
import com.almizan.accounting.ui.components.EmptyStateCard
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
    var editingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var showAddProduct by remember { mutableStateOf(false) }
    var adjustingProduct by remember { mutableStateOf<ProductEntity?>(null) }
    var barcodeProduct by remember { mutableStateOf<ProductEntity?>(null) }

    val baseCur = state.settings.baseCurrency
    val totalCostVal = remember(state.products) { state.products.sumOf { it.stockQuantity * it.purchasePrice } }
    val totalRetailVal = remember(state.products) { state.products.sumOf { it.stockQuantity * it.salePrice } }

    val filteredProducts = remember(state.products, search, lowStockOnly) {
        state.products.filter { p ->
            val lowOk = !lowStockOnly || p.stockQuantity <= p.minStockLevel
            val qOk = search.isBlank() || p.name.contains(search, true) || p.sku.contains(search, true) || p.category.contains(search, true)
            lowOk && qOk
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("المخزون والأصناف", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White
                )
            )
        },
        floatingActionButton = {
            if (selectedTab == 0) {
                ExtendedFloatingActionButton(
                    onClick = { showAddProduct = true },
                    containerColor = EmeraldDeep,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("صنف جديد") }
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
                        Text("قيمة المخزون بالتكلفة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                        Text("القيمة البيعية المتوقعة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(Formatters.formatMoney(totalRetailVal, baseCur), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = ProfitGreen)
                    }
                }
            }

            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("قائمة الأصناف (${state.products.size})") })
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
                        placeholder = { Text("بحث بالاسم أو الكود...") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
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
                                subtitle = "أضف أصنافك ومنتجاتك مع سعر الشراء وسعر البيع والحد الأدنى للتنبيه.",
                                actionLabel = "إضافة صنف",
                                onAction = { showAddProduct = true }
                            )
                        }
                    }
                    items(filteredProducts, key = { it.id }) { prod ->
                        val isLow = prod.stockQuantity <= prod.minStockLevel
                        Card(
                            shape = RoundedCornerShape(14.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(prod.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                        Text(
                                            "${prod.category} ${if (prod.sku.isNotBlank()) "• ${prod.sku}" else ""}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    StatusBadge(
                                        text = "${Formatters.formatNumber(prod.stockQuantity)} ${prod.unit}",
                                        color = if (isLow) LossRed else ProfitGreen
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("التكلفة: ${Formatters.formatMoney(prod.purchasePrice, baseCur)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text("البيع: ${Formatters.formatMoney(prod.salePrice, baseCur)}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = EmeraldPrimary)
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(onClick = { barcodeProduct = prod }) {
                                            Icon(Icons.Default.QrCode2, contentDescription = "ملصق باركود TSPL", tint = EmeraldPrimary)
                                        }
                                        TextButton(onClick = { adjustingProduct = prod }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(3.dp))
                                            Text("جرد")
                                        }
                                        IconButton(onClick = { editingProduct = prod }) {
                                            Icon(Icons.Default.Edit, contentDescription = "تعديل", tint = InfoBlue)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(72.dp)) }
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

    barcodeProduct?.let { prod ->
        com.almizan.accounting.ui.components.BarcodePrintDialog(
            product = prod,
            settings = state.settings,
            initialCopies = 1,
            onDismiss = { barcodeProduct = null },
            onMessage = { viewModel.emitMessage(it) }
        )
    }

    if (showAddProduct || editingProduct != null) {
        ProductEditorDialog(
            existing = editingProduct,
            baseCurrency = baseCur,
            onDismiss = {
                showAddProduct = false
                editingProduct = null
            },
            onSave = { prod ->
                viewModel.saveProduct(prod) {
                    showAddProduct = false
                    editingProduct = null
                }
            }
        )
    }

    adjustingProduct?.let { prod ->
        var deltaText by remember { mutableStateOf("") }
        var isIncrease by remember { mutableStateOf(true) }
        var notes by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { adjustingProduct = null },
            title = { Text("تسوية جرد: ${prod.name}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("الرصيد الحالي: ${Formatters.formatNumber(prod.stockQuantity)} ${prod.unit}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isIncrease, onClick = { isIncrease = true }, label = { Text("زيادة (+)") })
                        FilterChip(selected = !isIncrease, onClick = { isIncrease = false }, label = { Text("عجز / تلف (-)") })
                    }
                    OutlinedTextField(
                        value = deltaText,
                        onValueChange = { deltaText = it },
                        label = { Text("الكمية") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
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
                    val qty = deltaText.toDoubleOrNull()?.takeIf { it > 0 } ?: return@Button
                    val signed = if (isIncrease) qty else -qty
                    viewModel.adjustStock(prod.id, signed, notes) { adjustingProduct = null }
                }) { Text("اعتماد التسوية") }
            },
            dismissButton = { TextButton(onClick = { adjustingProduct = null }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun ProductEditorDialog(
    existing: ProductEntity?,
    baseCurrency: String,
    onDismiss: () -> Unit,
    onSave: (ProductEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var sku by remember { mutableStateOf(existing?.sku ?: "") }
    var category by remember { mutableStateOf(existing?.category ?: "عام") }
    var unit by remember { mutableStateOf(existing?.unit ?: "قطعة") }
    var buyPrice by remember { mutableStateOf(existing?.purchasePrice?.let { Formatters.formatNumber(it).replace(",", "") } ?: "") }
    var sellPrice by remember { mutableStateOf(existing?.salePrice?.let { Formatters.formatNumber(it).replace(",", "") } ?: "") }
    var stockQty by remember { mutableStateOf(existing?.stockQuantity?.let { Formatters.formatNumber(it).replace(",", "") } ?: "0") }
    var minStock by remember { mutableStateOf(existing?.minStockLevel?.let { Formatters.formatNumber(it).replace(",", "") } ?: "5") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة صنف جديد" else "تعديل الصنف", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("اسم الصنف *") }, singleLine = true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sku, onValueChange = { sku = it }, label = { Text("الكود / باركود") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("التصنيف") }, singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = buyPrice, onValueChange = { buyPrice = it }, label = { Text("سعر الشراء ($baseCurrency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = sellPrice, onValueChange = { sellPrice = it }, label = { Text("سعر البيع ($baseCurrency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = unit, onValueChange = { unit = it }, label = { Text("الوحدة") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = minStock, onValueChange = { minStock = it }, label = { Text("حد التنبيه") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                }
                if (existing == null) {
                    OutlinedTextField(
                        value = stockQty,
                        onValueChange = { stockQty = it },
                        label = { Text("الرصيد الافتتاحي (اختياري)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) return@Button
                onSave(
                    (existing ?: ProductEntity(name = name)).copy(
                        name = name.trim(),
                        sku = sku.trim(),
                        category = category.trim().ifBlank { "عام" },
                        unit = unit.trim().ifBlank { "قطعة" },
                        purchasePrice = buyPrice.toDoubleOrNull() ?: 0.0,
                        salePrice = sellPrice.toDoubleOrNull() ?: 0.0,
                        stockQuantity = if (existing == null) (stockQty.toDoubleOrNull() ?: 0.0) else existing.stockQuantity,
                        minStockLevel = minStock.toDoubleOrNull() ?: 5.0
                    )
                )
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
