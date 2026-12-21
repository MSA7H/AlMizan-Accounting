package com.almizan.accounting

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.almizan.accounting.data.local.entity.ContactType
import com.almizan.accounting.data.local.entity.InvoiceType
import com.almizan.accounting.data.local.entity.UserRole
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
    INVOICES("المبيعات", Icons.AutoMirrored.Filled.ReceiptLong),
    INVENTORY("المخزون", Icons.Default.Inventory),
    ACCOUNTING("الحسابات", Icons.Default.AccountBalance),
    MORE("المزيد", Icons.Default.MoreHoriz)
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
            modifier = Modifier.fillMaxSize().background(EmeraldDeep),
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
    var accountingInitialTab by remember { mutableStateOf(0) }
    var lastBackPressMs by remember { mutableStateOf(0L) }

    fun navigateToTab(target: MainTab) {
        if (target != currentTab) {
            tabHistory.add(currentTab)
            if (tabHistory.size > 12) tabHistory.removeAt(0)
            currentTab = target
        }
        subScreen = SubScreen.NONE
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        viewModel.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    // Step-by-step Hardware / Gesture Back Navigation (Never abruptly exits app!)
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
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    MainTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = currentTab == tab,
                            onClick = { navigateToTab(tab) },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label, style = MaterialTheme.typography.labelSmall) }
                        )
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
                        onOpenVouchers = {
                            accountingInitialTab = 0
                            navigateToTab(MainTab.ACCOUNTING)
                        },
                        onOpenJournal = {
                            accountingInitialTab = 1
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
                        onOpenSettings = { subScreen = SubScreen.SETTINGS },
                        onLoadDemoData = { viewModel.loadDemoData() },
                        onLockApp = { viewModel.lockApp() },
                        onSyncNow = { viewModel.syncNow(silent = false) }
                    )
                    MainTab.INVOICES -> InvoicesScreen(
                        state = state,
                        viewModel = viewModel,
                        initialCreateType = pendingInvoiceCreateType,
                        onConsumedInitialCreate = { pendingInvoiceCreateType = null }
                    )
                    MainTab.INVENTORY -> InventoryScreen(
                        state = state,
                        viewModel = viewModel
                    )
                    MainTab.ACCOUNTING -> AccountingScreen(
                        state = state,
                        viewModel = viewModel,
                        initialTab = accountingInitialTab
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
                        onOpenInstallments = { subScreen = SubScreen.INSTALLMENTS },
                        onOpenReports = {
                            if (UserRole.canAccessReports(state.activeUser?.role ?: UserRole.ADMIN)) {
                                subScreen = SubScreen.REPORTS
                            } else {
                                viewModel.emitMessage("هذه الشاشة متاحة للمدير والمحاسب فقط")
                            }
                        },
                        onOpenSettings = { subScreen = SubScreen.SETTINGS },
                        onOpenChartOfAccounts = {
                            accountingInitialTab = 2
                            navigateToTab(MainTab.ACCOUNTING)
                        },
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
    onOpenInstallments: () -> Unit,
    onOpenReports: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenChartOfAccounts: () -> Unit,
    onLockApp: () -> Unit
) {
    val role = state.activeUser?.role ?: UserRole.ADMIN
    val importersCount = state.contacts.count { it.type == ContactType.IMPORTER }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الإدارة والتقارير والإعدادات", fontWeight = FontWeight.Bold) },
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
            item {
                MoreMenuTile(
                    icon = Icons.Default.LocalShipping,
                    title = "المستوردين (مصادر البضاعة)",
                    subtitle = "$importersCount مستورد مسجل • عرض أسعار الاستيراد والبضائع وكشف الحساب",
                    color = Color(0xFF0284C7),
                    onClick = onOpenImporters
                )
            }
            item {
                MoreMenuTile(
                    icon = Icons.Default.People,
                    title = "العملاء والموردين",
                    subtitle = "${state.contacts.size} جهة مسجلة • كشوفات حساب PDF و CSV وطباعة A4",
                    color = InfoBlue,
                    onClick = onOpenContacts
                )
            }
            item {
                MoreMenuTile(
                    icon = Icons.Default.Schedule,
                    title = "الأقساط والديون المستحقة",
                    subtitle = "${state.dashboard.overdueInstallmentsCount} متأخر • متابعة وجدولة وتحصيل الأقساط",
                    color = LossRed,
                    onClick = onOpenInstallments
                )
            }
            if (UserRole.canAccessReports(role)) {
                item {
                    MoreMenuTile(
                        icon = Icons.Default.Assessment,
                        title = "التقارير والقوائم المالية",
                        subtitle = "قائمة الدخل، الميزانية العمومية، ميزان المراجعة، وتحليل المبيعات",
                        color = ProfitGreen,
                        onClick = onOpenReports
                    )
                }
            }
            if (UserRole.canAccessAccounting(role)) {
                item {
                    MoreMenuTile(
                        icon = Icons.Default.AccountTree,
                        title = "شجرة الحسابات ودفتر الأستاذ",
                        subtitle = "${state.accounts.size} حساب محاسبي • عرض حركات وأرصدة كل حساب",
                        color = EmeraldPrimary,
                        onClick = onOpenChartOfAccounts
                    )
                }
            }
            item {
                MoreMenuTile(
                    icon = Icons.Default.Settings,
                    title = "الإعدادات، الأدمنية، والمزامنة السحابية",
                    subtitle = "مزامنة 3+ أجهزة، إضافة أدمنية، ربط QR، جسر ويندوز 7، وبيانات الشركة",
                    color = GoldAccent,
                    onClick = onOpenSettings
                )
            }
            if (state.settings.pinEnabled) {
                item {
                    MoreMenuTile(
                        icon = Icons.Default.Lock,
                        title = "قفل التطبيق الآن",
                        subtitle = "إقفال الجلسة والعودة لشاشة رمز PIN",
                        color = Color(0xFF475569),
                        onClick = onLockApp
                    )
                }
            }
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("نظام الميزان للمحاسبة المتكامل v1.5.1", fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                        Text("تعدد الأدمنية • مزامنة فورية • إضافة عميل من الفاتورة • واتساب بزنس • اسم البائع • 600 DPI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreMenuTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(color.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(24.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
