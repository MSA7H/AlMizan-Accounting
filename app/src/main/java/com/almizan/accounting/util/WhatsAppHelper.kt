package com.almizan.accounting.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.net.URLEncoder

/**
 * WhatsApp direct chat link builder and invoice image sharing utility.
 * Automatically normalizes Iraqi local numbers (07xxxxxxxxx -> 9647xxxxxxxxx) and international numbers.
 */
object WhatsAppHelper {

    fun normalizeWhatsAppPhone(rawPhone: String, defaultCountryCode: String = "964"): String {
        val digits = rawPhone.filter { it.isDigit() }
        if (digits.isBlank()) return ""
        val withoutDoubleZero = if (digits.startsWith("00")) digits.removePrefix("00") else digits
        return when {
            withoutDoubleZero.startsWith(defaultCountryCode) && withoutDoubleZero.length >= 12 -> withoutDoubleZero
            withoutDoubleZero.startsWith("0") && withoutDoubleZero.length in 10..11 ->
                defaultCountryCode + withoutDoubleZero.removePrefix("0")
            withoutDoubleZero.startsWith("7") && withoutDoubleZero.length == 10 ->
                defaultCountryCode + withoutDoubleZero
            else -> withoutDoubleZero
        }
    }

    fun buildWhatsAppUrl(rawPhone: String, prefillText: String = ""): String {
        val normalized = normalizeWhatsAppPhone(rawPhone)
        if (normalized.isBlank()) return ""
        return if (prefillText.isBlank()) {
            "https://wa.me/$normalized"
        } else {
            val encoded = URLEncoder.encode(prefillText, "UTF-8")
            "https://wa.me/$normalized?text=$encoded"
        }
    }

    fun openWhatsAppChat(context: Context, rawPhone: String, prefillText: String = ""): Boolean {
        val url = buildWhatsAppUrl(rawPhone, prefillText)
        if (url.isBlank()) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun shareImageToWhatsApp(
        context: Context,
        imageFile: File,
        rawPhone: String = "",
        caption: String = ""
    ) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", imageFile)
        val normalizedPhone = normalizeWhatsAppPhone(rawPhone)

        // Try targeting WhatsApp or WhatsApp Business directly with jid extra if phone provided
        val packages = listOf("com.whatsapp", "com.whatsapp.w4b")
        for (pkg in packages) {
            val installed = runCatching {
                context.packageManager.getPackageInfo(pkg, 0)
                true
            }.getOrDefault(false)
            if (installed) {
                val waIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    setPackage(pkg)
                    putExtra(Intent.EXTRA_STREAM, uri)
                    if (caption.isNotBlank()) putExtra(Intent.EXTRA_TEXT, caption)
                    if (normalizedPhone.isNotBlank()) {
                        putExtra("jid", "$normalizedPhone@s.whatsapp.net")
                    }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val started = runCatching {
                    context.startActivity(waIntent)
                    true
                }.getOrDefault(false)
                if (started) return
            }
        }

        // Fallback to system share sheet if WhatsApp isn't installed
        ShareHelper.shareFile(context, imageFile, "image/png", "إرسال صورة الفاتورة")
    }
}
