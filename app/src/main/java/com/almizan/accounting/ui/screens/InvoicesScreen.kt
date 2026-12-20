package com.almizan.accounting.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.*
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.domain.InvoiceDraftItem
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.EmptyStateCard
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.CsvExporter
import com.almizan.accounting.util.Formatters
import com.almizan.accounting.util.PdfExporter
import com.almizan.accounting.util.ShareHelper

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InvoicesScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    initialCreateType: String? = null,
    onConsumedInitialCreate: () -> Unit = {}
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

    if (creatingType != null) {
        CreateInvoiceScreen(
            invoiceType = creatingType!!,
            state = state,
            viewModel = viewModel,
            onDismiss = { creatingType = null }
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
        state.invoices.filter { inv ->
            val tabOk = when (filterTab) {
                "SALE" -> inv.type == InvoiceType.SALE
                "PURCHASE" -> inv.type == InvoiceType.PURCHASE
                "UNPAID" -> inv.status == InvoiceStatus.UNPAID || inv.status == InvoiceStatus.PARTIAL
                else -> true
            }
            val queryOk = searchQuery.isBlank() ||
                inv.invoiceNumber.contains(searchQuery, ignoreCase = true) ||
                inv.contactName.contains(searchQuery, ignoreCase = true)
            tabOk && queryOk
        }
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
                    text = { Text("فاتورة بيع") }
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
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("بحث برقم الفاتورة أو اسم العميل/المورد...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf("ALL" to "الكل", "SALE" to "مبيعات", "PURCHASE" to "مشتريات", "UNPAID" to "آجل/ذمم").forEach { (key, label) ->
                    FilterChip(
                        selected = filterTab == key,
                        onClick = { filterTab = key },
                        label = { Text(label) }
                    )
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (filtered.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            title = "لا توجد فواتير",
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
                            .clickable { selectedInvoiceId = inv.id },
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
                            Text(inv.contactName, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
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
    onDismiss: () -> Unit
) {
    val isSale = invoiceType == InvoiceType.SALE
    val contacts = remember(state.contacts, isSale) {
        state.contacts.filter { it.type == if (isSale) ContactType.CUSTOMER else ContactType.SUPPLIER }
    }
    val cashAccounts = remember(state.accounts) {
        state.accounts.filter {
            it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK)
        }
    }

    var selectedContact by remember { mutableStateOf<ContactEntity?>(null) }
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
    var notes by remember { mutableStateOf("") }

    val draftItems = remember { mutableStateListOf<InvoiceDraftItem>() }
    var showAddItemDialog by remember { mutableStateOf(false) }

    val exchangeRate = exchangeRateText.toDoubleOrNull()?.takeIf { it > 0 } ?: state.settings.exchangeRate
    val discount = discountText.toDoubleOrNull() ?: 0.0
    val taxRate = taxRateText.toDoubleOrNull() ?: 0.0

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
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = if (isSale) EmeraldDeep else InfoBlue,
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Party & Currency
            DropdownPickerField(
                label = if (isSale) "العميل (اختياري للنقدي)" else "المورد (اختياري للنقدي)",
                selectedText = selectedContact?.name ?: if (isSale) "عميل نقدي مباشر" else "مورد نقدي مباشر",
                options = listOf<ContactEntity?>(null) + contacts,
                itemLabel = { it?.name ?: if (isSale) "عميل نقدي مباشر" else "مورد نقدي مباشر" },
                onSelect = { selectedContact = it }
            )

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

            // Items Section
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("الأصناف (${draftItems.size})", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        FilledTonalButton(onClick = { showAddItemDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("إضافة صنف")
                        }
                    }
                    if (draftItems.isEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text("لم يتم إضافة أصناف بعد", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Spacer(Modifier.height(8.dp))
                        draftItems.forEachIndexed { idx, item ->
                            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.productName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        "${Formatters.formatNumber(item.quantity)} ${item.unit} × ${Formatters.formatMoney(item.unitPrice, currency)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    Formatters.formatMoney(item.quantity * item.unitPrice, currency),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = EmeraldPrimary
                                )
                                IconButton(onClick = { draftItems.removeAt(idx) }) {
                                    Icon(Icons.Default.Delete, contentDescription = "حذف", tint = LossRed, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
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
                        onSuccess = { onDismiss() }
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
                Text("حفظ وترحيل الفاتورة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
        }
    }

    if (showAddItemDialog) {
        AddInvoiceItemDialog(
            products = state.products,
            isSale = isSale,
            invoiceCurrency = currency,
            baseCurrency = state.settings.baseCurrency,
            exchangeRate = exchangeRate,
            onDismiss = { showAddItemDialog = false },
            onAdd = {
                draftItems.add(it)
                showAddItemDialog = false
            }
        )
    }
}

@Composable
private fun SummaryRowLight(label: String, value: String, bold: Boolean = false) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color(0xFFCCFBF1), style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall)
        Text(value, color = Color.White, style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold)
    }
}

@Composable
private fun AddInvoiceItemDialog(
    products: List<ProductEntity>,
    isSale: Boolean,
    invoiceCurrency: String,
    baseCurrency: String,
    exchangeRate: Double,
    onDismiss: () -> Unit,
    onAdd: (InvoiceDraftItem) -> Unit
) {
    var selectedProduct by remember { mutableStateOf<ProductEntity?>(products.firstOrNull()) }
    var customName by remember { mutableStateOf("") }
    var qtyText by remember { mutableStateOf("1") }

    fun defaultPriceFor(p: ProductEntity?): String {
        if (p == null) return "0"
        val basePrice = if (isSale) p.salePrice else p.purchasePrice
        val converted = AccountingCalculator.fromBaseCurrency(basePrice, invoiceCurrency, baseCurrency, exchangeRate)
        return Formatters.formatNumber(converted).replace(",", "")
    }

    var priceText by remember(selectedProduct) { mutableStateOf(defaultPriceFor(selectedProduct)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("إضافة صنف للفاتورة", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (products.isNotEmpty()) {
                    DropdownPickerField(
                        label = "اختر من المخزون",
                        selectedText = selectedProduct?.let { "${it.name} (متوفر: ${Formatters.formatNumber(it.stockQuantity)})" } ?: "صنف يدوي / خدمة",
                        options = products + listOf<ProductEntity?>(null),
                        itemLabel = { p ->
                            p?.let { "${it.name} — رصيد: ${Formatters.formatNumber(it.stockQuantity)}" } ?: "صنف يدوي / خدمة غير مخزنية"
                        },
                        onSelect = {
                            selectedProduct = it
                            priceText = defaultPriceFor(it)
                        }
                    )
                }
                if (selectedProduct == null) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("اسم الصنف أو الخدمة") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = qtyText,
                        onValueChange = { qtyText = it },
                        label = { Text("الكمية") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = priceText,
                        onValueChange = { priceText = it },
                        label = { Text("السعر ($invoiceCurrency)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                val qty = qtyText.toDoubleOrNull()?.takeIf { it > 0 } ?: return@Button
                val price = priceText.toDoubleOrNull()?.takeIf { it >= 0 } ?: return@Button
                val p = selectedProduct
                val name = p?.name ?: customName.trim().ifBlank { return@Button }
                onAdd(
                    InvoiceDraftItem(
                        productId = p?.id,
                        productName = name,
                        unit = p?.unit ?: "قطعة",
                        quantity = qty,
                        unitPrice = price,
                        costPriceBase = p?.purchasePrice ?: 0.0
                    )
                )
            }) { Text("إضافة") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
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
    val context = LocalContext.current
    var showPayDialog by remember { mutableStateOf(false) }
    var showVoidConfirm by remember { mutableStateOf(false) }
    var barcodeItemProduct by remember { mutableStateOf<Pair<ProductEntity, Int>?>(null) }
    val canVoid = UserRole.canVoidOrDelete(state.activeUser?.role ?: UserRole.ADMIN)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("تفاصيل ${invoice.invoiceNumber}", fontWeight = FontWeight.Bold) },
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
                    IconButton(onClick = {
                        runCatching {
                            val pdf = PdfExporter.exportInvoicePdf(context, state.settings, invoice, items)
                            viewModel.printPdfA4ViaBridge(pdf, "${InvoiceType.labelAr(invoice.type)} ${invoice.invoiceNumber}")
                        }.onFailure { viewModel.emitMessage("تعذر تجهيز الفاتورة للطباعة: ${it.message}") }
                    }) {
                        Icon(Icons.Default.Print, contentDescription = "طباعة A4 عبر جسر ويندوز")
                    }
                    IconButton(onClick = {
                        runCatching {
                            val pdf = PdfExporter.exportInvoicePdf(context, state.settings, invoice, items)
                            ShareHelper.shareFile(context, pdf, "application/pdf", "مشاركة فاتورة PDF")
                        }.onFailure { viewModel.emitMessage("تعذر تصدير PDF: ${it.message}") }
                    }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "تصدير PDF")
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
                    Text("الجهة: ${invoice.contactName}", style = MaterialTheme.typography.bodyLarge)
                    Text("التاريخ: ${Formatters.formatDate(invoice.dateMillis)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (invoice.dueDateMillis != null) {
                        Text("الاستحقاق: ${Formatters.formatDate(invoice.dueDateMillis)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (invoice.notes.isNotBlank()) {
                        Text("ملاحظات: ${invoice.notes}", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("بنود الفاتورة (اضغط أيقونة الباركود لطباعة ملصق TSPL)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    items.forEach { item ->
                        HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.productName, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "${Formatters.formatNumber(item.quantity)} ${item.unit} × ${Formatters.formatMoney(item.unitPrice, invoice.currency)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(Formatters.formatMoney(item.lineTotal, invoice.currency), fontWeight = FontWeight.Bold)
                            IconButton(
                                onClick = {
                                    val existingProd = item.productId?.let { pid -> state.products.find { it.id == pid } }
                                    val resolved = existingProd ?: ProductEntity(
                                        id = item.id,
                                        sku = "ITM-${item.id}",
                                        name = item.productName,
                                        unit = item.unit,
                                        salePrice = AccountingCalculator.toBaseCurrency(item.unitPrice, invoice.currency, state.settings.baseCurrency, invoice.exchangeRate)
                                    )
                                    barcodeItemProduct = resolved to item.quantity.toInt().coerceIn(1, 50)
                                }
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = "ملصق باركود TSPL", tint = EmeraldPrimary)
                            }
                        }
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                    DetailAmountRow("المجموع الفرعي", Formatters.formatMoney(invoice.subtotal, invoice.currency))
                    DetailAmountRow("الخصم", Formatters.formatMoney(invoice.discountAmount, invoice.currency))
                    DetailAmountRow("الضريبة", Formatters.formatMoney(invoice.taxAmount, invoice.currency))
                    DetailAmountRow("الصافي الإجمالي", Formatters.formatMoney(invoice.totalAmount, invoice.currency), bold = true)
                    DetailAmountRow("المدفوع", Formatters.formatMoney(invoice.paidAmount, invoice.currency), valueColor = ProfitGreen)
                    DetailAmountRow("المتبقي", Formatters.formatMoney(invoice.remainingAmount, invoice.currency), valueColor = if (invoice.remainingAmount > 0.01) LossRed else ProfitGreen, bold = true)
                }
            }

            // Action Buttons (Print A4 Bridge + PDF + Payment)
            Button(
                onClick = {
                    runCatching {
                        val pdf = PdfExporter.exportInvoicePdf(context, state.settings, invoice, items)
                        viewModel.printPdfA4ViaBridge(pdf, "${InvoiceType.labelAr(invoice.type)} ${invoice.invoiceNumber}")
                    }.onFailure { viewModel.emitMessage("تعذر تجهيز الطباعة A4: ${it.message}") }
                },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
            ) {
                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("طباعة A4 فورية (عبر جسر ويندوز 7)", fontWeight = FontWeight.Bold)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        runCatching {
                            val pdf = PdfExporter.exportInvoicePdf(context, state.settings, invoice, items)
                            ShareHelper.shareFile(context, pdf, "application/pdf", "مشاركة الفاتورة PDF")
                        }.onFailure { viewModel.emitMessage("تعذر تصدير PDF: ${it.message}") }
                    },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("مشاركة PDF")
                }
                if (invoice.remainingAmount > 0.01 && invoice.status != InvoiceStatus.VOID) {
                    Button(
                        onClick = { showPayDialog = true },
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ProfitGreen)
                    ) {
                        Icon(Icons.Default.Payment, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("تسديد دفعة")
                    }
                }
            }

            barcodeItemProduct?.let { (prod, qty) ->
                com.almizan.accounting.ui.components.BarcodePrintDialog(
                    product = prod,
                    settings = state.settings,
                    initialCopies = qty,
                    onDismiss = { barcodeItemProduct = null },
                    onMessage = { viewModel.emitMessage(it) }
                )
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
