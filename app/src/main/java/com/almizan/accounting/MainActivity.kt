package com.almizan.accounting

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.almizan.accounting.data.local.entity.ContactType
import com.almizan.accounting.data.local.entity.InvoiceType
import com.almizan.accounting.data.local.entity.LabelPrintAlgorithm
import com.almizan.accounting.data.local.entity.SyncMode
import com.almizan.accounting.data.local.entity.UserRole
import com.almizan.accounting.ui.components.SectionHeader
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.screens.*
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AlMizanApp
        setContent {
            val viewModel: AccountingViewModel = viewModel(factory = AccountingViewModel.Factory(app.repository))
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                AlMizanTheme(darkTheme = state.settings.darkMode) {
                    AlMizanRoot(state = state, viewModel = viewModel)
                }
            }
        }
    }
}

private enum class MainTab(val label: String, val icon: ImageVector) {
    DASHBOARD("الرئيسية", Icons.Default.Dashboard),
    INVOICES("الفواتير", Icons.AutoMirrored.Filled.ReceiptLong),
    INVENTORY("المخزون", Icons.Default.Inventory2),
    ACCOUNTING("المالية", Icons.Default.AccountBalanceWallet),
    MORE("الإدارة", Icons.Default.GridView)
}

private enum class SubScreen {
    NONE, CONTACTS, INSTALLMENTS, REPORTS, SETTINGS
}

