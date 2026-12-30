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

  function buildTsplLabelCommand(opts) {
    var wMm = Math.max(20, Math.min(110, Number(opts.widthMm) || 50));
    var hMm = Math.max(15, Math.min(100, Number(opts.heightMm) || 30));
    var gapMm = Math.max(1, Math.min(10, Number(opts.gapMm) || 2));
    var density = Math.max(1, Math.min(15, Number(opts.density) || 10));
    var copies = Math.max(1, Math.min(500, Number(opts.copies) || 1));
    var dotsW = Math.round(wMm * 8);
    var dotsH = Math.round(hMm * 8);

    var sku = sanitizeTsplAscii(opts.sku || 'ALM-000101') || 'ALM-000101';
    var title = sanitizeTsplAscii(opts.title || 'AL-MIZAN').slice(0, 26);
    var price = sanitizeTsplAscii(opts.priceText || '').slice(0, 24);

    // Center Code 128 horizontally based on module count
    var enc = encodeCode128B(sku);
    var narrow = (enc.modules.length * 2 + 20 <= dotsW) ? 2 : 1;
    var bcWidth = enc.modules.length * narrow;
    var bcX = Math.max(8, Math.floor((dotsW - bcWidth) / 2));
    var bcH = Math.max(36, Math.min(92, Math.floor(dotsH * 0.42)));
    var bcY = Math.max(28, Math.floor((dotsH - bcH) / 2) - 4);

    var lines = [
      'SIZE ' + wMm + ' mm,' + hMm + ' mm',
      'GAP ' + gapMm + ' mm,0 mm',
      'DENSITY ' + density,
      'SPEED 4',
      'DIRECTION 1',
      'REFERENCE 0,0',
      'CLS'
    ];
    if (title) {
      var tx = Math.max(8, Math.floor((dotsW - title.length * 12) / 2));
      lines.push('TEXT ' + tx + ',8,"2",0,1,1,"' + title + '"');
    }
    lines.push('BARCODE ' + bcX + ',' + bcY + ',"128",' + bcH + ',1,0,' + narrow + ',' + narrow + ',"' + sku + '"');
    if (price) {
      var py = Math.min(dotsH - 26, bcY + bcH + 26);
      var px = Math.max(8, Math.floor((dotsW - price.length * 12) / 2));
      lines.push('TEXT ' + px + ',' + py + ',"2",0,1,1,"' + price + '"');
    }
    lines.push('PRINT ' + copies + ',1');
    return lines.join('\r\n') + '\r\n';
  }

  // Render crisp Arabic + Code 128 thermal label to PNG Base64 (for Vector PDF/GDI Bridge printing)
  function renderVectorLabelPngBase64(opts) {
    if (typeof document === 'undefined') return '';
    var wMm = Math.max(20, Math.min(110, Number(opts.widthMm) || 50));
    var hMm = Math.max(15, Math.min(100, Number(opts.heightMm) || 30));
    var dpi = 300;
    var pxW = Math.round((wMm / 25.4) * dpi);
    var pxH = Math.round((hMm / 25.4) * dpi);
    var c = document.createElement('canvas');
    c.width = pxW;
    c.height = pxH;
    var ctx = c.getContext('2d');
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, pxW, pxH);
    ctx.fillStyle = '#000000';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';

    var pad = Math.round(pxW * 0.05);
    var curY = Math.round(pxH * 0.14);
    if (opts.companyName) {
      ctx.font = 'bold ' + Math.max(14, Math.round(pxH * 0.10)) + 'px Tahoma, Arial, sans-serif';
      ctx.fillText(String(opts.companyName).slice(0, 32), pxW / 2, curY, pxW - pad * 2);
      curY += Math.round(pxH * 0.13);
    }
    if (opts.productName) {
      ctx.font = 'bold ' + Math.max(16, Math.round(pxH * 0.12)) + 'px Tahoma, Arial, sans-serif';
      ctx.fillText(String(opts.productName).slice(0, 34), pxW / 2, curY, pxW - pad * 2);
      curY += Math.round(pxH * 0.11);
    }

    var enc = encodeCode128B(opts.sku || 'ALM-000101');
    var bcTop = curY;
    var bcH = Math.max(40, Math.round(pxH * 0.34));
    var availW = pxW - pad * 2;
    var modW = availW / (enc.modules.length + 12);
    var x0 = pad + 6 * modW;
    for (var i = 0; i < enc.modules.length; i++) {
      if (enc.modules[i]) {
        ctx.fillRect(x0 + i * modW, bcTop, Math.ceil(modW), bcH);
      }
    }

    var skuY = bcTop + bcH + Math.round(pxH * 0.09);
    ctx.font = 'bold ' + Math.max(13, Math.round(pxH * 0.095)) + 'px Consolas, monospace';
    ctx.fillText(enc.text, pxW / 2, skuY, pxW - pad * 2);

    if (opts.priceText) {
      var priceY = Math.min(pxH - Math.round(pxH * 0.08), skuY + Math.round(pxH * 0.12));
      ctx.font = 'bold ' + Math.max(15, Math.round(pxH * 0.115)) + 'px Tahoma, Arial, sans-serif';
      ctx.fillText(String(opts.priceText), pxW / 2, priceY, pxW - pad * 2);
    }

    return c.toDataURL('image/png').replace(/^data:image\/png;base64,/, '');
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
    var scale = Math.max(0.85, Math.min(1.25, Number(settings.invoiceFontScale) || 1.0));
    var margin = Math.round(((Number(settings.invoiceMarginPt) || 28) / 595) * W);

    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, W, H);
    ctx.direction = 'rtl';

    var y = margin;
    var rightX = W - margin;
    var leftX = margin;
    var contentW = W - margin * 2;

    // Header band
    var headerH = 195;
    ctx.fillStyle = mono ? '#ffffff' : '#073B37';
    ctx.fillRect(leftX, y, contentW, headerH);
    ctx.strokeStyle = accent;
    ctx.lineWidth = mono ? 3 : 1;
    ctx.strokeRect(leftX, y, contentW, headerH);

    // Dual QRs on left side of header
    var qrPx = Math.round(((Number(settings.invoiceQrSizePt) || 66) / 595) * W);
    qrPx = Math.max(88, Math.min(155, qrPx));
    var qrCursorX = leftX + 16;
    function drawHeaderQr(url, label) {
      if (!url) return;
      var qc = document.createElement('canvas');
      if (!drawQrToCanvas(qc, url, qrPx)) return;
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(qrCursorX - 4, y + 14, qrPx + 8, qrPx + 8);
      ctx.drawImage(qc, qrCursorX, y + 18, qrPx, qrPx);
      ctx.fillStyle = mono ? '#111111' : '#CCFBF1';
      ctx.font = 'bold 14px Tahoma, Arial, sans-serif';
      ctx.textAlign = 'center';
      ctx.fillText(String(label || '').slice(0, 16), qrCursorX + qrPx / 2, y + 22 + qrPx + 14, qrPx + 12);
      qrCursorX += qrPx + 22;
    }
    if (settings.showQrOnInvoices && settings.qrChannelUrl) {
      drawHeaderQr(settings.qrChannelUrl, settings.qrChannelLabel || 'قناة التلغرام');
    }
    if (settings.showSecondaryQrOnInvoices && settings.qrSecondaryUrl) {
      drawHeaderQr(settings.qrSecondaryUrl, settings.qrSecondaryLabel || 'QR 2');
    }

    // Company details on right side of header
    ctx.textAlign = 'right';
    ctx.fillStyle = mono ? '#000000' : '#ffffff';
    ctx.font = 'bold ' + Math.round(34 * scale) + 'px Tahoma, Arial, sans-serif';
    ctx.fillText(settings.companyName || 'نظام الميزان للمحاسبة', rightX - 20, y + 52);

    ctx.fillStyle = mono ? '#222222' : '#CCFBF1';
    ctx.font = Math.round(20 * scale) + 'px Tahoma, Arial, sans-serif';
    if (settings.businessActivity) ctx.fillText(settings.businessActivity, rightX - 20, y + 88);
    var contactLine = [settings.phone, settings.address].filter(Boolean).join('  •  ');
    if (contactLine) ctx.fillText(contactLine, rightX - 20, y + 120);
    if (settings.invoiceShowTaxNumber && settings.taxNumber) {
      ctx.fillText('الرقم الضريبي: ' + settings.taxNumber, rightX - 20, y + 152);
    }

    y += headerH + 22;

    // Invoice Title & Meta Card
    var invTitle = invoice.type === 'SALE'
      ? (settings.invoiceTitleSale || 'فاتورة مبيعات')
      : 'فاتورة مشتريات';

    ctx.fillStyle = lightBg;
    ctx.fillRect(leftX, y, contentW, 138);
    ctx.strokeStyle = borderCol;
    ctx.lineWidth = 2;
    ctx.strokeRect(leftX, y, contentW, 138);

    ctx.fillStyle = accent;
    ctx.textAlign = 'right';
    ctx.font = 'bold ' + Math.round(26 * scale) + 'px Tahoma, Arial, sans-serif';
    ctx.fillText(invTitle + '  #' + invoice.invoiceNumber, rightX - 18, y + 36);

    // Seller / Admin ABOVE Customer (exact requirement!)
    ctx.fillStyle = '#000000';
    ctx.font = 'bold ' + Math.round(20 * scale) + 'px Tahoma, Arial, sans-serif';
    var sellerLabel = (invoice.type === 'SALE' ? 'البائع / الأدمن: ' : 'المُدخِل / الأدمن: ') + (invoice.createdBy || 'المدير');
    ctx.fillText(sellerLabel, rightX - 18, y + 72);

    var partyLabel = (invoice.type === 'SALE' ? 'العميل: ' : 'المورد / المستورد: ') + (invoice.contactName || 'نقدي');
    ctx.fillText(partyLabel, rightX - 18, y + 108);

    ctx.textAlign = 'left';
    ctx.fillStyle = subText;
    ctx.font = 'bold ' + Math.round(18 * scale) + 'px Tahoma, Arial, sans-serif';
    ctx.fillText('التاريخ: ' + E.formatDate(invoice.dateMillis), leftX + 18, y + 38);
    ctx.fillText('الحالة: ' + E.InvoiceStatus.labelAr(invoice.status), leftX + 18, y + 72);
    if (invoice.type === 'SALE' && settings.invoiceShowPriceTier) {
      ctx.fillText('التسعير: ' + E.PriceTier.labelAr(invoice.priceTier), leftX + 18, y + 108);
    }

    y += 160;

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
    renderVectorLabelPngBase64: renderVectorLabelPngBase64,
    renderInvoiceA4PngBase64: renderInvoiceA4PngBase64
  };

  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  } else {
    root.AlMizanPrint = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
