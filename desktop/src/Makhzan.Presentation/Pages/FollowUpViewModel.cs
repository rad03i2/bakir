using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Pages;

public sealed partial class FollowUpViewModel(AppModel app, Workflows flows, INavigator nav) : PageViewModel(app)
{
    [ObservableProperty] private string _search = "";
    [ObservableProperty] private bool _archived;
    [ObservableProperty] private int _filter;
    [ObservableProperty] private string _summary = "";
    [ObservableProperty] private string _lateCount = "0";
    [ObservableProperty] private string _monthCount = "0";
    [ObservableProperty] private string _twoMonthCount = "0";
    [ObservableProperty] private string _olderCount = "0";
    [ObservableProperty] private string _activeText = "المتابعة";
    [ObservableProperty] private string _sentText = "المرسل إليهم";
    [ObservableProperty] private bool _hasRows;
    public string[] Filters { get; } = ["الكل", "المهلة المتفق عليها", "شهر", "شهران", "أكثر من شهرين", "30 يوماً فأكثر"];
    public BulkObservableCollection<FollowUpRow> Rows { get; } = [];
    partial void OnSearchChanged(string value) => Refresh();
    partial void OnArchivedChanged(bool value) => Refresh();
    partial void OnFilterChanged(int value) => Refresh();
    [RelayCommand] private void ShowPending() => Archived = false;
    [RelayCommand] private void ShowSent() => Archived = true;
    [RelayCommand] private void OpenCustomer(FollowUpRow? r) { if (r is not null) nav.OpenCustomer(r.Customer.Id); }
    [RelayCommand] private Task RemindAsync(FollowUpRow? r) => r is null ? Task.CompletedTask : flows.SendFollowUpAsync(r.Customer, false, false);
    [RelayCommand] private Task StatementAsync(FollowUpRow? r) => r is null ? Task.CompletedTask : flows.SendFollowUpAsync(r.Customer, true, false);
    [RelayCommand] private Task SmsAsync(FollowUpRow? r) => r is null ? Task.CompletedTask : flows.SendFollowUpAsync(r.Customer, false, true);
    public void Activate() => Refresh();
    protected override void Refresh()
    {
        var all = FollowUp.Rows(App);
        Summary = Display.Num(all.Sum(r => r.Overdue)) + " د.ع";
        LateCount = all.Count(r => r.LateDays > 0).ToString(System.Globalization.CultureInfo.InvariantCulture);
        MonthCount = all.Count(r => r.Bucket == 2).ToString(System.Globalization.CultureInfo.InvariantCulture);
        TwoMonthCount = all.Count(r => r.Bucket == 3).ToString(System.Globalization.CultureInfo.InvariantCulture);
        OlderCount = all.Count(r => r.Bucket == 4).ToString(System.Globalization.CultureInfo.InvariantCulture);
        ActiveText = $"المتابعة ({all.Count(r => r.Sent is null)})";
        SentText = $"المرسل إليهم ({all.Count(r => r.Sent is not null)})";
        Rows.ReplaceAll(all.Where(r => (r.Sent is not null) == Archived &&
            (Filter switch { 1 => r.LateDays > 0, 2 => r.Bucket == 2, 3 => r.Bucket == 3, 4 => r.Bucket == 4, 5 => r.Age >= 30, _ => true }) &&
            CustomerList.Matches(r.Customer, Search)));
        HasRows = Rows.Count > 0;
    }
}
