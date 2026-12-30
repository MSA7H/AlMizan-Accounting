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
        val packed = TsplCommandBuilder.packMonochromeTsplBits(8, 2) { x, y ->
            y == 0 && (x == 0 || x == 7)
        }
        assertEquals(2, packed.size)
        assertEquals(0x7E.toByte(), packed[0])
        assertEquals(0xFF.toByte(), packed[1])
    }

    @Test
    fun estimateCode128Modules_compressesNumericPairsForExactCentering() {
        // 8 digits -> Start C (11) + 4 pairs (44) + Checksum (11) + Stop (13) = 79
        assertEquals(79, TsplCommandBuilder.estimateCode128Modules("12345678"))
        // 13 digits -> Start C (11) + 6 pairs (66) + Switch B (11) + 1 digit (11) + Checksum (11) + Stop (13) = 123
        assertEquals(123, TsplCommandBuilder.estimateCode128Modules("6280001234567"))
        // Alphanumeric short code -> Start B (11) + 7 chars (77) + Checksum (11) + Stop (13) = 112
        assertEquals(112, TsplCommandBuilder.estimateCode128Modules("LAP-101"))
    }

    @Test
    fun computeCenteredBarcodeMetrics_centersWithinCustomLabelWidths() {
        // Custom 42mm label -> 336 dots
        val m42 = TsplCommandBuilder.computeCenteredBarcodeMetrics(42 * 8, "6280001234567")
        val rightMargin42 = (42 * 8) - (m42.barcodeX + m42.barWidthDots)
        assertTrue("Barcode must fit inside 42mm label", m42.barcodeX >= 8 && rightMargin42 >= 8)
        assertTrue("Horizontal margins must be symmetric (±1 dot)", kotlin.math.abs(m42.barcodeX - rightMargin42) <= 1)

        // Custom 60mm label -> 480 dots
        val m60 = TsplCommandBuilder.computeCenteredBarcodeMetrics(60 * 8, "ALM-1001")
        val rightMargin60 = (60 * 8) - (m60.barcodeX + m60.barWidthDots)
        assertEquals(3, m60.narrowDots)
        assertTrue("Horizontal margins must be symmetric (±1 dot)", kotlin.math.abs(m60.barcodeX - rightMargin60) <= 1)
    }

    @Test
    fun computeCenteredVerticalLayout_centersEntireStackWithinCustomHeight() {
        // Custom 28mm height -> 224 dots
        val layout = TsplCommandBuilder.computeCenteredVerticalLayout(
            heightDots = 28 * 8,
            hasCompanyLine = true,
            hasPriceLine = true
        )
        val bottomEdge = layout.bottomY + layout.bottomHeight
        val bottomMargin = (28 * 8) - bottomEdge
        assertTrue("Top and bottom margins should be nearly equal", kotlin.math.abs(layout.topY - bottomMargin) <= 2)
        assertTrue("Barcode must sit below top strip", layout.barcodeY >= layout.topY + layout.topHeight)
        assertTrue("Bottom strip must sit below barcode", layout.bottomY >= layout.barcodeY + layout.barcodeHeight)
    }

    @Test
    fun buildHybridLabelPacket_containsManualMmDimensionsAndCenteredTspl2Commands() {
        val spec = TsplLabelSpec(widthMm = 42, heightMm = 28, gapMm = 3, density = 12, copies = 5)
        val wDots = spec.widthDots // 336 dots = 42 bytes/row
        val topBits = ByteArray(42 * 4) { 0xFF.toByte() }
        val bottomBits = ByteArray(42 * 2) { 0xAA.toByte() }
        val packet = TsplCommandBuilder.buildHybridLabelPacket(
            spec = spec,
            barcodeValue = "LAP-101",
            topBitmapWidth = wDots,
            topBitmapHeight = 4,
            topPackedBits = topBits,
            bottomBitmapY = 170,
            bottomBitmapWidth = wDots,
            bottomBitmapHeight = 2,
            bottomPackedBits = bottomBits,
            barcodeY = 66,
            barcodeHeight = 80,
            topBitmapY = 10,
            humanReadableMode = 0
        )

        val ascii = String(packet, Charsets.ISO_8859_1)
        assertTrue(ascii.contains("SIZE 42 mm,28 mm\r\n"))
        assertTrue(ascii.contains("GAP 3 mm,0 mm\r\n"))
        assertTrue(ascii.contains("SHIFT 0\r\n"))
        assertTrue(ascii.contains("OFFSET 0 mm\r\n"))
        assertTrue(ascii.contains("DENSITY 12\r\n"))
        assertTrue(ascii.contains("CLS\r\n"))
        assertTrue(ascii.contains("BITMAP 0,10,42,4,0,"))
        assertTrue(ascii.contains("BARCODE "))
        assertTrue(ascii.contains("\"128\",80,0,0,"))
        assertTrue(ascii.contains("\"LAP-101\"\r\n"))
        assertTrue(ascii.contains("BITMAP 0,170,42,2,0,"))
        assertTrue(ascii.endsWith("PRINT 5,1\r\n"))
    }

    @Test
    fun tsplLabelSpec_defaultsLockCompanyAndPriceOffAndClampTextScale() {
        val def = TsplLabelSpec()
        assertFalse("Show company name must be locked OFF by default", def.showCompanyName)
        assertFalse("Show price must be locked OFF by default", def.showPrice)
        assertEquals(1.0f, def.safeTextScale, 0.001f)

        assertEquals(0.65f, TsplLabelSpec(textScale = 0.1f).safeTextScale, 0.001f)
        assertEquals(1.60f, TsplLabelSpec(textScale = 3.5f).safeTextScale, 0.001f)
        assertEquals(1.25f, TsplLabelSpec(textScale = 1.25f).safeTextScale, 0.001f)
    }

    @Test
    fun buildCenteredFullBitmapLabelPacket_resetsShiftOffsetAndCentersFullBitmap() {
        val spec = TsplLabelSpec(widthMm = 50, heightMm = 30, gapMm = 2, density = 11, copies = 3, textScale = 1.25f)
        val packed = ByteArray((spec.widthDots / 8) * spec.heightDots) { 0xFF.toByte() }
        val packet = TsplCommandBuilder.buildCenteredFullBitmapLabelPacket(spec, spec.widthDots, spec.heightDots, packed)
        val ascii = String(packet, Charsets.ISO_8859_1)

        assertTrue(ascii.contains("SIZE 50 mm,30 mm\r\n"))
        assertTrue(ascii.contains("GAP 2 mm,0 mm\r\n"))
        assertTrue(ascii.contains("SHIFT 0\r\n"))
        assertTrue(ascii.contains("OFFSET 0 mm\r\n"))
        assertTrue(ascii.contains("DIRECTION 1,0\r\n"))
        assertTrue(ascii.contains("REFERENCE 0,0\r\n"))
        assertTrue(ascii.contains("CLS\r\n"))
        assertTrue(ascii.contains("BITMAP 0,0,50,240,0,"))
        assertTrue(ascii.endsWith("PRINT 3,1\r\n"))
    }

    @Test
    fun trimModuleQuietZone_andExactBitmapMetrics_guaranteeSymmetricMargins() {
        val padded = booleanArrayOf(false, false, false, true, false, true, true, false)
        val trimmed = TsplCommandBuilder.trimModuleQuietZone(padded)
        assertEquals(4, trimmed.size)
        assertTrue(trimmed.first())
        assertTrue(trimmed.last())

        for (wMm in listOf(40, 50, 58, 60, 80)) {
            val wDots = wMm * 8
            val m = TsplCommandBuilder.computeExactCenteredBitmapBarMetrics(wDots, 112)
            val rightMargin = wDots - (m.barcodeX + m.barWidthDots)
            assertTrue("Left/right margins must match within 1 dot for ${wMm}mm", kotlin.math.abs(m.barcodeX - rightMargin) <= 1)
        }
    }
}
