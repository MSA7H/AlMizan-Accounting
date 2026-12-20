package com.almizan.accounting.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.almizan.accounting.data.local.entity.ContactEntity
import com.almizan.accounting.data.local.entity.ContactType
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
fun ContactsScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) } // 0 = Customers, 1 = Suppliers
    var search by remember { mutableStateOf("") }
    var editingContact by remember { mutableStateOf<ContactEntity?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var viewingContactId by remember { mutableStateOf<Long?>(null) }

    val viewingContact = viewingContactId?.let { id -> state.contacts.find { it.id == id } }
    if (viewingContact != null) {
        ContactStatementScreen(
            contact = viewingContact,
            state = state,
            viewModel = viewModel,
            onBack = { viewingContactId = null }
        )
        return
    }

    val currentType = if (selectedTab == 0) ContactType.CUSTOMER else ContactType.SUPPLIER
    val filtered = remember(state.contacts, currentType, search) {
        state.contacts.filter { c ->
            c.type == currentType &&
                (search.isBlank() || c.name.contains(search, true) || c.phone.contains(search, true))
        }
    }
    val totalBalance = remember(filtered) { filtered.sumOf { it.balanceBase } }
    val baseCur = state.settings.baseCurrency

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("العملاء والموردين", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White
                )
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = EmeraldDeep,
                contentColor = Color.White,
                icon = { Icon(Icons.Default.Add, contentDescription = null) },
                text = { Text(if (selectedTab == 0) "عميل جديد" else "مورد جديد") }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { selectedTab = 0 }, text = { Text("العملاء (${state.contacts.count { it.type == ContactType.CUSTOMER }})") })
                Tab(selected = selectedTab == 1, onClick = { selectedTab = 1 }, text = { Text("الموردين (${state.contacts.count { it.type == ContactType.SUPPLIER }})") })
            }

            Surface(color = EmeraldLight, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(if (selectedTab == 0) "إجمالي ذمم العملاء (لنا)" else "إجمالي ذمم الموردين (علينا)", color = EmeraldDeep, fontWeight = FontWeight.SemiBold)
                    Text(Formatters.formatMoney(totalBalance, baseCur), color = EmeraldDeep, fontWeight = FontWeight.Bold)
                }
            }

            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                placeholder = { Text("بحث بالاسم أو الهاتف...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            )

            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (filtered.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.People,
                            title = if (selectedTab == 0) "لا يوجد عملاء مسجلون" else "لا يوجد موردون مسجلون",
                            subtitle = "أضف بيانات العملاء والموردين لمتابعة كشوفات الحساب والذمم والحدود الائتمانية.",
                            actionLabel = if (selectedTab == 0) "إضافة عميل" else "إضافة مورد",
                            onAction = { showAddDialog = true }
                        )
                    }
                }
                items(filtered, key = { it.id }) { contact ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewingContactId = contact.id },
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(contact.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                if (contact.phone.isNotBlank()) {
                                    Text("${contact.phone} ${if (contact.address.isNotBlank()) "• ${contact.address}" else ""}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (contact.creditLimit > 0 && contact.balanceBase > contact.creditLimit) {
                                    Spacer(Modifier.height(4.dp))
                                    StatusBadge("تجاوز حد الائتمان!", LossRed)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    Formatters.formatMoney(contact.balanceBase, baseCur),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (contact.balanceBase > 0.01) LossRed else ProfitGreen
                                )
                                Row {
                                    IconButton(onClick = { editingContact = contact }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Edit, contentDescription = "تعديل", tint = InfoBlue, modifier = Modifier.size(18.dp))
                                    }
                                    IconButton(onClick = { viewingContactId = contact.id }, modifier = Modifier.size(32.dp)) {
                                        Icon(Icons.Default.Description, contentDescription = "كشف حساب", tint = EmeraldPrimary, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(72.dp)) }
            }
        }
    }

    if (showAddDialog || editingContact != null) {
        ContactEditorDialog(
            existing = editingContact,
            defaultType = currentType,
            onDismiss = {
                showAddDialog = false
                editingContact = null
            },
            onSave = { c ->
                viewModel.saveContact(c) {
                    showAddDialog = false
                    editingContact = null
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContactStatementScreen(
    contact: ContactEntity,
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val rows = remember(contact.id, state.invoices, state.vouchers) {
        viewModel.computeContactStatement(contact)
    }
    val baseCur = state.settings.baseCurrency

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("كشف حساب: ${contact.name}", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                ),
                actions = {
                    IconButton(onClick = {
                        runCatching {
                            val pdf = PdfExporter.exportContactStatementPdf(context, state.settings, contact, rows)
                            viewModel.printPdfA4ViaBridge(pdf, "كشف حساب ${contact.name}")
                        }.onFailure { viewModel.emitMessage("تعذر تجهيز كشف الحساب للطباعة: ${it.message}") }
                    }) {
                        Icon(Icons.Default.Print, contentDescription = "طباعة A4 عبر جسر ويندوز")
                    }
                    IconButton(onClick = {
                        runCatching {
                            val pdf = PdfExporter.exportContactStatementPdf(context, state.settings, contact, rows)
                            ShareHelper.shareFile(context, pdf, "application/pdf", "مشاركة كشف الحساب PDF")
                        }.onFailure { viewModel.emitMessage("تعذر التصدير: ${it.message}") }
                    }) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = "PDF")
                    }
                    IconButton(onClick = {
                        runCatching {
                            val csv = CsvExporter.exportContactStatementCsv(context, contact, rows)
                            ShareHelper.shareFile(context, csv, "text/csv", "مشاركة كشف الحساب CSV")
                        }.onFailure { viewModel.emitMessage("تعذر التصدير: ${it.message}") }
                    }) {
                        Icon(Icons.Default.Share, contentDescription = "CSV")
                    }
                }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
            Surface(color = EmeraldLight, modifier = Modifier.fillMaxWidth()) {
                Row(modifier = Modifier.padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column {
                        Text(ContactType.labelAr(contact.type), style = MaterialTheme.typography.labelMedium, color = EmeraldDeep)
                        if (contact.phone.isNotBlank()) Text(contact.phone, style = MaterialTheme.typography.bodySmall, color = EmeraldDeep)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("الرصيد المستحق", style = MaterialTheme.typography.labelSmall, color = EmeraldDeep)
                        Text(
                            Formatters.formatMoney(contact.balanceBase, baseCur),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (contact.balanceBase > 0.01) LossRed else ProfitGreen
                        )
                    }
                }
            }

            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (rows.isEmpty()) {
                    item {
                        EmptyStateCard(Icons.Default.Description, "لا توجد معاملات مسجلة", "ستظهر هنا كافة الفواتير والدفعات والسندات مع الرصيد المتراكم.")
                    }
                }
                items(rows) { row ->
                    Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${row.referenceNumber} • ${row.typeLabel}", fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                                Text(Formatters.formatDate(row.dateMillis), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(row.description, style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.height(6.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                if (row.debit > 0) {
                                    Text("عليه / فاتورة: ${Formatters.formatMoney(row.debit, baseCur)}", style = MaterialTheme.typography.labelSmall, color = LossRed)
                                } else {
                                    Text("له / تسديد: ${Formatters.formatMoney(row.credit, baseCur)}", style = MaterialTheme.typography.labelSmall, color = ProfitGreen)
                                }
                                Text("الرصيد: ${Formatters.formatMoney(row.runningBalance, baseCur)}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ContactEditorDialog(
    existing: ContactEntity?,
    defaultType: String,
    onDismiss: () -> Unit,
    onSave: (ContactEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var phone by remember { mutableStateOf(existing?.phone ?: "") }
    var address by remember { mutableStateOf(existing?.address ?: "") }
    var creditLimit by remember { mutableStateOf(existing?.creditLimit?.let { if (it > 0) Formatters.formatNumber(it).replace(",", "") else "" } ?: "") }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة ${ContactType.labelAr(defaultType)}" else "تعديل البيانات", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("الاسم الكامل / الشركة *") }, singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("رقم الهاتف") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), singleLine = true)
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("العنوان") }, singleLine = true)
                OutlinedTextField(value = creditLimit, onValueChange = { creditLimit = it }, label = { Text("الحد الائتماني (اختياري)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("ملاحظات") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = {
                if (name.isBlank()) return@Button
                onSave(
                    (existing ?: ContactEntity(name = name, type = defaultType)).copy(
                        name = name.trim(),
                        phone = phone.trim(),
                        address = address.trim(),
                        creditLimit = creditLimit.toDoubleOrNull() ?: 0.0,
                        notes = notes.trim()
                    )
                )
            }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}
