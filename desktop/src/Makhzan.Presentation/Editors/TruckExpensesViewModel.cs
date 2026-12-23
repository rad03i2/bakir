using System.Collections.ObjectModel;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Presentation.Editors;

public sealed partial class ExpenseRowViewModel : ObservableObject
{
    private readonly TruckExpensesViewModel _owner;
    private readonly string? _id;
    [ObservableProperty] private string _description;
    [ObservableProperty] private string _amount;
    [ObservableProperty]
    [NotifyPropertyChangedFor(nameof(RemoveText))]
    private bool _removed;

    internal ExpenseRowViewModel(TruckExpensesViewModel owner, TruckExpense? row)
    {
        _owner = owner;
        _id = row?.Id;
        _description = row?.Description ?? "";
        _amount = row == null ? "" : Numbers.Plain(row.Amount);
    }

    public ExpenseDraft Draft => new(_id, Description, Amount, Removed);
    public string RemoveText => Removed ? "تراجع" : "حذف";
    partial void OnDescriptionChanged(string value) => _owner.Changed();
    partial void OnAmountChanged(string value) => _owner.Changed();

    [RelayCommand]
    private void Remove()
    {
        if (_id is null) _owner.Rows.Remove(this);
        else Removed = !Removed;
        _owner.Changed();
    }
}

public sealed partial class TruckExpensesViewModel : EditorViewModel
{
    private readonly AppModel _app;
    private readonly Truck _initial;
    [ObservableProperty] private string? _error;

    public TruckExpensesViewModel(AppModel app, Truck truck, bool add)
    {
        _app = app;
        _initial = truck;
        if (!TruckExpenses.CanEdit(app.Access)) return;
        foreach (var entry in TruckExpenses.Visible(truck)) Rows.Add(new(this, entry));
        if (add || Rows.Count == 0) AddRow();
    }

    public override string Title => "مصروفات التريلة";
    public string Subtitle => $"تريلة {Display.Ltr(_initial.TruckNo)}   ·   {Display.Date(_initial.ArrivedOn)}   ·   {_initial.Supplier}";
    public ObservableCollection<ExpenseRowViewModel> Rows { get; } = [];
    public string TotalText => Display.Num(Rows.Where(x => !x.Removed).Sum(x => TruckExpenses.ParseAmount(x.Amount))) + " " + _app.Currency;
    public string SaveText => Rows.Any(x => x.Removed) ? "تأكيد الحذف وحفظ المصروفات" : "حفظ المصروفات";

    internal void Changed()
    {
        Error = null;
        OnPropertyChanged(nameof(TotalText));
        OnPropertyChanged(nameof(SaveText));
    }

    [RelayCommand]
    private void AddRow()
    {
        Rows.Insert(0, new ExpenseRowViewModel(this, null));
        Changed();
    }

    protected override async Task<bool> TrySaveAsync()
    {
        var drafts = Rows.Select(x => x.Draft).ToArray();
        var preview = TruckExpenses.Apply(_app.Db, _app.Access, _initial, drafts, _app.Now);
        if (preview.Error is not null) { Error = preview.Error; return false; }
        ExpenseResult? result = null;
        await _app.CommitAsync(db =>
        {
            result = TruckExpenses.Apply(db, _app.Access, _initial, drafts, _app.Now);
            return result.Database ?? db;
        }).ConfigureAwait(true);
        Error = result?.Error;
        return result?.Database is not null;
    }
}
