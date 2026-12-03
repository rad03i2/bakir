using Makhzan.Core.Model;

namespace Makhzan.Core.Logic;

/// <summary>حساب زبون واحد. كل القيم مشتقة من الحركات (لا شيء مخزَّن).</summary>
public sealed record CustomerAccount(
    string CustomerId,
    decimal Balance,
    decimal TotalSales,
    decimal TotalPaid,
    decimal TotalDiscounts,
    DateOnly? LastSaleDate,
    DateOnly? LastPaymentDate,
    DateOnly? OldestUnpaidDate,
    int OverdueDays)
{
    public bool HasDebt => Balance > 0;
}

/// <summary>سطر في كشف حساب الزبون مع الرصيد الجاري.</summary>
public sealed record StatementRow(
    DateOnly Date,
    string Kind,
    string Id,
    decimal Debit,
    decimal Credit,
    decimal Total,
    decimal Paid,
    decimal Balance);

/// <summary>
/// ديون الزبائن. الرصيد = الدين السابق + باقي المبيعات الآجلة + الزيادات − التسديدات − الخصومات.
/// FIFO: التسديدات والخصومات تُسدّد الأقدم أولاً (الدين السابق ثم المبيعات الآجلة والزيادات بترتيب التاريخ).
/// أيام التأخير = max(0, اليوم − (تاريخ أقدم دين غير مسدَّد + مهلة السداد)). مطابق لـ SQL ولـ core.js.
/// </summary>
public static class CustomerAccounts
{
    private sealed record Layer(DateOnly Date, int Rank, string Id, decimal Amount);

    public static CustomerAccount Compute(Database db, Customer customer, DateOnly asOf) =>
        Compute(
            customer,
            db.Transactions.Where(t => !t.Deleted && t.Type == TransactionType.Sell && t.CustomerId == customer.Id),
            db.Payments.Where(p => !p.Deleted && p.CustomerId == customer.Id),
            asOf);

    private static CustomerAccount Compute(Customer customer, IEnumerable<Transaction> sellsOfCustomer, IEnumerable<Payment> paysOfCustomer, DateOnly asOf)
    {
        var layers = new List<Layer>();
        decimal sales = 0, paidOnSale = 0, payments = 0, discounts = 0;
        DateOnly? lastSale = null, lastPay = null;

        if (customer.OpeningBalance > 0)
        {
            layers.Add(new Layer(customer.OpeningDate ?? asOf, 0, "", customer.OpeningBalance));
        }

        foreach (var t in sellsOfCustomer)
        {
            var total = t.RoundedTotal;
            sales += total;
            paidOnSale += t.Paid;
            if (lastSale is null || t.Date > lastSale)
            {
                lastSale = t.Date;
            }

            if (total - t.Paid > 0)
            {
                layers.Add(new Layer(t.Date, 1, t.Id, total - t.Paid));
            }
        }

        foreach (var p in paysOfCustomer)
        {
            switch (p.Kind)
            {
                case PaymentKind.Charge:
                    layers.Add(new Layer(p.Date, 2, p.Id, p.Amount));
                    break;
                case PaymentKind.Discount:
                    discounts += p.Amount;
                    break;
                default:
                    payments += p.Amount;
                    if (lastPay is null || p.Date > lastPay)
                    {
                        lastPay = p.Date;
                    }

                    break;
            }
        }

        var credits = payments + discounts;
        var balance = Numbers.R2(layers.Sum(l => l.Amount) - credits);
        DateOnly? oldest = null;
        if (balance > 0)
        {
            decimal cum = 0;
            foreach (var l in layers.OrderBy(l => l.Date).ThenBy(l => l.Rank).ThenBy(l => l.Id, StringComparer.Ordinal))
            {
                cum += l.Amount;
                if (cum > credits)
                {
                    oldest = l.Date;
                    break;
                }
            }
        }

        var overdue = 0;
        if (balance > 0 && oldest is { } o)
        {
            overdue = Math.Max(0, asOf.DayNumber - o.AddDays(customer.PaymentTermDays).DayNumber);
        }

        return new CustomerAccount(customer.Id, balance, Numbers.R2(sales), Numbers.R2(paidOnSale + payments),
            Numbers.R2(discounts), lastSale, lastPay, oldest, overdue);
    }

    /// <summary>حسابات كل الزبائن غير المحذوفين.</summary>
    public static IReadOnlyList<CustomerAccount> ComputeAll(Database db, DateOnly asOf)
    {
        var sells = db.Transactions.Where(t => !t.Deleted && t.Type == TransactionType.Sell && t.CustomerId != null)
            .ToLookup(t => t.CustomerId!, StringComparer.Ordinal);
        var pays = db.Payments.Where(p => !p.Deleted).ToLookup(p => p.CustomerId, StringComparer.Ordinal);
        return [.. db.Customers.Where(c => !c.Deleted).Select(c => Compute(c, sells[c.Id], pays[c.Id], asOf))];
    }

    public static IReadOnlyList<StatementRow> Statement(Database db, Customer customer)
    {
        var rows = new List<(DateOnly Date, int Rank, string Id, string Kind, decimal Debit, decimal Credit, decimal Total, decimal Paid)>();
        if (customer.OpeningBalance > 0)
        {
            rows.Add((customer.OpeningDate ?? DateOnly.MinValue, 0, "", "opening", customer.OpeningBalance, 0, customer.OpeningBalance, 0));
        }

        foreach (var t in db.Transactions)
        {
            if (!t.Deleted && t.Type == TransactionType.Sell && t.CustomerId == customer.Id)
            {
                rows.Add((t.Date, 1, t.Id, "sale", Numbers.R2(t.Remaining), 0, t.RoundedTotal, t.Paid));
            }
        }

        foreach (var p in db.Payments)
        {
            if (p.Deleted || p.CustomerId != customer.Id)
            {
                continue;
            }

            var charge = p.Kind == PaymentKind.Charge;
            rows.Add((p.Date, charge ? 2 : 3, p.Id, p.Kind.ToString().ToLowerInvariant(),
                charge ? p.Amount : 0, charge ? 0 : p.Amount, p.Amount, 0));
        }

        decimal bal = 0;
        var result = new List<StatementRow>(rows.Count);
        foreach (var r in rows.OrderBy(r => r.Date).ThenBy(r => r.Rank).ThenBy(r => r.Id, StringComparer.Ordinal))
        {
            bal = Numbers.R2(bal + r.Debit - r.Credit);
            result.Add(new StatementRow(r.Date, r.Kind, r.Id, r.Debit, r.Credit, r.Total, r.Paid, bal));
        }

        return result;
    }
}
