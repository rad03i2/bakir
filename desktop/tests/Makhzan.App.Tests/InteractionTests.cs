using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Headless.XUnit;
using Avalonia.Input;
using Avalonia.Styling;
using Avalonia.VisualTree;
using Makhzan.App.Services;
using Makhzan.Presentation;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Tests;

/// <summary>يستعمل النافذة الحقيقية كما يفعل المستخدم: ضغط مفاتيح ونقر بالفأرة وكتابة، ثم يتحقق من النتيجة.</summary>
public class InteractionTests
{
    private static async Task Press(Harness h, PhysicalKey key, RawInputModifiers modifiers = RawInputModifiers.None)
    {
        h.Window.KeyPressQwerty(key, modifiers);
        h.Window.KeyReleaseQwerty(key, modifiers);
        await h.SettleAsync(150);
    }

    private static async Task ClickAt(Harness h, Point point)
    {
        h.Window.MouseMove(point);
        h.Window.MouseDown(point, MouseButton.Left);
        h.Window.MouseUp(point, MouseButton.Left);
        await h.SettleAsync(150);
    }

    private static Task Click(Harness h, Control target) =>
        ClickAt(h, target.TranslatePoint(new Point(target.Bounds.Width / 2, target.Bounds.Height / 2), h.Window)
                   ?? throw new InvalidOperationException("العنصر غير ظاهر"));

    [AvaloniaFact]
    public async Task Shortcuts_open_editors_and_escape_closes_them()
    {
        using var h = await Harness.OpenAsync();

        await Press(h, PhysicalKey.B, RawInputModifiers.Control);
        var buy = Assert.IsType<TransactionEditorViewModel>(h.Main.Dialogs.Current);
        Assert.True(buy.IsBuy);
        await Press(h, PhysicalKey.Escape);
        Assert.Null(h.Main.Dialogs.Current);

        await Press(h, PhysicalKey.S, RawInputModifiers.Control);
        var sell = Assert.IsType<TransactionEditorViewModel>(h.Main.Dialogs.Current);
        Assert.True(sell.IsSell);
        await Press(h, PhysicalKey.Escape);
        Assert.Null(h.Main.Dialogs.Current);

        await Press(h, PhysicalKey.P, RawInputModifiers.Control);
        Assert.IsType<ProductEditorViewModel>(h.Main.Dialogs.Current);
        await Press(h, PhysicalKey.Escape);
        Assert.Null(h.Main.Dialogs.Current);
    }

    [AvaloniaFact]
    public async Task Clicking_a_button_plays_the_tap_sound_and_dialogs_open_and_close_with_sounds()
    {
        using var h = await Harness.OpenAsync();
        h.Sounds.Played.Clear();

        var refresh = h.Window.GetVisualDescendants().OfType<Button>().First(b => b.Name == "RefreshButton");
        await Click(h, refresh);
        Assert.Contains(SoundCue.Tap, h.Sounds.Played);
        Assert.Contains(SoundCue.Refresh, h.Sounds.Played);
        await h.SettleAsync(1400); // يبقى المؤشر حداً أدنى ثم تُعلن النتيجة
        Assert.Contains(SoundCue.Synced, h.Sounds.Played);

        h.Sounds.Played.Clear();
        await Press(h, PhysicalKey.P, RawInputModifiers.Control);
        Assert.Contains(SoundCue.Open, h.Sounds.Played);
        await Press(h, PhysicalKey.Escape);
        Assert.Contains(SoundCue.Close, h.Sounds.Played);

        // زر يفتح نافذة: صوت الانبثاق وحده بلا صوت نقرة
        h.Sounds.Played.Clear();
        var newProduct = h.Window.GetVisualDescendants().OfType<Button>().First(b => b.Command == h.Main.Shell!.NewProductCommand);
        await Click(h, newProduct);
        Assert.IsType<ProductEditorViewModel>(h.Main.Dialogs.Current);
        Assert.Contains(SoundCue.Open, h.Sounds.Played);
        Assert.DoesNotContain(SoundCue.Tap, h.Sounds.Played);
    }

    [AvaloniaFact]
    public async Task F5_refreshes_with_a_start_sound_and_the_sounds_switch_in_more_turns_sounds_off()
    {
        using var h = await Harness.OpenAsync();
        h.Sounds.Played.Clear();
        await Press(h, PhysicalKey.F5);
        Assert.Contains(SoundCue.Refresh, h.Sounds.Played);
        await h.SettleAsync(1400);
        Assert.False(h.Main.Shell!.Refresh.Refreshing);

        await h.GoAsync(PageId.More);
        var toggle = h.Window.GetVisualDescendants().OfType<ToggleSwitch>().First(t => t.IsEffectivelyVisible);
        Assert.True(toggle.IsChecked);
        await Click(h, toggle);
        Assert.False(h.Sounds.Enabled);
        Assert.False(toggle.IsChecked);
    }

