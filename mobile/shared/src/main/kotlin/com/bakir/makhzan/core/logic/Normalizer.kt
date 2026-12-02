package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Settings
import java.math.BigDecimal
import java.util.UUID

/**
 * ينظّف البيانات الداخلة (من ملف أو نسخة احتياطية): يحذف السجلات بلا معرّف،
 * يقصّ الأسماء، ويمنع القيم السالبة. لا يرمي استثناءً لبيانات ناقصة.
 */
object Normalizer {
    private fun nonNeg(v: BigDecimal): BigDecimal = if (v.signum() < 0) BigDecimal.ZERO else v

    fun normalize(raw: Database?, deviceId: String? = null): Database {
        if (raw == null) return Database.empty(deviceId)
        val settings = Settings(
            shopName = raw.settings.shopName.ifBlank { "المخزن" },
            currency = raw.settings.currency.ifBlank { "IQD" },
            updatedAt = raw.settings.updatedAt,
        )
        val products = raw.products.filter { it.id.isNotBlank() }.map {
            it.copy(
                name = it.name.trim().ifBlank { "بدون اسم" },
                unit = it.unit.ifBlank { "قطعة" },
                perPallet = nonNeg(it.perPallet),
                buyPrice = nonNeg(it.buyPrice),
                sellPrice = nonNeg(it.sellPrice),
                minStock = nonNeg(it.minStock),
                color = it.color.ifBlank { "#0f766e" },
            )
        }
        val transactions = raw.transactions.filter { it.id.isNotBlank() && it.productId.isNotBlank() }.map {
            it.copy(qty = nonNeg(it.qty), price = nonNeg(it.price))
        }
        return Database(
            version = Database.CURRENT_VERSION,
            deviceId = raw.deviceId.ifBlank { deviceId ?: UUID.randomUUID().toString() },
            settings = settings,
            products = products,
            transactions = transactions,
        )
    }
}
