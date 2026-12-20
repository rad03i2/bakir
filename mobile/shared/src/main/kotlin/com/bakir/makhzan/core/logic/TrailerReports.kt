package com.bakir.makhzan.core.logic

import com.bakir.makhzan.core.model.Database
import com.bakir.makhzan.core.model.Product
import com.bakir.makhzan.core.model.TransactionType
import com.bakir.makhzan.core.model.Truck
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** شريحة سعر بيع داخل سطر المنتج (مثل «194 × 875» في إكسل العميل). */
data class TrailerTier(val price: BigDecimal, val qty: BigDecimal, val total: BigDecimal)

/**
 * سطر منتج داخل تقرير التريلة.
 * [balance] = المبيعات − الشراء (يقابل عمود «الربح» في الإكسل: سالب حتى تُسترجع التكلفة)،
 * [profit] = الربح الفعلي للمباع فقط (المبيعات − تكلفة ما بيع).
 */
data class TrailerLine(
    val productId: String,
    val purchasedQty: BigDecimal,
    val purchaseTotal: BigDecimal,
    val soldQty: BigDecimal,
    val salesTotal: BigDecimal,
    val soldCost: BigDecimal,
    val availableQty: BigDecimal,
    val pallets: BigDecimal?,
    val balance: BigDecimal,
    val profit: BigDecimal,
    val tiers: List<TrailerTier>,
)

/**
 * إجماليات التريلة. [rent] الإيجار و[expenses] المصروفات و[cost] = الشراء + الإيجار + المصروفات،
 * [balance] = المبيعات − التكلفة الكلية (الرصيد النقدي)، [profit] = الربح الفعلي
 * (المبيعات − تكلفة المباع − حصّة الإيجار والمصروفات بنسبة المباع)، [availableCost] قيمة المتبقي بسعر الشراء.
 */
data class TrailerTotals(
    val purchases: BigDecimal,
    val sales: BigDecimal,
    val soldCost: BigDecimal,
    val rent: BigDecimal,
    val expenses: BigDecimal,
    val cost: BigDecimal,
    val balance: BigDecimal,
    val profit: BigDecimal,
    val availableCost: BigDecimal,
)

/**
 * تقرير تريلة واحدة: تواريخها وأسطر منتجاتها وإجمالياتها.
 * [entryDate] الدخول و[purchaseDate] الشراء (قد يسبق الدخول) و[closedOn] الإغلاق اليدوي،
 * [quantityEndedOn] آخر بيع استنفد كل بضاعتها (null = متبقٍ منها شيء) و[endDate] = الإغلاق اليدوي وإلا انتهاء الكمية،
 * [days] من الدخول إلى الانتهاء (أو إلى اليوم إن كانت جارية).
 */
data class TrailerReport(
    val truckId: String,
    val entryDate: LocalDate,
    val purchaseDate: LocalDate,
    val closedOn: LocalDate?,
    val quantityEndedOn: LocalDate?,
    val firstSaleOn: LocalDate?,
    val endDate: LocalDate?,
    val isClosed: Boolean,
    val days: Int,
    val lines: List<TrailerLine>,
    val totals: TrailerTotals,
)

/**
 * تقرير التريلات: كل تريلة (شاحنة نقل) بحسابها المستقل كما في كتل إكسل العميل («تاريخ التريلة من … لغاية …»).
 *  - دفعات الشراء لكل منتج مرتّبة من الأقدم: تاريخ دخول التريلة (أو تاريخ الحركة إن لم تكن من تريلة) ثم وقت دخولها ثم تاريخ الحركة ثم المعرّف.
 *  - المبيعات لكل منتج مرتّبة بالتاريخ ثم المعرّف وتستهلك الدفعات الأقدم أولاً (FIFO)؛ وما زاد على المتوفر يُهمَل.
 *  - تاريخ انتهاء الكمية = تاريخ آخر بيع استنفد كل دفعات التريلة؛ والإغلاق اليدوي ([com.bakir.makhzan.core.model.TruckExtra.closedOn]) يغلبه.
 * مطابق لـ `trailerReports` في المنطق المرجعي (legacy/web/js/core.js) ولنسخة C#.
 */
object TrailerReports {
    private class Alloc(val date: LocalDate, val qty: BigDecimal, val price: BigDecimal)

