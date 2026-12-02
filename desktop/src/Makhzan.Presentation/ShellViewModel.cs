using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Model;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation;

public sealed record NavItem(PageId Id, string Title, string Glyph);

/// <summary>الإطار العام: التنقل بين الصفحات والأزرار السريعة للشراء والبيع.</summary>
public sealed partial class ShellViewModel : ObservableObject, INavigator
{
    private readonly AppModel _app;
    private readonly Workflows _flows;
    private readonly Dictionary<PageId, object> _pages;

    [ObservableProperty]
    private NavItem _selected;

    [ObservableProperty]
    private object _currentPage;

    public ShellViewModel(AppModel app, IDialogService dialogs, IFileService files, INotificationService notify, AppInfo info)
    {
        _app = app;
        _flows = new Workflows(app, dialogs, notify);
        var data = new DataActions(app, dialogs, files, notify, this);
        _pages = new Dictionary<PageId, object>
        {
            [PageId.Dashboard] = new DashboardViewModel(app, _flows, data),
            [PageId.Inventory] = new InventoryViewModel(app, _flows, data),
            [PageId.Transactions] = new TransactionsViewModel(app, _flows, data),
            [PageId.Products] = new ProductsViewModel(app, _flows),
            [PageId.More] = new MoreViewModel(app, data, notify, info),
        };
        Items =
        [
            new NavItem(PageId.Dashboard, "الرئيسية", ""),
            new NavItem(PageId.Inventory, "المخزن", ""),
            new NavItem(PageId.Transactions, "الحركات", ""),
            new NavItem(PageId.Products, "الأصناف", ""),
            new NavItem(PageId.More, "المزيد", ""),
        ];
        _selected = Items[0];
        _currentPage = _pages[PageId.Dashboard];
        app.Changed += () => OnPropertyChanged(nameof(ShopName));
    }

    public IReadOnlyList<NavItem> Items { get; }

    public string ShopName => _app.Db.Settings.ShopName;

    public string PageTitle => Selected.Title;

    partial void OnSelectedChanged(NavItem value)
    {
        CurrentPage = _pages[value.Id];
        OnPropertyChanged(nameof(PageTitle));
    }

    public void GoTo(PageId page) => Selected = Items.First(i => i.Id == page);

    [RelayCommand]
    private Task NewBuyAsync() => _flows.NewTransactionAsync(TransactionType.Buy);

    [RelayCommand]
    private Task NewSellAsync() => _flows.NewTransactionAsync(TransactionType.Sell);
}
