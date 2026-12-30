/* =========================================================================
 * Al-Mizan Accounting ERP — Windows 7 Desktop Application UI Controller
 * Mirrors Android v1.6.2+ sections & workflows + Integrated Print/Sync Hub
 * ========================================================================= */
(function () {
  'use strict';

  var E = window.AlMizanEngine;
  var P = window.AlMizanPrint;

  var appState = {
    db: E.createEmptyDatabase(),
    bridge: {
      ip: '127.0.0.1',
      port: 9191,
      computerName: '',
      defaultA4Printer: '',
      defaultTsplPrinter: '',
      authToken: '',
      shopCode: 'almizan_shop',
      autoOpenApp: true,
      printers: [],
      logs: [],
      jobCount: 0
    },
    shops: ['almizan_shop'],
    shopStats: { latestSeq: 0, eventCount: 0, hasSnapshot: false, lastActor: '', lastTimestampMs: 0 },
    view: 'dashboard',
    showSecondaryCurrency: false,
    activeAdminName: localStorage.getItem('almizan_pc_admin') || 'المدير العام',
    // Sub-view UI state
    invoiceFilter: 'ALL',
    invoiceSearch: '',
    inventoryCat: 'ALL',
    inventorySearch: '',
    financeTab: 0,       // 0 = المصاريف والالتزامات, 1 = الصندوق والقبض, 2 = المحاسبة المتقدمة
    expenseFilter: 0,    // 0 = الكل, 1 = مدفوع, 2 = التزام مستحق, 3 = تسديد
    advancedSubTab: 0,   // 0 = شجرة الحسابات, 1 = القيود اليومية
    contactsTab: 'CUSTOMER',
    contactsSearch: '',
    installmentsTab: 'PENDING',
    reportsTab: 'INCOME',
    reportsPeriod: 'ALL',
    settingsFilter: 'ALL',
    dashboardChartTab: 0,
    posState: null,
    syncOnline: true,
    syncBusy: false,
    modalOpen: false
  };

  function esc(s) {
    return String(s == null ? '' : s)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function toast(msg, isErr) {
    var box = document.getElementById('toastBox');
    if (!box) return;
    var el = document.createElement('div');
    el.className = 'toast' + (isErr ? ' err' : '');
    el.textContent = msg;
    box.appendChild(el);
    setTimeout(function () { if (el.parentNode) el.parentNode.removeChild(el); }, 3600);
  }

  function apiReq(method, url, body, cb) {
    var xhr = new XMLHttpRequest();
    xhr.open(method, url, true);
    if (body !== null && body !== undefined) {
      xhr.setRequestHeader('Content-Type', 'application/json; charset=utf-8');
    }
    if (appState.bridge.authToken) {
      xhr.setRequestHeader('X-Bridge-Token', appState.bridge.authToken);
    }
    xhr.onreadystatechange = function () {
      if (xhr.readyState === 4) {
        var parsed = null;
        try { parsed = JSON.parse(xhr.responseText); }
        catch (e) { parsed = { ok: false, message: xhr.responseText || ('HTTP ' + xhr.status) }; }
        cb(parsed, xhr.status);
      }
    };
    xhr.onerror = function () { cb({ ok: false, message: 'تعذر الاتصال بخادم الجسر المحلي' }, 0); };
    xhr.send(body !== null && body !== undefined ? JSON.stringify(body) : null);
  }

  function displayMoney(baseAmount) {
    var s = appState.db.settings;
    if (appState.showSecondaryCurrency) {
      var conv = E.fromBaseCurrency(baseAmount, s.secondaryCurrency, s.baseCurrency, s.exchangeRate);
      return E.formatMoney(conv, s.secondaryCurrency);
    }
    return E.formatMoney(baseAmount, s.baseCurrency);
  }

  function getActiveActor() {
    return appState.activeAdminName || (appState.db.users[0] && appState.db.users[0].fullName) || 'المدير العام';
  }

  function setSyncPill(ok, text) {
    appState.syncOnline = ok;
    var dot = document.getElementById('syncDot');
    var lbl = document.getElementById('syncPillText');
    if (dot) dot.className = 'dot ' + (ok ? 'ok' : 'err');
    if (lbl) lbl.textContent = text;
  }

  // =========================================================================
  // LIVE DATA CENTER SYNC (Windows PC SyncHub <-> All Android Phones)
  // =========================================================================
  function refreshBridgeAndShops(cb) {
    apiReq('GET', '/api/status', null, function (st) {
      if (st && st.ok) {
        appState.bridge = Object.assign(appState.bridge, st);
        setSyncPill(true, 'مركز البيانات متصل ✓ (#' + (appState.db.lastSeq || st.syncLatestSeq || 0) + ')');
      } else {
        setSyncPill(false, 'انقطع الاتصال بالجسر');
      }
      apiReq('GET', '/api/sync/shops', null, function (sh) {
        if (sh && sh.ok) {
          if (sh.activeShopCode) appState.bridge.shopCode = sh.activeShopCode;
          var list = Array.isArray(sh.shops) ? sh.shops.slice() : [];
          if (list.indexOf(appState.bridge.shopCode) === -1) list.unshift(appState.bridge.shopCode);
          appState.shops = list;
          if (sh.stats) appState.shopStats = sh.stats;
        }
        if (cb) cb();
      });
    });
  }

  function syncFromHub(forceFull, cb) {
    if (appState.syncBusy) { if (cb) cb(); return; }
    appState.syncBusy = true;
    var shopCode = appState.bridge.shopCode || 'almizan_shop';
    var reqBody = {
      shopCode: shopCode,
      sinceSeq: forceFull ? 0 : (appState.db.lastSeq || 0),
      knownSnapshotId: forceFull ? '' : (appState.db.snapshotId || '')
    };
    apiReq('POST', '/api/sync/state', reqBody, function (res) {
      appState.syncBusy = false;
      if (!res || !res.ok) {
        setSyncPill(false, 'تعذر قراءة مركز البيانات');
        if (cb) cb(false);
        return;
      }
      var changed = false;
      var snap = res.snapshot;
      if (forceFull || (snap && snap.exists && snap.snapshotId && snap.snapshotId !== appState.db.snapshotId && snap.backupBase64)) {
        if (snap && snap.exists && snap.backupBase64) {
          try {
            var backupObj = JSON.parse(E.base64ToUtf8(snap.backupBase64));
            appState.db = E.hydrateFromBackup(backupObj);
            appState.db.snapshotId = snap.snapshotId;
            appState.db.lastSeq = Number(snap.snapshotSeq) || 0;
            changed = true;
          } catch (err) {
            console.error('Snapshot parse failed:', err);
          }
        } else if (forceFull) {
          appState.db = E.createEmptyDatabase();
          changed = true;
        }
      }

      var evs = Array.isArray(res.events) ? res.events : [];
      for (var i = 0; i < evs.length; i++) {
        var ev = evs[i];
        if (E.applySyncEvent(appState.db, {
          seq: ev.seq,
          eventId: ev.eventId,
          deviceId: ev.deviceId,
          actor: ev.actor,
          timestampMillis: ev.ts,
          opType: ev.opType,
          payloadBase64: ev.payloadBase64
        })) {
          changed = true;
        }
      }
      if (Number(res.latestSeq) > appState.db.lastSeq && evs.length === 0) {
        appState.db.lastSeq = Number(res.latestSeq);
      }

      appState.db.settings.syncShopCode = shopCode;
      appState.db.settings.bridgeHost = appState.bridge.ip || '';
      appState.db.settings.bridgePort = appState.bridge.port || 9191;

      setSyncPill(true, 'متزامن تلقائياً ✓ (' + appState.db.products.length + ' صنف • #' + appState.db.lastSeq + ')');
      updateChromeBadges();
      if (changed && !appState.modalOpen && !isTypingInField()) {
        renderCurrentView();
      }
      if (cb) cb(true);
    });
  }

  function isTypingInField() {
    var ae = document.activeElement;
    if (!ae) return false;
    var tag = (ae.tagName || '').toUpperCase();
    return tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT';
  }

  function commitSyncOp(opType, payload, onDone) {
    var actor = getActiveActor();
    var evId = E.generateEventId();
    var now = Date.now();
    var payloadJson = JSON.stringify(payload);
    var payloadB64 = E.utf8ToBase64(payloadJson);

    apiReq('POST', '/api/sync/push', {
      shopCode: appState.bridge.shopCode || 'almizan_shop',
      eventId: evId,
      deviceId: 'WIN-PC',
      actor: actor,
      ts: now,
      opType: opType,
      payloadBase64: payloadB64
    }, function (res) {
      if (!res || !res.ok) {
        toast((res && res.message) || 'فشل حفظ الحركة في مركز البيانات', true);
        return;
      }
      E.applySyncEvent(appState.db, {
        seq: res.seq || (appState.db.lastSeq + 1),
        eventId: evId,
        deviceId: 'WIN-PC',
        actor: actor,
        timestampMillis: now,
        opType: opType,
        payload: payload
      });
      updateChromeBadges();
      setSyncPill(true, 'تم الحفظ والمزامنة ✓ (#' + appState.db.lastSeq + ')');
      if (onDone) onDone(res);
    });
  }

  function publishPcSnapshot(silent) {
    var payload = E.exportBackupPayload(appState.db);
    var snapId = 'SNAP-WINPC-' + Date.now();
    var actor = getActiveActor();
    apiReq('POST', '/api/sync/snapshot', {
      shopCode: appState.bridge.shopCode || 'almizan_shop',
      snapshotId: snapId,
      actor: actor,
      ts: Date.now(),
      backupBase64: E.utf8ToBase64(JSON.stringify(payload))
    }, function (res) {
      if (res && res.ok) {
        appState.db.snapshotId = snapId;
        if (!silent) toast('تم تحديث النسخة الأساسية للهواتف بنجاح ✓ (تسلسل #' + (res.snapshotSeq || 0) + ')');
        refreshBridgeAndShops(function () { if (appState.view === 'bridge') renderCurrentView(); });
      } else if (!silent) {
        toast('تعذر رفع النسخة الأساسية: ' + ((res && res.message) || ''), true);
      }
    });
  }

  // =========================================================================
  // MODAL & CHROME HELPERS
  // =========================================================================
  function openModal(title, bodyHtml, footHtml, wide) {
    appState.modalOpen = true;
    var card = document.getElementById('modalCard');
    card.className = 'modal-card' + (wide ? ' wide' : '');
    document.getElementById('modalTitle').textContent = title;
    document.getElementById('modalBody').innerHTML = bodyHtml;
    document.getElementById('modalFoot').innerHTML = footHtml || '';
    document.getElementById('modalBackdrop').style.display = 'flex';
  }

  function closeModal() {
    appState.modalOpen = false;
    document.getElementById('modalBackdrop').style.display = 'none';
    document.getElementById('modalBody').innerHTML = '';
    document.getElementById('modalFoot').innerHTML = '';
  }

  function updateChromeBadges() {
    var s = appState.db.settings;
    var dash = E.computeDashboardSummary(appState.db);
    document.getElementById('sidebarCompanyName').textContent = s.companyName || 'نظام الميزان للمحاسبة';
    document.getElementById('sidebarShopBadge').textContent = 'متجر: ' + (appState.bridge.shopCode || 'almizan_shop') + ' • Win7 32-bit';

    // Admin selector
    var sel = document.getElementById('activeAdminSelect');
    var activeUsers = appState.db.users.filter(function (u) { return u.isActive !== false; });
    if (!activeUsers.length) activeUsers = E.defaultUsers();
    var optsHtml = '';
    var found = false;
    activeUsers.forEach(function (u) {
      if (u.fullName === appState.activeAdminName) found = true;
      optsHtml += '<option value="' + esc(u.fullName) + '">' + esc(u.fullName) + ' (' + esc(E.UserRole.labelAr(u.role)) + ')</option>';
    });
    if (!found && activeUsers.length) appState.activeAdminName = activeUsers[0].fullName;
    if (sel.innerHTML !== optsHtml) sel.innerHTML = optsHtml;
    sel.value = appState.activeAdminName;

    var invCnt = document.getElementById('navInvoicesCount');
    if (invCnt) invCnt.textContent = String(appState.db.invoices.length);
    var lowEl = document.getElementById('navLowStockBadge');
    if (lowEl) {
      lowEl.style.display = dash.lowStockCount > 0 ? 'inline-block' : 'none';
      lowEl.textContent = String(dash.lowStockCount);
    }
    var ovEl = document.getElementById('navOverdueBadge');
    if (ovEl) {
      ovEl.style.display = dash.overdueInstallmentsCount > 0 ? 'inline-block' : 'none';
      ovEl.textContent = String(dash.overdueInstallmentsCount);
    }

    var curBtn = document.getElementById('topBtnCurrency');
    if (curBtn) curBtn.textContent = appState.showSecondaryCurrency ? ('العملة: ' + s.secondaryCurrency) : ('العملة: ' + s.baseCurrency);

    if (s.darkMode) document.body.classList.add('dark');
    else document.body.classList.remove('dark');
  }

  function navigate(view) {
    appState.view = view;
    appState.posState = null;
    var btns = document.querySelectorAll('#mainNav button[data-view]');
    for (var i = 0; i < btns.length; i++) {
      btns[i].classList.toggle('active', btns[i].getAttribute('data-view') === view);
    }
    var titles = {
      dashboard: ['لوحة التحكم الرئيسية', 'نظرة شاملة حية على السيولة والمبيعات وصافي الربح'],
      invoices: ['الفواتير ونقطة البيع (POS)', 'إنشاء فواتير البيع والشراء، تعديل الملاحظات، والطباعة المباشرة A4'],
      inventory: ['المخزون والمنتجات والباركود', 'إدارة الأصناف والتصنيفات والوحدات الثلاثية وطباعة ملصقات الباركود'],
      finance: ['المالية والمصاريف والصندوق', 'المصاريف والالتزامات المخصومة من الأرباح، الصناديق، والمحاسبة المتقدمة'],
      management: ['مركز الإدارة والتقارير والنظام', 'العملاء والمستوردين، الأقساط، التقارير، مركز الطباعة والمزامنة، والإعدادات'],
      contacts: ['العملاء والمستوردين والموردين', 'إدارة الجهات، الأرصدة، واتساب المباشر، وكشوفات الحساب'],
      installments: ['الأقساط والديون المستحقة', 'متابعة وتحصيل وتسديد الأقساط المجدولة'],
      reports: ['التقارير والقوائم المالية', 'قائمة الدخل، الميزانية العمومية، وميزان المراجعة بتوازن كامل'],
      bridge: ['مركز الطباعة والمزامنة التلقائية (Win7)', 'ربط هواتف الأندرويد عبر QR، إدارة الطابعات A4 و TSPL، وسجل الحركات'],
      settings: ['الإعدادات الشاملة وتخصيص الفاتورة والتصنيفات', 'كافة الإعدادات في صفحة واحدة مرتبة مع المزامنة التلقائية للهواتف']
    };
    var t = titles[view] || ['نظام الميزان', ''];
    document.getElementById('pageTitle').textContent = t[0];
    document.getElementById('pageSubtitle').textContent = t[1];
    renderCurrentView();
  }

  function renderCurrentView() {
    var host = document.getElementById('viewContainer');
    if (!host) return;
    if (appState.posState) { renderPosInvoiceView(host); return; }
    switch (appState.view) {
      case 'dashboard': renderDashboard(host); break;
      case 'invoices': renderInvoices(host); break;
      case 'inventory': renderInventory(host); break;
      case 'finance': renderFinance(host); break;
      case 'management': renderManagementHub(host); break;
      case 'contacts': renderContacts(host); break;
      case 'installments': renderInstallments(host); break;
      case 'reports': renderReports(host); break;
      case 'bridge': renderBridgeCenter(host); break;
      case 'settings': renderSettings(host); break;
      default: renderDashboard(host); break;
    }
  }

  // =========================================================================
  // VIEW 1: DASHBOARD (Exact mirror of Android DashboardScreen)
  // =========================================================================
  function renderDashboard(host) {
    var db = appState.db;
    var s = db.settings;
    var dash = E.computeDashboardSummary(db);
    var altAmount = appState.showSecondaryCurrency
      ? E.formatMoney(dash.cashAndBankBalance, s.baseCurrency)
      : E.formatMoney(E.fromBaseCurrency(dash.cashAndBankBalance, s.secondaryCurrency, s.baseCurrency, s.exchangeRate), s.secondaryCurrency);
    var importersCount = db.contacts.filter(function (c) { return c.type === 'IMPORTER'; }).length;

    var html = '';
    // 1. Hero Liquidity Card
    html += '<div class="hero-card"><div class="hero-row">' +
      '<div>' +
        '<div class="hero-lbl">إجمالي السيولة المتاحة (الصناديق والبنك) • 1 ' + esc(s.secondaryCurrency) + ' = ' + E.formatNumber(s.exchangeRate) + ' ' + esc(s.baseCurrency) + '</div>' +
        '<div class="hero-val">' + esc(displayMoney(dash.cashAndBankBalance)) + '</div>' +
        '<div class="hero-alt">المعادل بالعملة الأخرى: ' + esc(altAmount) + '</div>' +
      '</div>' +
      '<div style="display:flex;flex-wrap:wrap;gap:8px">' +
        '<button class="btn btn-gold" onclick="AlMizanApp.openPos(\'SALE\')">🛒 فاتورة بيع جديدة</button>' +
        '<button class="btn btn-outline" style="background:rgba(255,255,255,0.14);color:#fff;border-color:rgba(255,255,255,0.28)" onclick="AlMizanApp.openFinanceTab(0)">🧾 المصاريف والالتزامات</button>' +
        '<button class="btn btn-outline" style="background:rgba(255,255,255,0.14);color:#fff;border-color:rgba(255,255,255,0.28)" onclick="AlMizanApp.go(\'bridge\')">📱 ربط الهواتف بـ QR</button>' +
      '</div>' +
    '</div></div>';

    // 2. Quick Operations Dock
    html += '<div class="quick-dock">' +
      '<button class="btn btn-sm btn-danger" onclick="AlMizanApp.openExpenseModal()">+ تسجيل مصروف / التزام</button>' +
      '<button class="btn btn-sm btn-info" onclick="AlMizanApp.openPos(\'PURCHASE\')">📥 فاتورة شراء</button>' +
      '<button class="btn btn-sm btn-emerald" onclick="AlMizanApp.openVoucherModal(\'RECEIPT\')">💵 قبض من عميل</button>' +
      '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.openProductModal(null)">📦 + منتج جديد</button>' +
      '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.openContactsTab(\'IMPORTER\')">🚢 المستوردين (' + importersCount + ')</button>' +
      '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.openContactsTab(\'CUSTOMER\')">👥 العملاء</button>' +
      '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.go(\'reports\')">📈 التقارير المالية</button>' +
      '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.go(\'settings\')">⚙ الإعدادات الكاملة</button>' +
    '</div>';

    // 3. Today's Pulse Strip
    html += '<div class="strip">' +
      '<div class="strip-cell"><div class="strip-lbl">مبيعات اليوم</div><div class="strip-val c-profit">' + esc(displayMoney(dash.todaySales)) + '</div></div>' +
      '<div class="strip-cell"><div class="strip-lbl">مقبوضات اليوم</div><div class="strip-val c-emerald">' + esc(displayMoney(dash.todayReceipts)) + '</div></div>' +
      '<div class="strip-cell"><div class="strip-lbl">فواتير اليوم</div><div class="strip-val c-info">' + dash.todayInvoicesCount + ' فاتورة</div></div>' +
    '</div>';

    // 4. Alerts
    if (dash.overdueInstallmentsCount > 0) {
      html += '<div class="alert-box alert-loss"><div><b>⏰ تنبيه أقساط متأخرة (' + dash.overdueInstallmentsCount + ')</b> — الإجمالي: ' + esc(displayMoney(dash.overdueAmount)) + '</div><button class="btn btn-sm btn-danger" onclick="AlMizanApp.go(\'installments\')">متابعة الأقساط</button></div>';
    }
    if (dash.lowStockCount > 0) {
      html += '<div class="alert-box alert-gold"><div><b>⚠ تنبيه انخفاض المخزون (' + dash.lowStockCount + ' أصناف)</b> — وصلت للحد الأدنى</div><button class="btn btn-sm btn-gold" onclick="AlMizanApp.go(\'inventory\')">مراجعة المخزون</button></div>';
    }

    // 5. Financial KPIs 2x3 Grid
    html += '<div class="grid-3" style="margin-bottom:14px">' +
      '<div class="kpi-card" onclick="AlMizanApp.go(\'reports\')"><div class="kpi-lbl">صافي الربح الحقيقي</div><div class="kpi-val ' + (dash.netProfit >= 0 ? 'c-profit' : 'c-loss') + '">' + esc(displayMoney(dash.netProfit)) + '</div><div class="kpi-sub">هامش الربح: ' + E.formatNumber(dash.profitMarginPercent) + '%</div></div>' +
      '<div class="kpi-card" onclick="AlMizanApp.go(\'invoices\')"><div class="kpi-lbl">إجمالي المبيعات</div><div class="kpi-val c-emerald">' + esc(displayMoney(dash.totalSales)) + '</div><div class="kpi-sub">' + dash.totalSalesCount + ' فاتورة بيع</div></div>' +
      '<div class="kpi-card" onclick="AlMizanApp.openFinanceTab(0)"><div class="kpi-lbl">المصاريف والالتزامات</div><div class="kpi-val c-loss">' + esc(displayMoney(dash.totalExpenses)) + '</div><div class="kpi-sub">تُخصم تلقائياً من الأرباح • اضغط للإدارة</div></div>' +
      '<div class="kpi-card" onclick="AlMizanApp.openContactsTab(\'CUSTOMER\')"><div class="kpi-lbl">ذمم العملاء (لنا)</div><div class="kpi-val c-info">' + esc(displayMoney(dash.receivablesBalance)) + '</div><div class="kpi-sub">مستحق التحصيل</div></div>' +
      '<div class="kpi-card" onclick="AlMizanApp.openContactsTab(\'IMPORTER\')"><div class="kpi-lbl">ذمم المستوردين / الموردين</div><div class="kpi-val c-loss">' + esc(displayMoney(dash.payablesBalance)) + '</div><div class="kpi-sub">' + importersCount + ' مستورد مسجل</div></div>' +
      '<div class="kpi-card" onclick="AlMizanApp.go(\'inventory\')"><div class="kpi-lbl">قيمة المخزون (التكلفة)</div><div class="kpi-val c-gold">' + esc(displayMoney(dash.inventoryValue)) + '</div><div class="kpi-sub">' + db.products.length + ' صنف بالمخزن • الميزان ' + (dash.trialBalanceOk ? 'متوازن ✓' : 'راجع') + '</div></div>' +
    '</div>';

    // 6. Charts & Recent Invoices
    html += '<div class="grid-2">';
    html += '<div class="card"><div class="card-head"><h3 class="card-title">📊 التحليل البياني المالي</h3><div style="display:flex;gap:6px">' +
      '<button class="pill ' + (appState.dashboardChartTab === 0 ? 'active' : '') + '" onclick="AlMizanApp.setDashChart(0)">6 أشهر</button>' +
      '<button class="pill ' + (appState.dashboardChartTab === 1 ? 'active' : '') + '" onclick="AlMizanApp.setDashChart(1)">توزيع المصاريف</button>' +
    '</div></div>';
    if (appState.dashboardChartTab === 0) {
      var maxV = 1;
      dash.monthlySeries.forEach(function (pt) { maxV = Math.max(maxV, pt.revenue, pt.expenses); });
      html += '<div class="bar-chart">';
      dash.monthlySeries.forEach(function (pt) {
        var rH = Math.round((pt.revenue / maxV) * 140);
        var eH = Math.round((pt.expenses / maxV) * 140);
        html += '<div class="bar-col"><div class="bar-pair">' +
          '<div class="bar-rev" style="height:' + Math.max(3, rH) + 'px" title="إيرادات: ' + esc(displayMoney(pt.revenue)) + '"></div>' +
          '<div class="bar-exp" style="height:' + Math.max(3, eH) + 'px" title="تكاليف ومصاريف: ' + esc(displayMoney(pt.expenses)) + '"></div>' +
        '</div><div class="bar-lbl">' + esc(pt.label) + '</div></div>';
      });
      html += '</div><div style="display:flex;gap:16px;justify-content:center;font-size:12px;margin-top:6px"><span class="c-emerald">■ الإيرادات</span><span class="c-loss">■ التكاليف والمصاريف</span></div>';
    } else {
      if (!dash.expenseBreakdown.length) {
        html += '<div class="empty-state">لا توجد مصاريف مسجلة بعد.</div>';
      } else {
        var totE = dash.expenseBreakdown.reduce(function (a, b) { return a + b.amount; }, 0) || 1;
        dash.expenseBreakdown.forEach(function (sl) {
          var pct = Math.round((sl.amount / totE) * 100);
          html += '<div style="margin-bottom:10px"><div style="display:flex;justify-content:space-between;font-size:13px;font-weight:700"><span>' + esc(sl.name) + '</span><span>' + esc(displayMoney(sl.amount)) + ' (' + pct + '%)</span></div>' +
            '<div style="height:8px;background:var(--border);border-radius:6px;overflow:hidden;margin-top:4px"><div style="width:' + pct + '%;height:100%;background:var(--loss)"></div></div></div>';
        });
      }
    }
    html += '</div>';

    // Recent Invoices
    var recent = db.invoices.slice().sort(function (a, b) { return (b.dateMillis || 0) - (a.dateMillis || 0); }).slice(0, 6);
    html += '<div class="card"><div class="card-head"><h3 class="card-title">🧾 آخر الفواتير المسجلة</h3><button class="btn btn-sm btn-soft" onclick="AlMizanApp.go(\'invoices\')">عرض الكل (' + db.invoices.length + ')</button></div>';
    if (!recent.length) {
      html += '<div class="empty-state"><div class="e-ico">🧾</div><h4>لا توجد فواتير بعد</h4><div>ابدأ بإنشاء فاتورة بيع أو شراء، وستتزامن تلقائياً مع جميع الهواتف.</div></div>';
    } else {
      html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الرقم</th><th>الجهة</th><th>البائع</th><th>الإجمالي</th><th>الحالة</th></tr></thead><tbody>';
      recent.forEach(function (inv) {
        html += '<tr style="cursor:pointer" onclick="AlMizanApp.openInvoiceDetail(' + inv.id + ')">' +
          '<td><b>' + esc(inv.invoiceNumber) + '</b><div class="c-muted" style="font-size:11px">' + E.formatDate(inv.dateMillis) + '</div></td>' +
          '<td>' + esc(inv.contactName) + '</td>' +
          '<td class="c-emerald" style="font-weight:700">' + esc(inv.createdBy || 'المدير') + '</td>' +
          '<td><b>' + esc(E.formatMoney(inv.totalAmount, inv.currency)) + '</b></td>' +
          '<td>' + invoiceStatusBadge(inv.status) + '</td>' +
        '</tr>';
      });
      html += '</tbody></table></div>';
    }
    html += '</div></div>';

    host.innerHTML = html;
  }

  function invoiceStatusBadge(st) {
    if (st === 'PAID') return '<span class="badge b-profit">مدفوعة</span>';
    if (st === 'PARTIAL') return '<span class="badge b-gold">جزئية</span>';
    if (st === 'VOID') return '<span class="badge b-muted">ملغاة</span>';
    return '<span class="badge b-loss">آجل</span>';
  }

  // =========================================================================
  // VIEW 2: INVOICES & POS (Create Sale/Purchase, Detail, Edit Note, Print A4)
  // =========================================================================
  function renderInvoices(host) {
    var db = appState.db;
    var activeSales = db.invoices.filter(function (i) { return i.type === 'SALE' && i.status !== 'VOID'; });
    var activePurch = db.invoices.filter(function (i) { return i.type === 'PURCHASE' && i.status !== 'VOID'; });
    var sumSales = activeSales.reduce(function (a, x) { return a + (x.totalBaseAmount || 0); }, 0);
    var sumPurch = activePurch.reduce(function (a, x) { return a + (x.totalBaseAmount || 0); }, 0);
    var sumRem = activeSales.reduce(function (a, x) { return a + (x.remainingBaseAmount || 0); }, 0);

    var q = appState.invoiceSearch.trim().toLowerCase();
    var list = db.invoices.filter(function (inv) {
      if (appState.invoiceFilter === 'SALE' && inv.type !== 'SALE') return false;
      if (appState.invoiceFilter === 'PURCHASE' && inv.type !== 'PURCHASE') return false;
      if (appState.invoiceFilter === 'UNPAID' && (inv.status === 'PAID' || inv.status === 'VOID')) return false;
      if (appState.invoiceFilter === 'VOID' && inv.status !== 'VOID') return false;
      if (q) {
        var hay = (inv.invoiceNumber + ' ' + inv.contactName + ' ' + (inv.createdBy || '') + ' ' + (inv.notes || '')).toLowerCase();
        if (hay.indexOf(q) === -1) return false;
      }
      return true;
    }).sort(function (a, b) { return (b.dateMillis || 0) - (a.dateMillis || 0); });

    var html = '<div class="strip">' +
      '<div class="strip-cell"><div class="strip-lbl">إجمالي المبيعات</div><div class="strip-val c-profit">' + esc(displayMoney(sumSales)) + '</div></div>' +
      '<div class="strip-cell"><div class="strip-lbl">إجمالي المشتريات</div><div class="strip-val c-info">' + esc(displayMoney(sumPurch)) + '</div></div>' +
      '<div class="strip-cell"><div class="strip-lbl">المتبقي بذمة العملاء</div><div class="strip-val c-loss">' + esc(displayMoney(sumRem)) + '</div></div>' +
    '</div>';

    html += '<div class="card"><div class="card-head">' +
      '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
        '<button class="btn btn-primary" onclick="AlMizanApp.openPos(\'SALE\')">+ فاتورة بيع جديدة</button>' +
        '<button class="btn btn-info" onclick="AlMizanApp.openPos(\'PURCHASE\')">+ فاتورة شراء جديدة</button>' +
      '</div>' +
      '<div style="min-width:260px;flex:0 1 340px"><input id="invSearchInput" value="' + esc(appState.invoiceSearch) + '" placeholder="🔍 بحث برقم الفاتورة، العميل، البائع، الملاحظة..." oninput="AlMizanApp.setInvSearch(this.value)"></div>' +
    '</div>';

    html += '<div class="pills">';
    [['ALL', 'الكل (' + db.invoices.length + ')'], ['SALE', 'مبيعات'], ['PURCHASE', 'مشتريات'], ['UNPAID', 'غير مدفوعة / آجلة'], ['VOID', 'ملغاة']].forEach(function (p) {
      html += '<button class="pill ' + (appState.invoiceFilter === p[0] ? 'active' : '') + '" onclick="AlMizanApp.setInvFilter(\'' + p[0] + '\')">' + p[1] + '</button>';
    });
    html += '</div>';

    if (!list.length) {
      html += '<div class="empty-state"><div class="e-ico">🧾</div><h4>لا توجد فواتير مطابقة</h4><div>اضغط «+ فاتورة بيع جديدة» لإنشاء فاتورة فورية مع طباعة A4 ومزامنة لحظية.</div></div>';
    } else {
      html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>رقم الفاتورة</th><th>النوع</th><th>البائع / الأدمن</th><th>العميل / المورد</th><th>التاريخ</th><th>الإجمالي</th><th>المتبقي</th><th>الحالة</th><th>إجراء</th></tr></thead><tbody>';
      list.forEach(function (inv) {
        html += '<tr>' +
          '<td><b>' + esc(inv.invoiceNumber) + '</b></td>' +
          '<td><span class="badge ' + (inv.type === 'SALE' ? 'b-profit' : 'b-info') + '">' + (inv.type === 'SALE' ? 'مبيعات' : 'مشتريات') + '</span></td>' +
          '<td class="c-emerald" style="font-weight:700">' + esc(inv.createdBy || 'المدير') + '</td>' +
          '<td><b>' + esc(inv.contactName) + '</b>' + (inv.notes ? '<div class="c-muted" style="font-size:11px">📝 ' + esc(inv.notes.slice(0, 40)) + '</div>' : '') + '</td>' +
          '<td>' + E.formatDate(inv.dateMillis) + '</td>' +
          '<td><b>' + esc(E.formatMoney(inv.totalAmount, inv.currency)) + '</b></td>' +
          '<td class="' + (inv.remainingAmount > 0.01 ? 'c-loss' : 'c-profit') + '"><b>' + esc(E.formatMoney(inv.remainingAmount, inv.currency)) + '</b></td>' +
          '<td>' + invoiceStatusBadge(inv.status) + '</td>' +
          '<td><button class="btn btn-sm btn-soft" onclick="AlMizanApp.openInvoiceDetail(' + inv.id + ')">عرض / طباعة</button></td>' +
        '</tr>';
      });
      html += '</tbody></table></div>';
    }
    html += '</div>';
    host.innerHTML = html;
  }

  function openPos(type) {
    var s = appState.db.settings;
    appState.posState = {
      type: type || 'SALE',
      contactId: null,
      priceTier: 'RETAIL',
      currency: s.baseCurrency || 'IQD',
      exchangeRate: s.exchangeRate || 1500,
      paymentAccountCode: E.SystemAccountCode.CASH_IQD,
      paymentMode: 'CASH',
      paidAmount: 0,
      discountAmount: 0,
      taxRatePercent: s.defaultTaxRate || 0,
      enableInstallments: false,
      installmentCount: 3,
      installmentIntervalDays: 30,
      notes: s.invoiceDefaultNote || '',
      searchQuery: '',
      items: []
    };
    renderCurrentView();
    setTimeout(function () {
      var inp = document.getElementById('posSearchBox');
      if (inp) inp.focus();
    }, 60);
  }

  function posResolvePrice(prod, ps) {
    var s = appState.db.settings;
    var baseP = ps.type === 'PURCHASE'
      ? (prod.purchasePrice || 0)
      : (ps.priceTier === 'WHOLESALE' && prod.wholesalePrice > 0 ? prod.wholesalePrice : prod.salePrice);
    return E.fromBaseCurrency(baseP, ps.currency, s.baseCurrency, ps.exchangeRate);
  }

  function posAddProduct(prod, deltaBaseQty) {
    var ps = appState.posState;
    if (!ps || !prod) return;
    var idx = -1;
    for (var i = 0; i < ps.items.length; i++) {
      if (ps.items[i].productId === prod.id) { idx = i; break; }
    }
    if (idx >= 0) {
      var nextQty = E.round2(ps.items[idx].quantity + deltaBaseQty);
      if (nextQty <= 0) ps.items.splice(idx, 1);
      else {
        ps.items[idx].quantity = nextQty;
        ps.items[idx].quantityDisplay = E.UnitPackHelper.hasPackaging(prod) ? E.UnitPackHelper.formatMixedQuantityAr(nextQty, prod) : '';
      }
    } else if (deltaBaseQty > 0) {
      ps.items.push({
        productId: prod.id,
        productSku: prod.sku || '',
        productName: prod.name,
        unit: prod.unit || 'قطعة',
        quantity: E.round2(deltaBaseQty),
        unitPrice: posResolvePrice(prod, ps),
        costPriceBase: prod.purchasePrice || 0,
        quantityDisplay: E.UnitPackHelper.hasPackaging(prod) ? E.UnitPackHelper.formatMixedQuantityAr(deltaBaseQty, prod) : ''
      });
    }
    renderCurrentView();
  }

  function renderPosInvoiceView(host) {
    var db = appState.db;
    var s = db.settings;
    var ps = appState.posState;
    var isSale = ps.type === 'SALE';
    var contacts = db.contacts.filter(function (c) {
      return isSale ? c.type === 'CUSTOMER' : E.ContactType.isVendor(c.type);
    });
    var cashAccounts = db.accounts.filter(function (a) {
      return a.code === '1101' || a.code === '1102' || a.code === '1103';
    });

    var preview = E.calculateInvoice(
      ps.items,
      ps.discountAmount,
      ps.taxRatePercent,
      ps.paymentMode === 'CASH' ? 1e15 : (ps.paymentMode === 'CREDIT' ? 0 : ps.paidAmount),
      ps.currency,
      s.baseCurrency,
      ps.exchangeRate
    );

    var q = ps.searchQuery.trim().toLowerCase();
    var matchedProds = db.products.filter(function (p) {
      if (p.isActive === false) return false;
      if (!q) return true;
      return (p.name + ' ' + p.sku + ' ' + p.category + ' ' + (p.importerName || '')).toLowerCase().indexOf(q) !== -1;
    }).slice(0, 12);

    var html = '<div class="card"><div class="card-head">' +
      '<div><h3 class="card-title">' + (isSale ? '🛒 إنشاء فاتورة مبيعات جديدة' : '📥 إنشاء فاتورة مشتريات جديدة') + '</h3>' +
      '<div class="card-sub">البائع / الأدمن التلقائي: <b class="c-emerald">' + esc(getActiveActor()) + '</b> • يدعم قارئ الباركود USB والبحث الفوري والوحدات المختلطة</div></div>' +
      '<button class="btn btn-outline" onclick="AlMizanApp.closePos()">✕ عودة للفواتير</button>' +
    '</div>';

    // Top Meta Row: Contact + Quick Add + Tier + Currency
    html += '<div class="form-row">' +
      '<div class="field" style="flex:2 1 260px"><label>' + (isSale ? 'العميل (اتركه نقدي أو اختر عميلاً)' : 'المستورد / المورد') + '</label>' +
      '<div style="display:flex;gap:6px"><select onchange="AlMizanApp.posSet(\'contactId\', this.value ? Number(this.value) : null)">' +
        '<option value="">' + (isSale ? 'عميل نقدي مباشر' : 'مورد نقدي مباشر') + '</option>';
    contacts.forEach(function (c) {
      html += '<option value="' + c.id + '"' + (ps.contactId === c.id ? ' selected' : '') + '>' + esc(c.name) + ' (' + esc(E.ContactType.labelAr(c.type)) + ' • رصيد: ' + esc(E.formatMoney(c.balanceBase, s.baseCurrency)) + ')</option>';
    });
    html += '</select><button class="btn btn-sm btn-emerald" style="white-space:nowrap" onclick="AlMizanApp.openQuickContactForPos()">+ ' + (isSale ? 'عميل جديد' : 'مورد/مستورد') + '</button></div></div>';

    if (isSale) {
      html += '<div class="field"><label>نظام التسعير</label><select onchange="AlMizanApp.posChangeTier(this.value)">' +
        '<option value="RETAIL"' + (ps.priceTier === 'RETAIL' ? ' selected' : '') + '>بيع بالمفرد</option>' +
        '<option value="WHOLESALE"' + (ps.priceTier === 'WHOLESALE' ? ' selected' : '') + '>بيع بالجملة</option>' +
      '</select></div>';
    }
    html += '<div class="field"><label>العملة</label><select onchange="AlMizanApp.posChangeCurrency(this.value)">' +
      '<option value="' + esc(s.baseCurrency) + '"' + (ps.currency === s.baseCurrency ? ' selected' : '') + '>' + esc(s.baseCurrency) + '</option>' +
      '<option value="' + esc(s.secondaryCurrency) + '"' + (ps.currency === s.secondaryCurrency ? ' selected' : '') + '>' + esc(s.secondaryCurrency) + '</option>' +
    '</select></div>';
    html += '<div class="field"><label>سعر الصرف</label><input type="number" step="any" value="' + ps.exchangeRate + '" onchange="AlMizanApp.posSet(\'exchangeRate\', Number(this.value)||1500)"></div>';
    html += '</div></div>';

    // Product Search + Draft Items Grid
    html += '<div class="grid-2">';
    // Left/First col: Live Search & Barcode Scan
    html += '<div class="card"><div class="card-head"><h3 class="card-title">🔍 البحث الفوري ومسح الباركود</h3><button class="btn btn-sm btn-outline" onclick="AlMizanApp.openPosCustomLine()">+ صنف حر</button></div>' +
      '<input id="posSearchBox" value="' + esc(ps.searchQuery) + '" placeholder="اكتب اسم المنتج أو امسح الباركود واضغط Enter للإضافة الفورية..." oninput="AlMizanApp.posSearch(this.value)" onkeydown="if(event.key===\'Enter\'){event.preventDefault();AlMizanApp.posEnterBarcode();}">' +
      '<div class="pos-results">';
    if (!matchedProds.length) {
      html += '<div style="padding:18px;text-align:center;color:var(--muted)">لا توجد منتجات مطابقة — أضف منتجات من قسم المخزون أولاً.</div>';
    } else {
      matchedProds.forEach(function (p) {
        var pr = posResolvePrice(p, ps);
        var hasPack = E.UnitPackHelper.hasPackaging(p);
        html += '<div class="pos-res-item">' +
          '<div style="flex:1" onclick="AlMizanApp.posAdd(' + p.id + ', 1)">' +
            '<b>' + esc(p.name) + '</b> <span class="badge b-muted">' + esc(p.sku || '-') + '</span>' +
            '<div class="c-muted" style="font-size:11px">المتوفر: ' + esc(E.UnitPackHelper.formatMixedQuantityAr(p.stockQuantity, p)) + ' • السعر: <b class="c-emerald">' + esc(E.formatMoney(pr, ps.currency)) + '</b></div>' +
          '</div>' +
          '<div style="display:flex;gap:5px">' +
            (hasPack ? '<button class="btn btn-sm btn-gold" onclick="AlMizanApp.openMixedQtyModal(' + p.id + ', -1)">درزن/كارتون</button>' : '') +
            '<button class="btn btn-sm btn-primary" onclick="AlMizanApp.posAdd(' + p.id + ', 1)">+ إضافة</button>' +
          '</div>' +
        '</div>';
      });
    }
    html += '</div></div>';

    // Second col: Selected Invoice Items & Totals
    html += '<div class="card"><div class="card-head"><h3 class="card-title">📋 بنود الفاتورة (' + ps.items.length + ')</h3></div>';
    if (!ps.items.length) {
      html += '<div class="empty-state" style="padding:20px">اختر الأصناف من البحث الفوري لإضافتها للفاتورة.</div>';
    } else {
      html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الصنف</th><th>الكمية</th><th>السعر</th><th>الإجمالي</th><th></th></tr></thead><tbody>';
      ps.items.forEach(function (it, idx) {
        var prod = db.products.find(function (p) { return p.id === it.productId; });
        var hasPack = prod && E.UnitPackHelper.hasPackaging(prod);
        html += '<tr>' +
          '<td><b>' + esc(it.productName) + '</b>' + (it.quantityDisplay ? '<div class="c-emerald" style="font-size:11px">' + esc(it.quantityDisplay) + '</div>' : '') + '</td>' +
          '<td style="white-space:nowrap">' +
            '<input type="number" step="any" style="width:74px;padding:5px" value="' + it.quantity + '" onchange="AlMizanApp.posSetQty(' + idx + ', Number(this.value))">' +
            (hasPack ? ' <button class="btn btn-sm btn-outline" title="كمية مختلطة (درزن + قطع)" onclick="AlMizanApp.openMixedQtyModal(' + prod.id + ', ' + idx + ')">📦</button>' : '') +
          '</td>' +
          '<td><input type="number" step="any" style="width:95px;padding:5px" value="' + it.unitPrice + '" onchange="AlMizanApp.posSetPrice(' + idx + ', Number(this.value))"></td>' +
          '<td><b>' + esc(E.formatMoney(E.round2(it.quantity * it.unitPrice), ps.currency)) + '</b></td>' +
          '<td><button class="btn btn-sm btn-danger" onclick="AlMizanApp.posRemoveItem(' + idx + ')">✕</button></td>' +
        '</tr>';
      });
      html += '</tbody></table></div>';
    }

    // Payment, Discount, Tax, Notes & Submit
    html += '<hr style="border:none;border-top:1px solid var(--border);margin:12px 0">' +
      '<div class="form-row">' +
        '<div class="field"><label>الخصم (' + esc(ps.currency) + ')</label><input type="number" step="any" value="' + ps.discountAmount + '" onchange="AlMizanApp.posSet(\'discountAmount\', Number(this.value)||0)"></div>' +
        '<div class="field"><label>الضريبة (%)</label><input type="number" step="any" value="' + ps.taxRatePercent + '" onchange="AlMizanApp.posSet(\'taxRatePercent\', Number(this.value)||0)"></div>' +
        '<div class="field"><label>طريقة الدفع</label><select onchange="AlMizanApp.posSet(\'paymentMode\', this.value)">' +
          '<option value="CASH"' + (ps.paymentMode === 'CASH' ? ' selected' : '') + '>نقدي بالكامل</option>' +
          '<option value="PARTIAL"' + (ps.paymentMode === 'PARTIAL' ? ' selected' : '') + '>دفع جزئي + ذمة</option>' +
          '<option value="CREDIT"' + (ps.paymentMode === 'CREDIT' ? ' selected' : '') + '>آجل بالكامل (ذمم)</option>' +
        '</select></div>' +
      '</div>';

    if (ps.paymentMode === 'PARTIAL') {
      html += '<div class="field"><label>المبلغ المدفوع الآن (' + esc(ps.currency) + ')</label><input type="number" step="any" value="' + ps.paidAmount + '" onchange="AlMizanApp.posSet(\'paidAmount\', Number(this.value)||0)"></div>';
    }

    html += '<div class="form-row">' +
      '<div class="field"><label>الصندوق / البنك</label><select onchange="AlMizanApp.posSet(\'paymentAccountCode\', this.value)">';
    cashAccounts.forEach(function (a) {
      html += '<option value="' + esc(a.code) + '"' + (ps.paymentAccountCode === a.code ? ' selected' : '') + '>' + esc(a.nameAr) + '</option>';
    });
    html += '</select></div>' +
      '<div class="field" style="flex:2 1 240px"><label>ملاحظة الفاتورة (تظهر بالطباعة)</label><input value="' + esc(ps.notes) + '" oninput="AlMizanApp.posSetQuiet(\'notes\', this.value)" placeholder="ملاحظة اختيارية..."></div>' +
    '</div>';

    if (preview.remainingAmount > 0.01) {
      html += '<label class="check-row"><input type="checkbox"' + (ps.enableInstallments ? ' checked' : '') + ' onchange="AlMizanApp.posSet(\'enableInstallments\', this.checked)"> جدولة المتبقي كأقساط دورية</label>';
      if (ps.enableInstallments) {
        html += '<div class="form-row"><div class="field"><label>عدد الأقساط</label><input type="number" value="' + ps.installmentCount + '" onchange="AlMizanApp.posSet(\'installmentCount\', Number(this.value)||3)"></div>' +
          '<div class="field"><label>كل كم يوم</label><input type="number" value="' + ps.installmentIntervalDays + '" onchange="AlMizanApp.posSet(\'installmentIntervalDays\', Number(this.value)||30)"></div></div>';
      }
    }

    html += '<div class="hero-card" style="margin-top:10px;padding:14px 16px">' +
      '<div style="display:flex;justify-content:space-between"><span>الصافي الإجمالي:</span><b style="font-size:20px">' + esc(E.formatMoney(preview.totalAmount, ps.currency)) + '</b></div>' +
      '<div style="display:flex;justify-content:space-between;font-size:13px;color:#CCFBF1;margin-top:4px"><span>المدفوع: ' + esc(E.formatMoney(preview.paidAmount, ps.currency)) + '</span><span>المتبقي: ' + esc(E.formatMoney(preview.remainingAmount, ps.currency)) + '</span></div>' +
    '</div>' +
    '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
      '<button class="btn btn-primary" style="flex:1" ' + (!ps.items.length ? 'disabled' : '') + ' onclick="AlMizanApp.submitPosInvoice(false)">💾 حفظ وترحيل ومزامنة الفاتورة</button>' +
      '<button class="btn btn-gold" style="flex:1" ' + (!ps.items.length ? 'disabled' : '') + ' onclick="AlMizanApp.submitPosInvoice(true)">🖨 حفظ + طباعة A4 فورية</button>' +
    '</div></div></div>';

    host.innerHTML = html;
  }

  function submitPosInvoice(printImmediately) {
    var db = appState.db;
    var s = db.settings;
    var ps = appState.posState;
    if (!ps || !ps.items.length) return;
    var contact = ps.contactId ? db.contacts.find(function (c) { return c.id === ps.contactId; }) : null;
    var calc = E.calculateInvoice(
      ps.items,
      ps.discountAmount,
      ps.taxRatePercent,
      ps.paymentMode === 'CASH' ? 1e15 : (ps.paymentMode === 'CREDIT' ? 0 : ps.paidAmount),
      ps.currency,
      s.baseCurrency,
      ps.exchangeRate
    );
    var prefix = ps.type === 'SALE' ? 'INV' : 'PUR';
    var invNum = E.nextUniqueNumber(prefix, db.invoices, 'invoiceNumber');
    var now = Date.now();
    var dueDays = Math.max(1, Number(ps.installmentIntervalDays) || 30);
    var payload = {
      invoiceNumber: invNum,
      type: ps.type,
      contactName: contact ? contact.name : (ps.type === 'SALE' ? 'عميل نقدي' : 'مورد نقدي'),
      contactType: contact ? contact.type : (ps.type === 'SALE' ? 'CUSTOMER' : 'SUPPLIER'),
      hasContact: Boolean(contact),
      dateMillis: now,
      dueDateMillis: calc.remainingAmount > 0.01 ? (now + dueDays * 86400000) : null,
      currency: ps.currency,
      exchangeRate: ps.exchangeRate,
      items: ps.items.map(function (it) {
        return {
          productSku: it.productSku || '',
          productName: it.productName,
          unit: it.unit || 'قطعة',
          quantity: it.quantity,
          unitPrice: it.unitPrice,
          costPriceBase: it.costPriceBase || 0,
          quantityDisplay: it.quantityDisplay || ''
        };
      }),
      discountAmount: ps.discountAmount,
      taxRatePercent: ps.taxRatePercent,
      paidAmount: calc.paidAmount,
      paymentAccountCode: ps.paymentAccountCode || E.SystemAccountCode.CASH_IQD,
      notes: String(ps.notes || '').trim(),
      installmentCount: (ps.enableInstallments && calc.remainingAmount > 0.01) ? (Number(ps.installmentCount) || 3) : 0,
      installmentIntervalDays: dueDays,
      createdBy: getActiveActor(),
      priceTier: ps.priceTier || 'RETAIL'
    };

    commitSyncOp(E.SyncOpType.INVOICE_CREATE, payload, function () {
      toast('تم حفظ ومزامنة الفاتورة ' + invNum + ' بنجاح ✓');
      appState.posState = null;
      appState.view = 'invoices';
      renderCurrentView();
      var saved = appState.db.invoices.find(function (x) { return x.invoiceNumber === invNum; });
      if (saved) {
        if (printImmediately) printInvoiceViaBridge(saved.id, true);
        openInvoiceDetail(saved.id);
      }
    });
  }

  function openInvoiceDetail(invoiceId) {
    var db = appState.db;
    var s = db.settings;
    var inv = db.invoices.find(function (x) { return x.id === invoiceId; });
    if (!inv) return;
    var items = db.invoiceItems.filter(function (it) { return it.invoiceId === inv.id; });
    var contact = inv.contactId ? db.contacts.find(function (c) { return c.id === inv.contactId; }) : null;
    var waUrl = contact && contact.phone ? E.buildWhatsAppUrl(contact.phone) : '';
    var effNote = String(inv.notes || '').trim() || String(s.invoiceDefaultNote || '').trim();

    var body = '<div class="grid-2" style="margin-bottom:12px">' +
      '<div>' +
        '<div><b>' + esc(E.InvoiceType.labelAr(inv.type)) + '</b> ' + invoiceStatusBadge(inv.status) + '</div>' +
        '<div class="c-emerald" style="font-weight:800;margin-top:4px">👤 ' + (inv.type === 'SALE' ? 'البائع / الأدمن: ' : 'المُدخِل / الأدمن: ') + esc(inv.createdBy || 'المدير') + '</div>' +
        '<div style="font-weight:700;margin-top:2px">' + (inv.type === 'SALE' ? 'العميل: ' : 'المورد / المستورد: ') + esc(inv.contactName) + '</div>' +
      '</div>' +
      '<div style="text-align:left">' +
        '<div>التاريخ: <b>' + E.formatDate(inv.dateMillis) + '</b></div>' +
        (inv.type === 'SALE' ? '<div>التسعير: <b class="c-info">' + esc(E.PriceTier.labelAr(inv.priceTier)) + '</b></div>' : '') +
        (waUrl ? '<a class="btn btn-sm btn-profit" style="text-decoration:none;margin-top:6px" target="_blank" href="' + esc(waUrl) + '">💬 واتساب العميل</a>' : '') +
      '</div>' +
    '</div>';

    // Editable Note Box
    body += '<div class="alert-box" style="background:var(--surface-alt);border-color:var(--border);color:var(--text)">' +
      '<div><div style="font-size:11px;color:var(--muted);font-weight:700">' + (inv.notes ? 'ملاحظة الفاتورة:' : (effNote ? 'الملاحظة الافتراضية للفاتورة:' : 'ملاحظة الفاتورة:')) + '</div>' +
      '<div>' + esc(effNote || 'لا توجد ملاحظة — اضغط لتعديل أو إضافة ملاحظة تظهر عند الطباعة') + '</div></div>' +
      '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.openEditInvoiceNote(' + inv.id + ')">✏ تعديل الملاحظة</button>' +
    '</div>';

    body += '<div class="table-wrap"><table class="tbl"><thead><tr><th>#</th><th>الصنف</th><th>الكمية</th><th>سعر الوحدة</th><th>الإجمالي</th></tr></thead><tbody>';
    items.forEach(function (it, i) {
      var qTxt = it.quantityDisplay ? (it.quantityDisplay + ' (' + E.formatNumber(it.quantity) + ' ' + it.unit + ')') : (E.formatNumber(it.quantity) + ' ' + it.unit);
      body += '<tr><td>' + (i + 1) + '</td><td><b>' + esc(it.productName) + '</b></td><td>' + esc(qTxt) + '</td><td>' + esc(E.formatMoney(it.unitPrice, inv.currency)) + '</td><td><b>' + esc(E.formatMoney(it.lineTotal, inv.currency)) + '</b></td></tr>';
    });
    body += '</tbody></table></div>';

    body += '<div style="margin-top:12px;background:var(--surface-alt);padding:12px;border-radius:10px;border:1px solid var(--border)">' +
      '<div style="display:flex;justify-content:space-between"><span>المجموع الفرعي:</span><b>' + esc(E.formatMoney(inv.subtotal, inv.currency)) + '</b></div>' +
      (inv.discountAmount > 0 ? '<div style="display:flex;justify-content:space-between"><span>الخصم:</span><b>- ' + esc(E.formatMoney(inv.discountAmount, inv.currency)) + '</b></div>' : '') +
      (inv.taxAmount > 0 ? '<div style="display:flex;justify-content:space-between"><span>الضريبة:</span><b>+ ' + esc(E.formatMoney(inv.taxAmount, inv.currency)) + '</b></div>' : '') +
      '<div style="display:flex;justify-content:space-between;font-size:16px;margin-top:4px;border-top:1px solid var(--border);padding-top:6px"><b>الصافي الإجمالي:</b><b class="c-emerald">' + esc(E.formatMoney(inv.totalAmount, inv.currency)) + '</b></div>' +
      '<div style="display:flex;justify-content:space-between"><span>المدفوع:</span><b class="c-profit">' + esc(E.formatMoney(inv.paidAmount, inv.currency)) + '</b></div>' +
      '<div style="display:flex;justify-content:space-between"><span>المتبقي:</span><b class="' + (inv.remainingAmount > 0.01 ? 'c-loss' : 'c-profit') + '">' + esc(E.formatMoney(inv.remainingAmount, inv.currency)) + '</b></div>' +
    '</div>';

    var foot = '<button class="btn btn-primary" onclick="AlMizanApp.printInvoiceBridge(' + inv.id + ', true)">🖨 طباعة A4 فورية (جسر ويندوز)</button>' +
      '<button class="btn btn-info" onclick="AlMizanApp.printInvoiceBrowser(' + inv.id + ')">📄 معاينة / حفظ PDF ملوّن</button>' +
      (inv.remainingAmount > 0.01 && inv.status !== 'VOID' ? '<button class="btn btn-profit" onclick="AlMizanApp.openPayInvoiceModal(' + inv.id + ')">💵 تسديد دفعة</button>' : '') +
      (inv.status !== 'VOID' ? '<button class="btn btn-danger" onclick="AlMizanApp.voidInvoiceConfirm(' + inv.id + ')">إلغاء الفاتورة</button>' : '') +
      '<button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إغلاق</button>';

    openModal('تفاصيل الفاتورة #' + inv.invoiceNumber, body, foot, true);
  }

  function printInvoiceViaBridge(invoiceId, useBridgeMonoSetting) {
    var db = appState.db;
    var s = db.settings;
    var inv = db.invoices.find(function (x) { return x.id === invoiceId; });
    if (!inv) return;
    var items = db.invoiceItems.filter(function (it) { return it.invoiceId === inv.id; });
    var mono = useBridgeMonoSetting ? (s.bridgeMonochromeOnly !== false) : false;
    var pageB64 = P.renderInvoiceA4PngBase64(s, inv, items, mono);
    toast('جاري إرسال الفاتورة للطابعة A4...');
    apiReq('POST', '/api/print/a4-images', {
      printer: appState.bridge.defaultA4Printer || s.defaultA4Printer || '',
      title: E.InvoiceType.labelAr(inv.type) + ' ' + inv.invoiceNumber,
      copies: s.invoiceCopiesDefault || 1,
      monochrome: mono ? 1 : 0,
      dpi: s.bridgePrintDpi || 600,
      pagesBase64: [pageB64]
    }, function (res) {
      if (res && res.ok) toast(res.message || 'تمت طباعة الفاتورة A4 بنجاح ✓');
      else toast((res && res.message) || 'فشلت طباعة A4', true);
    });
  }

  function printInvoiceBrowser(invoiceId) {
    var db = appState.db;
    var s = db.settings;
    var inv = db.invoices.find(function (x) { return x.id === invoiceId; });
    if (!inv) return;
    var items = db.invoiceItems.filter(function (it) { return it.invoiceId === inv.id; });
    var imgB64 = P.renderInvoiceA4PngBase64(s, inv, items, false);
    document.getElementById('printArea').innerHTML = '<img src="data:image/png;base64,' + imgB64 + '" style="width:100%;max-width:210mm;display:block;margin:0 auto">';
    window.print();
  }

  // =========================================================================
  // VIEW 3: INVENTORY & SMART PRODUCT EDITOR & THERMAL BARCODE LABEL PRINT
  // =========================================================================
  function renderInventory(host) {
    var db = appState.db;
    var s = db.settings;
    var managedCats = E.ProductCategoryHelper.parseCategories(s.productCategoriesCsv);
    var allCats = managedCats.slice();
    db.products.forEach(function (p) {
      if (p.category && allCats.indexOf(p.category) === -1) allCats.push(p.category);
    });

    var invVal = 0, lowCnt = 0;
    db.products.forEach(function (p) {
      invVal = E.round2(invVal + Math.max(0, p.stockQuantity || 0) * (p.purchasePrice || 0));
      if ((p.stockQuantity || 0) <= (p.minStockLevel || 0)) lowCnt++;
    });

    var q = appState.inventorySearch.trim().toLowerCase();
    var list = db.products.filter(function (p) {
      if (appState.inventoryCat !== 'ALL' && p.category !== appState.inventoryCat) return false;
      if (q) {
        var hay = (p.name + ' ' + p.sku + ' ' + p.category + ' ' + (p.importerName || '')).toLowerCase();
        if (hay.indexOf(q) === -1) return false;
      }
      return true;
    }).sort(function (a, b) { return String(a.name).localeCompare(String(b.name), 'ar'); });

    var html = '<div class="strip">' +
      '<div class="strip-cell"><div class="strip-lbl">إجمالي الأصناف</div><div class="strip-val c-emerald">' + db.products.length + ' صنف</div></div>' +
      '<div class="strip-cell"><div class="strip-lbl">قيمة المخزون (التكلفة)</div><div class="strip-val c-gold">' + esc(displayMoney(invVal)) + '</div></div>' +
      '<div class="strip-cell"><div class="strip-lbl">أصناف منخفضة المخزون</div><div class="strip-val ' + (lowCnt > 0 ? 'c-loss' : 'c-profit') + '">' + lowCnt + ' صنف</div></div>' +
    '</div>';

    html += '<div class="card"><div class="card-head">' +
      '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
        '<button class="btn btn-primary" onclick="AlMizanApp.openProductModal(null)">+ إضافة منتج ذكي</button>' +
        '<button class="btn btn-outline" onclick="AlMizanApp.openManageCategoriesShortcut()">🏷 إدارة التصنيفات (' + managedCats.length + ')</button>' +
      '</div>' +
      '<div style="min-width:260px;flex:0 1 340px"><input value="' + esc(appState.inventorySearch) + '" placeholder="🔍 بحث بالاسم، الباركود، المستورد..." oninput="AlMizanApp.setInvSearchProd(this.value)"></div>' +
    '</div>';

    html += '<div class="pills"><button class="pill ' + (appState.inventoryCat === 'ALL' ? 'active' : '') + '" onclick="AlMizanApp.setInvCat(\'ALL\')">الكل (' + db.products.length + ')</button>';
    allCats.forEach(function (cat) {
      var cnt = db.products.filter(function (p) { return p.category === cat; }).length;
      html += '<button class="pill ' + (appState.inventoryCat === cat ? 'active' : '') + '" onclick="AlMizanApp.setInvCat(\'' + esc(cat) + '\')">' + esc(cat) + ' (' + cnt + ')</button>';
    });
    html += '</div>';

    if (!list.length) {
      html += '<div class="empty-state"><div class="e-ico">📦</div><h4>المخزون فارغ حالياً</h4><div>اضغط «+ إضافة منتج ذكي» لإضافة بضاعتك مع الباركود والأسعار والوحدات، وستظهر فوراً على كافة الهواتف.</div></div>';
    } else {
      html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الباركود</th><th>اسم المنتج</th><th>التصنيف / المستورد</th><th>الكمية المتوفرة</th><th>السعر علينا</th><th>الجملة</th><th>المفرد</th><th>إجراءات</th></tr></thead><tbody>';
      list.forEach(function (p) {
        var low = (p.stockQuantity || 0) <= (p.minStockLevel || 0);
        html += '<tr>' +
          '<td><span class="badge b-muted" style="font-family:Consolas,monospace">' + esc(p.sku || '-') + '</span></td>' +
          '<td><b>' + esc(p.name) + '</b><div class="c-muted" style="font-size:11px">' + esc(E.UnitPackHelper.formatUnitHierarchyAr(p)) + '</div></td>' +
          '<td><span class="badge b-info">' + esc(p.category || 'عام') + '</span>' + (p.importerName ? '<div class="c-muted" style="font-size:11px">🚢 ' + esc(p.importerName) + '</div>' : '') + '</td>' +
          '<td><b class="' + (low ? 'c-loss' : 'c-profit') + '">' + esc(E.UnitPackHelper.formatMixedQuantityAr(p.stockQuantity, p)) + '</b>' + (low ? ' <span class="badge b-loss">نقص</span>' : '') + '</td>' +
          '<td>' + esc(E.formatMoney(p.purchasePrice, s.baseCurrency)) + '</td>' +
          '<td class="c-info"><b>' + esc(E.formatMoney(p.wholesalePrice || p.salePrice, s.baseCurrency)) + '</b></td>' +
          '<td class="c-profit"><b>' + esc(E.formatMoney(p.salePrice, s.baseCurrency)) + '</b></td>' +
          '<td style="white-space:nowrap">' +
            '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.openProductModal(' + p.id + ')">تعديل</button> ' +
            '<button class="btn btn-sm btn-soft" onclick="AlMizanApp.openStockAdjustModal(' + p.id + ')">± كمية</button> ' +
            '<button class="btn btn-sm btn-gold" onclick="AlMizanApp.openLabelPrintModal(' + p.id + ')">🏷 باركود</button>' +
          '</td>' +
        '</tr>';
      });
      html += '</tbody></table></div>';
    }
    html += '</div>';
    host.innerHTML = html;
  }

  function openProductModal(productId) {
    var db = appState.db;
    var s = db.settings;
    var p = productId ? db.products.find(function (x) { return x.id === productId; }) : null;
    var cats = E.ProductCategoryHelper.parseCategories(s.productCategoriesCsv);
    var importers = db.contacts.filter(function (c) { return E.ContactType.isVendor(c.type); });
    var skuVal = p ? p.sku : E.generateNextSerialBarcode(db.products.map(function (x) { return x.sku; }));

    var body = '<div class="form-row">' +
      '<div class="field" style="flex:2 1 240px"><label>اسم المنتج *</label><input id="pmName" value="' + esc(p ? p.name : '') + '" placeholder="مثال: لابتوب / شاشة / مادة..."></div>' +
      '<div class="field"><label>الباركود (SKU)</label><div style="display:flex;gap:6px"><input id="pmSku" value="' + esc(skuVal) + '" oninput="AlMizanApp.previewPmBarcode()"><button class="btn btn-sm btn-outline" type="button" onclick="AlMizanApp.genPmBarcode()">توليد</button></div></div>' +
    '</div>' +
    '<div style="text-align:center;background:#fff;border:1px solid var(--border);border-radius:10px;padding:6px;margin-bottom:10px"><canvas id="pmBcCanvas" width="320" height="58"></canvas></div>' +
    '<div class="form-row">' +
      '<div class="field"><label>التصنيف</label><div style="display:flex;gap:6px"><select id="pmCat">' +
        cats.map(function (c) { return '<option value="' + esc(c) + '"' + ((p ? p.category : 'عام') === c ? ' selected' : '') + '>' + esc(c) + '</option>'; }).join('') +
      '</select><button class="btn btn-sm btn-soft" type="button" onclick="AlMizanApp.quickAddCategoryFromProduct()">+ تصنيف</button></div></div>' +
      '<div class="field"><label>المستورد / المورد (اختياري)</label><select id="pmImporter"><option value="">— بدون مستورد —</option>' +
        importers.map(function (imp) { return '<option value="' + esc(imp.name) + '"' + (p && p.importerName === imp.name ? ' selected' : '') + '>' + esc(imp.name) + '</option>'; }).join('') +
      '</select></div>' +
      '<div class="field"><label>سعر الاستيراد ($ USD)</label><input id="pmImportUsd" type="number" step="any" value="' + (p ? (p.importCostUsd || 0) : 0) + '" oninput="AlMizanApp.pmConvertUsd()"></div>' +
    '</div>' +
    '<div class="form-row">' +
      '<div class="field"><label>السعر علينا / التكلفة (' + esc(s.baseCurrency) + ') *</label><input id="pmCost" type="number" step="any" value="' + (p ? p.purchasePrice : 0) + '"></div>' +
      '<div class="field"><label>سعر البيع بالجملة (' + esc(s.baseCurrency) + ')</label><input id="pmWholesale" type="number" step="any" value="' + (p ? p.wholesalePrice : 0) + '"></div>' +
      '<div class="field"><label>سعر البيع بالمفرد (' + esc(s.baseCurrency) + ') *</label><input id="pmSale" type="number" step="any" value="' + (p ? p.salePrice : 0) + '"></div>' +
    '</div>' +
    '<div class="form-row">' +
      '<div class="field"><label>الكمية ' + (p ? 'الحالية (تُعدّل بالفرق تلقائياً)' : 'الافتتاحية (بالوحدة الأساسية)') + '</label><input id="pmStock" type="number" step="any" value="' + (p ? p.stockQuantity : 0) + '"></div>' +
      '<div class="field"><label>الحد الأدنى للتنبيه</label><input id="pmMinStock" type="number" step="any" value="' + (p ? p.minStockLevel : 5) + '"></div>' +
      '<div class="field"><label>الوحدة الأساسية (1)</label><input id="pmUnit" value="' + esc(p ? p.unit : 'قطعة') + '"></div>' +
    '</div>' +
    '<div style="background:var(--surface-alt);padding:10px 12px;border-radius:10px;border:1px solid var(--border);margin-top:6px">' +
      '<div style="font-weight:800;font-size:12px;margin-bottom:6px">📦 تعريف الوحدات المتعددة (قطعة ← درزن ← كارتون) — قوالب سريعة:</div>' +
      '<div class="pills" style="margin-bottom:8px">' +
        E.UnitPackHelper.presets.map(function (pr, idx) {
          return '<button type="button" class="pill" onclick="AlMizanApp.applyPackPreset(' + idx + ')">' + esc(pr.labelAr) + '</button>';
        }).join('') +
      '</div>' +
      '<div class="form-row">' +
        '<div class="field"><label>الوحدة الوسطى (مثال: درزن)</label><input id="pmMidName" value="' + esc(p ? (p.midUnitName || '') : '') + '"></div>' +
        '<div class="field"><label>كم قطعة بالوسطى</label><input id="pmMidFactor" type="number" step="any" value="' + (p ? (p.midUnitFactor || 0) : 0) + '"></div>' +
        '<div class="field"><label>الوحدة الكبرى (مثال: كارتون)</label><input id="pmLargeName" value="' + esc(p ? (p.largeUnitName || '') : '') + '"></div>' +
        '<div class="field"><label>كم وحدة وسطى بالكبرى</label><input id="pmLargeMid" type="number" step="any" value="' + (p ? (p.largeUnitContainsMid || 0) : 0) + '"></div>' +
        '<div class="field"><label>أو كم قطعة بالكبرى</label><input id="pmLargeFactor" type="number" step="any" value="' + (p ? (p.largeUnitFactor || 0) : 0) + '"></div>' +
      '</div>' +
    '</div>';

    var foot = '<button class="btn btn-primary" onclick="AlMizanApp.saveProductFromModal(' + (p ? p.id : 'null') + ')">💾 حفظ ومزامنة المنتج</button>' +
      '<button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>';
    openModal(p ? ('تعديل المنتج: ' + p.name) : 'إضافة منتج ذكي جديد', body, foot, true);
    setTimeout(function () { AlMizanApp.previewPmBarcode(); }, 40);
  }

  function openLabelPrintModal(productId) {
    var db = appState.db;
    var s = db.settings;
    var p = db.products.find(function (x) { return x.id === productId; });
    if (!p) return;
    var algo = E.LabelPrintAlgorithm.normalize(s.labelPrintAlgorithm);
    var scalePct = Math.round(Math.max(0.65, Math.min(1.60, Number(s.labelTextScale) || 1.0)) * 100);
    var body = '<div class="form-row">' +
      '<div class="field"><label>خوارزمية الطباعة</label><select id="lpAlgo">' +
        '<option value="TSPL"' + (algo === 'TSPL' ? ' selected' : '') + '>أوامر TSPL الحرارية المباشرة (نقطي موحّد بالمنتصف)</option>' +
        '<option value="VECTOR_PDF"' + (algo === 'VECTOR_PDF' ? ' selected' : '') + '>PDF متجهي / عربي عالي الدقة (Vector)</option>' +
      '</select></div>' +
      '<div class="field"><label>عدد النسخ</label><input id="lpCopies" type="number" min="1" max="500" value="1"></div>' +
    '</div>' +
    '<div class="form-row">' +
      '<div class="field"><label>العرض (mm)</label><input id="lpW" type="number" min="20" max="110" value="' + (s.labelWidthMm || 50) + '" oninput="AlMizanApp.updateLabelPreview(' + p.id + ')"></div>' +
      '<div class="field"><label>الطول (mm)</label><input id="lpH" type="number" min="15" max="100" value="' + (s.labelHeightMm || 30) + '" oninput="AlMizanApp.updateLabelPreview(' + p.id + ')"></div>' +
      '<div class="field"><label>الفراغ (mm)</label><input id="lpGap" type="number" min="1" max="10" value="' + (s.labelGapMm || 2) + '"></div>' +
    '</div>' +
    '<div style="background:var(--surface-alt);border:1px solid var(--border);border-radius:10px;padding:10px 12px;margin-bottom:10px">' +
      '<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:6px">' +
        '<label style="font-weight:800;font-size:12px">حجم النص على الملصق</label>' +
        '<span class="badge b-profit" id="lpTextScaleVal">' + scalePct + '%</span>' +
      '</div>' +
      '<input id="lpTextScale" type="range" min="65" max="160" step="5" value="' + scalePct + '" style="width:100%" oninput="AlMizanApp.updateLabelPreview(' + p.id + ')">' +
      '<div class="pills" style="margin-top:6px">' +
        '<button type="button" class="pill" onclick="AlMizanApp.setLabelTextScalePreset(' + p.id + ',80)">صغير 80%</button>' +
        '<button type="button" class="pill" onclick="AlMizanApp.setLabelTextScalePreset(' + p.id + ',100)">متوسط 100%</button>' +
        '<button type="button" class="pill" onclick="AlMizanApp.setLabelTextScalePreset(' + p.id + ',125)">كبير 125%</button>' +
        '<button type="button" class="pill" onclick="AlMizanApp.setLabelTextScalePreset(' + p.id + ',150)">أكبر 150%</button>' +
      '</div>' +
    '</div>' +
    '<div style="display:flex;flex-direction:column;gap:6px;margin-bottom:10px">' +
      '<label class="check-row"><input type="checkbox" id="lpShowCompany" onchange="AlMizanApp.updateLabelPreview(' + p.id + ')"> إظهار اسم المحل / الشركة <span class="c-muted" style="font-size:11px">(مقفول افتراضياً)</span></label>' +
      '<label class="check-row"><input type="checkbox" id="lpShowPrice" onchange="AlMizanApp.updateLabelPreview(' + p.id + ')"> إظهار السعر على الملصق <span class="c-muted" style="font-size:11px">(مقفول افتراضياً)</span></label>' +
      '<div class="field" id="lpPriceTierWrap" style="display:none;margin-top:2px"><label>نوع السعر المعروض</label><select id="lpPriceTier" onchange="AlMizanApp.updateLabelPreview(' + p.id + ')">' +
        '<option value="RETAIL">سعر المفرد (' + esc(E.formatMoney(p.salePrice, s.baseCurrency)) + ')</option>' +
        '<option value="WHOLESALE">سعر الجملة (' + esc(E.formatMoney(p.wholesalePrice || p.salePrice, s.baseCurrency)) + ')</option>' +
      '</select></div>' +
    '</div>' +
    '<div style="text-align:center;background:#E2E8F0;border:1px solid var(--border);border-radius:10px;padding:10px">' +
      '<div style="font-size:11px;font-weight:700;color:#0F766E;margin-bottom:6px">معاينة حية — الطباعة في المنتصف 100%</div>' +
      '<canvas id="lpPreviewCanvas" style="max-width:100%;max-height:170px;background:#fff;border-radius:4px;box-shadow:0 2px 8px rgba(0,0,0,0.08)"></canvas>' +
    '</div>';

    var foot = '<button class="btn btn-gold" onclick="AlMizanApp.executeLabelPrint(' + p.id + ')">🖨 طباعة الملصق الآن</button>' +
      '<button class="btn btn-soft" onclick="AlMizanApp.saveDefaultLabelPrefsFromModal()">💾 تثبيت المقاس وحجم النص كافتراضي</button>' +
      '<button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إغلاق</button>';
    openModal('طباعة ملصق باركود حراري — ' + p.name, body, foot, false);
    setTimeout(function () { AlMizanApp.updateLabelPreview(p.id); }, 30);
  }

  // =========================================================================
  // VIEW 4: SIMPLIFIED FINANCE (Exact match to Android v1.6.1+ 3-Tab Design!)
  // =========================================================================
  function renderFinance(host) {
    var db = appState.db;
    var s = db.settings;
    var accruedAcc = E.findAccountByCode(db, E.SystemAccountCode.ACCRUED_EXPENSES);
    var expVouchers = db.vouchers.filter(function (v) {
      return v.type === 'EXPENSE' || (v.type === 'PAYMENT' && accruedAcc && v.counterAccountId === accruedAcc.id);
    });
    var cashVouchers = db.vouchers.filter(function (v) {
      return v.type !== 'EXPENSE' && !(v.type === 'PAYMENT' && accruedAcc && v.counterAccountId === accruedAcc.id);
    });

    var html = '<div class="tabs-bar">' +
      '<button class="tab-btn ' + (appState.financeTab === 0 ? 'active' : '') + '" onclick="AlMizanApp.openFinanceTab(0)">🧾 المصاريف والالتزامات (' + expVouchers.length + ')</button>' +
      '<button class="tab-btn ' + (appState.financeTab === 1 ? 'active' : '') + '" onclick="AlMizanApp.openFinanceTab(1)">💵 الصندوق والقبض والصرف (' + cashVouchers.length + ')</button>' +
      '<button class="tab-btn ' + (appState.financeTab === 2 ? 'active' : '') + '" onclick="AlMizanApp.openFinanceTab(2)">📚 المحاسبة المتقدمة (شجرة الحسابات والقيود)</button>' +
    '</div>';

    if (appState.financeTab === 0) {
      var inc = E.computeIncomeStatement(db, null, null);
      var balances = E.computeAccountBalances(db, null, null);
      var accruedBal = accruedAcc ? ((balances.find(function (b) { return b.account.id === accruedAcc.id; }) || {}).balance || 0) : 0;
      var opExAccounts = db.accounts.filter(function (a) {
        return a.type === 'EXPENSE' && a.code !== '5101' && a.code !== '5207';
      });
      var accMap = {};
      db.accounts.forEach(function (a) { accMap[a.id] = a; });

      // Live Profit Deduction Card
      html += '<div class="hero-card">' +
        '<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px"><b>🧮 ملخص الأرباح بعد خصم المصاريف والالتزامات</b><span class="badge b-gold">هامش ' + E.formatNumber(inc.profitMarginPercent) + '%</span></div>' +
        '<div style="display:flex;justify-content:space-between;margin:4px 0"><span>إجمالي ربح المبيعات (قبل المصاريف):</span><b style="color:#86EFAC">' + esc(E.formatMoney(inc.grossProfit, s.baseCurrency)) + '</b></div>' +
        '<div style="display:flex;justify-content:space-between;margin:4px 0"><span>− المصاريف والالتزامات المخصومة:</span><b style="color:#FCA5A5">− ' + esc(E.formatMoney(inc.totalOperatingExpenses, s.baseCurrency)) + '</b></div>' +
        '<hr style="border:none;border-top:1px solid rgba(255,255,255,0.22);margin:8px 0">' +
        '<div style="display:flex;justify-content:space-between;align-items:center"><b style="font-size:17px">= صافي الربح الحقيقي:</b><b style="font-size:24px;color:' + (inc.netProfit >= 0 ? '#4ADE80' : '#F87171') + '">' + esc(E.formatMoney(inc.netProfit, s.baseCurrency)) + '</b></div>' +
        '<div style="font-size:12px;color:#CCFBF1;margin-top:6px">كل مصروف أو التزام تسجله هنا يُخصم فوراً من صافي الأرباح ويتزامن تلقائياً مع كافة الهواتف.</div>' +
      '</div>';

      // Accrued Obligations Banner
      if (accruedBal > 0.01 && accruedAcc) {
        html += '<div class="alert-box alert-gold"><div><b>⏰ التزامات مستحقة غير مدفوعة بعد: ' + esc(E.formatMoney(accruedBal, s.baseCurrency)) + '</b>' +
          '<div style="font-size:12px">تم خصمها من الأرباح مسبقاً — وعند تسديدها تُخصم من الصندوق فقط دون تكرار الخصم من الربح.</div></div>' +
          '<button class="btn btn-gold" onclick="AlMizanApp.openSettleObligationModal()">تسديد التزام</button></div>';
      }

      // 1-Tap Quick Expense Strip
      html += '<div class="card"><div class="card-head"><h3 class="card-title">⚡ تسجيل سريع لمصروف أو التزام (بضغطة واحدة)</h3><button class="btn btn-sm btn-danger" onclick="AlMizanApp.openExpenseModal()">+ مصروف / التزام</button></div>' +
        '<div class="pills">';
      opExAccounts.forEach(function (a) {
        html += '<button class="pill" onclick="AlMizanApp.openExpenseModal(\'' + esc(a.code) + '\')">💸 ' + esc(a.nameAr) + '</button>';
      });
      html += '<button class="pill" style="background:var(--emerald-soft);color:var(--emerald-primary);border-color:var(--emerald-primary)" onclick="AlMizanApp.openAddExpenseCategoryModal()">+ بند مصروف جديد</button></div></div>';

      // Filterable History Table
      var filteredExp = expVouchers.filter(function (v) {
        var isSettle = v.type === 'PAYMENT' && accruedAcc && v.counterAccountId === accruedAcc.id;
        var isAccrued = v.type === 'EXPENSE' && accruedAcc && v.cashAccountId === accruedAcc.id;
        if (appState.expenseFilter === 1) return v.type === 'EXPENSE' && !isAccrued;
        if (appState.expenseFilter === 2) return isAccrued;
        if (appState.expenseFilter === 3) return isSettle;
        return true;
      }).sort(function (a, b) { return (b.dateMillis || 0) - (a.dateMillis || 0); });

      html += '<div class="card"><div class="pills">' +
        [[0, 'الكل (' + expVouchers.length + ')'], [1, 'مدفوع الآن'], [2, 'التزام مستحق'], [3, 'تسديد التزامات']].map(function (f) {
          return '<button class="pill ' + (appState.expenseFilter === f[0] ? 'active' : '') + '" onclick="AlMizanApp.setExpFilter(' + f[0] + ')">' + f[1] + '</button>';
        }).join('') + '</div>';

      if (!filteredExp.length) {
        html += '<div class="empty-state"><div class="e-ico">🧾</div><h4>لا توجد مصاريف أو التزامات مسجلة بعد</h4><div>اضغط على أي بند بالأعلى (إيجار، رواتب، كهرباء...) لتسجيله وخصمه فوراً من الأرباح.</div></div>';
      } else {
        html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الرقم</th><th>البند</th><th>النوع</th><th>المصدر</th><th>الوصف</th><th>التاريخ / الأدمن</th><th>المبلغ</th></tr></thead><tbody>';
        filteredExp.forEach(function (v) {
          var isSettle = v.type === 'PAYMENT' && accruedAcc && v.counterAccountId === accruedAcc.id;
          var isAccrued = v.type === 'EXPENSE' && accruedAcc && v.cashAccountId === accruedAcc.id;
          var expName = isSettle ? 'تسديد التزامات مستحقة' : ((accMap[v.counterAccountId] && accMap[v.counterAccountId].nameAr) || 'مصروف');
          var srcName = (accMap[v.cashAccountId] && accMap[v.cashAccountId].nameAr) || '';
          var badge = isSettle ? '<span class="badge b-profit">تسديد التزام</span>' : (isAccrued ? '<span class="badge b-gold">التزام مستحق (مخصوم)</span>' : '<span class="badge b-loss">مصروف مدفوع</span>');
          html += '<tr><td><b>' + esc(v.voucherNumber) + '</b></td><td><b>' + esc(expName) + '</b></td><td>' + badge + '</td><td>' + esc(srcName) + '</td><td>' + esc(v.description) + '</td><td>' + E.formatDate(v.dateMillis) + ' • ' + esc(v.createdBy || 'المدير') + '</td><td class="' + (isSettle ? 'c-profit' : 'c-loss') + '"><b>' + (isSettle ? '' : '− ') + esc(E.formatMoney(v.amount, v.currency)) + '</b></td></tr>';
        });
        html += '</tbody></table></div>';
      }
      html += '</div>';
    } else if (appState.financeTab === 1) {
      var dash1 = E.computeDashboardSummary(db);
      var accMap1 = {};
      db.accounts.forEach(function (a) { accMap1[a.id] = a; });

      html += '<div class="strip">' +
        '<div class="strip-cell"><div class="strip-lbl">صندوق النقد (1101)</div><div class="strip-val c-emerald">' + esc(E.formatMoney(dash1.cashIqd, s.baseCurrency)) + '</div></div>' +
        '<div class="strip-cell"><div class="strip-lbl">صندوق الدولار (1102)</div><div class="strip-val c-info">' + esc(E.formatMoney(dash1.cashUsd, s.baseCurrency)) + '</div></div>' +
        '<div class="strip-cell"><div class="strip-lbl">البنك / التحويل (1103)</div><div class="strip-val c-gold">' + esc(E.formatMoney(dash1.bank, s.baseCurrency)) + '</div></div>' +
      '</div>';

      html += '<div class="grid-3" style="margin-bottom:14px">' +
        '<button class="btn btn-profit" style="padding:14px" onclick="AlMizanApp.openVoucherModal(\'RECEIPT\')">⬇ قبض من عميل</button>' +
        '<button class="btn btn-info" style="padding:14px" onclick="AlMizanApp.openVoucherModal(\'PAYMENT\')">⬆ دفع لمورد / مستورد</button>' +
        '<button class="btn btn-gold" style="padding:14px" onclick="AlMizanApp.openVoucherModal(\'TRANSFER\')">⇄ تحويل بين الصناديق والبنك</button>' +
      '</div>';

      var sortedCash = cashVouchers.slice().sort(function (a, b) { return (b.dateMillis || 0) - (a.dateMillis || 0); });
      html += '<div class="card"><div class="card-head"><h3 class="card-title">سندات القبض والصرف والتحويلات</h3></div>';
      if (!sortedCash.length) {
        html += '<div class="empty-state">لا توجد سندات قبض أو صرف بعد.</div>';
      } else {
        html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الرقم</th><th>النوع</th><th>الجهة</th><th>الحسابات</th><th>البيان</th><th>التاريخ</th><th>المبلغ</th></tr></thead><tbody>';
        sortedCash.forEach(function (v) {
          var bCls = v.type === 'RECEIPT' ? 'b-profit' : (v.type === 'PAYMENT' ? 'b-info' : 'b-gold');
          html += '<tr><td><b>' + esc(v.voucherNumber) + '</b></td><td><span class="badge ' + bCls + '">' + esc(E.VoucherType.labelAr(v.type)) + '</span></td><td>' + esc(v.contactName || '-') + '</td><td>' + esc((accMap1[v.cashAccountId] && accMap1[v.cashAccountId].nameAr) || '') + ' ↔ ' + esc((accMap1[v.counterAccountId] && accMap1[v.counterAccountId].nameAr) || '') + '</td><td>' + esc(v.description) + '</td><td>' + E.formatDate(v.dateMillis) + '</td><td><b>' + esc(E.formatMoney(v.amount, v.currency)) + '</b></td></tr>';
        });
        html += '</tbody></table></div>';
      }
      html += '</div>';
    } else {
      // Advanced Accounting (Chart of Accounts + Ledger + Journal Entries)
      html += '<div class="card"><div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px">' +
        '<div class="pills" style="margin:0">' +
          '<button class="pill ' + (appState.advancedSubTab === 0 ? 'active' : '') + '" onclick="AlMizanApp.setAdvSubTab(0)">🌳 شجرة الحسابات (' + db.accounts.length + ')</button>' +
          '<button class="pill ' + (appState.advancedSubTab === 1 ? 'active' : '') + '" onclick="AlMizanApp.setAdvSubTab(1)">📒 القيود اليومية المزدوجة (' + db.journalEntries.length + ')</button>' +
        '</div>' +
        '<div>' +
          (appState.advancedSubTab === 0
            ? '<button class="btn btn-sm btn-primary" onclick="AlMizanApp.openAddAccountModal()">+ حساب جديد للشجرة</button>'
            : '<button class="btn btn-sm btn-primary" onclick="AlMizanApp.openManualJournalModal()">+ قيد يومي مركّب</button>') +
        '</div>' +
      '</div></div>';

      if (appState.advancedSubTab === 0) {
        var accBals = E.computeAccountBalances(db, null, null);
        ['ASSET', 'LIABILITY', 'EQUITY', 'REVENUE', 'EXPENSE'].forEach(function (type) {
          var rows = accBals.filter(function (ab) { return ab.account.type === type; });
          var tot = rows.reduce(function (a, b) { return a + b.balance; }, 0);
          html += '<div class="card"><div class="card-head"><h3 class="card-title">' + esc(E.AccountType.labelAr(type)) + '</h3><b class="c-emerald">' + esc(E.formatMoney(tot, s.baseCurrency)) + '</b></div>' +
            '<div class="table-wrap"><table class="tbl"><thead><tr><th>الرمز</th><th>اسم الحساب</th><th>المدين</th><th>الدائن</th><th>الرصيد</th><th>إجراء</th></tr></thead><tbody>';
          rows.forEach(function (ab) {
            html += '<tr><td><b class="c-emerald">' + esc(ab.account.code) + '</b></td><td><b>' + esc(ab.account.nameAr) + '</b></td><td>' + esc(E.formatMoney(ab.totalDebit, s.baseCurrency)) + '</td><td>' + esc(E.formatMoney(ab.totalCredit, s.baseCurrency)) + '</td><td class="' + (ab.balance < 0 ? 'c-loss' : '') + '"><b>' + esc(E.formatMoney(ab.balance, s.baseCurrency)) + '</b></td>' +
              '<td><button class="btn btn-sm btn-soft" onclick="AlMizanApp.openAccountLedger(' + ab.account.id + ')">دفتر الأستاذ</button>' +
              (!ab.account.isSystem ? ' <button class="btn btn-sm btn-danger" onclick="AlMizanApp.deleteCustomAccount(\'' + esc(ab.account.code) + '\')">حذف</button>' : '') + '</td></tr>';
          });
          html += '</tbody></table></div></div>';
        });
      } else {
        var accM = {};
        db.accounts.forEach(function (a) { accM[a.id] = a; });
        var sortedJe = db.journalEntries.slice().sort(function (a, b) { return (b.dateMillis || 0) - (a.dateMillis || 0); });
        if (!sortedJe.length) {
          html += '<div class="card"><div class="empty-state">دفتر اليومية فارغ — تُرحّل القيود المزدوجة تلقائياً مع كل فاتورة ومصروف وسند.</div></div>';
        } else {
          sortedJe.forEach(function (je) {
            var lines = db.journalLines.filter(function (l) { return l.entryId === je.id; });
            html += '<div class="card"><div style="display:flex;justify-content:space-between;margin-bottom:6px"><div><b class="c-emerald">' + esc(je.entryNumber) + '</b> — <b>' + esc(je.description) + '</b>' + (je.isReversed ? ' <span class="badge b-muted">معكوس</span>' : '') + '</div><span class="c-muted">' + E.formatDate(je.dateMillis) + ' • ' + esc(je.createdBy || 'المدير') + '</span></div>' +
              '<table class="tbl"><tbody>';
            lines.forEach(function (l) {
              var ac = accM[l.accountId];
              html += '<tr><td>' + esc((ac ? ac.code + ' - ' + ac.nameAr : '')) + '</td><td class="c-profit">' + (l.debit > 0 ? ('مدين: ' + esc(E.formatMoney(l.debit, s.baseCurrency))) : '') + '</td><td class="c-info">' + (l.credit > 0 ? ('دائن: ' + esc(E.formatMoney(l.credit, s.baseCurrency))) : '') + '</td></tr>';
            });
            html += '</tbody></table></div>';
          });
        }
      }
    }

    host.innerHTML = html;
  }

  // =========================================================================
  // VIEW 5: MANAGEMENT HUB (Same 3 Groups as Android MoreHubScreen!)
  // =========================================================================
  function renderManagementHub(host) {
    var db = appState.db;
    var s = db.settings;
    var cCount = db.contacts.filter(function (c) { return c.type === 'CUSTOMER'; }).length;
    var iCount = db.contacts.filter(function (c) { return c.type === 'IMPORTER'; }).length;
    var sCount = db.contacts.filter(function (c) { return c.type === 'SUPPLIER'; }).length;
    var catsCount = E.ProductCategoryHelper.parseCategories(s.productCategoriesCsv).length;

    var html = '<div class="card"><div class="card-head"><h3 class="card-title">🤝 العلاقات التجارية والذمم</h3></div><div class="hub-grid">' +
      '<div class="hub-tile" onclick="AlMizanApp.openContactsTab(\'CUSTOMER\')"><div class="hub-ico">👥</div><div><b>العملاء وكشوفات الحساب</b><div class="c-muted" style="font-size:12px">' + cCount + ' عميل • واتساب وكشف حساب A4</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.openContactsTab(\'IMPORTER\')"><div class="hub-ico">🚢</div><div><b>المستوردين (مصادر البضاعة)</b><div class="c-muted" style="font-size:12px">' + iCount + ' مستورد • أسعار الاستيراد بالدولار</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.openContactsTab(\'SUPPLIER\')"><div class="hub-ico">🏪</div><div><b>الموردين المحليين</b><div class="c-muted" style="font-size:12px">' + sCount + ' مورد • فواتير الشراء والذمم</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.go(\'installments\')"><div class="hub-ico">🗓</div><div><b>الأقساط والديون المستحقة</b><div class="c-muted" style="font-size:12px">' + db.installments.length + ' قسط • متابعة وتحصيل</div></div></div>' +
    '</div></div>';

    html += '<div class="card"><div class="card-head"><h3 class="card-title">📊 المصاريف والتقارير والمحاسبة</h3></div><div class="hub-grid">' +
      '<div class="hub-tile" onclick="AlMizanApp.openFinanceTab(0)"><div class="hub-ico">🧾</div><div><b>المصاريف والالتزامات</b><div class="c-muted" style="font-size:12px">خصم فوري من صافي الأرباح وتسديد الالتزامات</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.go(\'reports\')"><div class="hub-ico">📈</div><div><b>التقارير والقوائم المالية</b><div class="c-muted" style="font-size:12px">قائمة الدخل، الميزانية العمومية، ميزان المراجعة</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.openFinanceTab(2)"><div class="hub-ico">🌳</div><div><b>شجرة الحسابات ودفتر الأستاذ</b><div class="c-muted" style="font-size:12px">' + db.accounts.length + ' حساب • قيود مزدوجة متوازنة</div></div></div>' +
    '</div></div>';

    html += '<div class="card"><div class="card-head"><h3 class="card-title">🖨 جسر الطباعة والمزامنة والإعدادات الشاملة</h3></div><div class="hub-grid">' +
      '<div class="hub-tile" onclick="AlMizanApp.go(\'bridge\')"><div class="hub-ico">📡</div><div><b>مركز الطباعة والمزامنة وربط الهواتف (QR)</b><div class="c-muted" style="font-size:12px">http://' + esc(appState.bridge.ip) + ':' + appState.bridge.port + ' • طابعات A4 و TSPL</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.openSettingsSection(\'ALL\')"><div class="hub-ico">⚙</div><div><b>كافة الإعدادات (عرض الكل في صفحة واحدة)</b><div class="c-muted" style="font-size:12px">الشركة، الفاتورة والملاحظات، التصنيفات، الطباعة، الأدمنية</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.openSettingsSection(\'CATS\')"><div class="hub-ico">🏷</div><div><b>إدارة تصنيفات المنتجات (إضافة وحذف)</b><div class="c-muted" style="font-size:12px">' + catsCount + ' تصنيف نشط ومتزامن مع الهواتف</div></div></div>' +
      '<div class="hub-tile" onclick="AlMizanApp.openSettingsSection(\'BACKUP\')"><div class="hub-ico">💾</div><div><b>النسخ الاحتياطي والاستعادة (JSON)</b><div class="c-muted" style="font-size:12px">متوافق 100% مع نسخ تطبيق الأندرويد</div></div></div>' +
    '</div></div>';

    host.innerHTML = html;
  }

  // =========================================================================
  // VIEW 6: CONTACTS (CUSTOMERS / IMPORTERS / SUPPLIERS + STATEMENT)
  // =========================================================================
  function renderContacts(host) {
    var db = appState.db;
    var s = db.settings;
    var q = appState.contactsSearch.trim().toLowerCase();
    var list = db.contacts.filter(function (c) {
      if (c.type !== appState.contactsTab) return false;
      if (q && (c.name + ' ' + c.phone + ' ' + c.address).toLowerCase().indexOf(q) === -1) return false;
      return true;
    }).sort(function (a, b) { return String(a.name).localeCompare(String(b.name), 'ar'); });

    var html = '<div class="tabs-bar">' +
      [['CUSTOMER', '👥 العملاء'], ['IMPORTER', '🚢 المستوردين'], ['SUPPLIER', '🏪 الموردين المحليين']].map(function (t) {
        var cnt = db.contacts.filter(function (c) { return c.type === t[0]; }).length;
        return '<button class="tab-btn ' + (appState.contactsTab === t[0] ? 'active' : '') + '" onclick="AlMizanApp.openContactsTab(\'' + t[0] + '\')">' + t[1] + ' (' + cnt + ')</button>';
      }).join('') + '</div>';

    html += '<div class="card"><div class="card-head">' +
      '<button class="btn btn-primary" onclick="AlMizanApp.openContactModal(null, \'' + appState.contactsTab + '\')">+ إضافة ' + esc(E.ContactType.labelAr(appState.contactsTab)) + ' جديد</button>' +
      '<div style="min-width:250px;flex:0 1 320px"><input value="' + esc(appState.contactsSearch) + '" placeholder="🔍 بحث بالاسم أو الهاتف أو العنوان..." oninput="AlMizanApp.setContactsSearch(this.value)"></div>' +
    '</div>';

    if (!list.length) {
      html += '<div class="empty-state"><div class="e-ico">👥</div><h4>لا يوجد ' + esc(E.ContactType.labelAr(appState.contactsTab)) + 'ون مسجلون بعد</h4></div>';
    } else {
      html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الاسم</th><th>الهاتف / واتساب</th><th>العنوان</th><th>الرصيد الحالي</th><th>إجراءات</th></tr></thead><tbody>';
      list.forEach(function (c) {
        var wa = c.phone ? E.buildWhatsAppUrl(c.phone) : '';
        html += '<tr>' +
          '<td><b>' + esc(c.name) + '</b>' + (c.notes ? '<div class="c-muted" style="font-size:11px">' + esc(c.notes) + '</div>' : '') + '</td>' +
          '<td>' + esc(c.phone || '-') + (wa ? ' <a class="badge b-profit" style="text-decoration:none" target="_blank" href="' + esc(wa) + '">واتساب</a>' : '') + '</td>' +
          '<td>' + esc(c.address || '-') + '</td>' +
          '<td><b class="' + ((c.balanceBase || 0) > 0.01 ? 'c-loss' : 'c-profit') + '">' + esc(E.formatMoney(c.balanceBase || 0, s.baseCurrency)) + '</b></td>' +
          '<td style="white-space:nowrap">' +
            '<button class="btn btn-sm btn-soft" onclick="AlMizanApp.openContactStatement(' + c.id + ')">كشف حساب</button> ' +
            '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.openContactModal(' + c.id + ', \'' + c.type + '\')">تعديل</button> ' +
            (Math.abs(c.balanceBase || 0) < 0.01 ? '<button class="btn btn-sm btn-danger" onclick="AlMizanApp.deleteContact(' + c.id + ')">حذف</button>' : '') +
          '</td>' +
        '</tr>';
      });
      html += '</tbody></table></div>';
    }
    html += '</div>';
    host.innerHTML = html;
  }

  // =========================================================================
  // VIEW 7: INSTALLMENTS
  // =========================================================================
  function renderInstallments(host) {
    var db = appState.db;
    var now = Date.now();
    var list = db.installments.filter(function (inst) {
      if (inst.status === 'VOID') return false;
      if (appState.installmentsTab === 'OVERDUE') return inst.status !== 'PAID' && inst.dueDateMillis < now;
      if (appState.installmentsTab === 'PENDING') return inst.status !== 'PAID';
      if (appState.installmentsTab === 'PAID') return inst.status === 'PAID';
      return true;
    }).sort(function (a, b) { return (a.dueDateMillis || 0) - (b.dueDateMillis || 0); });

    var html = '<div class="tabs-bar">' +
      [['PENDING', 'الأقساط المستحقة'], ['OVERDUE', 'المتأخرة فقط'], ['PAID', 'المدفوعة']].map(function (t) {
        return '<button class="tab-btn ' + (appState.installmentsTab === t[0] ? 'active' : '') + '" onclick="AlMizanApp.setInstTab(\'' + t[0] + '\')">' + t[1] + '</button>';
      }).join('') + '</div><div class="card">';

    if (!list.length) {
      html += '<div class="empty-state"><div class="e-ico">🗓</div><h4>لا توجد أقساط في هذا القسم</h4></div>';
    } else {
      html += '<div class="table-wrap"><table class="tbl"><thead><tr><th>الفاتورة</th><th>الجهة</th><th>القسط</th><th>تاريخ الاستحقاق</th><th>المبلغ</th><th>المتبقي</th><th>الحالة</th><th>إجراء</th></tr></thead><tbody>';
      list.forEach(function (inst) {
        var rem = E.round2(Math.max(0, inst.amount - (inst.paidAmount || 0)));
        var overdue = inst.status !== 'PAID' && inst.dueDateMillis < now;
        html += '<tr><td><b>' + esc(inst.invoiceNumber) + '</b></td><td>' + esc(inst.contactName) + '</td><td>' + inst.installmentNumber + ' / ' + inst.totalInstallments + '</td>' +
          '<td class="' + (overdue ? 'c-loss' : '') + '"><b>' + E.formatDate(inst.dueDateMillis) + '</b></td>' +
          '<td>' + esc(E.formatMoney(inst.amount, inst.currency)) + '</td>' +
          '<td><b>' + esc(E.formatMoney(rem, inst.currency)) + '</b></td>' +
          '<td>' + (inst.status === 'PAID' ? '<span class="badge b-profit">مدفوع</span>' : (overdue ? '<span class="badge b-loss">متأخر</span>' : '<span class="badge b-gold">قيد الاستحقاق</span>')) + '</td>' +
          '<td>' + (inst.status !== 'PAID' ? '<button class="btn btn-sm btn-profit" onclick="AlMizanApp.payInstallment(' + inst.id + ')">تحصيل / تسديد</button>' : '✓') + '</td></tr>';
      });
      html += '</tbody></table></div>';
    }
    html += '</div>';
    host.innerHTML = html;
  }

  // =========================================================================
  // VIEW 8: FINANCIAL REPORTS (Income Statement, Balance Sheet, Trial Balance)
  // =========================================================================
  function renderReports(host) {
    var db = appState.db;
    var s = db.settings;
    var fromMs = null;
    var d = new Date();
    if (appState.reportsPeriod === 'TODAY') { d.setHours(0, 0, 0, 0); fromMs = d.getTime(); }
    else if (appState.reportsPeriod === 'MONTH') { fromMs = new Date(d.getFullYear(), d.getMonth(), 1).getTime(); }
    else if (appState.reportsPeriod === 'YEAR') { fromMs = new Date(d.getFullYear(), 0, 1).getTime(); }

    var html = '<div class="card"><div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:10px">' +
      '<div class="pills" style="margin:0">' +
        [['INCOME', 'قائمة الدخل والأرباح'], ['BALANCE', 'الميزانية العمومية'], ['TRIAL', 'ميزان المراجعة']].map(function (t) {
          return '<button class="pill ' + (appState.reportsTab === t[0] ? 'active' : '') + '" onclick="AlMizanApp.setRepTab(\'' + t[0] + '\')">' + t[1] + '</button>';
        }).join('') +
      '</div>' +
      '<div style="display:flex;gap:8px;align-items:center">' +
        (appState.reportsTab === 'INCOME' ? '<select style="width:150px" onchange="AlMizanApp.setRepPeriod(this.value)">' +
          '<option value="ALL"' + (appState.reportsPeriod === 'ALL' ? ' selected' : '') + '>كامل الفترة</option>' +
          '<option value="TODAY"' + (appState.reportsPeriod === 'TODAY' ? ' selected' : '') + '>اليوم فقط</option>' +
          '<option value="MONTH"' + (appState.reportsPeriod === 'MONTH' ? ' selected' : '') + '>هذا الشهر</option>' +
          '<option value="YEAR"' + (appState.reportsPeriod === 'YEAR' ? ' selected' : '') + '>هذه السنة</option></select>' : '') +
        '<button class="btn btn-sm btn-primary" onclick="AlMizanApp.printActiveReport()">🖨 طباعة التقرير</button>' +
      '</div></div></div>';

    var reportHtml = '';
    if (appState.reportsTab === 'INCOME') {
      var inc = E.computeIncomeStatement(db, fromMs, null);
      reportHtml = '<div class="card"><div class="card-head"><h3 class="card-title">📈 قائمة الدخل (الأرباح والخسائر)</h3><span class="badge ' + (inc.netProfit >= 0 ? 'b-profit' : 'b-loss') + '">هامش ' + E.formatNumber(inc.profitMarginPercent) + '%</span></div>' +
        '<table class="tbl"><tbody>' +
        '<tr><th colspan="2">الإيرادات</th></tr>' +
        inc.revenueItems.map(function (x) { return '<tr><td>' + esc(x.account.code + ' - ' + x.account.nameAr) + '</td><td class="c-profit"><b>' + esc(E.formatMoney(x.balance, s.baseCurrency)) + '</b></td></tr>'; }).join('') +
        '<tr><td><b>إجمالي الإيرادات</b></td><td class="c-profit"><b>' + esc(E.formatMoney(inc.totalRevenue, s.baseCurrency)) + '</b></td></tr>' +
        '<tr><th colspan="2">تكلفة البضاعة المباعة (COGS)</th></tr>' +
        inc.cogsItems.map(function (x) { return '<tr><td>' + esc(x.account.code + ' - ' + x.account.nameAr) + '</td><td class="c-loss">' + esc(E.formatMoney(x.balance, s.baseCurrency)) + '</td></tr>'; }).join('') +
        '<tr style="background:var(--emerald-soft)"><td><b>مجمل ربح المبيعات (Gross Profit)</b></td><td class="c-emerald"><b>' + esc(E.formatMoney(inc.grossProfit, s.baseCurrency)) + '</b></td></tr>' +
        '<tr><th colspan="2">المصاريف التشغيلية والالتزامات</th></tr>' +
        inc.expenseItems.map(function (x) { return '<tr><td>' + esc(x.account.code + ' - ' + x.account.nameAr) + '</td><td class="c-loss">− ' + esc(E.formatMoney(x.balance, s.baseCurrency)) + '</td></tr>'; }).join('') +
        '<tr><td><b>إجمالي المصاريف والالتزامات</b></td><td class="c-loss"><b>− ' + esc(E.formatMoney(inc.totalOperatingExpenses, s.baseCurrency)) + '</b></td></tr>' +
        '<tr style="background:var(--profit-bg);font-size:16px"><td><b>صافي الربح النهائي (Net Profit)</b></td><td class="' + (inc.netProfit >= 0 ? 'c-profit' : 'c-loss') + '"><b>' + esc(E.formatMoney(inc.netProfit, s.baseCurrency)) + '</b></td></tr>' +
        '</tbody></table></div>';
    } else if (appState.reportsTab === 'BALANCE') {
      var bs = E.computeBalanceSheet(db, null);
      reportHtml = '<div class="card"><div class="card-head"><h3 class="card-title">⚖ الميزانية العمومية</h3><span class="badge ' + (bs.isBalanced ? 'b-profit' : 'b-loss') + '">' + (bs.isBalanced ? 'الميزانية متوازنة 100% ✓' : 'يوجد فرق') + '</span></div>' +
        '<div class="grid-2"><div><h4>الأصول (' + esc(E.formatMoney(bs.totalAssets, s.baseCurrency)) + ')</h4><table class="tbl"><tbody>' +
        bs.assets.map(function (x) { return '<tr><td>' + esc(x.account.code + ' - ' + x.account.nameAr) + '</td><td><b>' + esc(E.formatMoney(x.balance, s.baseCurrency)) + '</b></td></tr>'; }).join('') +
        '</tbody></table></div><div><h4>الالتزامات وحقوق الملكية (' + esc(E.formatMoney(bs.totalLiabilitiesAndEquity, s.baseCurrency)) + ')</h4><table class="tbl"><tbody>' +
        bs.liabilities.map(function (x) { return '<tr><td>' + esc(x.account.code + ' - ' + x.account.nameAr) + '</td><td><b>' + esc(E.formatMoney(x.balance, s.baseCurrency)) + '</b></td></tr>'; }).join('') +
        bs.equity.map(function (x) { return '<tr><td>' + esc(x.account.code + ' - ' + x.account.nameAr) + '</td><td><b>' + esc(E.formatMoney(x.balance, s.baseCurrency)) + '</b></td></tr>'; }).join('') +
        '<tr><td><b>صافي أرباح الفترة</b></td><td class="' + (bs.netProfit >= 0 ? 'c-profit' : 'c-loss') + '"><b>' + esc(E.formatMoney(bs.netProfit, s.baseCurrency)) + '</b></td></tr>' +
        '</tbody></table></div></div></div>';
    } else {
      var tb = E.computeTrialBalance(db, null);
      reportHtml = '<div class="card"><div class="card-head"><h3 class="card-title">📑 ميزان المراجعة</h3><span class="badge ' + (tb.isBalanced ? 'b-profit' : 'b-loss') + '">' + (tb.isBalanced ? 'متوازن تماماً ✓' : 'غير متوازن') + '</span></div>' +
        '<div class="table-wrap"><table class="tbl"><thead><tr><th>الرمز</th><th>الحساب</th><th>مجموع مدين</th><th>مجموع دائن</th><th>رصيد مدين</th><th>رصيد دائن</th></tr></thead><tbody>' +
        tb.rows.map(function (r) {
          return '<tr><td><b>' + esc(r.account.code) + '</b></td><td>' + esc(r.account.nameAr) + '</td><td>' + esc(E.formatMoney(r.debitTurnover, s.baseCurrency)) + '</td><td>' + esc(E.formatMoney(r.creditTurnover, s.baseCurrency)) + '</td><td class="c-profit">' + (r.debitBalance > 0 ? esc(E.formatMoney(r.debitBalance, s.baseCurrency)) : '-') + '</td><td class="c-info">' + (r.creditBalance > 0 ? esc(E.formatMoney(r.creditBalance, s.baseCurrency)) : '-') + '</td></tr>';
        }).join('') +
        '<tr style="font-weight:900;background:var(--surface-alt)"><td colspan="2">الإجمالي</td><td>' + esc(E.formatMoney(tb.totalDebitTurnover, s.baseCurrency)) + '</td><td>' + esc(E.formatMoney(tb.totalCreditTurnover, s.baseCurrency)) + '</td><td class="c-profit">' + esc(E.formatMoney(tb.totalDebitBalance, s.baseCurrency)) + '</td><td class="c-info">' + esc(E.formatMoney(tb.totalCreditBalance, s.baseCurrency)) + '</td></tr>' +
        '</tbody></table></div></div>';
    }

    host.innerHTML = html + '<div id="activeReportBox">' + reportHtml + '</div>';
  }

  // =========================================================================
  // VIEW 9: INTEGRATED WINDOWS 7 PRINT BRIDGE & DATA SYNC HUB CONTROL CENTER
  // =========================================================================
  function renderBridgeCenter(host) {
    var b = appState.bridge;
    var pairPayload = E.encodePairingQr({
      shop: b.shopCode || 'almizan_shop',
      host: b.ip || '127.0.0.1',
      port: b.port || 9191,
      token: b.authToken || '',
      a4Printer: b.defaultA4Printer || '',
      tsplPrinter: b.defaultTsplPrinter || ''
    });

    var html = '<div class="grid-2">';
    // Card 1: Multi-Device Sync Data Center & Pairing QR
    html += '<div class="card"><div class="card-head"><h3 class="card-title">📡 مركز البيانات والمزامنة التلقائية (QR ربط الهواتف)</h3><span class="badge b-profit">يعمل محلياً بدون إنترنت ✓</span></div>' +
      '<div class="field"><label>عنوان الشبكة المحلية للربط من هواتف الأندرويد (UDP Auto-Discovery منفذ 9192):</label><div class="mono-box">http://' + esc(b.ip) + ':' + b.port + '</div></div>' +
      '<div style="display:flex;gap:16px;align-items:center;flex-wrap:wrap;margin:12px 0">' +
        '<div style="background:#fff;padding:10px;border-radius:12px;border:1px solid var(--border);text-align:center">' +
          '<canvas id="pairQrCanvas" width="210" height="210"></canvas>' +
          '<div style="font-size:11px;color:#0F172A;font-weight:800;margin-top:4px">امسحه من الأندرويد ← الإعدادات ← مسح QR للربط</div>' +
        '</div>' +
        '<div style="flex:1;min-width:210px">' +
          '<div class="field"><label>رمز المتجر النشط (Shop Code — يربط الهواتف بنفس قاعدة البيانات):</label>' +
            '<div style="display:flex;gap:6px"><select id="brShopSel">' +
              appState.shops.map(function (sh) { return '<option value="' + esc(sh) + '"' + (sh === b.shopCode ? ' selected' : '') + '>' + esc(sh) + '</option>'; }).join('') +
            '</select><button class="btn btn-sm btn-primary" onclick="AlMizanApp.switchShop(document.getElementById(\'brShopSel\').value)">تبديل</button></div>' +
          '</div>' +
          '<div class="field"><label>أو إنشاء / إدخال رمز متجر مخصص:</label><div style="display:flex;gap:6px"><input id="brNewShop" placeholder="مثال: almizan_shop"><button class="btn btn-sm btn-outline" onclick="AlMizanApp.switchShop(document.getElementById(\'brNewShop\').value)">تفعيل</button></div></div>' +
          '<div style="font-size:12px;color:var(--muted);margin-bottom:10px">الحركات المتزامنة: <b>' + appState.db.lastSeq + '</b> • النسخة الأساسية: <b>' + (appState.shopStats.hasSnapshot ? 'متوفرة ✓' : 'غير مرفوعة بعد') + '</b></div>' +
          '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
            '<button class="btn btn-sm btn-emerald" onclick="AlMizanApp.publishSnapshot()">☁ تحديث النسخة الأساسية للهواتف</button>' +
            '<button class="btn btn-sm btn-outline" onclick="AlMizanApp.forceSync()">🔄 سحب ومزامنة الآن</button>' +
          '</div>' +
        '</div>' +
      '</div>' +
      '<div class="alert-box alert-profit" style="margin:0;font-size:12px"><div><b>طريقة الربط خلال 10 ثوانٍ:</b> على كل هاتف أندرويد افتح <b>الإعدادات ← المزامنة الفورية ← مسح QR للربط</b> وامسح الرمز أعلاه، فيرتبط الهاتف تلقائياً بجسر الطباعة وبمركز البيانات والمزامنة اللحظية!</div></div>' +
    '</div>';

    // Card 2: Windows 7 Printers Control
    html += '<div class="card"><div class="card-head"><h3 class="card-title">🖨 إعدادات طابعات ويندوز 7 (A4 + باركود TSPL/Vector)</h3><button class="btn btn-sm btn-outline" onclick="AlMizanApp.refreshPrinters()">تحديث القائمة</button></div>' +
      '<div class="field"><label>طابعة الفواتير والتقارير (A4 ليزر / 600 DPI):</label><select id="brA4">' +
        (b.printers || []).map(function (pr) { return '<option value="' + esc(pr) + '"' + (pr === b.defaultA4Printer ? ' selected' : '') + '>' + esc(pr) + '</option>'; }).join('') +
      '</select></div>' +
      '<div class="field"><label>طابعة ملصقات الباركود الحرارية (TSPL / Xprinter / TSC):</label><select id="brTspl">' +
        (b.printers || []).map(function (pr) { return '<option value="' + esc(pr) + '"' + (pr === b.defaultTsplPrinter ? ' selected' : '') + '>' + esc(pr) + '</option>'; }).join('') +
      '</select></div>' +
      '<div class="field"><label>رمز الحماية الاختياري للواي فاي (Bridge Token):</label><input id="brToken" value="' + esc(b.authToken || '') + '" placeholder="اتركه فارغاً أو اكتب كلمة سر للربط"></div>' +
      '<label class="check-row"><input type="checkbox" id="brAutoOpen"' + (b.autoOpenApp !== false ? ' checked' : '') + '> فتح برنامج الميزان للحاسوب تلقائياً عند تشغيل الجسر</label>' +
      '<div style="display:flex;gap:8px;flex-wrap:wrap;margin-top:10px">' +
        '<button class="btn btn-primary" onclick="AlMizanApp.saveBridgePrinters()">💾 حفظ إعدادات الطابعات</button>' +
        '<button class="btn btn-info" onclick="AlMizanApp.bridgeTestA4()">🖨 تجربة A4</button>' +
        '<button class="btn btn-gold" onclick="AlMizanApp.bridgeTestTspl()">🏷 تجربة TSPL</button>' +
        '<button class="btn btn-danger" onclick="AlMizanApp.bridgeResetQueue()">🔧 إصلاح طابور طباعة ويندوز 7</button>' +
      '</div>' +
      '<div style="margin-top:12px;font-size:12px;color:var(--muted)">اسم الحاسوب: <b>' + esc(b.computerName || '-') + '</b> • مهام الطباعة المنفّذة: <b>' + (b.jobCount || 0) + '</b></div>' +
    '</div></div>';

    // Card 3: Live Print & Sync Log
    html += '<div class="card"><div class="card-head"><h3 class="card-title">📜 سجل الطباعة والمزامنة المباشر</h3><button class="btn btn-sm btn-outline" onclick="AlMizanApp.refreshPrinters()">تحديث السجل</button></div>' +
      '<div class="log-box">' + esc((b.logs || []).join('\n') || 'لا توجد أحداث مسجلة بعد.') + '</div></div>';

    host.innerHTML = html;
    setTimeout(function () {
      var qc = document.getElementById('pairQrCanvas');
      if (qc) P.drawQrToCanvas(qc, pairPayload, 210);
    }, 30);
  }

  // =========================================================================
  // VIEW 10: COMPREHENSIVE FULL SETTINGS (Defaults to ALL visible!)
  // =========================================================================
  function renderSettings(host) {
    var db = appState.db;
    var s = db.settings;
    var cats = E.ProductCategoryHelper.parseCategories(s.productCategoriesCsv);
    var tb = E.computeTrialBalance(db, null);
    var f = appState.settingsFilter;
    function show(sec) { return f === 'ALL' || f === sec; }

    var html = '<div class="card" style="position:sticky;top:64px;z-index:15;padding:10px 14px">' +
      '<div style="display:flex;justify-content:space-between;align-items:center;flex-wrap:wrap;gap:8px">' +
        '<div class="pills" style="margin:0">' +
          [['ALL', 'الكل (عرض شامل)'], ['COMPANY', 'الشركة والفاتورة و QR'], ['CATS', 'تصنيفات المنتجات'], ['PRINT', 'الطباعة والملصقات'], ['USERS', 'الأدمنية والمظهر'], ['BACKUP', 'النسخ والبيانات']].map(function (p) {
            return '<button class="pill ' + (f === p[0] ? 'active' : '') + '" onclick="AlMizanApp.openSettingsSection(\'' + p[0] + '\')">' + p[1] + '</button>';
          }).join('') +
        '</div>' +
        '<button class="btn btn-primary" onclick="AlMizanApp.saveAllSettings()">💾 حفظ ومزامنة كافة الإعدادات</button>' +
      '</div></div>';

    if (show('COMPANY')) {
      html += '<div class="card"><div class="card-head"><h3 class="card-title">🏢 بيانات الشركة والعملات ومعلومات وملاحظة الفاتورة</h3></div>' +
        '<div class="form-row">' +
          '<div class="field"><label>اسم الشركة / المحل</label><input id="stCompany" value="' + esc(s.companyName) + '"></div>' +
          '<div class="field"><label>النشاط التجاري</label><input id="stActivity" value="' + esc(s.businessActivity) + '"></div>' +
          '<div class="field"><label>رقم الهاتف</label><input id="stPhone" value="' + esc(s.phone) + '"></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field"><label>العنوان</label><input id="stAddress" value="' + esc(s.address) + '"></div>' +
          '<div class="field"><label>الرقم الضريبي (اختياري)</label><input id="stTaxNum" value="' + esc(s.taxNumber) + '"></div>' +
          '<div class="field"><label>عنوان فاتورة المبيعات</label><input id="stInvTitle" value="' + esc(s.invoiceTitleSale) + '"></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field"><label>العملة الأساسية</label><select id="stBaseCur"><option value="IQD"' + (s.baseCurrency === 'IQD' ? ' selected' : '') + '>IQD</option><option value="USD"' + (s.baseCurrency === 'USD' ? ' selected' : '') + '>USD</option></select></div>' +
          '<div class="field"><label>العملة الثانوية</label><select id="stSecCur"><option value="USD"' + (s.secondaryCurrency === 'USD' ? ' selected' : '') + '>USD</option><option value="IQD"' + (s.secondaryCurrency === 'IQD' ? ' selected' : '') + '>IQD</option></select></div>' +
          '<div class="field"><label>سعر الصرف (1$ = د.ع)</label><input id="stRate" type="number" step="any" value="' + s.exchangeRate + '"></div>' +
          '<div class="field"><label>الضريبة الافتراضية (%)</label><input id="stTaxRate" type="number" step="any" value="' + s.defaultTaxRate + '"></div>' +
        '</div>' +
        '<div class="field"><label>الملاحظة الافتراضية على الفاتورة (تُدرج تلقائياً على الفواتير والطباعة):</label><textarea id="stDefNote" rows="2" placeholder="مثال: البضاعة لا ترد بعد الاستلام...">' + esc(s.invoiceDefaultNote || '') + '</textarea></div>' +
        '<div class="field"><label>تذييل الفاتورة الثابت (Footer):</label><input id="stFooter" value="' + esc(s.invoiceFooter || '') + '"></div>' +
        '<div class="grid-3">' +
          '<label class="check-row"><input type="checkbox" id="stShowTier"' + (s.invoiceShowPriceTier ? ' checked' : '') + '> إظهار نظام التسعير (جملة/مفرد)</label>' +
          '<label class="check-row"><input type="checkbox" id="stShowUnit"' + (s.invoiceShowItemUnit ? ' checked' : '') + '> إظهار وحدة الكمية</label>' +
          '<label class="check-row"><input type="checkbox" id="stShowNotes"' + (s.invoiceShowNotes ? ' checked' : '') + '> إظهار مربع الملاحظات</label>' +
          '<label class="check-row"><input type="checkbox" id="stShowRem"' + (s.invoiceShowRemaining ? ' checked' : '') + '> إظهار المتبقي (الذمة)</label>' +
          '<label class="check-row"><input type="checkbox" id="stShowSig"' + (s.invoiceShowSignatureLine ? ' checked' : '') + '> إظهار حقول التوقيع والختم</label>' +
          '<label class="check-row"><input type="checkbox" id="stShowTaxNum"' + (s.invoiceShowTaxNumber ? ' checked' : '') + '> إظهار الرقم الضريبي</label>' +
        '</div>' +
        '<hr style="border:none;border-top:1px solid var(--border);margin:12px 0">' +
        '<div class="form-row">' +
          '<div class="field"><label>اسم QR الأول (التلغرام)</label><input id="stQr1Lbl" value="' + esc(s.qrChannelLabel) + '"></div>' +
          '<div class="field" style="flex:2 1 240px"><label>رابط قناة التلغرام (@channel أو رابط)</label><input id="stQr1Url" value="' + esc(s.qrChannelUrl) + '"></div>' +
          '<div class="field"><label>&nbsp;</label><label class="check-row"><input type="checkbox" id="stShowQr1"' + (s.showQrOnInvoices ? ' checked' : '') + '> إظهار QR الأول</label></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field"><label>اسم QR الثاني (في الفاتورة فقط)</label><input id="stQr2Lbl" value="' + esc(s.qrSecondaryLabel) + '"></div>' +
          '<div class="field" style="flex:2 1 240px"><label>رابط QR الثاني (واتساب/موقع/انستغرام)</label><input id="stQr2Url" value="' + esc(s.qrSecondaryUrl) + '"></div>' +
          '<div class="field"><label>&nbsp;</label><label class="check-row"><input type="checkbox" id="stShowQr2"' + (s.showSecondaryQrOnInvoices ? ' checked' : '') + '> إظهار QR الثاني</label></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field"><label>حجم رمزي QR على الفاتورة (44–96 pt)</label><input id="stQrSize" type="number" min="44" max="96" value="' + s.invoiceQrSizePt + '"></div>' +
          '<div class="field"><label>حجم خط الفاتورة (0.85–1.35)</label><input id="stFontScale" type="number" step="0.05" min="0.85" max="1.35" value="' + s.invoiceFontScale + '"></div>' +
          '<div class="field"><label>هوامش الفاتورة (16–44 pt)</label><input id="stMargin" type="number" min="16" max="44" value="' + s.invoiceMarginPt + '"></div>' +
          '<div class="field"><label>عدد النسخ الافتراضي</label><input id="stCopies" type="number" min="1" max="20" value="' + s.invoiceCopiesDefault + '"></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field" style="flex:2"><label>حجم خط وصف المحل والعنوان بالفاتورة (<span id="stHeaderSubFontVal">' + Math.round((s.invoiceHeaderSubFontScale || 1.35) * 100) + '%</span>)</label>' +
            '<input id="stHeaderSubFontScale" type="range" min="85" max="200" step="5" value="' + Math.round((s.invoiceHeaderSubFontScale || 1.35) * 100) + '" oninput="document.getElementById(\'stHeaderSubFontVal\').textContent=this.value+\'%\'"></div>' +
        '</div></div>';
    }

    if (show('CATS')) {
      html += '<div class="card"><div class="card-head"><h3 class="card-title">🏷 إدارة تصنيفات المنتجات (إضافة وحذف ومزامنة)</h3><span class="badge b-info">' + cats.length + ' تصنيف</span></div>' +
        '<div style="display:flex;gap:8px;margin-bottom:12px"><input id="stNewCatInput" placeholder="اكتب اسم تصنيف جديد (مثال: كماليات، أجهزة طبية...)"><button class="btn btn-primary" style="white-space:nowrap" onclick="AlMizanApp.addProductCategoryFromSettings()">+ إضافة تصنيف</button></div>' +
        '<div style="display:flex;flex-wrap:wrap;gap:8px">';
      cats.forEach(function (cat) {
        var cnt = db.products.filter(function (p) { return p.category === cat; }).length;
        html += '<div style="display:inline-flex;align-items:center;gap:8px;padding:7px 12px;border-radius:12px;background:var(--surface-alt);border:1px solid var(--border)">' +
          '<b>' + esc(cat) + '</b> <span class="badge b-muted">' + cnt + '</span>' +
          (cat !== 'عام' ? '<button class="btn btn-sm btn-danger" style="padding:2px 7px" onclick="AlMizanApp.deleteProductCategory(\'' + esc(cat) + '\')">✕</button>' : '<span class="c-muted" style="font-size:11px">(افتراضي)</span>') +
        '</div>';
      });
      html += '</div></div>';
    }

    if (show('PRINT')) {
      html += '<div class="card"><div class="card-head"><h3 class="card-title">🖨 خوارزمية طباعة الملصقات الحرارية (TSPL ⇄ PDF متجهي) وإعدادات A4</h3><button class="btn btn-sm btn-soft" onclick="AlMizanApp.go(\'bridge\')">فتح مركز الطابعات والجسر</button></div>' +
        '<div class="form-row">' +
          '<div class="field"><label>خوارزمية طباعة ملصقات الباركود</label><select id="stLabelAlgo">' +
            '<option value="TSPL"' + (E.LabelPrintAlgorithm.normalize(s.labelPrintAlgorithm) === 'TSPL' ? ' selected' : '') + '>أوامر TSPL الحرارية المباشرة (RAW)</option>' +
            '<option value="VECTOR_PDF"' + (E.LabelPrintAlgorithm.normalize(s.labelPrintAlgorithm) === 'VECTOR_PDF' ? ' selected' : '') + '>PDF متجهي عالي الدقة (Vector PDF)</option>' +
          '</select></div>' +
          '<div class="field"><label>عرض الملصق (mm)</label><input id="stLblW" type="number" value="' + s.labelWidthMm + '"></div>' +
          '<div class="field"><label>طول الملصق (mm)</label><input id="stLblH" type="number" value="' + s.labelHeightMm + '"></div>' +
          '<div class="field"><label>الفراغ (mm)</label><input id="stLblGap" type="number" value="' + s.labelGapMm + '"></div>' +
          '<div class="field"><label>الكثافة (1–15)</label><input id="stLblDen" type="number" value="' + s.labelDensity + '"></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field" style="flex:2"><label>حجم النص الافتراضي على ملصق الباركود (<span id="stLblTextScaleVal">' + Math.round((s.labelTextScale || 1.0) * 100) + '%</span>)</label>' +
            '<input id="stLblTextScale" type="range" min="65" max="160" step="5" value="' + Math.round((s.labelTextScale || 1.0) * 100) + '" oninput="document.getElementById(\'stLblTextScaleVal\').textContent=this.value+\'%\'"></div>' +
          '<div class="field"><label>دقة طباعة A4 عبر الجسر (DPI)</label><select id="stDpi"><option value="300"' + (s.bridgePrintDpi === 300 ? ' selected' : '') + '>300 DPI</option><option value="600"' + (s.bridgePrintDpi === 600 ? ' selected' : '') + '>600 DPI (ليزر فائق الدقة)</option></select></div>' +
        '</div>' +
        '<div class="form-row">' +
          '<div class="field"><label class="check-row"><input type="checkbox" id="stMono"' + (s.bridgeMonochromeOnly ? ' checked' : '') + '> طباعة الجسر بالأبيض والأسود فقط (للطابعات الليزرية)</label></div>' +
          '<div class="field"><label class="check-row"><input type="checkbox" id="stArchive"' + (s.bridgeArchivePdf ? ' checked' : '') + '> أرشفة نسخة PDF على الحاسوب</label></div>' +
        '</div></div>';
    }

    if (show('USERS')) {
      html += '<div class="card"><div class="card-head"><h3 class="card-title">👤 إدارة الأدمنية والمستخدمين والمظهر</h3><button class="btn btn-sm btn-primary" onclick="AlMizanApp.openUserModal(null)">+ إضافة أدمن / مستخدم</button></div>' +
        '<label class="check-row"><input type="checkbox" id="stDark"' + (s.darkMode ? ' checked' : '') + ' onchange="AlMizanApp.toggleDark(this.checked)"> تفعيل الوضع الليلي (Dark Mode)</label>' +
        '<div class="table-wrap" style="margin-top:8px"><table class="tbl"><thead><tr><th>الاسم الكامل</th><th>اسم المستخدم</th><th>الصلاحية</th><th>إجراء</th></tr></thead><tbody>' +
        db.users.map(function (u) {
          return '<tr><td><b>' + esc(u.fullName) + '</b></td><td>' + esc(u.username) + '</td><td><span class="badge b-info">' + esc(E.UserRole.labelAr(u.role)) + '</span></td>' +
            '<td>' + (db.users.length > 1 ? '<button class="btn btn-sm btn-danger" onclick="AlMizanApp.deleteUser(\'' + esc(u.username) + '\')">حذف</button>' : '<span class="c-muted">أساسي</span>') + '</td></tr>';
        }).join('') + '</tbody></table></div></div>';
    }

    if (show('BACKUP')) {
      html += '<div class="card"><div class="card-head"><h3 class="card-title">💾 النسخ الاحتياطي وفحص سلامة البيانات (متوافق 100% مع الأندرويد)</h3><span class="badge ' + (tb.isBalanced ? 'b-profit' : 'b-loss') + '">' + (tb.isBalanced ? 'القيد المزدوج متوازن ✓' : 'راجع الميزان') + '</span></div>' +
        '<div class="strip">' +
          '<div class="strip-cell"><div class="strip-lbl">الفواتير</div><div class="strip-val">' + db.invoices.length + '</div></div>' +
          '<div class="strip-cell"><div class="strip-lbl">المنتجات</div><div class="strip-val">' + db.products.length + '</div></div>' +
          '<div class="strip-cell"><div class="strip-lbl">الجهات والعملاء</div><div class="strip-val">' + db.contacts.length + '</div></div>' +
        '</div>' +
        '<div style="display:flex;gap:8px;flex-wrap:wrap">' +
          '<button class="btn btn-primary" onclick="AlMizanApp.exportBackupJson()">⬇ تصدير نسخة احتياطية JSON</button>' +
          '<label class="btn btn-info" style="cursor:pointer">⬆ استعادة نسخة JSON (من الحاسوب أو الأندرويد)<input type="file" accept=".json,application/json" style="display:none" onchange="AlMizanApp.importBackupFile(this.files[0])"></label>' +
          '<button class="btn btn-emerald" onclick="AlMizanApp.publishSnapshot()">☁ تحديث نسخة المزامنة للهواتف</button>' +
          '<button class="btn btn-danger" onclick="AlMizanApp.confirmResetShop()">🗑 تصفير بيانات المتجر والبدء بنظافة</button>' +
        '</div></div>';
    }

    host.innerHTML = html;
  }

  // =========================================================================
  // GLOBAL ACTION API (Called by UI buttons & modals)
  // =========================================================================
  window.AlMizanApp = {
    go: navigate,
    closeModal: closeModal,
    openPos: openPos,
    closePos: function () { appState.posState = null; renderCurrentView(); },
    openFinanceTab: function (tab) { appState.financeTab = tab; navigate('finance'); },
    openContactsTab: function (tab) { appState.contactsTab = tab; navigate('contacts'); },
    openSettingsSection: function (sec) { appState.settingsFilter = sec; navigate('settings'); },
    setDashChart: function (t) { appState.dashboardChartTab = t; renderCurrentView(); },
    setInvFilter: function (f) { appState.invoiceFilter = f; renderCurrentView(); },
    setInvSearch: function (v) { appState.invoiceSearch = v; renderCurrentView(); },
    setInvCat: function (c) { appState.inventoryCat = c; renderCurrentView(); },
    setInvSearchProd: function (v) { appState.inventorySearch = v; renderCurrentView(); },
    setExpFilter: function (f) { appState.expenseFilter = f; renderCurrentView(); },
    setAdvSubTab: function (t) { appState.advancedSubTab = t; renderCurrentView(); },
    setContactsSearch: function (v) { appState.contactsSearch = v; renderCurrentView(); },
    setInstTab: function (t) { appState.installmentsTab = t; renderCurrentView(); },
    setRepTab: function (t) { appState.reportsTab = t; renderCurrentView(); },
    setRepPeriod: function (p) { appState.reportsPeriod = p; renderCurrentView(); },
    openManageCategoriesShortcut: function () { appState.settingsFilter = 'CATS'; navigate('settings'); },

    // POS Actions
    posSet: function (k, v) { if (appState.posState) { appState.posState[k] = v; renderCurrentView(); } },
    posSetQuiet: function (k, v) { if (appState.posState) { appState.posState[k] = v; } },
    posSearch: function (v) { if (appState.posState) { appState.posState.searchQuery = v; renderCurrentView(); var i = document.getElementById('posSearchBox'); if (i) { i.focus(); i.setSelectionRange(v.length, v.length); } } },
    posEnterBarcode: function () {
      var ps = appState.posState;
      if (!ps) return;
      var q = ps.searchQuery.trim().toLowerCase();
      if (!q) return;
      var exact = appState.db.products.find(function (p) { return String(p.sku || '').trim().toLowerCase() === q; }) ||
                  appState.db.products.find(function (p) { return String(p.name || '').toLowerCase().indexOf(q) !== -1; });
      if (exact) {
        ps.searchQuery = '';
        posAddProduct(exact, 1);
        toast('تمت إضافة: ' + exact.name);
        setTimeout(function () { var i = document.getElementById('posSearchBox'); if (i) i.focus(); }, 30);
      } else {
        toast('لم يتم العثور على صنف بهذا الباركود', true);
      }
    },
    posAdd: function (prodId, qty) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      if (p) posAddProduct(p, qty);
    },
    posSetQty: function (idx, qty) {
      var ps = appState.posState;
      if (!ps || !ps.items[idx]) return;
      if (qty <= 0) ps.items.splice(idx, 1);
      else {
        ps.items[idx].quantity = E.round2(qty);
        var prod = appState.db.products.find(function (p) { return p.id === ps.items[idx].productId; });
        ps.items[idx].quantityDisplay = prod && E.UnitPackHelper.hasPackaging(prod) ? E.UnitPackHelper.formatMixedQuantityAr(qty, prod) : '';
      }
      renderCurrentView();
    },
    posSetPrice: function (idx, price) {
      var ps = appState.posState;
      if (!ps || !ps.items[idx]) return;
      ps.items[idx].unitPrice = Math.max(0, Number(price) || 0);
      renderCurrentView();
    },
    posRemoveItem: function (idx) { if (appState.posState) { appState.posState.items.splice(idx, 1); renderCurrentView(); } },
    posChangeTier: function (tier) {
      var ps = appState.posState;
      if (!ps) return;
      ps.priceTier = tier;
      ps.items.forEach(function (it) {
        var prod = appState.db.products.find(function (p) { return p.id === it.productId; });
        if (prod) it.unitPrice = posResolvePrice(prod, ps);
      });
      renderCurrentView();
    },
    posChangeCurrency: function (cur) {
      var ps = appState.posState;
      if (!ps) return;
      ps.currency = cur;
      ps.items.forEach(function (it) {
        var prod = appState.db.products.find(function (p) { return p.id === it.productId; });
        if (prod) it.unitPrice = posResolvePrice(prod, ps);
      });
      renderCurrentView();
    },
    openMixedQtyModal: function (prodId, existingIdx) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      if (!p) return;
      var curBase = (existingIdx >= 0 && appState.posState && appState.posState.items[existingIdx]) ? appState.posState.items[existingIdx].quantity : 0;
      var dec = E.UnitPackHelper.decomposeBaseQuantity(curBase, p);
      var lf = E.UnitPackHelper.effectiveLargeFactor(p);
      var mf = E.UnitPackHelper.effectiveMidFactor(p);
      var body = '<div style="margin-bottom:10px;font-weight:700;color:var(--emerald-primary)">' + esc(E.UnitPackHelper.formatUnitHierarchyAr(p)) + '</div><div class="form-row">' +
        (lf > 1 ? '<div class="field"><label>' + esc(p.largeUnitName) + ' (×' + E.formatNumber(lf) + ')</label><input id="mqLarge" type="number" min="0" value="' + dec.large + '"></div>' : '<input id="mqLarge" type="hidden" value="0">') +
        (mf > 1 ? '<div class="field"><label>' + esc(p.midUnitName) + ' (×' + E.formatNumber(mf) + ')</label><input id="mqMid" type="number" min="0" value="' + dec.mid + '"></div>' : '<input id="mqMid" type="hidden" value="0">') +
        '<div class="field"><label>' + esc(p.unit || 'قطعة') + '</label><input id="mqBase" type="number" step="any" min="0" value="' + dec.base + '"></div>' +
      '</div>';
      openModal('إدخال كمية مختلطة — ' + p.name, body,
        '<button class="btn btn-primary" onclick="AlMizanApp.applyMixedQty(' + p.id + ', ' + existingIdx + ')">تأكيد الكمية</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    applyMixedQty: function (prodId, existingIdx) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      if (!p || !appState.posState) return;
      var l = Number(document.getElementById('mqLarge').value) || 0;
      var m = Number(document.getElementById('mqMid').value) || 0;
      var b = Number(document.getElementById('mqBase').value) || 0;
      var totalBase = E.UnitPackHelper.composeBaseQuantity(l, m, b, p);
      closeModal();
      if (totalBase <= 0) return;
      if (existingIdx >= 0 && appState.posState.items[existingIdx]) {
        appState.posState.items[existingIdx].quantity = totalBase;
        appState.posState.items[existingIdx].quantityDisplay = E.UnitPackHelper.formatMixedQuantityAr(totalBase, p);
        renderCurrentView();
      } else {
        posAddProduct(p, totalBase);
      }
    },
    openPosCustomLine: function () {
      var body = '<div class="field"><label>اسم الصنف / الخدمة *</label><input id="clName"></div>' +
        '<div class="form-row"><div class="field"><label>الكمية</label><input id="clQty" type="number" step="any" value="1"></div>' +
        '<div class="field"><label>السعر</label><input id="clPrice" type="number" step="any" value="0"></div>' +
        '<div class="field"><label>الوحدة</label><input id="clUnit" value="قطعة"></div></div>';
      openModal('إضافة بند حر للفاتورة', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.addPosCustomLine()">إضافة</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    addPosCustomLine: function () {
      var name = document.getElementById('clName').value.trim();
      var qty = Number(document.getElementById('clQty').value) || 0;
      var price = Number(document.getElementById('clPrice').value) || 0;
      var unit = document.getElementById('clUnit').value.trim() || 'قطعة';
      if (!name || qty <= 0) return;
      appState.posState.items.push({ productId: null, productSku: '', productName: name, unit: unit, quantity: qty, unitPrice: price, costPriceBase: 0, quantityDisplay: '' });
      closeModal();
      renderCurrentView();
    },
    openQuickContactForPos: function () {
      var t = (appState.posState && appState.posState.type === 'SALE') ? 'CUSTOMER' : 'IMPORTER';
      AlMizanApp.openContactModal(null, t, true);
    },
    submitPosInvoice: submitPosInvoice,
    openInvoiceDetail: openInvoiceDetail,
    printInvoiceBridge: printInvoiceViaBridge,
    printInvoiceBrowser: printInvoiceBrowser,

    openEditInvoiceNote: function (invoiceId) {
      var inv = appState.db.invoices.find(function (x) { return x.id === invoiceId; });
      if (!inv) return;
      var body = '<div class="field"><label>ملاحظة الفاتورة #' + esc(inv.invoiceNumber) + '</label><textarea id="editInvNoteTxt" rows="4">' + esc(inv.notes || '') + '</textarea></div>' +
        (appState.db.settings.invoiceDefaultNote ? '<button class="btn btn-sm btn-soft" type="button" onclick="document.getElementById(\'editInvNoteTxt\').value=AlMizanApp.getDefaultNote()">إدراج الملاحظة الافتراضية</button>' : '');
      openModal('تعديل ملاحظة الفاتورة', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.saveInvoiceNote(' + inv.id + ')">حفظ ومزامنة الملاحظة</button><button class="btn btn-outline" onclick="AlMizanApp.openInvoiceDetail(' + inv.id + ')">رجوع</button>', false);
    },
    getDefaultNote: function () { return appState.db.settings.invoiceDefaultNote || ''; },
    saveInvoiceNote: function (invoiceId) {
      var inv = appState.db.invoices.find(function (x) { return x.id === invoiceId; });
      if (!inv) return;
      var txt = document.getElementById('editInvNoteTxt').value.trim();
      commitSyncOp(E.SyncOpType.INVOICE_NOTES_UPDATE, { invoiceNumber: inv.invoiceNumber, notes: txt }, function () {
        toast('تم تحديث ومزامنة ملاحظة الفاتورة ✓');
        renderCurrentView();
        openInvoiceDetail(inv.id);
      });
    },
    openPayInvoiceModal: function (invoiceId) {
      var inv = appState.db.invoices.find(function (x) { return x.id === invoiceId; });
      if (!inv) return;
      var cashAccs = appState.db.accounts.filter(function (a) { return a.code === '1101' || a.code === '1102' || a.code === '1103'; });
      var body = '<div class="field"><label>المبلغ المدفوع (' + esc(inv.currency) + ')</label><input id="piAmt" type="number" step="any" value="' + inv.remainingAmount + '"></div>' +
        '<div class="field"><label>الصندوق / البنك</label><select id="piCash">' +
          cashAccs.map(function (a) { return '<option value="' + esc(a.code) + '">' + esc(a.nameAr) + '</option>'; }).join('') +
        '</select></div>';
      openModal('تسديد دفعة فاتورة #' + inv.invoiceNumber, body,
        '<button class="btn btn-profit" onclick="AlMizanApp.confirmPayInvoice(' + inv.id + ')">تأكيد التسديد</button><button class="btn btn-outline" onclick="AlMizanApp.openInvoiceDetail(' + inv.id + ')">رجوع</button>', false);
    },
    confirmPayInvoice: function (invoiceId) {
      var inv = appState.db.invoices.find(function (x) { return x.id === invoiceId; });
      if (!inv) return;
      var amt = Number(document.getElementById('piAmt').value) || 0;
      var cashCode = document.getElementById('piCash').value || '1101';
      if (amt <= 0) return;
      var vType = inv.type === 'SALE' ? 'RECEIPT' : 'PAYMENT';
      var contact = inv.contactId ? appState.db.contacts.find(function (c) { return c.id === inv.contactId; }) : null;
      commitSyncOp(E.SyncOpType.VOUCHER_CREATE, {
        voucherNumber: E.nextUniqueNumber(vType === 'RECEIPT' ? 'RV' : 'PV', appState.db.vouchers, 'voucherNumber'),
        type: vType,
        dateMillis: Date.now(),
        hasContact: Boolean(contact),
        contactName: contact ? contact.name : inv.contactName,
        contactType: contact ? contact.type : (inv.type === 'SALE' ? 'CUSTOMER' : 'SUPPLIER'),
        invoiceNumber: inv.invoiceNumber,
        installmentNumber: null,
        cashAccountCode: cashCode,
        counterAccountCode: inv.type === 'SALE' ? '1110' : '2101',
        amount: amt,
        currency: inv.currency,
        exchangeRate: inv.exchangeRate || appState.db.settings.exchangeRate,
        description: 'تسديد دفعة فاتورة ' + inv.invoiceNumber,
        createdBy: getActiveActor()
      }, function () {
        toast('تم تسديد الدفعة ومزامنتها ✓');
        renderCurrentView();
        openInvoiceDetail(inv.id);
      });
    },
    voidInvoiceConfirm: function (invoiceId) {
      var inv = appState.db.invoices.find(function (x) { return x.id === invoiceId; });
      if (!inv || !confirm('هل تريد إلغاء الفاتورة #' + inv.invoiceNumber + '؟ سيتم إنشاء قيد عكسي وإرجاع المخزون تلقائياً.')) return;
      commitSyncOp(E.SyncOpType.INVOICE_VOID, { invoiceNumber: inv.invoiceNumber, createdBy: getActiveActor() }, function () {
        toast('تم إلغاء الفاتورة وإنشاء القيد العكسي ✓');
        closeModal();
        renderCurrentView();
      });
    },

    // Product Actions
    openProductModal: openProductModal,
    previewPmBarcode: function () {
      var c = document.getElementById('pmBcCanvas');
      var sku = document.getElementById('pmSku');
      if (c && sku) P.drawCode128ToCanvas(c, sku.value || 'ALM-000101', 320, 58);
    },
    genPmBarcode: function () {
      var inp = document.getElementById('pmSku');
      if (inp) { inp.value = E.generateNextSerialBarcode(appState.db.products.map(function (x) { return x.sku; })); AlMizanApp.previewPmBarcode(); }
    },
    pmConvertUsd: function () {
      var usd = Number(document.getElementById('pmImportUsd').value) || 0;
      if (usd > 0) {
        var costEl = document.getElementById('pmCost');
        if (costEl) costEl.value = E.round2(usd * (appState.db.settings.exchangeRate || 1500));
      }
    },
    applyPackPreset: function (idx) {
      var pr = E.UnitPackHelper.presets[idx];
      if (!pr) return;
      document.getElementById('pmUnit').value = pr.baseUnit;
      document.getElementById('pmMidName').value = pr.midUnitName;
      document.getElementById('pmMidFactor').value = pr.midUnitFactor;
      document.getElementById('pmLargeName').value = pr.largeUnitName;
      document.getElementById('pmLargeMid').value = pr.largeContainsMid;
      document.getElementById('pmLargeFactor').value = pr.largeUnitFactor;
    },
    quickAddCategoryFromProduct: function () {
      var name = prompt('أدخل اسم التصنيف الجديد:');
      if (!name || !name.trim()) return;
      var nextCsv = E.ProductCategoryHelper.addCategory(appState.db.settings.productCategoriesCsv, name.trim());
      var nextSettings = Object.assign({}, appState.db.settings, { productCategoriesCsv: nextCsv });
      commitSyncOp(E.SyncOpType.SETTINGS_UPDATE, E.buildSharedSettingsPayload(nextSettings), function () {
        var sel = document.getElementById('pmCat');
        if (sel) {
          var opt = document.createElement('option');
          opt.value = name.trim(); opt.textContent = name.trim(); opt.selected = true;
          sel.appendChild(opt);
        }
        toast('تمت إضافة التصنيف «' + name.trim() + '» ✓');
      });
    },
    saveProductFromModal: function (productId) {
      var name = document.getElementById('pmName').value.trim();
      if (!name) { toast('يرجى إدخال اسم المنتج', true); return; }
      var existing = productId ? appState.db.products.find(function (x) { return x.id === productId; }) : null;
      var newStock = Number(document.getElementById('pmStock').value) || 0;
      var stockDelta = existing ? E.round2(newStock - (existing.stockQuantity || 0)) : 0;
      var midF = Number(document.getElementById('pmMidFactor').value) || 0;
      var lgMid = Number(document.getElementById('pmLargeMid').value) || 0;
      var lgF = Number(document.getElementById('pmLargeFactor').value) || 0;
      if (midF > 1 && lgMid > 0) lgF = E.round2(midF * lgMid);

      var payload = {
        isNew: !existing,
        previousSku: existing ? (existing.sku || '') : '',
        previousName: existing ? (existing.name || '') : '',
        sku: document.getElementById('pmSku').value.trim(),
        name: name,
        category: document.getElementById('pmCat').value || 'عام',
        unit: document.getElementById('pmUnit').value.trim() || 'قطعة',
        purchasePrice: Number(document.getElementById('pmCost').value) || 0,
        wholesalePrice: Number(document.getElementById('pmWholesale').value) || 0,
        salePrice: Number(document.getElementById('pmSale').value) || 0,
        importerName: document.getElementById('pmImporter').value || '',
        importCostUsd: Number(document.getElementById('pmImportUsd').value) || 0,
        openingStock: existing ? 0 : newStock,
        stockDelta: stockDelta,
        minStockLevel: Number(document.getElementById('pmMinStock').value) || 5,
        midUnitName: document.getElementById('pmMidName').value.trim(),
        midUnitFactor: midF,
        largeUnitName: document.getElementById('pmLargeName').value.trim(),
        largeUnitFactor: lgF,
        largeUnitContainsMid: lgMid,
        isActive: true
      };
      commitSyncOp(E.SyncOpType.PRODUCT_UPSERT, payload, function () {
        toast('تم حفظ ومزامنة المنتج «' + name + '» ✓');
        closeModal();
        renderCurrentView();
      });
    },
    openStockAdjustModal: function (prodId) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      if (!p) return;
      var body = '<div style="margin-bottom:10px">الكمية الحالية: <b>' + esc(E.UnitPackHelper.formatMixedQuantityAr(p.stockQuantity, p)) + '</b></div>' +
        '<div class="field"><label>التعديل (+ للزيادة أو - للنقص بالوحدة الأساسية)</label><input id="saDelta" type="number" step="any" placeholder="مثال: 10 أو -2"></div>' +
        '<div class="field"><label>السبب / الملاحظة</label><input id="saNote" placeholder="جرد مخزني / تلف / إضافة..."></div>';
      openModal('تسوية كمية المخزون — ' + p.name, body,
        '<button class="btn btn-primary" onclick="AlMizanApp.confirmStockAdjust(' + p.id + ')">ترحيل التسوية</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    confirmStockAdjust: function (prodId) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      var delta = Number(document.getElementById('saDelta').value) || 0;
      if (!p || Math.abs(delta) < 0.0001) return;
      commitSyncOp(E.SyncOpType.STOCK_ADJUST, {
        productSku: p.sku || '',
        productName: p.name,
        quantityDelta: delta,
        notes: document.getElementById('saNote').value.trim(),
        createdBy: getActiveActor()
      }, function () {
        toast('تمت التسوية المخزنية ومزامنتها ✓');
        closeModal();
        renderCurrentView();
      });
    },
    openLabelPrintModal: openLabelPrintModal,
    setLabelTextScalePreset: function (prodId, pct) {
      var el = document.getElementById('lpTextScale');
      if (el) el.value = String(pct);
      AlMizanApp.updateLabelPreview(prodId);
    },
    updateLabelPreview: function (prodId) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      var s = appState.db.settings;
      if (!p) return;
      var wMm = Math.max(20, Math.min(110, Number((document.getElementById('lpW') || {}).value) || s.labelWidthMm || 50));
      var hMm = Math.max(15, Math.min(100, Number((document.getElementById('lpH') || {}).value) || s.labelHeightMm || 30));
      var scalePct = Math.max(65, Math.min(160, Number((document.getElementById('lpTextScale') || {}).value) || 100));
      var scaleLbl = document.getElementById('lpTextScaleVal');
      if (scaleLbl) scaleLbl.textContent = scalePct + '%';
      var showCompany = Boolean((document.getElementById('lpShowCompany') || {}).checked);
      var showPrice = Boolean((document.getElementById('lpShowPrice') || {}).checked);
      var tierWrap = document.getElementById('lpPriceTierWrap');
      if (tierWrap) tierWrap.style.display = showPrice ? 'block' : 'none';
      var tierEl = document.getElementById('lpPriceTier');
      var tier = tierEl ? tierEl.value : 'RETAIL';
      var priceTxt = showPrice ? E.formatMoney(tier === 'WHOLESALE' ? (p.wholesalePrice || p.salePrice) : p.salePrice, s.baseCurrency) : '';
      var c = document.getElementById('lpPreviewCanvas');
      if (c) {
        P.renderLabelPreviewToCanvas(c, {
          widthMm: wMm,
          heightMm: hMm,
          companyName: s.companyName,
          productName: p.name,
          sku: p.sku || 'ALM-000101',
          priceText: priceTxt,
          showCompany: showCompany,
          showPrice: showPrice,
          textScale: scalePct / 100
        });
      }
    },
    saveDefaultLabelPrefsFromModal: function () {
      var s = Object.assign({}, appState.db.settings);
      s.labelPrintAlgorithm = E.LabelPrintAlgorithm.normalize((document.getElementById('lpAlgo') || {}).value || s.labelPrintAlgorithm);
      s.labelWidthMm = Math.max(20, Math.min(110, Number((document.getElementById('lpW') || {}).value) || s.labelWidthMm || 50));
      s.labelHeightMm = Math.max(15, Math.min(100, Number((document.getElementById('lpH') || {}).value) || s.labelHeightMm || 30));
      s.labelGapMm = Math.max(1, Math.min(10, Number((document.getElementById('lpGap') || {}).value) || s.labelGapMm || 2));
      var pct = Math.max(65, Math.min(160, Number((document.getElementById('lpTextScale') || {}).value) || 100));
      s.labelTextScale = pct / 100;
      commitSyncOp(E.SyncOpType.SETTINGS_UPDATE, E.buildSharedSettingsPayload(s), function () {
        toast('تم تثبيت مقاس الملصق (' + s.labelWidthMm + '×' + s.labelHeightMm + ' مم • نص ' + pct + '%) كافتراضي ومزامنته ✓');
      });
    },
    executeLabelPrint: function (prodId) {
      var p = appState.db.products.find(function (x) { return x.id === prodId; });
      var s = appState.db.settings;
      if (!p) return;
      var algo = document.getElementById('lpAlgo').value;
      var copies = Math.max(1, Number(document.getElementById('lpCopies').value) || 1);
      var wMm = Math.max(20, Math.min(110, Number(document.getElementById('lpW').value) || s.labelWidthMm || 50));
      var hMm = Math.max(15, Math.min(100, Number(document.getElementById('lpH').value) || s.labelHeightMm || 30));
      var gapMm = Math.max(1, Math.min(10, Number((document.getElementById('lpGap') || {}).value) || s.labelGapMm || 2));
      var scalePct = Math.max(65, Math.min(160, Number((document.getElementById('lpTextScale') || {}).value) || 100));
      var showCompany = Boolean((document.getElementById('lpShowCompany') || {}).checked);
      var showPrice = Boolean((document.getElementById('lpShowPrice') || {}).checked);
      var tier = (document.getElementById('lpPriceTier') || {}).value || 'RETAIL';
      var priceTxt = showPrice ? E.formatMoney(tier === 'WHOLESALE' ? (p.wholesalePrice || p.salePrice) : p.salePrice, s.baseCurrency) : '';
      var commonOpts = {
        widthMm: wMm,
        heightMm: hMm,
        gapMm: gapMm,
        density: s.labelDensity || 10,
        copies: copies,
        companyName: s.companyName,
        productName: p.name,
        title: p.name,
        sku: p.sku || 'ALM-000101',
        priceText: priceTxt,
        showCompany: showCompany,
        showPrice: showPrice,
        textScale: scalePct / 100
      };

      if (algo === 'VECTOR_PDF') {
        var pngB64 = P.renderVectorLabelPngBase64(commonOpts);
        apiReq('POST', '/api/print/label-pdf', {
          printer: appState.bridge.defaultTsplPrinter || '',
          title: 'ملصق ' + p.name,
          copies: copies, widthMm: wMm, heightMm: hMm, dpi: 300, pagesBase64: [pngB64]
        }, function (res) {
          if (res && res.ok) { toast(res.message || 'تمت طباعة الملصق بالمنتصف بنجاح ✓'); closeModal(); }
          else toast((res && res.message) || 'فشلت طباعة الملصق', true);
        });
      } else {
        var rawB64 = P.buildCenteredTsplBitmapBase64(commonOpts);
        apiReq('POST', '/api/print/tspl-raw', {
          printer: appState.bridge.defaultTsplPrinter || '',
          title: 'TSPL ' + p.name,
          rawBase64: rawB64
        }, function (res) {
          if (res && res.ok) { toast(res.message || 'تمت طباعة ملصق TSPL بالمنتصف بنجاح ✓'); closeModal(); }
          else toast((res && res.message) || 'فشلت طباعة TSPL', true);
        });
      }
    },

    // Finance: Expenses, Obligations, Settle, Vouchers, Ledger, Journal
    openExpenseModal: function (preselectCode) {
      var db = appState.db;
      var s = db.settings;
      var opEx = db.accounts.filter(function (a) { return a.type === 'EXPENSE' && a.code !== '5101' && a.code !== '5207'; });
      var cashAccs = db.accounts.filter(function (a) { return a.code === '1101' || a.code === '1102' || a.code === '1103'; });
      var body = '<div class="field"><label>نوع المصروف / الالتزام *</label><select id="exAcc">' +
          opEx.map(function (a) { return '<option value="' + esc(a.code) + '"' + (a.code === preselectCode ? ' selected' : '') + '>' + esc(a.nameAr) + '</option>'; }).join('') +
        '</select></div>' +
        '<div class="form-row"><div class="field" style="flex:2"><label>المبلغ *</label><input id="exAmt" type="number" step="any" placeholder="0"></div>' +
        '<div class="field"><label>العملة</label><select id="exCur"><option value="' + esc(s.baseCurrency) + '">' + esc(s.baseCurrency) + '</option><option value="' + esc(s.secondaryCurrency) + '">' + esc(s.secondaryCurrency) + '</option></select></div></div>' +
        '<div class="field"><label>طريقة الدفع / الالتزام:</label><select id="exMode" onchange="document.getElementById(\'exCashWrap\').style.display=(this.value===\'PAID\'?\'block\':\'none\')">' +
          '<option value="PAID">مدفوع الآن (يُخصم من الصندوق ومن الأرباح فوراً)</option>' +
          '<option value="ACCRUED">التزام مستحق لاحقاً (يُخصم من الأرباح الآن ويُسدد لاحقاً)</option>' +
        '</select></div>' +
        '<div class="field" id="exCashWrap"><label>الدفع من صندوق / بنك</label><select id="exCash">' +
          cashAccs.map(function (a) { return '<option value="' + esc(a.code) + '">' + esc(a.nameAr) + '</option>'; }).join('') +
        '</select></div>' +
        '<div class="field"><label>وصف / ملاحظة</label><input id="exNote" placeholder="مثال: إيجار المحل / راتب / مولدة كهرباء..."></div>';
      openModal('تسجيل مصروف أو التزام (يُخصم من الأرباح)', body,
        '<button class="btn btn-danger" onclick="AlMizanApp.submitExpense()">حفظ وخصم من الأرباح</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    submitExpense: function () {
      var amt = Number(document.getElementById('exAmt').value) || 0;
      if (amt <= 0) { toast('أدخل مبلغاً أكبر من صفر', true); return; }
      var expCode = document.getElementById('exAcc').value;
      var expAcc = E.findAccountByCode(appState.db, expCode);
      var mode = document.getElementById('exMode').value;
      var srcCode = mode === 'ACCRUED' ? E.SystemAccountCode.ACCRUED_EXPENSES : (document.getElementById('exCash').value || '1101');
      var cur = document.getElementById('exCur').value;
      var note = document.getElementById('exNote').value.trim() || (mode === 'ACCRUED' ? ('التزام مستحق: ' + (expAcc ? expAcc.nameAr : '')) : (expAcc ? expAcc.nameAr : 'مصروف'));
      commitSyncOp(E.SyncOpType.VOUCHER_CREATE, {
        voucherNumber: E.nextUniqueNumber('EV', appState.db.vouchers, 'voucherNumber'),
        type: 'EXPENSE',
        dateMillis: Date.now(),
        hasContact: false,
        contactName: '',
        contactType: '',
        invoiceNumber: null,
        installmentNumber: null,
        cashAccountCode: srcCode,
        counterAccountCode: expCode,
        amount: amt,
        currency: cur,
        exchangeRate: appState.db.settings.exchangeRate || 1500,
        description: note,
        createdBy: getActiveActor()
      }, function () {
        toast('تم تسجيل المصروف وخصمه من الأرباح ومزامنته ✓');
        closeModal();
        renderCurrentView();
      });
    },
    openAddExpenseCategoryModal: function () {
      var name = prompt('أدخل اسم بند المصروف / الالتزام الجديد (مثال: مولدة، إنترنت، ضيافة...):');
      if (!name || !name.trim()) return;
      var nextCode = 5210;
      while (E.findAccountByCode(appState.db, String(nextCode))) nextCode++;
      commitSyncOp(E.SyncOpType.ACCOUNT_CREATE, {
        code: String(nextCode),
        nameAr: name.trim(),
        nameEn: '',
        type: 'EXPENSE',
        currency: appState.db.settings.baseCurrency || 'IQD'
      }, function () {
        toast('تمت إضافة بند المصروف «' + name.trim() + '» ✓');
        renderCurrentView();
      });
    },
    openSettleObligationModal: function () {
      var db = appState.db;
      var s = db.settings;
      var accruedAcc = E.findAccountByCode(db, E.SystemAccountCode.ACCRUED_EXPENSES);
      if (!accruedAcc) return;
      var bal = (E.computeAccountBalances(db).find(function (b) { return b.account.id === accruedAcc.id; }) || {}).balance || 0;
      var cashAccs = db.accounts.filter(function (a) { return a.code === '1101' || a.code === '1102' || a.code === '1103'; });
      var body = '<div class="alert-box alert-gold">إجمالي الالتزامات المستحقة: <b>' + esc(E.formatMoney(bal, s.baseCurrency)) + '</b></div>' +
        '<div class="field"><label>المبلغ المدفوع (' + esc(s.baseCurrency) + ')</label><input id="soAmt" type="number" step="any" value="' + bal + '"></div>' +
        '<div class="field"><label>الدفع من صندوق / بنك</label><select id="soCash">' + cashAccs.map(function (a) { return '<option value="' + esc(a.code) + '">' + esc(a.nameAr) + '</option>'; }).join('') + '</select></div>' +
        '<div class="field"><label>ملاحظة</label><input id="soNote" value="تسديد التزامات مستحقة"></div>';
      openModal('تسديد التزام مستحق (دون تكرار الخصم من الربح)', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.submitSettleObligation()">تأكيد التسديد</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    submitSettleObligation: function () {
      var amt = Number(document.getElementById('soAmt').value) || 0;
      if (amt <= 0) return;
      commitSyncOp(E.SyncOpType.VOUCHER_CREATE, {
        voucherNumber: E.nextUniqueNumber('PV', appState.db.vouchers, 'voucherNumber'),
        type: 'PAYMENT',
        dateMillis: Date.now(),
        hasContact: false,
        contactName: '',
        contactType: '',
        invoiceNumber: null,
        installmentNumber: null,
        cashAccountCode: document.getElementById('soCash').value || '1101',
        counterAccountCode: E.SystemAccountCode.ACCRUED_EXPENSES,
        amount: amt,
        currency: appState.db.settings.baseCurrency || 'IQD',
        exchangeRate: appState.db.settings.exchangeRate || 1500,
        description: document.getElementById('soNote').value.trim() || 'تسديد التزامات مستحقة',
        createdBy: getActiveActor()
      }, function () {
        toast('تم تسديد الالتزام من الصندوق ومزامنته ✓');
        closeModal();
        renderCurrentView();
      });
    },
    openVoucherModal: function (vType) {
      var db = appState.db;
      var s = db.settings;
      var cashAccs = db.accounts.filter(function (a) { return a.code === '1101' || a.code === '1102' || a.code === '1103'; });
      var matching = vType === 'RECEIPT'
        ? db.contacts.filter(function (c) { return c.type === 'CUSTOMER'; })
        : (vType === 'PAYMENT' ? db.contacts.filter(function (c) { return E.ContactType.isVendor(c.type); }) : []);

      var body = (vType === 'RECEIPT' || vType === 'PAYMENT'
        ? '<div class="field"><label>' + (vType === 'RECEIPT' ? 'العميل' : 'المورد / المستورد') + '</label><select id="vmContact"><option value="">— اختر جهة —</option>' +
            matching.map(function (c) { return '<option value="' + c.id + '">' + esc(c.name) + ' (رصيد: ' + esc(E.formatMoney(c.balanceBase, s.baseCurrency)) + ')</option>'; }).join('') +
          '</select></div>' : '') +
        '<div class="field"><label>' + (vType === 'TRANSFER' ? 'من صندوق / بنك' : 'الصندوق / البنك') + '</label><select id="vmCash">' +
          cashAccs.map(function (a) { return '<option value="' + esc(a.code) + '">' + esc(a.nameAr) + '</option>'; }).join('') +
        '</select></div>' +
        (vType === 'TRANSFER' ? '<div class="field"><label>إلى صندوق / بنك</label><select id="vmTarget">' +
          cashAccs.map(function (a, i) { return '<option value="' + esc(a.code) + '"' + (i === cashAccs.length - 1 ? ' selected' : '') + '>' + esc(a.nameAr) + '</option>'; }).join('') +
        '</select></div>' : '') +
        '<div class="form-row"><div class="field" style="flex:2"><label>المبلغ *</label><input id="vmAmt" type="number" step="any"></div>' +
        '<div class="field"><label>العملة</label><select id="vmCur"><option value="' + esc(s.baseCurrency) + '">' + esc(s.baseCurrency) + '</option><option value="' + esc(s.secondaryCurrency) + '">' + esc(s.secondaryCurrency) + '</option></select></div></div>' +
        '<div class="field"><label>البيان / الوصف</label><input id="vmDesc"></div>';

      openModal('إنشاء ' + E.VoucherType.labelAr(vType), body,
        '<button class="btn btn-primary" onclick="AlMizanApp.submitVoucher(\'' + vType + '\')">ترحيل السند ومزامنته</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    submitVoucher: function (vType) {
      var amt = Number(document.getElementById('vmAmt').value) || 0;
      if (amt <= 0) { toast('أدخل مبلغاً صحيحاً', true); return; }
      var cashCode = document.getElementById('vmCash').value || '1101';
      var counterCode = vType === 'RECEIPT' ? '1110' : (vType === 'PAYMENT' ? '2101' : document.getElementById('vmTarget').value);
      if (vType === 'TRANSFER' && cashCode === counterCode) { toast('اختر حسابين مختلفين للتحويل', true); return; }
      var cEl = document.getElementById('vmContact');
      var contact = (cEl && cEl.value) ? appState.db.contacts.find(function (c) { return c.id === Number(cEl.value); }) : null;
      var pref = vType === 'RECEIPT' ? 'RV' : (vType === 'PAYMENT' ? 'PV' : 'TV');
      commitSyncOp(E.SyncOpType.VOUCHER_CREATE, {
        voucherNumber: E.nextUniqueNumber(pref, appState.db.vouchers, 'voucherNumber'),
        type: vType,
        dateMillis: Date.now(),
        hasContact: Boolean(contact),
        contactName: contact ? contact.name : '',
        contactType: contact ? contact.type : '',
        invoiceNumber: null,
        installmentNumber: null,
        cashAccountCode: cashCode,
        counterAccountCode: counterCode,
        amount: amt,
        currency: document.getElementById('vmCur').value,
        exchangeRate: appState.db.settings.exchangeRate || 1500,
        description: document.getElementById('vmDesc').value.trim(),
        createdBy: getActiveActor()
      }, function () {
        toast('تم ترحيل السند ومزامنته بنجاح ✓');
        closeModal();
        renderCurrentView();
      });
    },
    openAccountLedger: function (accId) {
      var acc = E.findAccountById(appState.db, accId);
      if (!acc) return;
      var rows = E.computeAccountLedger(appState.db, accId);
      var baseCur = appState.db.settings.baseCurrency;
      var body = !rows.length ? '<div class="empty-state">لا توجد حركات على هذا الحساب.</div>'
        : '<div class="table-wrap"><table class="tbl"><thead><tr><th>رقم القيد</th><th>التاريخ</th><th>البيان</th><th>مدين</th><th>دائن</th><th>الرصيد التراكمي</th></tr></thead><tbody>' +
          rows.map(function (r) {
            return '<tr><td><b>' + esc(r.entryNumber) + '</b></td><td>' + E.formatDate(r.dateMillis) + '</td><td>' + esc(r.memo) + '</td><td class="c-profit">' + (r.debit > 0 ? esc(E.formatMoney(r.debit, baseCur)) : '-') + '</td><td class="c-info">' + (r.credit > 0 ? esc(E.formatMoney(r.credit, baseCur)) : '-') + '</td><td><b>' + esc(E.formatMoney(r.runningBalance, baseCur)) + '</b></td></tr>';
          }).join('') + '</tbody></table></div>';
      openModal('دفتر الأستاذ: ' + acc.code + ' - ' + acc.nameAr, body, '<button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إغلاق</button>', true);
    },
    openAddAccountModal: function () {
      var body = '<div class="field"><label>رمز الحساب * (مثال: 5215)</label><input id="aaCode"></div>' +
        '<div class="field"><label>اسم الحساب بالعربي *</label><input id="aaName"></div>' +
        '<div class="field"><label>تصنيف الحساب</label><select id="aaType"><option value="EXPENSE">المصاريف والتكاليف</option><option value="ASSET">الأصول</option><option value="LIABILITY">الالتزامات</option><option value="EQUITY">حقوق الملكية</option><option value="REVENUE">الإيرادات</option></select></div>';
      openModal('إضافة حساب جديد للشجرة', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.submitAddAccount()">حفظ</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    submitAddAccount: function () {
      var code = document.getElementById('aaCode').value.trim();
      var name = document.getElementById('aaName').value.trim();
      if (!code || !name) return;
      commitSyncOp(E.SyncOpType.ACCOUNT_CREATE, {
        code: code, nameAr: name, nameEn: '', type: document.getElementById('aaType').value, currency: appState.db.settings.baseCurrency || 'IQD'
      }, function () { toast('تمت إضافة الحساب ✓'); closeModal(); renderCurrentView(); });
    },
    deleteCustomAccount: function (code) {
      if (!confirm('حذف الحساب المخصص ' + code + '؟')) return;
      commitSyncOp(E.SyncOpType.ACCOUNT_DELETE, { code: code }, function () { toast('تم حذف الحساب'); renderCurrentView(); });
    },
    openManualJournalModal: function () {
      var opts = appState.db.accounts.map(function (a) { return '<option value="' + esc(a.code) + '">' + esc(a.code + ' - ' + a.nameAr) + '</option>'; }).join('');
      var body = '<div class="field"><label>وصف القيد اليومي *</label><input id="mjDesc" placeholder="مثال: قيد إيداع رأس مال أو تسوية محاسبية"></div>' +
        '<div class="form-row"><div class="field" style="flex:2"><label>الحساب المدين (DR)</label><select id="mjDrAcc">' + opts + '</select></div>' +
        '<div class="field" style="flex:2"><label>الحساب الدائن (CR)</label><select id="mjCrAcc">' + opts + '</select></div></div>' +
        '<div class="field"><label>المبلغ المتوازن (' + esc(appState.db.settings.baseCurrency) + ') *</label><input id="mjAmt" type="number" step="any"></div>';
      openModal('ترحيل قيد يومي مزدوج يدوي', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.submitManualJournal()">ترحيل القيد المتوازن</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    submitManualJournal: function () {
      var desc = document.getElementById('mjDesc').value.trim();
      var drCode = document.getElementById('mjDrAcc').value;
      var crCode = document.getElementById('mjCrAcc').value;
      var amt = Number(document.getElementById('mjAmt').value) || 0;
      if (!desc || amt <= 0 || drCode === crCode) { toast('تأكد من الوصف والمبلغ واختيار حسابين مختلفين', true); return; }
      var cur = appState.db.settings.baseCurrency || 'IQD';
      commitSyncOp(E.SyncOpType.JOURNAL_MANUAL, {
        entryNumber: E.nextUniqueNumber('JE', appState.db.journalEntries, 'entryNumber'),
        dateMillis: Date.now(),
        description: desc,
        currency: cur,
        exchangeRate: appState.db.settings.exchangeRate || 1500,
        createdBy: getActiveActor(),
        lines: [
          { accountCode: drCode, debit: amt, credit: 0, foreignAmount: amt, currency: cur, memo: desc, contactName: '', contactType: '' },
          { accountCode: crCode, debit: 0, credit: amt, foreignAmount: amt, currency: cur, memo: desc, contactName: '', contactType: '' }
        ]
      }, function () { toast('تم ترحيل القيد اليومي ومزامنته ✓'); closeModal(); renderCurrentView(); });
    },

    // Contacts & Installments
    openContactModal: function (contactId, defaultType, fromPos) {
      var c = contactId ? appState.db.contacts.find(function (x) { return x.id === contactId; }) : null;
      var typeVal = c ? c.type : (defaultType || 'CUSTOMER');
      var body = '<div class="form-row"><div class="field" style="flex:2"><label>الاسم *</label><input id="cmName" value="' + esc(c ? c.name : '') + '"></div>' +
        '<div class="field"><label>التصنيف</label><select id="cmType"><option value="CUSTOMER"' + (typeVal === 'CUSTOMER' ? ' selected' : '') + '>عميل</option><option value="IMPORTER"' + (typeVal === 'IMPORTER' ? ' selected' : '') + '>مستورد</option><option value="SUPPLIER"' + (typeVal === 'SUPPLIER' ? ' selected' : '') + '>مورد محلي</option></select></div></div>' +
        '<div class="form-row"><div class="field"><label>رقم الهاتف / واتساب</label><input id="cmPhone" value="' + esc(c ? c.phone : '') + '"></div>' +
        '<div class="field"><label>العنوان</label><input id="cmAddr" value="' + esc(c ? c.address : '') + '"></div></div>' +
        '<div class="field"><label>ملاحظات</label><input id="cmNotes" value="' + esc(c ? c.notes : '') + '"></div>';
      openModal(c ? ('تعديل: ' + c.name) : 'إضافة جهة جديدة', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.saveContactModal(' + (c ? c.id : 'null') + ', ' + (fromPos ? 'true' : 'false') + ')">حفظ ومزامنة</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    saveContactModal: function (contactId, fromPos) {
      var name = document.getElementById('cmName').value.trim();
      if (!name) { toast('أدخل الاسم', true); return; }
      var ex = contactId ? appState.db.contacts.find(function (x) { return x.id === contactId; }) : null;
      var t = document.getElementById('cmType').value;
      commitSyncOp(E.SyncOpType.CONTACT_UPSERT, {
        isNew: !ex,
        previousName: ex ? ex.name : '',
        previousType: ex ? ex.type : '',
        name: name,
        type: t,
        phone: document.getElementById('cmPhone').value.trim(),
        address: document.getElementById('cmAddr').value.trim(),
        email: '',
        notes: document.getElementById('cmNotes').value.trim(),
        creditLimit: ex ? (ex.creditLimit || 0) : 0,
        openingBalanceBase: 0
      }, function () {
        toast('تم حفظ الجهة «' + name + '» ✓');
        if (fromPos && appState.posState) {
          var found = E.findContactByNaturalKey(appState.db, name, t);
          if (found) appState.posState.contactId = found.id;
        }
        closeModal();
        renderCurrentView();
      });
    },
    deleteContact: function (contactId) {
      var c = appState.db.contacts.find(function (x) { return x.id === contactId; });
      if (!c || !confirm('حذف «' + c.name + '»؟')) return;
      commitSyncOp(E.SyncOpType.CONTACT_DELETE, { name: c.name, type: c.type }, function () { toast('تم الحذف ✓'); renderCurrentView(); });
    },
    openContactStatement: function (contactId) {
      var c = appState.db.contacts.find(function (x) { return x.id === contactId; });
      if (!c) return;
      var rows = E.computeContactStatement(appState.db, contactId);
      var baseCur = appState.db.settings.baseCurrency;
      var body = '<div id="stmtPrintBox"><div style="margin-bottom:10px"><b>' + esc(c.name) + '</b> (' + esc(E.ContactType.labelAr(c.type)) + ') — الرصيد الحالي: <b class="c-emerald">' + esc(E.formatMoney(c.balanceBase || 0, baseCur)) + '</b></div>' +
        (!rows.length ? '<div class="empty-state">لا توجد حركات مسجلة لهذه الجهة.</div>'
          : '<table class="tbl"><thead><tr><th>التاريخ</th><th>المرجع</th><th>البيان</th><th>مدين</th><th>دائن</th><th>الرصيد</th></tr></thead><tbody>' +
            rows.map(function (r) {
              return '<tr><td>' + E.formatDate(r.dateMillis) + '</td><td><b>' + esc(r.ref) + '</b></td><td>' + esc(r.description) + '</td><td>' + (r.debit > 0 ? esc(E.formatMoney(r.debit, baseCur)) : '-') + '</td><td class="c-profit">' + (r.credit > 0 ? esc(E.formatMoney(r.credit, baseCur)) : '-') + '</td><td><b>' + esc(E.formatMoney(r.runningBalance, baseCur)) + '</b></td></tr>';
            }).join('') + '</tbody></table>') + '</div>';
      openModal('كشف حساب: ' + c.name, body,
        '<button class="btn btn-primary" onclick="AlMizanApp.printHtmlNode(\'stmtPrintBox\')">🖨 طباعة كشف الحساب</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إغلاق</button>', true);
    },
    payInstallment: function (instId) {
      var inst = appState.db.installments.find(function (x) { return x.id === instId; });
      if (!inst) return;
      var rem = E.round2(Math.max(0, inst.amount - (inst.paidAmount || 0)));
      if (rem <= 0 || !confirm('تأكيد تحصيل/تسديد القسط #' + inst.installmentNumber + ' بقيمة ' + E.formatMoney(rem, inst.currency) + '؟')) return;
      var isRec = inst.type === 'RECEIVABLE';
      var contact = inst.contactId ? appState.db.contacts.find(function (c) { return c.id === inst.contactId; }) : null;
      commitSyncOp(E.SyncOpType.VOUCHER_CREATE, {
        voucherNumber: E.nextUniqueNumber(isRec ? 'RV' : 'PV', appState.db.vouchers, 'voucherNumber'),
        type: isRec ? 'RECEIPT' : 'PAYMENT',
        dateMillis: Date.now(),
        hasContact: Boolean(contact),
        contactName: contact ? contact.name : inst.contactName,
        contactType: contact ? contact.type : (isRec ? 'CUSTOMER' : 'SUPPLIER'),
        invoiceNumber: inst.invoiceNumber,
        installmentNumber: inst.installmentNumber,
        cashAccountCode: '1101',
        counterAccountCode: isRec ? '1110' : '2101',
        amount: rem,
        currency: inst.currency,
        exchangeRate: inst.exchangeRate || appState.db.settings.exchangeRate,
        description: 'تسديد القسط #' + inst.installmentNumber + ' للفاتورة ' + inst.invoiceNumber,
        createdBy: getActiveActor()
      }, function () { toast('تم تسديد القسط ومزامنته ✓'); renderCurrentView(); });
    },

    // Print Reports / HTML
    printActiveReport: function () { AlMizanApp.printHtmlNode('activeReportBox'); },
    printHtmlNode: function (elId) {
      var node = document.getElementById(elId);
      if (!node) return;
      document.getElementById('printArea').innerHTML = '<div style="direction:rtl;font-family:Tahoma,Arial,sans-serif;padding:12px"><h2 style="text-align:center">' + esc(appState.db.settings.companyName) + '</h2>' + node.innerHTML + '</div>';
      window.print();
    },

    // Bridge & Sync Center Actions
    refreshPrinters: function () { refreshBridgeAndShops(function () { renderCurrentView(); toast('تم تحديث حالة الجسر والطابعات ✓'); }); },
    forceSync: function () { syncFromHub(true, function () { renderCurrentView(); toast('تمت المزامنة الكاملة مع مركز البيانات ✓'); }); },
    publishSnapshot: function () { publishPcSnapshot(false); },
    switchShop: function (rawCode) {
      var code = String(rawCode || '').trim();
      if (!code) return;
      apiReq('POST', '/api/sync/shop', { shopCode: code }, function (res) {
        if (res && res.ok) {
          appState.bridge.shopCode = res.shopCode;
          appState.db = E.createEmptyDatabase();
          refreshBridgeAndShops(function () {
            syncFromHub(true, function () { renderCurrentView(); toast('تم التبديل إلى متجر: ' + res.shopCode); });
          });
        }
      });
    },
    saveBridgePrinters: function () {
      apiReq('POST', '/api/config', {
        defaultA4Printer: document.getElementById('brA4').value,
        defaultTsplPrinter: document.getElementById('brTspl').value,
        authToken: document.getElementById('brToken').value.trim(),
        autoOpenApp: document.getElementById('brAutoOpen').checked ? 1 : 0
      }, function (res) {
        if (res && res.ok) { toast(res.message || 'تم حفظ إعدادات الطابعات ✓'); refreshBridgeAndShops(renderCurrentView); }
        else toast((res && res.message) || 'تعذر الحفظ', true);
      });
    },
    bridgeTestA4: function () {
      apiReq('POST', '/api/print/test-a4', { printer: document.getElementById('brA4').value }, function (res) {
        toast((res && res.message) || 'تم', !(res && res.ok));
        refreshBridgeAndShops(renderCurrentView);
      });
    },
    bridgeTestTspl: function () {
      apiReq('POST', '/api/print/test-tspl', { printer: document.getElementById('brTspl').value }, function (res) {
        toast((res && res.message) || 'تم', !(res && res.ok));
        refreshBridgeAndShops(renderCurrentView);
      });
    },
    bridgeResetQueue: function () {
      apiReq('POST', '/api/print/reset-queue', { printer: document.getElementById('brA4').value }, function (res) {
        toast((res && res.message) || 'تم', !(res && res.ok));
        refreshBridgeAndShops(renderCurrentView);
      });
    },

    // Settings Actions
    saveAllSettings: function () {
      var s = Object.assign({}, appState.db.settings);
      function gv(id, fb) { var el = document.getElementById(id); return el ? el.value : fb; }
      function gc(id, fb) { var el = document.getElementById(id); return el ? el.checked : fb; }

      s.companyName = gv('stCompany', s.companyName).trim() || s.companyName;
      s.businessActivity = gv('stActivity', s.businessActivity).trim();
      s.phone = gv('stPhone', s.phone).trim();
      s.address = gv('stAddress', s.address).trim();
      s.taxNumber = gv('stTaxNum', s.taxNumber).trim();
      s.invoiceTitleSale = gv('stInvTitle', s.invoiceTitleSale).trim() || 'فاتورة مبيعات';
      s.baseCurrency = gv('stBaseCur', s.baseCurrency);
      s.secondaryCurrency = gv('stSecCur', s.secondaryCurrency);
      s.exchangeRate = Number(gv('stRate', s.exchangeRate)) || s.exchangeRate;
      s.defaultTaxRate = Math.max(0, Number(gv('stTaxRate', s.defaultTaxRate)) || 0);
      s.invoiceDefaultNote = gv('stDefNote', s.invoiceDefaultNote).trim();
      s.invoiceFooter = gv('stFooter', s.invoiceFooter).trim();
      s.invoiceShowPriceTier = gc('stShowTier', s.invoiceShowPriceTier);
      s.invoiceShowItemUnit = gc('stShowUnit', s.invoiceShowItemUnit);
      s.invoiceShowNotes = gc('stShowNotes', s.invoiceShowNotes);
      s.invoiceShowRemaining = gc('stShowRem', s.invoiceShowRemaining);
      s.invoiceShowSignatureLine = gc('stShowSig', s.invoiceShowSignatureLine);
      s.invoiceShowTaxNumber = gc('stShowTaxNum', s.invoiceShowTaxNumber);
      s.qrChannelLabel = gv('stQr1Lbl', s.qrChannelLabel).trim() || 'قناة التلغرام';
      s.qrChannelUrl = E.normalizeChannelUrl(gv('stQr1Url', s.qrChannelUrl));
      s.showQrOnInvoices = gc('stShowQr1', s.showQrOnInvoices);
      s.qrSecondaryLabel = gv('stQr2Lbl', s.qrSecondaryLabel).trim() || 'QR الثاني';
      s.qrSecondaryUrl = gv('stQr2Url', s.qrSecondaryUrl).trim();
      s.showSecondaryQrOnInvoices = gc('stShowQr2', s.showSecondaryQrOnInvoices);
      s.invoiceQrSizePt = Number(gv('stQrSize', s.invoiceQrSizePt)) || 66;
      s.invoiceFontScale = Number(gv('stFontScale', s.invoiceFontScale)) || 1.0;
      var hdrSubPct = Number(gv('stHeaderSubFontScale', Math.round((s.invoiceHeaderSubFontScale || 1.35) * 100)));
      s.invoiceHeaderSubFontScale = Math.max(0.85, Math.min(2.00, (hdrSubPct > 0 ? hdrSubPct : 135) / 100));
      s.invoiceMarginPt = Number(gv('stMargin', s.invoiceMarginPt)) || 28;
      s.invoiceCopiesDefault = Number(gv('stCopies', s.invoiceCopiesDefault)) || 1;
      s.labelPrintAlgorithm = E.LabelPrintAlgorithm.normalize(gv('stLabelAlgo', s.labelPrintAlgorithm));
      s.labelWidthMm = Number(gv('stLblW', s.labelWidthMm)) || 50;
      s.labelHeightMm = Number(gv('stLblH', s.labelHeightMm)) || 30;
      s.labelGapMm = Number(gv('stLblGap', s.labelGapMm)) || 2;
      s.labelDensity = Number(gv('stLblDen', s.labelDensity)) || 10;
      var lblScalePct = Number(gv('stLblTextScale', Math.round((s.labelTextScale || 1.0) * 100)));
      s.labelTextScale = Math.max(0.65, Math.min(1.60, (lblScalePct > 0 ? lblScalePct : 100) / 100));
      s.bridgePrintDpi = Number(gv('stDpi', s.bridgePrintDpi)) || 600;
      s.bridgeMonochromeOnly = gc('stMono', s.bridgeMonochromeOnly);
      s.bridgeArchivePdf = gc('stArchive', s.bridgeArchivePdf);
      s.darkMode = gc('stDark', s.darkMode);

      commitSyncOp(E.SyncOpType.SETTINGS_UPDATE, E.buildSharedSettingsPayload(s), function () {
        appState.db.settings.darkMode = s.darkMode;
        updateChromeBadges();
        toast('تم حفظ ومزامنة كافة الإعدادات بنجاح ✓');
        renderCurrentView();
      });
    },
    addProductCategoryFromSettings: function () {
      var inp = document.getElementById('stNewCatInput');
      var name = inp ? inp.value.trim() : '';
      if (!name) return;
      var nextCsv = E.ProductCategoryHelper.addCategory(appState.db.settings.productCategoriesCsv, name);
      var s = Object.assign({}, appState.db.settings, { productCategoriesCsv: nextCsv });
      commitSyncOp(E.SyncOpType.SETTINGS_UPDATE, E.buildSharedSettingsPayload(s), function () {
        toast('تمت إضافة التصنيف «' + name + '» ومزامنته ✓');
        renderCurrentView();
      });
    },
    deleteProductCategory: function (cat) {
      if (cat === 'عام') return;
      if (!confirm('حذف التصنيف «' + cat + '»؟ سيتم نقل أصنافه تلقائياً للتصنيف الافتراضي «عام».')) return;
      var nextCsv = E.ProductCategoryHelper.removeCategory(appState.db.settings.productCategoriesCsv, cat);
      var s = Object.assign({}, appState.db.settings, { productCategoriesCsv: nextCsv });
      commitSyncOp(E.SyncOpType.SETTINGS_UPDATE, E.buildSharedSettingsPayload(s), function () {
        toast('تم حذف التصنيف «' + cat + '» ومزامنته ✓');
        renderCurrentView();
      });
    },
    openUserModal: function () {
      var body = '<div class="field"><label>الاسم الكامل (يظهر كبائع في الفاتورة) *</label><input id="umFull"></div>' +
        '<div class="field"><label>اسم المستخدم (بالإنجليزية) *</label><input id="umUser" placeholder="admin2"></div>' +
        '<div class="field"><label>الصلاحية</label><select id="umRole"><option value="ADMIN">مدير النظام / أدمن</option><option value="ACCOUNTANT">محاسب</option><option value="CASHIER">كاشير / مبيعات</option></select></div>';
      openModal('إضافة أدمن / مستخدم جديد', body,
        '<button class="btn btn-primary" onclick="AlMizanApp.submitUserModal()">حفظ ومزامنة</button><button class="btn btn-outline" onclick="AlMizanApp.closeModal()">إلغاء</button>', false);
    },
    submitUserModal: function () {
      var full = document.getElementById('umFull').value.trim();
      var user = document.getElementById('umUser').value.trim();
      if (!full || !user) return;
      commitSyncOp(E.SyncOpType.USER_UPSERT, {
        previousUsername: '', fullName: full, username: user, pinHash: '', role: document.getElementById('umRole').value, isActive: true
      }, function () { toast('تمت إضافة المستخدم ومزامنته ✓'); closeModal(); renderCurrentView(); });
    },
    deleteUser: function (username) {
      if (!confirm('حذف المستخدم ' + username + '؟')) return;
      commitSyncOp(E.SyncOpType.USER_DELETE, { username: username }, function () { toast('تم حذف المستخدم'); renderCurrentView(); });
    },
    toggleDark: function (enabled) {
      appState.db.settings.darkMode = Boolean(enabled);
      localStorage.setItem('almizan_pc_dark', enabled ? '1' : '0');
      updateChromeBadges();
    },
    exportBackupJson: function () {
      var json = JSON.stringify(E.exportBackupPayload(appState.db), null, 2);
      var blob = new Blob([json], { type: 'application/json;charset=utf-8' });
      var a = document.createElement('a');
      a.href = URL.createObjectURL(blob);
      a.download = 'AlMizan-Backup-' + E.formatDate(Date.now()) + '.json';
      a.click();
      toast('تم تنزيل ملف النسخة الاحتياطية JSON ✓');
    },
    importBackupFile: function (file) {
      if (!file) return;
      var r = new FileReader();
      r.onload = function () {
        try {
          var obj = JSON.parse(String(r.result));
          appState.db = E.hydrateFromBackup(obj);
          publishPcSnapshot(false);
          updateChromeBadges();
          renderCurrentView();
        } catch (err) {
          toast('ملف النسخة الاحتياطية غير صالح: ' + err.message, true);
        }
      };
      r.readAsText(file, 'utf-8');
    },
    confirmResetShop: function () {
      if (!confirm('تحذير: سيتم تصفير كافة فواتير ومنتجات وعملاء هذا المتجر للبدء بقاعدة نظيفة تماماً! هل أنت متأكد؟')) return;
      apiReq('POST', '/api/sync/reset-shop', { shopCode: appState.bridge.shopCode || 'almizan_shop' }, function (res) {
        if (res && res.ok) {
          appState.db = E.createEmptyDatabase();
          updateChromeBadges();
          renderCurrentView();
          toast('تم تصفير البيانات بنجاح — قاعدة نظيفة جاهزة ✓');
        }
      });
    }
  };

  // =========================================================================
  // BOOTSTRAP
  // =========================================================================
  function bindGlobalUi() {
    var navBtns = document.querySelectorAll('#mainNav button[data-view]');
    for (var i = 0; i < navBtns.length; i++) {
      navBtns[i].addEventListener('click', function () {
        navigate(this.getAttribute('data-view'));
      });
    }
    document.getElementById('activeAdminSelect').addEventListener('change', function () {
      appState.activeAdminName = this.value;
      localStorage.setItem('almizan_pc_admin', this.value);
      toast('الأدمن / البائع النشط الآن: ' + this.value);
    });
    document.getElementById('topBtnNewSale').addEventListener('click', function () { openPos('SALE'); });
    document.getElementById('topBtnNewExpense').addEventListener('click', function () { AlMizanApp.openExpenseModal(); });
    document.getElementById('topBtnCurrency').addEventListener('click', function () {
      appState.showSecondaryCurrency = !appState.showSecondaryCurrency;
      updateChromeBadges();
      renderCurrentView();
    });
    document.getElementById('topBtnSyncNow').addEventListener('click', function () { AlMizanApp.forceSync(); });
    document.getElementById('syncPill').addEventListener('click', function () { AlMizanApp.forceSync(); });
    document.getElementById('topBtnDark').addEventListener('click', function () {
      AlMizanApp.toggleDark(!appState.db.settings.darkMode);
    });
    document.getElementById('modalCloseBtn').addEventListener('click', closeModal);
    document.getElementById('modalBackdrop').addEventListener('click', function (ev) {
      if (ev.target === this) closeModal();
    });
  }

  document.addEventListener('DOMContentLoaded', function () {
    if (localStorage.getItem('almizan_pc_dark') === '1') appState.db.settings.darkMode = true;
    bindGlobalUi();
    refreshBridgeAndShops(function () {
      syncFromHub(true, function () {
        updateChromeBadges();
        renderCurrentView();
      });
    });
    // Live automatic background sync with all Android devices every 2.5 seconds!
    setInterval(function () {
      syncFromHub(false);
    }, 2500);
  });
})();
