package com.almizan.accounting.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.domain.InvoiceDraftItem
import com.almizan.accounting.domain.UnitPackHelper
import com.almizan.accounting.ui.components.BarcodeScannerDialog
import com.almizan.accounting.ui.components.CategoryPillBar
import com.almizan.accounting.ui.components.CategoryPillItem
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.EmptyStateCard
import com.almizan.accounting.ui.components.MetricSummaryStrip
import com.almizan.accounting.ui.components.ProductThumbnail
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.components.SummaryMetricCell
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.AndroidSystemPrintHelper
import com.almizan.accounting.util.CsvExporter
import com.almizan.accounting.util.Formatters
import com.almizan.accounting.util.PdfExporter
import com.almizan.accounting.util.ShareHelper
import com.almizan.accounting.util.WhatsAppHelper

private val InvoiceWhatsAppGreen = Color(0xFF16A34A)

private fun normalizeArabicSearch(text: String): String {
    return text.trim().lowercase()
        .replace('أ', 'ا')
        .replace('إ', 'ا')
        .replace('آ', 'ا')
        .replace('ة', 'ه')
        .replace('ى', 'ي')
        .replace('ؤ', 'و')
        .replace('ئ', 'ي')
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    initialCreateType: String? = null,
    onConsumedInitialCreate: () -> Unit = {},
    initialSelectedInvoiceId: Long? = null,
    onConsumedInitialInvoice: () -> Unit = {}
) {
    val context = LocalContext.current
    var filterTab by remember { mutableStateOf("ALL") } // ALL, SALE, PURCHASE, UNPAID
    var searchQuery by remember { mutableStateOf("") }
    var creatingType by remember { mutableStateOf<String?>(null) }
    var selectedInvoiceId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(initialCreateType) {
        if (initialCreateType != null) {
            creatingType = initialCreateType
            onConsumedInitialCreate()
        }
    }

    LaunchedEffect(initialSelectedInvoiceId) {
        if (initialSelectedInvoiceId != null) {
            selectedInvoiceId = initialSelectedInvoiceId
            onConsumedInitialInvoice()
        }
    }

    if (creatingType != null) {
        CreateInvoiceScreen(
            invoiceType = creatingType!!,
            state = state,
            viewModel = viewModel,
            onDismiss = { creatingType = null },
            onInvoiceCreated = { newId ->
                creatingType = null
                selectedInvoiceId = newId
            }
        )
        return
    }

    val selectedInvoice = selectedInvoiceId?.let { id -> state.invoices.find { it.id == id } }
    if (selectedInvoice != null) {
        InvoiceDetailScreen(
            invoice = selectedInvoice,
            items = state.invoiceItems.filter { it.invoiceId == selectedInvoice.id },
            state = state,
            viewModel = viewModel,
            onBack = { selectedInvoiceId = null }
        )
        return
    }

    val filtered = remember(state.invoices, filterTab, searchQuery) {
        val normQ = normalizeArabicSearch(searchQuery)
        state.invoices.filter { inv ->
            val tabOk = when (filterTab) {
                "SALE" -> inv.type == InvoiceType.SALE
                "PURCHASE" -> inv.type == InvoiceType.PURCHASE
                "UNPAID" -> inv.status == InvoiceStatus.UNPAID || inv.status == InvoiceStatus.PARTIAL
                else -> true
            }
            val queryOk = normQ.isBlank() ||
                normalizeArabicSearch(inv.invoiceNumber).contains(normQ) ||
                normalizeArabicSearch(inv.contactName).contains(normQ) ||
                normalizeArabicSearch(inv.createdBy).contains(normQ)
            tabOk && queryOk
        }
    }

    val baseCur = state.settings.baseCurrency
    val activeFiltered = remember(filtered) { filtered.filter { it.status != InvoiceStatus.VOID } }
    val sumTotalBase = remember(activeFiltered) { activeFiltered.sumOf { it.totalBaseAmount } }
    val sumPaidBase = remember(activeFiltered) { activeFiltered.sumOf { it.paidBaseAmount } }
    val sumRemBase = remember(activeFiltered) { activeFiltered.sumOf { it.remainingBaseAmount } }

    val filterPills = remember(state.invoices) {
        listOf(
            CategoryPillItem("ALL", "الكل", badgeCount = state.invoices.size),
            CategoryPillItem("SALE", "مبيعات", badgeCount = state.invoices.count { it.type == InvoiceType.SALE }),
            CategoryPillItem("PURCHASE", "مشتريات", badgeCount = state.invoices.count { it.type == InvoiceType.PURCHASE }),
            CategoryPillItem(
                "UNPAID",
                "آجل / ذمم",
                badgeCount = state.invoices.count { it.status == InvoiceStatus.UNPAID || it.status == InvoiceStatus.PARTIAL }
            )
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الفواتير والمبيعات", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = {
                        runCatching {
                            val file = CsvExporter.exportInvoicesCsv(context, filtered)
                            ShareHelper.shareFile(context, file, "text/csv", "تصدير الفواتير CSV")
                        }.onFailure { viewModel.emitMessage("تعذر التصدير: ${it.message}") }
                    }) {
                        Icon(Icons.Default.Share, contentDescription = "تصدير CSV")
                    }
                }
            )
        },
        floatingActionButton = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.End) {
                SmallFloatingActionButton(
                    onClick = { creatingType = InvoiceType.PURCHASE },
                    containerColor = InfoBlue,
                    contentColor = Color.White
                ) {
                    Icon(Icons.Default.ShoppingCart, contentDescription = "فاتورة شراء")
                }
                ExtendedFloatingActionButton(
                    onClick = { creatingType = InvoiceType.SALE },
                    containerColor = EmeraldDeep,
                    contentColor = Color.White,
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("فاتورة بيع", fontWeight = FontWeight.Bold) }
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
            // Live Filtered Summary Strip
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                MetricSummaryStrip(
                    cells = listOf(
                        SummaryMetricCell("إجمالي القائمة", Formatters.formatCompactMoney(sumTotalBase, baseCur), EmeraldPrimary),
                        SummaryMetricCell("المدفوع", Formatters.formatCompactMoney(sumPaidBase, baseCur), ProfitGreen),
                        SummaryMetricCell("المتبقي ذمم", Formatters.formatCompactMoney(sumRemBase, baseCur), if (sumRemBase > 0.01) LossRed else ProfitGreen)
                    )
                )
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("بحث برقم الفاتورة أو العميل أو البائع...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotBlank()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "مسح")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            )

            Spacer(Modifier.height(8.dp))

            CategoryPillBar(
                items = filterPills,
                selectedKey = filterTab,
                onSelect = { filterTab = it }
            )

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            title = "لا توجد فواتير مطابقة",
                            subtitle = "ابدأ بإنشاء فاتورة بيع أو شراء جديدة وسيتم ترحيل القيد المحاسبي والمخزون تلقائياً.",
                            actionLabel = "إنشاء فاتورة بيع",
                            onAction = { creatingType = InvoiceType.SALE }
                        )
                    }
                }
                items(filtered, key = { it.id }) { inv ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { selectedInvoiceId = inv.id },
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(inv.invoiceNumber, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    StatusBadge(
                                        text = if (inv.type == InvoiceType.SALE) "بيع" else "شراء",
                                        color = if (inv.type == InvoiceType.SALE) ProfitGreen else InfoBlue
                                    )
                                }
                                StatusBadge(
                                    text = InvoiceStatus.labelAr(inv.status),
                                    color = when (inv.status) {
                                        InvoiceStatus.PAID -> ProfitGreen
                                        InvoiceStatus.PARTIAL -> GoldAccent
                                        InvoiceStatus.VOID -> Color.Gray
                                        else -> LossRed
                                    }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Default.Badge, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(14.dp))
                                Text(
                                    "البائع / الأدمن: ${inv.createdBy.ifBlank { "المدير" }}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = EmeraldPrimary,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(inv.contactName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    Formatters.formatDate(inv.dateMillis),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        "الإجمالي: ${Formatters.formatMoney(inv.totalAmount, inv.currency)}",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    if (inv.remainingAmount > 0.01 && inv.status != InvoiceStatus.VOID) {
                                        Text(
                                            "المتبقي: ${Formatters.formatMoney(inv.remainingAmount, inv.currency)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = LossRed,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(84.dp)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateInvoiceScreen(
    invoiceType: String,
    state: AppUiState,
    viewModel: AccountingViewModel,
    onDismiss: () -> Unit,
    onInvoiceCreated: (Long) -> Unit = { onDismiss() }
) {
    BackHandler { onDismiss() }

    val context = LocalContext.current
    val isSale = invoiceType == InvoiceType.SALE
    val contacts = remember(state.contacts, isSale) {
        if (isSale) state.contacts.filter { it.type == ContactType.CUSTOMER }
        else state.contacts.filter { ContactType.isVendor(it.type) }
            .sortedBy { if (it.type == ContactType.IMPORTER) 0 else 1 }
    }
    val cashAccounts = remember(state.accounts) {
        state.accounts.filter {
            it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK)
        }
    }
    val productMap = remember(state.products) { state.products.associateBy { it.id } }

    var selectedContact by remember { mutableStateOf<ContactEntity?>(null) }
    var priceTier by remember { mutableStateOf(PriceTier.RETAIL) } // RETAIL = مفرد, WHOLESALE = جملة
    var currency by remember { mutableStateOf(state.settings.baseCurrency) }
    var exchangeRateText by remember { mutableStateOf(Formatters.formatNumber(state.settings.exchangeRate).replace(",", "")) }
    var selectedPaymentAccount by remember { mutableStateOf(cashAccounts.firstOrNull()) }
    var discountText by remember { mutableStateOf("0") }
    var taxRateText by remember { mutableStateOf(Formatters.formatNumber(state.settings.defaultTaxRate).replace(",", "")) }
    var paymentMode by remember { mutableStateOf("CASH") } // CASH, PARTIAL, CREDIT
    var paidText by remember { mutableStateOf("0") }
    var enableInstallments by remember { mutableStateOf(false) }
    var installmentCountText by remember { mutableStateOf("3") }
    var installmentIntervalText by remember { mutableStateOf("30") }
    var notes by remember(state.settings.invoiceDefaultNote) { mutableStateOf(state.settings.invoiceDefaultNote) }

    val draftItems = remember { mutableStateListOf<InvoiceDraftItem>() }
    var searchProductQuery by remember { mutableStateOf("") }
    var showBarcodeScanner by remember { mutableStateOf(false) }
    var lastScanFeedback by remember { mutableStateOf("") }
    var showCustomLineDialog by remember { mutableStateOf(false) }
    var showQuickContactDialog by remember { mutableStateOf(false) }
    var editingPriceIndex by remember { mutableStateOf<Int?>(null) }
    var mixedQtyTarget by remember { mutableStateOf<Pair<ProductEntity, Int?>?>(null) } // (product, existingDraftIdx)

    val exchangeRate = exchangeRateText.toDoubleOrNull()?.takeIf { it > 0 } ?: state.settings.exchangeRate
    val discount = discountText.toDoubleOrNull() ?: 0.0
    val taxRate = taxRateText.toDoubleOrNull() ?: 0.0

    fun resolveProductUnitPrice(p: ProductEntity, tier: String, targetCurrency: String): Double {
        val basePrice = when {
            !isSale -> p.purchasePrice
            tier == PriceTier.WHOLESALE -> if (p.wholesalePrice > 0.0) p.wholesalePrice else p.salePrice
            else -> p.salePrice
        }
        return AccountingCalculator.fromBaseCurrency(basePrice, targetCurrency, state.settings.baseCurrency, exchangeRate)
    }

    fun formatDisplayFor(prod: ProductEntity?, qty: Double): String {
        if (prod == null || !UnitPackHelper.hasPackaging(prod)) return ""
        return UnitPackHelper.formatMixedQuantityAr(qty, prod)
    }

    fun addDeltaToProduct(product: ProductEntity, deltaBaseQty: Double, clearSearch: Boolean = false) {
        val existingIdx = draftItems.indexOfFirst { it.productId == product.id }
        if (existingIdx >= 0) {
            val cur = draftItems[existingIdx]
            val newQty = AccountingCalculator.round2(cur.quantity + deltaBaseQty)
            if (newQty <= 0.0) {
                draftItems.removeAt(existingIdx)
            } else {
                val disp = formatDisplayFor(product, newQty)
                draftItems[existingIdx] = cur.copy(quantity = newQty, quantityDisplay = disp)
                lastScanFeedback = "✓ ${product.name} (${disp.ifBlank { Formatters.formatNumber(newQty) }})"
            }
        } else if (deltaBaseQty > 0.0) {
            val unitPrice = resolveProductUnitPrice(product, priceTier, currency)
            val disp = formatDisplayFor(product, deltaBaseQty)
            draftItems.add(
                0,
                InvoiceDraftItem(
                    productId = product.id,
                    productName = product.name,
                    unit = product.unit,
                    quantity = deltaBaseQty,
                    unitPrice = unitPrice,
                    costPriceBase = product.purchasePrice,
                    quantityDisplay = disp
                )
            )
            lastScanFeedback = "✓ أُضيف: ${product.name} (${disp.ifBlank { Formatters.formatNumber(deltaBaseQty) }})"
        }
        if (clearSearch) searchProductQuery = ""
    }

    fun onProductTappedFromSearch(product: ProductEntity) {
        searchProductQuery = ""
        val existingIdx = draftItems.indexOfFirst { it.productId == product.id }.takeIf { it >= 0 }
        // In Wholesale mode (or Purchase) when product has packaging units (Dozen/Carton),
        // open the Mixed-Unit Quantity Picker immediately so user can enter e.g. "1 درزن و 4 قطعة" in 2 seconds!
        if ((priceTier == PriceTier.WHOLESALE || !isSale) && UnitPackHelper.hasPackaging(product)) {
            mixedQtyTarget = product to existingIdx
        } else {
            addDeltaToProduct(product, 1.0, clearSearch = true)
        }
    }

    fun addOrIncrementByBarcode(scannedCode: String) {
        val clean = scannedCode.trim()
        if (clean.isBlank()) return
        val normClean = normalizeArabicSearch(clean)
        val matched = state.products.find { it.sku.equals(clean, ignoreCase = true) }
            ?: state.products.find {
                it.sku.contains(clean, ignoreCase = true) ||
                    normalizeArabicSearch(it.name) == normClean
            }
        if (matched == null) {
            lastScanFeedback = "لم يتم العثور على باركود: $clean"
            viewModel.emitMessage("لم يتم العثور على منتج بالباركود: $clean")
            return
        }
        val step = if (priceTier == PriceTier.WHOLESALE && UnitPackHelper.hasMidUnit(matched)) matched.midUnitFactor else 1.0
        addDeltaToProduct(matched, step, clearSearch = false)
        viewModel.emitMessage("تمت إضافة ${matched.name} ✓")
    }

    fun applyPriceTierToItems(newTier: String) {
        priceTier = newTier
        if (!isSale) return
        for (i in draftItems.indices) {
            val pid = draftItems[i].productId ?: continue
            val prod = productMap[pid] ?: continue
            val updatedPrice = resolveProductUnitPrice(prod, newTier, currency)
            draftItems[i] = draftItems[i].copy(unitPrice = updatedPrice)
        }
    }

    // Instant per-character live product search (zero lag, Arabic-normalized)
    val instantSearchResults = remember(state.products, searchProductQuery) {
        val normQ = normalizeArabicSearch(searchProductQuery)
        if (normQ.isEmpty()) {
            emptyList()
        } else {
            state.products
                .filter { p ->
                    p.isActive && (
                        normalizeArabicSearch(p.name).contains(normQ) ||
                            normalizeArabicSearch(p.sku).contains(normQ) ||
                            normalizeArabicSearch(p.category).contains(normQ) ||
                            normalizeArabicSearch(p.importerName).contains(normQ)
                        )
                }
                .sortedWith(
                    compareByDescending<ProductEntity> { normalizeArabicSearch(it.sku) == normQ }
                        .thenByDescending { normalizeArabicSearch(it.name).startsWith(normQ) }
                        .thenBy { it.name }
                )
                .take(12)
        }
    }

    val previewCalc = AccountingCalculator.calculateInvoiceTotals(
        items = draftItems,
        discountAmount = discount,
        taxRatePercent = taxRate,
        paidAmount = when (paymentMode) {
            "CASH" -> Double.MAX_VALUE
            "CREDIT" -> 0.0
            else -> paidText.toDoubleOrNull() ?: 0.0
        },
        currency = currency,
        baseCurrency = state.settings.baseCurrency,
        exchangeRate = exchangeRate
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("إنشاء ${InvoiceType.labelAr(invoiceType)}", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    IconButton(onClick = { showBarcodeScanner = true }) {
                        Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isSale) EmeraldDeep else InfoBlue,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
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
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Retail vs Wholesale Price Mode Switcher (Sales Only)
            if (isSale) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("نظام التسعير:", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = priceTier == PriceTier.RETAIL,
                                onClick = { applyPriceTierToItems(PriceTier.RETAIL) },
                                label = { Text("بيع بالمفرد") },
                                leadingIcon = { Icon(Icons.Default.ShoppingBag, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                            FilterChip(
                                selected = priceTier == PriceTier.WHOLESALE,
                                onClick = { applyPriceTierToItems(PriceTier.WHOLESALE) },
                                label = { Text("بيع بالجملة") },
                                leadingIcon = { Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }
                }
            }

            // UNIFIED Instant Per-Keystroke Search + Barcode Scanner + Invoice Items (Merged — No separate Cart!)
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Search, contentDescription = null, tint = EmeraldPrimary)
                            Text(
                                "البحث الفوري وإضافة الأصناف (${draftItems.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        TextButton(
                            onClick = { showCustomLineDialog = true },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(2.dp))
                            Text("بند حر", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    // Live Instant Search Bar + Camera Barcode Trigger
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchProductQuery,
                            onValueChange = { searchProductQuery = it },
                            placeholder = { Text("اكتب أي حرف من اسم المنتج أو الباركود...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = EmeraldPrimary) },
                            trailingIcon = {
                                if (searchProductQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchProductQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "مسح")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    if (instantSearchResults.size == 1) {
                                        onProductTappedFromSearch(instantSearchResults.first())
                                    } else if (searchProductQuery.isNotBlank()) {
                                        addOrIncrementByBarcode(searchProductQuery)
                                        searchProductQuery = ""
                                    }
                                }
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        FilledIconButton(
                            onClick = {
                                lastScanFeedback = ""
                                showBarcodeScanner = true
                            },
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = EmeraldDeep,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.size(54.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = "مسح باركود بالكاميرا", modifier = Modifier.size(26.dp))
                        }
                    }

                    // Instant Live Matching Results — Updates on EVERY keystroke!
                    if (searchProductQuery.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = EmeraldLight.copy(alpha = 0.35f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, EmeraldPrimary.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                        ) {
                            Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        if (instantSearchResults.isEmpty()) "لا توجد منتجات مطابقة لـ \"$searchProductQuery\""
                                        else "نتائج فورية (${instantSearchResults.size}) — اضغط للإضافة مباشرة:",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = EmeraldDeep,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                instantSearchResults.forEach { prod ->
                                    val unitPrice = resolveProductUnitPrice(prod, priceTier, currency)
                                    val inInvoiceItem = draftItems.find { it.productId == prod.id }
                                    val hasPack = UnitPackHelper.hasPackaging(prod)
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surface,
                                        tonalElevation = 1.dp,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onProductTappedFromSearch(prod) }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            ProductThumbnail(
                                                imagePath1 = prod.imagePath1,
                                                imagePath2 = prod.imagePath2,
                                                productName = prod.name,
                                                size = 44.dp
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    prod.name,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    "${prod.sku.ifBlank { prod.category }} • متوفر: ${UnitPackHelper.formatMixedQuantityAr(prod.stockQuantity, prod)}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (prod.stockQuantity <= prod.minStockLevel) LossRed else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (UnitPackHelper.hasMidUnit(prod)) {
                                                    Text(
                                                        "الـ ${prod.midUnitName} (${Formatters.formatNumber(prod.midUnitFactor)}): ${Formatters.formatCompactMoney(unitPrice * prod.midUnitFactor, currency)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = InfoBlue,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                                if (inInvoiceItem != null && inInvoiceItem.quantity > 0.0) {
                                                    Text(
                                                        "مضاف: ${inInvoiceItem.quantityDisplay.ifBlank { "${Formatters.formatNumber(inInvoiceItem.quantity)} ${prod.unit}" }}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = ProfitGreen,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    Formatters.formatCompactMoney(unitPrice, currency),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    color = EmeraldPrimary
                                                )
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = if (hasPack && priceTier == PriceTier.WHOLESALE) InfoBlue else EmeraldDeep
                                                ) {
                                                    Text(
                                                        if (hasPack && priceTier == PriceTier.WHOLESALE) "تحديد كمية" else "+ إضافة",
                                                        color = Color.White,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Unified Added Invoice Items List (Directly inside the Search card!)
                    if (draftItems.isEmpty() && searchProductQuery.isBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "ابدأ بكتابة أي حرف من اسم الصنف في مربع البحث أعلاه لتظهر النتائج فوراً، أو امسح الباركود بالكاميرا. عند اختيار الجملة يمكنك إدخال كميات مختلطة مثل (1 درزن و 4 قطعة).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    } else if (draftItems.isNotEmpty()) {
                        HorizontalDivider()
                        draftItems.forEachIndexed { idx, item ->
                            val linkedProd = item.productId?.let { productMap[it] }
                            val hasPack = linkedProd != null && UnitPackHelper.hasPackaging(linkedProd)
                            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (linkedProd != null) {
                                        ProductThumbnail(
                                            imagePath1 = linkedProd.imagePath1,
                                            imagePath2 = linkedProd.imagePath2,
                                            productName = linkedProd.name,
                                            size = 40.dp
                                        )
                                    }
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clickable {
                                                if (hasPack && linkedProd != null) {
                                                    mixedQtyTarget = linkedProd to idx
                                                } else {
                                                    editingPriceIndex = idx
                                                }
                                            }
                                    ) {
                                        Text(
                                            item.productName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (item.quantityDisplay.isNotBlank()) {
                                            Text(
                                                "${item.quantityDisplay} (${Formatters.formatNumber(item.quantity)} ${item.unit})",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = InfoBlue,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        Text(
                                            "${Formatters.formatMoney(item.unitPrice, currency)} / ${item.unit}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = {
                                                if (item.quantity > 1.0) {
                                                    val nq = AccountingCalculator.round2(item.quantity - 1.0)
                                                    draftItems[idx] = item.copy(
                                                        quantity = nq,
                                                        quantityDisplay = formatDisplayFor(linkedProd, nq)
                                                    )
                                                } else {
                                                    draftItems.removeAt(idx)
                                                }
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "إنقاص", tint = GoldAccent, modifier = Modifier.size(20.dp))
                                        }
                                        Text(Formatters.formatNumber(item.quantity), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 3.dp))
                                        IconButton(
                                            onClick = {
                                                val nq = AccountingCalculator.round2(item.quantity + 1.0)
                                                draftItems[idx] = item.copy(
                                                    quantity = nq,
                                                    quantityDisplay = formatDisplayFor(linkedProd, nq)
                                                )
                                            },
                                            modifier = Modifier.size(30.dp)
                                        ) {
                                            Icon(Icons.Default.AddCircleOutline, contentDescription = "زيادة", tint = ProfitGreen, modifier = Modifier.size(20.dp))
                                        }
                                    }
                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            Formatters.formatCompactMoney(item.quantity * item.unitPrice, currency),
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = EmeraldPrimary
                                        )
                                    }
                                    IconButton(onClick = { draftItems.removeAt(idx) }, modifier = Modifier.size(26.dp)) {
                                        Icon(Icons.Default.Delete, contentDescription = "حذف", tint = LossRed, modifier = Modifier.size(18.dp))
                                    }
                                }

                                // Quick Mixed-Unit Wholesale Controls right under packaged items!
                                if (hasPack && linkedProd != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        AssistChip(
                                            onClick = { mixedQtyTarget = linkedProd to idx },
                                            label = { Text("تحديد مختلط (درزن/قطع)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold) },
                                            leadingIcon = { Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(14.dp), tint = InfoBlue) }
                                        )
                                        if (UnitPackHelper.hasMidUnit(linkedProd)) {
                                            AssistChip(
                                                onClick = { addDeltaToProduct(linkedProd, linkedProd.midUnitFactor) },
                                                label = { Text("+1 ${linkedProd.midUnitName}", style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                        if (UnitPackHelper.hasLargeUnit(linkedProd)) {
                                            AssistChip(
                                                onClick = { addDeltaToProduct(linkedProd, linkedProd.largeUnitFactor) },
                                                label = { Text("+1 ${linkedProd.largeUnitName}", style = MaterialTheme.typography.labelSmall) }
                                            )
                                        }
                                    }
                                }
                            }
                            if (idx < draftItems.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                            }
                        }
                    }
                }
            }

            // Active Seller / Admin (automatically synced from active Admin selected on this device — placed ABOVE Customer!)
            val activeAdminsList = remember(state.users) { state.users.filter { it.isActive } }
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = EmeraldPrimary.copy(alpha = 0.09f))
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Badge, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                if (isSale) "البائع / الأدمن (تلقائي فوق اسم الزبون)" else "المُدخِل / الأدمن",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${state.activeUser?.fullName ?: "المدير"} (${UserRole.labelAr(state.activeUser?.role ?: UserRole.ADMIN)})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = EmeraldPrimary
                            )
                        }
                    }
                    if (activeAdminsList.size > 1 && !state.settings.pinEnabled) {
                        var adminMenuOpen by remember { mutableStateOf(false) }
                        Box {
                            AssistChip(
                                onClick = { adminMenuOpen = true },
                                label = { Text("تبديل", style = MaterialTheme.typography.labelSmall) },
                                leadingIcon = { Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(14.dp)) }
                            )
                            DropdownMenu(expanded = adminMenuOpen, onDismissRequest = { adminMenuOpen = false }) {
                                activeAdminsList.forEach { u ->
                                    DropdownMenuItem(
                                        text = { Text("${u.fullName} (${UserRole.labelAr(u.role)})") },
                                        onClick = {
                                            viewModel.switchUser(u)
                                            adminMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Party Selector + Fast In-Invoice Add Customer/Vendor Button & Direct WhatsApp Business Link
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DropdownPickerField(
                    label = if (isSale) "العميل (اختياري للنقدي)" else "المستورد / المورد (اختياري للنقدي)",
                    selectedText = selectedContact?.let { "${it.name} (${ContactType.labelAr(it.type)})" }
                        ?: if (isSale) "عميل نقدي مباشر" else "مورد / مستورد نقدي",
                    options = listOf<ContactEntity?>(null) + contacts,
                    itemLabel = { c ->
                        c?.let { "${it.name} — ${ContactType.labelAr(it.type)}" }
                            ?: if (isSale) "عميل نقدي مباشر" else "مورد / مستورد نقدي"
                    },
                    onSelect = { selectedContact = it },
                    modifier = Modifier.weight(1f)
                )
                FilledTonalButton(
                    onClick = { showQuickContactDialog = true },
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 15.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = EmeraldPrimary.copy(alpha = 0.14f),
                        contentColor = EmeraldDeep
                    )
                ) {
                    Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(
                        if (isSale) "عميل جديد" else "مورد جديد",
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }

            selectedContact?.let { c ->
                val wa = WhatsAppHelper.buildWhatsAppUrl(c.phone)
                if (wa.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = InvoiceWhatsAppGreen.copy(alpha = 0.12f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (!WhatsAppHelper.openWhatsAppChat(context, c.phone)) {
                                    viewModel.emitMessage("تعذر فتح تطبيق واتساب بزنس")
                                }
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, tint = InvoiceWhatsAppGreen, modifier = Modifier.size(16.dp))
                            Text(
                                "واتساب بزنس ${c.name}: $wa",
                                style = MaterialTheme.typography.labelSmall,
                                color = InvoiceWhatsAppGreen,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = InvoiceWhatsAppGreen, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DropdownPickerField(
                    label = "العملة",
                    selectedText = currency,
                    options = listOf(state.settings.baseCurrency, state.settings.secondaryCurrency).distinct(),
                    itemLabel = { Formatters.currencyLabelAr(it) },
                    onSelect = { newCur ->
                        currency = newCur
                        val matchingCash = cashAccounts.find { it.currency.equals(newCur, ignoreCase = true) }
                        if (matchingCash != null) selectedPaymentAccount = matchingCash
                    },
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = exchangeRateText,
                    onValueChange = { exchangeRateText = it },
                    label = { Text("سعر الصرف") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Discount & Tax
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = discountText,
                    onValueChange = { discountText = it },
                    label = { Text("الخصم ($currency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = taxRateText,
                    onValueChange = { taxRateText = it },
                    label = { Text("الضريبة (%)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }

            // Payment Mode
            Text("طريقة الدفع", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("CASH" to "نقدي كامل", "PARTIAL" to "دفع جزئي", "CREDIT" to "آجل بالكامل").forEach { (mode, label) ->
                    FilterChip(
                        selected = paymentMode == mode,
                        onClick = { paymentMode = mode },
                        label = { Text(label) }
                    )
                }
            }

            if (paymentMode == "PARTIAL") {
                OutlinedTextField(
                    value = paidText,
                    onValueChange = { paidText = it },
                    label = { Text("المبلغ المدفوع حالياً ($currency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (paymentMode != "CREDIT" && cashAccounts.isNotEmpty()) {
                DropdownPickerField(
                    label = "حساب الصندوق / البنك",
                    selectedText = selectedPaymentAccount?.let { "${it.code} - ${it.nameAr}" } ?: "",
                    options = cashAccounts,
                    itemLabel = { "${it.code} - ${it.nameAr}" },
                    onSelect = { selectedPaymentAccount = it }
                )
            }

            // Optional Installment Schedule when remaining > 0
            if (previewCalc.remainingAmount > 0.01) {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("جدولة المبلغ المتبقي كأقساط", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Switch(checked = enableInstallments, onCheckedChange = { enableInstallments = it })
                        }
                        if (enableInstallments) {
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = installmentCountText,
                                    onValueChange = { installmentCountText = it },
                                    label = { Text("عدد الأقساط") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = installmentIntervalText,
                                    onValueChange = { installmentIntervalText = it },
                                    label = { Text("كل (يوم)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("ملاحظات الفاتورة") },
                modifier = Modifier.fillMaxWidth()
            )

            // Live Totals Card
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = EmeraldDeep)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SummaryRowLight("المجموع الفرعي", Formatters.formatMoney(previewCalc.subtotal, currency))
                    if (previewCalc.discountAmount > 0) SummaryRowLight("الخصم", "- ${Formatters.formatMoney(previewCalc.discountAmount, currency)}")
                    if (previewCalc.taxAmount > 0) SummaryRowLight("الضريبة", "+ ${Formatters.formatMoney(previewCalc.taxAmount, currency)}")
                    HorizontalDivider(color = Color.White.copy(alpha = 0.25f))
                    SummaryRowLight("الصافي الإجمالي", Formatters.formatMoney(previewCalc.totalAmount, currency), bold = true)
                    SummaryRowLight("المدفوع", Formatters.formatMoney(previewCalc.paidAmount, currency))
                    SummaryRowLight("المتبقي (ذمم)", Formatters.formatMoney(previewCalc.remainingAmount, currency))
                    if (!currency.equals(state.settings.baseCurrency, ignoreCase = true)) {
                        Text(
                            "المعادل بعملة النظام: ${Formatters.formatMoney(previewCalc.totalBaseAmount, state.settings.baseCurrency)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFDE68A)
                        )
                    }
                }
            }

            Button(
                onClick = {
                    val payAccId = selectedPaymentAccount?.id ?: cashAccounts.firstOrNull()?.id ?: return@Button
                    val dueDays = installmentIntervalText.toIntOrNull()?.coerceAtLeast(1) ?: 30
                    val dueMillis = if (previewCalc.remainingAmount > 0.01) {
                        System.currentTimeMillis() + dueDays.toLong() * 86_400_000L
                    } else null
                    viewModel.createInvoice(
                        type = invoiceType,
                        contactId = selectedContact?.id,
                        contactName = selectedContact?.name ?: if (isSale) "عميل نقدي" else "مورد نقدي",
                        dateMillis = System.currentTimeMillis(),
                        dueDateMillis = dueMillis,
                        currency = currency,
                        exchangeRate = exchangeRate,
                        items = draftItems.toList(),
                        discountAmount = discount,
                        taxRatePercent = taxRate,
                        paidAmount = previewCalc.paidAmount,
                        paymentAccountId = payAccId,
                        notes = notes,
                        installmentCount = if (enableInstallments && previewCalc.remainingAmount > 0.01) (installmentCountText.toIntOrNull() ?: 0) else 0,
                        installmentIntervalDays = dueDays,
                        priceTier = priceTier,
                        onSuccess = { newId -> onInvoiceCreated(newId) }
                    )
                },
                enabled = draftItems.isNotEmpty(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = if (isSale) ProfitGreen else InfoBlue)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("حفظ وترحيل للطباعة والمشاركة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showBarcodeScanner) {
        BarcodeScannerDialog(
            title = if (isSale) "مسح الباركود للبيع السريع (${PriceTier.labelAr(priceTier)})" else "مسح باركود المشتريات",
            continuousMode = true,
            lastFeedbackText = lastScanFeedback,
            onBarcodeScanned = { code -> addOrIncrementByBarcode(code) },
            onDismiss = { showBarcodeScanner = false }
        )
    }

    if (showCustomLineDialog) {
        var customName by remember { mutableStateOf("") }
        var customQty by remember { mutableStateOf("1") }
        var customPrice by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCustomLineDialog = false },
            title = { Text("إضافة بند حر / خدمة", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = customName, onValueChange = { customName = it }, label = { Text("وصف البند / الخدمة *") }, singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = customQty, onValueChange = { customQty = it }, label = { Text("الكمية") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = customPrice, onValueChange = { customPrice = it }, label = { Text("السعر ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val nm = customName.trim().ifBlank { return@Button }
                    val q = customQty.toDoubleOrNull()?.takeIf { it > 0 } ?: 1.0
                    val pr = customPrice.toDoubleOrNull()?.takeIf { it >= 0 } ?: 0.0
                    draftItems.add(0, InvoiceDraftItem(productId = null, productName = nm, unit = "خدمة", quantity = q, unitPrice = pr, costPriceBase = 0.0))
                    showCustomLineDialog = false
                }) { Text("إضافة") }
            },
            dismissButton = { TextButton(onClick = { showCustomLineDialog = false }) { Text("إلغاء") } }
        )
    }

    editingPriceIndex?.let { idx ->
        val current = draftItems.getOrNull(idx)
        if (current != null) {
            val linkedProd = current.productId?.let { productMap[it] }
            var qTxt by remember(idx) { mutableStateOf(Formatters.formatNumber(current.quantity).replace(",", "")) }
            var pTxt by remember(idx) { mutableStateOf(Formatters.formatNumber(current.unitPrice).replace(",", "")) }
            AlertDialog(
                onDismissRequest = { editingPriceIndex = null },
                title = { Text("تعديل كمية وسعر: ${current.productName}", fontWeight = FontWeight.Bold) },
                text = {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = qTxt, onValueChange = { qTxt = it }, label = { Text("الكمية") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = pTxt, onValueChange = { pTxt = it }, label = { Text("السعر ($currency)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.weight(1f))
                    }
                },
                confirmButton = {
                    Button(onClick = {
                        val nq = qTxt.toDoubleOrNull()?.takeIf { it > 0 } ?: current.quantity
                        val np = pTxt.toDoubleOrNull()?.takeIf { it >= 0 } ?: current.unitPrice
                        draftItems[idx] = current.copy(quantity = nq, unitPrice = np, quantityDisplay = formatDisplayFor(linkedProd, nq))
                        editingPriceIndex = null
                    }) { Text("تحديث") }
                },
                dismissButton = { TextButton(onClick = { editingPriceIndex = null }) { Text("إلغاء") } }
            )
        }
    }

    mixedQtyTarget?.let { (prod, existingIdx) ->
        val existingItem = existingIdx?.let { draftItems.getOrNull(it) }
        val defaultPrice = existingItem?.unitPrice ?: resolveProductUnitPrice(prod, priceTier, currency)
        val initialBaseQty = existingItem?.quantity
            ?: if (priceTier == PriceTier.WHOLESALE && UnitPackHelper.hasMidUnit(prod)) prod.midUnitFactor else 1.0

        MixedUnitQuantityDialog(
            product = prod,
            initialBaseQty = initialBaseQty,
            initialUnitPrice = defaultPrice,
            currency = currency,
            onDismiss = { mixedQtyTarget = null },
            onConfirm = { totalBaseQty, unitPricePerBase, displayLabel ->
                if (existingIdx != null && existingIdx in draftItems.indices) {
                    draftItems[existingIdx] = draftItems[existingIdx].copy(
                        quantity = totalBaseQty,
                        unitPrice = unitPricePerBase,
                        quantityDisplay = displayLabel
                    )
                } else {
                    draftItems.add(
                        0,
                        InvoiceDraftItem(
                            productId = prod.id,
                            productName = prod.name,
                            unit = prod.unit,
                            quantity = totalBaseQty,
                            unitPrice = unitPricePerBase,
                            costPriceBase = prod.purchasePrice,
                            quantityDisplay = displayLabel
                        )
                    )
                }
                mixedQtyTarget = null
            }
        )
    }

    if (showQuickContactDialog) {
        QuickInvoiceContactDialog(
            isSale = isSale,
            companyName = state.settings.companyName,
            baseCurrency = state.settings.baseCurrency,
            onDismiss = { showQuickContactDialog = false },
            onMessage = { viewModel.emitMessage(it) },
            onSave = { newContact ->
                viewModel.saveContact(newContact) { saved ->
                    selectedContact = saved
                    showQuickContactDialog = false
                }
            }
        )
    }
}

@Composable
private fun QuickInvoiceContactDialog(
    isSale: Boolean,
    companyName: String,
    baseCurrency: String,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
    onSave: (ContactEntity) -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var address by remember { mutableStateOf("") }
    var creditLimitText by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }
    var contactType by remember {
        mutableStateOf(if (isSale) ContactType.CUSTOMER else ContactType.IMPORTER)
    }
    val previewWaUrl = remember(phone) { WhatsAppHelper.buildWhatsAppUrl(phone) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Default.PersonAdd, contentDescription = null, tint = EmeraldPrimary)
                Text(
                    if (isSale) "تسجيل عميل جديد (سريع)" else "تسجيل مورد / مستورد جديد",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isSale) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = contactType == ContactType.IMPORTER,
                            onClick = { contactType = ContactType.IMPORTER },
                            label = { Text("مستورد") }
                        )
                        FilterChip(
                            selected = contactType == ContactType.SUPPLIER,
                            onClick = { contactType = ContactType.SUPPLIER },
                            label = { Text("مورد محلي") }
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(if (isSale) "اسم العميل / المحل *" else "اسم المورد / المستورد *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it },
                    label = { Text("رقم الهاتف / واتساب بزنس (مثال: 07701234567)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                if (previewWaUrl.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = InvoiceWhatsAppGreen.copy(alpha = 0.12f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val ok = WhatsAppHelper.openWhatsAppChat(
                                    context,
                                    phone,
                                    "السلام عليكم ${name.ifBlank { "" }}، تحية من $companyName"
                                )
                                if (!ok) onMessage("تعذر فتح تطبيق واتساب بزنس")
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, tint = InvoiceWhatsAppGreen, modifier = Modifier.size(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("رابط واتساب بزنس المباشر:", style = MaterialTheme.typography.labelSmall, color = InvoiceWhatsAppGreen, fontWeight = FontWeight.Bold)
                                Text(previewWaUrl, style = MaterialTheme.typography.labelSmall, color = InvoiceWhatsAppGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = InvoiceWhatsAppGreen, modifier = Modifier.size(15.dp))
                        }
                    }
                }

                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it },
                    label = { Text("العنوان / المنطقة") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (isSale) {
                    OutlinedTextField(
                        value = creditLimitText,
                        onValueChange = { creditLimitText = it },
                        label = { Text("الحد الائتماني ($baseCurrency - اختياري)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("ملاحظات (اختياري)") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    if (cleanName.isBlank()) {
                        onMessage("يرجى إدخال اسم العميل أولاً")
                        return@Button
                    }
                    onSave(
                        ContactEntity(
                            name = cleanName,
                            type = contactType,
                            phone = phone.trim(),
                            address = address.trim(),
                            creditLimit = creditLimitText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                            notes = notes.trim()
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("حفظ واختيار بالفاتورة", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
private fun MixedUnitQuantityDialog(
    product: ProductEntity,
    initialBaseQty: Double,
    initialUnitPrice: Double,
    currency: String,
    onDismiss: () -> Unit,
    onConfirm: (totalBaseQty: Double, unitPricePerBase: Double, displayLabel: String) -> Unit
) {
    val initBreak = remember(product.id, initialBaseQty) {
        UnitPackHelper.breakdown(initialBaseQty, product)
    }
    var largeText by remember(product.id, initialBaseQty) { mutableStateOf(initBreak.largeCount.toString()) }
    var midText by remember(product.id, initialBaseQty) { mutableStateOf(initBreak.midCount.toString()) }
    var baseText by remember(product.id, initialBaseQty) {
        mutableStateOf(
            if (initBreak.baseCount == 0.0) "0"
            else Formatters.formatNumber(initBreak.baseCount).replace(",", "")
        )
    }
    var unitPriceText by remember(product.id, initialUnitPrice) {
        mutableStateOf(Formatters.formatNumber(initialUnitPrice).replace(",", ""))
    }

    val largeCnt = largeText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val midCnt = midText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val baseCnt = baseText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val totalBase = UnitPackHelper.toBaseQuantity(largeCnt, midCnt, baseCnt, product)
    val displayLabel = UnitPackHelper.formatMixedQuantityAr(totalBase, product)
    val unitPriceVal = unitPriceText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: initialUnitPrice
    val lineTotal = AccountingCalculator.round2(totalBase * unitPriceVal)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("تحديد كمية مختلطة: ${product.name}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                val summary = UnitPackHelper.formatPackagingSummary(product)
                if (summary.isNotBlank()) {
                    Text(summary, style = MaterialTheme.typography.labelSmall, color = EmeraldPrimary, fontWeight = FontWeight.SemiBold)
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "المتوفر بالمخزون: ${UnitPackHelper.formatMixedQuantityAr(product.stockQuantity, product, includeBaseTotalIfPacked = true)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Large Unit Row (e.g., كارتون)
                if (UnitPackHelper.hasLargeUnit(product)) {
                    PackUnitStepperRow(
                        label = "${product.largeUnitName} (${Formatters.formatNumber(product.largeUnitFactor)} ${product.unit})",
                        valueText = largeText,
                        onValueChange = { largeText = it },
                        onStep = { delta ->
                            val next = ((largeText.toDoubleOrNull() ?: 0.0) + delta).coerceAtLeast(0.0)
                            largeText = Formatters.formatNumber(next).replace(",", "")
                        }
                    )
                }

                // Mid Unit Row (e.g., درزن)
                if (UnitPackHelper.hasMidUnit(product)) {
                    PackUnitStepperRow(
                        label = "${product.midUnitName} (${Formatters.formatNumber(product.midUnitFactor)} ${product.unit})",
                        valueText = midText,
                        onValueChange = { midText = it },
                        onStep = { delta ->
                            val next = ((midText.toDoubleOrNull() ?: 0.0) + delta).coerceAtLeast(0.0)
                            midText = Formatters.formatNumber(next).replace(",", "")
                        }
                    )
                }

                // Base Unit Row (e.g., قطعة)
                PackUnitStepperRow(
                    label = "${product.unit} (الوحدة الأساسية = 1)",
                    valueText = baseText,
                    onValueChange = { baseText = it },
                    onStep = { delta ->
                        val next = ((baseText.toDoubleOrNull() ?: 0.0) + delta).coerceAtLeast(0.0)
                        baseText = Formatters.formatNumber(next).replace(",", "")
                    }
                )

                OutlinedTextField(
                    value = unitPriceText,
                    onValueChange = { unitPriceText = it },
                    label = { Text("سعر الـ ${product.unit} الواحدة ($currency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Live Calculated Mixed Summary Banner
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = EmeraldLight.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("الكمية المطلوبة: $displayLabel", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.ExtraBold, color = EmeraldDeep)
                        Text(
                            "الإجمالي بالوحدة الأساسية: ${Formatters.formatNumber(totalBase)} ${product.unit}",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldDeep
                        )
                        if (UnitPackHelper.hasMidUnit(product)) {
                            Text(
                                "سعر الـ ${product.midUnitName}: ${Formatters.formatMoney(unitPriceVal * product.midUnitFactor, currency)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = InfoBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        HorizontalDivider(color = EmeraldDeep.copy(alpha = 0.2f))
                        Text(
                            "إجمالي السعر: ${Formatters.formatMoney(lineTotal, currency)}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.ExtraBold,
                            color = ProfitGreen
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = totalBase > 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep),
                onClick = { onConfirm(totalBase, unitPriceVal, displayLabel) }
            ) {
                Text("اعتماد ($displayLabel)", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("إلغاء") }
        }
    )
}

@Composable
private fun PackUnitStepperRow(
    label: String,
    valueText: String,
    onValueChange: (String) -> Unit,
    onStep: (Double) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        IconButton(onClick = { onStep(-1.0) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.RemoveCircleOutline, contentDescription = "ناقص", tint = GoldAccent)
        }
        OutlinedTextField(
            value = valueText,
            onValueChange = onValueChange,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            singleLine = true,
            modifier = Modifier.weight(1f)
        )
        IconButton(onClick = { onStep(1.0) }, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Default.AddCircleOutline, contentDescription = "زائد", tint = ProfitGreen)
        }
    }
}

@Composable
private fun SummaryRowLight(label: String, value: String, bold: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color(0xFFCCFBF1), style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall)
        Text(value, color = Color.White, style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoiceDetailScreen(
    invoice: InvoiceEntity,
    items: List<InvoiceItemEntity>,
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    var showPayDialog by remember { mutableStateOf(false) }
    var showVoidConfirm by remember { mutableStateOf(false) }
    var showEditNoteDialog by remember { mutableStateOf(false) }
    val canVoid = UserRole.canVoidOrDelete(state.activeUser?.role ?: UserRole.ADMIN)

    val customerContact = remember(invoice.contactId, state.contacts) {
        invoice.contactId?.let { cid -> state.contacts.find { it.id == cid } }
    }
    val customerWaUrl = remember(customerContact?.phone) {
        WhatsAppHelper.buildWhatsAppUrl(customerContact?.phone ?: "")
    }
    val bridgeMono = state.settings.bridgeMonochromeOnly

    fun triggerBridgePrint() {
        runCatching {
            val pdf = PdfExporter.exportInvoicePdf(
                context = context,
                settings = state.settings,
                invoice = invoice,
                items = items,
                monochrome = bridgeMono
            )
            viewModel.printPdfA4ViaBridge(pdf, "${InvoiceType.labelAr(invoice.type)} ${invoice.invoiceNumber}")
        }.onFailure { viewModel.emitMessage("تعذر تجهيز الفاتورة للطباعة: ${it.message}") }
    }

    fun triggerShareColorPdf() {
        runCatching {
            val pdf = PdfExporter.exportInvoicePdf(
                context = context,
                settings = state.settings,
                invoice = invoice,
                items = items,
                monochrome = false
            )
            ShareHelper.shareFile(context, pdf, "application/pdf", "مشاركة الفاتورة PDF ملوّن")
        }.onFailure { viewModel.emitMessage("تعذر تصدير PDF: ${it.message}") }
    }

    fun triggerShareAsImage() {
        runCatching {
            val pdf = PdfExporter.exportInvoicePdf(
                context = context,
                settings = state.settings,
                invoice = invoice,
                items = items,
                monochrome = false
            )
            val png = PdfExporter.renderPdfToShareablePng(context, pdf)
            ShareHelper.shareFile(context, png, "image/png", "مشاركة الفاتورة كصورة")
        }.onFailure { viewModel.emitMessage("تعذر إنشاء صورة الفاتورة: ${it.message}") }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("فاتورة ${invoice.invoiceNumber}", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = { triggerBridgePrint() }) {
                        Icon(Icons.Default.Print, contentDescription = "طباعة A4 عبر جسر ويندوز")
                    }
                    IconButton(onClick = { triggerShareAsImage() }) {
                        Icon(Icons.Default.Image, contentDescription = "مشاركة كصورة")
                    }
                    IconButton(onClick = { triggerShareColorPdf() }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "مشاركة PDF ملوّن")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(InvoiceType.labelAr(invoice.type), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        StatusBadge(
                            text = InvoiceStatus.labelAr(invoice.status),
                            color = when (invoice.status) {
                                InvoiceStatus.PAID -> ProfitGreen
                                InvoiceStatus.PARTIAL -> GoldAccent
                                InvoiceStatus.VOID -> Color.Gray
                                else -> LossRed
                            }
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.Badge, contentDescription = null, tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                        Text(
                            "${if (invoice.type == InvoiceType.SALE) "البائع / الأدمن" else "المُدخِل / الأدمن"}: ${invoice.createdBy.ifBlank { "المدير" }}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = EmeraldPrimary
                        )
                    }
                    Text(
                        "${if (invoice.type == InvoiceType.SALE) "العميل" else "المورد / المستورد"}: ${invoice.contactName}",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (invoice.type == InvoiceType.SALE) {
                        Text("نظام التسعير: ${PriceTier.labelAr(invoice.priceTier)}", style = MaterialTheme.typography.bodySmall, color = InfoBlue, fontWeight = FontWeight.SemiBold)
                    }
                    Text("التاريخ: ${Formatters.formatDate(invoice.dateMillis)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (invoice.dueDateMillis != null) {
                        Text("الاستحقاق: ${Formatters.formatDate(invoice.dueDateMillis)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val effectiveNote = invoice.notes.ifBlank { state.settings.invoiceDefaultNote }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = if (invoice.notes.isNotBlank()) "ملاحظة الفاتورة:" else if (effectiveNote.isNotBlank()) "الملاحظة الافتراضية للفاتورة:" else "ملاحظة الفاتورة:",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = effectiveNote.ifBlank { "لا توجد ملاحظة — اضغط لإضافة ملاحظة تظهر على الفاتورة المطبوعة" },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (effectiveNote.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            OutlinedButton(
                                onClick = { showEditNoteDialog = true },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(Icons.Default.EditNote, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (invoice.notes.isNotBlank()) "تعديل" else "إضافة", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }

            // Invoice Items Card (Clean — Barcode sticker printing removed as requested!)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("بنود الفاتورة (${items.size})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    items.forEach { item ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.productName, fontWeight = FontWeight.SemiBold)
                                val qtyLabel = if (item.quantityDisplay.isNotBlank()) {
                                    "${item.quantityDisplay} (${Formatters.formatNumber(item.quantity)} ${item.unit})"
                                } else {
                                    "${Formatters.formatNumber(item.quantity)} ${item.unit}"
                                }
                                Text(
                                    "$qtyLabel × ${Formatters.formatMoney(item.unitPrice, invoice.currency)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(Formatters.formatMoney(item.lineTotal, invoice.currency), fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    DetailAmountRow("المجموع الفرعي", Formatters.formatMoney(invoice.subtotal, invoice.currency))
                    if (invoice.discountAmount > 0.0) {
                        DetailAmountRow("الخصم", Formatters.formatMoney(invoice.discountAmount, invoice.currency))
                    }
                    if (invoice.taxAmount > 0.0) {
                        DetailAmountRow("الضريبة", Formatters.formatMoney(invoice.taxAmount, invoice.currency))
                    }
                    DetailAmountRow("الصافي الإجمالي", Formatters.formatMoney(invoice.totalAmount, invoice.currency), bold = true)
                    DetailAmountRow("المدفوع", Formatters.formatMoney(invoice.paidAmount, invoice.currency), valueColor = ProfitGreen)
                    DetailAmountRow("المتبقي", Formatters.formatMoney(invoice.remainingAmount, invoice.currency), valueColor = if (invoice.remainingAmount > 0.01) LossRed else ProfitGreen, bold = true)
                }
            }

            // Action 1: Print A4 via Windows 7 Bridge + Direct Android PrintManager option
            Button(
                onClick = { triggerBridgePrint() },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (bridgeMono) "طباعة A4 عبر الجسر (أبيض وأسود • ${state.settings.bridgePrintDpi} DPI)"
                    else "طباعة A4 عبر الجسر (ملوّن • ${state.settings.bridgePrintDpi} DPI)",
                    fontWeight = FontWeight.Bold
                )
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        val pdf = PdfExporter.exportInvoicePdf(
                            context = context,
                            settings = state.settings,
                            invoice = invoice,
                            items = items,
                            monochrome = false
                        )
                        AndroidSystemPrintHelper.printA4DocumentPdf(
                            context = context,
                            pdfFile = pdf,
                            jobTitle = "Invoice_${invoice.invoiceNumber}",
                            monochrome = false
                        ).getOrThrow()
                    }.onFailure { viewModel.emitMessage("تعذرت الطباعة المباشرة من أندرويد: ${it.message}") }
                },
                modifier = Modifier.fillMaxWidth().height(44.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Icon(Icons.Default.LocalPrintshop, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("طباعة مباشرة من أندرويد (طابعة Wi-Fi / حفظ PDF)", fontWeight = FontWeight.SemiBold)
            }

            // Action 2: Fast Share as Color Image (PNG) + Share as Color PDF
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { triggerShareAsImage() },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color(0xFF0F172A))
                ) {
                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("مشاركة كصورة", fontWeight = FontWeight.Bold)
                }
                Button(
                    onClick = { triggerShareColorPdf() },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("PDF ملوّن", fontWeight = FontWeight.Bold)
                }
            }

            // Action 3: Direct WhatsApp Business Customer Chat + Send Invoice Image via WhatsApp Business!
            if (customerContact != null && customerWaUrl.isNotBlank()) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = InvoiceWhatsAppGreen.copy(alpha = 0.10f))
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, tint = InvoiceWhatsAppGreen)
                            Column(modifier = Modifier.weight(1f)) {
                                Text("واتساب بزنس العميل المباشر (${customerContact.name})", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = InvoiceWhatsAppGreen)
                                Text(customerWaUrl, style = MaterialTheme.typography.labelSmall, color = InvoiceWhatsAppGreen, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    runCatching {
                                        val pdf = PdfExporter.exportInvoicePdf(context, state.settings, invoice, items, monochrome = false)
                                        val png = PdfExporter.renderPdfToShareablePng(context, pdf)
                                        WhatsAppHelper.shareImageToWhatsApp(
                                            context = context,
                                            imageFile = png,
                                            rawPhone = customerContact.phone,
                                            caption = "فاتورة رقم ${invoice.invoiceNumber} — الإجمالي: ${Formatters.formatMoney(invoice.totalAmount, invoice.currency)} (${state.settings.companyName})"
                                        )
                                    }.onFailure { viewModel.emitMessage("تعذر إرسال صورة الفاتورة: ${it.message}") }
                                },
                                modifier = Modifier.weight(1.25f),
                                colors = ButtonDefaults.buttonColors(containerColor = InvoiceWhatsAppGreen)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("إرسال لواتساب بزنس", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    val ok = WhatsAppHelper.openWhatsAppChat(
                                        context,
                                        customerContact.phone,
                                        "السلام عليكم ${customerContact.name}، مرفق لكم فاتورة رقم ${invoice.invoiceNumber} بقيمة ${Formatters.formatMoney(invoice.totalAmount, invoice.currency)}."
                                    )
                                    if (!ok) viewModel.emitMessage("تعذر فتح تطبيق واتساب بزنس")
                                },
                                modifier = Modifier.weight(0.95f)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, tint = InvoiceWhatsAppGreen, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("فتح بزنس", style = MaterialTheme.typography.labelMedium, color = InvoiceWhatsAppGreen, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (invoice.remainingAmount > 0.01 && invoice.status != InvoiceStatus.VOID) {
                Button(
                    onClick = { showPayDialog = true },
                    modifier = Modifier.fillMaxWidth().height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ProfitGreen)
                ) {
                    Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تسديد دفعة على الفاتورة", fontWeight = FontWeight.Bold)
                }
            }

            if (canVoid && invoice.status != InvoiceStatus.VOID) {
                OutlinedButton(
                    onClick = { showVoidConfirm = true },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = LossRed)
                ) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("إلغاء الفاتورة وعكس القيود والمخزون")
                }
            }
        }
    }

    if (showPayDialog) {
        val cashAccounts = state.accounts.filter {
            it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK)
        }
        var payAmtText by remember { mutableStateOf(Formatters.formatNumber(invoice.remainingAmount).replace(",", "")) }
        var selectedCash by remember { mutableStateOf(cashAccounts.find { it.currency.equals(invoice.currency, true) } ?: cashAccounts.firstOrNull()) }

        AlertDialog(
            onDismissRequest = { showPayDialog = false },
            title = { Text("تسديد دفعة على ${invoice.invoiceNumber}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = payAmtText,
                        onValueChange = { payAmtText = it },
                        label = { Text("المبلغ (${invoice.currency})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (cashAccounts.isNotEmpty()) {
                        DropdownPickerField(
                            label = "الصندوق / البنك",
                            selectedText = selectedCash?.nameAr ?: "",
                            options = cashAccounts,
                            itemLabel = { "${it.code} - ${it.nameAr}" },
                            onSelect = { selectedCash = it }
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val amt = payAmtText.toDoubleOrNull()?.takeIf { it > 0 } ?: return@Button
                    val cashAcc = selectedCash ?: return@Button
                    val counterCode = if (invoice.type == InvoiceType.SALE) SystemAccountCode.ACCOUNTS_RECEIVABLE else SystemAccountCode.ACCOUNTS_PAYABLE
                    val counterAcc = state.accounts.find { it.code == counterCode } ?: return@Button
                    viewModel.createVoucher(
                        type = if (invoice.type == InvoiceType.SALE) VoucherType.RECEIPT else VoucherType.PAYMENT,
                        dateMillis = System.currentTimeMillis(),
                        contactId = invoice.contactId,
                        contactName = invoice.contactName,
                        invoiceId = invoice.id,
                        installmentId = null,
                        cashAccountId = cashAcc.id,
                        counterAccountId = counterAcc.id,
                        amount = amt,
                        currency = invoice.currency,
                        exchangeRate = invoice.exchangeRate,
                        description = "تسديد دفعة فاتورة ${invoice.invoiceNumber}",
                        onSuccess = { showPayDialog = false }
                    )
                }) { Text("تأكيد التسديد") }
            },
            dismissButton = { TextButton(onClick = { showPayDialog = false }) { Text("إلغاء") } }
        )
    }

    if (showVoidConfirm) {
        AlertDialog(
            onDismissRequest = { showVoidConfirm = false },
            title = { Text("تأكيد إلغاء الفاتورة", fontWeight = FontWeight.Bold) },
            text = { Text("سيتم إنشاء قيد عكسي متوازن وإرجاع كميات المخزون وتعديل رصيد الجهة تلقائياً. هل تريد المتابعة؟") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.voidInvoice(invoice.id) {
                            showVoidConfirm = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) { Text("نعم، إلغاء الفاتورة") }
            },
            dismissButton = { TextButton(onClick = { showVoidConfirm = false }) { Text("تراجع") } }
        )
    }

    if (showEditNoteDialog) {
        var editedNote by remember(invoice.id, invoice.notes) { mutableStateOf(invoice.notes) }
        AlertDialog(
            onDismissRequest = { showEditNoteDialog = false },
            title = { Text("ملاحظة الفاتورة ${invoice.invoiceNumber}", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "تظهر هذه الملاحظة أسفل الفاتورة عند الطباعة A4 عبر الجسر أو المشاركة كـ PDF أو صورة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = editedNote,
                        onValueChange = { editedNote = it },
                        label = { Text("نص الملاحظة") },
                        placeholder = { Text("مثال: البضاعة لا تُرد بعد الاستلام / ضمان 6 أشهر...") },
                        minLines = 3,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (state.settings.invoiceDefaultNote.isNotBlank()) {
                            TextButton(
                                onClick = { editedNote = state.settings.invoiceDefaultNote },
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Text("إدراج الملاحظة الافتراضية", style = MaterialTheme.typography.labelSmall)
                            }
                        } else {
                            Spacer(Modifier.width(1.dp))
                        }
                        if (editedNote.isNotBlank()) {
                            TextButton(
                                onClick = { editedNote = "" },
                                contentPadding = PaddingValues(horizontal = 6.dp)
                            ) {
                                Text("مسح النص", style = MaterialTheme.typography.labelSmall, color = LossRed)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.updateInvoiceNotes(invoice.id, editedNote) {
                        showEditNoteDialog = false
                    }
                }) { Text("حفظ الملاحظة") }
            },
            dismissButton = {
                TextButton(onClick = { showEditNoteDialog = false }) { Text("إلغاء") }
            }
        )
    }
}

@Composable
private fun DetailAmountRow(label: String, value: String, valueColor: Color = MaterialTheme.colorScheme.onSurface, bold: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(value, style = MaterialTheme.typography.bodyMedium, color = valueColor, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}
