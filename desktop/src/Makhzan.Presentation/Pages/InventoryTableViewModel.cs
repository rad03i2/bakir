using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;

namespace Makhzan.Presentation.Pages;

public sealed record TableCell(string Text, double Width);
public sealed record TableLine(IReadOnlyList<TableCell> Cells, bool Header, bool Alternate)
{ public string Product => Cells[0].Text; public IReadOnlyList<TableCell> Values => Cells.Skip(1).ToArray(); public double RowHeight => Math.Max(55,Cells.Max(c=>c.Text.Count(ch=>ch=='\n')+1)*23+18); }
public sealed partial class InventoryTableViewModel : PageViewModel
{
    [ObservableProperty] private string _search = "";
    [ObservableProperty] private double _zoom = 1;
    public string ZoomText => $"{(int)Math.Round(Zoom * 100)}%";
    public BulkObservableCollection<TableLine> Rows { get; } = [];
    private readonly string? _truckId;
    public InventoryTableViewModel(AppModel app, string? truckId = null) : base(app) { _truckId = truckId; Refresh(); }
    partial void OnSearchChanged(string value) => Refresh();
    partial void OnZoomChanged(double value) { OnPropertyChanged(nameof(ZoomText)); }
    [RelayCommand] private void ZoomIn() => Zoom = Math.Min(2, Zoom + .15);
    [RelayCommand] private void ZoomOut() => Zoom = Math.Max(.65, Zoom - .15);
    [RelayCommand] private void ResetZoom() => Zoom = 1;
    protected override void Refresh()
    {
        var finance = App.Access.CanSeeFinance;
        if (_truckId is not null)
        {
            var report = Makhzan.Core.Logic.TrailerReports.Compute(App.Db, App.Clock.Today).FirstOrDefault(t => t.TruckId == _truckId);
            List<string> titles = ["المنتج","المشترى","المباع","شرائح البيع","المبيعات","المتوفر","باليتات"];
            if (finance) titles.AddRange(["سعر الشراء","الشراء الكلي","الصافي","ربح المباع"]);
            TableLine Make(IEnumerable<string> v, bool h, bool a) => new(v.Select((x,i)=>new TableCell(x,i==0?180:i==3?240:125)).ToArray(),h,a);
            List<TableLine> list = [Make(titles,true,false)];
            foreach (var r in report?.Lines ?? [])
            {
                var name = App.Db.Products.FirstOrDefault(p=>p.Id==r.ProductId)?.Name ?? "منتج";
                if (!name.Contains(Search.Trim(),StringComparison.OrdinalIgnoreCase)) continue;
                List<string> values = [name,Display.Num(r.PurchasedQty),Display.Num(r.SoldQty),r.Tiers.Count==0?"—":string.Join("\n",r.Tiers.Select(t=>$"{Display.Num(t.Qty)} × {Display.Num(t.Price)} = {Display.Num(t.Total)}")),Display.Num(r.SalesTotal),Display.Num(r.AvailableQty),r.Pallets is { } p?Display.Num(p):"—"];
                if(finance) values.AddRange([Display.Num(r.PurchasedQty>0?r.PurchaseTotal/r.PurchasedQty:0),Display.Num(r.PurchaseTotal),Display.Num(r.Balance),Display.Num(r.Profit)]);
                list.Add(Make(values,false,list.Count%2==0));
            }
            if(report is not null && string.IsNullOrWhiteSpace(Search))
            {
                var all=report.Lines;
                List<string> totals=["المجموع",Display.Num(all.Sum(r=>r.PurchasedQty)),Display.Num(all.Sum(r=>r.SoldQty)),"—",Display.Num(all.Sum(r=>r.SalesTotal)),Display.Num(all.Sum(r=>r.AvailableQty)),"—"];
                if(finance) totals.AddRange(["—",Display.Num(all.Sum(r=>r.PurchaseTotal)),Display.Num(all.Sum(r=>r.Balance)),Display.Num(all.Sum(r=>r.Profit))]);
                list.Add(Make(totals,true,false));
            }
            Rows.ReplaceAll(list); return;
        }
        List<string> names = ["المنتج", "الوحدة", "المشترى", "المباع", "المتوفر", "باليتات", "الحالة", "متوسط البيع", "المبيعات", "القطع بالباليتة", "حد التنبيه", "سعر البيع المحدد"];
        List<double> widths = [180,85,100,100,105,100,120,120,140,135,120,140];
        if (finance) { names.AddRange(["متوسط الشراء","المشتريات","قيمة المخزون","الرصيد","الربح","سعر الشراء المحدد"]); widths.AddRange([120,140,140,140,140,150]); }
        TableLine Line(IEnumerable<string> values, bool header, bool alternate) => new(values.Select((v,i) => new TableCell(v,widths[i])).ToArray(),header,alternate);
        List<TableLine> output = [Line(names,true,false)];
        foreach (var r in InventoryList.Rows(App.Report, Search, StockFilter.All))
        {
            var item = new InventoryRowItem(r);
            List<string> values = [item.Name,r.Product.Unit,item.BoughtQty,item.SoldQty,item.Available,item.Pallets,item.StatusText,item.AvgSell,item.SoldTotal,Display.Num(r.Product.PerPallet),Display.Num(App.Db.Settings.StockAlertLimit),Display.Num(r.Product.SellPrice)];
            if (finance) values.AddRange([item.AvgBuy,item.BoughtTotal,Display.Num(r.StockValue),item.Balance,item.Profit,Display.Num(r.Product.BuyPrice)]);
            output.Add(Line(values,false,output.Count%2==0));
        }
        Rows.ReplaceAll(output);
    }
}
