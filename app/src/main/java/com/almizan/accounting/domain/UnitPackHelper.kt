package com.almizan.accounting.domain

import com.almizan.accounting.data.local.entity.ProductEntity
import kotlin.math.abs
import kotlin.math.floor

data class PackBreakdown(
    val largeCount: Int = 0,
    val midCount: Int = 0,
    val baseCount: Double = 0.0,
    val totalBase: Double = 0.0
)

data class PackagingPreset(
    val labelAr: String,
    val baseUnit: String,
    val midUnitName: String,
    val midUnitFactor: Double,
    val largeUnitName: String,
    val largeContainsMid: Double,
    val largeUnitFactor: Double
)

/**
 * Pure Kotlin Multi-Level Packaging / Unit Hierarchy Helper (Base -> Mid -> Large).
 * Example: قطعة = 1, درزن = 12 قطعة, كارتون = 25 درزن (= 300 قطعة).
 *
 * Inventory & COGS are always stored cleanly in Base Units (e.g., قطعة) while sales,
 * purchases, stock badges, and printed A4 invoices can enter and display mixed quantities
 * like "1 درزن و 4 قطعة" (= 16 قطعة) with zero rounding drift.
 */
object UnitPackHelper {

    val presets: List<PackagingPreset> = listOf(
        PackagingPreset("قطعة فقط", "قطعة", "", 0.0, "", 0.0, 0.0),
        PackagingPreset("قطعة + درزن (12)", "قطعة", "درزن", 12.0, "", 0.0, 0.0),
        PackagingPreset("قطعة + درزن (12) + كارتون (25 درزن)", "قطعة", "درزن", 12.0, "كارتون", 25.0, 300.0),
        PackagingPreset("قطعة + درزن (12) + كارتون (12 درزن)", "قطعة", "درزن", 12.0, "كارتون", 12.0, 144.0),
        PackagingPreset("قطعة + باكيت (10) + كارتون (20 باكيت)", "قطعة", "باكيت", 10.0, "كارتون", 20.0, 200.0),
        PackagingPreset("قطعة + علبة (6) + كارتون (12 علبة)", "قطعة", "علبة", 6.0, "كارتون", 12.0, 72.0)
    )

    fun hasMidUnit(product: ProductEntity): Boolean =
        product.midUnitName.isNotBlank() && product.midUnitFactor > 1.0

    fun hasLargeUnit(product: ProductEntity): Boolean =
        product.largeUnitName.isNotBlank() && product.largeUnitFactor > 1.0

    fun hasPackaging(product: ProductEntity): Boolean =
        hasMidUnit(product) || hasLargeUnit(product)

    fun computeLargeFactor(
        ratioInput: Double,
        relativeToMid: Boolean,
        midFactor: Double
    ): Double {
        if (ratioInput <= 0.0) return 0.0
        return if (relativeToMid && midFactor > 1.0) {
            AccountingCalculator.round2(ratioInput * midFactor)
        } else {
            AccountingCalculator.round2(ratioInput)
        }
    }

    fun toBaseQuantity(
        largeCount: Double,
        midCount: Double,
        baseCount: Double,
        product: ProductEntity
    ): Double {
        val lBase = if (hasLargeUnit(product)) largeCount.coerceAtLeast(0.0) * product.largeUnitFactor else 0.0
        val mBase = if (hasMidUnit(product)) midCount.coerceAtLeast(0.0) * product.midUnitFactor else 0.0
        val bBase = baseCount.coerceAtLeast(0.0)
        return AccountingCalculator.round2(lBase + mBase + bBase)
    }

    fun breakdown(totalBaseQty: Double, product: ProductEntity): PackBreakdown {
        val sign = if (totalBaseQty < 0) -1 else 1
        var rem = abs(totalBaseQty)
        val eps = 1e-6

        var largeCnt = 0
        if (hasLargeUnit(product) && product.largeUnitFactor > 1.0) {
            largeCnt = floor((rem + eps) / product.largeUnitFactor).toInt()
            rem = (rem - largeCnt * product.largeUnitFactor).coerceAtLeast(0.0)
            if (rem < eps) rem = 0.0
        }

        var midCnt = 0
        if (hasMidUnit(product) && product.midUnitFactor > 1.0) {
            midCnt = floor((rem + eps) / product.midUnitFactor).toInt()
            rem = (rem - midCnt * product.midUnitFactor).coerceAtLeast(0.0)
            if (rem < eps) rem = 0.0
        }

        val baseCnt = AccountingCalculator.round2(rem)
        return PackBreakdown(
            largeCount = largeCnt * sign,
            midCount = midCnt * sign,
            baseCount = baseCnt * sign,
            totalBase = AccountingCalculator.round2(totalBaseQty)
        )
    }

    private fun fmtQtyNumber(v: Double): String {
        val rounded = AccountingCalculator.round2(v)
        return if (abs(rounded - rounded.toLong().toDouble()) < 1e-6) {
            rounded.toLong().toString()
        } else {
            rounded.toString()
        }
    }

    /**
     * Formats any base quantity into a natural Arabic mixed-unit expression:
     * e.g., "1 درزن و 4 قطعة", "2 كارتون و 3 درزن و 5 قطعة", or "16 قطعة".
     */
    fun formatMixedQuantityAr(
        totalBaseQty: Double,
        product: ProductEntity,
        includeBaseTotalIfPacked: Boolean = false
    ): String {
        val baseUnit = product.unit.ifBlank { "قطعة" }
        if (!hasPackaging(product)) {
            return "${fmtQtyNumber(totalBaseQty)} $baseUnit"
        }
        val b = breakdown(totalBaseQty, product)
        val parts = mutableListOf<String>()
        if (b.largeCount != 0 && hasLargeUnit(product)) {
            parts.add("${b.largeCount} ${product.largeUnitName}")
        }
        if (b.midCount != 0 && hasMidUnit(product)) {
            parts.add("${b.midCount} ${product.midUnitName}")
        }
        if (abs(b.baseCount) > 1e-6 || parts.isEmpty()) {
            parts.add("${fmtQtyNumber(b.baseCount)} $baseUnit")
        }
        val text = parts.joinToString(" و ")
        val isPacked = b.largeCount != 0 || b.midCount != 0
        return if (includeBaseTotalIfPacked && isPacked) {
            "$text (${fmtQtyNumber(totalBaseQty)} $baseUnit)"
        } else {
            text
        }
    }

    /**
     * Builds a concise ratio definition string for product cards & editors:
     * e.g., "1 درزن = 12 قطعة • 1 كارتون = 25 درزن (300 قطعة)"
     */
    fun formatPackagingSummary(product: ProductEntity): String {
        val baseUnit = product.unit.ifBlank { "قطعة" }
        val parts = mutableListOf<String>()
        if (hasMidUnit(product)) {
            parts.add("1 ${product.midUnitName} = ${fmtQtyNumber(product.midUnitFactor)} $baseUnit")
        }
        if (hasLargeUnit(product)) {
            if (hasMidUnit(product) && product.largeUnitContainsMid > 0.0) {
                parts.add("1 ${product.largeUnitName} = ${fmtQtyNumber(product.largeUnitContainsMid)} ${product.midUnitName} (${fmtQtyNumber(product.largeUnitFactor)} $baseUnit)")
            } else {
                parts.add("1 ${product.largeUnitName} = ${fmtQtyNumber(product.largeUnitFactor)} $baseUnit")
            }
        }
        return parts.joinToString(" • ")
    }
}
