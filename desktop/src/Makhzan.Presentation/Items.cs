using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation;

/// <summary>سطر جدول المخزن بقيم جاهزة للعرض.</summary>
public sealed class InventoryRowItem(InventoryRow row)
{
    public InventoryRow Row { get; } = row;
    public string ProductId => Row.Id;
    public string Name => Row.Product.Name;
    public string Color => Row.Product.Color;
    public string BoughtQty => Display.Num(Row.BoughtQty);
    public string AvgBuy => Display.Num(Row.AvgBuy);
    public string BoughtTotal => Display.Num(Row.BoughtTotal);
    public string SoldQty => Display.Num(Row.SoldQty);
    public string AvgSell => Row.SoldQty > 0 ? Display.Num(Row.AvgSell) : "-";
    public string SoldTotal => Display.Num(Row.SoldTotal);
    public string Available => Display.Num(Row.Available);
    public string Pallets => Row.Pallets is { } p ? Numbers.Fixed2(p) : "-";
    public string Balance => Display.Num(Row.Balance);
    public int BalanceSign => Display.Sign(Row.Balance);
    public string Profit => Display.Num(Row.Profit);
    public int ProfitSign => Display.Sign(Row.Profit);
    public StockStatus Status => Row.Status;
    public string StatusText => Display.StatusText(Row.Status);
    public string StatusKind => Display.StatusKind(Row.Status);
    public string BalanceKind => Display.SignKind(Row.Balance);
    public string ProfitKind => Display.SignKind(Row.Profit);
    public string Initial => Display.Initial(Row.Product.Name);
    public string? IconKey => ProductCatalog.IconKey(Row.Product.Name);
    public bool HasIcon => IconKey is not null;
    public bool NoIcon => IconKey is null;

    /// <summary>سطر الأسعار تحت الاسم: «شراء 833 · بيع 930».</summary>
    public string PriceLine => $"شراء {AvgBuy}  ·  بيع {AvgSell}";

    /// <summary>نسبة المتوفر من المشترى (0..1) لشريط المستوى.</summary>
    public double Fill => Row.BoughtQty <= 0 ? 0 : Math.Clamp(Math.Round((double)(Row.Available / Row.BoughtQty), 6), 0, 1);
}

/// <summary>سطر حركة بقيم جاهزة للعرض. سعر الشراء يُخفى عمّن لا يملك finance.view.</summary>
public sealed class TransactionItem(Transaction tx, Product? product, string customerName = "", bool showFinance = true)
{
    public Transaction Model { get; } = tx;
    public string ProductName => product?.Name ?? "(منتج محذوف)";
    public string Color => product?.Color ?? "#999999";
    public bool IsBuy => Model.Type == TransactionType.Buy;
    public string TypeText => Display.TypeText(Model.Type);
    public string DateText => Display.Date(Model.Date);
    public string Party => customerName.Length > 0 ? customerName : Model.Party;
    public string Note => Model.Note;
    public string QtyText => Display.Num(Model.Qty);
    public bool PriceHidden => IsBuy && !showFinance;
    public string PriceText => PriceHidden ? "" : Display.Num(Model.Price);
    public string TotalText => PriceHidden ? "" : Display.Num(Model.Total);

    /// <summary>إجمالي بإشارة: + للبيع و − للشراء.</summary>
    public string SignedTotal => PriceHidden ? "" : (IsBuy ? "−" : "+") + TotalText;

    /// <summary>buy / sell: يحدد لون الشارة والأيقونة.</summary>
    public string Kind => IsBuy ? "buy" : "sell";

    public string TileKind => IsBuy ? "purchase" : "sale";
    public string IconKind => IsBuy ? "arrow-down-left" : "arrow-up-right";
    public string QtyPrice => PriceHidden ? QtyText : $"{QtyText} × {PriceText}";

    /// <summary>بيع آجل: دُفع جزء من الإجمالي فقط.</summary>
    public bool IsCredit => !IsBuy && Model.CustomerId is not null && Model.Remaining > 0;

    public string CreditText => IsCredit ? $"آجل · متبقٍ {Display.Num(Model.Remaining)}" : "";
    public string ReceiptNo => Model.ReceiptNo;
    public bool HasReceipt => !IsBuy && Model.ReceiptNo.Length > 0;
    public bool InTruck => Model.TruckId is not null;

    public string Sub => string.Join(" · ", new[] { Display.Ltr(DateText), Party, Note }.Where(s => !string.IsNullOrWhiteSpace(s)));
}

/// <summary>سطر منتج في صفحة المنتجات.</summary>
public sealed class ProductItem(InventoryRow row)
{
    public Product Model { get; } = row.Product;
    public string Name => Model.Name;
    public string Color => Model.Color;
    public string Unit => Model.Unit;
    public string BuyPrice => Display.Num(Model.BuyPrice);
    public string SellPrice => Display.Num(Model.SellPrice);
    public string PerPallet => Model.PerPallet > 0 ? Display.Num(Model.PerPallet) : "-";
    public string MinStock => Model.MinStock > 0 ? Display.Num(Model.MinStock) : "-";
    public string Available => Display.Num(row.Available);
    public StockStatus Status => row.Status;
    public string StatusText => Display.StatusText(row.Status);
    public string StatusKind => Display.StatusKind(row.Status);
    public string Initial => Display.Initial(Model.Name);
}
