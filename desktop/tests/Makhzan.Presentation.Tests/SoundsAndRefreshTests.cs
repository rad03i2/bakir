using System.Diagnostics;
using System.Text.RegularExpressions;
using Makhzan.Core.Cloud;
using Makhzan.Presentation.Pages;
using Makhzan.Presentation.Services;
using Makhzan.Presentation.Sync;

namespace Makhzan.Presentation.Tests;

public sealed partial class SoundsTests
{
    private long _now = 1_000;

    [Fact]
    public void Identical_cue_is_debounced()
    {
        var g = new SoundGate(exclusive: false, nowMs: () => _now);
        Assert.True(g.Allow(SoundCue.Tap));
        _now += 10;
        Assert.False(g.Allow(SoundCue.Tap));
        _now += 40;
        Assert.True(g.Allow(SoundCue.Tap));
    }

    [Fact]
    public void Exclusive_player_protects_a_more_important_sound_until_it_ends()
    {
        var g = new SoundGate(exclusive: true, nowMs: () => _now);
        Assert.True(g.Allow(SoundCue.Success));
        _now += 100;
        Assert.False(g.Allow(SoundCue.Tap)); // النقرة كانت ستقطع النجاح في winmm
        Assert.True(g.Allow(SoundCue.Error)); // الأعلى أهمية يمرّ
        _now += SoundCue.Error.DurationMs + 1;
        Assert.True(g.Allow(SoundCue.Tap)); // بعد انتهاء الصوت الأهم تعود النقرات
    }

    [Fact]
    public void Mixing_player_never_blocks_on_priority()
    {
        var g = new SoundGate(exclusive: false, nowMs: () => _now);
        Assert.True(g.Allow(SoundCue.Notify));
        _now += 100;
        Assert.True(g.Allow(SoundCue.Tap));
    }

    [Fact]
    public void Notice_cue_follows_the_error_flag()
    {
        Assert.Equal(SoundCue.Error, SoundCue.ForNotice(isError: true, SoundCue.Add));
        Assert.Equal(SoundCue.Add, SoundCue.ForNotice(isError: false, SoundCue.Add));
        Assert.Equal(SoundCue.Success, SoundCue.ForNotice(isError: false));
    }

    [Fact]
    public void Cue_ids_are_unique_and_match_the_generated_wav_files()
    {
        Assert.Equal(SoundCue.All.Count, SoundCue.All.Select(c => c.Id).Distinct().Count());
        var dir = Path.Combine(AppContext.BaseDirectory, "sounds");
        var files = Directory.GetFiles(dir, "*.wav").Select(f => Path.GetFileNameWithoutExtension(f)!).Order().ToList();
        Assert.Equal(SoundCue.All.Select(c => c.Id).Order().ToList(), files); // كل مفتاح بملف والعكس
        foreach (var cue in SoundCue.All)
        {
            var ms = WavMillis(Path.Combine(dir, cue.Id + ".wav"));
            Assert.True(Math.Abs(ms - cue.DurationMs) <= 15, $"مدة {cue.Id}: الملف {ms} مللي ثانية والتعريف {cue.DurationMs}");
        }
    }

    [Fact]
    public void Cues_match_the_kotlin_definitions_exactly()
    {
        var kt = File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "kotlin", "Sounds.kt"));
        var kotlin = KotlinCue().Matches(kt)
            .Select(m => (Name: m.Groups[1].Value, Id: m.Groups[2].Value, Priority: int.Parse(m.Groups[3].Value, System.Globalization.CultureInfo.InvariantCulture),
                Duration: int.Parse(m.Groups[4].Value, System.Globalization.CultureInfo.InvariantCulture),
                Volume: m.Groups[5].Success ? float.Parse(m.Groups[5].Value, System.Globalization.CultureInfo.InvariantCulture) : 1f))
            .ToList();
        var csharp = SoundCue.All.Select(c => (Name: char.ToUpperInvariant(c.Id[0]) + c.Id[1..], c.Id, c.Priority, Duration: c.DurationMs, c.Volume)).ToList();
        Assert.Equal(csharp, kotlin); // الأسماء والمعرّفات والأولويات والمدد والمستويات بالترتيب نفسه
    }

    [GeneratedRegex(@"^\s*([A-Z]\w*)\(""(\w+)"",\s*(\d+),\s*(\d+)(?:,\s*([\d.]+)f)?\)", RegexOptions.Multiline)]
    private static partial Regex KotlinCue();

    /// <summary>مدة ملف WAV بالمللي ثانية من الترويسة.</summary>
    private static int WavMillis(string path)
    {
        var b = File.ReadAllBytes(path);
        Assert.Equal("RIFF", System.Text.Encoding.ASCII.GetString(b, 0, 4));
        int rate = 0, frameBytes = 0;
        var pos = 12;
        while (pos + 8 <= b.Length)
        {
            var id = System.Text.Encoding.ASCII.GetString(b, pos, 4);
            var size = BitConverter.ToInt32(b, pos + 4);
            if (id == "fmt ")
            {
                var channels = BitConverter.ToInt16(b, pos + 10);
                rate = BitConverter.ToInt32(b, pos + 12);
                frameBytes = channels * BitConverter.ToInt16(b, pos + 22) / 8;
            }
            else if (id == "data")
            {
                return (int)(size * 1000L / ((long)rate * frameBytes));
            }

            pos += 8 + size + (size & 1);
        }

        throw new InvalidDataException(path);
    }
}

