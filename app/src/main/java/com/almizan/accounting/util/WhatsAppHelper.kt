package com.almizan.accounting.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.net.URLEncoder

/**
 * WhatsApp Business-first direct chat link builder and invoice/statement image sharing utility.
 * Targets WhatsApp Business (`com.whatsapp.w4b`) by default, falling back to regular WhatsApp (`com.whatsapp`)
 * or system browser only if WhatsApp Business is not installed.
 * Automatically normalizes Iraqi local numbers (07xxxxxxxxx -> 9647xxxxxxxxx) and international numbers.
 */
object WhatsAppHelper {

    const val PACKAGE_WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val PACKAGE_WHATSAPP_PERSONAL = "com.whatsapp"

    val PREFERRED_PACKAGES: List<String> = listOf(
        PACKAGE_WHATSAPP_BUSINESS,
        PACKAGE_WHATSAPP_PERSONAL
    )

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

    fun buildWhatsAppApiUrl(rawPhone: String, prefillText: String = ""): String {
        val normalized = normalizeWhatsAppPhone(rawPhone)
        if (normalized.isBlank()) return ""
        return if (prefillText.isBlank()) {
            "https://api.whatsapp.com/send?phone=$normalized"
        } else {
            val encoded = URLEncoder.encode(prefillText, "UTF-8")
            "https://api.whatsapp.com/send?phone=$normalized&text=$encoded"
        }
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return runCatching {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        }.getOrDefault(false)
    }

    fun openWhatsAppChat(context: Context, rawPhone: String, prefillText: String = ""): Boolean {
        val apiUrl = buildWhatsAppApiUrl(rawPhone, prefillText)
        val waMeUrl = buildWhatsAppUrl(rawPhone, prefillText)
        if (apiUrl.isBlank() || waMeUrl.isBlank()) return false

        // 1. Force WhatsApp Business (com.whatsapp.w4b) first, then regular WhatsApp only if Business isn't installed
        for (pkg in PREFERRED_PACKAGES) {
            if (!isPackageInstalled(context, pkg)) continue
            for (targetUrl in listOf(apiUrl, waMeUrl)) {
                val started = runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                        setPackage(pkg)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
                if (started) return true
            }
        }

        // 2. Fallback to browser link if neither WhatsApp app is installed
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(waMeUrl)).apply {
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

        // Prioritize WhatsApp Business (com.whatsapp.w4b) directly with jid extra & explicit URI permission
        for (pkg in PREFERRED_PACKAGES) {
            if (!isPackageInstalled(context, pkg)) continue
            runCatching {
                context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val waIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                setPackage(pkg)
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("AlMizanInvoice", uri)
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

        // Fallback to system share sheet if neither WhatsApp Business nor WhatsApp is installed
        ShareHelper.shareFile(context, imageFile, "image/png", "إرسال صورة الفاتورة")
    }
}
