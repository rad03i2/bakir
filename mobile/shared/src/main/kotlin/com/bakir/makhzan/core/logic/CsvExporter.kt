package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.TransactionType
import java.math.BigDecimal

/** تصدير جدول المخزن والحركات إلى CSV (يُضاف BOM عند الحفظ لتفتح العربية في الإكسل). */
object CsvExporter {
    private val inventoryHeader = listOf(
        "المنتج", "الكمية المشتراة", "متوسط سعر الشراء", "سعر الشراء الكلي",
        "الكمية المباعة", "متوسط سعر البيع", "سعر البيع الكلي", "الكمية المتوفرة",
        "عدد الباليتات", "الرصيد (مبيعات - شراء)", "الربح الفعلي", "قيمة المخزون",
    )
    private val transactionHeader = listOf("التاريخ", "النوع", "المنتج", "الكمية", "السعر", "الإجمالي", "الطرف (مورد/زبون)", "ملاحظة")

    private fun num(v: BigDecimal) = Numbers.plain(v)
    private fun r2n(v: BigDecimal) = num(Numbers.r2(v))

    fun inventory(db: Database): String {
        val report = InventoryCalculator.compute(db)
        val rows = report.rows.map {
            listOf(
                it.product.name, num(it.boughtQty), r2n(it.avgBuy), r2n(it.boughtTotal), num(it.soldQty), r2n(it.avgSell),
                r2n(it.soldTotal), num(it.available), it.pallets?.let(::r2n) ?: "", r2n(it.balance), r2n(it.profit), r2n(it.stockValue),
            )
        }.toMutableList()
        val t = report.totals
        rows += listOf("المجموع", "", "", num(t.boughtTotal), "", "", num(t.soldTotal), "", "", num(t.balance), num(t.profit), num(t.stockValue))
        return toCsv(inventoryHeader, rows)
    }

    fun transactions(db: Database): String {
        val names = db.products.associate { it.id to it.name }
        val list = db.transactions.filter { !it.deleted }
            .sortedWith(compareBy({ it.date }, { it.updatedAt }))
            .map {
                listOf(
                    it.date.toString(), if (it.type == TransactionType.Buy) "شراء" else "بيع", names[it.productId] ?: "?",
                    num(it.qty), num(it.price), r2n(it.total), it.party, it.note,
                )
            }
        return toCsv(transactionHeader, list)
    }

    private fun toCsv(header: List<String>, rows: List<List<String>>): String =
        (listOf(header) + rows).joinToString("\r\n") { r -> r.joinToString(",") { cell(it) } }

    private fun cell(s: String): String =
        if (s.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
}
