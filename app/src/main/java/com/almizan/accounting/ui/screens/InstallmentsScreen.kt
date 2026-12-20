package com.almizan.accounting.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.InstallmentEntity
import com.almizan.accounting.data.local.entity.InstallmentStatus
import com.almizan.accounting.data.local.entity.SystemAccountCode
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.EmptyStateCard
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InstallmentsScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    var tab by remember { mutableStateOf(0) } // 0 = Overdue & Pending, 1 = Paid
    var payingInstallment by remember { mutableStateOf<InstallmentEntity?>(null) }

    val now = System.currentTimeMillis()
    val pending = remember(state.installments) { state.installments.filter { it.status == InstallmentStatus.PENDING } }
    val paid = remember(state.installments) { state.installments.filter { it.status == InstallmentStatus.PAID } }
    val overdueCount = remember(pending) { pending.count { it.dueDateMillis < now } }
    val totalPendingBase = remember(pending) { pending.sumOf { it.baseAmount } }
    val baseCur = state.settings.baseCurrency

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الأقساط والذمم المستحقة", fontWeight = FontWeight.Bold) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع") } },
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
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(shape = RoundedCornerShape(14.dp), color = LossRedBg, modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("أقساط متأخرة", style = MaterialTheme.typography.labelSmall, color = LossRed)
                        Text("$overdueCount قسط", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = LossRed)
                    }
                }
                Surface(shape = RoundedCornerShape(14.dp), color = EmeraldLight, modifier = Modifier.weight(1f)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("إجمالي المتبقي", style = MaterialTheme.typography.labelSmall, color = EmeraldDeep)
                        Text(Formatters.formatMoney(totalPendingBase, baseCur), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = EmeraldDeep)
                    }
                }
            }

            TabRow(selectedTabIndex = tab) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("المستحقة (${pending.size})") })
                Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("المدفوعة (${paid.size})") })
            }

            val list = if (tab == 0) pending else paid
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.isEmpty()) {
                    item {
                        EmptyStateCard(
                            icon = Icons.Default.Schedule,
                            title = if (tab == 0) "لا توجد أقساط مستحقة حالياً" else "لا توجد أقساط مسددة بعد",
                            subtitle = "عند إنشاء فاتورة آجلة أو جزئية يمكنك تفعيل جدولة الأقساط تلقائياً لمتابعتها هنا."
                        )
                    }
                }
                items(list, key = { it.id }) { inst ->
                    val isOverdue = inst.status == InstallmentStatus.PENDING && inst.dueDateMillis < now
                    val isReceivable = inst.type == "RECEIVABLE"
                    Card(
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(inst.contactName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                StatusBadge(
                                    text = when {
                                        inst.status == InstallmentStatus.PAID -> "مدفوع ✓"
                                        isOverdue -> "متأخر!"
                                        else -> "قادم"
                                    },
                                    color = when {
                                        inst.status == InstallmentStatus.PAID -> ProfitGreen
                                        isOverdue -> LossRed
                                        else -> GoldAccent
                                    }
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${if (isReceivable) "تحصيل من عميل" else "دفع لمورد"} • قسط ${inst.installmentNumber} من ${inst.totalInstallments} (${inst.invoiceNumber})",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text("تاريخ الاستحقاق: ${Formatters.formatDate(inst.dueDateMillis)}", style = MaterialTheme.typography.labelMedium, color = if (isOverdue) LossRed else MaterialTheme.colorScheme.onSurface)
                                    Text(
                                        Formatters.formatMoney(inst.amount, inst.currency),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldPrimary
                                    )
                                }
                                if (inst.status == InstallmentStatus.PENDING) {
                                    Button(
                                        onClick = { payingInstallment = inst },
                                        colors = ButtonDefaults.buttonColors(containerColor = if (isReceivable) ProfitGreen else InfoBlue)
                                    ) {
                                        Text(if (isReceivable) "تحصيل القسط" else "تسديد القسط")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    payingInstallment?.let { inst ->
        val cashAccounts = state.accounts.filter {
            it.code in listOf(SystemAccountCode.CASH_IQD, SystemAccountCode.CASH_USD, SystemAccountCode.BANK)
        }
        var selectedCash by remember {
            mutableStateOf(cashAccounts.find { it.currency.equals(inst.currency, true) } ?: cashAccounts.firstOrNull())
        }

        AlertDialog(
            onDismissRequest = { payingInstallment = null },
            title = { Text("تأكيد تسديد القسط", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("الجهة: ${inst.contactName}")
                    Text("المبلغ: ${Formatters.formatMoney(inst.amount, inst.currency)}", fontWeight = FontWeight.Bold, color = EmeraldPrimary)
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
                    val acc = selectedCash ?: return@Button
                    viewModel.payInstallment(inst.id, acc.id) { payingInstallment = null }
                }) { Text("تأكيد وترحيل السند") }
            },
            dismissButton = { TextButton(onClick = { payingInstallment = null }) { Text("إلغاء") } }
        )
    }
}
