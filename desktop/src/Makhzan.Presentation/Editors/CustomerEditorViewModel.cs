using CommunityToolkit.Mvvm.ComponentModel;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

public sealed partial class CustomerEditorViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Customer? _editing;

    [ObservableProperty]
    private string _name = "";

    [ObservableProperty]
    private string _phone = "";

    [ObservableProperty]
    private string _phone2 = "";

    [ObservableProperty]
    private string _area = "";

    [ObservableProperty]
    private string _category = "";

    [ObservableProperty]
    private string _address = "";

    [ObservableProperty]
    private string _notes = "";

    [ObservableProperty]
    private string _openingBalanceText = "";

    [ObservableProperty]
    private DateTime _openingDate;

    [ObservableProperty]
    private string _creditLimitText = "";

    [ObservableProperty]
    private string _termDaysText = "";

    [ObservableProperty]
    private bool _remindersEnabled = true;

    [ObservableProperty]
    private string? _nameError;

    [ObservableProperty]
    private string? _phoneError;

    [ObservableProperty]
    private string? _openingError;

    public IReadOnlyList<string> Categories => _app.Db.Customers.Select(c => c.Category.Trim()).Where(c => c.Length > 0).Distinct(StringComparer.OrdinalIgnoreCase).OrderBy(c => c).ToArray();

    public CustomerEditorViewModel(AppModel app, Customer? editing)
    {
        _app = app;
        _editing = editing;
        _openingDate = (editing?.OpeningDate ?? app.Clock.Today).ToDateTime(TimeOnly.MinValue);
        if (editing is not null)
        {
            _name = editing.Name;
            _phone = editing.Phone;
            _phone2 = editing.Phone2;
            _area = editing.Area;
            _category = editing.Category;
            _address = editing.Address;
            _notes = editing.Notes;
            _openingBalanceText = Opt(editing.OpeningBalance);
            _creditLimitText = Opt(editing.CreditLimit);
            _termDaysText = editing.PaymentTermDays == 0 ? "" : editing.PaymentTermDays.ToString(System.Globalization.CultureInfo.InvariantCulture);
            _remindersEnabled = editing.RemindersEnabled;
        }
    }

    public Customer? Saved { get; private set; }

    public override string Title => _editing is null ? "زبون جديد" : "تعديل زبون";

    public string Currency => _app.Currency;

    private static string Opt(decimal v) => v == 0 ? "" : Numbers.Plain(v);

    partial void OnNameChanged(string value) => NameError = null;

    partial void OnPhoneChanged(string value) => PhoneError = null;

    partial void OnOpeningBalanceTextChanged(string value) => OpeningError = null;

    protected override async Task<bool> TrySaveAsync()
    {
        var name = Name.Trim();
        if (name.Length == 0)
        {
            NameError = "اكتب اسم الزبون";
            return false;
        }

        if (_app.Db.Customers.Any(c => !c.Deleted && c.Id != _editing?.Id && c.Name.Trim() == name))
        {
            NameError = "يوجد زبون بنفس الاسم";
            return false;
        }

        if (Phone.Trim().Length > 0 && Core.Logic.Phone.Normalize(Phone).Length == 0)
        {
            PhoneError = "رقم الهاتف غير صالح (مثال: 0770 123 4567)";
            return false;
        }

        var opening = Numbers.Parse(OpeningBalanceText);
        if (opening < 0)
        {
            OpeningError = "الدين السابق لا يكون سالباً";
            return false;
        }

        var term = (int)Math.Clamp(Numbers.Parse(TermDaysText), 0, 3650);
        var customer = (_editing ?? new Customer { Id = Guid.NewGuid().ToString() }) with
        {
            Name = name,
            Phone = Phone.Trim(),
            Phone2 = Phone2.Trim(),
            Area = Area.Trim(),
            Category = Category.Trim(),
            Address = Address.Trim(),
            Notes = Notes.Trim(),
            OpeningBalance = opening,
            OpeningDate = opening > 0 ? DateOnly.FromDateTime(OpeningDate) : null,
            CreditLimit = Math.Max(0, Numbers.Parse(CreditLimitText)),
            PaymentTermDays = term,
            RemindersEnabled = RemindersEnabled,
            UpdatedAt = _app.Now,
        };
        await _app.CommitAsync(db => db with
        {
            Customers = _editing is null
                ? [.. db.Customers, customer]
                : [.. db.Customers.Select(c => c.Id == customer.Id ? customer : c)],
        }).ConfigureAwait(true);
        Saved = customer;
        return true;
    }
}