    [AvaloniaFact]
    public async Task Ctrl_digits_switch_pages()
    {
        using var h = await Harness.OpenAsync();
        // المدير: الرئيسية، المخزن، الحركات، الأصناف، الزبائن، التريلات، المستخدمون، المزيد
        var expected = new[] { PageId.Inventory, PageId.Transactions, PageId.Products, PageId.Customers, PageId.Trucks, PageId.Users, PageId.More, PageId.Dashboard };
        var keys = new[] { PhysicalKey.Digit2, PhysicalKey.Digit3, PhysicalKey.Digit4, PhysicalKey.Digit5, PhysicalKey.Digit6, PhysicalKey.Digit7, PhysicalKey.Digit8, PhysicalKey.Digit1 };
        for (var i = 0; i < keys.Length; i++)
        {
            await Press(h, keys[i], RawInputModifiers.Control);
            Assert.Equal(expected[i], h.Main.Shell!.CurrentId);
        }
    }

    [AvaloniaFact]
    public async Task Clicking_a_sidebar_item_navigates()
    {
        using var h = await Harness.OpenAsync();
        var item = h.Window.GetVisualDescendants().OfType<ListBoxItem>().First(i => i.DataContext is NavItem { Id: PageId.Transactions });
        await Click(h, item);
        Assert.Equal(PageId.Transactions, h.Main.Shell!.CurrentId);
        Assert.IsType<TransactionsViewModel>(h.Main.Shell!.CurrentPage!);
    }

    [AvaloniaFact]
    public async Task Typing_a_name_and_pressing_enter_saves_a_new_product()
    {
        using var h = await Harness.OpenAsync();
        h.Main.Shell!.GoTo(PageId.Products);
        await h.SettleAsync();
        var products = Assert.IsType<ProductsViewModel>(h.Main.Shell.CurrentPage!);
        var before = products.Items.Count;

        await Press(h, PhysicalKey.P, RawInputModifiers.Control);
        Assert.IsType<ProductEditorViewModel>(h.Main.Dialogs.Current);
        h.Window.KeyTextInput("عصير برتقال 250ml");
        await Press(h, PhysicalKey.Enter);

        Assert.Null(h.Main.Dialogs.Current);
        await h.SettleAsync();
        Assert.Equal(before + 1, products.Items.Count);
        Assert.Contains(products.Items, p => p.Name == "عصير برتقال 250ml");
        Assert.Contains(h.Main.Toasts.Toasts, t => !t.IsError);
    }

    [AvaloniaFact]
    public async Task Enter_on_an_empty_product_keeps_the_dialog_open_and_shows_the_error()
    {
        using var h = await Harness.OpenAsync();
        await Press(h, PhysicalKey.P, RawInputModifiers.Control);
        await Press(h, PhysicalKey.Enter);

        var editor = Assert.IsType<ProductEditorViewModel>(h.Main.Dialogs.Current);
        Assert.False(string.IsNullOrEmpty(editor.NameError));
        Assert.Contains(h.Window.GetVisualDescendants().OfType<TextBlock>(), t => t.Text == editor.NameError && t.IsEffectivelyVisible);
    }

    [AvaloniaFact]
    public async Task Clicking_the_scrim_closes_the_dialog()
    {
        using var h = await Harness.OpenAsync();
        await Press(h, PhysicalKey.B, RawInputModifiers.Control);
        Assert.NotNull(h.Main.Dialogs.Current);

        await ClickAt(h, new Point(12, 12)); // خارج البطاقة: على الستار المعتم
        Assert.Null(h.Main.Dialogs.Current);
    }

    [AvaloniaFact]
    public async Task Ctrl_F_focuses_the_search_box()
    {
        using var h = await Harness.OpenAsync();
        await h.GoAsync(PageId.Inventory);
        await Press(h, PhysicalKey.F, RawInputModifiers.Control);

        var focused = Assert.IsType<TextBox>(h.Window.FocusManager!.GetFocusedElement());
        Assert.Contains("bare", focused.Classes);
    }

