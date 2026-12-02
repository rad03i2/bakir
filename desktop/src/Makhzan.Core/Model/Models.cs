namespace Makhzan.Core.Model;

/// <summary>نوع الحركة: شراء يزيد المخزون وبيع ينقصه.</summary>
public enum TransactionType
{
    Buy,
    Sell,
}

/// <summary>إعدادات المحل. <see cref="UpdatedAt"/> لدمج الإعدادات بين الأجهزة.</summary>
public sealed record Settings
{
    public string ShopName { get; init; } = "المخزن";
    public string Currency { get; init; } = "IQD";
    public long UpdatedAt { get; init; }
}

/// <summary>صنف. الحذف "ناعم" (<see cref="Deleted"/>) كي ينتشر الحذف عند الدمج.</summary>
public sealed record Product
{
    public string Id { get; init; } = "";
    public string Name { get; init; } = "";
    public string Unit { get; init; } = "قطعة";
    /// <summary>عدد القطع في الباليتة (0 = غير محدد).</summary>
    public decimal PerPallet { get; init; }
    public decimal BuyPrice { get; init; }
    public decimal SellPrice { get; init; }
    /// <summary>حد التنبيه: إذا قلّ المتوفر عنه يظهر الصنف "قارب على النفاد" (0 = بلا تنبيه).</summary>
    public decimal MinStock { get; init; }
    public string Color { get; init; } = "#0f766e";
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }
}

/// <summary>حركة شراء أو بيع. الأسعار تختلف من حركة لأخرى للصنف الواحد.</summary>
public sealed record Transaction
{
    public string Id { get; init; } = "";
    public TransactionType Type { get; init; }
    public string ProductId { get; init; } = "";
    public decimal Qty { get; init; }
    public decimal Price { get; init; }
    public DateOnly Date { get; init; }
    /// <summary>المورد (للشراء) أو الزبون (للبيع).</summary>
    public string Party { get; init; } = "";
    public string Note { get; init; } = "";
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }

    public decimal Total => Qty * Price;
}

/// <summary>
/// كامل بيانات المحل. الشكل مطابق لملف النسخة الاحتياطية في تطبيق أندرويد وكل الإصدارات،
/// فيمكن نقل الملف بين الأجهزة ودمجه.
/// </summary>
public sealed record Database
{
    public const int CurrentVersion = 1;

    public int Version { get; init; } = CurrentVersion;
    public string DeviceId { get; init; } = Guid.NewGuid().ToString();
    public Settings Settings { get; init; } = new();
    public IReadOnlyList<Product> Products { get; init; } = [];
    public IReadOnlyList<Transaction> Transactions { get; init; } = [];

    public static Database Empty(string? deviceId = null) =>
        new() { DeviceId = deviceId ?? Guid.NewGuid().ToString() };
}
