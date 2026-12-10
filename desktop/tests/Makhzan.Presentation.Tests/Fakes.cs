using Makhzan.Core.Cloud;
using Makhzan.Core.Model;
using Makhzan.Core.Updates;
using Makhzan.Core.Storage;
using Makhzan.Presentation;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;
using Makhzan.Presentation.Sync;
using Makhzan.Presentation.Updates;
using Makhzan.Testing;

namespace Makhzan.Presentation.Tests;

internal sealed class InMemoryStore : IDatabaseStore
{
    public Database? Saved { get; private set; }
    public int SaveCount { get; private set; }
    public bool FailOnSave { get; set; }

    public Task<Database?> LoadAsync(CancellationToken ct = default) => Task.FromResult(Saved);

    public Task SaveAsync(Database db, CancellationToken ct = default)
    {
        if (FailOnSave)
        {
            throw new IOException("القرص ممتلئ");
        }

        Saved = db;
        SaveCount++;
        return Task.CompletedTask;
    }
}

internal sealed class FakeNotifier : INotificationService
{
    public List<(string Message, bool IsError)> Messages { get; } = [];

    /// <summary>الصوت الفعلي لكل رسالة (الخطأ خطأ، وإلا الصوت المحدَّد أو النجاح).</summary>
    public List<SoundCue> Cues { get; } = [];
    public string Last => Messages[^1].Message;
    public bool LastIsError => Messages[^1].IsError;
    public SoundCue LastCue => Cues[^1];

    public void Show(string message, bool isError = false, SoundCue? cue = null)
    {
        Messages.Add((message, isError));
        Cues.Add(SoundCue.ForNotice(isError, cue));
    }
}

/// <summary>مشغّل أصوات وهمي يسجّل ما شُغّل.</summary>
internal sealed class FakeSounds : ISoundPlayer
{
    public bool Enabled { get; set; } = true;
    public List<SoundCue> Played { get; } = [];
    public void Play(SoundCue cue) => Played.Add(cue);
}

internal sealed class FakeClock : IClock
{
    private long _now = 1_800_000_000_000;
    public long NowMs => ++_now;
    public DateOnly Today { get; set; } = new(2026, 12, 2);
}

internal sealed class FakeDialogs : IDialogService
{
    public bool ConfirmAnswer { get; set; } = true;
    public List<string> Confirms { get; } = [];

    /// <summary>يُنفَّذ على نافذة التحرير قبل الحفظ؛ يُرجع true لضغط «حفظ» وfalse لـ «إلغاء».</summary>
    public Func<EditorViewModel, bool>? Script { get; set; }

    public EditorViewModel? LastEditor { get; private set; }

    public Task<bool> ConfirmAsync(string message, string okText, bool danger = false)
    {
        Confirms.Add(message);
        return Task.FromResult(ConfirmAnswer);
    }

    public async Task<bool> ShowEditorAsync(EditorViewModel editor)
    {
        LastEditor = editor;
        var saved = false;
        editor.CloseRequested += r => saved = r;
        if (Script is not null && Script(editor))
        {
            await editor.SaveCommand.ExecuteAsync(null);
        }
        else
        {
            editor.CancelCommand.Execute(null);
        }

        return saved;
    }
}

internal sealed class FakeSystemNotifier : ISystemNotifier
{
    public List<(string Title, string Body)> Items { get; } = [];

    /// <summary>وجهة النقر لكل إشعار (مفتاح NoticeTarget).</summary>
    public List<string> Targets { get; } = [];

    public void Notify(string title, string body, string target = "")
    {
        Items.Add((title, body));
        Targets.Add(target);
    }
}

internal sealed class FakeLauncher : ILauncher
{
    public List<string> Urls { get; } = [];
    public List<string> Copied { get; } = [];
    public bool CanOpen { get; set; } = true;
    public List<ReceiptCard> Images { get; } = [];
    public bool CanCopyImage { get; set; } = true;

