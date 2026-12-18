using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

/// <summary>تسديد أو خصم أو زيادة على دين زبون.</summary>
public sealed partial class PaymentEditorViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Payment? _editing;

    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(IsPayment), nameof(IsDiscount), nameof(IsCharge), nameof(AmountLabel), nameof(ShowMethod))]
    private PaymentKind _kind;

    [ObservableProperty]
    private string _amountText = "";

    [ObservableProperty]
    private DateTime _date;

    [ObservableProperty]
    private PaymentMethod _method;

    [ObservableProperty]
    private string _note = "";

    [ObservableProperty]
    private string _balanceAfterText = "";

    [ObservableProperty]
    private string? _amountError;
    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(BalanceText))]
    private Customer? _customer;
    [ObservableProperty] private string? _customerError;
    public IReadOnlyList<Customer> Customers { get; }
    public bool CanChooseCustomer => _editing is null;
    public bool IsEditing => _editing is not null;
    public string AutomaticDate => Display.Date(_app.Clock.Today);
    partial void OnCustomerChanged(Customer? value)
    {
        CustomerError = null;
        if (_editing is null) AmountText = value is not null && Kind == PaymentKind.Payment && _app.AccountOf(value.Id).Balance > 0 ? Numbers.Plain(_app.AccountOf(value.Id).Balance) : "";
        Refresh();
    }

    public PaymentEditorViewModel(AppModel app, Customer? customer, PaymentKind kind, Payment? editing)
    {
        _app = app;
        _editing = editing;
        _customer = customer;
        Customers = [.. app.ActiveCustomers.OrderBy(c => c.Name, StringComparer.OrdinalIgnoreCase)];
        _kind = editing?.Kind ?? kind;
        _date = (editing?.Date ?? app.Clock.Today).ToDateTime(TimeOnly.MinValue);
        _method = editing?.Method ?? PaymentMethod.Cash;
        if (editing is not null)
        {
            _amountText = Numbers.Plain(editing.Amount);
            _note = editing.Note;
        }
        else if (kind == PaymentKind.Payment && customer is not null && app.AccountOf(customer.Id).Balance > 0)
        {
            _amountText = Numbers.Plain(app.AccountOf(customer.Id).Balance); // الأشيع: تسديد كامل الدين
        }

        Refresh();
    }

    public Payment? Saved { get; private set; }

    public IReadOnlyList<PaymentMethod> Methods { get; } = [PaymentMethod.Cash, PaymentMethod.Transfer, PaymentMethod.Check, PaymentMethod.Other];

    public override string Title => (_editing is null ? "" : "تعديل ") + Kind switch
    {
        PaymentKind.Discount => "خصم للزبون",
        PaymentKind.Charge => "زيادة على الدين",
        _ => "تسديد من الزبون",
    };

    public string Currency => _app.Currency;

    public string BalanceText => Display.Num((Customer is { } c ? _app.AccountOf(c.Id).Balance : 0m));

    public bool IsPayment
    {
        get => Kind == PaymentKind.Payment;
        set { if (value) { Kind = PaymentKind.Payment; } }
    }

    public bool IsDiscount
    {
        get => Kind == PaymentKind.Discount;
        set { if (value) { Kind = PaymentKind.Discount; } }
    }

    public bool IsCharge
    {
        get => Kind == PaymentKind.Charge;
        set { if (value) { Kind = PaymentKind.Charge; } }
    }

    public bool ShowMethod => Kind == PaymentKind.Payment;

    public string AmountLabel => Kind switch { PaymentKind.Discount => "مبلغ الخصم", PaymentKind.Charge => "مبلغ الزيادة", _ => "المبلغ المقبوض" };

    public static string MethodText(PaymentMethod m) => Receipts.MethodText(m);

    partial void OnKindChanged(PaymentKind value) => Refresh();

    partial void OnAmountTextChanged(string value)
    {
        AmountError = null;
        Refresh();
    }

    private void Refresh()
    {
        var amount = Numbers.Parse(AmountText);
        var cur = (Customer is { } c ? _app.AccountOf(c.Id).Balance : 0m);
        if (_editing is not null)
        {
            cur -= _editing.Kind == PaymentKind.Charge ? _editing.Amount : -_editing.Amount; // استبعد أثر القيد الحالي
        }

        var after = Kind == PaymentKind.Charge ? cur + amount : cur - amount;
        BalanceAfterText = "الرصيد بعد العملية: " + Display.Num(after) + " " + Currency;
    }

    protected override async Task<bool> TrySaveAsync()
    {
        if (Customer is not { } customer || _app.FindCustomer(customer.Id) is null)
        {
            CustomerError = "اختر الزبون";
            return false;
        }
        var amount = Numbers.Parse(AmountText);
        if (amount <= 0)
        {
            AmountError = "اكتب مبلغاً أكبر من صفر";
            return false;
        }

        var p = (_editing ?? new Payment { Id = Guid.NewGuid().ToString(), ReceiptNo = _app.NextReceiptNo() }) with
        {
            CustomerId = customer.Id,
            Amount = amount,
            Kind = Kind,
            Method = Kind == PaymentKind.Payment ? Method : PaymentMethod.Cash,
            Date = _editing is null ? _app.Clock.Today : DateOnly.FromDateTime(Date),
            Note = Note.Trim(),
            UpdatedAt = _app.Now,
        };
        if (p.ReceiptNo.Length == 0)
        {
            p = p with { ReceiptNo = _app.NextReceiptNo() };
        }

        await _app.CommitAsync(db => db with
        {
            Payments = _editing is null ? [.. db.Payments, p] : [.. db.Payments.Select(x => x.Id == p.Id ? p : x)],
        }).ConfigureAwait(true);
        Saved = p;
        return true;
    }
}
