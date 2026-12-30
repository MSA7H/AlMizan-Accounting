'use strict';

const assert = require('assert');
const E = require('../web/erp_engine.js');
const P = require('../web/qr_barcode.js');

// 1. Fresh DB starts completely clean (zero demo products/contacts/invoices)
const db = E.createEmptyDatabase();
assert.strictEqual(db.products.length, 0);
assert.strictEqual(db.contacts.length, 0);
assert.strictEqual(db.invoices.length, 0);
assert.strictEqual(db.accounts.length, 27);
assert.strictEqual(db.users.length, 3);

let seq = 0;
function apply(opType, payload, actor = 'أدمن الحاسوب') {
  seq += 1;
  const ok = E.applySyncEvent(db, {
    seq,
    eventId: 'EV-' + seq,
    deviceId: 'WIN-PC',
    actor,
    timestampMillis: 1700000000000 + seq * 1000,
    opType,
    payload
  });
  assert.strictEqual(ok, true, 'Event should apply: ' + opType);
}

// 2. Capital injection (balanced manual journal)
apply(E.SyncOpType.JOURNAL_MANUAL, {
  entryNumber: 'JE-PC-0001',
  dateMillis: 1700000001000,
  description: 'رأس مال افتتاحي',
  currency: 'IQD',
  exchangeRate: 1500,
  createdBy: 'المدير العام',
  lines: [
    { accountCode: '1101', debit: 5000000, credit: 0, foreignAmount: 5000000, currency: 'IQD', memo: 'صندوق' },
    { accountCode: '3101', debit: 0, credit: 5000000, foreignAmount: 5000000, currency: 'IQD', memo: 'رأس مال' }
  ]
});

// 3. Contacts (Customer + Importer)
apply(E.SyncOpType.CONTACT_UPSERT, {
  isNew: true, name: 'عميل بغداد', type: 'CUSTOMER', phone: '07701112233', address: 'الكرادة', creditLimit: 0, openingBalanceBase: 0
});
apply(E.SyncOpType.CONTACT_UPSERT, {
  isNew: true, name: 'مستورد دبي', type: 'IMPORTER', phone: '07709998877', address: 'دبي', creditLimit: 0, openingBalanceBase: 0
});
assert.strictEqual(db.contacts.length, 2);

// 4. Product with multi-level units (قطعة=1, درزن=12, كارتون=25 درزن = 300 قطعة) + opening stock 100 @ 5,000 IQD
apply(E.SyncOpType.PRODUCT_UPSERT, {
  isNew: true,
  sku: 'ALM-000101',
  name: 'كابل شحن أصلي',
  category: 'إلكترونيات',
  unit: 'قطعة',
  purchasePrice: 5000,
  wholesalePrice: 7000,
  salePrice: 8000,
  importerName: 'مستورد دبي',
  importCostUsd: 3.33,
  openingStock: 100,
  stockDelta: 0,
  minStockLevel: 10,
  midUnitName: 'درزن',
  midUnitFactor: 12,
  largeUnitName: 'كارتون',
  largeUnitFactor: 300,
  largeUnitContainsMid: 25,
  isActive: true
});
assert.strictEqual(db.products.length, 1);
const prod = db.products[0];
assert.strictEqual(E.UnitPackHelper.composeBaseQuantity(0, 1, 4, prod), 16);
assert.strictEqual(E.UnitPackHelper.formatMixedQuantityAr(16, prod), '1 درزن و 4 قطعة');

// 5. Wholesale Sale Invoice: 1 dozen + 4 pcs = 16 pcs @ 7,000 IQD = 112,000 IQD, paid 62,000, remaining 50,000 (2 installments)
apply(E.SyncOpType.INVOICE_CREATE, {
  invoiceNumber: 'INV-PC-0001',
  type: 'SALE',
  contactName: 'عميل بغداد',
  contactType: 'CUSTOMER',
  hasContact: true,
  dateMillis: 1700000010000,
  currency: 'IQD',
  exchangeRate: 1500,
  items: [{
    productSku: 'ALM-000101',
    productName: 'كابل شحن أصلي',
    unit: 'قطعة',
    quantity: 16,
    unitPrice: 7000,
    costPriceBase: 5000,
    quantityDisplay: '1 درزن و 4 قطعة'
  }],
  discountAmount: 0,
  taxRatePercent: 0,
  paidAmount: 62000,
  paymentAccountCode: '1101',
  notes: 'تسليم فوري',
  installmentCount: 2,
  installmentIntervalDays: 30,
  createdBy: 'أحمد الأدمن',
  priceTier: 'WHOLESALE'
});
assert.strictEqual(db.products[0].stockQuantity, 84);
assert.strictEqual(db.installments.length, 2);
assert.strictEqual(db.contacts[0].balanceBase, 50000);

