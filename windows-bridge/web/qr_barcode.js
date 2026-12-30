/* =========================================================================
 * Al-Mizan Desktop ERP — Offline QR Code (ISO/IEC 18004 v1..14 ECC-L),
 * Code 128-B Barcode, TSPL2 Label Builder & Direct A4/Label Canvas Printer
 * Zero external dependencies — 100% offline on Windows 7 32-bit!
 * ========================================================================= */
(function (root) {
  'use strict';

  // =========================================================================
  // 1. ISO/IEC 18004 QR CODE ENCODER (Byte Mode, ECC Level L, Versions 1..14)
  // =========================================================================
  var GF_EXP = new Uint8Array(512);
  var GF_LOG = new Uint8Array(256);
  (function initGalois() {
    var x = 1;
    for (var i = 0; i < 255; i++) {
      GF_EXP[i] = x;
      GF_LOG[x] = i;
      x <<= 1;
      if (x & 0x100) x ^= 0x11d;
    }
    for (var j = 255; j < 512; j++) GF_EXP[j] = GF_EXP[j - 255];
  })();

  function gfMul(a, b) {
    if (a === 0 || b === 0) return 0;
    return GF_EXP[GF_LOG[a] + GF_LOG[b]];
  }

  function rsGeneratorPoly(degree) {
    var poly = [1];
    for (var i = 0; i < degree; i++) {
      var next = new Array(poly.length + 1).fill(0);
      var factor = GF_EXP[i];
      for (var j = 0; j < poly.length; j++) {
        next[j] ^= poly[j];
        next[j + 1] ^= gfMul(poly[j], factor);
      }
      poly = next;
    }
    return poly;
  }

  function rsComputeRemainder(data, ecLen) {
    var gen = rsGeneratorPoly(ecLen);
    var res = new Uint8Array(ecLen);
    for (var i = 0; i < data.length; i++) {
      var factor = data[i] ^ res[0];
      for (var j = 0; j < ecLen - 1; j++) res[j] = res[j + 1];
      res[ecLen - 1] = 0;
      if (factor !== 0) {
        for (var k = 0; k < ecLen; k++) {
          res[k] ^= gfMul(gen[k + 1], factor);
        }
      }
    }
    return res;
  }

  // [totalCodewords, ecPerBlock, g1Blocks, g1Data, g2Blocks, g2Data] for ECC Level L (Versions 1..14)
  var QR_VER_L = [
    null,
    [26, 7, 1, 19, 0, 0],     // V1 (17 bytes)
    [44, 10, 1, 34, 0, 0],    // V2 (32 bytes)
    [70, 15, 1, 55, 0, 0],    // V3 (53 bytes)
    [100, 20, 1, 80, 0, 0],   // V4 (78 bytes)
    [134, 26, 1, 108, 0, 0],  // V5 (106 bytes)
    [172, 18, 2, 68, 0, 0],   // V6 (134 bytes)
    [196, 20, 2, 78, 0, 0],   // V7 (154 bytes)
    [242, 24, 2, 97, 0, 0],   // V8 (192 bytes)
    [292, 30, 2, 116, 0, 0],  // V9 (230 bytes)
    [346, 18, 2, 68, 2, 69],  // V10 (271 bytes)
    [404, 20, 4, 81, 0, 0],   // V11 (321 bytes)
    [466, 24, 2, 92, 2, 93],  // V12 (367 bytes)
    [532, 26, 4, 107, 0, 0],  // V13 (425 bytes)
    [581, 30, 3, 115, 1, 116] // V14 (458 bytes)
  ];

  var ALIGN_POS = [
    null,
    [],
    [6, 18],
    [6, 22],
    [6, 26],
    [6, 30],
    [6, 34],
    [6, 22, 38],
    [6, 24, 42],
    [6, 26, 46],
    [6, 28, 50],
    [6, 30, 54],
    [6, 32, 58],
    [6, 34, 62],
    [6, 26, 46, 66]
  ];

  function toUtf8Bytes(str) {
    if (typeof Buffer !== 'undefined') return Array.prototype.slice.call(Buffer.from(String(str), 'utf8'));
    if (typeof TextEncoder !== 'undefined') return Array.prototype.slice.call(new TextEncoder().encode(String(str)));
    var out = [];
    var s = unescape(encodeURIComponent(String(str)));
    for (var i = 0; i < s.length; i++) out.push(s.charCodeAt(i));
    return out;
  }

  function bchFormatBits(formatVal) {
    var d = formatVal << 10;
    for (var i = 4; i >= 0; i--) {
      if (d & (1 << (i + 10))) d ^= (0x537 << i);
    }
    return ((formatVal << 10) | d) ^ 0x5412;
  }

  function bchVersionBits(ver) {
    var d = ver << 12;
    for (var i = 5; i >= 0; i--) {
      if (d & (1 << (i + 12))) d ^= (0x1f25 << i);
    }
    return (ver << 12) | d;
  }

  function encodeQrMatrix(text) {
    var bytes = toUtf8Bytes(text || '');
    var ver = -1;
    for (var v = 1; v < QR_VER_L.length; v++) {
      var info = QR_VER_L[v];
      var dataCap = info[2] * info[3] + info[4] * info[5];
      var countBits = v <= 9 ? 8 : 16;
      var neededBits = 4 + countBits + bytes.length * 8;
      if (neededBits <= dataCap * 8) { ver = v; break; }
    }
    if (ver < 0) return null;

    var spec = QR_VER_L[ver];
    var ecLen = spec[1], g1B = spec[2], g1D = spec[3], g2B = spec[4], g2D = spec[5];
    var totalDataBytes = g1B * g1D + g2B * g2D;

    // Build bit stream: Mode=0100 (Byte), Length, Data, Terminator, Pad
    var bits = [];
    function pushBits(val, len) {
      for (var i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1);
    }
    pushBits(4, 4);
    pushBits(bytes.length, ver <= 9 ? 8 : 16);
    for (var bi = 0; bi < bytes.length; bi++) pushBits(bytes[bi], 8);
    var maxBits = totalDataBytes * 8;
    var termLen = Math.min(4, maxBits - bits.length);
    for (var t = 0; t < termLen; t++) bits.push(0);
    while (bits.length % 8 !== 0) bits.push(0);
    var padBytes = [0xec, 0x11];
    var pi = 0;
    while (bits.length < maxBits) {
      pushBits(padBytes[pi & 1], 8);
      pi++;
    }

    var dataBytes = new Uint8Array(totalDataBytes);
    for (var i = 0; i < totalDataBytes; i++) {
      var b = 0;
      for (var k = 0; k < 8; k++) b = (b << 1) | bits[i * 8 + k];
      dataBytes[i] = b;
    }

    // Split into RS blocks & interleave
    var blocks = [];
    var ecs = [];
    var offset = 0;
    for (var b1 = 0; b1 < g1B; b1++) {
      var slice1 = dataBytes.subarray(offset, offset + g1D);
      offset += g1D;
      blocks.push(slice1);
      ecs.push(rsComputeRemainder(slice1, ecLen));
    }
    for (var b2 = 0; b2 < g2B; b2++) {
      var slice2 = dataBytes.subarray(offset, offset + g2D);
      offset += g2D;
      blocks.push(slice2);
      ecs.push(rsComputeRemainder(slice2, ecLen));
    }

    var codewords = [];
    var maxD = Math.max(g1D, g2D);
    for (var dIdx = 0; dIdx < maxD; dIdx++) {
      for (var blk = 0; blk < blocks.length; blk++) {
        if (dIdx < blocks[blk].length) codewords.push(blocks[blk][dIdx]);
      }
    }
    for (var eIdx = 0; eIdx < ecLen; eIdx++) {
      for (var blk2 = 0; blk2 < ecs.length; blk2++) {
        codewords.push(ecs[blk2][eIdx]);
      }
    }

    var size = ver * 4 + 17;
    var modules = [];
    var isFunc = [];
    for (var r = 0; r < size; r++) {
      modules.push(new Uint8Array(size));
      isFunc.push(new Uint8Array(size));
    }

    function setFunc(row, col, dark) {
      if (row < 0 || col < 0 || row >= size || col >= size) return;
      modules[row][col] = dark ? 1 : 0;
      isFunc[row][col] = 1;
    }

    function drawFinder(r0, c0) {
      for (var dr = -1; dr <= 7; dr++) {
        for (var dc = -1; dc <= 7; dc++) {
          var rr = r0 + dr, cc = c0 + dc;
          if (rr < 0 || cc < 0 || rr >= size || cc >= size) continue;
          var dist = Math.max(Math.abs(dr - 3), Math.abs(dc - 3));
          var dark = dist !== 2 && dist !== 4;
          setFunc(rr, cc, dark);
        }
      }
    }
    drawFinder(0, 0);
    drawFinder(0, size - 7);
    drawFinder(size - 7, 0);

    // Timing patterns
    for (var ti = 8; ti < size - 8; ti++) {
      setFunc(6, ti, (ti % 2) === 0);
      setFunc(ti, 6, (ti % 2) === 0);
    }

    // Alignment patterns
    var ap = ALIGN_POS[ver];
    for (var ai = 0; ai < ap.length; ai++) {
      for (var aj = 0; aj < ap.length; aj++) {
        var ar = ap[ai], ac = ap[aj];
        if ((ai === 0 && aj === 0) || (ai === 0 && aj === ap.length - 1) || (ai === ap.length - 1 && aj === 0)) continue;
        for (var adr = -2; adr <= 2; adr++) {
          for (var adc = -2; adc <= 2; adc++) {
            var ad = Math.max(Math.abs(adr), Math.abs(adc));
            setFunc(ar + adr, ac + adc, ad !== 1);
          }
        }
      }
    }

    // Reserve format & dark module
    for (var fi = 0; fi <= 8; fi++) {
      if (fi !== 6) {
        setFunc(8, fi, false);
        setFunc(fi, 8, false);
      }
    }
    for (var fj = 0; fj < 8; fj++) {
      setFunc(8, size - 1 - fj, false);
      setFunc(size - 1 - fj, 8, false);
    }
    setFunc(size - 8, 8, true);

    // Version info for v >= 7
    if (ver >= 7) {
      var vbits = bchVersionBits(ver);
      for (var vi = 0; vi < 18; vi++) {
        var bit = ((vbits >>> vi) & 1) === 1;
        var vr = Math.floor(vi / 3);
        var vc = size - 11 + (vi % 3);
        setFunc(vr, vc, bit);
        setFunc(vc, vr, bit);
      }
    }

    // Place data bits in zigzag
    var bitIdx = 0;
    var totalBits = codewords.length * 8;
    var upward = true;
    for (var col = size - 1; col >= 1; col -= 2) {
      if (col === 6) col = 5;
      for (var step = 0; step < size; step++) {
        var row = upward ? (size - 1 - step) : step;
        for (var cOff = 0; cOff < 2; cOff++) {
          var cc2 = col - cOff;
          if (!isFunc[row][cc2]) {
            var darkBit = false;
            if (bitIdx < totalBits) {
              darkBit = (((codewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) === 1);
              bitIdx++;
            }
            modules[row][cc2] = darkBit ? 1 : 0;
          }
        }
      }
      upward = !upward;
    }

    // Mask evaluation (0..7), ECC Level L format prefix = 01 (binary) -> 1
    function maskCond(mask, r, c) {
      switch (mask) {
        case 0: return (r + c) % 2 === 0;
        case 1: return r % 2 === 0;
        case 2: return c % 3 === 0;
        case 3: return (r + c) % 3 === 0;
        case 4: return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0;
        case 5: return ((r * c) % 2 + (r * c) % 3) === 0;
        case 6: return (((r * c) % 2 + (r * c) % 3) % 2) === 0;
        case 7: return (((r + c) % 2 + (r * c) % 3) % 2) === 0;
        default: return false;
      }
    }

    function applyFormat(mat, mask) {
      var fmt = bchFormatBits((1 << 3) | mask); // L = 01
      for (var k = 0; k <= 5; k++) mat[8][k] = (fmt >>> (14 - k)) & 1;
      mat[8][7] = (fmt >>> 8) & 1;
      mat[8][8] = (fmt >>> 7) & 1;
      mat[7][8] = (fmt >>> 6) & 1;
      for (var k2 = 9; k2 < 15; k2++) mat[14 - k2][8] = (fmt >>> (14 - k2)) & 1;
      for (var k3 = 0; k3 < 8; k3++) mat[8][size - 1 - k3] = (fmt >>> k3) & 1;
      for (var k4 = 0; k4 < 7; k4++) mat[size - 1 - k4][8] = (fmt >>> (14 - k4)) & 1;
    }

    function penaltyScore(mat) {
      var score = 0;
      for (var r = 0; r < size; r++) {
        var runColor = mat[r][0], runLen = 1;
        for (var c = 1; c < size; c++) {
          if (mat[r][c] === runColor) { runLen++; }
          else { if (runLen >= 5) score += 3 + (runLen - 5); runColor = mat[r][c]; runLen = 1; }
        }
        if (runLen >= 5) score += 3 + (runLen - 5);
      }
      for (var c2 = 0; c2 < size; c2++) {
        var rc = mat[0][c2], rl = 1;
        for (var r2 = 1; r2 < size; r2++) {
          if (mat[r2][c2] === rc) { rl++; }
          else { if (rl >= 5) score += 3 + (rl - 5); rc = mat[r2][c2]; rl = 1; }
        }
        if (rl >= 5) score += 3 + (rl - 5);
      }
      var darkCount = 0;
      for (var r3 = 0; r3 < size; r3++) {
        for (var c3 = 0; c3 < size; c3++) {
          if (mat[r3][c3]) darkCount++;
          if (r3 < size - 1 && c3 < size - 1) {
            var v0 = mat[r3][c3];
            if (v0 === mat[r3][c3 + 1] && v0 === mat[r3 + 1][c3] && v0 === mat[r3 + 1][c3 + 1]) score += 3;
          }
        }
      }
      var ratio = Math.abs(Math.floor((darkCount * 100) / (size * size)) - 50);
      score += Math.floor(ratio / 5) * 10;
      return score;
    }

    var bestMat = null;
    var bestPenalty = 1e9;
    for (var m = 0; m < 8; m++) {
      var cand = [];
      for (var mr = 0; mr < size; mr++) {
        var rowArr = new Uint8Array(size);
        for (var mc = 0; mc < size; mc++) {
          rowArr[mc] = isFunc[mr][mc] ? modules[mr][mc] : (modules[mr][mc] ^ (maskCond(m, mr, mc) ? 1 : 0));
        }
        cand.push(rowArr);
      }
      applyFormat(cand, m);
      var pen = penaltyScore(cand);
      if (pen < bestPenalty) {
        bestPenalty = pen;
        bestMat = cand;
      }
    }

    return { version: ver, size: size, matrix: bestMat };
  }

  function drawQrToCanvas(canvas, text, pxSize) {
    var qr = encodeQrMatrix(text);
    if (!qr || !canvas) return false;
    var quiet = 4;
    var totalMods = qr.size + quiet * 2;
    var scale = Math.max(2, Math.floor((pxSize || 220) / totalMods));
    var dim = totalMods * scale;
    canvas.width = dim;
    canvas.height = dim;
    var ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, dim, dim);
    ctx.fillStyle = '#000000';
    for (var r = 0; r < qr.size; r++) {
      for (var c = 0; c < qr.size; c++) {
        if (qr.matrix[r][c]) {
          ctx.fillRect((c + quiet) * scale, (r + quiet) * scale, scale, scale);
        }
      }
    }
    return true;
  }

  function renderQrDataUrl(text, pxSize) {
    if (typeof document === 'undefined') return '';
    var c = document.createElement('canvas');
    if (!drawQrToCanvas(c, text, pxSize || 220)) return '';
    return c.toDataURL('image/png');
  }

  // =========================================================================
  // 2. CODE 128-B BARCODE ENCODER & TSPL2 LABEL BUILDER
  // =========================================================================
  var CODE128_PATTERNS = [
    '212222','222122','222221','121223','121322','131222','122213','122312','132212','221213',
    '221312','231212','112232','122132','122231','113222','123122','123221','223211','221132',
    '221231','213212','223112','312131','311222','321122','321221','312212','322112','322211',
    '212123','212321','232121','111323','131123','131321','112313','132113','132311','211313',
    '231113','231311','112133','112331','132131','113123','113321','133121','313121','211331',
    '231131','213113','213311','213131','311123','311321','331121','312113','312311','332111',
    '314111','221411','431111','111224','111422','121124','121421','141122','141221','112214',
    '112412','122114','122411','142112','142211','241211','221114','413111','241112','134111',
    '111242','121142','121241','114212','124112','124211','411212','421112','421211','212141',
    '214121','412121','111143','111341','131141','114113','114311','411113','411311','113141',
    '114131','311141','411131','211412','211214','211232','2331112'
  ];

  function encodeCode128B(rawText) {
    var clean = String(rawText || '').replace(/[^\x20-\x7E]/g, '').trim();
    if (!clean) clean = 'ALM-000101';
    var codes = [104]; // Start B
    var checksum = 104;
    for (var i = 0; i < clean.length; i++) {
      var v = clean.charCodeAt(i) - 32;
      if (v < 0 || v > 94) v = 0;
      codes.push(v);
      checksum += v * (i + 1);
    }
    codes.push(checksum % 103);
    codes.push(106); // Stop

    var modules = [];
    for (var k = 0; k < codes.length; k++) {
      var pat = CODE128_PATTERNS[codes[k]];
      for (var p = 0; p < pat.length; p++) {
        var w = parseInt(pat.charAt(p), 10);
        var isBar = (p % 2 === 0);
        for (var r = 0; r < w; r++) modules.push(isBar ? 1 : 0);
      }
    }
    return { text: clean, modules: modules };
  }

  function drawCode128ToCanvas(canvas, text, widthPx, heightPx) {
    var enc = encodeCode128B(text);
    if (!canvas) return false;
    var w = widthPx || 320, h = heightPx || 72;
    canvas.width = w;
    canvas.height = h;
    var ctx = canvas.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, w, h);
    var totalMods = enc.modules.length + 20;
    var modW = w / totalMods;
    var x0 = 10 * modW;
    ctx.fillStyle = '#000000';
    for (var i = 0; i < enc.modules.length; i++) {
      if (enc.modules[i]) {
        ctx.fillRect(x0 + i * modW, 4, Math.ceil(modW), h - 8);
      }
    }
    return true;
  }

  function sanitizeTsplAscii(s) {
    return String(s || '').replace(/[^\x20-\x7E]/g, ' ').replace(/"/g, "'").replace(/\s+/g, ' ').trim();
  }

  function uint8ToBase64(bytes) {
    if (typeof Buffer !== 'undefined') return Buffer.from(bytes).toString('base64');
    var bin = '';
    var chunk = 8192;
    for (var i = 0; i < bytes.length; i += chunk) {
      var sub = bytes.subarray(i, Math.min(i + chunk, bytes.length));
      bin += String.fromCharCode.apply(null, sub);
    }
    return btoa(bin);
  }

  function buildTsplLabelCommand(opts) {
    var wMm = Math.max(20, Math.min(110, Number(opts.widthMm) || 50));
    var hMm = Math.max(15, Math.min(100, Number(opts.heightMm) || 30));
    var gapMm = Math.max(1, Math.min(10, Number(opts.gapMm) || 2));
    var density = Math.max(1, Math.min(15, Number(opts.density) || 10));
    var copies = Math.max(1, Math.min(500, Number(opts.copies) || 1));
    var textScale = Math.max(0.65, Math.min(1.60, Number(opts.textScale) || 1.0));
    var showCompany = opts.showCompany === true;
    var showPrice = opts.showPrice === true;
    var dotsW = Math.round(wMm * 8);
    var dotsH = Math.round(hMm * 8);

    var sku = sanitizeTsplAscii(opts.sku || 'ALM-000101') || 'ALM-000101';
    var company = showCompany ? sanitizeTsplAscii(opts.companyName || '').slice(0, 26) : '';
    var title = sanitizeTsplAscii(opts.title || opts.productName || 'AL-MIZAN').slice(0, 26);
    var price = showPrice ? sanitizeTsplAscii(opts.priceText || '').slice(0, 24) : '';

    var tsplFont = textScale >= 1.25 ? '3' : (textScale <= 0.80 ? '1' : '2');
    var charW = tsplFont === '3' ? 16 : (tsplFont === '1' ? 8 : 12);
    var lineH = tsplFont === '3' ? 24 : (tsplFont === '1' ? 14 : 20);

    // Center Code 128 horizontally based on module count
    var enc = encodeCode128B(sku);
    var narrow = (enc.modules.length * 2 <= Math.floor(dotsW * 0.86)) ? 2 : 1;
    var bcWidth = enc.modules.length * narrow;
    var bcX = Math.max(8, Math.floor((dotsW - bcWidth) / 2));
    var bcH = Math.max(36, Math.min(92, Math.floor(dotsH * 0.42)));

    var topCount = (company ? 1 : 0) + (title ? 1 : 0);
    var topH = topCount * (lineH + 4);
    var bottomH = 22 + (price ? (lineH + 6) : 0);
    var totalH = topH + 6 + bcH + 6 + bottomH;
    var curY = Math.max(4, Math.floor((dotsH - totalH) / 2));

    var lines = [
      'SIZE ' + wMm + ' mm,' + hMm + ' mm',
      'GAP ' + gapMm + ' mm,0 mm',
      'SHIFT 0',
      'OFFSET 0 mm',
      'DIRECTION 1,0',
      'DENSITY ' + density,
      'SPEED 4',
      'REFERENCE 0,0',
      'CLS'
    ];
    if (company) {
      var cx = Math.max(8, Math.floor((dotsW - company.length * charW) / 2));
      lines.push('TEXT ' + cx + ',' + curY + ',"' + tsplFont + '",0,1,1,"' + company + '"');
      curY += lineH + 4;
    }
    if (title) {
      var tx = Math.max(8, Math.floor((dotsW - title.length * charW) / 2));
      lines.push('TEXT ' + tx + ',' + curY + ',"' + tsplFont + '",0,1,1,"' + title + '"');
      curY += lineH + 4;
    }
    var bcY = curY + 4;
    lines.push('BARCODE ' + bcX + ',' + bcY + ',"128",' + bcH + ',2,0,' + narrow + ',' + narrow + ',"' + sku + '"');
    if (price) {
      var py = Math.min(dotsH - lineH - 4, bcY + bcH + 26);
      var px = Math.max(8, Math.floor((dotsW - price.length * charW) / 2));
      lines.push('TEXT ' + px + ',' + py + ',"' + tsplFont + '",0,1,1,"' + price + '"');
    }
    lines.push('PRINT ' + copies + ',1');
    return lines.join('\r\n') + '\r\n';
  }

  // Unified dead-center Arabic + Code 128 label canvas renderer (matches Android v1.7.1 1:1)
  function drawCenteredLabelToCanvas(c, opts) {
    var pxW = c.width;
    var pxH = c.height;
    var ctx = c.getContext('2d');
    var textScale = Math.max(0.65, Math.min(1.60, Number(opts.textScale) || 1.0));
    var showCompany = opts.showCompany === true;
    var showPrice = opts.showPrice === true;
    var company = showCompany ? String(opts.companyName || '').trim() : '';
    var productName = String(opts.productName || opts.title || '').trim();
    var priceText = showPrice ? String(opts.priceText || '').trim() : '';
    var enc = encodeCode128B(opts.sku || 'ALM-000101');
    var crispDots = opts.crispMonochrome === true;

    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, pxW, pxH);
    ctx.fillStyle = '#000000';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';

    var padX = Math.max(6, Math.round(pxW * 0.055));
    var maxTextW = Math.max(32, pxW - padX * 2);

    var topSpecs = [];
    if (company) {
      topSpecs.push({ text: company, targetPx: Math.max(11, Math.min(34, pxH * 0.088)) * textScale, minPx: 9, bold: false, mono: false });
    }
    if (productName) {
      topSpecs.push({ text: productName, targetPx: Math.max(13, Math.min(44, pxH * (company ? 0.115 : 0.132))) * textScale, minPx: 10, bold: true, mono: false });
    }

    var bottomSpecs = [];
    bottomSpecs.push({ text: enc.text, targetPx: Math.max(11, Math.min(32, pxH * (priceText ? 0.085 : 0.102))) * textScale, minPx: 9, bold: !priceText, mono: true });
    if (priceText) {
      bottomSpecs.push({ text: priceText, targetPx: Math.max(13, Math.min(44, pxH * 0.125)) * textScale, minPx: 10, bold: true, mono: false });
    }

    function fontStr(spec, sz) {
      return (spec.bold ? 'bold ' : '') + sz.toFixed(1) + 'px ' + (spec.mono ? 'Consolas, "Courier New", monospace' : 'Tahoma, Arial, sans-serif');
    }

    function measureGroup(specs, extraScale) {
      var es = extraScale || 1.0;
      return specs.map(function (sp) {
        var minSz = Math.max(8, sp.minPx * Math.min(1, es));
        var sz = Math.max(minSz, sp.targetPx * es);
        ctx.font = fontStr(sp, sz);
        while (sz > minSz && ctx.measureText(sp.text).width > maxTextW) {
          sz -= 0.75;
          ctx.font = fontStr(sp, sz);
        }
        return { spec: sp, sz: sz, boxH: sz * 1.18 };
      });
    }

    var padY = Math.max(4, pxH * 0.045);
    var lineGap = Math.max(2, pxH * 0.016);
    var gapTop = Math.max(4, pxH * 0.032);
    var gapBottom = Math.max(3, pxH * 0.025);
    var minBarH = Math.max(28, pxH * 0.30);

    function groupHeight(arr) {
      var total = 0;
      for (var i = 0; i < arr.length; i++) total += arr[i].boxH;
      if (arr.length > 1) total += (arr.length - 1) * lineGap;
      return total;
    }

    var mTop = measureGroup(topSpecs, 1.0);
    var mBot = measureGroup(bottomSpecs, 1.0);
    var topH = groupHeight(mTop);
    var botH = groupHeight(mBot);
    var maxTextBudget = Math.max(24, pxH - padY * 2 - gapTop - gapBottom - minBarH);
    if (topH + botH > maxTextBudget && (topH + botH) > 0) {
      var shrink = Math.max(0.45, Math.min(1.0, maxTextBudget / (topH + botH)));
      mTop = measureGroup(topSpecs, shrink);
      mBot = measureGroup(bottomSpecs, shrink);
      topH = groupHeight(mTop);
      botH = groupHeight(mBot);
    }

    var remainForBar = Math.max(minBarH, pxH - padY * 2 - topH - botH - gapTop - gapBottom);
    var idealRatio = (!company && !priceText) ? 0.44 : 0.38;
    var barH = Math.max(minBarH, Math.min(remainForBar, pxH * idealRatio));

    var totalStackH = topH + gapTop + barH + gapBottom + botH;
    var startY = Math.max(2, (pxH - totalStackH) / 2);

    // 1. Top centered typography
    var curY = startY;
    for (var ti = 0; ti < mTop.length; ti++) {
      var mt = mTop[ti];
      ctx.font = fontStr(mt.spec, mt.sz);
      ctx.fillText(mt.spec.text, pxW / 2, curY + mt.boxH / 2, maxTextW);
      curY += mt.boxH + (ti < mTop.length - 1 ? lineGap : 0);
    }

    // 2. Center razor-sharp Code 128 bars (merged contiguous runs, symmetrically centered)
    var barTop = Math.round(startY + topH + gapTop);
    var barDrawH = Math.round(barH);
    var mods = enc.modules;
    if (crispDots) {
      var narrow = 1;
      for (var cand = 3; cand >= 1; cand--) {
        if (mods.length * cand <= Math.floor(pxW * 0.86)) { narrow = cand; break; }
      }
      var exactW = mods.length * narrow;
      var barLeft = Math.floor((pxW - exactW) / 2);
      if (exactW <= pxW - 8) {
        var idx = 0;
        while (idx < mods.length) {
          if (mods[idx]) {
            var runStart = idx;
            while (idx < mods.length && mods[idx]) idx++;
            ctx.fillRect(barLeft + runStart * narrow, barTop, (idx - runStart) * narrow, barDrawH);
          } else { idx++; }
        }
      } else {
        var uW = pxW * 0.90;
        var mW = uW / mods.length;
        var sX = (pxW - uW) / 2;
        var idx2 = 0;
        while (idx2 < mods.length) {
          if (mods[idx2]) {
            var rs2 = idx2;
            while (idx2 < mods.length && mods[idx2]) idx2++;
            ctx.fillRect(sX + rs2 * mW, barTop, (idx2 - rs2) * mW, barDrawH);
          } else { idx2++; }
        }
      }
    } else {
      var usableW = pxW * 0.86;
      var modW = usableW / mods.length;
      var startX = (pxW - usableW) / 2;
      var idx3 = 0;
      while (idx3 < mods.length) {
        if (mods[idx3]) {
          var rs3 = idx3;
          while (idx3 < mods.length && mods[idx3]) idx3++;
          ctx.fillRect(startX + rs3 * modW, barTop, (idx3 - rs3) * modW, barDrawH);
        } else { idx3++; }
      }
    }

    // 3. Bottom centered typography (SKU + optional Price)
    var botCurY = barTop + barDrawH + gapBottom;
    for (var bi = 0; bi < mBot.length; bi++) {
      var mb = mBot[bi];
      ctx.font = fontStr(mb.spec, mb.sz);
      ctx.fillText(mb.spec.text, pxW / 2, botCurY + mb.boxH / 2, maxTextW);
      botCurY += mb.boxH + (bi < mBot.length - 1 ? lineGap : 0);
    }

    return { barcodeCode: enc.text, startY: startY, totalStackH: totalStackH };
  }

  function renderLabelPreviewToCanvas(canvas, opts) {
    if (!canvas) return null;
    var wMm = Math.max(20, Math.min(110, Number(opts.widthMm) || 50));
    var hMm = Math.max(15, Math.min(100, Number(opts.heightMm) || 30));
    canvas.width = Math.round(wMm * 8);
    canvas.height = Math.round(hMm * 8);
    var meta = drawCenteredLabelToCanvas(canvas, Object.assign({}, opts, { crispMonochrome: true }));
    var ctx = canvas.getContext('2d');
    ctx.strokeStyle = '#94A3B8';
    ctx.lineWidth = 2;
    ctx.strokeRect(1, 1, canvas.width - 2, canvas.height - 2);
    return meta;
  }

  // Render crisp dead-centered Arabic + Code 128 thermal label to PNG Base64 (for Vector PDF/GDI Bridge printing)
  function renderVectorLabelPngBase64(opts) {
    if (typeof document === 'undefined') return '';
    var wMm = Math.max(20, Math.min(110, Number(opts.widthMm) || 50));
    var hMm = Math.max(15, Math.min(100, Number(opts.heightMm) || 30));
    var dpi = 300;
    var c = document.createElement('canvas');
    c.width = Math.round((wMm / 25.4) * dpi);
    c.height = Math.round((hMm / 25.4) * dpi);
    drawCenteredLabelToCanvas(c, Object.assign({}, opts, { crispMonochrome: false }));
    return c.toDataURL('image/png').replace(/^data:image\/png;base64,/, '');
  }

  // Build dead-centered 203 DPI 1-bit full-label TSPL2 BITMAP packet as Base64 (full Arabic + zero firmware shift!)
  function buildCenteredTsplBitmapBase64(opts) {
    if (typeof document === 'undefined') {
      var fallback = buildTsplLabelCommand(opts);
      var fbBytes = new Uint8Array(fallback.length);
      for (var k = 0; k < fallback.length; k++) fbBytes[k] = fallback.charCodeAt(k) & 0xFF;
      return uint8ToBase64(fbBytes);
    }
    var wMm = Math.max(20, Math.min(110, Number(opts.widthMm) || 50));
    var hMm = Math.max(15, Math.min(100, Number(opts.heightMm) || 30));
    var gapMm = Math.max(1, Math.min(10, Number(opts.gapMm) || 2));
    var density = Math.max(1, Math.min(15, Number(opts.density) || 10));
    var copies = Math.max(1, Math.min(500, Number(opts.copies) || 1));

    var wDots = wMm * 8;
    var hDots = hMm * 8;
    var c = document.createElement('canvas');
    c.width = wDots;
    c.height = hDots;
    drawCenteredLabelToCanvas(c, Object.assign({}, opts, { crispMonochrome: true }));

    var ctx = c.getContext('2d');
    var imgData = ctx.getImageData(0, 0, wDots, hDots).data;
    var widthBytes = Math.ceil(wDots / 8);
    var packed = new Uint8Array(widthBytes * hDots);
    packed.fill(0xFF);
    for (var y = 0; y < hDots; y++) {
      var rowOff = y * widthBytes;
      for (var x = 0; x < wDots; x++) {
        var p = (y * wDots + x) * 4;
        var lum = 0.299 * imgData[p] + 0.587 * imgData[p + 1] + 0.114 * imgData[p + 2];
        if (lum < 165) {
          packed[rowOff + (x >> 3)] &= ~(1 << (7 - (x & 7)));
        }
      }
    }

    var header =
      'SIZE ' + wMm + ' mm,' + hMm + ' mm\r\n' +
      'GAP ' + gapMm + ' mm,0 mm\r\n' +
      'SHIFT 0\r\n' +
      'OFFSET 0 mm\r\n' +
      'DIRECTION 1,0\r\n' +
      'DENSITY ' + density + '\r\n' +
      'REFERENCE 0,0\r\n' +
      'CLS\r\n' +
      'BITMAP 0,0,' + widthBytes + ',' + hDots + ',0,';
    var footer = '\r\nPRINT ' + copies + ',1\r\n';

    var totalLen = header.length + packed.length + footer.length;
    var out = new Uint8Array(totalLen);
    var pos = 0;
    for (var i = 0; i < header.length; i++) out[pos++] = header.charCodeAt(i) & 0xFF;
    out.set(packed, pos);
    pos += packed.length;
    for (var j = 0; j < footer.length; j++) out[pos++] = footer.charCodeAt(j) & 0xFF;
    return uint8ToBase64(out);
  }

  // =========================================================================
  // 3. HIGH-RES A4 ARABIC RTL INVOICE CANVAS RENDERER (Direct Bridge Print)
  // =========================================================================
  function wrapTextLines(ctx, text, maxW, maxLines) {
    var words = String(text || '').replace(/\r/g, '').split(/\s+/);
    var lines = [];
    var cur = '';
    for (var i = 0; i < words.length; i++) {
      var test = cur ? (cur + ' ' + words[i]) : words[i];
      if (ctx.measureText(test).width <= maxW || !cur) {
        cur = test;
      } else {
        lines.push(cur);
        cur = words[i];
        if (lines.length >= maxLines) break;
      }
    }
    if (cur && lines.length < maxLines) lines.push(cur);
    return lines;
  }

  function renderInvoiceA4PngBase64(settings, invoice, items, monochrome) {
    if (typeof document === 'undefined') return '';
    var E = root.AlMizanEngine;
    var W = 1240, H = 1754; // 150 DPI crisp A4 canvas (scaled cleanly to 600 DPI by Win7 GDI)
    var c = document.createElement('canvas');
    c.width = W;
    c.height = H;
    var ctx = c.getContext('2d');
    var mono = monochrome !== false;
    var accent = mono ? '#111111' : '#0B4F4A';
    var subText = mono ? '#333333' : '#475569';
    var lightBg = mono ? '#F3F4F6' : '#ECFDF5';
    var borderCol = mono ? '#222222' : '#CBD5E1';
    var scale = Math.max(0.85, Math.min(1.35, Number(settings.invoiceFontScale) || 1.0));
    var subScale = Math.max(0.85, Math.min(2.00, Number(settings.invoiceHeaderSubFontScale) > 0 ? Number(settings.invoiceHeaderSubFontScale) : 1.35));
    var margin = Math.round(((Number(settings.invoiceMarginPt) || 28) / 595) * W);

    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, W, H);
    ctx.direction = 'rtl';

    var y = margin;
    var rightX = W - margin;
    var leftX = margin;
    var contentW = W - margin * 2;

    // Pre-calculate QR count & horizontal zones so Right (Shop Info) and Middle (Invoice Title/Date/Customer) never collide
    var qrItems = [];
    if (settings.showQrOnInvoices && settings.qrChannelUrl) {
      qrItems.push({ url: settings.qrChannelUrl, label: settings.qrChannelLabel || 'قناة التلغرام' });
    }
    if (settings.showSecondaryQrOnInvoices && settings.qrSecondaryUrl) {
      qrItems.push({ url: settings.qrSecondaryUrl, label: settings.qrSecondaryLabel || 'QR 2' });
    }
    var qrPx = Math.round(((Number(settings.invoiceQrSizePt) || 66) / 595) * W);
    qrPx = Math.max(88, Math.min(175, qrPx));
    var qrGap = 18;
    var qrBlockW = qrItems.length ? (qrItems.length * qrPx + (qrItems.length - 1) * qrGap + 24) : 0;

    var innerLeft = leftX + 18;
    var innerRight = rightX - 18;
    var midLeftX = innerLeft + qrBlockW;
    var remainingW = Math.max(360, innerRight - midLeftX);
    var colGap = 24;
    var rightMaxW = Math.max(240, Math.floor((remainingW - colGap) * 0.58));
    var midMaxW = Math.max(180, Math.floor((remainingW - colGap) * 0.42));

    function buildWrappedHeaderLines(text, basePx, minPx, bold, color, maxW, maxLines) {
      var clean = String(text || '').trim();
      if (!clean) return [];
      var sz = basePx;
      var lines = [];
      while (sz >= minPx) {
        ctx.font = (bold ? 'bold ' : '') + Math.round(sz) + 'px Tahoma, Arial, sans-serif';
        lines = wrapTextLines(ctx, clean, maxW, maxLines);
        var tooWide = lines.some(function (ln) { return ctx.measureText(ln).width > maxW; });
        if (!tooWide || sz <= minPx) break;
        sz -= 1.2;
      }
      var lh = Math.round(sz * 1.28);
      return lines.map(function (ln) { return { text: ln, sz: Math.round(sz), bold: bold, color: color, lh: lh }; });
    }

    var subColor = mono ? '#000000' : '#CCFBF1';
    var rightLines = [];
    rightLines = rightLines.concat(buildWrappedHeaderLines(settings.companyName || 'نظام الميزان للمحاسبة', 36 * scale, 22, true, mono ? '#000000' : '#ffffff', rightMaxW, 1));
    if (settings.businessActivity) {
      rightLines = rightLines.concat(buildWrappedHeaderLines(settings.businessActivity, 21 * scale * subScale, 16, true, subColor, rightMaxW, 2));
    }
    if (settings.address) {
      rightLines = rightLines.concat(buildWrappedHeaderLines(settings.address, 20 * scale * subScale, 15, false, subColor, rightMaxW, 2));
    }
    var phoneParts = [];
    if (settings.phone) phoneParts.push(String(settings.phone).trim());
    if (settings.invoiceShowTaxNumber && settings.taxNumber) phoneParts.push('ضريبي: ' + String(settings.taxNumber).trim());
    if (phoneParts.length) {
      rightLines = rightLines.concat(buildWrappedHeaderLines(phoneParts.join(' | '), 20 * scale * subScale, 15, mono, subColor, rightMaxW, 1));
    }

    var invTitle = invoice.type === 'SALE'
      ? (settings.invoiceTitleSale || 'فاتورة مبيعات')
      : 'فاتورة مشتريات';
    var invSub = 'رقم الفاتورة: ' + invoice.invoiceNumber +
      (invoice.type === 'SALE' && settings.invoiceShowPriceTier ? (' (' + E.PriceTier.labelAr(invoice.priceTier) + ')') : '');
    var partyLabel = (invoice.type === 'SALE' ? 'العميل: ' : 'المستورد / المورد: ') + (invoice.contactName || 'عميل نقدي');

    var midLines = [];
    midLines = midLines.concat(buildWrappedHeaderLines(invTitle, 29 * scale, 19, true, mono ? '#000000' : '#FDE68A', midMaxW, 1));
    midLines = midLines.concat(buildWrappedHeaderLines(invSub, 19 * scale, 14, mono, mono ? '#000000' : '#ffffff', midMaxW, 1));
    midLines = midLines.concat(buildWrappedHeaderLines('التاريخ: ' + E.formatDate(invoice.dateMillis), 19 * scale, 14, mono, subColor, midMaxW, 1));
    midLines = midLines.concat(buildWrappedHeaderLines(partyLabel, 20 * scale, 14, true, mono ? '#000000' : '#ffffff', midMaxW, 1));

    var lineGap = 6;
    function colH(arr) {
      if (!arr.length) return 0;
      var total = 0;
      for (var k = 0; k < arr.length; k++) total += arr[k].lh;
      return total + (arr.length - 1) * lineGap;
    }
    var rTotalH = colH(rightLines);
    var mTotalH = colH(midLines);
    var qrTotalH = qrItems.length ? (qrPx + 42) : 0;
    var headerH = Math.max(198, qrTotalH + 20, rTotalH + 44, mTotalH + 44);

    // Draw unified clean header band (NO second Seller/Date/Currency/Status rectangle!)
    ctx.fillStyle = mono ? '#ffffff' : '#073B37';
    ctx.fillRect(leftX, y, contentW, headerH);
    ctx.strokeStyle = accent;
    ctx.lineWidth = mono ? 3 : 1;
    ctx.strokeRect(leftX, y, contentW, headerH);
    if (mono) {
      ctx.beginPath();
      ctx.moveTo(leftX, y + headerH - 6);
      ctx.lineTo(rightX, y + headerH - 6);
      ctx.lineWidth = 4;
      ctx.stroke();
    }

    // Draw QRs vertically centered on left side of header
    var qrCursorX = innerLeft;
    var qrTopY = y + Math.max(14, Math.floor((headerH - (qrPx + 26)) / 2));
    qrItems.forEach(function (qi) {
      var qc = document.createElement('canvas');
      if (!drawQrToCanvas(qc, qi.url, qrPx)) return;
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(qrCursorX - 4, qrTopY - 4, qrPx + 8, qrPx + 8);
      if (mono) {
        ctx.strokeStyle = '#000000';
        ctx.lineWidth = 2;
        ctx.strokeRect(qrCursorX - 4, qrTopY - 4, qrPx + 8, qrPx + 8);
      }
      ctx.drawImage(qc, qrCursorX, qrTopY, qrPx, qrPx);
      ctx.fillStyle = mono ? '#000000' : '#FDE68A';
      ctx.font = 'bold 15px Tahoma, Arial, sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(String(qi.label || '').slice(0, 16), qrCursorX + qrPx / 2, qrTopY + qrPx + 20, qrPx + 12);
      qrCursorX += qrPx + qrGap;
    });

    // Draw Right Column (Shop Name, Activity, Address, Phone) vertically centered
    ctx.textAlign = 'right';
    ctx.textBaseline = 'middle';
    var rCurY = y + Math.max(16, (headerH - rTotalH) / 2);
    rightLines.forEach(function (ln, idx) {
      ctx.fillStyle = ln.color;
      ctx.font = (ln.bold ? 'bold ' : '') + ln.sz + 'px Tahoma, Arial, sans-serif';
      ctx.fillText(ln.text, innerRight, rCurY + ln.lh / 2, rightMaxW);
      rCurY += ln.lh + (idx < rightLines.length - 1 ? lineGap : 0);
    });

    // Draw Middle Column (Invoice Title, Number, Single Date, Customer) vertically centered
    ctx.textAlign = 'left';
    var mCurY = y + Math.max(16, (headerH - mTotalH) / 2);
    midLines.forEach(function (ln, idx) {
      ctx.fillStyle = ln.color;
      ctx.font = (ln.bold ? 'bold ' : '') + ln.sz + 'px Tahoma, Arial, sans-serif';
      ctx.fillText(ln.text, midLeftX, mCurY + ln.lh / 2, midMaxW);
      mCurY += ln.lh + (idx < midLines.length - 1 ? lineGap : 0);
    });
    ctx.textBaseline = 'alphabetic';

    y += headerH + 22;

    // Items Table Header
    var colX = {
      idx: rightX - 24,
      name: rightX - 80,
      qty: leftX + 430,
      price: leftX + 240,
      total: leftX + 18
    };
    ctx.fillStyle = accent;
    ctx.fillRect(leftX, y, contentW, 46);
    ctx.fillStyle = '#ffffff';
    ctx.font = 'bold ' + Math.round(19 * scale) + 'px Tahoma, Arial, sans-serif';
    ctx.textAlign = 'right';
    ctx.fillText('#', colX.idx, y + 30);
    ctx.fillText('الصنف / البيان', colX.name, y + 30);
    ctx.textAlign = 'center';
    ctx.fillText('الكمية', colX.qty, y + 30);
    ctx.fillText('سعر الوحدة', colX.price, y + 30);
    ctx.textAlign = 'left';
    ctx.fillText('الإجمالي', colX.total, y + 30);
    y += 46;

    var maxRows = Math.min(items.length, 24);
    for (var i = 0; i < maxRows; i++) {
      var it = items[i];
      var rowH = 44;
      if (i % 2 === 1) {
        ctx.fillStyle = '#F8FAFC';
        ctx.fillRect(leftX, y, contentW, rowH);
      }
      ctx.strokeStyle = '#CBD5E1';
      ctx.lineWidth = 1;
      ctx.strokeRect(leftX, y, contentW, rowH);

      ctx.fillStyle = '#000000';
      ctx.font = Math.round(18 * scale) + 'px Tahoma, Arial, sans-serif';
      ctx.textAlign = 'right';
      ctx.fillText(String(i + 1), colX.idx, y + 29);
      ctx.fillText(String(it.productName || '').slice(0, 42), colX.name, y + 29);

      var qtyTxt = it.quantityDisplay
        ? it.quantityDisplay
        : (E.formatNumber(it.quantity) + (settings.invoiceShowItemUnit ? (' ' + (it.unit || 'قطعة')) : ''));
      ctx.textAlign = 'center';
      ctx.fillText(qtyTxt, colX.qty, y + 29);
      ctx.fillText(E.formatNumber(it.unitPrice), colX.price, y + 29);
      ctx.textAlign = 'left';
      ctx.font = 'bold ' + Math.round(18 * scale) + 'px Tahoma, Arial, sans-serif';
      ctx.fillText(E.formatMoney(it.lineTotal, invoice.currency), colX.total, y + 29);
      y += rowH;
    }

    y += 22;

    // Totals Box (Left) + Notes Box (Right)
    var totalsW = 420;
    var totalsX = leftX;
    var totalsH = 195;
    ctx.fillStyle = lightBg;
    ctx.fillRect(totalsX, y, totalsW, totalsH);
    ctx.strokeStyle = accent;
    ctx.lineWidth = 2;
    ctx.strokeRect(totalsX, y, totalsW, totalsH);

    function drawTotalRow(lbl, val, rowY, bold) {
      ctx.fillStyle = bold ? accent : '#111111';
      ctx.font = (bold ? 'bold ' : '') + Math.round((bold ? 22 : 18) * scale) + 'px Tahoma, Arial, sans-serif';
      ctx.textAlign = 'right';
      ctx.fillText(lbl, totalsX + totalsW - 14, rowY);
      ctx.textAlign = 'left';
      ctx.fillText(val, totalsX + 14, rowY);
    }
    var ty = y + 32;
    drawTotalRow('المجموع الفرعي:', E.formatMoney(invoice.subtotal, invoice.currency), ty, false); ty += 30;
    if (invoice.discountAmount > 0.01) {
      drawTotalRow('الخصم:', '- ' + E.formatMoney(invoice.discountAmount, invoice.currency), ty, false); ty += 30;
    }
    if (invoice.taxAmount > 0.01) {
      drawTotalRow('الضريبة:', '+ ' + E.formatMoney(invoice.taxAmount, invoice.currency), ty, false); ty += 30;
    }
    drawTotalRow('الصافي الإجمالي:', E.formatMoney(invoice.totalAmount, invoice.currency), ty, true); ty += 34;
    drawTotalRow('المدفوع:', E.formatMoney(invoice.paidAmount, invoice.currency), ty, false); ty += 30;
    if (settings.invoiceShowRemaining) {
      drawTotalRow('المتبقي:', E.formatMoney(invoice.remainingAmount, invoice.currency), ty, true);
    }

    // Notes Box (Right)
    var effNote = String(invoice.notes || '').trim() || String(settings.invoiceDefaultNote || '').trim();
    if (settings.invoiceShowNotes && effNote) {
      var notesW = contentW - totalsW - 22;
      var notesX = totalsX + totalsW + 22;
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(notesX, y, notesW, totalsH);
      ctx.strokeStyle = borderCol;
      ctx.lineWidth = 1.5;
      ctx.strokeRect(notesX, y, notesW, totalsH);
      ctx.fillStyle = accent;
      ctx.textAlign = 'right';
      ctx.font = 'bold ' + Math.round(19 * scale) + 'px Tahoma, Arial, sans-serif';
      ctx.fillText('ملاحظات الفاتورة:', notesX + notesW - 14, y + 32);
      ctx.fillStyle = '#111111';
      ctx.font = Math.round(18 * scale) + 'px Tahoma, Arial, sans-serif';
      var nLines = wrapTextLines(ctx, effNote, notesW - 28, 4);
      for (var nl = 0; nl < nLines.length; nl++) {
        ctx.fillText(nLines[nl], notesX + notesW - 14, y + 66 + nl * 30);
      }
    }

    // Signature & Footer near bottom
    var footY = H - margin - 95;
    if (settings.invoiceShowSignatureLine) {
      ctx.strokeStyle = borderCol;
      ctx.lineWidth = 1.5;
      ctx.beginPath();
      ctx.moveTo(rightX - 280, footY); ctx.lineTo(rightX - 20, footY);
      ctx.moveTo(leftX + 20, footY); ctx.lineTo(leftX + 280, footY);
      ctx.stroke();
      ctx.fillStyle = subText;
      ctx.font = 'bold 17px Tahoma, Arial, sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText('توقيع البائع / الختم', rightX - 150, footY + 26);
      ctx.fillText('توقيع المستلم', leftX + 150, footY + 26);
    }

    if (settings.invoiceFooter) {
      ctx.fillStyle = subText;
      ctx.font = '17px Tahoma, Arial, sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(settings.invoiceFooter, W / 2, H - margin - 14, contentW);
    }

    return c.toDataURL('image/png').replace(/^data:image\/png;base64,/, '');
  }

  var api = {
    encodeQrMatrix: encodeQrMatrix,
    drawQrToCanvas: drawQrToCanvas,
    renderQrDataUrl: renderQrDataUrl,
    encodeCode128B: encodeCode128B,
    drawCode128ToCanvas: drawCode128ToCanvas,
    buildTsplLabelCommand: buildTsplLabelCommand,
    buildCenteredTsplBitmapBase64: buildCenteredTsplBitmapBase64,
    renderLabelPreviewToCanvas: renderLabelPreviewToCanvas,
    renderVectorLabelPngBase64: renderVectorLabelPngBase64,
    renderInvoiceA4PngBase64: renderInvoiceA4PngBase64
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  } else {
    root.AlMizanPrint = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
