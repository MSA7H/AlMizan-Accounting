package com.almizan.accounting.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.LabelPrintAlgorithm
import com.almizan.accounting.data.local.entity.ProductCategoryHelper
import com.almizan.accounting.data.local.entity.SyncMode
import com.almizan.accounting.data.local.entity.UserEntity
import com.almizan.accounting.data.local.entity.UserRole
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.components.BarcodeScannerDialog
import com.almizan.accounting.ui.components.CategoryPillBar
import com.almizan.accounting.ui.components.CategoryPillItem
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.EnterpriseSectionCard
import com.almizan.accounting.ui.components.MetricSummaryStrip
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.components.SummaryMetricCell
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    initialCategory: Int = -1, // -1 = SHOW ALL settings cleanly on one scrollable screen!
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = state.settings
    val isAdmin = UserRole.canAccessSettings(state.activeUser?.role ?: UserRole.ADMIN)

    // -1 = الكل (الافتراضي — يظهر كافة الإعدادات كما في السابق بدون إخفاء أي قسم)
    // 0 = الشركة والفاتورة | 1 = التصنيفات | 2 = الطباعة والملصقات | 3 = المزامنة | 4 = الأدمنية والأمان | 5 = النسخ والبيانات
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory.coerceIn(-1, 5)) }
    fun showSection(sectionId: Int): Boolean = selectedCategory == -1 || selectedCategory == sectionId

    var companyName by remember(s) { mutableStateOf(s.companyName) }
    var businessActivity by remember(s) { mutableStateOf(s.businessActivity) }
    var phone by remember(s) { mutableStateOf(s.phone) }
    var address by remember(s) { mutableStateOf(s.address) }
    var taxNumber by remember(s) { mutableStateOf(s.taxNumber) }
    var invoiceFooter by remember(s) { mutableStateOf(s.invoiceFooter) }
    var invoiceDefaultNote by remember(s) { mutableStateOf(s.invoiceDefaultNote) }
    var qrChannelLabel by remember(s) { mutableStateOf(s.qrChannelLabel) }
    var qrChannelUrl by remember(s) { mutableStateOf(s.qrChannelUrl) }
    var showQrOnInvoices by remember(s) { mutableStateOf(s.showQrOnInvoices) }
    var qrSecondaryLabel by remember(s) { mutableStateOf(s.qrSecondaryLabel) }
    var qrSecondaryUrl by remember(s) { mutableStateOf(s.qrSecondaryUrl) }
    var showSecondaryQrOnInvoices by remember(s) { mutableStateOf(s.showSecondaryQrOnInvoices) }
    var invoiceQrSizePt by remember(s) { mutableStateOf(s.invoiceQrSizePt.coerceIn(44, 96)) }
    var baseCurrency by remember(s) { mutableStateOf(s.baseCurrency) }
    var secondaryCurrency by remember(s) { mutableStateOf(s.secondaryCurrency) }
    var exchangeRateText by remember(s) { mutableStateOf(Formatters.formatNumber(s.exchangeRate).replace(",", "")) }
    var defaultTaxText by remember(s) { mutableStateOf(Formatters.formatNumber(s.defaultTaxRate).replace(",", "")) }
    var pinEnabled by remember(s) { mutableStateOf(s.pinEnabled) }
    var darkMode by remember(s) { mutableStateOf(s.darkMode) }

    // Managed Product Categories state
    val managedCategories = remember(s.productCategoriesCsv) {
        ProductCategoryHelper.parseCategories(s.productCategoriesCsv)
    }
    val productCountByCategory = remember(state.products) {
        state.products.groupingBy { it.category.trim().ifBlank { ProductCategoryHelper.DEFAULT_CATEGORY } }.eachCount()
    }
    var newCategoryInput by remember { mutableStateOf("") }
    var categoryPendingDelete by remember { mutableStateOf<String?>(null) }

    // Windows 7 32-bit Print Bridge & Label Algorithm state
    var bridgeHost by remember(s) { mutableStateOf(s.bridgeHost) }
    var bridgePortText by remember(s) { mutableStateOf(s.bridgePort.toString()) }
    var bridgeToken by remember(s) { mutableStateOf(s.bridgeToken) }
    var defaultA4Printer by remember(s) { mutableStateOf(s.defaultA4Printer) }
    var defaultTsplPrinter by remember(s) { mutableStateOf(s.defaultTsplPrinter) }
    var labelWidthText by remember(s) { mutableStateOf(s.labelWidthMm.toString()) }
    var labelHeightText by remember(s) { mutableStateOf(s.labelHeightMm.toString()) }
    var labelGapText by remember(s) { mutableStateOf(s.labelGapMm.toString()) }
    var labelDensityText by remember(s) { mutableStateOf(s.labelDensity.toString()) }
    var labelPrintAlgorithm by remember(s) { mutableStateOf(LabelPrintAlgorithm.normalize(s.labelPrintAlgorithm)) }
    var labelTextScale by remember(s) { mutableStateOf(s.labelTextScale.coerceIn(0.65f, 1.60f)) }

    // Professional Invoice A4 PDF & Bridge Customization state
    var bridgeMonochromeOnly by remember(s) { mutableStateOf(s.bridgeMonochromeOnly) }
    var bridgePrintDpi by remember(s) { mutableStateOf(s.bridgePrintDpi) }
    var bridgeArchivePdf by remember(s) { mutableStateOf(s.bridgeArchivePdf) }
    var invoiceTitleSale by remember(s) { mutableStateOf(s.invoiceTitleSale) }
    var invoiceFontScale by remember(s) { mutableStateOf(s.invoiceFontScale) }
    var invoiceHeaderSubFontScale by remember(s) { mutableStateOf(s.invoiceHeaderSubFontScale.coerceIn(0.85f, 2.0f)) }
    var invoiceMarginPt by remember(s) { mutableStateOf(s.invoiceMarginPt) }
    var invoiceCopiesText by remember(s) { mutableStateOf(s.invoiceCopiesDefault.toString()) }
    var invoiceShowPriceTier by remember(s) { mutableStateOf(s.invoiceShowPriceTier) }
    var invoiceShowItemUnit by remember(s) { mutableStateOf(s.invoiceShowItemUnit) }
    var invoiceShowNotes by remember(s) { mutableStateOf(s.invoiceShowNotes) }
    var invoiceShowRemaining by remember(s) { mutableStateOf(s.invoiceShowRemaining) }
    var invoiceShowSignatureLine by remember(s) { mutableStateOf(s.invoiceShowSignatureLine) }
    var invoiceShowTaxNumber by remember(s) { mutableStateOf(s.invoiceShowTaxNumber) }

    // Multi-Admin Real-Time Sync State
    var syncEnabled by remember(s) { mutableStateOf(s.syncEnabled) }
    var syncMode by remember(s) { mutableStateOf(s.syncMode) }
    var syncShopCode by remember(s) { mutableStateOf(s.syncShopCode) }
    var syncCloudUrl by remember(s) { mutableStateOf(s.syncCloudUrl) }
    var syncApiKey by remember(s) { mutableStateOf(s.syncApiKey) }
    var showSupabaseGuide by remember { mutableStateOf(false) }
    var showPairingQrDialog by remember { mutableStateOf(false) }
    var showPairingScanner by remember { mutableStateOf(false) }
    var showPullSnapshotConfirm by remember { mutableStateOf(false) }

    var remotePrinters by remember { mutableStateOf<List<String>>(emptyList()) }
    var bridgeStatusText by remember { mutableStateOf("") }
    var bridgeBusy by remember { mutableStateOf(false) }

    var showUserDialog by remember { mutableStateOf(false) }
    var editingUser by remember { mutableStateOf<UserEntity?>(null) }
    var showResetConfirm by remember { mutableStateOf(false) }

    fun buildCurrentDraftSettings() = s.copy(
        companyName = companyName.trim().ifBlank { s.companyName },
        businessActivity = businessActivity.trim(),
        phone = phone.trim(),
        address = address.trim(),
        taxNumber = taxNumber.trim(),
        invoiceFooter = invoiceFooter.trim(),
        invoiceDefaultNote = invoiceDefaultNote.trim(),
        baseCurrency = baseCurrency,
        secondaryCurrency = secondaryCurrency,
        exchangeRate = exchangeRateText.toDoubleOrNull()?.takeIf { it > 0 } ?: s.exchangeRate,
        defaultTaxRate = defaultTaxText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: s.defaultTaxRate,
        pinEnabled = pinEnabled,
        darkMode = darkMode,
        bridgeHost = bridgeHost.trim(),
        bridgePort = bridgePortText.toIntOrNull()?.coerceIn(1024, 65535) ?: 9191,
        bridgeToken = bridgeToken.trim(),
        defaultA4Printer = defaultA4Printer.trim(),
        defaultTsplPrinter = defaultTsplPrinter.trim(),
        labelWidthMm = labelWidthText.toIntOrNull()?.coerceIn(20, 110) ?: 50,
        labelHeightMm = labelHeightText.toIntOrNull()?.coerceIn(15, 100) ?: 30,
        labelGapMm = labelGapText.toIntOrNull()?.coerceIn(1, 10) ?: 2,
        labelDensity = labelDensityText.toIntOrNull()?.coerceIn(1, 15) ?: 10,
        labelPrintAlgorithm = LabelPrintAlgorithm.normalize(labelPrintAlgorithm),
        labelTextScale = labelTextScale.coerceIn(0.65f, 1.60f),
        qrChannelLabel = qrChannelLabel.trim().ifBlank { "قناة التلغرام" },
        qrChannelUrl = AccountingCalculator.normalizeChannelUrl(qrChannelUrl),
        showQrOnInvoices = showQrOnInvoices,
        qrSecondaryLabel = qrSecondaryLabel.trim().ifBlank { "QR الثاني" },
        qrSecondaryUrl = qrSecondaryUrl.trim().let { u ->
            if (u.startsWith("@")) AccountingCalculator.normalizeChannelUrl(u) else u
        },
        showSecondaryQrOnInvoices = showSecondaryQrOnInvoices,
        invoiceQrSizePt = invoiceQrSizePt.coerceIn(44, 96),
        bridgeMonochromeOnly = bridgeMonochromeOnly,
        bridgePrintDpi = bridgePrintDpi.coerceIn(150, 600),
        bridgeArchivePdf = bridgeArchivePdf,
        invoiceTitleSale = invoiceTitleSale.trim().ifBlank { "فاتورة مبيعات" },
        invoiceFontScale = invoiceFontScale.coerceIn(0.85f, 1.35f),
        invoiceHeaderSubFontScale = invoiceHeaderSubFontScale.coerceIn(0.85f, 2.0f),
        invoiceMarginPt = invoiceMarginPt.coerceIn(16, 44),
        invoiceShowPriceTier = invoiceShowPriceTier,
        invoiceShowItemUnit = invoiceShowItemUnit,
        invoiceShowNotes = invoiceShowNotes,
        invoiceShowRemaining = invoiceShowRemaining,
        invoiceShowSignatureLine = invoiceShowSignatureLine,
        invoiceShowTaxNumber = invoiceShowTaxNumber,
        invoiceCopiesDefault = invoiceCopiesText.toIntOrNull()?.coerceIn(1, 20) ?: 1,
        syncEnabled = syncEnabled,
        syncMode = syncMode,
        syncShopCode = SyncCodec.sanitizeShopCode(syncShopCode),
        syncCloudUrl = syncCloudUrl.trim(),
        syncApiKey = syncApiKey.trim()
    )

    fun saveAllDraftSettings() {
        val updated = buildCurrentDraftSettings()
        viewModel.saveSettings(updated)
        if (updated.bridgeHost.isNotBlank() && (updated.defaultA4Printer.isNotBlank() || updated.defaultTsplPrinter.isNotBlank())) {
            scope.launch {
                PrintBridgeClient.saveRemotePrinters(
                    updated.bridgeHost,
                    updated.bridgePort,
                    updated.bridgeToken,
                    updated.defaultA4Printer,
                    updated.defaultTsplPrinter
                )
            }
        }
    }

    val draftSnapshot = buildCurrentDraftSettings()
    val hasUnsavedChanges = draftSnapshot != s

    val categories = remember(state.users.size, managedCategories.size) {
        listOf(
            CategoryPillItem(-1, "الكل", Icons.Default.Apps),
            CategoryPillItem(0, "الشركة والفاتورة", Icons.Default.Business),
            CategoryPillItem(1, "تصنيفات المنتجات", Icons.Default.Category, badgeCount = managedCategories.size),
            CategoryPillItem(2, "الطباعة والملصقات", Icons.Default.Print),
            CategoryPillItem(3, "المزامنة والربط", Icons.Default.CloudSync),
            CategoryPillItem(4, "الأدمنية والأمان", Icons.Default.ManageAccounts, badgeCount = state.users.size),
            CategoryPillItem(5, "النسخ والبيانات", Icons.Default.Backup)
        )
    }

    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val json = context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("تعذر قراءة الملف")
                viewModel.restoreBackupJson(json)
            }.onFailure { viewModel.emitMessage("فشل فتح ملف النسخة الاحتياطية: ${it.message}") }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("الإعدادات الشاملة والنظام", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "رجوع")
                    }
                },
                actions = {
                    TextButton(
                        onClick = { saveAllDraftSettings() },
                        colors = ButtonDefaults.textButtonColors(contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حفظ", fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = EmeraldDeep,
                    titleContentColor = Color.White,
                    navigationIconContentColor = Color.White,
                    actionIconContentColor = Color.White
                )
            )
        },
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 6.dp
            ) {
                Column {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = if (hasUnsavedChanges) "يوجد تعديلات غير محفوظة" else "كافة الإعدادات محفوظة ✓",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (hasUnsavedChanges) GoldAccent else ProfitGreen
                            )
                            Text(
                                text = "ملصق الباركود: ${LabelPrintAlgorithm.shortBadgeAr(labelPrintAlgorithm)} • ${managedCategories.size} تصنيف",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { saveAllDraftSettings() },
                            shape = RoundedCornerShape(13.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (hasUnsavedChanges) EmeraldDeep else EmeraldPrimary
                            )
                        ) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("حفظ كافة الإعدادات", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(MaterialTheme.colorScheme.background)
        ) {
            // Optional Quick Filter Bar — Defaults to "الكل" so NOTHING is ever hidden!
            Surface(color = MaterialTheme.colorScheme.background) {
                Column(modifier = Modifier.padding(top = 10.dp, bottom = 6.dp)) {
                    CategoryPillBar(
                        items = categories,
                        selectedKey = selectedCategory,
                        onSelect = { selectedCategory = it }
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // =========================================================================
                // 1) ACTIVE ADMIN SWITCHER (Quick access at top when showing ALL or Admins)
                // =========================================================================
                if (showSection(4)) {
                    EnterpriseSectionCard(
                        title = "الأدمن / البائع النشط على هذا الجهاز",
                        subtitle = "يُطبع اسمه تلقائياً فوق اسم الزبون في جميع فواتير هذا الهاتف",
                        icon = Icons.Default.Badge,
                        accentColor = EmeraldPrimary,
                        trailingHeader = {
                            StatusBadge("جهاز #${state.syncStatus.deviceId}", InfoBlue)
                        }
                    ) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(state.users.filter { it.isActive }, key = { it.id }) { u ->
                                FilterChip(
                                    selected = state.activeUser?.id == u.id,
                                    onClick = { viewModel.switchUser(u) },
                                    label = { Text("${u.fullName} (${UserRole.labelAr(u.role)})") }
                                )
                            }
                        }
                    }
                }

                // =========================================================================
                // 2) COMPANY DATA, ALL INVOICE INFORMATION, NOTES & DUAL QR CODES
                // =========================================================================
                if (showSection(0)) {
                    EnterpriseSectionCard(
                        title = "بيانات الشركة ومعلومات الفاتورة (تظهر في A4 و PDF)",
                        subtitle = "عدّل كافة المعلومات والنصوص والملاحظات التي تظهر على الفاتورة",
                        icon = Icons.Default.Business,
                        accentColor = EmeraldPrimary
                    ) {
                        OutlinedTextField(value = companyName, onValueChange = { companyName = it }, label = { Text("اسم الشركة / المحل") }, enabled = isAdmin, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = businessActivity, onValueChange = { businessActivity = it }, label = { Text("النشاط التجاري (يظهر تحت اسم الشركة)") }, enabled = isAdmin, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("رقم الهاتف") }, enabled = isAdmin, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = taxNumber, onValueChange = { taxNumber = it }, label = { Text("الرقم الضريبي") }, enabled = isAdmin, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                        }
                        OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("العنوان (يظهر في ترويسة الفاتورة)") }, enabled = isAdmin, singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(
                            value = invoiceDefaultNote,
                            onValueChange = { invoiceDefaultNote = it },
                            label = { Text("ملاحظة ثابتة / افتراضية على الفاتورة") },
                            placeholder = { Text("مثال: يرجى فحص البضاعة عند الاستلام — الضمان لمدة سنة") },
                            enabled = isAdmin,
                            minLines = 2,
                            maxLines = 4,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = invoiceFooter,
                            onValueChange = { invoiceFooter = it },
                            label = { Text("تذييل الفاتورة (السطر الثابت أسفل ورقة A4)") },
                            enabled = isAdmin,
                            minLines = 2,
                            maxLines = 3,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Complete Invoice Customization Card (All Elements, Title, Copies, Font, Margins, DPI, B&W)
                    EnterpriseSectionCard(
                        title = "تخصيص شكل ومحتوى الفاتورة المطبوعة (A4 PDF والجسر)",
                        subtitle = "التحكم الكامل بالعناصر الظاهرة على الفاتورة، حجم الخط، الهوامش، والدقة",
                        icon = Icons.Default.Tune,
                        accentColor = VioletAccent
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = invoiceTitleSale,
                                onValueChange = { invoiceTitleSale = it },
                                label = { Text("عنوان فاتورة المبيعات") },
                                placeholder = { Text("فاتورة مبيعات / قائمة بيع") },
                                enabled = isAdmin,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.6f)
                            )
                            OutlinedTextField(
                                value = invoiceCopiesText,
                                onValueChange = { if (it.length <= 2) invoiceCopiesText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("النسخ") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                enabled = isAdmin,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.75f)
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("طباعة أبيض وأسود فقط عبر الجسر (ليزر)", fontWeight = FontWeight.SemiBold)
                                Text("يحافظ على ألوان الفاتورة عند مشاركتها كـ PDF أو صورة واتساب بزنس.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = bridgeMonochromeOnly, onCheckedChange = { if (isAdmin) bridgeMonochromeOnly = it }, enabled = isAdmin)
                        }

                        Text("دقة الفاتورة المرسلة إلى جسر الطباعة:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(600 to "600 DPI (ليزر فائق)", 300 to "300 DPI", 200 to "200 DPI").forEach { (dpiVal, lbl) ->
                                FilterChip(
                                    selected = bridgePrintDpi == dpiVal,
                                    onClick = { if (isAdmin) bridgePrintDpi = dpiVal },
                                    enabled = isAdmin,
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        InvoiceSettingToggle("أرشفة نسخة PDF أصلية على حاسوب ويندوز 7 (printed_pdfs)", bridgeArchivePdf, isAdmin) { bridgeArchivePdf = it }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text("حجم خط جدول الفاتورة A4:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.9f to "صغير", 1.0f to "قياسي", 1.15f to "كبير", 1.25f to "عريض").forEach { (scaleVal, lbl) ->
                                FilterChip(
                                    selected = kotlin.math.abs(invoiceFontScale - scaleVal) < 0.03f,
                                    onClick = { if (isAdmin) invoiceFontScale = scaleVal },
                                    enabled = isAdmin,
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        // Dedicated Font Size Control for Shop Description (Activity), Address & Phone in A4 Invoice Header
                        val headerSubPct = kotlin.math.round(invoiceHeaderSubFontScale.coerceIn(0.85f, 2.0f) * 100f).toInt()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("حجم خط وصف المحل والعنوان بالفاتورة", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    StatusBadge("${headerSubPct}%", EmeraldPrimary)
                                }
                                Slider(
                                    value = invoiceHeaderSubFontScale.coerceIn(0.85f, 2.0f),
                                    onValueChange = { if (isAdmin) invoiceHeaderSubFontScale = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.85f, 2.0f) },
                                    valueRange = 0.85f..2.0f,
                                    steps = 22
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val subPresets = listOf(
                                        1.00f to "عادي 100%",
                                        1.35f to "كبير 135%",
                                        1.65f to "أكبر 165%",
                                        1.95f to "ضخم 195%"
                                    )
                                    items(subPresets) { (v, lbl) ->
                                        FilterChip(
                                            selected = kotlin.math.abs(invoiceHeaderSubFontScale - v) < 0.04f,
                                            onClick = { if (isAdmin) invoiceHeaderSubFontScale = v },
                                            enabled = isAdmin,
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                            }
                        }

                        Text("هوامش ورقة A4:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(18 to "ضيق", 28 to "قياسي", 38 to "واسع").forEach { (mVal, lbl) ->
                                FilterChip(
                                    selected = invoiceMarginPt == mVal,
                                    onClick = { if (isAdmin) invoiceMarginPt = mVal },
                                    enabled = isAdmin,
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Text("إظهار وإخفاء عناصر الفاتورة المطبوعة:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        InvoiceSettingToggle("إظهار نوع التسعير (جملة / مفرد)", invoiceShowPriceTier, isAdmin) { invoiceShowPriceTier = it }
                        InvoiceSettingToggle("إظهار عمود الوحدة (قطعة / درزن / كارتون)", invoiceShowItemUnit, isAdmin) { invoiceShowItemUnit = it }
                        InvoiceSettingToggle("إظهار المدفوع والمتبقي (الذمم)", invoiceShowRemaining, isAdmin) { invoiceShowRemaining = it }
                        InvoiceSettingToggle("إظهار ملاحظات الفاتورة", invoiceShowNotes, isAdmin) { invoiceShowNotes = it }
                        InvoiceSettingToggle("إظهار الرقم الضريبي بالترويسة", invoiceShowTaxNumber, isAdmin) { invoiceShowTaxNumber = it }
                        InvoiceSettingToggle("إظهار سطر التوقيع والختم أسفل الورقة", invoiceShowSignatureLine, isAdmin) { invoiceShowSignatureLine = it }
                    }

                    // Dual QR Codes Card
                    EnterpriseSectionCard(
                        title = "رموز QR أعلى الفاتورة والتحكم بحجمها للطباعة",
                        subtitle = "QR التلغرام (بكل مكان) + QR ثانٍ اختياري يظهر في الفاتورة فقط",
                        icon = Icons.Default.QrCode2,
                        accentColor = InfoBlue
                    ) {
                        Text("1) QR الأول (قناة التلغرام):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                        OutlinedTextField(
                            value = qrChannelLabel,
                            onValueChange = { qrChannelLabel = it },
                            label = { Text("العنوان تحت QR الأول") },
                            enabled = isAdmin,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = qrChannelUrl,
                            onValueChange = { qrChannelUrl = it },
                            label = { Text("رابط أو معرّف القناة (مثال: @MyChannel)") },
                            enabled = isAdmin,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        InvoiceSettingToggle("إظهار QR التلغرام أعلى فواتير وتقارير A4", showQrOnInvoices, isAdmin) { showQrOnInvoices = it }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text("2) QR الثاني (يظهر في قائمة الفاتورة فقط بجانب QR الأول):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = InfoBlue)
                        OutlinedTextField(
                            value = qrSecondaryLabel,
                            onValueChange = { qrSecondaryLabel = it },
                            label = { Text("العنوان تحت QR الثاني (مثال: واتساب بزنس / الموقع)") },
                            enabled = isAdmin,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = qrSecondaryUrl,
                            onValueChange = { qrSecondaryUrl = it },
                            label = { Text("رابط أو رقم هاتف QR الثاني") },
                            enabled = isAdmin,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        val looksLikePhone = qrSecondaryUrl.trim().isNotBlank() &&
                            !qrSecondaryUrl.contains("://") &&
                            qrSecondaryUrl.filter { it.isDigit() }.length in 10..15 &&
                            qrSecondaryUrl.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }
                        if (looksLikePhone && isAdmin) {
                            FilledTonalButton(
                                onClick = {
                                    val wa = WhatsAppHelper.buildWhatsAppUrl(qrSecondaryUrl)
                                    if (wa.isNotBlank()) qrSecondaryUrl = wa
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("تحويل الرقم تلقائياً إلى رابط واتساب (wa.me)", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        InvoiceSettingToggle("إظهار QR الثاني في قائمة الفاتورة فقط", showSecondaryQrOnInvoices, isAdmin) { showSecondaryQrOnInvoices = it }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("حجم رموز QR عند الطباعة:", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                            StatusBadge("${invoiceQrSizePt} pt", EmeraldPrimary)
                        }
                        Slider(
                            value = invoiceQrSizePt.toFloat(),
                            onValueChange = { if (isAdmin) invoiceQrSizePt = it.toInt().coerceIn(44, 96) },
                            valueRange = 44f..96f,
                            enabled = isAdmin
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(50 to "صغير", 66 to "قياسي", 82 to "كبير", 94 to "كبير جداً").forEach { (sz, lbl) ->
                                FilterChip(
                                    selected = kotlin.math.abs(invoiceQrSizePt - sz) <= 3,
                                    onClick = { if (isAdmin) invoiceQrSizePt = sz },
                                    enabled = isAdmin,
                                    label = { Text(lbl) }
                                )
                            }
                        }

                        val previewUrl1 = remember(qrChannelUrl) { AccountingCalculator.normalizeChannelUrl(qrChannelUrl) }
                        val previewUrl2 = remember(qrSecondaryUrl) {
                            val trimmed = qrSecondaryUrl.trim()
                            when {
                                trimmed.isBlank() -> ""
                                trimmed.startsWith("@") -> AccountingCalculator.normalizeChannelUrl(trimmed)
                                else -> trimmed
                            }
                        }
                        val qrPreviewBmp1 = remember(previewUrl1) {
                            if (previewUrl1.isNotBlank()) QrCodeGenerator.generateQrBitmap(previewUrl1, 220) else null
                        }
                        val qrPreviewBmp2 = remember(previewUrl2) {
                            if (previewUrl2.isNotBlank()) QrCodeGenerator.generateQrBitmap(previewUrl2, 220) else null
                        }
                        if (qrPreviewBmp1 != null || qrPreviewBmp2 != null) {
                            val previewDp = (invoiceQrSizePt * 0.95f).coerceIn(46f, 92f).dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(EmeraldLight.copy(alpha = 0.40f))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceEvenly
                            ) {
                                if (qrPreviewBmp1 != null) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Image(
                                            bitmap = qrPreviewBmp1.asImageBitmap(),
                                            contentDescription = "معاينة QR الأول",
                                            modifier = Modifier
                                                .size(previewDp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.White)
                                                .padding(4.dp)
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(qrChannelLabel.ifBlank { "قناة التلغرام" }, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = EmeraldDeep)
                                    }
                                }
                                if (qrPreviewBmp2 != null) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Image(
                                            bitmap = qrPreviewBmp2.asImageBitmap(),
                                            contentDescription = "معاينة QR الثاني",
                                            modifier = Modifier
                                                .size(previewDp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(Color.White)
                                                .padding(4.dp)
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            qrSecondaryLabel.ifBlank { "QR الثاني" } + if (showSecondaryQrOnInvoices) " ✓" else " (معطّل)",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = if (showSecondaryQrOnInvoices) InfoBlue else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Currencies & Exchange Rate Card
                    EnterpriseSectionCard(
                        title = "العملات وسعر الصرف والضريبة",
                        subtitle = "التحويل التلقائي بين الدينار والدولار في المبيعات والاستيراد",
                        icon = Icons.Default.CurrencyExchange,
                        accentColor = GoldAccent
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DropdownPickerField(
                                label = "العملة الأساسية",
                                selectedText = baseCurrency,
                                options = Formatters.supportedCurrencies,
                                itemLabel = { Formatters.currencyLabelAr(it) },
                                onSelect = { if (isAdmin) baseCurrency = it },
                                modifier = Modifier.weight(1f)
                            )
                            DropdownPickerField(
                                label = "العملة الثانوية",
                                selectedText = secondaryCurrency,
                                options = Formatters.supportedCurrencies,
                                itemLabel = { Formatters.currencyLabelAr(it) },
                                onSelect = { if (isAdmin) secondaryCurrency = it },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = exchangeRateText,
                                onValueChange = { exchangeRateText = it },
                                label = { Text("1 $secondaryCurrency = كم $baseCurrency") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                enabled = isAdmin,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.3f)
                            )
                            OutlinedTextField(
                                value = defaultTaxText,
                                onValueChange = { defaultTaxText = it },
                                label = { Text("الضريبة الافتراضية %") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                enabled = isAdmin,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // =========================================================================
                // 3) PRODUCT CATEGORIES MANAGEMENT (ADD & DELETE CATEGORIES)
                // =========================================================================
                if (showSection(1)) {
                    EnterpriseSectionCard(
                        title = "إدارة تصنيفات المنتجات (إضافة وحذف)",
                        subtitle = "تظهر هذه التصنيفات تلقائياً عند إضافة منتج جديد وفي فلاتر المخزون وتتزامن بين الأجهزة",
                        icon = Icons.Default.Category,
                        accentColor = EmeraldPrimary,
                        trailingHeader = {
                            StatusBadge("${managedCategories.size} تصنيف", EmeraldPrimary)
                        }
                    ) {
                        if (isAdmin) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = newCategoryInput,
                                    onValueChange = { newCategoryInput = it },
                                    label = { Text("اسم التصنيف الجديد") },
                                    placeholder = { Text("مثال: إكسسوارات، أدوات مكتبية...") },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Button(
                                    onClick = {
                                        val clean = newCategoryInput.trim()
                                        if (clean.isNotBlank()) {
                                            viewModel.addProductCategory(clean) {
                                                newCategoryInput = ""
                                            }
                                        }
                                    },
                                    enabled = newCategoryInput.isNotBlank(),
                                    shape = RoundedCornerShape(12.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 15.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("إضافة", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            managedCategories.forEach { cat ->
                                val count = productCountByCategory[cat] ?: 0
                                val isDefault = cat == ProductCategoryHelper.DEFAULT_CATEGORY
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(
                                                Icons.Default.Label,
                                                contentDescription = null,
                                                tint = if (isDefault) EmeraldPrimary else InfoBlue,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(cat, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                            StatusBadge("$count صنف", if (count > 0) EmeraldPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (isDefault) {
                                                StatusBadge("افتراضي", GoldAccent)
                                            }
                                        }
                                        if (isAdmin && !isDefault) {
                                            IconButton(
                                                onClick = {
                                                    if (count > 0) {
                                                        categoryPendingDelete = cat
                                                    } else {
                                                        viewModel.deleteProductCategory(cat)
                                                    }
                                                },
                                                modifier = Modifier.size(34.dp)
                                            ) {
                                                Icon(Icons.Default.Delete, contentDescription = "حذف التصنيف", tint = LossRed, modifier = Modifier.size(19.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // 4) WINDOWS 7 BRIDGE & THERMAL LABEL ALGORITHM (TSPL vs VECTOR PDF)
                // =========================================================================
                if (showSection(2)) {
                    EnterpriseSectionCard(
                        title = "خوارزمية طباعة الملصقات الحرارية (TSPL ⇄ PDF متجهي)",
                        subtitle = "اختر بين أوامر TSPL الخام أو محرك PDF المتجهي عالي الدقة",
                        icon = Icons.Default.QrCode,
                        accentColor = GoldAccent,
                        trailingHeader = {
                            StatusBadge(LabelPrintAlgorithm.shortBadgeAr(labelPrintAlgorithm), GoldAccent)
                        }
                    ) {
                        AlgorithmOptionCard(
                            selected = labelPrintAlgorithm == LabelPrintAlgorithm.TSPL,
                            title = "1) خوارزمية TSPL الحرارية المباشرة (RAW)",
                            badge = "سرعة قصوى • أوامر خام",
                            description = "توليد أوامر TSPL2 الثنائية مع باركود Code128 الأصلي وتوسيط نقطي تلقائي (203 DPI). مثالية لطابعات Xprinter و TSC و Gprinter.",
                            icon = Icons.Default.Memory,
                            accentColor = EmeraldPrimary,
                            onClick = { if (isAdmin) labelPrintAlgorithm = LabelPrintAlgorithm.TSPL }
                        )

                        AlgorithmOptionCard(
                            selected = labelPrintAlgorithm == LabelPrintAlgorithm.VECTOR_PDF,
                            title = "2) خوارزمية PDF متجهي فائق الدقة (Vector PDF)",
                            badge = "توافق شامل • خطوط متجهية حادة",
                            description = "رسم هندسي متجهي لكل عمود في الباركود والنصوص العربية بمقاس الملصق الحقيقي (mm). يعمل مع كافة الطابعات الحرارية والطباعة المباشرة من أندرويد.",
                            icon = Icons.Default.PictureAsPdf,
                            accentColor = InfoBlue,
                            onClick = { if (isAdmin) labelPrintAlgorithm = LabelPrintAlgorithm.VECTOR_PDF }
                        )

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        Text("الأبعاد الافتراضية للملصق الحراري (بالمليمتر mm):", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(TsplLabelRenderer.presetSizes) { (pw, ph) ->
                                val curW = labelWidthText.toIntOrNull() ?: 50
                                val curH = labelHeightText.toIntOrNull() ?: 30
                                FilterChip(
                                    selected = curW == pw && curH == ph,
                                    onClick = {
                                        labelWidthText = pw.toString()
                                        labelHeightText = ph.toString()
                                    },
                                    label = { Text("${pw}×${ph} مم") }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(value = labelWidthText, onValueChange = { labelWidthText = it.filter { c -> c.isDigit() } }, label = { Text("العرض mm") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = labelHeightText, onValueChange = { labelHeightText = it.filter { c -> c.isDigit() } }, label = { Text("الطول mm") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(1f))
                            OutlinedTextField(value = labelGapText, onValueChange = { labelGapText = it.filter { c -> c.isDigit() } }, label = { Text("Gap mm") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(0.85f))
                            OutlinedTextField(value = labelDensityText, onValueChange = { labelDensityText = it.filter { c -> c.isDigit() } }, label = { Text("الكثافة") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, shape = RoundedCornerShape(12.dp), modifier = Modifier.weight(0.9f))
                        }

                        // Default Label Text Size Control (v1.7.1)
                        val labelScalePct = kotlin.math.round(labelTextScale.coerceIn(0.65f, 1.60f) * 100f).toInt()
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("حجم النص الافتراضي على الملصق", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    StatusBadge("${labelScalePct}%", EmeraldPrimary)
                                }
                                Slider(
                                    value = labelTextScale.coerceIn(0.65f, 1.60f),
                                    onValueChange = { if (isAdmin) labelTextScale = (kotlin.math.round(it * 20f) / 20f).coerceIn(0.65f, 1.60f) },
                                    valueRange = 0.65f..1.60f,
                                    steps = 18
                                )
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val presets = listOf(
                                        0.80f to "صغير 80%",
                                        1.00f to "متوسط 100%",
                                        1.25f to "كبير 125%",
                                        1.50f to "أكبر 150%"
                                    )
                                    items(presets) { (v, lbl) ->
                                        FilterChip(
                                            selected = kotlin.math.abs(labelTextScale - v) < 0.03f,
                                            onClick = { if (isAdmin) labelTextScale = v },
                                            label = { Text(lbl) }
                                        )
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !bridgeBusy && bridgeHost.isNotBlank(),
                                onClick = {
                                    bridgeBusy = true
                                    saveAllDraftSettings()
                                    val p = bridgePortText.toIntOrNull() ?: 9191
                                    val wMm = labelWidthText.toIntOrNull()?.coerceIn(20, 110) ?: 50
                                    val hMm = labelHeightText.toIntOrNull()?.coerceIn(15, 100) ?: 30
                                    val gMm = labelGapText.toIntOrNull()?.coerceIn(1, 10) ?: 2
                                    val dens = labelDensityText.toIntOrNull()?.coerceIn(1, 15) ?: 10
                                    val tScale = labelTextScale.coerceIn(0.65f, 1.60f)
                                    scope.launch {
                                        val spec = TsplLabelSpec(
                                            widthMm = wMm,
                                            heightMm = hMm,
                                            gapMm = gMm,
                                            density = dens,
                                            copies = 1,
                                            showCompanyName = false,
                                            showPrice = false,
                                            textScale = tScale
                                        )
                                        if (labelPrintAlgorithm == LabelPrintAlgorithm.VECTOR_PDF) {
                                            val (vecPdf, _) = VectorLabelPdfExporter.generateVectorLabelPdfFile(
                                                context = context,
                                                companyName = companyName.ifBlank { "نظام الميزان" },
                                                productName = "ملصق اختبار متجهي",
                                                rawSku = "ALM-2026-001",
                                                productId = 1L,
                                                priceFormatted = "15,000 $baseCurrency",
                                                spec = spec,
                                                pageCopies = 1
                                            )
                                            PrintBridgeClient.printVectorLabelPdfViaBridge(
                                                host = bridgeHost,
                                                port = p,
                                                token = bridgeToken,
                                                printerName = defaultTsplPrinter,
                                                title = "AlMizan Vector Label Test",
                                                vectorPdfFile = vecPdf,
                                                widthMm = wMm,
                                                heightMm = hMm,
                                                copies = 1,
                                                archivePdf = bridgeArchivePdf
                                            ).onSuccess { viewModel.emitMessage(it) }
                                                .onFailure { viewModel.emitMessage(it.message ?: "فشل اختبار الملصق المتجهي") }
                                        } else {
                                            val rendered = TsplLabelRenderer.renderProductLabel(
                                                companyName = companyName.ifBlank { "نظام الميزان" },
                                                productName = "ملصق اختبار TSPL",
                                                rawSku = "ALM-2026-001",
                                                productId = 1L,
                                                priceFormatted = "15,000 $baseCurrency",
                                                spec = spec
                                            )
                                            rendered.previewBitmap.recycle()
                                            PrintBridgeClient.printTsplRawViaBridge(
                                                host = bridgeHost,
                                                port = p,
                                                token = bridgeToken,
                                                printerName = defaultTsplPrinter,
                                                title = "AlMizan TSPL Label Test",
                                                tsplBytes = rendered.tsplBytes
                                            ).onSuccess { viewModel.emitMessage(it) }
                                                .onFailure { viewModel.emitMessage(it.message ?: "فشل اختبار TSPL") }
                                        }
                                        bridgeBusy = false
                                    }
                                },
                                modifier = Modifier.weight(1.25f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                            ) {
                                Icon(Icons.Default.Print, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("اختبار (${LabelPrintAlgorithm.shortBadgeAr(labelPrintAlgorithm)})", style = MaterialTheme.typography.labelMedium)
                            }

                            OutlinedButton(
                                onClick = {
                                    val wMm = labelWidthText.toIntOrNull()?.coerceIn(20, 110) ?: 50
                                    val hMm = labelHeightText.toIntOrNull()?.coerceIn(15, 100) ?: 30
                                    val spec = TsplLabelSpec(
                                        widthMm = wMm,
                                        heightMm = hMm,
                                        showCompanyName = false,
                                        showPrice = false,
                                        textScale = labelTextScale.coerceIn(0.65f, 1.60f)
                                    )
                                    runCatching {
                                        val (vecPdf, _) = VectorLabelPdfExporter.generateVectorLabelPdfFile(
                                            context = context,
                                            companyName = companyName.ifBlank { "نظام الميزان" },
                                            productName = "ملصق اختبار متجهي",
                                            rawSku = "ALM-2026-001",
                                            productId = 1L,
                                            priceFormatted = "15,000 $baseCurrency",
                                            spec = spec,
                                            pageCopies = 1
                                        )
                                        AndroidSystemPrintHelper.printVectorLabelPdf(
                                            context = context,
                                            pdfFile = vecPdf,
                                            jobTitle = "AlMizan_Vector_Label_${wMm}x${hMm}mm",
                                            widthMm = wMm,
                                            heightMm = hMm
                                        ).getOrThrow()
                                    }.onFailure { viewModel.emitMessage("تعذرت الطباعة المباشرة: ${it.message}") }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("طباعة PDF مباشر", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    // Windows 7 Print Bridge Connection Card
                    EnterpriseSectionCard(
                        title = "جسر طباعة ويندوز 7 (A4 والملصقات الحرارية)",
                        subtitle = "اكتشاف تلقائي عبر Wi-Fi، تحديد الطابعات، وإصلاح طابور الطباعة",
                        icon = Icons.Default.Print,
                        accentColor = EmeraldPrimary
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = !bridgeBusy,
                                onClick = {
                                    bridgeBusy = true
                                    bridgeStatusText = "جاري البحث عن الجسر في الشبكة المحلية..."
                                    scope.launch {
                                        val found = PrintBridgeClient.discoverOnLan()
                                        if (found.isNotEmpty()) {
                                            val first = found.first()
                                            bridgeHost = first.ip
                                            bridgePortText = first.port.toString()
                                            if (first.defaultA4Printer.isNotBlank()) defaultA4Printer = first.defaultA4Printer
                                            if (first.defaultTsplPrinter.isNotBlank()) defaultTsplPrinter = first.defaultTsplPrinter
                                            PrintBridgeClient.fetchStatus(first.ip, first.port, bridgeToken).onSuccess { st ->
                                                remotePrinters = st.printers
                                                val bestA4 = PrintBridgeClient.selectBestA4Printer(
                                                    defaultA4Printer,
                                                    st.defaultA4Printer.ifBlank { first.defaultA4Printer },
                                                    st.printers
                                                )
                                                if (bestA4.isNotBlank()) defaultA4Printer = bestA4
                                                val bestTspl = PrintBridgeClient.selectBestTsplPrinter(
                                                    defaultTsplPrinter,
                                                    st.defaultTsplPrinter.ifBlank { first.defaultTsplPrinter },
                                                    st.printers
                                                )
                                                if (bestTspl.isNotBlank()) defaultTsplPrinter = bestTspl
                                            }
                                            viewModel.saveSettings(buildCurrentDraftSettings())
                                            bridgeStatusText = "متصل وحُفظ تلقائياً: ${first.hostName} (${first.ip}:${first.port}) • A4: ${defaultA4Printer.ifBlank { "الافتراضية" }} ✓"
                                            viewModel.emitMessage("تم اكتشاف الجسر وحفظ طابعة A4 تلقائياً ✓")
                                        } else {
                                            bridgeStatusText = "لم يُعثر تلقائياً — أدخل IP الحاسوب يدوياً وتأكد من سماح جدار الحماية"
                                            viewModel.emitMessage("لم يتم العثور على جسر تلقائياً، يمكنك إدخال الـ IP يدوياً")
                                        }
                                        bridgeBusy = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("بحث تلقائي Wi-Fi")
                            }
                            OutlinedButton(
                                enabled = !bridgeBusy && bridgeHost.isNotBlank(),
                                onClick = {
                                    bridgeBusy = true
                                    val p = bridgePortText.toIntOrNull() ?: 9191
                                    scope.launch {
                                        PrintBridgeClient.fetchStatus(bridgeHost, p, bridgeToken)
                                            .onSuccess { st ->
                                                remotePrinters = st.printers
                                                val bestA4 = PrintBridgeClient.selectBestA4Printer(
                                                    defaultA4Printer,
                                                    st.defaultA4Printer,
                                                    st.printers
                                                )
                                                if (bestA4.isNotBlank()) defaultA4Printer = bestA4
                                                val bestTspl = PrintBridgeClient.selectBestTsplPrinter(
                                                    defaultTsplPrinter,
                                                    st.defaultTsplPrinter,
                                                    st.printers
                                                )
                                                if (defaultTsplPrinter.isBlank() && bestTspl.isNotBlank()) defaultTsplPrinter = bestTspl
                                                viewModel.saveSettings(buildCurrentDraftSettings())
                                                val verSuffix = if (st.version.isNotBlank()) " v${st.version}" else ""
                                                bridgeStatusText = "متصل بـ ${st.computerName}$verSuffix (${st.printers.size} طابعة) • A4: ${defaultA4Printer.ifBlank { "الافتراضية" }} ✓"
                                                viewModel.emitMessage("تم الاتصال بالجسر وتثبيت طابعة A4 (${defaultA4Printer.ifBlank { "الافتراضية" }}) ✓")
                                            }
                                            .onFailure { err ->
                                                bridgeStatusText = err.message ?: "تعذر الاتصال بالجسر"
                                                viewModel.emitMessage(bridgeStatusText)
                                            }
                                        bridgeBusy = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("جلب الطابعات")
                            }
                        }

                        if (bridgeStatusText.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (bridgeStatusText.contains("✓")) ProfitGreenBg else GoldSoft
                            ) {
                                Text(
                                    bridgeStatusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (bridgeStatusText.contains("✓")) ProfitGreen else Color(0xFF92400E),
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = bridgeHost,
                                onValueChange = { bridgeHost = it },
                                label = { Text("عنوان IP للجسر") },
                                placeholder = { Text("192.168.1.50") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1.5f)
                            )
                            OutlinedTextField(
                                value = bridgePortText,
                                onValueChange = { bridgePortText = it.filter { ch -> ch.isDigit() } },
                                label = { Text("المنفذ") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(0.8f)
                            )
                        }

                        OutlinedTextField(
                            value = bridgeToken,
                            onValueChange = { bridgeToken = it },
                            label = { Text("رمز الحماية Token (اختياري)") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (remotePrinters.isNotEmpty()) {
                            DropdownPickerField(
                                label = "طابعة الفواتير والتقارير (A4)",
                                selectedText = defaultA4Printer.ifBlank { "اختر طابعة A4..." },
                                options = remotePrinters,
                                itemLabel = { it },
                                onSelect = { selected ->
                                    defaultA4Printer = selected
                                    viewModel.saveSettings(buildCurrentDraftSettings())
                                    val p = bridgePortText.toIntOrNull() ?: 9191
                                    scope.launch {
                                        PrintBridgeClient.saveRemotePrinters(bridgeHost, p, bridgeToken, selected, defaultTsplPrinter)
                                    }
                                }
                            )
                            DropdownPickerField(
                                label = "طابعة الملصقات الحرارية (TSPL أو PDF متجهي)",
                                selectedText = defaultTsplPrinter.ifBlank { "اختر طابعة الملصقات..." },
                                options = remotePrinters,
                                itemLabel = { it },
                                onSelect = { selected ->
                                    defaultTsplPrinter = selected
                                    viewModel.saveSettings(buildCurrentDraftSettings())
                                    val p = bridgePortText.toIntOrNull() ?: 9191
                                    scope.launch {
                                        PrintBridgeClient.saveRemotePrinters(bridgeHost, p, bridgeToken, defaultA4Printer, selected)
                                    }
                                }
                            )
                        } else {
                            OutlinedTextField(
                                value = defaultA4Printer,
                                onValueChange = { defaultA4Printer = it },
                                label = { Text("اسم طابعة الفواتير A4 (أو اتركه للافتراضية)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = defaultTsplPrinter,
                                onValueChange = { defaultTsplPrinter = it },
                                label = { Text("اسم طابعة الملصقات الحرارية (مثل Xprinter / Zebra)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                enabled = !bridgeBusy && bridgeHost.isNotBlank(),
                                onClick = {
                                    bridgeBusy = true
                                    saveAllDraftSettings()
                                    val p = bridgePortText.toIntOrNull() ?: 9191
                                    scope.launch {
                                        PrintBridgeClient.printTestA4(bridgeHost, p, bridgeToken, defaultA4Printer)
                                            .onSuccess { viewModel.emitMessage(it) }
                                            .onFailure { viewModel.emitMessage(it.message ?: "فشل اختبار A4") }
                                        bridgeBusy = false
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تجربة صفحة A4")
                            }

                            OutlinedButton(
                                enabled = !bridgeBusy && bridgeHost.isNotBlank(),
                                onClick = {
                                    bridgeBusy = true
                                    val p = bridgePortText.toIntOrNull() ?: 9191
                                    scope.launch {
                                        PrintBridgeClient.resetRemotePrintQueue(bridgeHost, p, bridgeToken, defaultA4Printer)
                                            .onSuccess { msg ->
                                                bridgeStatusText = msg
                                                viewModel.emitMessage(msg)
                                            }
                                            .onFailure { err ->
                                                viewModel.emitMessage(err.message ?: "تعذر تنظيف طابور الطباعة")
                                            }
                                        bridgeBusy = false
                                    }
                                },
                                modifier = Modifier.weight(1.25f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("إصلاح طابور ويندوز 7")
                            }
                        }
                    }
                }

                // =========================================================================
                // 5) MULTI-ADMIN REAL-TIME SYNC & QR PAIRING
                // =========================================================================
                if (showSection(3)) {
                    EnterpriseSectionCard(
                        title = "المزامنة الفورية بين أجهزة الأدمنية",
                        subtitle = "ربط 3 أجهزة أو أكثر لحظياً (جسر ويندوز 7 / Supabase / Firebase)",
                        icon = Icons.Default.CloudSync,
                        accentColor = InfoBlue,
                        trailingHeader = {
                            val st = state.syncStatus
                            if (syncEnabled) {
                                StatusBadge(
                                    text = when {
                                        st.isSyncing -> "مزامنة..."
                                        st.hasError -> "خطأ اتصال"
                                        st.pendingCount > 0 -> "معلّق: ${st.pendingCount}"
                                        else -> "متزامن ✓"
                                    },
                                    color = when {
                                        st.hasError -> LossRed
                                        st.pendingCount > 0 -> GoldAccent
                                        else -> ProfitGreen
                                    }
                                )
                            }
                        }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("تفعيل المزامنة التلقائية الفورية", fontWeight = FontWeight.Bold)
                                Text("مزامنة فورية عند كل بيع أو إضافة بضاعة + فحص تلقائي كل 4 ثوانٍ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(checked = syncEnabled, onCheckedChange = { if (isAdmin) syncEnabled = it }, enabled = isAdmin)
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                FilterChip(
                                    selected = syncMode == SyncMode.WINDOWS_BRIDGE,
                                    onClick = { if (isAdmin) syncMode = SyncMode.WINDOWS_BRIDGE },
                                    enabled = isAdmin,
                                    label = { Text("جسر ويندوز 7 (شبكة المحل)") },
                                    leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = syncMode == SyncMode.SUPABASE,
                                    onClick = { if (isAdmin) syncMode = SyncMode.SUPABASE },
                                    enabled = isAdmin,
                                    label = { Text("سحابة Supabase") },
                                    leadingIcon = { Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = syncMode == SyncMode.FIREBASE_RTDB,
                                    onClick = { if (isAdmin) syncMode = SyncMode.FIREBASE_RTDB },
                                    enabled = isAdmin,
                                    label = { Text("Firebase RTDB") },
                                    leadingIcon = { Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                )
                            }
                        }

                        OutlinedTextField(
                            value = syncShopCode,
                            onValueChange = { syncShopCode = it },
                            label = { Text("رمز المحل المشترك (Shop Code)") },
                            enabled = isAdmin,
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (syncMode != SyncMode.WINDOWS_BRIDGE) {
                            OutlinedTextField(
                                value = syncCloudUrl,
                                onValueChange = { syncCloudUrl = it },
                                label = {
                                    Text(if (syncMode == SyncMode.SUPABASE) "رابط مشروع Supabase" else "رابط قاعدة Firebase RTDB")
                                },
                                enabled = isAdmin,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = syncApiKey,
                                onValueChange = { syncApiKey = it },
                                label = {
                                    Text(if (syncMode == SyncMode.SUPABASE) "مفتاح Supabase العام" else "مفتاح Firebase Secret")
                                },
                                enabled = isAdmin,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (syncMode == SyncMode.SUPABASE) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FilledTonalButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("AlMizan Supabase SQL", SyncCodec.SUPABASE_SETUP_SQL))
                                            viewModel.emitMessage("تم نسخ كود SQL لتجهيز جداول Supabase ✓")
                                        },
                                        modifier = Modifier.weight(1.3f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("نسخ كود SQL")
                                    }
                                    OutlinedButton(
                                        onClick = { showSupabaseGuide = !showSupabaseGuide },
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(if (showSupabaseGuide) "إخفاء الشرح" else "طريقة التفعيل")
                                    }
                                }
                                if (showSupabaseGuide) {
                                    Surface(shape = RoundedCornerShape(12.dp), color = InfoBlueBg) {
                                        Text(
                                            "1. افتح supabase.com وسجّل دخول بحساب GitHub.\n" +
                                                "2. أنشئ مشروعاً جديداً وافتح SQL Editor وألصق كود SQL واضغط Run.\n" +
                                                "3. انسخ Project URL والمفتاح العام وألصقهما هنا ثم احفظ وارفع النسخة الأساسية.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFF1E3A8A),
                                            modifier = Modifier.padding(10.dp)
                                        )
                                    }
                                }
                            }
                        }

                        if (state.syncStatus.lastStatusText.isNotBlank()) {
                            val lastTime = if (state.syncStatus.lastSyncAtMillis > 0L) {
                                " • ${Formatters.formatDateTime(state.syncStatus.lastSyncAtMillis)}"
                            } else ""
                            Text(
                                "${state.syncStatus.lastStatusText}$lastTime",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.syncStatus.hasError) LossRed else ProfitGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    saveAllDraftSettings()
                                    viewModel.syncNow(silent = false)
                                },
                                enabled = syncEnabled && !state.syncStatus.isSyncing,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                            ) {
                                Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("مزامنة الآن")
                            }
                            OutlinedButton(
                                onClick = {
                                    saveAllDraftSettings()
                                    viewModel.publishBaseSnapshotToCloud()
                                },
                                enabled = isAdmin && !state.syncStatus.isSyncing,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("رفع نسخة", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(
                                onClick = { showPullSnapshotConfirm = true },
                                enabled = !state.syncStatus.isSyncing,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("سحب", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    saveAllDraftSettings()
                                    showPairingQrDialog = true
                                },
                                enabled = isAdmin,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                            ) {
                                Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("عرض QR للربط")
                            }
                            Button(
                                onClick = { showPairingScanner = true },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color(0xFF0F172A))
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("مسح QR للربط", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // =========================================================================
                // 6) USERS MANAGEMENT, PIN SECURITY & APPEARANCE
                // =========================================================================
                if (showSection(4)) {
                    EnterpriseSectionCard(
                        title = "الحماية والمظهر البصري",
                        subtitle = "قفل رمز PIN والوضع الليلي المريح للعين",
                        icon = Icons.Default.Security,
                        accentColor = InfoBlue
                    ) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("تفعيل قفل التطبيق برمز PIN", fontWeight = FontWeight.SemiBold)
                                Text("الرمز الافتراضي للمدير: 1234 | المحاسب: 2222 | الكاشير: 3333", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = pinEnabled,
                                onCheckedChange = {
                                    if (isAdmin) {
                                        pinEnabled = it
                                        viewModel.saveSettings(buildCurrentDraftSettings().copy(pinEnabled = it))
                                    }
                                },
                                enabled = isAdmin
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("الوضع الليلي (Dark Mode)", fontWeight = FontWeight.SemiBold)
                                Text("تبديل فوري لألوان داكنة مريحة في الإضاءة المنخفضة", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = darkMode,
                                onCheckedChange = {
                                    darkMode = it
                                    viewModel.saveSettings(buildCurrentDraftSettings().copy(darkMode = it))
                                }
                            )
                        }
                    }

                    if (isAdmin) {
                        val adminCount = state.users.count { it.role == UserRole.ADMIN && it.isActive }
                        EnterpriseSectionCard(
                            title = "إدارة الأدمنية والمستخدمين ($adminCount أدمن)",
                            subtitle = "أضف حساباً لكل جهاز بصلاحيات كاملة أو محاسب/كاشير",
                            icon = Icons.Default.ManageAccounts,
                            accentColor = VioletAccent,
                            trailingHeader = {
                                FilledTonalButton(
                                    onClick = { showUserDialog = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("أدمن جديد", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        ) {
                            state.users.forEachIndexed { idx, u ->
                                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                val isCurrent = state.activeUser?.id == u.id
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(u.fullName, fontWeight = FontWeight.SemiBold)
                                            if (isCurrent) StatusBadge("نشط هنا", ProfitGreen)
                                        }
                                        Text("@${u.username}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        StatusBadge(
                                            UserRole.labelAr(u.role),
                                            if (u.role == UserRole.ADMIN) EmeraldPrimary else InfoBlue
                                        )
                                        IconButton(onClick = { editingUser = u }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Default.Edit, contentDescription = "تعديل", tint = InfoBlue, modifier = Modifier.size(18.dp))
                                        }
                                        IconButton(onClick = { viewModel.deleteUser(u.id) }, modifier = Modifier.size(32.dp)) {
                                            Icon(Icons.Default.Delete, contentDescription = "حذف", tint = LossRed, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // =========================================================================
                // 7) SYSTEM HEALTH AUDIT & BACKUP / RESTORE
                // =========================================================================
                if (showSection(5)) {
                    val tb = state.trialBalance
                    EnterpriseSectionCard(
                        title = "فحص سلامة الحسابات والنسخ الاحتياطي",
                        subtitle = "حالة توازن الحسابات وتصدير أو استعادة قاعدة البيانات JSON",
                        icon = Icons.Default.Backup,
                        accentColor = if (tb.isBalanced) ProfitGreen else LossRed,
                        trailingHeader = {
                            StatusBadge(
                                if (tb.isBalanced) "الحسابات متوازنة ✓" else "راجع الحسابات",
                                if (tb.isBalanced) ProfitGreen else LossRed
                            )
                        }
                    ) {
                        MetricSummaryStrip(
                            cells = listOf(
                                SummaryMetricCell("المنتجات", "${state.products.size}", EmeraldPrimary),
                                SummaryMetricCell("الفواتير", "${state.invoices.size}", InfoBlue),
                                SummaryMetricCell("العملاء", "${state.contacts.size}", GoldAccent),
                                SummaryMetricCell("المصاريف", "${state.vouchers.count { it.type == com.almizan.accounting.data.local.entity.VoucherType.EXPENSE }}", LossRed)
                            )
                        )
                        if (isAdmin) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        viewModel.exportBackupJson { json ->
                                            val file = ShareHelper.saveBackupFile(context, json)
                                            ShareHelper.shareFile(context, file, "application/json", "حفظ ومشاركة النسخة الاحتياطية")
                                            viewModel.emitMessage("تم إنشاء النسخة الاحتياطية: ${file.name}")
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                                ) {
                                    Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("تصدير نسخة")
                                }
                                OutlinedButton(
                                    onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("استعادة نسخة")
                                }
                            }
                            OutlinedButton(
                                onClick = { showResetConfirm = true },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = LossRed)
                            ) {
                                Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("تصفير البيانات والبدء بقاعدة نظيفة")
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }

    categoryPendingDelete?.let { cat ->
        val usedCount = productCountByCategory[cat] ?: 0
        AlertDialog(
            onDismissRequest = { categoryPendingDelete = null },
            title = { Text("حذف التصنيف «$cat»؟", fontWeight = FontWeight.Bold, color = LossRed) },
            text = {
                Text("يوجد حالياً $usedCount منتج ضمن هذا التصنيف. عند الحذف سيتم إزالة التصنيف ونقل هذه المنتجات تلقائياً إلى التصنيف الافتراضي «عام» دون فقدان أي منتج.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteProductCategory(cat)
                        categoryPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) { Text("نعم، احذف التصنيف") }
            },
            dismissButton = {
                TextButton(onClick = { categoryPendingDelete = null }) { Text("إلغاء") }
            }
        )
    }

    if (showUserDialog || editingUser != null) {
        UserEditorDialog(
            existing = editingUser,
            onDismiss = {
                showUserDialog = false
                editingUser = null
            },
            onSave = { id, fullName, username, pin, role ->
                viewModel.saveUser(id, fullName, username, pin, role, true) {
                    showUserDialog = false
                    editingUser = null
                }
            }
        )
    }

    if (showPairingQrDialog) {
        val draftCfg = buildCurrentDraftSettings()
        val qrPayload = remember(draftCfg) { SyncCodec.encodePairingQr(draftCfg) }
        val qrBmp = remember(qrPayload) { QrCodeGenerator.generateQrBitmap(qrPayload, 520) }
        AlertDialog(
            onDismissRequest = { showPairingQrDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.QrCode2, contentDescription = null, tint = EmeraldPrimary)
                    Text("رمز QR لربط أجهزة الأدمنية", fontWeight = FontWeight.Bold)
                }
            },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (qrBmp != null) {
                        Box(
                            modifier = Modifier
                                .size(230.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .padding(10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBmp.asImageBitmap(),
                                contentDescription = "Pairing QR",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Text(
                        "الوضع: ${SyncMode.labelAr(draftCfg.syncMode)}\nرمز المحل: ${draftCfg.syncShopCode}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = EmeraldDeep
                    )
                    Text(
                        "قبل المسح، اضغط «رفع نسخة» من هذا الجهاز أولاً، ثم امسح هذا الكود من الهاتف الثاني أو الثالث.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = { showPairingQrDialog = false }) { Text("إغلاق") }
            }
        )
    }

    if (showPairingScanner) {
        BarcodeScannerDialog(
            title = "امسح QR الربط من الجهاز الرئيسي",
            continuousMode = false,
            onBarcodeScanned = { scanned ->
                showPairingScanner = false
                viewModel.applyPairingQr(scanned, autoPullSnapshot = true)
            },
            onDismiss = { showPairingScanner = false }
        )
    }

    if (showPullSnapshotConfirm) {
        AlertDialog(
            onDismissRequest = { showPullSnapshotConfirm = false },
            title = { Text("سحب النسخة الأساسية للجهاز الجديد", fontWeight = FontWeight.Bold, color = InfoBlue) },
            text = {
                Text(
                    "سيتم سحب كامل المنتجات والمخازن والعملاء والأدمنية والفواتير من مركز المزامنة (${SyncMode.labelAr(syncMode)}) واستبدال البيانات المحلية على هذا الهاتف، ثم تفعيل المزامنة الفورية المستمرة."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPullSnapshotConfirm = false
                        viewModel.saveSettings(buildCurrentDraftSettings().copy(syncEnabled = true))
                        viewModel.pullBaseSnapshotFromCloud()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                ) { Text("نعم، اسحب النسخة الآن") }
            },
            dismissButton = { TextButton(onClick = { showPullSnapshotConfirm = false }) { Text("إلغاء") } }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("تأكيد تصفير كافة العمليات", fontWeight = FontWeight.Bold, color = LossRed) },
            text = { Text("سيتم حذف جميع الفواتير والسندات والقيود والأصناف والعملاء مع إعادة شجرة الحسابات الافتراضية. يُنصح بأخذ نسخة احتياطية أولاً.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetAllData()
                        showResetConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = LossRed)
                ) { Text("نعم، تصفير الآن") }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("إلغاء") } }
        )
    }
}

@Composable
private fun AlgorithmOptionCard(
    selected: Boolean,
    title: String,
    badge: String,
    description: String,
    icon: ImageVector,
    accentColor: Color,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) accentColor.copy(alpha = 0.09f) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(
            width = if (selected) 1.8.dp else 1.dp,
            color = if (selected) accentColor else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(13.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RadioButton(
                selected = selected,
                onClick = onClick,
                colors = RadioButtonDefaults.colors(selectedColor = accentColor),
                modifier = Modifier.size(22.dp).padding(top = 2.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(17.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface
                    )
                }
                StatusBadge(badge, accentColor)
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun UserEditorDialog(
    existing: UserEntity?,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, String?, String) -> Unit
) {
    var fullName by remember { mutableStateOf(existing?.fullName ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var pin by remember { mutableStateOf("") }
    var role by remember { mutableStateOf(existing?.role ?: UserRole.ADMIN) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "إضافة أدمن / مستخدم جديد" else "تعديل بيانات المستخدم", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = fullName,
                    onValueChange = { fullName = it },
                    label = { Text("الاسم الكامل (يظهر كبائع في الفاتورة) *") },
                    placeholder = { Text("مثال: أحمد — أدمن 2") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text("اسم المستخدم بالإنجليزي *") },
                    placeholder = { Text("مثال: admin2") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { if (it.length <= 6) pin = it },
                    label = { Text(if (existing == null) "رمز PIN (4 أرقام) *" else "رمز PIN جديد (اتركه فارغاً للإبقاء)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    singleLine = true
                )
                DropdownPickerField(
                    label = "الصلاحية",
                    selectedText = UserRole.labelAr(role),
                    options = listOf(UserRole.ADMIN, UserRole.ACCOUNTANT, UserRole.CASHIER),
                    itemLabel = {
                        when (it) {
                            UserRole.ADMIN -> "مدير النظام / أدمن (كامل الصلاحيات)"
                            else -> UserRole.labelAr(it)
                        }
                    },
                    onSelect = { role = it }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSave(existing?.id ?: 0L, fullName, username, pin.ifBlank { null }, role) }) { Text("حفظ") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("إلغاء") } }
    )
}

@Composable
private fun InvoiceSettingToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = { if (enabled) onCheckedChange(it) }, enabled = enabled)
    }
}