// 6. Invoice notes update
apply(E.SyncOpType.INVOICE_NOTES_UPDATE, { invoiceNumber: 'INV-PC-0001', notes: 'ملاحظة محدّثة بعد الحفظ' });
assert.strictEqual(db.invoices[0].notes, 'ملاحظة محدّثة بعد الحفظ');

// 7. Expenses & Accrued Obligations + Settlement without double-counting
// Gross profit so far = 112,000 - (16 * 5,000 = 80,000) = 32,000 IQD
// Paid Rent Expense: 10,000 IQD from Cash -> Net Profit = 22,000
apply(E.SyncOpType.VOUCHER_CREATE, {
  voucherNumber: 'EV-PC-0001',
  type: 'EXPENSE',
  dateMillis: 1700000020000,
  hasContact: false,
  cashAccountCode: '1101',
  counterAccountCode: '5202',
  amount: 10000,
  currency: 'IQD',
  exchangeRate: 1500,
  description: 'إيجار'
});
// Unpaid Accrued Obligation (Utilities 5,000 -> CR 2103) -> Net Profit drops immediately to 17,000!
apply(E.SyncOpType.VOUCHER_CREATE, {
  voucherNumber: 'EV-PC-0002',
  type: 'EXPENSE',
  dateMillis: 1700000030000,
  hasContact: false,
  cashAccountCode: '2103',
  counterAccountCode: '5203',
  amount: 5000,
  currency: 'IQD',
  exchangeRate: 1500,
  description: 'التزام كهرباء ومولدة'
});
let inc = E.computeIncomeStatement(db);
assert.strictEqual(inc.grossProfit, 32000);
assert.strictEqual(inc.totalOperatingExpenses, 15000);
assert.strictEqual(inc.netProfit, 17000);
assert.strictEqual(E.computeTrialBalance(db).isBalanced, true);
assert.strictEqual(E.computeBalanceSheet(db).isBalanced, true);

// Settle Accrued Obligation from Cash (DR 2103 / CR 1101) -> Net Profit MUST remain 17,000!
apply(E.SyncOpType.VOUCHER_CREATE, {
  voucherNumber: 'PV-PC-0001',
  type: 'PAYMENT',
  dateMillis: 1700000040000,
  hasContact: false,
  cashAccountCode: '1101',
  counterAccountCode: '2103',
  amount: 5000,
  currency: 'IQD',
  exchangeRate: 1500,
  description: 'تسديد التزام كهرباء'
});
inc = E.computeIncomeStatement(db);
assert.strictEqual(inc.totalOperatingExpenses, 15000);
assert.strictEqual(inc.netProfit, 17000);
const accruedBal = E.computeAccountBalances(db).find(b => b.account.code === '2103').balance;
assert.strictEqual(accruedBal, 0);
assert.strictEqual(E.computeTrialBalance(db).isBalanced, true);
assert.strictEqual(E.computeBalanceSheet(db).isBalanced, true);

// 8. Category deletion via SETTINGS_UPDATE safely reassigns products to 'عام'
const catsWithoutElec = E.ProductCategoryHelper.removeCategory(db.settings.productCategoriesCsv, 'إلكترونيات');
apply(E.SyncOpType.SETTINGS_UPDATE, Object.assign(E.buildSharedSettingsPayload(db.settings), {
  productCategoriesCsv: catsWithoutElec,
  invoiceDefaultNote: 'شكراً لتعاملكم'
}));
assert.strictEqual(db.products[0].category, 'عام');
assert.strictEqual(db.settings.invoiceDefaultNote, 'شكراً لتعاملكم');

// 9. Android-compatible BackupPayload round-trip
const exported = E.exportBackupPayload(db);
const restored = E.hydrateFromBackup(JSON.parse(JSON.stringify(exported)));
assert.strictEqual(restored.products.length, 1);
assert.strictEqual(restored.invoices.length, 1);
assert.strictEqual(E.computeIncomeStatement(restored).netProfit, 17000);
assert.strictEqual(E.computeBalanceSheet(restored).isBalanced, true);

