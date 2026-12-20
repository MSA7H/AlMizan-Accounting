#pragma once

namespace almizan {

inline const char* WEB_DASHBOARD_HTML = R"HTML(<!DOCTYPE html>
<html lang="ar" dir="rtl">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>جسر طباعة الميزان - Windows 7 32-bit</title>
<style>
body{font-family:Tahoma,Arial,sans-serif;background:#f1f5f9;color:#0f172a;margin:0;padding:18px;}
.wrap{max-width:860px;margin:0 auto;}
.hero{background:#0b4f4a;color:#fff;padding:20px 24px;border-radius:14px;border-bottom:4px solid #d97706;}
.hero h1{margin:0 0 6px;font-size:22px;}
.hero p{margin:0;color:#ccfbf1;font-size:13px;}
.grid{display:flex;flex-wrap:wrap;gap:14px;margin-top:16px;}
.card{background:#fff;border-radius:12px;padding:16px;box-shadow:0 2px 8px rgba(0,0,0,.06);flex:1 1 360px;}
.card h2{margin:0 0 12px;font-size:16px;color:#0b4f4a;border-bottom:1px solid #e2e8f0;padding-bottom:8px;}
label{display:block;font-size:13px;font-weight:bold;margin:10px 0 4px;color:#334155;}
select,input{width:100%;box-sizing:border-box;padding:9px 10px;border:1px solid #cbd5e1;border-radius:8px;font-size:13px;}
.btns{margin-top:14px;display:flex;flex-wrap:wrap;gap:8px;}
button{background:#0b4f4a;color:#fff;border:none;padding:10px 14px;border-radius:8px;cursor:pointer;font-weight:bold;font-size:13px;}
button.sec{background:#2563eb;}
button.gold{background:#d97706;}
button:hover{opacity:.92;}
.pill{display:inline-block;background:#dcfce7;color:#047857;padding:4px 10px;border-radius:20px;font-size:12px;font-weight:bold;}
.ipbox{background:#0f172a;color:#fde68a;padding:10px 14px;border-radius:8px;font-family:Consolas,monospace;font-size:15px;direction:ltr;text-align:center;margin:8px 0;}
#log{background:#0f172a;color:#e2e8f0;padding:12px;border-radius:8px;height:210px;overflow:auto;font-family:Consolas,monospace;font-size:12px;direction:ltr;text-align:left;white-space:pre-wrap;}
#msg{margin-top:10px;font-size:13px;font-weight:bold;color:#047857;}
</style>
</head>
<body>
<div class="wrap">
  <div class="hero">
    <h1>جسر طباعة نظام الميزان (A4 + TSPL Barcode)</h1>
    <p>متوافق مع Windows 7 32-bit / 64-bit / Windows 10 / 11 • طباعة فورية صامتة من تطبيق الأندرويد عبر الشبكة المحلية</p>
  </div>
  <div class="grid">
    <div class="card">
      <h2>حالة الجسر والاتصال</h2>
      <div><span class="pill" id="statusBadge">متصل ويعمل ✓</span></div>
      <label>عنوان الربط في تطبيق الأندرويد (أو استخدم البحث التلقائي):</label>
      <div class="ipbox" id="addrBox">جاري التحميل...</div>
      <div style="font-size:12px;color:#475569;">اسم الجهاز: <b id="pcName">-</b> | منفذ الاكتشاف التلقائي UDP: <b>9192</b></div>
      <div class="btns">
        <button class="sec" onclick="testA4()">طباعة صفحة تجريبية A4</button>
        <button class="gold" onclick="testTspl()">طباعة ملصق باركود TSPL تجريبي</button>
      </div>
      <div id="msg"></div>
    </div>
    <div class="card">
      <h2>إعدادات الطابعات</h2>
      <label>طابعة الفواتير والتقارير (A4):</label>
      <select id="a4Sel"></select>
      <label>طابعة الباركود الحرارية (TSPL / Xprinter / TSC):</label>
      <select id="tsplSel"></select>
      <label>رمز الحماية الاختياري (Token):</label>
      <input id="tokenIn" placeholder="اتركه فارغاً بدون حماية أو اكتب رمزاً">
      <div class="btns">
        <button onclick="saveCfg()">حفظ الإعدادات</button>
        <button class="sec" onclick="loadStatus()">تحديث القائمة</button>
      </div>
    </div>
  </div>
  <div class="card" style="margin-top:14px;">
    <h2>سجل مهام الطباعة المباشر</h2>
    <div id="log">جاري تحميل السجل...</div>
  </div>
</div>
<script>
function req(method, url, body, cb) {
  var x = new XMLHttpRequest();
  x.open(method, url, true);
  if (body) x.setRequestHeader('Content-Type', 'application/json');
  var tk = document.getElementById('tokenIn').value;
  if (tk) x.setRequestHeader('X-Bridge-Token', tk);
  x.onreadystatechange = function() {
    if (x.readyState === 4) {
      try { cb(JSON.parse(x.responseText), x.status); }
      catch(e) { cb({ok:false, message:x.responseText}, x.status); }
    }
  };
  x.send(body ? JSON.stringify(body) : null);
}
function loadStatus() {
  req('GET', '/api/status', null, function(d) {
    if (!d || !d.ok) return;
    document.getElementById('addrBox').innerText = 'http://' + d.ip + ':' + d.port;
    document.getElementById('pcName').innerText = d.computerName || '-';
    var a4 = document.getElementById('a4Sel');
    var tspl = document.getElementById('tsplSel');
    a4.innerHTML = ''; tspl.innerHTML = '';
    var list = d.printers || [];
    for (var i=0; i<list.length; i++) {
      var o1 = document.createElement('option'); o1.value = list[i]; o1.text = list[i];
      if (list[i] === d.defaultA4Printer) o1.selected = true;
      a4.appendChild(o1);
      var o2 = document.createElement('option'); o2.value = list[i]; o2.text = list[i];
      if (list[i] === d.defaultTsplPrinter) o2.selected = true;
      tspl.appendChild(o2);
    }
    document.getElementById('log').innerText = (d.logs || []).join('\n') || 'لا توجد مهام طباعة بعد.';
  });
}
function saveCfg() {
  req('POST', '/api/config', {
    defaultA4Printer: document.getElementById('a4Sel').value,
    defaultTsplPrinter: document.getElementById('tsplSel').value,
    authToken: document.getElementById('tokenIn').value
  }, function(d) {
    document.getElementById('msg').innerText = d.message || 'تم الحفظ';
    loadStatus();
  });
}
function testA4() {
  document.getElementById('msg').innerText = 'جاري إرسال صفحة تجريبية A4...';
  req('POST', '/api/print/test-a4', { printer: document.getElementById('a4Sel').value }, function(d) {
    document.getElementById('msg').innerText = d.message || 'تم';
    loadStatus();
  });
}
function testTspl() {
  document.getElementById('msg').innerText = 'جاري إرسال ملصق TSPL تجريبي...';
  req('POST', '/api/print/test-tspl', { printer: document.getElementById('tsplSel').value }, function(d) {
    document.getElementById('msg').innerText = d.message || 'تم';
    loadStatus();
  });
}
loadStatus();
setInterval(loadStatus, 4000);
</script>
</body>
</html>)HTML";

} // namespace almizan
