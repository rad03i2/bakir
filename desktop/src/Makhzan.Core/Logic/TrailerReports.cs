using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>شريحة سعر بيع داخل سطر المنتج (مثل «194 × 875» في إكسل العميل).</summary>
public sealed record TrailerTier(decimal Price, decimal Qty, decimal Total);

/// <summary>سطر منتج داخل تقرير التريلة.</summary>
/// <param name="Balance">المبيعات − الشراء (يقابل عمود «الربح» في الإكسل: سالب حتى تُسترجع التكلفة).</param>
/// <param name="Profit">الربح الفعلي للمباع فقط: المبيعات − تكلفة ما بيع.</param>
public sealed record TrailerLine(
    string ProductId, decimal PurchasedQty, decimal PurchaseTotal, decimal SoldQty, decimal SalesTotal, decimal SoldCost,
    decimal AvailableQty, decimal? Pallets, decimal Balance, decimal Profit, IReadOnlyList<TrailerTier> Tiers);

/// <summary>إجماليات التريلة.</summary>
/// <param name="Rent">الإيجار (FreightCost).</param>
/// <param name="Expenses">المصروفات (OtherCosts).</param>
/// <param name="Cost">الشراء + الإيجار + المصروفات.</param>
/// <param name="Balance">المبيعات − التكلفة الكلية (الرصيد النقدي للتريلة).</param>
/// <param name="Profit">الربح الفعلي = المبيعات − تكلفة المباع − حصّة الإيجار والمصروفات بنسبة المباع.</param>
/// <param name="AvailableCost">قيمة المتبقي بسعر الشراء.</param>
public sealed record TrailerTotals(
    decimal Purchases, decimal Sales, decimal SoldCost, decimal Rent, decimal Expenses, decimal Cost,
    decimal Balance, decimal Profit, decimal AvailableCost);

/// <summary>تقرير تريلة واحدة: تواريخها وأسطر منتجاتها وإجمالياتها.</summary>
/// <param name="EntryDate">تاريخ الدخول (وصول التريلة).</param>
/// <param name="PurchaseDate">تاريخ الشراء (قد يسبق الدخول).</param>
/// <param name="ClosedOn">تاريخ الإغلاق اليدوي إن وُجد.</param>
/// <param name="QuantityEndedOn">تاريخ انتهاء الكمية: آخر بيع استنفد كل بضاعة التريلة (null = ما زال متبقٍ منها).</param>
/// <param name="FirstSaleOn">أول بيع من بضاعة التريلة.</param>
/// <param name="EndDate">تاريخ الانتهاء المعتمد = الإغلاق اليدوي، وإلا انتهاء الكمية.</param>
/// <param name="IsClosed">منتهية (لها تاريخ انتهاء).</param>
/// <param name="Days">عدد الأيام من الدخول إلى الانتهاء (أو إلى اليوم إن كانت جارية).</param>
public sealed record TrailerReport(
    string TruckId, DateOnly EntryDate, DateOnly PurchaseDate, DateOnly? ClosedOn, DateOnly? QuantityEndedOn, DateOnly? FirstSaleOn,
    DateOnly? EndDate, bool IsClosed, int Days, IReadOnlyList<TrailerLine> Lines, TrailerTotals Totals);

/// <summary>
/// تقرير التريلات: كل تريلة (شاحنة نقل) بحسابها المستقل كما في كتل إكسل العميل («تاريخ التريلة من … لغاية …»).
/// <list type="bullet">
/// <item>دفعات الشراء لكل منتج مرتّبة من الأقدم: تاريخ دخول التريلة (أو تاريخ الحركة إن لم تكن من تريلة) ثم وقت دخولها ثم تاريخ الحركة ثم المعرّف.</item>
/// <item>المبيعات لكل منتج مرتّبة بالتاريخ ثم المعرّف وتستهلك الدفعات الأقدم أولاً (FIFO)؛ وما زاد على المتوفر يُهمَل.</item>
/// <item>تاريخ انتهاء الكمية = تاريخ آخر بيع استنفد كل دفعات التريلة؛ والإغلاق اليدوي (<see cref="TruckExtra.ClosedOn"/>) يغلبه.</item>
/// </list>
/// مطابق لـ <c>trailerReports</c> في المنطق المرجعي (legacy/web/js/core.js) ولنسخة Kotlin.
/// </summary>
public static class TrailerReports
{
    private sealed class Lot(string? truckId, DateOnly k1, string k2, DateOnly k3, string id, decimal qty, decimal price)
    {
        public readonly string? TruckId = truckId;
        public readonly DateOnly K1 = k1;
        public readonly string K2 = k2;
        public readonly DateOnly K3 = k3;
        public readonly string Id = id;
        public readonly decimal Qty = qty;
        public readonly decimal Price = price;
        public decimal Sold;
        public readonly List<(DateOnly Date, decimal Qty, decimal Price)> Allocs = [];
    }