public sealed class RefreshControllerTests
{
    [Fact]
    public async Task Refresh_runs_once_at_a_time_and_reports_the_result()
    {
        var gate = new TaskCompletionSource<RefreshResult>();
        var runs = 0;
        var c = new RefreshController(() => { runs++; return gate.Task; }, ui: null, minVisible: TimeSpan.Zero);
        var done = new TaskCompletionSource<RefreshResult>();
        c.Completed += r => done.TrySetResult(r);

        Assert.False(c.Refreshing);
        Assert.True(c.Refresh());
        Assert.True(c.Refreshing);
        Assert.False(c.Refresh()); // طلب ثانٍ أثناء التحديث يُتجاهل

        gate.SetResult(new RefreshResult.Updated(2));
        Assert.Equal(new RefreshResult.Updated(2), await done.Task.WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.False(c.Refreshing);
        Assert.Equal(1, runs);
        Assert.True(c.Refresh(), "يمكن البدء من جديد بعد الانتهاء");
    }

    [Fact]
    public async Task Indicator_stays_visible_for_the_minimum_time_even_when_sync_is_instant()
    {
        var c = new RefreshController(() => Task.FromResult<RefreshResult>(new RefreshResult.Updated(0)), ui: null, minVisible: TimeSpan.FromMilliseconds(300));
        var done = new TaskCompletionSource<RefreshResult>();
        c.Completed += r => done.TrySetResult(r);
        var sw = Stopwatch.StartNew();
        c.Refresh();
        await done.Task.WaitAsync(TimeSpan.FromSeconds(5));
        Assert.True(sw.ElapsedMilliseconds >= 250, $"انتهى بعد {sw.ElapsedMilliseconds}ms");
        Assert.False(c.Refreshing);
    }

    [Fact]
    public async Task An_unexpected_exception_becomes_a_failed_result_and_frees_the_indicator()
    {
        var c = new RefreshController(() => throw new InvalidOperationException("انقطع"), ui: null, minVisible: TimeSpan.Zero);
        var done = new TaskCompletionSource<RefreshResult>();
        c.Completed += r => done.TrySetResult(r);
        c.Refresh();
        Assert.Equal(new RefreshResult.Failed("انقطع"), await done.Task.WaitAsync(TimeSpan.FromSeconds(5)));
        Assert.False(c.Refreshing);
    }

    [Fact]
    public void Results_map_sync_outcomes_to_user_text()
    {
        var withIncoming = new SyncReport();
        withIncoming.Incoming.Add(new Makhzan.Core.Logic.RecordChange("products", "p1", true, false));
        Assert.Equal(new RefreshResult.Updated(1), RefreshResult.From(withIncoming, SyncStatus.Idle, null));
        Assert.Equal(new RefreshResult.Updated(0), RefreshResult.From(new SyncReport(), SyncStatus.Idle, null));
        Assert.Equal(new RefreshResult.Offline(), RefreshResult.From(null, SyncStatus.Offline, null));
        Assert.Equal(new RefreshResult.Failed("رفض الخادم"), RefreshResult.From(null, SyncStatus.Error, "رفض الخادم"));
        Assert.Equal(new RefreshResult.Failed("تعذّر التحديث"), RefreshResult.From(null, SyncStatus.Error, null));

        Assert.Equal("البيانات محدَّثة", new RefreshResult.Updated(0).Text);
        Assert.Equal("تم التحديث — 3 تغيير جديد", new RefreshResult.Updated(3).Text);
        Assert.Equal("لا يوجد اتصال بالإنترنت", new RefreshResult.Offline().Text);
        Assert.Equal("سجّل الدخول أولاً", new RefreshResult.NotSignedIn().Text);
        Assert.False(new RefreshResult.Updated(0).IsError);
        Assert.True(new RefreshResult.Offline().IsError);
    }
}

public sealed class WindowsShellBehaviourTests
{
    [Fact]
    public async Task Pages_that_are_not_shown_do_not_rebuild_until_they_are_opened()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var inventory = t.Page<InventoryViewModel>(PageId.Inventory);
        var before = inventory.Rows.Count;
        t.Shell.GoTo(PageId.Dashboard); // المخزن صارت مخفية

