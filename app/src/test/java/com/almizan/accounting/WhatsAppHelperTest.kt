package com.almizan.accounting

import com.almizan.accounting.util.WhatsAppHelper
import org.junit.Assert.*
import org.junit.Test

class WhatsAppHelperTest {

    @Test
    fun normalizeWhatsAppPhone_handlesIraqiLocalAndInternationalFormats() {
        assertEquals("9647701234567", WhatsAppHelper.normalizeWhatsAppPhone("07701234567"))
        assertEquals("9647701234567", WhatsAppHelper.normalizeWhatsAppPhone("0770 123 4567"))
        assertEquals("9647701234567", WhatsAppHelper.normalizeWhatsAppPhone("+964 770-123-4567"))
        assertEquals("9647701234567", WhatsAppHelper.normalizeWhatsAppPhone("009647701234567"))
        assertEquals("9647809998877", WhatsAppHelper.normalizeWhatsAppPhone("7809998877"))
        assertEquals("", WhatsAppHelper.normalizeWhatsAppPhone("   "))
    }

    @Test
    fun buildWhatsAppUrl_generatesValidDirectLinkWithOptionalText() {
        assertEquals("https://wa.me/9647701234567", WhatsAppHelper.buildWhatsAppUrl("07701234567"))
        val withMsg = WhatsAppHelper.buildWhatsAppUrl("07701234567", "فاتورة 101")
        assertTrue(withMsg.startsWith("https://wa.me/9647701234567?text="))
        assertEquals("", WhatsAppHelper.buildWhatsAppUrl(""))
    }

    @Test
    fun whatsappBusinessIsFirstPreferredPackageAndApiUrlIsValid() {
        assertEquals(WhatsAppHelper.PACKAGE_WHATSAPP_BUSINESS, WhatsAppHelper.PREFERRED_PACKAGES.first())
        assertEquals("com.whatsapp.w4b", WhatsAppHelper.PREFERRED_PACKAGES.first())
        assertEquals("https://api.whatsapp.com/send?phone=9647701234567", WhatsAppHelper.buildWhatsAppApiUrl("07701234567"))
        val apiWithMsg = WhatsAppHelper.buildWhatsAppApiUrl("07701234567", "مرحباً")
        assertTrue(apiWithMsg.startsWith("https://api.whatsapp.com/send?phone=9647701234567&text="))
    }
}
