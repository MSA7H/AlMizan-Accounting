/* =========================================================================
 * Al-Mizan Accounting ERP — Desktop Accounting & Multi-Device Sync Engine
 * 100% wire-compatible with Al-Mizan Android v1.6.2+ (Room / Gson SyncEngine)
 * Runs offline in Windows 7 32-bit browsers AND Node.js unit test runner.
 * ========================================================================= */
(function (root) {
  'use strict';

  var EPSILON = 0.01;

  var AccountType = {
    ASSET: 'ASSET',
    LIABILITY: 'LIABILITY',
    EQUITY: 'EQUITY',
    REVENUE: 'REVENUE',
    EXPENSE: 'EXPENSE',
    isDebitNormal: function (t) { return t === 'ASSET' || t === 'EXPENSE'; },
    labelAr: function (t) {
      switch (t) {
        case 'ASSET': return 'الأصول';
        case 'LIABILITY': return 'الالتزامات';
        case 'EQUITY': return 'حقوق الملكية';
        case 'REVENUE': return 'الإيرادات';
        case 'EXPENSE': return 'المصاريف والتكاليف';
        default: return t || '';
      }
    }
  };

  var SystemAccountCode = {
    CASH_IQD: '1101',
    CASH_USD: '1102',
    BANK: '1103',
    ACCOUNTS_RECEIVABLE: '1110',
    INVENTORY: '1120',
    FURNITURE: '1201',
    EQUIPMENT: '1202',
    ACCOUNTS_PAYABLE: '2101',
    TAX_PAYABLE: '2102',
    ACCRUED_EXPENSES: '2103',
    LOANS_PAYABLE: '2201',
    OWNERS_CAPITAL: '3101',
    RETAINED_EARNINGS: '3102',
    OWNERS_DRAWINGS: '3103',
    SALES_REVENUE: '4101',
    SERVICE_REVENUE: '4102',
    PURCHASE_DISCOUNT: '4103',
    OTHER_REVENUE: '4104',
    COGS: '5101',
    SALARIES_EXPENSE: '5201',
    RENT_EXPENSE: '5202',
    UTILITIES_EXPENSE: '5203',
    TRANSPORT_EXPENSE: '5204',
    MAINTENANCE_EXPENSE: '5205',
    MARKETING_EXPENSE: '5206',
    SALES_DISCOUNT: '5207',
    GENERAL_EXPENSE: '5208'
  };

  var ContactType = {
    CUSTOMER: 'CUSTOMER',
    SUPPLIER: 'SUPPLIER',
    IMPORTER: 'IMPORTER',
    isVendor: function (t) { return t === 'SUPPLIER' || t === 'IMPORTER'; },
    labelAr: function (t) {
      if (t === 'CUSTOMER') return 'عميل';
      if (t === 'IMPORTER') return 'مستورد';
      if (t === 'SUPPLIER') return 'مورد';
      return t || '';
    }
  };

  var InvoiceType = {
    SALE: 'SALE',
    PURCHASE: 'PURCHASE',
    labelAr: function (t) { return t === 'SALE' ? 'فاتورة مبيعات' : 'فاتورة مشتريات'; }
  };

  var InvoiceStatus = {
    PAID: 'PAID',
    PARTIAL: 'PARTIAL',
    UNPAID: 'UNPAID',
    VOID: 'VOID',
    labelAr: function (s) {
      switch (s) {
        case 'PAID': return 'مدفوعة';
        case 'PARTIAL': return 'مدفوعة جزئياً';
        case 'UNPAID': return 'آجل / غير مدفوعة';
        case 'VOID': return 'ملغاة';
        default: return s || '';
      }
    }
  };

  var VoucherType = {
    RECEIPT: 'RECEIPT',
    PAYMENT: 'PAYMENT',
    EXPENSE: 'EXPENSE',
    TRANSFER: 'TRANSFER',
    labelAr: function (t) {
      switch (t) {
        case 'RECEIPT': return 'سند قبض';
        case 'PAYMENT': return 'سند صرف';
        case 'EXPENSE': return 'سند مصروف';
        case 'TRANSFER': return 'تحويل صندوق';
        default: return t || '';
      }
    }
  };

  var PriceTier = {
    RETAIL: 'RETAIL',
    WHOLESALE: 'WHOLESALE',
    labelAr: function (t) { return t === 'WHOLESALE' ? 'بيع بالجملة' : 'بيع بالمفرد'; }
  };

  var UserRole = {
    ADMIN: 'ADMIN',
    ACCOUNTANT: 'ACCOUNTANT',
    CASHIER: 'CASHIER',
    labelAr: function (r) {
      if (r === 'ADMIN') return 'مدير النظام';
      if (r === 'ACCOUNTANT') return 'محاسب';
      if (r === 'CASHIER') return 'كاشير / مبيعات';
      return r || '';
    }
  };

  var LabelPrintAlgorithm = {
    TSPL: 'TSPL',
    VECTOR_PDF: 'VECTOR_PDF',
    normalize: function (v) {
      return String(v || '').trim().toUpperCase() === 'VECTOR_PDF' ? 'VECTOR_PDF' : 'TSPL';
    },
    labelAr: function (v) {
      return this.normalize(v) === 'VECTOR_PDF' ? 'PDF متجهي عالي الدقة (Vector PDF)' : 'أوامر TSPL الحرارية المباشرة (RAW)';
    }
  };

  var SyncOpType = {
    PRODUCT_UPSERT: 'PRODUCT_UPSERT',
    STOCK_ADJUST: 'STOCK_ADJUST',
    CONTACT_UPSERT: 'CONTACT_UPSERT',
    CONTACT_DELETE: 'CONTACT_DELETE',
    INVOICE_CREATE: 'INVOICE_CREATE',
    INVOICE_VOID: 'INVOICE_VOID',
    INVOICE_NOTES_UPDATE: 'INVOICE_NOTES_UPDATE',
    VOUCHER_CREATE: 'VOUCHER_CREATE',
    JOURNAL_MANUAL: 'JOURNAL_MANUAL',
    ACCOUNT_CREATE: 'ACCOUNT_CREATE',
    ACCOUNT_DELETE: 'ACCOUNT_DELETE',
    USER_UPSERT: 'USER_UPSERT',
    USER_DELETE: 'USER_DELETE',
    SETTINGS_UPDATE: 'SETTINGS_UPDATE'
  };

  function round2(v) {
    var n = Number(v);
    if (!isFinite(n)) return 0;
    return Math.round((n + Number.EPSILON) * 100) / 100;
  }

  function toBaseCurrency(amount, currency, baseCurrency, exchangeRate) {
    var amt = Number(amount) || 0;
    var rate = Number(exchangeRate) > 0 ? Number(exchangeRate) : 1500;
    if (!currency || String(currency).toUpperCase() === String(baseCurrency || 'IQD').toUpperCase()) {
      return round2(amt);
    }
    if (String(baseCurrency || 'IQD').toUpperCase() === 'IQD' && String(currency).toUpperCase() === 'USD') {
      return round2(amt * rate);
    }
    if (String(baseCurrency || 'IQD').toUpperCase() === 'USD' && String(currency).toUpperCase() === 'IQD') {
      return round2(amt / rate);
    }
    return round2(amt * rate);
  }

  function fromBaseCurrency(baseAmount, targetCurrency, baseCurrency, exchangeRate) {
    var amt = Number(baseAmount) || 0;
    var rate = Number(exchangeRate) > 0 ? Number(exchangeRate) : 1500;
    if (!targetCurrency || String(targetCurrency).toUpperCase() === String(baseCurrency || 'IQD').toUpperCase()) {
      return round2(amt);
    }
    if (String(baseCurrency || 'IQD').toUpperCase() === 'IQD' && String(targetCurrency).toUpperCase() === 'USD') {
      return round2(amt / rate);
    }
    if (String(baseCurrency || 'IQD').toUpperCase() === 'USD' && String(targetCurrency).toUpperCase() === 'IQD') {
      return round2(amt * rate);
    }
    return round2(amt / rate);
  }

  function formatNumber(val) {
    var n = Number(val);
    if (!isFinite(n)) n = 0;
    var neg = n < 0;
    var absVal = Math.abs(n);
    var isInt = Math.abs(absVal - Math.round(absVal)) < 0.005;
    var fixed = isInt ? String(Math.round(absVal)) : absVal.toFixed(2).replace(/\.?0+$/, '');
    var parts = fixed.split('.');
    parts[0] = parts[0].replace(/\B(?=(\d{3})+(?!\d))/g, ',');
    return (neg ? '-' : '') + parts.join('.');
  }

  function formatMoney(val, currency) {
    var cur = currency || 'IQD';
    var lbl = cur === 'IQD' ? 'د.ع' : (cur === 'USD' ? '$' : cur);
    return formatNumber(val) + ' ' + lbl;
  }

  function formatDate(ms) {
    if (!ms) return '-';
    var d = new Date(Number(ms));
    if (isNaN(d.getTime())) return '-';
    var y = d.getFullYear();
    var m = ('0' + (d.getMonth() + 1)).slice(-2);
    var day = ('0' + d.getDate()).slice(-2);
    return y + '-' + m + '-' + day;
  }

  function formatDateTime(ms) {
    if (!ms) return '-';
    var d = new Date(Number(ms));
    if (isNaN(d.getTime())) return '-';
    var h = ('0' + d.getHours()).slice(-2);
    var min = ('0' + d.getMinutes()).slice(-2);
    return formatDate(ms) + ' ' + h + ':' + min;
  }

  function normalizeChannelUrl(raw) {
    var s = String(raw || '').trim();
    if (!s) return '';
    if (s.charAt(0) === '@') return 'https://t.me/' + s.slice(1).trim();
    if (s.indexOf('http://') === 0 || s.indexOf('https://') === 0) return s;
    if (s.indexOf('t.me/') === 0) return 'https://' + s;
    return s;
  }

  function buildWhatsAppUrl(phone) {
    var digits = String(phone || '').replace(/\D+/g, '');
    if (!digits) return '';
    if (digits.indexOf('00') === 0) digits = digits.slice(2);
    else if (digits.charAt(0) === '0' && digits.length >= 10) digits = '964' + digits.slice(1);
    return 'https://wa.me/' + digits;
  }

  function generateNextSerialBarcode(existingSkus) {
    var maxNum = 100;
    (existingSkus || []).forEach(function (sku) {
      var m = /^ALM-(\d+)$/i.exec(String(sku || '').trim());
      if (m) {
        var num = parseInt(m[1], 10);
        if (num > maxNum) maxNum = num;
      }
    });
    var next = String(maxNum + 1);
    while (next.length < 6) next = '0' + next;
    return 'ALM-' + next;
  }

  function utf8ToBase64(str) {
    if (typeof Buffer !== 'undefined') {
      return Buffer.from(String(str), 'utf8').toString('base64');
    }
    var bytes = new TextEncoder().encode(String(str));
    var bin = '';
    for (var i = 0; i < bytes.length; i++) {
      bin += String.fromCharCode(bytes[i]);
    }
    return btoa(bin);
  }

  function base64ToUtf8(b64) {
    if (!b64) return '';
    if (typeof Buffer !== 'undefined') {
      return Buffer.from(String(b64).trim(), 'base64').toString('utf8');
    }
    var bin = atob(String(b64).trim());
    var bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) {
      bytes[i] = bin.charCodeAt(i);
    }
    return new TextDecoder('utf-8').decode(bytes);
  }

  // --- Product Category Helper (exact match to SystemEntities.kt) ---
  var ProductCategoryHelper = {
    DEFAULT_CATEGORY: 'عام',
    DELIMITER: '|',
    DEFAULT_CATEGORIES: ['عام', 'حواسيب', 'إلكترونيات', 'موبايلات', 'ملابس', 'مواد غذائية', 'أجهزة منزلية', 'عطور وتجميل', 'قطع غيار'],
    get DEFAULT_CATEGORIES_CSV() { return this.DEFAULT_CATEGORIES.join('|'); },
    parseCategories: function (csv) {
      if (!csv || !String(csv).trim()) return this.DEFAULT_CATEGORIES.slice();
      var raw = String(csv).split('|');
      var out = [];
      for (var i = 0; i < raw.length; i++) {
        var c = raw[i].trim();
        if (c && out.indexOf(c) === -1) out.push(c);
      }
      if (!out.length) return this.DEFAULT_CATEGORIES.slice();
      if (out.indexOf(this.DEFAULT_CATEGORY) === -1) out.unshift(this.DEFAULT_CATEGORY);
      return out;
    },
    encodeCategories: function (list) {
      var out = [];
      (list || []).forEach(function (x) {
        var c = String(x || '').replace(/\|/g, ' ').trim();
        if (c && out.indexOf(c) === -1) out.push(c);
      });
      if (out.indexOf(this.DEFAULT_CATEGORY) === -1) out.unshift(this.DEFAULT_CATEGORY);
      return out.join('|');
    },
    addCategory: function (csv, name) {
      var clean = String(name || '').replace(/\|/g, ' ').trim();
      var cur = this.parseCategories(csv);
      if (!clean) return this.encodeCategories(cur);
      var exists = cur.some(function (c) { return c.toLowerCase() === clean.toLowerCase(); });
      if (!exists) cur.push(clean);
      return this.encodeCategories(cur);
    },
    removeCategory: function (csv, name) {
      var clean = String(name || '').trim();
      if (!clean || clean === this.DEFAULT_CATEGORY) return this.encodeCategories(this.parseCategories(csv));
      var next = this.parseCategories(csv).filter(function (c) { return c !== clean; });
      return this.encodeCategories(next);
    }
  };

  // --- Multi-Level Unit Packaging Helper (exact match to ProductEntities.kt) ---
  var UnitPackHelper = {
    presets: [
      { labelAr: 'قطعة فقط', baseUnit: 'قطعة', midUnitName: '', midUnitFactor: 0, largeUnitName: '', largeUnitFactor: 0, largeContainsMid: 0 },
      { labelAr: 'درزن (12) + كارتون (25 درزن)', baseUnit: 'قطعة', midUnitName: 'درزن', midUnitFactor: 12, largeUnitName: 'كارتون', largeUnitFactor: 300, largeContainsMid: 25 },
      { labelAr: 'درزن (12) + كارتون (12 درزن)', baseUnit: 'قطعة', midUnitName: 'درزن', midUnitFactor: 12, largeUnitName: 'كارتون', largeUnitFactor: 144, largeContainsMid: 12 },
      { labelAr: 'باكيت (10) + كارتون (20 باكيت)', baseUnit: 'قطعة', midUnitName: 'باكيت', midUnitFactor: 10, largeUnitName: 'كارتون', largeUnitFactor: 200, largeContainsMid: 20 },
      { labelAr: 'قطعة + كارتون (24 قطعة)', baseUnit: 'قطعة', midUnitName: '', midUnitFactor: 0, largeUnitName: 'كارتون', largeUnitFactor: 24, largeContainsMid: 0 }
    ],
    effectiveMidFactor: function (p) {
      return (p && p.midUnitName && Number(p.midUnitFactor) > 1) ? Number(p.midUnitFactor) : 0;
    },
    effectiveLargeFactor: function (p) {
      if (!p || !p.largeUnitName) return 0;
      var mid = this.effectiveMidFactor(p);
      if (mid > 0 && Number(p.largeUnitContainsMid) > 0) return round2(Number(p.largeUnitContainsMid) * mid);
      return Number(p.largeUnitFactor) > 1 ? Number(p.largeUnitFactor) : 0;
    },
    hasPackaging: function (p) {
      return this.effectiveMidFactor(p) > 1 || this.effectiveLargeFactor(p) > 1;
    },
    composeBaseQuantity: function (largeQty, midQty, baseQty, p) {
      var lf = this.effectiveLargeFactor(p);
      var mf = this.effectiveMidFactor(p);
      return round2((Number(largeQty) || 0) * lf + (Number(midQty) || 0) * mf + (Number(baseQty) || 0));
    },
    decomposeBaseQuantity: function (totalBaseQty, p) {
      var rem = Math.max(0, round2(totalBaseQty));
      var lf = this.effectiveLargeFactor(p);
      var mf = this.effectiveMidFactor(p);
      var large = 0, mid = 0;
      if (lf > 1) {
        large = Math.floor((rem + 1e-6) / lf);
        rem = round2(rem - large * lf);
      }
      if (mf > 1) {
        mid = Math.floor((rem + 1e-6) / mf);
        rem = round2(rem - mid * mf);
      }
      if (rem < 0.005) rem = 0;
      return { large: large, mid: mid, base: rem };
    },
    formatMixedQuantityAr: function (totalBaseQty, p) {
      if (!p) return formatNumber(totalBaseQty);
      if (!this.hasPackaging(p)) return formatNumber(totalBaseQty) + ' ' + (p.unit || 'قطعة');
      var parts = this.decomposeBaseQuantity(totalBaseQty, p);
      var segs = [];
      if (parts.large > 0) segs.push(parts.large + ' ' + p.largeUnitName);
      if (parts.mid > 0) segs.push(parts.mid + ' ' + p.midUnitName);
      if (parts.base > 0 || segs.length === 0) segs.push(formatNumber(parts.base) + ' ' + (p.unit || 'قطعة'));
      return segs.join(' و ');
    },
    formatUnitHierarchyAr: function (p) {
      if (!this.hasPackaging(p)) return (p && p.unit ? p.unit : 'قطعة') + ' = 1';
      var segs = [(p.unit || 'قطعة') + ' = 1'];
      var mf = this.effectiveMidFactor(p);
      var lf = this.effectiveLargeFactor(p);
      if (mf > 1) segs.push(p.midUnitName + ' = ' + formatNumber(mf) + ' ' + (p.unit || 'قطعة'));
      if (lf > 1) {
        if (mf > 1 && Number(p.largeUnitContainsMid) > 0) {
          segs.push(p.largeUnitName + ' = ' + formatNumber(p.largeUnitContainsMid) + ' ' + p.midUnitName + ' (' + formatNumber(lf) + ' ' + (p.unit || 'قطعة') + ')');
        } else {
          segs.push(p.largeUnitName + ' = ' + formatNumber(lf) + ' ' + (p.unit || 'قطعة'));
        }
      }
      return segs.join(' • ');
    }
  };

  // --- Standard 27-Account Chart of Accounts (Exact match to DatabaseSeeder.kt) ---
  function defaultChartOfAccounts() {
    var list = [
      { code: '1101', nameAr: 'الصندوق الرئيسي (دينار)', nameEn: 'Main Cash IQD', type: 'ASSET', parentCode: '1100', currency: 'IQD', isSystem: true },
      { code: '1102', nameAr: 'صندوق الدولار (USD)', nameEn: 'Cash USD', type: 'ASSET', parentCode: '1100', currency: 'USD', isSystem: true },
      { code: '1103', nameAr: 'الحساب المصرفي / البنك', nameEn: 'Bank Account', type: 'ASSET', parentCode: '1100', currency: 'IQD', isSystem: true },
      { code: '1110', nameAr: 'ذمم العملاء (المدينون)', nameEn: 'Accounts Receivable', type: 'ASSET', parentCode: '1100', currency: 'IQD', isSystem: true },
      { code: '1120', nameAr: 'المخزون السلعي', nameEn: 'Merchandise Inventory', type: 'ASSET', parentCode: '1100', currency: 'IQD', isSystem: true },
      { code: '1201', nameAr: 'الأثاث والتجهيزات', nameEn: 'Furniture & Fixtures', type: 'ASSET', parentCode: '1200', currency: 'IQD', isSystem: false },
      { code: '1202', nameAr: 'الأجهزة والمعدات', nameEn: 'Equipment', type: 'ASSET', parentCode: '1200', currency: 'IQD', isSystem: false },

      { code: '2101', nameAr: 'ذمم الموردين (الدائنون)', nameEn: 'Accounts Payable', type: 'LIABILITY', parentCode: '2100', currency: 'IQD', isSystem: true },
      { code: '2102', nameAr: 'ضرائب مستحقة الدفع', nameEn: 'Tax Payable', type: 'LIABILITY', parentCode: '2100', currency: 'IQD', isSystem: true },
      { code: '2103', nameAr: 'مصاريف ورواتب مستحقة', nameEn: 'Accrued Expenses', type: 'LIABILITY', parentCode: '2100', currency: 'IQD', isSystem: false },
      { code: '2201', nameAr: 'قروض والتزامات طويلة الأجل', nameEn: 'Long-Term Loans', type: 'LIABILITY', parentCode: '2200', currency: 'IQD', isSystem: false },

      { code: '3101', nameAr: 'رأس المال', nameEn: 'Owner Capital', type: 'EQUITY', parentCode: '3100', currency: 'IQD', isSystem: true },
      { code: '3102', nameAr: 'الأرباح المحتجزة', nameEn: 'Retained Earnings', type: 'EQUITY', parentCode: '3100', currency: 'IQD', isSystem: true },
      { code: '3103', nameAr: 'المسحوبات الشخصية', nameEn: 'Owner Drawings', type: 'EQUITY', parentCode: '3100', currency: 'IQD', isSystem: false },

      { code: '4101', nameAr: 'إيرادات المبيعات', nameEn: 'Sales Revenue', type: 'REVENUE', parentCode: '4100', currency: 'IQD', isSystem: true },
      { code: '4102', nameAr: 'إيرادات الخدمات والعمولات', nameEn: 'Service Revenue', type: 'REVENUE', parentCode: '4100', currency: 'IQD', isSystem: false },
      { code: '4103', nameAr: 'خصم مكتسب (مشتريات)', nameEn: 'Purchase Discounts', type: 'REVENUE', parentCode: '4100', currency: 'IQD', isSystem: true },
      { code: '4104', nameAr: 'إيرادات أخرى', nameEn: 'Other Revenue', type: 'REVENUE', parentCode: '4100', currency: 'IQD', isSystem: false },

      { code: '5101', nameAr: 'تكلفة البضاعة المباعة', nameEn: 'Cost of Goods Sold', type: 'EXPENSE', parentCode: '5100', currency: 'IQD', isSystem: true },
      { code: '5201', nameAr: 'الرواتب والأجور', nameEn: 'Salaries & Wages', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: false },
      { code: '5202', nameAr: 'الإيجارات', nameEn: 'Rent Expense', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: false },
      { code: '5203', nameAr: 'الكهرباء والماء والإنترنت', nameEn: 'Utilities Expense', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: false },
      { code: '5204', nameAr: 'النقل والتوصيل', nameEn: 'Transport & Delivery', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: false },
      { code: '5205', nameAr: 'الصيانة والتشغيل', nameEn: 'Maintenance', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: false },
      { code: '5206', nameAr: 'التسويق والإعلان', nameEn: 'Marketing Expense', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: false },
      { code: '5207', nameAr: 'خصم مسموح به (مبيعات)', nameEn: 'Sales Discounts', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: true },
      { code: '5208', nameAr: 'مصاريف نثرية وعامة', nameEn: 'General Expenses', type: 'EXPENSE', parentCode: '5200', currency: 'IQD', isSystem: true }
    ];
    return list.map(function (a, i) {
      return Object.assign({ id: i + 1, isActive: true }, a);
    });
  }

  function defaultUsers() {
    return [
      { id: 1, fullName: 'المدير العام', username: 'admin', pinHash: '', role: 'ADMIN', isActive: true },
      { id: 2, fullName: 'المحاسب الرئيسي', username: 'accountant', pinHash: '', role: 'ACCOUNTANT', isActive: true },
      { id: 3, fullName: 'موظف المبيعات', username: 'cashier', pinHash: '', role: 'CASHIER', isActive: true }
    ];
  }

  function defaultSettings() {
    return {
      id: 1,
      companyName: 'شركة الميزان للتجارة العامة',
      businessActivity: 'تجارة عامة وخدمات محاسبية',
      phone: '',
      address: 'بغداد - العراق',
      taxNumber: '',
      baseCurrency: 'IQD',
      secondaryCurrency: 'USD',
      exchangeRate: 1500.0,
      defaultTaxRate: 0.0,
      pinEnabled: false,
      darkMode: false,
      invoiceFooter: 'شكراً لتعاملكم معنا — البضاعة المباعة ترد أو تستبدل خلال 7 أيام وفق الشروط.',
      bridgeHost: '',
      bridgePort: 9191,
      bridgeToken: '',
      defaultA4Printer: '',
      defaultTsplPrinter: '',
      labelWidthMm: 50,
      labelHeightMm: 30,
      labelGapMm: 2,
      labelDensity: 10,
      labelPrintAlgorithm: 'TSPL',
      labelTextScale: 1.0,
      qrChannelLabel: 'قناة التلغرام',
      qrChannelUrl: '',
      showQrOnInvoices: true,
      qrSecondaryLabel: 'حساب إضافي / واتساب',
      qrSecondaryUrl: '',
      showSecondaryQrOnInvoices: false,
      invoiceQrSizePt: 66,
      bridgeMonochromeOnly: true,
      bridgePrintDpi: 600,
      bridgeArchivePdf: true,
      invoiceTitleSale: 'فاتورة مبيعات',
      invoiceFontScale: 1.0,
      invoiceHeaderSubFontScale: 1.35,
      invoiceMarginPt: 28,
      invoiceShowPriceTier: true,
      invoiceShowItemUnit: true,
      invoiceShowNotes: true,
      invoiceShowRemaining: true,
      invoiceShowSignatureLine: true,
      invoiceShowTaxNumber: true,
      invoiceCopiesDefault: 1,
      syncEnabled: true,
      syncMode: 'WINDOWS_BRIDGE',
      syncShopCode: 'almizan_shop',
      syncCloudUrl: '',
      syncApiKey: '',
      productCategoriesCsv: ProductCategoryHelper.DEFAULT_CATEGORIES_CSV,
      invoiceDefaultNote: ''
    };
  }

  function sanitizeSettings(raw, fallback) {
    var base = Object.assign({}, defaultSettings(), fallback || {});
    if (!raw || typeof raw !== 'object') return base;
    var s = Object.assign({}, base, raw);
    s.id = 1;
    s.companyName = (s.companyName && String(s.companyName).trim()) ? String(s.companyName) : base.companyName;
    s.baseCurrency = (s.baseCurrency && String(s.baseCurrency).trim()) ? String(s.baseCurrency) : 'IQD';
    s.secondaryCurrency = (s.secondaryCurrency && String(s.secondaryCurrency).trim()) ? String(s.secondaryCurrency) : 'USD';
    s.exchangeRate = Number(s.exchangeRate) > 0 ? Number(s.exchangeRate) : 1500.0;
    s.defaultTaxRate = Number(s.defaultTaxRate) >= 0 ? Number(s.defaultTaxRate) : 0.0;
    s.labelWidthMm = Math.max(20, Math.min(110, Number(s.labelWidthMm) || 50));
    s.labelHeightMm = Math.max(15, Math.min(100, Number(s.labelHeightMm) || 30));
    s.labelGapMm = Math.max(1, Math.min(10, Number(s.labelGapMm) || 2));
    s.labelDensity = Math.max(1, Math.min(15, Number(s.labelDensity) || 10));
    s.labelPrintAlgorithm = LabelPrintAlgorithm.normalize(s.labelPrintAlgorithm);
    s.labelTextScale = Math.max(0.65, Math.min(1.60, Number(s.labelTextScale) > 0 ? Number(s.labelTextScale) : 1.0));
    s.invoiceQrSizePt = Math.max(44, Math.min(96, Number(s.invoiceQrSizePt) || 66));
    s.bridgePrintDpi = Math.max(150, Math.min(600, Number(s.bridgePrintDpi) || 600));
    s.invoiceFontScale = Math.max(0.85, Math.min(1.35, Number(s.invoiceFontScale) || 1.0));
    s.invoiceHeaderSubFontScale = Math.max(0.85, Math.min(2.00, Number(s.invoiceHeaderSubFontScale) > 0 ? Number(s.invoiceHeaderSubFontScale) : 1.35));
    s.invoiceMarginPt = Math.max(16, Math.min(44, Number(s.invoiceMarginPt) || 28));
    s.invoiceCopiesDefault = Math.max(1, Math.min(20, Number(s.invoiceCopiesDefault) || 1));
    s.productCategoriesCsv = ProductCategoryHelper.encodeCategories(ProductCategoryHelper.parseCategories(s.productCategoriesCsv));
    s.invoiceDefaultNote = s.invoiceDefaultNote != null ? String(s.invoiceDefaultNote) : '';
    return s;
  }

  function createEmptyDatabase() {
    return {
      nextId: 1000,
      settings: defaultSettings(),
      accounts: defaultChartOfAccounts(),
      users: defaultUsers(),
      contacts: [],
      products: [],
      journalEntries: [],
      journalLines: [],
      invoices: [],
      invoiceItems: [],
      vouchers: [],
      installments: [],
      stockMovements: [],
      appliedEventIds: {},
      lastSeq: 0,
      snapshotId: ''
    };
  }

  function allocId(db) {
    db.nextId = (db.nextId || 1000) + 1;
    return db.nextId;
  }

  function recalcNextId(db) {
    var m = 1000;
    function scan(arr) {
      if (!Array.isArray(arr)) return;
      for (var i = 0; i < arr.length; i++) {
        var id = Number(arr[i] && arr[i].id) || 0;
        if (id > m) m = id;
      }
    }
    scan(db.accounts); scan(db.users); scan(db.contacts); scan(db.products);
    scan(db.journalEntries); scan(db.journalLines); scan(db.invoices);
    scan(db.invoiceItems); scan(db.vouchers); scan(db.installments); scan(db.stockMovements);
    db.nextId = m + 1;
  }

  function hydrateFromBackup(backupObj) {
    var db = createEmptyDatabase();
    if (!backupObj || typeof backupObj !== 'object') return db;
    db.settings = sanitizeSettings(backupObj.settings, db.settings);
    if (Array.isArray(backupObj.accounts) && backupObj.accounts.length) db.accounts = backupObj.accounts.map(function (x) { return Object.assign({}, x); });
    if (Array.isArray(backupObj.users) && backupObj.users.length) db.users = backupObj.users.map(function (x) { return Object.assign({}, x); });
    db.contacts = Array.isArray(backupObj.contacts) ? backupObj.contacts.map(function (x) { return Object.assign({}, x); }) : [];
    db.products = Array.isArray(backupObj.products) ? backupObj.products.map(function (x) { return Object.assign({}, x); }) : [];
    db.journalEntries = Array.isArray(backupObj.journalEntries) ? backupObj.journalEntries.map(function (x) { return Object.assign({}, x); }) : [];
    db.journalLines = Array.isArray(backupObj.journalLines) ? backupObj.journalLines.map(function (x) { return Object.assign({}, x); }) : [];
    db.invoices = Array.isArray(backupObj.invoices) ? backupObj.invoices.map(function (x) { return Object.assign({}, x); }) : [];
    db.invoiceItems = Array.isArray(backupObj.invoiceItems) ? backupObj.invoiceItems.map(function (x) { return Object.assign({}, x); }) : [];
    db.vouchers = Array.isArray(backupObj.vouchers) ? backupObj.vouchers.map(function (x) { return Object.assign({}, x); }) : [];
    db.installments = Array.isArray(backupObj.installments) ? backupObj.installments.map(function (x) { return Object.assign({}, x); }) : [];
    db.stockMovements = Array.isArray(backupObj.stockMovements) ? backupObj.stockMovements.map(function (x) { return Object.assign({}, x); }) : [];
    recalcNextId(db);
    return db;
  }

  function exportBackupPayload(db) {
    return {
      version: 1,
      exportedAtMillis: Date.now(),
      settings: sanitizeSettings(db.settings),
      accounts: db.accounts,
      users: db.users,
      contacts: db.contacts,
      products: db.products,
      journalEntries: db.journalEntries,
      journalLines: db.journalLines,
      invoices: db.invoices,
      invoiceItems: db.invoiceItems,
      vouchers: db.vouchers,
      installments: db.installments,
      stockMovements: db.stockMovements
    };
  }

  function findAccountByCode(db, code) {
    for (var i = 0; i < db.accounts.length; i++) {
      if (db.accounts[i].code === code) return db.accounts[i];
    }
    return null;
  }

  function findAccountById(db, id) {
    for (var i = 0; i < db.accounts.length; i++) {
      if (db.accounts[i].id === id) return db.accounts[i];
    }
    return null;
  }

  function findProductByNaturalKey(db, sku, name) {
    var cleanSku = String(sku || '').trim();
    var cleanName = String(name || '').trim();
    if (cleanSku) {
      for (var i = 0; i < db.products.length; i++) {
        if (String(db.products[i].sku || '').trim() === cleanSku) return db.products[i];
      }
    }
    if (cleanName) {
      for (var j = 0; j < db.products.length; j++) {
        if (String(db.products[j].name || '').trim() === cleanName) return db.products[j];
      }
    }
    return null;
  }

  function findContactByNaturalKey(db, name, type) {
    var cleanName = String(name || '').trim();
    if (!cleanName) return null;
    if (type) {
      for (var i = 0; i < db.contacts.length; i++) {
        if (String(db.contacts[i].name || '').trim() === cleanName && db.contacts[i].type === type) return db.contacts[i];
      }
    }
    for (var j = 0; j < db.contacts.length; j++) {
      if (String(db.contacts[j].name || '').trim() === cleanName) return db.contacts[j];
    }
    return null;
  }

  function isBalanced(lines) {
    if (!lines || lines.length < 2) return false;
    var dr = 0, cr = 0;
    for (var i = 0; i < lines.length; i++) {
      dr = round2(dr + (Number(lines[i].debit) || 0));
      cr = round2(cr + (Number(lines[i].credit) || 0));
    }
    return dr > 0 && Math.abs(dr - cr) < EPSILON;
  }

  function postJournalInternal(db, entryObj, lineDrafts) {
    if (!isBalanced(lineDrafts)) return null;
    var entryId = allocId(db);
    var entryNumber = entryObj.entryNumber || ('JE-PC-' + (db.journalEntries.length + 1));
    db.journalEntries.push({
      id: entryId,
      entryNumber: entryNumber,
      dateMillis: entryObj.dateMillis || Date.now(),
      description: entryObj.description || '',
      referenceType: entryObj.referenceType || 'MANUAL',
      referenceId: entryObj.referenceId != null ? entryObj.referenceId : null,
      currency: entryObj.currency || db.settings.baseCurrency,
      exchangeRate: Number(entryObj.exchangeRate) > 0 ? Number(entryObj.exchangeRate) : db.settings.exchangeRate,
      createdBy: entryObj.createdBy || 'المدير',
      isReversed: false
    });
    for (var i = 0; i < lineDrafts.length; i++) {
      var l = lineDrafts[i];
      db.journalLines.push({
        id: allocId(db),
        entryId: entryId,
        accountId: l.accountId,
        debit: round2(l.debit || 0),
        credit: round2(l.credit || 0),
        foreignAmount: round2(l.foreignAmount || (l.debit || l.credit || 0)),
        currency: l.currency || db.settings.baseCurrency,
        memo: l.memo || '',
        contactId: l.contactId != null ? l.contactId : null
      });
    }
    return entryId;
  }

  function calculateInvoice(items, discountAmount, taxRatePercent, paidAmount, currency, baseCurrency, exchangeRate) {
    var subtotal = 0;
    for (var i = 0; i < items.length; i++) {
      subtotal = round2(subtotal + round2((Number(items[i].quantity) || 0) * (Number(items[i].unitPrice) || 0)));
    }
    var disc = Math.max(0, Math.min(round2(discountAmount || 0), subtotal));
    var taxable = Math.max(0, round2(subtotal - disc));
    var tax = round2(taxable * (Math.max(0, Number(taxRatePercent) || 0) / 100));
    var total = round2(taxable + tax);
    var paid = Math.max(0, Math.min(round2(paidAmount || 0), total));
    var rem = round2(Math.max(0, total - paid));
    var totalBase = toBaseCurrency(total, currency, baseCurrency, exchangeRate);
    var paidBase = toBaseCurrency(paid, currency, baseCurrency, exchangeRate);
    var remBase = round2(Math.max(0, totalBase - paidBase));
    var status = rem <= EPSILON ? InvoiceStatus.PAID : (paid > EPSILON ? InvoiceStatus.PARTIAL : InvoiceStatus.UNPAID);
    return {
      subtotal: subtotal,
      discountAmount: disc,
      taxAmount: tax,
      totalAmount: total,
      paidAmount: paid,
      remainingAmount: rem,
      totalBaseAmount: totalBase,
      paidBaseAmount: paidBase,
      remainingBaseAmount: remBase,
      status: status
    };
  }

  function computeWeightedAverageCost(currentStock, currentCostBase, addedQty, addedUnitCostBase) {
    var curQty = Math.max(0, Number(currentStock) || 0);
    var addQty = Math.max(0, Number(addedQty) || 0);
    if (addQty <= 0) return round2(currentCostBase || 0);
    if (curQty <= 0) return round2(addedUnitCostBase || 0);
    return round2(((curQty * (Number(currentCostBase) || 0)) + (addQty * (Number(addedUnitCostBase) || 0))) / (curQty + addQty));
  }

  function applySyncEvent(db, ev) {
    if (!ev || !ev.eventId || !ev.opType) return false;
    if (db.appliedEventIds[ev.eventId]) return false;

    var payload = ev.payload;
    if (!payload && ev.payloadJson) {
      try { payload = JSON.parse(ev.payloadJson); } catch (e) { return false; }
    }
    if (!payload && ev.payloadBase64) {
      try { payload = JSON.parse(base64ToUtf8(ev.payloadBase64)); } catch (e) { return false; }
    }
    if (!payload || typeof payload !== 'object') return false;

    var baseCur = db.settings.baseCurrency || 'IQD';
    var actor = ev.actor || 'المدير';

    switch (ev.opType) {
      case SyncOpType.PRODUCT_UPSERT: {
        var existing = findProductByNaturalKey(db, payload.previousSku, payload.previousName) ||
                       findProductByNaturalKey(db, payload.sku, payload.name);
        var importer = payload.importerName ? findContactByNaturalKey(db, payload.importerName, ContactType.IMPORTER) || findContactByNaturalKey(db, payload.importerName, null) : null;
        if (!existing) {
          var initStock = payload.isNew ? (Number(payload.openingStock) || 0) : Math.max(0, Number(payload.stockDelta) || 0);
          var prod = {
            id: allocId(db),
            sku: String(payload.sku || '').trim(),
            name: String(payload.name || '').trim(),
            category: String(payload.category || 'عام').trim() || 'عام',
            unit: String(payload.unit || 'قطعة').trim() || 'قطعة',
            purchasePrice: round2(payload.purchasePrice || 0),
            wholesalePrice: round2(payload.wholesalePrice || 0),
            salePrice: round2(payload.salePrice || 0),
            importerId: importer ? importer.id : null,
            importerName: String(payload.importerName || ''),
            importCostUsd: round2(payload.importCostUsd || 0),
            imagePath1: '',
            imagePath2: '',
            stockQuantity: round2(initStock),
            minStockLevel: round2(payload.minStockLevel != null ? payload.minStockLevel : 5),
            midUnitName: String(payload.midUnitName || ''),
            midUnitFactor: round2(payload.midUnitFactor || 0),
            largeUnitName: String(payload.largeUnitName || ''),
            largeUnitFactor: round2(payload.largeUnitFactor || 0),
            largeUnitContainsMid: round2(payload.largeUnitContainsMid || 0),
            isActive: payload.isActive !== false
          };
          db.products.push(prod);
          if (prod.stockQuantity > 0 && prod.purchasePrice > 0) {
            var val = round2(prod.stockQuantity * prod.purchasePrice);
            var invAcc = findAccountByCode(db, SystemAccountCode.INVENTORY);
            var capAcc = findAccountByCode(db, SystemAccountCode.OWNERS_CAPITAL);
            if (invAcc && capAcc) {
              postJournalInternal(db, {
                dateMillis: ev.timestampMillis || ev.ts || Date.now(),
                description: 'رصيد افتتاحي للمخزون - ' + prod.name,
                referenceType: 'OPENING',
                referenceId: prod.id,
                currency: baseCur,
                exchangeRate: db.settings.exchangeRate,
                createdBy: actor
              }, [
                { accountId: invAcc.id, debit: val, foreignAmount: val, currency: baseCur, memo: 'مخزون افتتاحي ' + prod.name },
                { accountId: capAcc.id, credit: val, foreignAmount: val, currency: baseCur, memo: 'رأس مال افتتاحي' }
              ]);
            }
            db.stockMovements.push({
              id: allocId(db),
              productId: prod.id,
              productName: prod.name,
              dateMillis: ev.timestampMillis || ev.ts || Date.now(),
              type: 'ADJUSTMENT_IN',
              quantityDelta: prod.stockQuantity,
              unitCostBase: prod.purchasePrice,
              referenceNumber: 'OPEN-' + prod.id,
              notes: 'رصيد افتتاحي'
            });
          }
        } else {
          existing.sku = String(payload.sku || existing.sku || '').trim();
          existing.name = String(payload.name || existing.name || '').trim();
          existing.category = String(payload.category || existing.category || 'عام').trim() || 'عام';
          existing.unit = String(payload.unit || existing.unit || 'قطعة').trim() || 'قطعة';
          existing.purchasePrice = round2(payload.purchasePrice != null ? payload.purchasePrice : existing.purchasePrice);
          existing.wholesalePrice = round2(payload.wholesalePrice != null ? payload.wholesalePrice : existing.wholesalePrice);
          existing.salePrice = round2(payload.salePrice != null ? payload.salePrice : existing.salePrice);
          if (importer) existing.importerId = importer.id;
          existing.importerName = payload.importerName != null ? String(payload.importerName) : existing.importerName;
          existing.importCostUsd = round2(payload.importCostUsd != null ? payload.importCostUsd : existing.importCostUsd);
          existing.stockQuantity = round2(Math.max(0, (Number(existing.stockQuantity) || 0) + (Number(payload.stockDelta) || 0)));
          existing.minStockLevel = round2(payload.minStockLevel != null ? payload.minStockLevel : existing.minStockLevel);
          existing.midUnitName = payload.midUnitName != null ? String(payload.midUnitName) : existing.midUnitName;
          existing.midUnitFactor = round2(payload.midUnitFactor != null ? payload.midUnitFactor : existing.midUnitFactor);
          existing.largeUnitName = payload.largeUnitName != null ? String(payload.largeUnitName) : existing.largeUnitName;
          existing.largeUnitFactor = round2(payload.largeUnitFactor != null ? payload.largeUnitFactor : existing.largeUnitFactor);
          existing.largeUnitContainsMid = round2(payload.largeUnitContainsMid != null ? payload.largeUnitContainsMid : existing.largeUnitContainsMid);
          if (payload.isActive != null) existing.isActive = Boolean(payload.isActive);
        }
        break;
      }

      case SyncOpType.STOCK_ADJUST: {
        var prodA = findProductByNaturalKey(db, payload.productSku, payload.productName);
        var delta = Number(payload.quantityDelta) || 0;
        if (prodA && Math.abs(delta) > 0.0001) {
          prodA.stockQuantity = round2(Math.max(0, (Number(prodA.stockQuantity) || 0) + delta));
          var adjVal = round2(Math.abs(delta) * (Number(prodA.purchasePrice) || 0));
          var invA = findAccountByCode(db, SystemAccountCode.INVENTORY);
          var gainA = findAccountByCode(db, SystemAccountCode.OTHER_REVENUE);
          var lossA = findAccountByCode(db, SystemAccountCode.GENERAL_EXPENSE);
          if (adjVal > EPSILON && invA && gainA && lossA) {
            var adjLines = delta > 0
              ? [
                  { accountId: invA.id, debit: adjVal, foreignAmount: adjVal, currency: baseCur, memo: 'تسوية زيادة مخزون ' + prodA.name },
                  { accountId: gainA.id, credit: adjVal, foreignAmount: adjVal, currency: baseCur, memo: 'فائض جرد مخزني' }
                ]
              : [
                  { accountId: lossA.id, debit: adjVal, foreignAmount: adjVal, currency: baseCur, memo: 'عجز/تلف مخزون ' + prodA.name },
                  { accountId: invA.id, credit: adjVal, foreignAmount: adjVal, currency: baseCur, memo: 'تخفيض مخزون ' + prodA.name }
                ];
            postJournalInternal(db, {
              dateMillis: ev.timestampMillis || ev.ts || Date.now(),
              description: 'تسوية مخزنية: ' + prodA.name + (payload.notes ? ' (' + payload.notes + ')' : ''),
              referenceType: 'ADJUSTMENT',
              referenceId: prodA.id,
              currency: baseCur,
              exchangeRate: db.settings.exchangeRate,
              createdBy: payload.createdBy || actor
            }, adjLines);
          }
          db.stockMovements.push({
            id: allocId(db),
            productId: prodA.id,
            productName: prodA.name,
            dateMillis: ev.timestampMillis || ev.ts || Date.now(),
            type: delta > 0 ? 'ADJUSTMENT_IN' : 'ADJUSTMENT_OUT',
            quantityDelta: delta,
            unitCostBase: prodA.purchasePrice || 0,
            referenceNumber: 'ADJ-' + prodA.id,
            notes: payload.notes || ''
          });
        }
        break;
      }

      case SyncOpType.CONTACT_UPSERT: {
        var existingC = findContactByNaturalKey(db, payload.previousName, payload.previousType) ||
                        findContactByNaturalKey(db, payload.name, payload.type);
        if (!existingC) {
          db.contacts.push({
            id: allocId(db),
            name: String(payload.name || '').trim(),
            type: payload.type || ContactType.CUSTOMER,
            phone: String(payload.phone || ''),
            address: String(payload.address || ''),
            email: String(payload.email || ''),
            notes: String(payload.notes || ''),
            creditLimit: round2(payload.creditLimit || 0),
            balanceBase: payload.isNew ? round2(payload.openingBalanceBase || 0) : 0
          });
        } else {
          existingC.name = String(payload.name || existingC.name).trim();
          if (payload.type) existingC.type = payload.type;
          existingC.phone = payload.phone != null ? String(payload.phone) : existingC.phone;
          existingC.address = payload.address != null ? String(payload.address) : existingC.address;
          existingC.email = payload.email != null ? String(payload.email) : existingC.email;
          existingC.notes = payload.notes != null ? String(payload.notes) : existingC.notes;
          existingC.creditLimit = round2(payload.creditLimit != null ? payload.creditLimit : existingC.creditLimit);
        }
        break;
      }

      case SyncOpType.CONTACT_DELETE: {
        var delC = findContactByNaturalKey(db, payload.name, payload.type);
        if (delC && Math.abs(delC.balanceBase || 0) < EPSILON) {
          db.contacts = db.contacts.filter(function (c) { return c.id !== delC.id; });
        }
        break;
      }

      case SyncOpType.INVOICE_CREATE: {
        var alreadyInv = db.invoices.some(function (x) { return x.invoiceNumber === payload.invoiceNumber; });
        if (!alreadyInv && Array.isArray(payload.items) && payload.items.length > 0) {
          var isSale = payload.type === InvoiceType.SALE;
          var contact = null;
          if (payload.hasContact && payload.contactName) {
            contact = findContactByNaturalKey(db, payload.contactName, payload.contactType);
            if (!contact) {
              contact = {
                id: allocId(db),
                name: String(payload.contactName).trim(),
                type: payload.contactType || (isSale ? ContactType.CUSTOMER : ContactType.SUPPLIER),
                phone: '', address: '', email: '', notes: '', creditLimit: 0, balanceBase: 0
              };
              db.contacts.push(contact);
            }
          }
          var cur = payload.currency || baseCur;
          var rate = Number(payload.exchangeRate) > 0 ? Number(payload.exchangeRate) : db.settings.exchangeRate;
          var payAcc = findAccountByCode(db, payload.paymentAccountCode) || findAccountByCode(db, SystemAccountCode.CASH_IQD);
          var arAcc = findAccountByCode(db, SystemAccountCode.ACCOUNTS_RECEIVABLE);
          var apAcc = findAccountByCode(db, SystemAccountCode.ACCOUNTS_PAYABLE);
          var invAccI = findAccountByCode(db, SystemAccountCode.INVENTORY);
          var salesAcc = findAccountByCode(db, SystemAccountCode.SALES_REVENUE);
          var cogsAcc = findAccountByCode(db, SystemAccountCode.COGS);
          var taxAcc = findAccountByCode(db, SystemAccountCode.TAX_PAYABLE);
          var sDiscAcc = findAccountByCode(db, SystemAccountCode.SALES_DISCOUNT);
          var pDiscAcc = findAccountByCode(db, SystemAccountCode.PURCHASE_DISCOUNT);

          var calc = calculateInvoice(payload.items, payload.discountAmount, payload.taxRatePercent, payload.paidAmount, cur, baseCur, rate);
          var invDate = payload.dateMillis || ev.timestampMillis || Date.now();
          var memo = InvoiceType.labelAr(payload.type) + ' رقم ' + payload.invoiceNumber + ' - ' + (payload.contactName || '');

          var jLines = [];
          var discBase = toBaseCurrency(calc.discountAmount, cur, baseCur, rate);
          var taxBase = toBaseCurrency(calc.taxAmount, cur, baseCur, rate);

          if (isSale) {
            var revCreditBase = round2(calc.totalBaseAmount + discBase - taxBase);
            if (calc.paidBaseAmount > EPSILON && payAcc) {
              jLines.push({ accountId: payAcc.id, debit: calc.paidBaseAmount, foreignAmount: calc.paidAmount, currency: cur, memo: 'تحصيل نقدي - ' + memo, contactId: contact ? contact.id : null });
            }
            if (calc.remainingBaseAmount > EPSILON && arAcc) {
              jLines.push({ accountId: arAcc.id, debit: calc.remainingBaseAmount, foreignAmount: calc.remainingAmount, currency: cur, memo: 'ذمم عملاء - ' + memo, contactId: contact ? contact.id : null });
            }
            if (discBase > EPSILON && sDiscAcc) {
              jLines.push({ accountId: sDiscAcc.id, debit: discBase, foreignAmount: calc.discountAmount, currency: cur, memo: 'خصم مسموح به - ' + memo });
            }
            if (revCreditBase > EPSILON && salesAcc) {
              jLines.push({ accountId: salesAcc.id, credit: revCreditBase, foreignAmount: calc.subtotal, currency: cur, memo: 'إيراد مبيعات - ' + memo });
            }
            if (taxBase > EPSILON && taxAcc) {
              jLines.push({ accountId: taxAcc.id, credit: taxBase, foreignAmount: calc.taxAmount, currency: cur, memo: 'ضريبة مبيعات مستحقة - ' + memo });
            }
            var totalCogs = 0;
            for (var ci = 0; ci < payload.items.length; ci++) {
              totalCogs = round2(totalCogs + round2((Number(payload.items[ci].quantity) || 0) * (Number(payload.items[ci].costPriceBase) || 0)));
            }
            if (totalCogs > EPSILON && cogsAcc && invAccI) {
              jLines.push({ accountId: cogsAcc.id, debit: totalCogs, foreignAmount: totalCogs, currency: baseCur, memo: 'تكلفة بضاعة مباعة - ' + memo });
              jLines.push({ accountId: invAccI.id, credit: totalCogs, foreignAmount: totalCogs, currency: baseCur, memo: 'صرف من المخزون - ' + memo });
            }
          } else {
            var invDebitBase = round2(calc.totalBaseAmount + discBase);
            if (invDebitBase > EPSILON && invAccI) {
              jLines.push({ accountId: invAccI.id, debit: invDebitBase, foreignAmount: round2(calc.totalAmount + calc.discountAmount), currency: cur, memo: 'مشتريات مخزون - ' + memo });
            }
            if (calc.paidBaseAmount > EPSILON && payAcc) {
              jLines.push({ accountId: payAcc.id, credit: calc.paidBaseAmount, foreignAmount: calc.paidAmount, currency: cur, memo: 'دفع نقدي للمورد - ' + memo, contactId: contact ? contact.id : null });
            }
            if (calc.remainingBaseAmount > EPSILON && apAcc) {
              jLines.push({ accountId: apAcc.id, credit: calc.remainingBaseAmount, foreignAmount: calc.remainingAmount, currency: cur, memo: 'ذمم موردين - ' + memo, contactId: contact ? contact.id : null });
            }
            if (discBase > EPSILON && pDiscAcc) {
              jLines.push({ accountId: pDiscAcc.id, credit: discBase, foreignAmount: calc.discountAmount, currency: cur, memo: 'خصم مكتسب - ' + memo });
            }
          }

          var entryIdI = postJournalInternal(db, {
            dateMillis: invDate,
            description: memo,
            referenceType: 'INVOICE',
            currency: cur,
            exchangeRate: rate,
            createdBy: payload.createdBy || actor
          }, jLines);

          var invId = allocId(db);
          db.invoices.push({
            id: invId,
            invoiceNumber: payload.invoiceNumber,
            type: payload.type,
            contactId: contact ? contact.id : null,
            contactName: payload.contactName || (isSale ? 'عميل نقدي' : 'مورد نقدي'),
            dateMillis: invDate,
            dueDateMillis: payload.dueDateMillis || null,
            currency: cur,
            exchangeRate: rate,
            subtotal: calc.subtotal,
            discountAmount: calc.discountAmount,
            taxRatePercent: Number(payload.taxRatePercent) || 0,
            taxAmount: calc.taxAmount,
            totalAmount: calc.totalAmount,
            paidAmount: calc.paidAmount,
            remainingAmount: calc.remainingAmount,
            totalBaseAmount: calc.totalBaseAmount,
            paidBaseAmount: calc.paidBaseAmount,
            remainingBaseAmount: calc.remainingBaseAmount,
            status: calc.status,
            notes: payload.notes || '',
            journalEntryId: entryIdI,
            createdBy: payload.createdBy || actor,
            priceTier: payload.priceTier || PriceTier.RETAIL
          });

          for (var ii = 0; ii < payload.items.length; ii++) {
            var it = payload.items[ii];
            var prodI = findProductByNaturalKey(db, it.productSku, it.productName);
            var lineQty = Number(it.quantity) || 0;
            var linePrice = Number(it.unitPrice) || 0;
            var lineTotal = round2(lineQty * linePrice);
            db.invoiceItems.push({
              id: allocId(db),
              invoiceId: invId,
              productId: prodI ? prodI.id : null,
              productName: it.productName || (prodI ? prodI.name : ''),
              unit: it.unit || (prodI ? prodI.unit : 'قطعة'),
              quantity: lineQty,
              unitPrice: linePrice,
              costPriceBase: Number(it.costPriceBase) || (prodI ? prodI.purchasePrice : 0),
              lineTotal: lineTotal,
              quantityDisplay: it.quantityDisplay || ''
            });
            if (prodI) {
              if (isSale) {
                prodI.stockQuantity = round2((Number(prodI.stockQuantity) || 0) - lineQty);
                db.stockMovements.push({
                  id: allocId(db),
                  productId: prodI.id,
                  productName: prodI.name,
                  dateMillis: invDate,
                  type: 'OUT_SALE',
                  quantityDelta: -lineQty,
                  unitCostBase: Number(it.costPriceBase) || prodI.purchasePrice || 0,
                  referenceNumber: payload.invoiceNumber,
                  notes: 'مبيعات إلى ' + (payload.contactName || '')
                });
              } else {
                var unitCostB = Number(it.costPriceBase) || toBaseCurrency(linePrice, cur, baseCur, rate);
                prodI.purchasePrice = computeWeightedAverageCost(prodI.stockQuantity, prodI.purchasePrice, lineQty, unitCostB);
                prodI.stockQuantity = round2((Number(prodI.stockQuantity) || 0) + lineQty);
                db.stockMovements.push({
                  id: allocId(db),
                  productId: prodI.id,
                  productName: prodI.name,
                  dateMillis: invDate,
                  type: 'IN_PURCHASE',
                  quantityDelta: lineQty,
                  unitCostBase: unitCostB,
                  referenceNumber: payload.invoiceNumber,
                  notes: 'مشتريات من ' + (payload.contactName || '')
                });
              }
            }
          }

          if (contact && calc.remainingBaseAmount > EPSILON) {
            contact.balanceBase = round2((Number(contact.balanceBase) || 0) + calc.remainingBaseAmount);
          }

          var instCnt = Number(payload.installmentCount) || 0;
          var instInterval = Math.max(1, Number(payload.installmentIntervalDays) || 30);
          if (calc.remainingAmount > EPSILON && instCnt > 0) {
            var eachAmt = round2(calc.remainingAmount / instCnt);
            var allocated = 0;
            var firstDue = payload.dueDateMillis || (invDate + instInterval * 86400000);
            for (var k = 1; k <= instCnt; k++) {
              var amtK = (k === instCnt) ? round2(calc.remainingAmount - allocated) : eachAmt;
              allocated = round2(allocated + amtK);
              db.installments.push({
                id: allocId(db),
                invoiceId: invId,
                invoiceNumber: payload.invoiceNumber,
                contactId: contact ? contact.id : null,
                contactName: payload.contactName || '',
                type: isSale ? 'RECEIVABLE' : 'PAYABLE',
                installmentNumber: k,
                totalInstallments: instCnt,
                dueDateMillis: firstDue + ((k - 1) * instInterval * 86400000),
                amount: amtK,
                paidAmount: 0,
                currency: cur,
                exchangeRate: rate,
                baseAmount: toBaseCurrency(amtK, cur, baseCur, rate),
                status: 'PENDING',
                paidDateMillis: null
              });
            }
          }
        }
        break;
      }

      case SyncOpType.INVOICE_VOID: {
        var targetInv = null;
        for (var vi = 0; vi < db.invoices.length; vi++) {
          if (db.invoices[vi].invoiceNumber === payload.invoiceNumber) { targetInv = db.invoices[vi]; break; }
        }
        if (targetInv && targetInv.status !== InvoiceStatus.VOID) {
          targetInv.status = InvoiceStatus.VOID;
          if (targetInv.journalEntryId) {
            var origEntry = null;
            for (var je = 0; je < db.journalEntries.length; je++) {
              if (db.journalEntries[je].id === targetInv.journalEntryId) { origEntry = db.journalEntries[je]; break; }
            }
            if (origEntry) {
              origEntry.isReversed = true;
              var origLines = db.journalLines.filter(function (l) { return l.entryId === origEntry.id; });
              var revLines = origLines.map(function (l) {
                return {
                  accountId: l.accountId,
                  debit: l.credit,
                  credit: l.debit,
                  foreignAmount: l.foreignAmount,
                  currency: l.currency,
                  memo: 'عكس: ' + l.memo,
                  contactId: l.contactId
                };
              });
              postJournalInternal(db, {
                dateMillis: ev.timestampMillis || Date.now(),
                description: 'قيد عكسي لإلغاء ' + targetInv.invoiceNumber,
                referenceType: 'REVERSAL',
                referenceId: targetInv.id,
                currency: targetInv.currency,
                exchangeRate: targetInv.exchangeRate,
                createdBy: payload.createdBy || actor
              }, revLines);
            }
          }
          var vItems = db.invoiceItems.filter(function (it) { return it.invoiceId === targetInv.id; });
          for (var xi = 0; xi < vItems.length; xi++) {
            var vit = vItems[xi];
            if (vit.productId) {
              for (var pi = 0; pi < db.products.length; pi++) {
                if (db.products[pi].id === vit.productId) {
                  var sign = targetInv.type === InvoiceType.SALE ? 1 : -1;
                  db.products[pi].stockQuantity = round2((Number(db.products[pi].stockQuantity) || 0) + sign * vit.quantity);
                  break;
                }
              }
            }
          }
          if (targetInv.contactId && targetInv.remainingBaseAmount > EPSILON) {
            for (var ci2 = 0; ci2 < db.contacts.length; ci2++) {
              if (db.contacts[ci2].id === targetInv.contactId) {
                db.contacts[ci2].balanceBase = round2((Number(db.contacts[ci2].balanceBase) || 0) - targetInv.remainingBaseAmount);
                break;
              }
            }
          }
          db.installments.forEach(function (inst) {
            if (inst.invoiceId === targetInv.id && inst.status !== 'PAID') inst.status = 'VOID';
          });
        }
        break;
      }

      case SyncOpType.INVOICE_NOTES_UPDATE: {
        for (var ni = 0; ni < db.invoices.length; ni++) {
          if (db.invoices[ni].invoiceNumber === payload.invoiceNumber) {
            db.invoices[ni].notes = String(payload.notes || '').trim();
            break;
          }
        }
        break;
      }

      case SyncOpType.VOUCHER_CREATE: {
        var alreadyV = db.vouchers.some(function (x) { return x.voucherNumber === payload.voucherNumber; });
        if (!alreadyV && Number(payload.amount) > 0) {
          var vContact = (payload.hasContact && payload.contactName) ? findContactByNaturalKey(db, payload.contactName, payload.contactType) : null;
          var linkedInv = null;
          if (payload.invoiceNumber) {
            for (var li = 0; li < db.invoices.length; li++) {
              if (db.invoices[li].invoiceNumber === payload.invoiceNumber) { linkedInv = db.invoices[li]; break; }
            }
          }
          var linkedInst = null;
          if (linkedInv && payload.installmentNumber != null) {
            for (var linst = 0; linst < db.installments.length; linst++) {
              if (db.installments[linst].invoiceId === linkedInv.id && db.installments[linst].installmentNumber === payload.installmentNumber) {
                linkedInst = db.installments[linst];
                break;
              }
            }
          }
          var cashAcc = findAccountByCode(db, payload.cashAccountCode) || findAccountByCode(db, SystemAccountCode.CASH_IQD);
          var counterAcc = findAccountByCode(db, payload.counterAccountCode) || findAccountByCode(db, SystemAccountCode.ACCOUNTS_RECEIVABLE);
          var vCur = payload.currency || baseCur;
          var vRate = Number(payload.exchangeRate) > 0 ? Number(payload.exchangeRate) : db.settings.exchangeRate;
          var vAmt = round2(payload.amount);
          var vBase = toBaseCurrency(vAmt, vCur, baseCur, vRate);
          var vDesc = String(payload.description || '').trim() || (VoucherType.labelAr(payload.type) + ' ' + (payload.contactName || '')).trim();
          var vDate = payload.dateMillis || ev.timestampMillis || Date.now();

          var vLines = [];
          if (cashAcc && counterAcc) {
            if (payload.type === VoucherType.RECEIPT) {
              vLines = [
                { accountId: cashAcc.id, debit: vBase, foreignAmount: vAmt, currency: vCur, memo: vDesc, contactId: vContact ? vContact.id : null },
                { accountId: counterAcc.id, credit: vBase, foreignAmount: vAmt, currency: vCur, memo: vDesc, contactId: vContact ? vContact.id : null }
              ];
            } else if (payload.type === VoucherType.PAYMENT || payload.type === VoucherType.EXPENSE) {
              vLines = [
                { accountId: counterAcc.id, debit: vBase, foreignAmount: vAmt, currency: vCur, memo: vDesc, contactId: vContact ? vContact.id : null },
                { accountId: cashAcc.id, credit: vBase, foreignAmount: vAmt, currency: vCur, memo: vDesc, contactId: vContact ? vContact.id : null }
              ];
            } else if (payload.type === VoucherType.TRANSFER) {
              vLines = [
                { accountId: counterAcc.id, debit: vBase, foreignAmount: vAmt, currency: vCur, memo: 'تحويل وارد - ' + vDesc },
                { accountId: cashAcc.id, credit: vBase, foreignAmount: vAmt, currency: vCur, memo: 'تحويل صادر - ' + vDesc }
              ];
            }
          }

          var vEntryId = postJournalInternal(db, {
            dateMillis: vDate,
            description: VoucherType.labelAr(payload.type) + ' رقم ' + payload.voucherNumber + ' - ' + vDesc,
            referenceType: 'VOUCHER',
            currency: vCur,
            exchangeRate: vRate,
            createdBy: payload.createdBy || actor
          }, vLines);

          db.vouchers.push({
            id: allocId(db),
            voucherNumber: payload.voucherNumber,
            type: payload.type,
            dateMillis: vDate,
            contactId: vContact ? vContact.id : null,
            contactName: payload.contactName || '',
            invoiceId: linkedInv ? linkedInv.id : null,
            installmentId: linkedInst ? linkedInst.id : null,
            cashAccountId: cashAcc ? cashAcc.id : 0,
            counterAccountId: counterAcc ? counterAcc.id : 0,
            amount: vAmt,
            currency: vCur,
            exchangeRate: vRate,
            baseAmount: vBase,
            description: vDesc,
            journalEntryId: vEntryId,
            createdBy: payload.createdBy || actor
          });

          if (vContact && (payload.type === VoucherType.RECEIPT || payload.type === VoucherType.PAYMENT)) {
            vContact.balanceBase = round2((Number(vContact.balanceBase) || 0) - vBase);
          }

          if (linkedInv && linkedInv.status !== InvoiceStatus.VOID) {
            var paidInInvCur = (String(linkedInv.currency).toUpperCase() === String(vCur).toUpperCase())
              ? vAmt
              : fromBaseCurrency(vBase, linkedInv.currency, baseCur, linkedInv.exchangeRate);
            linkedInv.paidAmount = round2((Number(linkedInv.paidAmount) || 0) + paidInInvCur);
            linkedInv.remainingAmount = round2(Math.max(0, linkedInv.totalAmount - linkedInv.paidAmount));
            linkedInv.paidBaseAmount = round2((Number(linkedInv.paidBaseAmount) || 0) + vBase);
            linkedInv.remainingBaseAmount = round2(Math.max(0, linkedInv.totalBaseAmount - linkedInv.paidBaseAmount));
            linkedInv.status = linkedInv.remainingBaseAmount <= EPSILON ? InvoiceStatus.PAID : InvoiceStatus.PARTIAL;
          }

          if (linkedInst && linkedInst.status !== 'PAID') {
            var paidInInstCur = (String(linkedInst.currency).toUpperCase() === String(vCur).toUpperCase())
              ? vAmt
              : fromBaseCurrency(vBase, linkedInst.currency, baseCur, linkedInst.exchangeRate);
            linkedInst.paidAmount = round2((Number(linkedInst.paidAmount) || 0) + paidInInstCur);
            if (linkedInst.paidAmount + EPSILON >= linkedInst.amount) {
              linkedInst.status = 'PAID';
              linkedInst.paidDateMillis = vDate;
            }
          }
        }
        break;
      }

      case SyncOpType.JOURNAL_MANUAL: {
        var alreadyJe = db.journalEntries.some(function (x) { return x.entryNumber === payload.entryNumber; });
        if (!alreadyJe && Array.isArray(payload.lines)) {
          var mLines = [];
          for (var ml = 0; ml < payload.lines.length; ml++) {
            var rl = payload.lines[ml];
            var accM = findAccountByCode(db, rl.accountCode);
            if (!accM) continue;
            var cM = rl.contactName ? findContactByNaturalKey(db, rl.contactName, rl.contactType) : null;
            mLines.push({
              accountId: accM.id,
              debit: round2(rl.debit || 0),
              credit: round2(rl.credit || 0),
              foreignAmount: round2(rl.foreignAmount || (rl.debit || rl.credit || 0)),
              currency: rl.currency || baseCur,
              memo: rl.memo || payload.description || '',
              contactId: cM ? cM.id : null
            });
          }
          if (isBalanced(mLines)) {
            postJournalInternal(db, {
              entryNumber: payload.entryNumber,
              dateMillis: payload.dateMillis || ev.timestampMillis || Date.now(),
              description: payload.description || '',
              referenceType: 'MANUAL',
              currency: payload.currency || baseCur,
              exchangeRate: Number(payload.exchangeRate) > 0 ? Number(payload.exchangeRate) : db.settings.exchangeRate,
              createdBy: payload.createdBy || actor
            }, mLines);
          }
        }
        break;
      }

      case SyncOpType.ACCOUNT_CREATE: {
        var codeC = String(payload.code || '').trim();
        if (codeC && !findAccountByCode(db, codeC)) {
          db.accounts.push({
            id: allocId(db),
            code: codeC,
            nameAr: String(payload.nameAr || '').trim(),
            nameEn: String(payload.nameEn || '').trim(),
            type: payload.type || AccountType.EXPENSE,
            parentCode: null,
            currency: payload.currency || baseCur,
            isSystem: false,
            isActive: true
          });
          db.accounts.sort(function (a, b) { return String(a.code).localeCompare(String(b.code)); });
        }
        break;
      }

      case SyncOpType.ACCOUNT_DELETE: {
        var delAcc = findAccountByCode(db, payload.code);
        if (delAcc && !delAcc.isSystem) {
          var used = db.journalLines.some(function (l) { return l.accountId === delAcc.id; });
          if (!used) db.accounts = db.accounts.filter(function (a) { return a.id !== delAcc.id; });
        }
        break;
      }

      case SyncOpType.USER_UPSERT: {
        var uName = String(payload.username || '').trim();
        if (uName) {
          var existingU = null;
          for (var ui = 0; ui < db.users.length; ui++) {
            if ((payload.previousUsername && db.users[ui].username.toLowerCase() === String(payload.previousUsername).toLowerCase()) ||
                db.users[ui].username.toLowerCase() === uName.toLowerCase()) {
              existingU = db.users[ui];
              break;
            }
          }
          if (!existingU) {
            db.users.push({
              id: allocId(db),
              fullName: String(payload.fullName || uName).trim(),
              username: uName,
              pinHash: String(payload.pinHash || ''),
              role: payload.role || UserRole.ADMIN,
              isActive: payload.isActive !== false
            });
          } else {
            existingU.fullName = String(payload.fullName || existingU.fullName).trim();
            existingU.username = uName;
            if (payload.pinHash) existingU.pinHash = String(payload.pinHash);
            if (payload.role) existingU.role = payload.role;
            if (payload.isActive != null) existingU.isActive = Boolean(payload.isActive);
          }
        }
        break;
      }

      case SyncOpType.USER_DELETE: {
        var delU = String(payload.username || '').trim().toLowerCase();
        if (delU && db.users.length > 1) {
          db.users = db.users.filter(function (u) { return u.username.toLowerCase() !== delU; });
        }
        break;
      }

      case SyncOpType.SETTINGS_UPDATE: {
        var oldCats = ProductCategoryHelper.parseCategories(db.settings.productCategoriesCsv);
        db.settings = sanitizeSettings(Object.assign({}, db.settings, payload), db.settings);
        var newCats = ProductCategoryHelper.parseCategories(db.settings.productCategoriesCsv);
        // If any category was deleted, safely reassign products to 'عام'
        var removed = oldCats.filter(function (c) { return newCats.indexOf(c) === -1; });
        if (removed.length) {
          db.products.forEach(function (p) {
            if (removed.indexOf(p.category) !== -1) p.category = ProductCategoryHelper.DEFAULT_CATEGORY;
          });
        }
        break;
      }

      default:
        break;
    }

    db.appliedEventIds[ev.eventId] = true;
    if (Number(ev.seq) > db.lastSeq) db.lastSeq = Number(ev.seq);
    return true;
  }

  // --- Financial Reports (Exact match to AccountingCalculator.kt) ---

  function computeAccountBalances(db, fromMillis, toMillis) {
    var validEntries = {};
    for (var i = 0; i < db.journalEntries.length; i++) {
      var e = db.journalEntries[i];
      if ((fromMillis == null || e.dateMillis >= fromMillis) && (toMillis == null || e.dateMillis <= toMillis)) {
        validEntries[e.id] = true;
      }
    }
    var drMap = {}, crMap = {};
    for (var j = 0; j < db.journalLines.length; j++) {
      var l = db.journalLines[j];
      if (!validEntries[l.entryId]) continue;
      drMap[l.accountId] = round2((drMap[l.accountId] || 0) + (Number(l.debit) || 0));
      crMap[l.accountId] = round2((crMap[l.accountId] || 0) + (Number(l.credit) || 0));
    }
    return db.accounts.map(function (acc) {
      var dr = drMap[acc.id] || 0;
      var cr = crMap[acc.id] || 0;
      var bal = AccountType.isDebitNormal(acc.type) ? round2(dr - cr) : round2(cr - dr);
      return { account: acc, totalDebit: dr, totalCredit: cr, balance: bal };
    });
  }

  function computeTrialBalance(db, asOfMillis) {
    var balances = computeAccountBalances(db, null, asOfMillis);
    var rows = [];
    var totDrTurn = 0, totCrTurn = 0, totDrBal = 0, totCrBal = 0;
    for (var i = 0; i < balances.length; i++) {
      var ab = balances[i];
      if (ab.totalDebit <= EPSILON && ab.totalCredit <= EPSILON) continue;
      var netDr = round2(ab.totalDebit - ab.totalCredit);
      var drBal = netDr > 0 ? netDr : 0;
      var crBal = netDr < 0 ? Math.abs(netDr) : 0;
      rows.push({
        account: ab.account,
        debitTurnover: ab.totalDebit,
        creditTurnover: ab.totalCredit,
        debitBalance: drBal,
        creditBalance: crBal
      });
      totDrTurn = round2(totDrTurn + ab.totalDebit);
      totCrTurn = round2(totCrTurn + ab.totalCredit);
      totDrBal = round2(totDrBal + drBal);
      totCrBal = round2(totCrBal + crBal);
    }
    var balanced = Math.abs(totDrTurn - totCrTurn) < EPSILON && Math.abs(totDrBal - totCrBal) < EPSILON;
    return {
      rows: rows,
      totalDebitTurnover: totDrTurn,
      totalCreditTurnover: totCrTurn,
      totalDebitBalance: totDrBal,
      totalCreditBalance: totCrBal,
      isBalanced: balanced
    };
  }

  function computeIncomeStatement(db, fromMillis, toMillis) {
    var balances = computeAccountBalances(db, fromMillis, toMillis);
    var revenueItems = [], cogsItems = [], expenseItems = [];
    var totalRev = 0, totalCogs = 0, totalOpEx = 0;
    for (var i = 0; i < balances.length; i++) {
      var ab = balances[i];
      if (Math.abs(ab.balance) <= EPSILON) continue;
      if (ab.account.type === AccountType.REVENUE) {
        revenueItems.push(ab);
        totalRev = round2(totalRev + ab.balance);
      } else if (ab.account.type === AccountType.EXPENSE) {
        if (ab.account.code === SystemAccountCode.COGS || String(ab.account.code).indexOf('51') === 0) {
          cogsItems.push(ab);
          totalCogs = round2(totalCogs + ab.balance);
        } else {
          expenseItems.push(ab);
          totalOpEx = round2(totalOpEx + ab.balance);
        }
      }
    }
    var grossProfit = round2(totalRev - totalCogs);
    var netProfit = round2(grossProfit - totalOpEx);
    var margin = totalRev > EPSILON ? round2((netProfit / totalRev) * 100) : 0;
    return {
      revenueItems: revenueItems,
      cogsItems: cogsItems,
      expenseItems: expenseItems,
      totalRevenue: totalRev,
      totalCogs: totalCogs,
      grossProfit: grossProfit,
      totalOperatingExpenses: totalOpEx,
      netProfit: netProfit,
      profitMarginPercent: margin
    };
  }

  function computeBalanceSheet(db, asOfMillis) {
    var balances = computeAccountBalances(db, null, asOfMillis);
    var income = computeIncomeStatement(db, null, asOfMillis);
    var assets = [], liabilities = [], equity = [];
    var totA = 0, totL = 0, totE = 0;
    for (var i = 0; i < balances.length; i++) {
      var ab = balances[i];
      if (Math.abs(ab.balance) <= EPSILON) continue;
      if (ab.account.type === AccountType.ASSET) { assets.push(ab); totA = round2(totA + ab.balance); }
      else if (ab.account.type === AccountType.LIABILITY) { liabilities.push(ab); totL = round2(totL + ab.balance); }
      else if (ab.account.type === AccountType.EQUITY) { equity.push(ab); totE = round2(totE + ab.balance); }
    }
    var totalLiabAndEq = round2(totL + totE + income.netProfit);
    return {
      assets: assets,
      liabilities: liabilities,
      equity: equity,
      totalAssets: totA,
      totalLiabilities: totL,
      totalEquity: totE,
      netProfit: income.netProfit,
      totalLiabilitiesAndEquity: totalLiabAndEq,
      isBalanced: Math.abs(totA - totalLiabAndEq) < EPSILON
    };
  }

  function computeAccountLedger(db, accountId) {
    var acc = findAccountById(db, accountId);
    if (!acc) return [];
    var entryMap = {};
    db.journalEntries.forEach(function (e) { entryMap[e.id] = e; });
    var matched = db.journalLines.filter(function (l) { return l.accountId === accountId; });
    matched.sort(function (a, b) {
      var ea = entryMap[a.entryId], eb = entryMap[b.entryId];
      var da = ea ? ea.dateMillis : 0, dbm = eb ? eb.dateMillis : 0;
      if (da !== dbm) return da - dbm;
      return (a.id || 0) - (b.id || 0);
    });
    var running = 0;
    var isDr = AccountType.isDebitNormal(acc.type);
    return matched.map(function (l) {
      var e = entryMap[l.entryId] || {};
      running = round2(running + (isDr ? (l.debit - l.credit) : (l.credit - l.debit)));
      return {
        entryNumber: e.entryNumber || '',
        dateMillis: e.dateMillis || 0,
        memo: l.memo || e.description || '',
        debit: l.debit,
        credit: l.credit,
        runningBalance: running
      };
    });
  }

  function computeContactStatement(db, contactId) {
    var rows = [];
    db.invoices.forEach(function (inv) {
      if (inv.contactId === contactId && inv.status !== InvoiceStatus.VOID) {
        rows.push({
          dateMillis: inv.dateMillis,
          ref: inv.invoiceNumber,
          description: InvoiceType.labelAr(inv.type) + (inv.notes ? ' — ' + inv.notes : ''),
          debit: inv.totalBaseAmount,
          credit: inv.paidBaseAmount
        });
      }
    });
    db.vouchers.forEach(function (v) {
      if (v.contactId === contactId && (v.type === VoucherType.RECEIPT || v.type === VoucherType.PAYMENT)) {
        rows.push({
          dateMillis: v.dateMillis,
          ref: v.voucherNumber,
          description: VoucherType.labelAr(v.type) + (v.description ? ' — ' + v.description : ''),
          debit: 0,
          credit: v.baseAmount
        });
      }
    });
    rows.sort(function (a, b) { return a.dateMillis - b.dateMillis; });
    var running = 0;
    return rows.map(function (r) {
      running = round2(running + r.debit - r.credit);
      return Object.assign({}, r, { runningBalance: running });
    });
  }

  function computeDashboardSummary(db) {
    var balances = computeAccountBalances(db, null, null);
    var balByCode = {};
    balances.forEach(function (ab) { balByCode[ab.account.code] = ab.balance; });
    var income = computeIncomeStatement(db, null, null);
    var tb = computeTrialBalance(db, null);

    var cashIqd = balByCode[SystemAccountCode.CASH_IQD] || 0;
    var cashUsd = balByCode[SystemAccountCode.CASH_USD] || 0;
    var bank = balByCode[SystemAccountCode.BANK] || 0;
    var cashAndBank = round2(cashIqd + cashUsd + bank);
    var receivables = balByCode[SystemAccountCode.ACCOUNTS_RECEIVABLE] || 0;
    var payables = balByCode[SystemAccountCode.ACCOUNTS_PAYABLE] || 0;
    var accrued = balByCode[SystemAccountCode.ACCRUED_EXPENSES] || 0;

    var invValue = 0, lowStock = 0;
    db.products.forEach(function (p) {
      if (p.isActive === false) return;
      invValue = round2(invValue + round2(Math.max(0, Number(p.stockQuantity) || 0) * (Number(p.purchasePrice) || 0)));
      if ((Number(p.stockQuantity) || 0) <= (Number(p.minStockLevel) || 0)) lowStock++;
    });

    var now = Date.now();
    var startOfToday = new Date();
    startOfToday.setHours(0, 0, 0, 0);
    var todayMs = startOfToday.getTime();

    var todaySales = 0, todayReceipts = 0, todayInvoicesCount = 0, totalSalesCount = 0;
    db.invoices.forEach(function (inv) {
      if (inv.type === InvoiceType.SALE && inv.status !== InvoiceStatus.VOID) {
        totalSalesCount++;
        if (inv.dateMillis >= todayMs) {
          todaySales = round2(todaySales + (inv.totalBaseAmount || 0));
          todayReceipts = round2(todayReceipts + (inv.paidBaseAmount || 0));
          todayInvoicesCount++;
        }
      }
    });
    db.vouchers.forEach(function (v) {
      if (v.type === VoucherType.RECEIPT && v.dateMillis >= todayMs) {
        todayReceipts = round2(todayReceipts + (v.baseAmount || 0));
      }
    });

    var overdueCount = 0, overdueAmt = 0;
    db.installments.forEach(function (inst) {
      if (inst.status !== 'PAID' && inst.status !== 'VOID' && inst.dueDateMillis < now) {
        overdueCount++;
        var rem = Math.max(0, (inst.amount || 0) - (inst.paidAmount || 0));
        overdueAmt = round2(overdueAmt + toBaseCurrency(rem, inst.currency, db.settings.baseCurrency, inst.exchangeRate));
      }
    });

    // 6-month chart series
    var monthlySeries = [];
    var dNow = new Date();
    for (var m = 5; m >= 0; m--) {
      var startD = new Date(dNow.getFullYear(), dNow.getMonth() - m, 1, 0, 0, 0, 0);
      var endD = new Date(dNow.getFullYear(), dNow.getMonth() - m + 1, 0, 23, 59, 59, 999);
      var incM = computeIncomeStatement(db, startD.getTime(), endD.getTime());
      monthlySeries.push({
        label: (startD.getMonth() + 1) + '/' + String(startD.getFullYear()).slice(-2),
        revenue: incM.totalRevenue,
        expenses: round2(incM.totalCogs + incM.totalOperatingExpenses)
      });
    }

    var expenseBreakdown = income.expenseItems.map(function (ab) {
      return { name: ab.account.nameAr, amount: ab.balance };
    }).sort(function (a, b) { return b.amount - a.amount; });

    return {
      cashIqd: cashIqd,
      cashUsd: cashUsd,
      bank: bank,
      cashAndBankBalance: cashAndBank,
      totalSales: income.totalRevenue,
      totalSalesCount: totalSalesCount,
      grossProfit: income.grossProfit,
      totalExpenses: income.totalOperatingExpenses,
      netProfit: income.netProfit,
      profitMarginPercent: income.profitMarginPercent,
      receivablesBalance: receivables,
      payablesBalance: payables,
      accruedObligationsBalance: accrued,
      inventoryValue: invValue,
      lowStockCount: lowStock,
      overdueInstallmentsCount: overdueCount,
      overdueAmount: overdueAmt,
      todaySales: todaySales,
      todayReceipts: todayReceipts,
      todayInvoicesCount: todayInvoicesCount,
      trialBalanceOk: tb.isBalanced,
      monthlySeries: monthlySeries,
      expenseBreakdown: expenseBreakdown
    };
  }

  function buildSharedSettingsPayload(s) {
    var clean = sanitizeSettings(s);
    return {
      companyName: clean.companyName,
      businessActivity: clean.businessActivity,
      phone: clean.phone,
      address: clean.address,
      taxNumber: clean.taxNumber,
      baseCurrency: clean.baseCurrency,
      secondaryCurrency: clean.secondaryCurrency,
      exchangeRate: clean.exchangeRate,
      defaultTaxRate: clean.defaultTaxRate,
      pinEnabled: Boolean(clean.pinEnabled),
      invoiceFooter: clean.invoiceFooter,
      labelWidthMm: clean.labelWidthMm,
      labelHeightMm: clean.labelHeightMm,
      labelGapMm: clean.labelGapMm,
      labelDensity: clean.labelDensity,
      labelPrintAlgorithm: clean.labelPrintAlgorithm,
      labelTextScale: clean.labelTextScale,
      qrChannelLabel: clean.qrChannelLabel,
      qrChannelUrl: clean.qrChannelUrl,
      showQrOnInvoices: Boolean(clean.showQrOnInvoices),
      qrSecondaryLabel: clean.qrSecondaryLabel,
      qrSecondaryUrl: clean.qrSecondaryUrl,
      showSecondaryQrOnInvoices: Boolean(clean.showSecondaryQrOnInvoices),
      invoiceQrSizePt: clean.invoiceQrSizePt,
      bridgeMonochromeOnly: Boolean(clean.bridgeMonochromeOnly),
      bridgePrintDpi: clean.bridgePrintDpi,
      bridgeArchivePdf: Boolean(clean.bridgeArchivePdf),
      invoiceTitleSale: clean.invoiceTitleSale,
      invoiceFontScale: clean.invoiceFontScale,
      invoiceHeaderSubFontScale: clean.invoiceHeaderSubFontScale,
      invoiceMarginPt: clean.invoiceMarginPt,
      invoiceShowPriceTier: Boolean(clean.invoiceShowPriceTier),
      invoiceShowItemUnit: Boolean(clean.invoiceShowItemUnit),
      invoiceShowNotes: Boolean(clean.invoiceShowNotes),
      invoiceShowRemaining: Boolean(clean.invoiceShowRemaining),
      invoiceShowSignatureLine: Boolean(clean.invoiceShowSignatureLine),
      invoiceShowTaxNumber: Boolean(clean.invoiceShowTaxNumber),
      invoiceCopiesDefault: clean.invoiceCopiesDefault,
      productCategoriesCsv: clean.productCategoriesCsv,
      invoiceDefaultNote: clean.invoiceDefaultNote
    };
  }

  function encodePairingQr(cfg) {
    var pairObj = {
      mode: 'WINDOWS_BRIDGE',
      shop: cfg.shop || 'almizan_shop',
      host: cfg.host || '',
      port: Number(cfg.port) || 9191,
      token: cfg.token || '',
      cloudUrl: '',
      apiKey: '',
      a4Printer: cfg.a4Printer || '',
      tsplPrinter: cfg.tsplPrinter || ''
    };
    return 'ALMIZAN_PAIR:' + utf8ToBase64(JSON.stringify(pairObj));
  }

  function nextUniqueNumber(prefix, existingList, field) {
    var maxN = 0;
    (existingList || []).forEach(function (x) {
      var m = /(\d+)$/.exec(String(x && x[field] || ''));
      if (m) {
        var n = parseInt(m[1], 10);
        if (n > maxN) maxN = n;
      }
    });
    var s = String(maxN + 1);
    while (s.length < 4) s = '0' + s;
    return prefix + '-PC-' + s;
  }

  function generateEventId() {
    return 'WINPC-' + Date.now() + '-' + Math.random().toString(36).slice(2, 10);
  }

  var api = {
    EPSILON: EPSILON,
    AccountType: AccountType,
    SystemAccountCode: SystemAccountCode,
    ContactType: ContactType,
    InvoiceType: InvoiceType,
    InvoiceStatus: InvoiceStatus,
    VoucherType: VoucherType,
    PriceTier: PriceTier,
    UserRole: UserRole,
    LabelPrintAlgorithm: LabelPrintAlgorithm,
    SyncOpType: SyncOpType,
    ProductCategoryHelper: ProductCategoryHelper,
    UnitPackHelper: UnitPackHelper,
    round2: round2,
    toBaseCurrency: toBaseCurrency,
    fromBaseCurrency: fromBaseCurrency,
    formatNumber: formatNumber,
    formatMoney: formatMoney,
    formatDate: formatDate,
    formatDateTime: formatDateTime,
    normalizeChannelUrl: normalizeChannelUrl,
    buildWhatsAppUrl: buildWhatsAppUrl,
    generateNextSerialBarcode: generateNextSerialBarcode,
    utf8ToBase64: utf8ToBase64,
    base64ToUtf8: base64ToUtf8,
    defaultChartOfAccounts: defaultChartOfAccounts,
    defaultUsers: defaultUsers,
    defaultSettings: defaultSettings,
    sanitizeSettings: sanitizeSettings,
    createEmptyDatabase: createEmptyDatabase,
    hydrateFromBackup: hydrateFromBackup,
    exportBackupPayload: exportBackupPayload,
    findAccountByCode: findAccountByCode,
    findAccountById: findAccountById,
    findProductByNaturalKey: findProductByNaturalKey,
    findContactByNaturalKey: findContactByNaturalKey,
    isBalanced: isBalanced,
    calculateInvoice: calculateInvoice,
    computeWeightedAverageCost: computeWeightedAverageCost,
    applySyncEvent: applySyncEvent,
    computeAccountBalances: computeAccountBalances,
    computeTrialBalance: computeTrialBalance,
    computeIncomeStatement: computeIncomeStatement,
    computeBalanceSheet: computeBalanceSheet,
    computeAccountLedger: computeAccountLedger,
    computeContactStatement: computeContactStatement,
    computeDashboardSummary: computeDashboardSummary,
    buildSharedSettingsPayload: buildSharedSettingsPayload,
    encodePairingQr: encodePairingQr,
    nextUniqueNumber: nextUniqueNumber,
    generateEventId: generateEventId
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  } else {
    root.AlMizanEngine = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
