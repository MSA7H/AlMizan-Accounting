package com.almizan.accounting.util

import android.graphics.Bitmap
import android.graphics.Color
import com.almizan.accounting.domain.AccountingCalculator
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Generates crisp QR Code Bitmaps (e.g., for Telegram channels on top of App & A4 Invoices)
 * and real Code 128 Barcode Bitmaps for live product and label previews.
 */
object QrCodeGenerator {

    fun generateQrBitmap(rawContent: String, sizePx: Int = 360): Bitmap? {
        val content = AccountingCalculator.normalizeChannelUrl(rawContent)
        if (content.isBlank()) return null
        return runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M
            )
            val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }

    fun generateCode128Bitmap(code: String, widthPx: Int = 520, heightPx: Int = 110): Bitmap? {
        val clean = code.trim().filter { it.code in 32..126 }
        if (clean.isBlank()) return null
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 4)
            val matrix = MultiFormatWriter().encode(clean, BarcodeFormat.CODE_128, widthPx, heightPx, hints)
            val w = matrix.width
            val h = matrix.height
            val pixels = IntArray(w * h)
            for (y in 0 until h) {
                val offset = y * w
                for (x in 0 until w) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, w, 0, 0, w, h)
            }
        }.getOrNull()
    }
}
