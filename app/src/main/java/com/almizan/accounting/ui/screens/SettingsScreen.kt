package com.almizan.accounting.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.almizan.accounting.data.local.entity.SyncMode
import com.almizan.accounting.data.local.entity.UserEntity
import com.almizan.accounting.data.local.entity.UserRole
import com.almizan.accounting.domain.AccountingCalculator
import com.almizan.accounting.ui.components.BarcodeScannerDialog
import com.almizan.accounting.ui.components.DropdownPickerField
import com.almizan.accounting.ui.components.StatusBadge
import com.almizan.accounting.ui.theme.*
import com.almizan.accounting.ui.viewmodel.AccountingViewModel
import com.almizan.accounting.ui.viewmodel.AppUiState
import com.almizan.accounting.util.Formatters
import com.almizan.accounting.util.PrintBridgeClient
import com.almizan.accounting.util.QrCodeGenerator
import com.almizan.accounting.util.ShareHelper
import com.almizan.accounting.util.SyncCodec
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: AppUiState,
    viewModel: AccountingViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = state.settings
    val isAdmin = UserRole.canAccessSettings(state.activeUser?.role ?: UserRole.ADMIN)

    var companyName by remember(s) { mutableStateOf(s.companyName) }
    var businessActivity by remember(s) { mutableStateOf(s.businessActivity) }
    var phone by remember(s) { mutableStateOf(s.phone) }
    var address by remember(s) { mutableStateOf(s.address) }
    var taxNumber by remember(s) { mutableStateOf(s.taxNumber) }
    var invoiceFooter by remember(s) { mutableStateOf(s.invoiceFooter) }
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

    // Windows 7 32-bit Print Bridge state
    var bridgeHost by remember(s) { mutableStateOf(s.bridgeHost) }
    var bridgePortText by remember(s) { mutableStateOf(s.bridgePort.toString()) }
    var bridgeToken by remember(s) { mutableStateOf(s.bridgeToken) }
    var defaultA4Printer by remember(s) { mutableStateOf(s.defaultA4Printer) }
    var defaultTsplPrinter by remember(s) { mutableStateOf(s.defaultTsplPrinter) }
    var labelWidthText by remember(s) { mutableStateOf(s.labelWidthMm.toString()) }
    var labelHeightText by remember(s) { mutableStateOf(s.labelHeightMm.toString()) }
    var labelGapText by remember(s) { mutableStateOf(s.labelGapMm.toString()) }
    var labelDensityText by remember(s) { mutableStateOf(s.labelDensity.toString()) }

    // Professional Invoice A4 PDF & Bridge Customization state
    var bridgeMonochromeOnly by remember(s) { mutableStateOf(s.bridgeMonochromeOnly) }
    var bridgePrintDpi by remember(s) { mutableStateOf(s.bridgePrintDpi) }
    var bridgeArchivePdf by remember(s) { mutableStateOf(s.bridgeArchivePdf) }
    var invoiceTitleSale by remember(s) { mutableStateOf(s.invoiceTitleSale) }
    var invoiceFontScale by remember(s) { mutableStateOf(s.invoiceFontScale) }
    var invoiceMarginPt by remember(s) { mutableStateOf(s.invoiceMarginPt) }
    var invoiceCopiesText by remember(s) { mutableStateOf(s.invoiceCopiesDefault.toString()) }
    var invoiceShowPriceTier by remember(s) { mutableStateOf(s.invoiceShowPriceTier) }
    var invoiceShowItemUnit by remember(s) { mutableStateOf(s.invoiceShowItemUnit) }
    var invoiceShowNotes by remember(s) { mutableStateOf(s.invoiceShowNotes) }
    var invoiceShowRemaining by remember(s) { mutableStateOf(s.invoiceShowRemaining) }
    var invoiceShowSignatureLine by remember(s) { mutableStateOf(s.invoiceShowSignatureLine) }
    var invoiceShowTaxNumber by remember(s) { mutableStateOf(s.invoiceShowTaxNumber) }

    // Multi-Admin Real-Time Sync State (Win7 Bridge LAN + Supabase Free Cloud + Firebase RTDB)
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
        invoiceTitleSale = invoiceTitleSale.trim().ifBlank { "فاتورة بيع" },
        invoiceFontScale = invoiceFontScale.coerceIn(0.85f, 1.35f),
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
                title = { Text("الإعدادات والأدمنية والمزامنة", fontWeight = FontWeight.Bold) },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Active Admin Switcher (Per-Device — persists independently on Device 1, Device 2, Device 3)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Badge, contentDescription = null, tint = EmeraldPrimary)
                            Text("الأدمن / البائع النشط على هذا الجهاز", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        StatusBadge("جهاز #${state.syncStatus.deviceId}", InfoBlue)
                    }
                    Text(
                        "الحساب النشط: ${state.activeUser?.fullName ?: ""} (${UserRole.labelAr(state.activeUser?.role ?: UserRole.ADMIN)}) — يظهر اسمه تلقائياً فوق اسم الزبون في جميع فواتير هذا الهاتف.",
                        style = MaterialTheme.typography.bodySmall,
                        color = EmeraldPrimary
                    )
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

            // Multi-Admin Real-Time Cloud & LAN Synchronization Card (Iraq-Compatible: Win7 Bridge + Supabase + Firebase RTDB)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.CloudSync, contentDescription = null, tint = InfoBlue)
                            Text("المزامنة الفورية بين أجهزة الأدمنية", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        val st = state.syncStatus
                        if (syncEnabled) {
                            StatusBadge(
                                text = when {
                                    st.isSyncing -> "جاري المزامنة..."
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

                    Text(
                        "شارك البرنامج على 3 أجهزة أو أكثر بنفس الوقت: أي منتج يضيفه أدمن يظهر عند الجميع، وأي فاتورة بيع تتأتمت فوراً مع المخازن والأرصدة بدون تعارض، مع إرسال الطباعة لنفس جسر ويندوز 7.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفعيل المزامنة التلقائية الفورية", fontWeight = FontWeight.Bold)
                            Text("مزامنة فورية عند كل حركة + فحص تلقائي كل 4 ثوانٍ", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = syncEnabled, onCheckedChange = { if (isAdmin) syncEnabled = it }, enabled = isAdmin)
                    }

                    Text("اختر وضع المزامنة (جميعها تعمل في العراق 100%):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            FilterChip(
                                selected = syncMode == SyncMode.WINDOWS_BRIDGE,
                                onClick = { if (isAdmin) syncMode = SyncMode.WINDOWS_BRIDGE },
                                enabled = isAdmin,
                                label = { Text("1) جسر ويندوز 7 (شبكة المحل)") },
                                leadingIcon = { Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = syncMode == SyncMode.SUPABASE,
                                onClick = { if (isAdmin) syncMode = SyncMode.SUPABASE },
                                enabled = isAdmin,
                                label = { Text("2) Supabase (سحابة مجانية)") },
                                leadingIcon = { Icon(Icons.Default.Cloud, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                        item {
                            FilterChip(
                                selected = syncMode == SyncMode.FIREBASE_RTDB,
                                onClick = { if (isAdmin) syncMode = SyncMode.FIREBASE_RTDB },
                                enabled = isAdmin,
                                label = { Text("3) Firebase RTDB") },
                                leadingIcon = { Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = syncShopCode,
                        onValueChange = { syncShopCode = it },
                        label = { Text("رمز المحل المشترك (Shop Code — يطابق كل الأجهزة)") },
                        placeholder = { Text("almizan_shop") },
                        enabled = isAdmin,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (syncMode == SyncMode.WINDOWS_BRIDGE) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = EmeraldLight.copy(alpha = 0.45f)
                        ) {
                            Text(
                                "وضع جسر ويندوز 7: لا يحتاج إنترنت ولا أي حساب سحابي! شغّل AlMizan-PrintBridge-Win7-x86.exe (v1.5) على حاسوب المحل واضبط الـ IP في قسم «جسر طباعة ويندوز 7» بالأسفل.",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldDeep,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    } else {
                        OutlinedTextField(
                            value = syncCloudUrl,
                            onValueChange = { syncCloudUrl = it },
                            label = {
                                Text(
                                    if (syncMode == SyncMode.SUPABASE) "رابط مشروع Supabase (Project URL)"
                                    else "رابط قاعدة Firebase RTDB (Database URL)"
                                )
                            },
                            placeholder = {
                                Text(
                                    if (syncMode == SyncMode.SUPABASE) "https://xxxx.supabase.co"
                                    else "https://xxxx-default-rtdb.firebaseio.com"
                                )
                            },
                            enabled = isAdmin,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = syncApiKey,
                            onValueChange = { syncApiKey = it },
                            label = {
                                Text(
                                    if (syncMode == SyncMode.SUPABASE) "مفتاح Supabase (anon public key)"
                                    else "مفتاح Firebase Secret (اختياري في Test Mode)"
                                )
                            },
                            enabled = isAdmin,
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (syncMode == SyncMode.SUPABASE) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilledTonalButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("AlMizan Supabase SQL", SyncCodec.SUPABASE_SETUP_SQL))
                                        viewModel.emitMessage("تم نسخ كود SQL لتجهيز جداول Supabase بنجاح ✓")
                                    },
                                    modifier = Modifier.weight(1.3f)
                                ) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("نسخ كود SQL", style = MaterialTheme.typography.labelMedium)
                                }
                                OutlinedButton(
                                    onClick = { showSupabaseGuide = !showSupabaseGuide },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (showSupabaseGuide) "إخفاء الشرح" else "طريقة التفعيل", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            if (showSupabaseGuide) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = InfoBlue.copy(alpha = 0.08f)
                                ) {
                                    Text(
                                        "1. افتح supabase.com وسجّل دخول مجاناً بحساب GitHub (يعمل في العراق بدون بطاقة).\n" +
                                            "2. أنشئ مشروعاً جديداً (New Project) ثم افتح SQL Editor وألصق كود SQL المنسوخ واضغط Run.\n" +
                                            "3. من Project Settings -> API انسخ Project URL ومفتاح anon public وألصقهما هنا، ثم اضغط حفظ وارفع النسخة الأساسية!",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }
                        }
                    }

                    if (state.syncStatus.lastStatusText.isNotBlank()) {
                        val lastTime = if (state.syncStatus.lastSyncAtMillis > 0L) {
                            " • آخر مزامنة: ${Formatters.formatDateTime(state.syncStatus.lastSyncAtMillis)}"
                        } else ""
                        Text(
                            "${state.syncStatus.lastStatusText}$lastTime",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (state.syncStatus.hasError) LossRed else ProfitGreen,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    // Sync Actions Row 1: Save & Sync Now
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.saveSettings(buildCurrentDraftSettings())
                            },
                            enabled = isAdmin,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
                        ) {
                            Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("حفظ المزامنة")
                        }
                        FilledTonalButton(
                            onClick = {
                                viewModel.saveSettings(buildCurrentDraftSettings())
                                viewModel.syncNow(silent = false)
                            },
                            enabled = syncEnabled && !state.syncStatus.isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("مزامنة الآن")
                        }
                    }

                    // Sync Actions Row 2: Initial Base Snapshot Publish (Device 1) & Pull (Devices 2 & 3)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                viewModel.saveSettings(buildCurrentDraftSettings())
                                viewModel.publishBaseSnapshotToCloud()
                            },
                            enabled = isAdmin && !state.syncStatus.isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("رفع نسخة أساسية", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { showPullSnapshotConfirm = true },
                            enabled = !state.syncStatus.isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("سحب (جهاز جديد)", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    // Sync Actions Row 3: 1-Tap QR Pairing between Devices 1, 2, 3!
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                viewModel.saveSettings(buildCurrentDraftSettings())
                                showPairingQrDialog = true
                            },
                            enabled = isAdmin,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                        ) {
                            Icon(Icons.Default.QrCode2, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("عرض QR للربط", style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = { showPairingScanner = true },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = GoldAccent, contentColor = Color(0xFF0F172A))
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("مسح QR للربط", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }

            // Company Profile
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Business, contentDescription = null, tint = EmeraldPrimary)
                        Text("بيانات الشركة (تظهر في الفواتير و PDF)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    OutlinedTextField(value = companyName, onValueChange = { companyName = it }, label = { Text("اسم الشركة / المحل") }, enabled = isAdmin, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = businessActivity, onValueChange = { businessActivity = it }, label = { Text("النشاط التجاري") }, enabled = isAdmin, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("الهاتف") }, enabled = isAdmin, singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = taxNumber, onValueChange = { taxNumber = it }, label = { Text("الرقم الضريبي") }, enabled = isAdmin, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("العنوان") }, enabled = isAdmin, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = invoiceFooter, onValueChange = { invoiceFooter = it }, label = { Text("تذييل الفاتورة") }, enabled = isAdmin, modifier = Modifier.fillMaxWidth())
                }
            }

            // Dual QR Code Card (QR #1 Telegram everywhere + QR #2 Invoice-Only beside Telegram + Adjustable Size)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.QrCode2, contentDescription = null, tint = InfoBlue)
                        Text("رموز QR أعلى الفاتورة والتحكم بحجمها للطباعة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "QR الأول (التلغرام) يظهر أعلى الصفحة الرئيسية وأعلى الفواتير، أما QR الثاني فيظهر في قائمة الفاتورة فقط بجانب QR التلغرام، ويمكنك التحكم بحجمهما للطباعة عبر الجسر.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // QR #1: Primary (Telegram / Channel)
                    Text("1) QR الأول (قناة التلغرام):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = EmeraldPrimary)
                    OutlinedTextField(
                        value = qrChannelLabel,
                        onValueChange = { qrChannelLabel = it },
                        label = { Text("العنوان تحت QR الأول (مثال: قناة التلغرام)") },
                        enabled = isAdmin,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = qrChannelUrl,
                        onValueChange = { qrChannelUrl = it },
                        label = { Text("رابط أو معرّف QR الأول (مثال: @MyChannel أو https://t.me/MyChannel)") },
                        enabled = isAdmin,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("إظهار QR التلغرام أعلى فواتير وتقارير A4", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Switch(checked = showQrOnInvoices, onCheckedChange = { if (isAdmin) showQrOnInvoices = it }, enabled = isAdmin)
                    }

                    HorizontalDivider()

                    // QR #2: Secondary (Invoices ONLY — beside Telegram QR)
                    Text("2) QR الثاني (يظهر في قائمة الفاتورة فقط بجانب QR التلغرام):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = InfoBlue)
                    OutlinedTextField(
                        value = qrSecondaryLabel,
                        onValueChange = { qrSecondaryLabel = it },
                        label = { Text("العنوان تحت QR الثاني (مثال: واتساب / إنستغرام / الموقع)") },
                        enabled = isAdmin,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = qrSecondaryUrl,
                        onValueChange = { qrSecondaryUrl = it },
                        label = { Text("رابط أو نص QR الثاني (رابط موقع، واتساب، إنستغرام، زين كاش...)") },
                        enabled = isAdmin,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val looksLikePhone = qrSecondaryUrl.trim().isNotBlank() &&
                        !qrSecondaryUrl.contains("://") &&
                        qrSecondaryUrl.filter { it.isDigit() }.length in 10..15 &&
                        qrSecondaryUrl.all { it.isDigit() || it == '+' || it == ' ' || it == '-' }
                    if (looksLikePhone && isAdmin) {
                        FilledTonalButton(
                            onClick = {
                                val wa = com.almizan.accounting.util.WhatsAppHelper.buildWhatsAppUrl(qrSecondaryUrl)
                                if (wa.isNotBlank()) qrSecondaryUrl = wa
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text("تحويل الرقم تلقائياً إلى رابط واتساب (wa.me)", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("إظهار QR الثاني في قائمة الفاتورة فقط", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Switch(checked = showSecondaryQrOnInvoices, onCheckedChange = { if (isAdmin) showSecondaryQrOnInvoices = it }, enabled = isAdmin)
                    }

                    HorizontalDivider()

                    // QR Size Controller for Bridge & A4 PDF Printing
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("حجم رموز QR عند الطباعة عبر الجسر:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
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
                    }

                    // Live Side-by-Side Scaled Preview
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
                                .clip(RoundedCornerShape(12.dp))
                                .background(EmeraldLight.copy(alpha = 0.45f))
                                .padding(10.dp),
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
            }

            // Currency & Exchange Rate
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.AttachMoney, contentDescription = null, tint = GoldAccent)
                        Text("العملات وسعر الصرف والضريبة", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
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
                            modifier = Modifier.weight(1.3f)
                        )
                        OutlinedTextField(
                            value = defaultTaxText,
                            onValueChange = { defaultTaxText = it },
                            label = { Text("الضريبة الافتراضية %") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            enabled = isAdmin,
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Windows 7 32-bit Print Bridge (A4 & TSPL Barcode)
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Print, contentDescription = null, tint = EmeraldPrimary)
                        Text("جسر طباعة ويندوز 7 (A4 و باركود TSPL)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "شغّل ملف AlMizan-PrintBridge-Win7-x86.exe على حاسوب ويندوز 7 المتصل بنفس شبكة الواي فاي، ثم اضغط البحث التلقائي.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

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
                                        bridgeStatusText = "متصل وحُفظ تلقائياً: ${first.hostName} (${first.ip}:${first.port}) • طابعة A4: ${defaultA4Printer.ifBlank { "الافتراضية" }} ✓"
                                        viewModel.emitMessage("تم اكتشاف الجسر وحفظ طابعة A4 تلقائياً ✓")
                                    } else {
                                        bridgeStatusText = "لم يُعثر تلقائياً — أدخل IP الحاسوب يدوياً وتأكد من سماح جدار الحماية"
                                        viewModel.emitMessage("لم يتم العثور على جسر تلقائياً، يمكنك إدخال الـ IP يدوياً")
                                    }
                                    bridgeBusy = false
                                }
                            },
                            modifier = Modifier.weight(1f),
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
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("جلب الطابعات")
                        }
                    }

                    if (bridgeStatusText.isNotBlank()) {
                        Text(
                            bridgeStatusText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (bridgeStatusText.contains("✓")) ProfitGreen else GoldAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = bridgeHost,
                            onValueChange = { bridgeHost = it },
                            label = { Text("عنوان IP للجسر") },
                            placeholder = { Text("192.168.1.50") },
                            singleLine = true,
                            modifier = Modifier.weight(1.5f)
                        )
                        OutlinedTextField(
                            value = bridgePortText,
                            onValueChange = { bridgePortText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("المنفذ") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            modifier = Modifier.weight(0.8f)
                        )
                    }

                    OutlinedTextField(
                        value = bridgeToken,
                        onValueChange = { bridgeToken = it },
                        label = { Text("رمز الحماية Token (اختياري - يطابق الجسر)") },
                        singleLine = true,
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
                            label = "طابعة الباركود الحرارية (TSPL)",
                            selectedText = defaultTsplPrinter.ifBlank { "اختر طابعة TSPL..." },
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
                            label = { Text("اسم طابعة A4 (أو اتركه للافتراضية)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = defaultTsplPrinter,
                            onValueChange = { defaultTsplPrinter = it },
                            label = { Text("اسم طابعة الباركود TSPL (مثل Xprinter XP-365B)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Text("المقاس الافتراضي لملصقات الباركود TSPL:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(value = labelWidthText, onValueChange = { labelWidthText = it.filter { c -> c.isDigit() } }, label = { Text("العرض mm") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = labelHeightText, onValueChange = { labelHeightText = it.filter { c -> c.isDigit() } }, label = { Text("الارتفاع mm") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(1f))
                        OutlinedTextField(value = labelGapText, onValueChange = { labelGapText = it.filter { c -> c.isDigit() } }, label = { Text("Gap") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(0.8f))
                        OutlinedTextField(value = labelDensityText, onValueChange = { labelDensityText = it.filter { c -> c.isDigit() } }, label = { Text("الكثافة") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.weight(0.9f))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            enabled = !bridgeBusy && bridgeHost.isNotBlank(),
                            onClick = {
                                bridgeBusy = true
                                viewModel.saveSettings(buildCurrentDraftSettings())
                                val p = bridgePortText.toIntOrNull() ?: 9191
                                scope.launch {
                                    PrintBridgeClient.printTestA4(bridgeHost, p, bridgeToken, defaultA4Printer)
                                        .onSuccess { viewModel.emitMessage(it) }
                                        .onFailure { viewModel.emitMessage(it.message ?: "فشل اختبار A4") }
                                    bridgeBusy = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("تجربة A4") }

                        FilledTonalButton(
                            enabled = !bridgeBusy && bridgeHost.isNotBlank(),
                            onClick = {
                                bridgeBusy = true
                                viewModel.saveSettings(buildCurrentDraftSettings())
                                val p = bridgePortText.toIntOrNull() ?: 9191
                                scope.launch {
                                    PrintBridgeClient.printTestTspl(bridgeHost, p, bridgeToken, defaultTsplPrinter)
                                        .onSuccess { viewModel.emitMessage(it) }
                                        .onFailure { viewModel.emitMessage(it.message ?: "فشل اختبار TSPL") }
                                    bridgeBusy = false
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("تجربة TSPL") }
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
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("إصلاح وتنشيط طابور الطباعة في ويندوز 7 (حذف المهام العالقة)")
                    }
                }
            }

            // Professional Invoice A4 PDF & Bridge Customization Card
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Tune, contentDescription = null, tint = EmeraldPrimary)
                        Text("تخصيص فاتورة الطباعة والجسر (A4 PDF عالي الدقة)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "تحكم كامل بتصميم وشكل الفاتورة المرسلة بصيغة PDF عالية الدقة إلى جسر ويندوز 7 مع فصل نمط الأبيض والأسود للطابعة عن الألوان عند المشاركة.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Monochrome Bridge Toggle
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("طباعة أبيض وأسود فقط عبر الجسر (ليزر)", fontWeight = FontWeight.SemiBold)
                            Text("يوفّر الحبر ويجعل الكتابة حادة على الطابعات الأحادية، بينما تبقى مشاركة PDF والصور ملوّنة.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = bridgeMonochromeOnly, onCheckedChange = { if (isAdmin) bridgeMonochromeOnly = it }, enabled = isAdmin)
                    }

                    // Print DPI selector (200 / 300 / 600 DPI)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("دقة PDF المرسلة إلى جسر الطباعة:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(
                                selected = bridgePrintDpi == 600,
                                onClick = { if (isAdmin) bridgePrintDpi = 600 },
                                enabled = isAdmin,
                                label = { Text("600 DPI (ليزر فائق)") }
                            )
                            FilterChip(
                                selected = bridgePrintDpi == 300,
                                onClick = { if (isAdmin) bridgePrintDpi = 300 },
                                enabled = isAdmin,
                                label = { Text("300 DPI") }
                            )
                            FilterChip(
                                selected = bridgePrintDpi == 200,
                                onClick = { if (isAdmin) bridgePrintDpi = 200 },
                                enabled = isAdmin,
                                label = { Text("200 DPI") }
                            )
                        }
                    }

                    // Archive High-Res PDF copy on Windows 7 PC
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("أرشفة نسخة PDF أصلية على حاسوب ويندوز 7", fontWeight = FontWeight.SemiBold)
                            Text("يحفظ الجسر ملف PDF عالي الدقة داخل مجلد printed_pdfs بجانب الطباعة الفورية.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = bridgeArchivePdf, onCheckedChange = { if (isAdmin) bridgeArchivePdf = it }, enabled = isAdmin)
                    }

                    HorizontalDivider()

                    // Custom Sales Invoice Title & Default Copies
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = invoiceTitleSale,
                            onValueChange = { invoiceTitleSale = it },
                            label = { Text("عنوان فاتورة المبيعات") },
                            placeholder = { Text("فاتورة بيع / قائمة بيع") },
                            enabled = isAdmin,
                            singleLine = true,
                            modifier = Modifier.weight(1.6f)
                        )
                        OutlinedTextField(
                            value = invoiceCopiesText,
                            onValueChange = { if (it.length <= 2) invoiceCopiesText = it.filter { ch -> ch.isDigit() } },
                            label = { Text("النسخ") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            enabled = isAdmin,
                            singleLine = true,
                            modifier = Modifier.weight(0.75f)
                        )
                    }

                    // Font Scale selector
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    }

                    // Margins selector
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                    }

                    HorizontalDivider()
                    Text("إظهار وإخفاء عناصر الفاتورة المطبوعة:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)

                    InvoiceSettingToggle("إظهار نوع التسعير (جملة / مفرد)", invoiceShowPriceTier, isAdmin) { invoiceShowPriceTier = it }
                    InvoiceSettingToggle("إظهار عمود الوحدة (قطعة / كرتون)", invoiceShowItemUnit, isAdmin) { invoiceShowItemUnit = it }
                    InvoiceSettingToggle("إظهار المدفوع والمتبقي (الذمم)", invoiceShowRemaining, isAdmin) { invoiceShowRemaining = it }
                    InvoiceSettingToggle("إظهار ملاحظات الفاتورة", invoiceShowNotes, isAdmin) { invoiceShowNotes = it }
                    InvoiceSettingToggle("إظهار الرقم الضريبي بالترويسة", invoiceShowTaxNumber, isAdmin) { invoiceShowTaxNumber = it }
                    InvoiceSettingToggle("إظهار سطر التوقيع والختم أسفل الورقة", invoiceShowSignatureLine, isAdmin) { invoiceShowSignatureLine = it }
                }
            }

            // Appearance & Security
            Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = InfoBlue)
                        Text("الأمان والمظهر", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("تفعيل قفل التطبيق برمز PIN", fontWeight = FontWeight.SemiBold)
                            Text("الرمز الافتراضي للمدير: 1234 | المحاسب: 2222 | الكاشير: 3333", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = pinEnabled, onCheckedChange = { if (isAdmin) pinEnabled = it }, enabled = isAdmin)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("الوضع الليلي (Dark Mode)", fontWeight = FontWeight.SemiBold)
                        Switch(checked = darkMode, onCheckedChange = { darkMode = it })
                    }
                }
            }

            Button(
                onClick = {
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
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(containerColor = EmeraldDeep)
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("حفظ كافة الإعدادات", fontWeight = FontWeight.Bold)
            }

            // Multi-Admin & Users Management (Admin Only)
            if (isAdmin) {
                val adminCount = state.users.count { it.role == UserRole.ADMIN && it.isActive }
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("إدارة الأدمنية والمستخدمين ($adminCount أدمن)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text(
                                    "أضف أكثر من أدمن بصلاحيات بيع ومخازن وطباعة كاملة؛ يتزامن حسابهم مع بقية الأجهزة ويظهر اسم كل أدمن تلقائياً فوق اسم الزبون في فواتيره.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            FilledTonalButton(onClick = { showUserDialog = true }) {
                                Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("أدمن جديد")
                            }
                        }
                        state.users.forEach { u ->
                            val isCurrent = state.activeUser?.id == u.id
                            HorizontalDivider()
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(u.fullName, fontWeight = FontWeight.SemiBold)
                                        if (isCurrent) {
                                            StatusBadge("نشط هنا", ProfitGreen)
                                        }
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

                // Backup & Restore + Demo Data
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Backup, contentDescription = null, tint = EmeraldPrimary)
                            Text("النسخ الاحتياطي وإدارة البيانات", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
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
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPrimary)
                            ) {
                                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("تصدير نسخة")
                            }
                            OutlinedButton(
                                onClick = { restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("استعادة نسخة")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(
                                onClick = { viewModel.loadDemoData() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("تحميل بيانات تجريبية")
                            }
                            OutlinedButton(
                                onClick = { showResetConfirm = true },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = LossRed)
                            ) {
                                Text("تصفير البيانات")
                            }
                        }
                    }
                }
            }
        }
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
                        "قبل المسح، اضغط «رفع نسخة أساسية» من هذا الجهاز أولاً.\n" +
                            "ثم على الهاتف الثاني أو الثالث: افتح الإعدادات ← اضغط «مسح QR للربط» وامسح هذا الرمز ليتم نسخ إعدادات المزامنة وجسر الطباعة وسحب كل المنتجات والأدمنية فوراً!",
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
private fun UserEditorDialog(
    existing: UserEntity?,
    onDismiss: () -> Unit,
    onSave: (Long, String, String, String?, String) -> Unit
) {
    var fullName by remember { mutableStateOf(existing?.fullName ?: "") }
    var username by remember { mutableStateOf(existing?.username ?: "") }
    var pin by remember { mutableStateOf("") }
    // Default new users to ADMIN so adding extra Admins for 2nd/3rd devices is effortless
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


