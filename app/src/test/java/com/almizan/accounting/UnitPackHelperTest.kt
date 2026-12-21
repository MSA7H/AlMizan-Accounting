package com.almizan.accounting

import com.almizan.accounting.data.local.entity.ProductEntity
import com.almizan.accounting.domain.UnitPackHelper
import org.junit.Assert.*
import org.junit.Test

class UnitPackHelperTest {

    private val wholesaleProduct = ProductEntity(
        id = 1L,
        name = "عطر فاخر",
        unit = "قطعة",
        midUnitName = "درزن",
        midUnitFactor = 12.0,
        largeUnitName = "كارتون",
        largeUnitContainsMid = 25.0,
        largeUnitFactor = 300.0
    )

    @Test
    fun computeLargeFactor_handlesRelativeToMidAndDirectToBase() {
        assertEquals(300.0, UnitPackHelper.computeLargeFactor(25.0, relativeToMid = true, midFactor = 12.0), 0.001)
        assertEquals(24.0, UnitPackHelper.computeLargeFactor(24.0, relativeToMid = false, midFactor = 12.0), 0.001)
    }

    @Test
    fun toBaseQuantity_calculatesMixedDozenAndPiecesAccurately() {
        // 1 درزن و 4 قطعة = 16 قطعة
        assertEquals(16.0, UnitPackHelper.toBaseQuantity(0.0, 1.0, 4.0, wholesaleProduct), 0.001)
        // 2 كارتون و 3 درزن و 5 قطعة = 600 + 36 + 5 = 641 قطعة
        assertEquals(641.0, UnitPackHelper.toBaseQuantity(2.0, 3.0, 5.0, wholesaleProduct), 0.001)
    }

    @Test
    fun breakdownAndFormatMixedQuantityAr_formatsNaturalArabicBreakdown() {
        val b16 = UnitPackHelper.breakdown(16.0, wholesaleProduct)
        assertEquals(0, b16.largeCount)
        assertEquals(1, b16.midCount)
        assertEquals(4.0, b16.baseCount, 0.001)
        assertEquals("1 درزن و 4 قطعة", UnitPackHelper.formatMixedQuantityAr(16.0, wholesaleProduct))
        assertEquals("1 درزن و 4 قطعة (16 قطعة)", UnitPackHelper.formatMixedQuantityAr(16.0, wholesaleProduct, includeBaseTotalIfPacked = true))

        assertEquals("1 درزن", UnitPackHelper.formatMixedQuantityAr(12.0, wholesaleProduct))
        assertEquals("2 كارتون و 3 درزن و 5 قطعة", UnitPackHelper.formatMixedQuantityAr(641.0, wholesaleProduct))
        assertEquals("4 قطعة", UnitPackHelper.formatMixedQuantityAr(4.0, wholesaleProduct))
    }

    @Test
    fun formatPackagingSummary_buildsClearRatioDescription() {
        assertEquals(
            "1 درزن = 12 قطعة • 1 كارتون = 25 درزن (300 قطعة)",
            UnitPackHelper.formatPackagingSummary(wholesaleProduct)
        )
        val plain = ProductEntity(id = 2L, name = "قلم", unit = "قطعة")
        assertEquals("", UnitPackHelper.formatPackagingSummary(plain))
        assertEquals("7 قطعة", UnitPackHelper.formatMixedQuantityAr(7.0, plain))
    }
}
