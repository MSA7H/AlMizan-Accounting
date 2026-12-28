package com.almizan.accounting

import com.almizan.accounting.util.PrintBridgeClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrintBridgeClientTest {

    @Test
    fun `virtual sinks and thermal label printers are accurately classified`() {
        assertTrue(PrintBridgeClient.isVirtualA4Sink("Fax"))
        assertTrue(PrintBridgeClient.isVirtualA4Sink("Microsoft XPS Document Writer"))
        assertTrue(PrintBridgeClient.isVirtualA4Sink("Send To OneNote 2010"))
        assertFalse(PrintBridgeClient.isVirtualA4Sink("HP LaserJet Professional P1102"))

        assertTrue(PrintBridgeClient.isThermalLabelPrinter("Xprinter XP-365B"))
        assertTrue(PrintBridgeClient.isThermalLabelPrinter("TSC TTP-244 Pro"))
        assertFalse(PrintBridgeClient.isThermalLabelPrinter("Canon LBP2900"))
    }

    @Test
    fun `selectBestA4Printer skips Fax, XPS and thermal printers in favor of physical A4 laser printer`() {
        val installed = listOf(
            "Fax",
            "Microsoft XPS Document Writer",
            "Xprinter XP-365B",
            "HP LaserJet Professional P1102 (Copy 1)"
        )

        // Blank or Fax/XPS defaults automatically pick real physical A4 printer
        assertEquals(
            "HP LaserJet Professional P1102 (Copy 1)",
            PrintBridgeClient.selectBestA4Printer("", "Fax", installed)
        )
        assertEquals(
            "HP LaserJet Professional P1102 (Copy 1)",
            PrintBridgeClient.selectBestA4Printer("Microsoft XPS Document Writer", "Fax", installed)
        )
        assertEquals(
            "HP LaserJet Professional P1102 (Copy 1)",
            PrintBridgeClient.selectBestA4Printer("Xprinter XP-365B", "", installed)
        )

        // Fuzzy match when Windows 7 USB port changed and appended "(Copy 1)" or "(نسخة 2)"
        assertEquals(
            "HP LaserJet Professional P1102 (Copy 1)",
            PrintBridgeClient.selectBestA4Printer("HP LaserJet Professional P1102", "", installed)
        )

        val arabicCopyInstalled = listOf("Fax", "Canon LBP2900 (نسخة 2)")
        assertEquals(
            "Canon LBP2900 (نسخة 2)",
            PrintBridgeClient.selectBestA4Printer("Canon LBP2900", "Fax", arabicCopyInstalled)
        )
    }

    @Test
    fun `selectBestTsplPrinter finds thermal printer cleanly`() {
        val installed = listOf(
            "Fax",
            "HP LaserJet P1102",
            "Xprinter XP-365B (Copy 1)"
        )
        assertEquals(
            "Xprinter XP-365B (Copy 1)",
            PrintBridgeClient.selectBestTsplPrinter("", "", installed)
        )
        assertEquals(
            "Xprinter XP-365B (Copy 1)",
            PrintBridgeClient.selectBestTsplPrinter("Xprinter XP-365B", "", installed)
        )
    }

    @Test
    fun `normalizeHost strips scheme, port and trailing path`() {
        assertEquals("192.168.1.50", PrintBridgeClient.normalizeHost(" http://192.168.1.50:9191/api/status "))
        assertEquals("10.0.0.8", PrintBridgeClient.normalizeHost("10.0.0.8"))
    }
}
