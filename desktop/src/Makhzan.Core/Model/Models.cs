using System.Text.Json.Serialization;

namespace Makhzan.Core.Model;

/// <summary>نوع الحركة: شراء يزيد المخزون وبيع ينقصه.</summary>
public enum TransactionType
{
    Buy,
    Sell,
}

/// <summary>نوع قيد في حساب الزبون: تسديد، أو خصم/إعفاء، أو زيادة على الدين.</summary>
public enum PaymentKind
{
    Payment,
    Discount,
    Charge,
}

public enum PaymentMethod
{
    Cash,
    Transfer,
    Check,
    Other,
}

/// <summary>العملة ثابتة: دينار عراقي، رمزها «د.ع».</summary>
public static class Money
{
    public const string Symbol = "د.ع";
}

/// <summary>إعدادات المحل (اسم المحل يأتي من السحابة ولا يُعدَّل من التطبيق). <see cref="UpdatedAt"/> لدمج الإعدادات.</summary>
public sealed record Settings
{
    public string ShopName { get; init; } = "المخزن";
    public bool SellFromTrailers { get; init; }
    public int StockAlertLimit { get; init; } = 10;
    public long StockAlertRevision { get; init; }
    public long UpdatedAt { get; init; }
}

/// <summary>منتج. الحذف "ناعم" (<see cref="Deleted"/>) كي ينتشر الحذف عند الدمج.</summary>
public sealed record Product
{
    public string Id { get; init; } = "";
    public string Name { get; init; } = "";
    public string Unit { get; init; } = "قطعة";
    /// <summary>عدد القطع في الباليتة (0 = غير محدد).</summary>
    public decimal PerPallet { get; init; }
    public decimal BuyPrice { get; init; }
    public decimal SellPrice { get; init; }
    /// <summary>حد التنبيه: إذا قلّ المتوفر عنه يظهر المنتج "قارب على النفاد" (0 = بلا تنبيه).</summary>
    public decimal MinStock { get; init; }
    public string Color { get; init; } = "#0f766e";
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }
}

/// <summary>حركة شراء أو بيع. الأسعار تختلف من حركة لأخرى للمنتج الواحد.</summary>
public sealed record Transaction
{
    public string Id { get; init; } = "";
    public TransactionType Type { get; init; }
    public string ProductId { get; init; } = "";
    public decimal Qty { get; init; }
    public decimal Price { get; init; }
    public DateOnly Date { get; init; }
    /// <summary>المورد (للشراء) أو الزبون (للبيع) نصاً حراً.</summary>
    public string Party { get; init; } = "";
    public string Note { get; init; } = "";
    /// <summary>بيع لزبون مسجَّل (للدين).</summary>
    public string? CustomerId { get; init; }
    /// <summary>المبلغ المدفوع عند البيع. null = دُفع كاملاً. الدين = الإجمالي − المدفوع.</summary>
    public decimal? PaidAmount { get; init; }
    /// <summary>منتج ضمن تريلة (شراء فقط).</summary>
    public string? TruckId { get; init; }
    public string ReceiptNo { get; init; } = "";
    public string? DeviceId { get; init; }
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }

    public decimal Total => Qty * Price;

    /// <summary>الإجمالي مقرَّباً لخانتين (أساس حساب الدين).</summary>
    public decimal RoundedTotal => Logic.Numbers.R2(Qty * Price);

    /// <summary>المدفوع فعلياً عند البيع (غير المحدد = كامل الإجمالي).</summary>
    public decimal Paid => PaidAmount ?? RoundedTotal;

    /// <summary>الباقي ديناً على الزبون من هذا البيع.</summary>
    public decimal Remaining => RoundedTotal - Paid;
}

/// <summary>زبون مسجَّل: بياناته ودينه السابق (قبل استعمال البرنامج) ومهلة السداد.</summary>
public sealed record Customer
{
    public string Id { get; init; } = "";
    public string Name { get; init; } = "";
    public string Phone { get; init; } = "";
    public string Phone2 { get; init; } = "";
    public string Address { get; init; } = "";
    public string Area { get; init; } = "";
    public string Category { get; init; } = "";
    public string Notes { get; init; } = "";
    /// <summary>الدين السابق (يحتاج <see cref="OpeningDate"/>).</summary>
    public decimal OpeningBalance { get; init; }
    public DateOnly? OpeningDate { get; init; }
    /// <summary>0 = بلا حد.</summary>
    public decimal CreditLimit { get; init; }
    /// <summary>مهلة السداد بالأيام بعد تاريخ الدين.</summary>
    public int PaymentTermDays { get; init; }
    public bool RemindersEnabled { get; init; } = true;
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }
}

/// <summary>قيد في حساب زبون: تسديد أو خصم أو زيادة.</summary>
public sealed record Payment
{
    public string Id { get; init; } = "";
    public string CustomerId { get; init; } = "";
    public decimal Amount { get; init; }
    public PaymentKind Kind { get; init; }
    public PaymentMethod Method { get; init; }
    public DateOnly Date { get; init; }
    public string Note { get; init; } = "";
    public string ReceiptNo { get; init; } = "";
    public string? DeviceId { get; init; }
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }
}