    private sealed record Sale(string Id, DateOnly Date, decimal Qty, decimal Price, string? TruckId);

    private sealed class Slot
    {
        public readonly List<Lot> Lots = [];
        public readonly List<Sale> Sales = [];
    }

    /// <summary>تقارير كل التريلات غير المحذوفة بترتيبها في قاعدة البيانات.</summary>
    public static IReadOnlyList<TrailerReport> Compute(Database db, DateOnly asOf, Dictionary<string, (decimal Qty, decimal Cost)>? saleCosts = null)
    {
        var trucks = new Dictionary<string, Truck>(StringComparer.Ordinal);
        foreach (var t in db.Trucks.Where(t => !t.Deleted))
        {
            trucks[t.Id] = t;
        }

        var products = new Dictionary<string, Product>(StringComparer.Ordinal);
        var pIndex = new Dictionary<string, int>(StringComparer.Ordinal);
        for (var i = 0; i < db.Products.Count; i++)
        {
            products[db.Products[i].Id] = db.Products[i];
            pIndex[db.Products[i].Id] = i;
        }

        var by = new Dictionary<string, Slot>(StringComparer.Ordinal);
        Slot SlotOf(string pid)
        {
            if (!by.TryGetValue(pid, out var s))
            {
                by[pid] = s = new Slot();
            }

            return s;
        }

        foreach (var t in db.Transactions)
        {
            if (t.Deleted || t.Qty <= 0)
            {
                continue;
            }

            if (t.Type == TransactionType.Buy)
            {
                Truck? tr = null;
                if (t.TruckId is not null)
                {
                    trucks.TryGetValue(t.TruckId, out tr);
                }

                SlotOf(t.ProductId).Lots.Add(new Lot(
                    tr?.Id, tr?.ArrivedOn ?? t.Date, tr is null ? "" : tr.ArrivedTime ?? "", t.Date, t.Id, t.Qty, t.Price));
            }
            else
            {
                SlotOf(t.ProductId).Sales.Add(new Sale(t.Id, t.Date, t.Qty, t.Price, t.TruckId));
            }
        }

        var lotsByTruck = new Dictionary<string, List<(string Pid, Lot Lot)>>(StringComparer.Ordinal);
        foreach (var (pid, slot) in by)
        {
            slot.Lots.Sort(static (a, b) => CompareLots(a, b));
            slot.Sales.Sort(static (a, b) => CompareSales(a, b));

            // Explicit trailer reservations first, then FIFO for unassigned sales.
            foreach (var sale in slot.Sales.Where(s => s.TruckId is not null).Concat(slot.Sales.Where(s => s.TruckId is null)))
            {
                var rem = sale.Qty;
                foreach (var lot in slot.Lots)
                {
                    if (rem <= 0) break;
                    if (sale.TruckId is not null && lot.TruckId != sale.TruckId) continue;
                    var avail = lot.Qty - lot.Sold;
                    if (avail <= 0) continue;
                    var take = Math.Min(rem, avail);
                    lot.Allocs.Add((sale.Date, take, sale.Price));
                    if (saleCosts is not null)
                    {
                        var prior = saleCosts.GetValueOrDefault(sale.Id);
                        saleCosts[sale.Id] = (prior.Qty + take, prior.Cost + take * lot.Price);
                    }
                    lot.Sold += take;
                    rem -= take;
                }
            }

            foreach (var lot in slot.Lots)
            {
                if (lot.TruckId is null)
                {
                    continue;
                }

                if (!lotsByTruck.TryGetValue(lot.TruckId, out var list))
                {
                    lotsByTruck[lot.TruckId] = list = [];
                }

                list.Add((pid, lot));
            }
        }

        var reports = new List<TrailerReport>();
        foreach (var tr in db.Trucks)
        {
            if (tr.Deleted)
            {
                continue;
            }

            lotsByTruck.TryGetValue(tr.Id, out var mine);
            mine ??= [];
            reports.Add(Build(tr, mine, products, pIndex, asOf));
        }

        return reports;
    }

    /// <summary>تقرير تريلة واحدة (يحسب الكل لأن توزيع المبيعات مشترك بين التريلات). null إن لم توجد أو حُذفت.</summary>
    public static TrailerReport? For(Database db, string truckId, DateOnly asOf) =>
        Compute(db, asOf).FirstOrDefault(r => r.TruckId == truckId);

