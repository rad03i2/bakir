using System.ComponentModel;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Interactivity;
using Avalonia.Media;
using Makhzan.Presentation.Pages;
namespace Makhzan.App.Views;
public partial class InventoryTableView : UserControl
{
    private InventoryTableViewModel? _model;
    public InventoryTableView()
    {
        InitializeComponent();
        AddHandler(PointerWheelChangedEvent, ZoomWheel, RoutingStrategies.Tunnel, handledEventsToo: true);
        DataContextChanged += (_, _) => Connect();
        AttachedToVisualTree += (_, _) => Connect();
        DetachedFromVisualTree += (_, _) => Disconnect();
    }
    private void Connect()
    {
        Disconnect();
        _model = DataContext as InventoryTableViewModel;
        if (_model is null) return;
        _model.PropertyChanged += ModelChanged;
        ApplyZoom();
    }
    private void Disconnect()
    {
        if (_model is not null) _model.PropertyChanged -= ModelChanged;
        _model = null;
    }
    private void ModelChanged(object? sender, PropertyChangedEventArgs e)
    {
        if (e.PropertyName == nameof(InventoryTableViewModel.Zoom)) ApplyZoom();
    }
    private void ApplyZoom()
    {
        if (_model is { } vm) { ZoomHost.LayoutTransform = new ScaleTransform(vm.Zoom, vm.Zoom); FrozenHost.LayoutTransform = new ScaleTransform(1, vm.Zoom); }
    }
    private void ZoomWheel(object? sender, PointerWheelEventArgs e)
    {
        if (_model is { } vm && e.KeyModifiers.HasFlag(KeyModifiers.Control))
        {
            vm.Zoom = Math.Clamp(vm.Zoom + (e.Delta.Y > 0 ? .1 : -.1), .65, 2);
            e.Handled = true;
        }
    }
}
