using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace Makhzan.Presentation.Pages;

public sealed record TableCell(string Text, double Width);
public sealed record TableLine(IReadOnlyList<TableCell> Cells, bool Header, bool Alternate);
public sealed partial class InventoryTableViewModel : PageViewModel
{
    [ObservableProperty] private string _search = "";
    [ObservableProperty] private double _zoom = 1;
    public string ZoomText => $"{(int)Math.Round(Zoom * 100)}%";
    public BulkObservableCollection<TableLine> Rows { get; } = [];
    public InventoryTableViewModel(AppModel app) : base(app) => Refresh();
    partial void OnSearchChanged(string value) => Refresh();
    partial void OnZoomChanged(double value) { OnPropertyChanged(nameof(ZoomText)); }
    [RelayCommand] private void ZoomIn() => Zoom = Math.Min(2, Zoom + .15);
    [RelayCommand] private void ZoomOut() => Zoom = Math.Max(.65, Zoom - .15);
    [RelayCommand] private void ResetZoom() => Zoom = 1;
    protected override void Refresh()
    {
        var finance = App.Access.CanSeeFinance;
        List<string> names = ["المنتج", "الوحدة", "المشترى", "المباع", "المتوفر", "باليتات", "الحالة", "متوسط البيع", "المبيعات", "القطع بالباليتة", "حد التنبيه", "سعر البيع المحدد"];
        List<double> widths = [180,85,100,100,105,100,120,120,140,135,120,140];
        if (finance) { names.AddRange(["متوسط الشراء","المشتريات","قيمة المخزون","الرصيد","الربح","سعر الشراء المحدد"]); widths.AddRange([120,140,140,140,140,150]); }
        TableLine Line(IEnumerable<string> values, bool header, bool alternate) => new(values.Select((v,i) => new TableCell(v,widths[i])).ToArray(),header,alternate);
        List<TableLine> output = [Line(names,true,false)];
        foreach (var r in InventoryList.Rows(App.Report, Search, StockFilter.All))
        {
            var item = new InventoryRowItem(r);
            List<string> values = [item.Name,r.Product.Unit,item.BoughtQty,item.SoldQty,item.Available,item.Pallets,item.StatusText,item.AvgSell,item.SoldTotal,Display.Num(r.Product.PerPallet),Display.Num(r.Product.MinStock),Display.Num(r.Product.SellPrice)];
            if (finance) values.AddRange([item.AvgBuy,item.BoughtTotal,Display.Num(r.StockValue),item.Balance,item.Profit,Display.Num(r.Product.BuyPrice)]);
            output.Add(Line(values,false,output.Count%2==0));
        }
        Rows.ReplaceAll(output);
    }
}