/// <summary>One independently versioned expense. A tombstone prevents old devices restoring a removed row.</summary>
public sealed record TruckExpense(string Id, string Description, decimal Amount, long UpdatedAt, bool Deleted = false);

/// <summary>
/// حقول التريلة الإضافية. تُزامَن داخل عمود <c>extra</c> (jsonb) الموجود أصلاً في الخادم، فلا تحتاج أي تغيير في الباكند.
/// </summary>
public sealed record TruckExtra
{
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public IReadOnlyList<TruckExpense>? Expenses { get; init; }

    /// <summary>تاريخ شراء التريلة (قد يسبق وصولها). null = يوم الوصول.</summary>
    public DateOnly? PurchasedOn { get; init; }

    /// <summary>تاريخ إغلاق التريلة يدوياً (انتهاء دورتها). null = يُحسب تلقائياً من نفاد كميتها.</summary>
    public DateOnly? ClosedOn { get; init; }
}

/// <summary>
/// تريلة (شاحنة نقل) = وصول بضاعة. منتجاتها حركات شراء (<see cref="Transaction.TruckId"/>) فتدخل المخزون تلقائياً.
/// ولكل تريلة حسابها المستقل: تاريخ دخول وشراء وانتهاء، وإيجار ومصروفات، وربحها (انظر <c>TrailerReports</c>).
/// </summary>
public sealed record Truck
{
    private readonly TruckExtra _extra = new();

    public string Id { get; init; } = "";
    public string TruckNo { get; init; } = "";
    public string Plate { get; init; } = "";
    public string DriverName { get; init; } = "";
    public string DriverPhone { get; init; } = "";
    public string Supplier { get; init; } = "";
    public DateOnly ArrivedOn { get; init; }
    /// <summary>«HH:mm» أو null.</summary>
    public string? ArrivedTime { get; init; }
    /// <summary>الإيجار (أجرة النقل). يُحجب عمّن لا يملك finance.view.</summary>
    public decimal FreightCost { get; init; }
    /// <summary>المصروفات الأخرى للتريلة. يُحجب عمّن لا يملك finance.view.</summary>
    public decimal OtherCosts { get; init; }
    public string Note { get; init; } = "";
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }

    /// <summary>تاريخ الشراء والإغلاق اليدوي (يصل من الخادم ككائن <c>extra</c>؛ null يصبح قيمة فارغة).</summary>
    public TruckExtra Extra { get => _extra; init => _extra = value ?? new TruckExtra(); }

    /// <summary>تاريخ شراء التريلة: المحدَّد يدوياً أو يوم وصولها.</summary>
    [JsonIgnore]
    public DateOnly PurchaseDate => Extra.PurchasedOn ?? ArrivedOn;
}

/// <summary>رسالة في طابور الإرسال (تذكير ديون أو وصل). الإرسال اليدوي عبر wa.me، والتلقائي عبر الخادم.</summary>
public sealed record OutboundMessage
{
    public const string Reminder = "reminder";
    public const string Receipt = "receipt";
    public const string Statement = "statement";
    public const string Custom = "custom";

    public string Id { get; init; } = "";
    /// <summary>reminder | receipt | statement | custom.</summary>
    public string Kind { get; init; } = Reminder;
    /// <summary>manual | auto.</summary>
    public string Mode { get; init; } = "manual";
    /// <summary>queued | sending | sent | failed | skipped | cancelled.</summary>
    public string Status { get; init; } = "queued";
    public string Channel { get; init; } = "whatsapp";
    public string? CustomerId { get; init; }
    public string PhoneWa { get; init; } = "";
    public string Body { get; init; } = "";
    public string? RefType { get; init; }
    public string? RefId { get; init; }
    /// <summary>نص زمني من الخادم (معتم).</summary>
    public string? ScheduledFor { get; init; }
    public string? SentAt { get; init; }
    public int Attempts { get; init; }
    public string? Error { get; init; }
    public decimal? BalanceSnapshot { get; init; }
    public long UpdatedAt { get; init; }
    public bool Deleted { get; init; }
}

/// <summary>
/// كامل بيانات المحل على هذا الجهاز (نسخة محلية كاملة تتزامن مع السحابة).
/// كل سجل: معرّف + <c>UpdatedAt</c> (الأحدث يفوز) + حذف ناعم.
/// </summary>
public sealed record Database
{
    public const int CurrentVersion = 2;

    public int Version { get; init; } = CurrentVersion;
    public string DeviceId { get; init; } = Guid.NewGuid().ToString();
    public Settings Settings { get; init; } = new();
    public IReadOnlyList<Product> Products { get; init; } = [];
    public IReadOnlyList<Transaction> Transactions { get; init; } = [];
    public IReadOnlyList<Customer> Customers { get; init; } = [];
    public IReadOnlyList<Payment> Payments { get; init; } = [];
    public IReadOnlyList<Truck> Trucks { get; init; } = [];
    public IReadOnlyList<OutboundMessage> Messages { get; init; } = [];
    public IReadOnlyList<Booking> Bookings { get; init; } = [];

    public static Database Empty(string? deviceId = null) =>
        new() { DeviceId = deviceId ?? Guid.NewGuid().ToString() };
}