        await t.App.CommitAsync(db => db with { Products = [.. db.Products, new Makhzan.Core.Model.Product { Id = "new-p", Name = "صنف جديد", UpdatedAt = t.App.Now }] });
        Assert.Equal(before, inventory.Rows.Count); // لم تُبنَ وهي مخفية

        t.Shell.GoTo(PageId.Inventory); // تُحدَّث قبل ظهورها
        Assert.Equal(before + 1, inventory.Rows.Count);
    }

    [Fact]
    public async Task The_shown_page_still_updates_immediately()
    {
        var t = await TestApp.CreateAsync(demo: true);
        var inventory = t.Page<InventoryViewModel>(PageId.Inventory);
        var before = inventory.Rows.Count;
        await t.App.CommitAsync(db => db with { Products = [.. db.Products, new Makhzan.Core.Model.Product { Id = "new-p", Name = "صنف جديد", UpdatedAt = t.App.Now }] });
        Assert.Equal(before + 1, inventory.Rows.Count);
    }

    [Fact]
    public async Task A_closed_detail_page_stops_listening_to_data_changes()
    {
        var t = await TestApp.CreateAsync(demo: true);
        await t.App.ReplaceAsync(Makhzan.Testing.SampleData.AddCustomersAndTrucks(t.App.Db, t.App.Now, t.App.Clock.Today));
        t.Shell.OpenCustomer(t.App.Db.Customers[0].Id);
        var customers = (CustomersViewModel)t.Shell.CurrentPage!;
        var detail = customers.Detail!;
        var changes = 0;
        detail.PropertyChanged += (_, _) => changes++;

        await t.App.CommitAsync(db => db with { Settings = db.Settings with { ShopName = "اسم آخر" } });
        Assert.True(changes > 0, "المفتوحة تتابع التغييرات");

        customers.BackCommand.Execute(null); // إغلاق التفاصيل
        changes = 0;
        await t.App.CommitAsync(db => db with { Settings = db.Settings with { ShopName = "اسم ثالث" } });
        Assert.Equal(0, changes); // لم تعد مشتركة (كانت تتراكم صفحات التفاصيل المفتوحة سابقاً فتبطؤ الواجهة مع الاستعمال)
    }

    [Fact]
    public async Task Stamps_never_wait_for_a_long_merge_holding_the_data_lock()
    {
        var t = await TestApp.CreateAsync();
        using var entered = new ManualResetEventSlim();
        using var release = new ManualResetEventSlim();
        var merge = Task.Run(() => t.App.ApplyRemoteAsync(db =>
        {
            entered.Set();
            release.Wait(TimeSpan.FromSeconds(10));
            return db;
        }));
        Assert.True(entered.Wait(TimeSpan.FromSeconds(5)));

        var stamp = Task.Run(() =>
        {
            _ = t.App.Now;
            t.App.SetClockOffset(5);
            return t.App.Now;
        });
        await stamp.WaitAsync(TimeSpan.FromSeconds(2)); // TimeoutException إن انتظرت Now دمجاً جارياً

        release.Set();
        await merge;
    }

    [Fact]
    public void Bulk_collection_replaces_everything_with_a_single_reset_notification()
    {
        var c = new BulkObservableCollection<int> { 1, 2, 3 };
        var events = new List<System.Collections.Specialized.NotifyCollectionChangedAction>();
        c.CollectionChanged += (_, e) => events.Add(e.Action);
        c.ReplaceAll([7, 8, 9, 10]);
        Assert.Equal([7, 8, 9, 10], c);
        Assert.Equal([System.Collections.Specialized.NotifyCollectionChangedAction.Reset], events);

        events.Clear();
        new BulkObservableCollection<int>().ReplaceAll([]); // فارغة إلى فارغة: لا إشعار
        Assert.Empty(events);
    }

