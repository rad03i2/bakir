using Makhzan.Core.Model;
using Makhzan.Core.Storage;
using Makhzan.Presentation;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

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
    public string Last => Messages[^1].Message;
    public bool LastIsError => Messages[^1].IsError;
    public void Show(string message, bool isError = false) => Messages.Add((message, isError));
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

internal sealed class FakeFiles : IFileService
{
    public List<(string Name, string Content, FileKind Kind)> Saved { get; } = [];
    public string? ToPick { get; set; }

    public Task<string?> SaveTextAsync(string suggestedName, string content, FileKind kind)
    {
        Saved.Add((suggestedName, content, kind));
        return Task.FromResult<string?>("C:\\Docs\\" + suggestedName);
    }

    public Task<string?> PickTextAsync() => Task.FromResult(ToPick);
}

/// <summary>تجميعة جاهزة: نموذج + شاشة رئيسية + خدمات وهمية.</summary>
internal sealed class TestApp
{
    public required AppModel App { get; init; }
    public required ShellViewModel Shell { get; init; }
    public required InMemoryStore Store { get; init; }
    public required FakeNotifier Notes { get; init; }
    public required FakeDialogs Dialogs { get; init; }
    public required FakeFiles Files { get; init; }

    public static async Task<TestApp> CreateAsync(bool demo = false)
    {
        var store = new InMemoryStore();
        var notes = new FakeNotifier();
        var dialogs = new FakeDialogs();
        var files = new FakeFiles();
        var app = await AppModel.LoadAsync(store, new FakeClock(), notes);
        var shell = new ShellViewModel(app, dialogs, files, notes, new AppInfo("0.2.0-test", "C:\\data.json", "Documents"));
        if (demo)
        {
            await app.CommitAsync(db => Makhzan.Core.Logic.DemoData.AddTo(db, app.Now, app.Clock.Today));
        }

        return new TestApp { App = app, Shell = shell, Store = store, Notes = notes, Dialogs = dialogs, Files = files };
    }

    public T Page<T>(PageId id) where T : class
    {
        Shell.GoTo(id);
        return (T)Shell.CurrentPage;
    }
}
