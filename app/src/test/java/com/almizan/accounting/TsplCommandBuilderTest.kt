package com.almizan.accounting

import com.almizan.accounting.util.TsplCommandBuilder
import com.almizan.accounting.util.TsplLabelSpec
import org.junit.Assert.*
import org.junit.Test

class TsplCommandBuilderTest {

    @Test
    fun sanitizeCode128_preservesAsciiAndFallsBackForArabicOrBlank() {
        assertEquals("LAP-101", TsplCommandBuilder.sanitizeCode128(" LAP-101 ", 1L))
        assertEquals("PRD-00042", TsplCommandBuilder.sanitizeCode128("لابتوب", 42L))
        assertEquals("PRD-00007", TsplCommandBuilder.sanitizeCode128("", 7L))
    }

    @Test
    fun packMonochromeTsplBits_usesMsbFirstZeroBlackOneWhiteConvention() {
        // 8x2 bitmap: row 0 has pixels 0 and 7 black -> 0111_1110 = 0x7E
        // row 1 is all white -> 1111_1111 = 0xFF
        val packed = TsplCommandBuilder.packMonochromeTsplBits(8, 2) { x, y ->
            y == 0 && (x == 0 || x == 7)
        }
        assertEquals(2, packed.size)
        assertEquals(0x7E.toByte(), packed[0])
        assertEquals(0xFF.toByte(), packed[1])
    }

    @Test
    fun buildHybridLabelPacket_containsValidTspl2HeadersBitmapBarcodeAndCopies() {
        val spec = TsplLabelSpec(widthMm = 50, heightMm = 30, gapMm = 2, density = 12, copies = 5)
        val topBits = ByteArray(50 * 4) { 0xFF.toByte() } // 400 dots = 50 bytes/row * 4 rows
        val bottomBits = ByteArray(50 * 2) { 0xAA.toByte() }
        val packet = TsplCommandBuilder.buildHybridLabelPacket(
            spec = spec,
            barcodeValue = "LAP-101",
            topBitmapWidth = 400,
            topBitmapHeight = 4,
            topPackedBits = topBits,
            bottomBitmapY = 180,
            bottomBitmapWidth = 400,
            bottomBitmapHeight = 2,
            bottomPackedBits = bottomBits,
            barcodeY = 70,
            barcodeHeight = 80
        )

        val ascii = String(packet, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("SIZE 50 mm,30 mm\r\n"))
        assertTrue(ascii.contains("GAP 2 mm,0 mm\r\n"))
        assertTrue(ascii.contains("DENSITY 12\r\n"))
        assertTrue(ascii.contains("CLS\r\n"))
        assertTrue(ascii.contains("BITMAP 0,6,50,4,0,"))
        assertTrue(ascii.contains("BARCODE "))
        assertTrue(ascii.contains("\"128\",80,1,0,"))
        assertTrue(ascii.contains("\"LAP-101\"\r\n"))
        assertTrue(ascii.contains("BITMAP 0,180,50,2,0,"))
        assertTrue(ascii.endsWith("PRINT 5,1\r\n"))
    }
}