    [Fact]
    public async Task Tab_sound_plays_when_the_page_changes_but_not_for_the_initial_page()
    {
        var sounds = new FakeSounds();
        var t = await TestApp.CreateAsync(demo: true, sounds: sounds);
        Assert.Empty(sounds.Played);
        t.Shell.GoTo(PageId.Customers);
        Assert.Equal([SoundCue.Tab], sounds.Played);
    }

    [Fact]
    public async Task Refresh_plays_the_start_sound_then_a_synced_sound_and_errors_are_reported()
    {
        var sounds = new FakeSounds();
        var t = await TestApp.CreateAsync(demo: true, sounds: sounds);
        var done = new TaskCompletionSource<RefreshResult>();
        t.Shell.Refresh.Completed += r => done.TrySetResult(r);
        t.Shell.RefreshNowCommand.Execute(null);
        Assert.Equal(SoundCue.Refresh, sounds.Played[0]);
        var result = await done.Task.WaitAsync(TimeSpan.FromSeconds(10));
        Assert.IsType<RefreshResult.Updated>(result);
        Assert.Equal(SoundCue.Synced, sounds.Played[^1]);

        // انقطاع الاتصال: صوت الخطأ ورسالة
        t.Server.Online = false;
        var failed = new TaskCompletionSource<RefreshResult>();
        t.Shell.Refresh.Completed += r => failed.TrySetResult(r);
        t.Shell.RefreshNowCommand.Execute(null);
        Assert.IsType<RefreshResult.Offline>(await failed.Task.WaitAsync(TimeSpan.FromSeconds(10)));
        Assert.Equal(SoundCue.Error, sounds.Played[^1]);
        Assert.True(t.Notes.LastIsError);
        Assert.Equal("لا يوجد اتصال بالإنترنت", t.Notes.Last);
    }

    [Fact]
    public async Task Incoming_changes_play_the_notification_sound_and_carry_their_target()
    {
        var system = new FakeSystemNotifier();
        var t = await TestApp.CreateAsync(system: system);
        await t.Sync.SyncNowAsync(); // أول مزامنة كاملة: لا إشعارات لما كان موجوداً
        t.Server.Seed(Makhzan.Core.Logic.Tables.Customers, "cx", new Makhzan.Core.Model.Customer { Id = "cx", Name = "زبون من الهاتف", UpdatedAt = 5 });
        await t.Sync.SyncNowAsync();

        Assert.Equal(SoundCue.Notify, t.Notes.Cues[^1]);
        Assert.Equal("customer:cx", Assert.Single(system.Targets));

        // نقر الإشعار يفتح صفحة الزبون
        t.Shell.GoTo(PageId.Dashboard);
        t.Shell.OpenNotice(system.Targets[0]);
        var customers = Assert.IsType<CustomersViewModel>(t.Shell.CurrentPage);
        Assert.Equal("cx", customers.Detail!.Id);

        // وجهات الصفحات العامة، ومفتاح غير معروف يُتجاهل
        t.Shell.OpenNotice(new NoticeTarget(NoticeTarget.TransactionsKind).Key);
        Assert.IsType<TransactionsViewModel>(t.Shell.CurrentPage);
        t.Shell.OpenNotice("garbage:1");
        Assert.IsType<TransactionsViewModel>(t.Shell.CurrentPage);
    }

    [Fact]
    public async Task The_sounds_switch_in_more_persists_through_the_player_and_plays_feedback()
    {
        var sounds = new FakeSounds();
        var t = await TestApp.CreateAsync(demo: true, sounds: sounds);
        var more = t.Page<MoreViewModel>(PageId.More);
        Assert.True(more.ShowSounds);
        Assert.True(more.SoundsEnabled);
        more.SoundsEnabled = false;
        Assert.False(sounds.Enabled);
        Assert.Equal(SoundCue.Off, sounds.Played[^1]);
        more.SoundsEnabled = true;
        Assert.Equal(SoundCue.On, sounds.Played[^1]);

        var without = await TestApp.CreateAsync(demo: true);
        Assert.False(without.Page<MoreViewModel>(PageId.More).ShowSounds); // بلا مشغّل صوت: الصف مخفي
    }
}