    private class Lot(
        val truckId: String?,
        val k1: LocalDate,
        val k2: String,
        val k3: LocalDate,
        val id: String,
        val qty: BigDecimal,
        val price: BigDecimal,
    ) {
        var sold: BigDecimal = BigDecimal.ZERO
        val allocs = ArrayList<Alloc>()
        val left: BigDecimal get() = qty.subtract(sold)
    }

    private class Sale(val id: String, val date: LocalDate, val qty: BigDecimal, val price: BigDecimal, val truckId: String?)

    private class Slot {
        val lots = ArrayList<Lot>()
        val sales = ArrayList<Sale>()
    }

    /** تقارير كل التريلات غير المحذوفة بترتيبها في قاعدة البيانات. */
    fun compute(db: Database, asOf: LocalDate, saleCosts: MutableMap<String, Pair<BigDecimal, BigDecimal>>? = null): List<TrailerReport> {
        val trucks = HashMap<String, Truck>()
        for (t in db.trucks) if (!t.deleted) trucks[t.id] = t
        val products = HashMap<String, Product>()
        val pIndex = HashMap<String, Int>()
        db.products.forEachIndexed { i, p ->
            products[p.id] = p
            pIndex[p.id] = i
        }

        val by = LinkedHashMap<String, Slot>()
        for (t in db.transactions) {
            if (t.deleted || t.qty.signum() <= 0) continue
            val slot = by.getOrPut(t.productId) { Slot() }
            if (t.type == TransactionType.Buy) {
                val tr = t.truckId?.let { trucks[it] }
                slot.lots.add(Lot(tr?.id, tr?.arrivedOn ?: t.date, if (tr == null) "" else tr.arrivedTime ?: "", t.date, t.id, t.qty, t.price))
            } else {
                slot.sales.add(Sale(t.id, t.date, t.qty, t.price, t.truckId))
            }
        }

        val lotsByTruck = HashMap<String, MutableList<Pair<String, Lot>>>()
        for ((pid, slot) in by) {
            slot.lots.sortWith(compareBy<Lot>({ it.k1 }, { it.k2 }, { it.k3 }, { it.id }))
            slot.sales.sortWith(compareBy<Sale>({ it.date }, { it.id }))

            // حجوزات التريلات الصريحة أولاً ثمّ FIFO للحركات القديمة أو البيع من المنتجات.
            val ordered = slot.sales.filter { it.truckId != null } + slot.sales.filter { it.truckId == null }
            for (sale in ordered) {
                var rem = sale.qty
                for (lot in slot.lots) {
                    if (rem.signum() <= 0) break
                    if (sale.truckId != null && lot.truckId != sale.truckId) continue
                    val avail = lot.left
                    if (avail.signum() <= 0) continue
                    val take = rem.min(avail)
                    lot.allocs.add(Alloc(sale.date, take, sale.price))
                    if (saleCosts != null) {
                        val prior = saleCosts[sale.id] ?: (BigDecimal.ZERO to BigDecimal.ZERO)
                        saleCosts[sale.id] = (prior.first + take) to (prior.second + take * lot.price)
                    }
                    lot.sold = lot.sold.add(take)
                    rem = rem.subtract(take)
                }
            }

            for (lot in slot.lots) {
                val tid = lot.truckId ?: continue
                lotsByTruck.getOrPut(tid) { ArrayList() }.add(pid to lot)
            }
        }

        return db.trucks.filter { !it.deleted }.map { build(it, lotsByTruck[it.id].orEmpty(), products, pIndex, asOf) }
    }

    /** تقرير تريلة واحدة (يحسب الكل لأن توزيع المبيعات مشترك بين التريلات). null إن لم توجد أو حُذفت. */
    fun forTruck(db: Database, truckId: String, asOf: LocalDate): TrailerReport? = compute(db, asOf).firstOrNull { it.truckId == truckId }

