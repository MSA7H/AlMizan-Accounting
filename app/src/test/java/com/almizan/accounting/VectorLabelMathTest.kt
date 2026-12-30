package com.almizan.accounting

import com.almizan.accounting.data.local.entity.CompanySettingsEntity
import com.almizan.accounting.data.local.entity.LabelPrintAlgorithm
import com.almizan.accounting.util.SyncCodec
import com.almizan.accounting.util.VectorLabelMath
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class VectorLabelMathTest {

    @Test
    fun `mmToPagePt converts physical millimeters to ISO PDF points accurately`() {
        // 50mm * 72 / 25.4 = 141.73 -> 142 pt; 30mm * 72 / 25.4 = 85.04 -> 85 pt
        assertEquals(142, VectorLabelMath.mmToPagePt(50))
        assertEquals(85, VectorLabelMath.mmToPagePt(30))
        assertEquals(113, VectorLabelMath.mmToPagePt(40))
        assertEquals(71, VectorLabelMath.mmToPagePt(25))
    }

    @Test
    fun `encodeCode128VectorModules produces non-empty exact 1D bar sequence and fallback SKU`() {
        val (cleanCode, modules) = VectorLabelMath.encodeCode128VectorModules("ALM-2026-001", 99L)
        assertEquals("ALM-2026-001", cleanCode)
        assertTrue(modules.size >= 60)
        assertTrue(modules.first()) // Code 128 start symbol always begins with a 2-module black bar
        assertTrue(modules.last())  // Code 128 stop symbol always ends with a 2-module final black bar

        val (fallbackCode, fallbackModules) = VectorLabelMath.encodeCode128VectorModules("   ", 42L)
        assertEquals("PRD-00042", fallbackCode)
        assertTrue(fallbackModules.isNotEmpty())
    }

    @Test
    fun `computeCenteredVectorBars merges contiguous modules, centers symmetrically and keeps quiet zones`() {
        val pageWidthPt = VectorLabelMath.mmToPt(50) // ~141.73 pt
        val (_, modules) = VectorLabelMath.encodeCode128VectorModules("6280001234567", 1L)
        val bars = VectorLabelMath.computeCenteredVectorBars(pageWidthPt, modules, quietZoneRatio = 0.07f)

        assertTrue(bars.isNotEmpty())
        // Every bar has positive width and strictly increasing non-overlapping X coordinates
        for (i in bars.indices) {
            assertTrue(bars[i].widthPt > 0f)
            if (i > 0) {
                assertTrue("Bars must be separated by white space", bars[i].leftPt > bars[i - 1].rightPt)
            }
        }

        val leftQuiet = bars.first().leftPt
        val rightQuiet = pageWidthPt - bars.last().rightPt
        // Quiet zones on both sides must be >= 6.9% of pageWidthPt and symmetric!
        assertTrue(leftQuiet >= pageWidthPt * 0.069f)
        assertTrue(rightQuiet >= pageWidthPt * 0.069f)
        assertTrue("Vector barcode must be horizontally centered", abs(leftQuiet - rightQuiet) < 0.05f)
    }

    @Test
    fun `LabelPrintAlgorithm sync roundtrip and legacy Gson snapshot sanitization are crash-free`() {
        assertEquals(LabelPrintAlgorithm.TSPL, LabelPrintAlgorithm.normalize(null))
        assertEquals(LabelPrintAlgorithm.TSPL, LabelPrintAlgorithm.normalize(""))
        assertEquals(LabelPrintAlgorithm.VECTOR_PDF, LabelPrintAlgorithm.normalize("vector_pdf"))

        // Sync roundtrip with VECTOR_PDF + labelTextScale + invoiceHeaderSubFontScale
        val origin = CompanySettingsEntity(
            companyName = "شركة النور",
            labelWidthMm = 58,
            labelHeightMm = 40,
            labelPrintAlgorithm = LabelPrintAlgorithm.VECTOR_PDF,
            labelTextScale = 1.35f,
            invoiceHeaderSubFontScale = 1.70f
        )
        val syncPayload = SyncCodec.toSharedSettingsPayload(origin)
        val merged = SyncCodec.mergeSharedSettings(CompanySettingsEntity(), syncPayload)
        assertEquals(LabelPrintAlgorithm.VECTOR_PDF, merged.labelPrintAlgorithm)
        assertEquals(58, merged.labelWidthMm)
        assertEquals(40, merged.labelHeightMm)
        assertEquals(1.35f, merged.labelTextScale, 0.001f)
        assertEquals(1.70f, merged.invoiceHeaderSubFontScale, 0.001f)

        // Simulate legacy v1.5.x JSON backup/snapshot missing newer fields deserialized via Gson
        val legacyJson = """{"id":1,"companyName":"شركة قديمة","exchangeRate":1500.0,"labelWidthMm":50,"labelHeightMm":30}"""
        val rawFromGson = Gson().fromJson(legacyJson, CompanySettingsEntity::class.java)
        val sanitized = SyncCodec.sanitizeDeserializedSettings(rawFromGson)
        assertEquals("شركة قديمة", sanitized.companyName)
        assertEquals(LabelPrintAlgorithm.TSPL, sanitized.labelPrintAlgorithm)
        assertEquals(1.0f, sanitized.labelTextScale, 0.001f)
        assertEquals(1.35f, sanitized.invoiceHeaderSubFontScale, 0.001f)
        assertEquals("IQD", sanitized.baseCurrency)
    }

    @Test
    fun `computeCenteredVectorBars stays strictly centered even when input has asymmetric false padding`() {
        val pageWidthPt = VectorLabelMath.mmToPt(50)
        val (_, rawModules) = VectorLabelMath.encodeCode128VectorModules("ALM-900", 1L)
        val asymmetric = BooleanArray(12) { false } + rawModules + BooleanArray(2) { false }
        val bars = VectorLabelMath.computeCenteredVectorBars(pageWidthPt, asymmetric, quietZoneRatio = 0.07f)
        val leftQuiet = bars.first().leftPt
        val rightQuiet = pageWidthPt - bars.last().rightPt
        assertTrue("Trimmed vector bars must be strictly centered", abs(leftQuiet - rightQuiet) < 0.05f)
    }
}