    private static TrailerReport Build(
        Truck tr, List<(string Pid, Lot Lot)> mine, Dictionary<string, Product> products, Dictionary<string, int> pIndex, DateOnly asOf)
    {
        var perProduct = new Dictionary<string, List<Lot>>(StringComparer.Ordinal);
        foreach (var (pid, lot) in mine)
        {
            if (!perProduct.TryGetValue(pid, out var l))
            {
                perProduct[pid] = l = [];
            }

            l.Add(lot);
        }

        var pids = perProduct.Keys
            .OrderBy(k => pIndex.TryGetValue(k, out var i) ? i : int.MaxValue)
            .ThenBy(k => k, StringComparer.Ordinal)
            .ToList();

        var lines = new List<TrailerLine>();
        foreach (var pid in pids)
        {
            decimal pq = 0, pt = 0, sq = 0, st = 0, sc = 0;
            var tiers = new List<(decimal Price, decimal Qty, decimal Total)>();
            foreach (var lot in perProduct[pid])
            {
                pq += lot.Qty;
                pt += lot.Qty * lot.Price;
                sq += lot.Sold;
                sc += lot.Sold * lot.Price;
                foreach (var a in lot.Allocs)
                {
                    st += a.Qty * a.Price;
                    var k = tiers.FindIndex(x => x.Price == a.Price);
                    if (k < 0)
                    {
                        tiers.Add((a.Price, a.Qty, a.Qty * a.Price));
                    }
                    else
                    {
                        tiers[k] = (a.Price, tiers[k].Qty + a.Qty, tiers[k].Total + (a.Qty * a.Price));
                    }
                }
            }

            var perPallet = products.TryGetValue(pid, out var p) ? p.PerPallet : 0m;
            var avail = Numbers.R2(pq - sq);
            lines.Add(new TrailerLine(
                pid, Numbers.R2(pq), Numbers.R2(pt), Numbers.R2(sq), Numbers.R2(st), Numbers.R2(sc), avail,
                perPallet > 0 ? Numbers.R2(avail / perPallet) : null,
                Numbers.R2(Numbers.R2(st) - Numbers.R2(pt)), Numbers.R2(Numbers.R2(st) - Numbers.R2(sc)),
                [.. tiers.Select(x => new TrailerTier(x.Price, Numbers.R2(x.Qty), Numbers.R2(x.Total)))]));
        }

        var purchases = Numbers.R2(lines.Sum(l => l.PurchaseTotal));
        var sales = Numbers.R2(lines.Sum(l => l.SalesTotal));
        var soldCost = Numbers.R2(lines.Sum(l => l.SoldCost));
        var rent = Numbers.R2(tr.FreightCost);
        var expenses = Numbers.R2(tr.OtherCosts);
        var cost = Numbers.R2(purchases + rent + expenses);
        var share = purchases > 0 ? Numbers.R2((rent + expenses) * soldCost / purchases) : 0m;

        var allSold = mine.Count > 0 && mine.All(x => x.Lot.Qty - x.Lot.Sold <= 0);
        DateOnly? ended = null, first = null;
        foreach (var (_, lot) in mine)
        {
            foreach (var a in lot.Allocs)
            {
                if (first is null || a.Date < first)
                {
                    first = a.Date;
                }

                if (allSold && (ended is null || a.Date > ended))
                {
                    ended = a.Date;
                }
            }
        }

        var closedOn = tr.Extra.ClosedOn;
        var end = closedOn ?? ended;
        var days = Math.Max(0, (end ?? asOf).DayNumber - tr.ArrivedOn.DayNumber);
        return new TrailerReport(
            tr.Id, tr.ArrivedOn, tr.PurchaseDate, closedOn, ended, first, end, end is not null, days, lines,
            new TrailerTotals(purchases, sales, soldCost, rent, expenses, cost, Numbers.R2(sales - cost), Numbers.R2(sales - soldCost - share), Numbers.R2(purchases - soldCost)));
    }

    private static int CompareLots(Lot a, Lot b)
    {
        var c = a.K1.CompareTo(b.K1);
        if (c != 0)
        {
            return c;
        }

        c = string.CompareOrdinal(a.K2, b.K2);
        if (c != 0)
        {
            return c;
        }

        c = a.K3.CompareTo(b.K3);
        return c != 0 ? c : string.CompareOrdinal(a.Id, b.Id);
    }

    private static int CompareSales(Sale a, Sale b)
    {
        var c = a.Date.CompareTo(b.Date);
        return c != 0 ? c : string.CompareOrdinal(a.Id, b.Id);
    }
}