// 10. Offline ISO/IEC 18004 QR Code (short URL + long Pairing QR with multi-block RS ECC)
const shortQr = P.encodeQrMatrix('https://t.me/AlMizanStore');
assert(shortQr && shortQr.size >= 25);
assert.strictEqual(shortQr.matrix[0][0], 1);
assert.strictEqual(shortQr.matrix[shortQr.size - 8][8], 1);

const pairPayload = E.encodePairingQr({
  shop: 'almizan_shop',
  host: '192.168.1.105',
  port: 9191,
  token: 'SecretToken2026',
  a4Printer: 'HP LaserJet Professional P1102',
  tsplPrinter: 'Xprinter XP-365B'
});
assert(pairPayload.startsWith('ALMIZAN_PAIR:'));
const pairQr = P.encodeQrMatrix(pairPayload);
assert(pairQr && pairQr.version >= 7 && pairQr.size === pairQr.version * 4 + 17);
assert.strictEqual(pairQr.matrix[0][0], 1);
assert.strictEqual(pairQr.matrix[0][pairQr.size - 1], 1);
assert.strictEqual(pairQr.matrix[pairQr.size - 1][0], 1);

// 11. Code 128-B Barcode & Centered TSPL2 Label Command Builder (Company & Price locked OFF by default)
const bc = P.encodeCode128B('ALM-000101');
assert(bc.modules.length > 80);
const tsplDefaultOff = P.buildTsplLabelCommand({
  widthMm: 50, heightMm: 30, gapMm: 2, density: 10, copies: 2,
  companyName: 'MyShop', title: 'Cable', sku: 'ALM-000101', priceText: '8,000 IQD'
});
assert(tsplDefaultOff.includes('SIZE 50 mm,30 mm\r\n'));
assert(tsplDefaultOff.includes('SHIFT 0\r\n'));
assert(tsplDefaultOff.includes('OFFSET 0 mm\r\n'));
assert(tsplDefaultOff.includes('DIRECTION 1,0\r\n'));
assert(tsplDefaultOff.includes('BARCODE '));
assert(!tsplDefaultOff.includes('MyShop'), 'Company name must stay locked OFF by default');
assert(!tsplDefaultOff.includes('8,000 IQD'), 'Price must stay locked OFF by default');
assert(tsplDefaultOff.includes('PRINT 2,1\r\n'));

// 12. Explicitly enabling Company + Price + Large Text Scale + Settings Sync Roundtrip
const tsplExpanded = P.buildTsplLabelCommand({
  widthMm: 50, heightMm: 30, gapMm: 2, density: 10, copies: 1,
  companyName: 'MyShop', title: 'Cable', sku: 'ALM-000101', priceText: '8,000 IQD',
  showCompany: true, showPrice: true, textScale: 1.35
});
assert(tsplExpanded.includes('"MyShop"'));
assert(tsplExpanded.includes('"8,000 IQD"'));
assert(tsplExpanded.includes(',"3",0,1,1,"Cable"'), 'textScale >= 1.25 should enlarge TSPL text font');

apply(E.SyncOpType.SETTINGS_UPDATE, Object.assign(E.buildSharedSettingsPayload(db.settings), {
  labelTextScale: 1.4,
  invoiceHeaderSubFontScale: 1.65
}));
assert.strictEqual(db.settings.labelTextScale, 1.4);
assert.strictEqual(db.settings.invoiceHeaderSubFontScale, 1.65);
assert.strictEqual(E.sanitizeSettings({ labelTextScale: 0.1 }).labelTextScale, 0.65);
assert.strictEqual(E.sanitizeSettings({ labelTextScale: 4.0 }).labelTextScale, 1.6);
assert.strictEqual(E.sanitizeSettings({}).invoiceHeaderSubFontScale, 1.35);
assert.strictEqual(E.sanitizeSettings({ invoiceHeaderSubFontScale: 0.2 }).invoiceHeaderSubFontScale, 0.85);
assert.strictEqual(E.sanitizeSettings({ invoiceHeaderSubFontScale: 5.0 }).invoiceHeaderSubFontScale, 2.0);

console.log('ALL DESKTOP ERP ENGINE, SYNC, QR, BARCODE & INVOICE HEADER TESTS PASSED (12/12)!');