    public Task<bool> CopyImageAsync(ReceiptCard card)
    {
        Images.Add(card);
        return Task.FromResult(CanCopyImage);
    }

    public Task<bool> OpenUrlAsync(string url)
    {
        Urls.Add(url);
        return Task.FromResult(CanOpen);
    }

    public Task CopyTextAsync(string text)
    {
        Copied.Add(text);
        return Task.CompletedTask;
    }
}

internal sealed class FakeUpdates : IUpdateService
{
    public string CurrentVersion { get; set; } = "0.4.0";
    public ReleaseInfo? Latest { get; set; }
    public Exception? Fail { get; set; }
    public ReleaseInfo? Installed { get; set; }

    public Task<UpdateCheck> CheckAsync(CancellationToken ct = default)
    {
        if (Fail is not null)
        {
            throw Fail;
        }

        return Task.FromResult(new UpdateCheck(Latest is not null && UpdateChecker.IsNewer(CurrentVersion, Latest.Version), Latest, CurrentVersion));
    }

    public Task DownloadAndInstallAsync(ReleaseInfo release, IProgress<double> progress, CancellationToken ct = default)
    {
        if (Fail is not null)
        {
            throw Fail;
        }

        progress.Report(1);
        Installed = release;
        return Task.CompletedTask;
    }
}

/// <summary>تجميعة جاهزة: نموذج + شاشة رئيسية + خدمات وهمية + خادم سحابي في الذاكرة.</summary>
internal sealed class TestApp
{
    public required AppModel App { get; init; }
    public required ShellViewModel Shell { get; init; }
    public required InMemoryStore Store { get; init; }
    public required FakeNotifier Notes { get; init; }
    public required FakeDialogs Dialogs { get; init; }
    public required FakeLauncher Launcher { get; init; }
    public required FakeUpdates Updates { get; init; }
    public required InMemoryCloud Server { get; init; }
    public required ICloud Cloud { get; init; }
    public required SyncCoordinator Sync { get; init; }
    public bool LoggedOut { get; set; }

    /// <summary>عمليات مستقلة عن الصفحات (لاختبار الحركات مباشرة).</summary>
    public Workflows Flows => new(App, Dialogs, Notes, new Messaging(App, Launcher), Launcher, Shell);

    public static async Task<TestApp> CreateAsync(bool demo = false, MeInfo? me = null, InMemoryCloud? server = null, ISystemNotifier? system = null, ISoundPlayer? sounds = null)
    {
        var store = new InMemoryStore();
        var notes = new FakeNotifier();
        var dialogs = new FakeDialogs();
        var launcher = new FakeLauncher();
        var updates = new FakeUpdates();
        server ??= new InMemoryCloud();
        me ??= InMemoryCloud.Manager("m@x", "مخزن الاختبار");
        var cloud = server.ClientFor(me);
        var app = await AppModel.LoadAsync(store, new FakeClock(), notes, new MemorySyncStateStore());
        app.SetMe(me); // الصلاحيات معروفة قبل أول مزامنة
        var engine = new SyncEngine(cloud, app, app.Sync, new MemorySyncStateStore(), new SyncOptions("اختبار", "windows", "0.4.0"));
        var sync = new SyncCoordinator(engine, app, notes);
        TestApp? self = null;
        var shell = new ShellViewModel(app, dialogs, notes, new AppInfo("0.4.0", "C:\\data.json"), cloud, sync, launcher, updates, () =>
        {
            self!.LoggedOut = true;
            return Task.CompletedTask;
        }, system, sounds: sounds);
        if (demo)
        {
            await app.CommitAsync(db => SampleData.AddTo(db, app.Now, app.Clock.Today));
        }

        self = new TestApp { App = app, Shell = shell, Store = store, Notes = notes, Dialogs = dialogs, Launcher = launcher, Updates = updates, Server = server, Cloud = cloud, Sync = sync };
        return self;
    }

    public T Page<T>(PageId id) where T : class
    {
        Shell.GoTo(id);
        return (T)Shell.CurrentPage!;
    }
}