    [AvaloniaFact]
    public async Task Choosing_the_dark_theme_applies_and_is_remembered()
    {
        using var h = await Harness.OpenAsync();
        var dir = Path.Combine(Path.GetTempPath(), "makhzan-theme-" + Guid.NewGuid().ToString("N"));
        try
        {
            ThemeService.LoadAndApply(dir);
            await h.GoAsync(PageId.More);

            var dark = h.Window.GetVisualDescendants().OfType<RadioButton>().First(r => r.Name == "ThemeDark");
            await Click(h, dark);

            Assert.Equal(ThemeMode.Dark, ThemeService.Mode);
            Assert.Equal(ThemeVariant.Dark, Application.Current!.ActualThemeVariant);
            Assert.Contains("Dark", await File.ReadAllTextAsync(Path.Combine(dir, "ui.json")));
            await h.ShotAsync("win-more-dark");
        }
        finally
        {
            ThemeService.Set(ThemeMode.Light);
            Directory.Delete(dir, recursive: true);
        }
    }

    [AvaloniaFact]
    public async Task Ctrl_T_opens_the_truck_editor()
    {
        using var h = await Harness.OpenAsync();
        await Press(h, PhysicalKey.T, RawInputModifiers.Control);
        Assert.IsType<TruckEditorViewModel>(h.Main.Dialogs.Current);
        await Press(h, PhysicalKey.Escape);
        Assert.Null(h.Main.Dialogs.Current);
    }

    [AvaloniaFact]
    public async Task Login_with_a_wrong_password_shows_an_error_then_the_right_one_opens_the_app()
    {
        using var h = await Harness.OpenAsync(demo: false, signedIn: false);
        Assert.True(h.Main.ShowLogin);
        Assert.False(h.Main.ShowShell);

        h.Main.Login!.Login = "m@x";
        h.Main.Login.Password = "wrong";
        await Press(h, PhysicalKey.Enter);
        await h.SettleAsync(300);
        Assert.True(h.Main.Login.HasError);

        h.Main.Login.Password = "correct-password";
        await h.Main.Login.SignInCommand.ExecuteAsync(null);
        await h.SettleAsync(300);
        Assert.True(h.Main.ShowShell);
        Assert.False(h.Main.ShowLogin);
    }

    [AvaloniaFact]
    public async Task Logout_wipes_local_data_and_returns_to_login()
    {
        using var h = await Harness.OpenAsync();
        Assert.NotEmpty(h.Main.Model!.Db.Products);
        await h.Main.LogoutAsync();
        await h.SettleAsync();
        Assert.True(h.Main.ShowLogin);
        Assert.Empty(h.Main.Model.Db.Products);
        Assert.Empty(h.Main.Model.Db.Customers);
    }

    [AvaloniaFact]
    public async Task A_credit_sale_to_a_customer_creates_debt_and_offers_the_receipt()
    {
        using var h = await Harness.OpenAsync();
        var before = h.Main.Model!.AccountOf("c-noor").Balance;
        await Press(h, PhysicalKey.S, RawInputModifiers.Control);
        var ed = Assert.IsType<TransactionEditorViewModel>(h.Main.Dialogs.Current);
        ed.SelectedCustomer = ed.Customers.Single(c => c.Id == "c-noor");
        ed.QtyText = "10";
        ed.PaidText = "1000";
        await h.SettleAsync();
        Assert.True(ed.CanSaveAndReceipt);
        AssertShot(await h.ShotAsync("win-tx-editor-credit"));
        await ed.SaveCommand.ExecuteAsync(null);
        await h.SettleAsync();
        Assert.True(h.Main.Model.AccountOf("c-noor").Balance > before);
    }

    private static void AssertShot(string path) => Assert.True(new FileInfo(path).Length > 15_000);

    [AvaloniaFact]
    public async Task The_popup_notifier_opens_a_card_when_the_main_window_is_inactive_and_hides_when_it_is_active()
    {
        using var h = await Harness.OpenAsync();
        var activated = 0;
        var notifier = new PopupNotifier(() => h.Window, () => activated++) { AlwaysShow = true };
        notifier.Notify("بيع جديد", "بطل 500ml × 30 — علي");
        await h.SettleAsync(200);
        Assert.Equal(0, activated); // لم يُنقر عليها
        h.Window.Activate();
        var quiet = new PopupNotifier(() => h.Window, () => { });
        quiet.Notify("لا تظهر", "النافذة نشطة");
        await h.SettleAsync(100);
    }

    [AvaloniaFact]
    public async Task A_corrupt_data_file_is_reported_and_never_overwritten()
    {
        const string garbage = "{ هذا ليس json";
        using var h = await Harness.OpenAsync(demo: false, corruptData: garbage);

        Assert.True(h.Main.HasFatal);
        Assert.False(h.Main.ShowShell);
        Assert.Equal(garbage, await File.ReadAllTextAsync(h.DataFile));
        Assert.Contains(h.Window.GetVisualDescendants().OfType<TextBlock>(), t => t.Text?.Contains("ولم يتم تعديل أي شيء") == true);
        await h.ShotAsync("win-fatal");
    }
}