@Composable
private fun AlMizanRoot(
    state: AppUiState,
    viewModel: AccountingViewModel
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    if (!state.isReady) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(EmeraldDeep, EmeraldPrimary))),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = GoldAccent)
                Spacer(Modifier.height(14.dp))
                Text("جاري تهيئة نظام الميزان المحاسبي...", color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
        }
        return
    }

    if (!state.isUnlocked && state.settings.pinEnabled) {
        PinLockScreen(
            companyName = state.settings.companyName,
            users = state.users,
            initialUser = state.activeUser,
            onVerifyPin = { user, pin -> viewModel.verifyPin(user, pin) }
        )
        return
    }

    var currentTab by remember { mutableStateOf(MainTab.DASHBOARD) }
    val tabHistory = remember { mutableStateListOf<MainTab>() }
    var subScreen by remember { mutableStateOf(SubScreen.NONE) }
    var contactsInitialTab by remember { mutableStateOf(0) }
    var pendingInvoiceCreateType by remember { mutableStateOf<String?>(null) }
    var pendingOpenInvoiceId by remember { mutableStateOf<Long?>(null) }
    var settingsInitialCategory by remember { mutableStateOf(-1) }
    var accountingInitialTab by remember { mutableStateOf(0) }
    var accountingInitialAdvancedTab by remember { mutableStateOf(0) }
    var lastBackPressMs by remember { mutableStateOf(0L) }

    fun navigateToTab(target: MainTab) {
        if (target != currentTab) {
            tabHistory.add(currentTab)
            if (tabHistory.size > 12) tabHistory.removeAt(0)
            currentTab = target
        }
        subScreen = SubScreen.NONE
    }

    fun openSettingsAt(categoryIdx: Int = -1) {
        settingsInitialCategory = categoryIdx
        subScreen = SubScreen.SETTINGS
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    BackHandler(enabled = true) {
        when {
            subScreen != SubScreen.NONE -> {
                subScreen = SubScreen.NONE
            }
            tabHistory.isNotEmpty() -> {
                currentTab = tabHistory.removeAt(tabHistory.lastIndex)
            }
            currentTab != MainTab.DASHBOARD -> {
                currentTab = MainTab.DASHBOARD
            }
            else -> {
                val now = System.currentTimeMillis()
                if (now - lastBackPressMs <= 2200L) {
                    (context as? Activity)?.finish()
                } else {
                    lastBackPressMs = now
                    scope.launch {
                        snackbarHostState.currentSnackbarData?.dismiss()
                        snackbarHostState.showSnackbar("اضغط زر الرجوع مرة أخرى للخروج من التطبيق", duration = SnackbarDuration.Short)
                    }
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (subScreen == SubScreen.NONE) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        MainTab.entries.forEach { tab ->
                            val badgeCount = when (tab) {
                                MainTab.INVENTORY -> state.dashboard.lowStockCount.takeIf { it > 0 }
                                MainTab.MORE -> state.dashboard.overdueInstallmentsCount.takeIf { it > 0 }
                                else -> null
                            }
                            NavigationBarItem(
                                selected = currentTab == tab,
                                onClick = {
                                    if (tab == MainTab.ACCOUNTING && currentTab != MainTab.ACCOUNTING) {
                                        accountingInitialTab = 0
                                    }
                                    navigateToTab(tab)
                                },
                                icon = {
                                    if (badgeCount != null) {
                                        BadgedBox(
                                            badge = {
                                                Badge(
                                                    containerColor = if (tab == MainTab.MORE) LossRed else GoldAccent,
                                                    contentColor = Color.White
                                                ) {
                                                    Text(badgeCount.toString())
                                                }
                                            }
                                        ) {
                                            Icon(tab.icon, contentDescription = tab.label)
                                        }
                                    } else {
                                        Icon(tab.icon, contentDescription = tab.label)
                                    }
                                },
                                label = {
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (currentTab == tab) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (subScreen) {
                SubScreen.CONTACTS -> ContactsScreen(
                    state = state,
                    viewModel = viewModel,
                    initialTab = contactsInitialTab,
                    onBack = { subScreen = SubScreen.NONE }
                )
                SubScreen.INSTALLMENTS -> InstallmentsScreen(
                    state = state,
                    viewModel = viewModel,
                    onBack = { subScreen = SubScreen.NONE }
                )
                SubScreen.REPORTS -> ReportsScreen(
                    state = state,
                    viewModel = viewModel,
                    onBack = { subScreen = SubScreen.NONE }
                )
                SubScreen.SETTINGS -> SettingsScreen(
                    state = state,
                    viewModel = viewModel,
                    initialCategory = settingsInitialCategory,
                    onBack = { subScreen = SubScreen.NONE }
                )
                SubScreen.NONE -> when (currentTab) {
                    MainTab.DASHBOARD -> DashboardScreen(
                        state = state,
                        onCreateSaleInvoice = {
                            pendingInvoiceCreateType = InvoiceType.SALE
                            navigateToTab(MainTab.INVOICES)
                        },
                        onCreatePurchaseInvoice = {
                            pendingInvoiceCreateType = InvoiceType.PURCHASE
                            navigateToTab(MainTab.INVOICES)
                        },
                        onOpenInvoicesList = {
                            navigateToTab(MainTab.INVOICES)
                        },
                        onOpenInvoiceDetail = { invoiceId ->
                            pendingOpenInvoiceId = invoiceId
                            navigateToTab(MainTab.INVOICES)
                        },
                        onOpenExpenses = {
                            accountingInitialTab = 0
                            navigateToTab(MainTab.ACCOUNTING)
                        },
                        onOpenVouchers = {
                            accountingInitialTab = 1
                            navigateToTab(MainTab.ACCOUNTING)
                        },
                        onOpenJournal = {
                            accountingInitialTab = 2
                            accountingInitialAdvancedTab = 1
                            navigateToTab(MainTab.ACCOUNTING)
                        },
                        onOpenInventory = { navigateToTab(MainTab.INVENTORY) },
                        onOpenInstallments = { subScreen = SubScreen.INSTALLMENTS },
                        onOpenReports = {
                            if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) {
                                subScreen = SubScreen.REPORTS
                            } else {
                                viewModel.emitMessage("صلاحية الكاشير لا تسمح بفتح التقارير المالية")
                            }
                        },
                        onOpenContacts = {
                            contactsInitialTab = 0
                            subScreen = SubScreen.CONTACTS
                        },
                        onOpenImporters = {
                            contactsInitialTab = 1
                            subScreen = SubScreen.CONTACTS
                        },
                        onOpenSettings = { openSettingsAt(-1) },
                        onOpenSyncSettings = { openSettingsAt(3) },
                        onLoadDemoData = { viewModel.loadDemoData() },
                        onLockApp = { viewModel.lockApp() },
                        onSyncNow = { viewModel.syncNow(silent = false) }
                    )
                    MainTab.INVOICES -> InvoicesScreen(
                        state = state,
                        viewModel = viewModel,
                        initialCreateType = pendingInvoiceCreateType,
                        onConsumedInitialCreate = { pendingInvoiceCreateType = null },
                        initialSelectedInvoiceId = pendingOpenInvoiceId,
                        onConsumedInitialInvoice = { pendingOpenInvoiceId = null }
                    )
                    MainTab.INVENTORY -> InventoryScreen(
                        state = state,
                        viewModel = viewModel
                    )
                    MainTab.ACCOUNTING -> AccountingScreen(
                        state = state,
                        viewModel = viewModel,
                        initialTab = accountingInitialTab,
                        initialAdvancedSubTab = accountingInitialAdvancedTab
                    )
                    MainTab.MORE -> MoreHubScreen(
                        state = state,
                        onOpenImporters = {
                            contactsInitialTab = 1
                            subScreen = SubScreen.CONTACTS
                        },
                        onOpenContacts = {
                            contactsInitialTab = 0
                            subScreen = SubScreen.CONTACTS
                        },
                        onOpenSuppliers = {
                            contactsInitialTab = 2
                            subScreen = SubScreen.CONTACTS
                        },
                        onOpenInstallments = { subScreen = SubScreen.INSTALLMENTS },
                        onOpenExpenses = {
                            accountingInitialTab = 0
                            navigateToTab(MainTab.ACCOUNTING)
                        },
                        onOpenReports = {
                            if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) {
                                subScreen = SubScreen.REPORTS
                            } else {
                                viewModel.emitMessage("هذه الشاشة متاحة للمدير والمحاسب فقط")
                            }
                        },
                        onOpenSettingsCategory = { idx -> openSettingsAt(idx) },
                        onOpenChartOfAccounts = {
                            accountingInitialTab = 2
                            accountingInitialAdvancedTab = 0
                            navigateToTab(MainTab.ACCOUNTING)
                        },
                        onSyncNow = { viewModel.syncNow(silent = false) },
                        onLockApp = { viewModel.lockApp() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreHubScreen(
    state: AppUiState,
    onOpenImporters: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenSuppliers: () -> Unit,
    onOpenInstallments: () -> Unit,
    onOpenExpenses: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenSettingsCategory: (Int) -> Unit,
    onOpenChartOfAccounts: () -> Unit,
    onSyncNow: () -> Unit,
    onLockApp: () -> Unit
) {
    val role = state.activeUser?.role ?: UserRole.ADMIN
    val customersCount = state.contacts.count { it.type == ContactType.CUSTOMER }
    val importersCount = state.contacts.count { it.type == ContactType.IMPORTER }
    val suppliersCount = state.contacts.count { it.type == ContactType.SUPPLIER }
    val s = state.settings

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("مركز الإدارة والتقارير والنظام", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White
                )
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Active Admin & System Quick Status Card
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(EmeraldPrimary.copy(alpha = 0.13f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Badge, contentDescription = null, tint = EmeraldPrimary)
                                }
                                Column {
                                    Text(
                                        text = state.activeUser?.fullName ?: "المدير العام",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "${UserRole.labelAr(role)} • جهاز #${state.syncStatus.deviceId}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            StatusBadge(
                                text = "ملصق: ${LabelPrintAlgorithm.shortBadgeAr(s.labelPrintAlgorithm)}",
                                color = EmeraldPrimary
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (s.syncEnabled) "المزامنة: ${SyncMode.labelAr(s.syncMode)}" else "المزامنة السحابية غير مفعّلة",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (s.syncEnabled) ProfitGreen else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (s.syncEnabled) {
                                TextButton(
                                    onClick = onSyncNow,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                                ) {
                                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("مزامنة الآن", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }

            // Category 1: Commercial Contacts & Debts
            item {
                SectionHeader(title = "العلاقات التجارية والذمم")
            }
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        GroupedHubRow(
                            icon = Icons.Default.People,
                            title = "العملاء وكشوفات الحساب",
                            subtitle = "$customersCount عميل • واتساب بزنس وكشف حساب PDF و CSV",
                            color = InfoBlue,
                            onClick = onOpenContacts
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.LocalShipping,
                            title = "المستوردين (مصادر البضاعة)",
                            subtitle = "$importersCount مستورد • أسعار الاستيراد بالدولار والعملة المحلية",
                            color = Color(0xFF0284C7),
                            onClick = onOpenImporters
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.Storefront,
                            title = "الموردين المحليين",
                            subtitle = "$suppliersCount مورد • فواتير الشراء والذمم الدائنة",
                            color = EmeraldPrimary,
                            onClick = onOpenSuppliers
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.Schedule,
                            title = "الأقساط والديون المستحقة",
                            subtitle = "${state.dashboard.overdueInstallmentsCount} قسط متأخر • متابعة وجدولة وتحصيل الأقساط",
                            color = LossRed,
                            badgeText = state.dashboard.overdueInstallmentsCount.takeIf { it > 0 }?.let { "$it متأخر" },
                            onClick = onOpenInstallments
                        )
                    }
                }
            }

            // Category 2: Financial Reports, Expenses & Accounting
            item {
                SectionHeader(title = "المصاريف والتقارير والمحاسبة")
            }
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        GroupedHubRow(
                            icon = Icons.AutoMirrored.Filled.ReceiptLong,
                            title = "المصاريف والالتزامات (تُخصم من الأرباح)",
                            subtitle = "إيجار، رواتب، كهرباء/مولدة، التزامات مستحقة وصافي الربح الفوري",
                            color = LossRed,
                            onClick = onOpenExpenses
                        )
                        if (UserRole.canAccessReports(role)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            GroupedHubRow(
                                icon = Icons.Default.Assessment,
                                title = "التقارير والقوائم المالية",
                                subtitle = "قائمة الدخل، الميزانية العمومية، ميزان المراجعة، وتحليل المبيعات",
                                color = ProfitGreen,
                                onClick = onOpenReports
                            )
                        }
                        if (UserRole.canAccessAccounting(role)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            GroupedHubRow(
                                icon = Icons.Default.AccountTree,
                                title = "شجرة الحسابات ودفتر الأستاذ (متقدم)",
                                subtitle = "${state.accounts.size} حساب محاسبي • حركات وأرصدة تفصيلية",
                                color = VioletAccent,
                                onClick = onOpenChartOfAccounts
                            )
                        }
                    }
                }
            }

            // Category 3: Full & Categorized System Settings
            item {
                SectionHeader(title = "الإعدادات الشاملة وتخصيص الفاتورة والتصنيفات")
            }
            item {
                Card(
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column {
                        GroupedHubRow(
                            icon = Icons.Default.Tune,
                            title = "كافة الإعدادات (عرض الكل في صفحة واحدة)",
                            subtitle = "الشركة، الفاتورة والملاحظات، التصنيفات، الطباعة، المزامنة والأدمنية",
                            color = EmeraldDeep,
                            onClick = { onOpenSettingsCategory(-1) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.Business,
                            title = "بيانات الشركة وملاحظات وتخصيص الفاتورة و QR",
                            subtitle = "تعديل اسم الشركة، ملاحظة الفاتورة الافتراضية، جميع حقول A4 ورمزي QR",
                            color = EmeraldPrimary,
                            onClick = { onOpenSettingsCategory(0) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.Category,
                            title = "إدارة تصنيفات المنتجات (إضافة وحذف)",
                            subtitle = "تخصيص تصنيفات البضاعة ومزامنتها تلقائياً مع المخزون والإضافة السريعة",
                            color = Color(0xFF0284C7),
                            onClick = { onOpenSettingsCategory(1) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.Print,
                            title = "جسر الطباعة وخوارزمية الملصقات (TSPL / PDF متجهي)",
                            subtitle = "ربط جسر ويندوز 7، خوارزمية الملصق (${LabelPrintAlgorithm.shortBadgeAr(s.labelPrintAlgorithm)})، وأبعاد الباركود",
                            color = GoldAccent,
                            onClick = { onOpenSettingsCategory(2) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.CloudSync,
                            title = "المزامنة السحابية وربط الأجهزة بـ QR",
                            subtitle = "Supabase / جسر ويندوز 7 • مشاركة البرنامج بين 3+ أجهزة أدمنية",
                            color = InfoBlue,
                            onClick = { onOpenSettingsCategory(3) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.ManageAccounts,
                            title = "الأدمنية والصلاحيات والأمان والوضع الليلي",
                            subtitle = "${state.users.size} مستخدم • قفل PIN • المظهر الفاتح والداكن",
                            color = VioletAccent,
                            onClick = { onOpenSettingsCategory(4) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        GroupedHubRow(
                            icon = Icons.Default.Backup,
                            title = "النسخ الاحتياطي وفحص سلامة البيانات",
                            subtitle = "تصدير واستعادة JSON وفحص توازن القيد المزدوج",
                            color = ProfitGreen,
                            onClick = { onOpenSettingsCategory(5) }
                        )
                        if (s.pinEnabled) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            GroupedHubRow(
                                icon = Icons.Default.Lock,
                                title = "قفل التطبيق الآن",
                                subtitle = "إقفال الجلسة الحالية والعودة لشاشة رمز PIN",
                                color = Color(0xFF475569),
                                onClick = onLockApp
                            )
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("نظام الميزان للمحاسبة المتكامل v1.6.1", fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                        Text(
                            "إدارة التصنيفات • ملاحظات الفواتير • المصاريف والالتزامات • ملصقات TSPL و PDF متجهي • مزامنة سحابية",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupedHubRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    badgeText: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(color.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!badgeText.isNullOrBlank()) {
                    StatusBadge(badgeText, color)
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
    }
}