    private fun build(
        tr: Truck,
        mine: List<Pair<String, Lot>>,
        products: Map<String, Product>,
        pIndex: Map<String, Int>,
        asOf: LocalDate,
    ): TrailerReport {
        val perProduct = LinkedHashMap<String, MutableList<Lot>>()
        for ((pid, lot) in mine) perProduct.getOrPut(pid) { ArrayList() }.add(lot)
        val pids = perProduct.keys.sortedWith(compareBy<String>({ pIndex[it] ?: Int.MAX_VALUE }, { it }))

        val lines = pids.map { pid ->
            var pq = BigDecimal.ZERO
            var pt = BigDecimal.ZERO
            var sq = BigDecimal.ZERO
            var st = BigDecimal.ZERO
            var sc = BigDecimal.ZERO
            val tiers = ArrayList<TrailerTier>()
            for (lot in perProduct.getValue(pid)) {
                pq = pq.add(lot.qty)
                pt = pt.add(lot.qty.multiply(lot.price))
                sq = sq.add(lot.sold)
                sc = sc.add(lot.sold.multiply(lot.price))
                for (a in lot.allocs) {
                    val amount = a.qty.multiply(a.price)
                    st = st.add(amount)
                    val k = tiers.indexOfFirst { it.price.compareTo(a.price) == 0 }
                    if (k < 0) tiers.add(TrailerTier(a.price, a.qty, amount))
                    else tiers[k] = TrailerTier(tiers[k].price, tiers[k].qty.add(a.qty), tiers[k].total.add(amount))
                }
            }
            val perPallet = products[pid]?.perPallet ?: BigDecimal.ZERO
            val avail = Numbers.r2(pq.subtract(sq))
            TrailerLine(
                productId = pid,
                purchasedQty = Numbers.r2(pq),
                purchaseTotal = Numbers.r2(pt),
                soldQty = Numbers.r2(sq),
                salesTotal = Numbers.r2(st),
                soldCost = Numbers.r2(sc),
                availableQty = avail,
                pallets = if (perPallet.signum() > 0) Numbers.r2(avail.divide(perPallet, MathContext.DECIMAL128)) else null,
                balance = Numbers.r2(Numbers.r2(st).subtract(Numbers.r2(pt))),
                profit = Numbers.r2(Numbers.r2(st).subtract(Numbers.r2(sc))),
                tiers = tiers.map { TrailerTier(it.price, Numbers.r2(it.qty), Numbers.r2(it.total)) },
            )
        }

        val purchases = Numbers.r2(lines.fold(BigDecimal.ZERO) { a, l -> a.add(l.purchaseTotal) })
        val sales = Numbers.r2(lines.fold(BigDecimal.ZERO) { a, l -> a.add(l.salesTotal) })
        val soldCost = Numbers.r2(lines.fold(BigDecimal.ZERO) { a, l -> a.add(l.soldCost) })
        val rent = Numbers.r2(tr.freightCost)
        val expenses = Numbers.r2(tr.otherCosts)
        val cost = Numbers.r2(purchases.add(rent).add(expenses))
        val share = if (purchases.signum() > 0) Numbers.r2(rent.add(expenses).multiply(soldCost).divide(purchases, MathContext.DECIMAL128)) else BigDecimal.ZERO

        val allSold = mine.isNotEmpty() && mine.all { it.second.left.signum() <= 0 }
        var ended: LocalDate? = null
        var first: LocalDate? = null
        for ((_, lot) in mine) {
            for (a in lot.allocs) {
                if (first == null || a.date.isBefore(first)) first = a.date
                if (allSold && (ended == null || a.date.isAfter(ended))) ended = a.date
            }
        }

        val closedOn = tr.extra.closedOn
        val end = closedOn ?: ended
        val days = maxOf(0L, ChronoUnit.DAYS.between(tr.arrivedOn, end ?: asOf)).toInt()
        return TrailerReport(
            truckId = tr.id,
            entryDate = tr.arrivedOn,
            purchaseDate = tr.purchaseDate,
            closedOn = closedOn,
            quantityEndedOn = ended,
            firstSaleOn = first,
            endDate = end,
            isClosed = end != null,
            days = days,
            lines = lines,
            totals = TrailerTotals(
                purchases = purchases,
                sales = sales,
                soldCost = soldCost,
                rent = rent,
                expenses = expenses,
                cost = cost,
                balance = Numbers.r2(sales.subtract(cost)),
                profit = Numbers.r2(sales.subtract(soldCost).subtract(share)),
                availableCost = Numbers.r2(purchases.subtract(soldCost)),
            ),
        )
    }
}
