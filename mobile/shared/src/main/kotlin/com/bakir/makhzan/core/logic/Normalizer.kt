package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Settings
import java.math.BigDecimal
import java.util.UUID

/**
 * ينظّف البيانات الداخلة (من ملف أو من السحابة): يحذف السجلات بلا معرّف،
 * يقصّ الأسماء، ويمنع القيم السالبة. لا يرمي استثناءً لبيانات ناقصة.
 */
object Normalizer {
    private fun nonNeg(v: BigDecimal): BigDecimal = if (v.signum() < 0) BigDecimal.ZERO else v

    fun normalize(raw: Database?, deviceId: String? = null): Database {
        if (raw == null) return Database.empty(deviceId)
        val settings = Settings(
            shopName = raw.settings.shopName.ifBlank { "المخزن" },
            updatedAt = raw.settings.updatedAt,
            sellFromTrailers = raw.settings.sellFromTrailers,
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
            it.copy(
                qty = nonNeg(it.qty),
                price = nonNeg(it.price),
                customerId = it.customerId?.takeIf { s -> s.isNotBlank() },
                truckId = it.truckId?.takeIf { s -> s.isNotBlank() },
                paidAmount = it.paidAmount?.let(::nonNeg),
            )
        }
        val customers = raw.customers.filter { it.id.isNotBlank() }.map {
            it.copy(
                name = it.name.trim().ifBlank { "بدون اسم" },
                openingBalance = nonNeg(it.openingBalance),
                creditLimit = nonNeg(it.creditLimit),
                paymentTermDays = it.paymentTermDays.coerceIn(0, 3650),
            )
        }
        val payments = raw.payments.filter { it.id.isNotBlank() && it.customerId.isNotBlank() }.map { it.copy(amount = nonNeg(it.amount)) }
        val trucks = raw.trucks.filter { it.id.isNotBlank() }.map {
            it.copy(freightCost = nonNeg(it.freightCost), otherCosts = nonNeg(it.otherCosts))
        }
        val messages = raw.messages.filter { it.id.isNotBlank() }
        return Database(
            version = Database.CURRENT_VERSION,
            deviceId = raw.deviceId.ifBlank { deviceId ?: UUID.randomUUID().toString() },
            settings = settings,
            products = products,
            transactions = transactions,
            customers = customers,
            payments = payments,
            trucks = trucks,
            messages = messages,
            bookings = raw.bookings,
        )
    }
}
