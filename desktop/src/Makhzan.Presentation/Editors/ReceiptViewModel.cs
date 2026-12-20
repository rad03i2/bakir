using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Presentation.Services;

namespace Makhzan.Presentation.Editors;

/// <summary>معاينة نص (وصل أو تذكير أو كشف) قبل إرساله عبر واتساب أو نسخه. النص قابل للتعديل.</summary>
public sealed partial class ReceiptViewModel : EditorViewModel
{
    private readonly Messaging _messaging;
    private readonly ComposedMessage _message;
    private readonly ILauncher _launcher;
    private readonly INotificationService _notify;
    private readonly OutboundMessage? _existing;

    [ObservableProperty]
    private string _text;

    [ObservableProperty]
    private string? _error;

    public ReceiptViewModel(Messaging messaging, ComposedMessage message, ILauncher launcher, INotificationService notify, OutboundMessage? existing = null)
    {
        _messaging = messaging;
        _message = message;
        _launcher = launcher;
        _notify = notify;
        _existing = existing;
        _text = message.Text;
    }

    public override string Title => _message.Title;

    public string Phone => _message.Phone;

    /// <summary>محتوى وصل الصورة المرفق (null = نص فقط).</summary>
    public ReceiptCard? Card => _message.Card;

    public bool HasCard => Card is not null;

    public string Hint => Card is null
        ? "نص الرسالة (يمكنك تعديله قبل الإرسال)"
        : "النص المرافق للصورة (يمكنك تعديله قبل الإرسال)";

    public string SendHint => Card is null ? "" : "تُنسخ صورة الوصل إلى الحافظة وتُفتح محادثة الزبون في واتساب: الصق الصورة (Ctrl+V) ثم اضغط إرسال.";

    public bool CanSend => Core.Logic.Phone.Normalize(_message.Phone).Length > 0;

    public string PhoneText => CanSend ? Display.Ltr(_message.Phone) : "لا يوجد رقم واتساب صالح لهذا الزبون";

    partial void OnTextChanged(string value) => Error = null;

    [RelayCommand]
    private async Task CopyAsync()
    {
        await _launcher.CopyTextAsync(Text).ConfigureAwait(true);
        _notify.Show("تم نسخ النص");
    }

    [RelayCommand]
    private async Task CopyImageAsync()
    {
        if (Card is { } card && await _launcher.CopyImageAsync(card).ConfigureAwait(true))
        {
            _notify.Show("تم نسخ صورة الوصل: الصقها (Ctrl+V) في المحادثة");
        }
        else
        {
            _notify.Show("تعذّر نسخ الصورة", true);
        }
    }

    /// <summary>«إرسال عبر واتساب»: يفتح المحادثة بالنص ثم يغلق النافذة.</summary>
    protected override async Task<bool> TrySaveAsync()
    {
        if (!CanSend)
        {
            Error = "أضف رقم هاتف صالحاً للزبون أولاً (من تعديل الزبون)";
            return false;
        }

        var imageCopied = Card is { } card && await _launcher.CopyImageAsync(card).ConfigureAwait(true);
        if (!await _messaging.SendWhatsAppAsync(_message, Text, _existing, record: false).ConfigureAwait(true))
        {
            Error = "تعذّر فتح واتساب. يمكنك نسخ النص وإرساله يدوياً.";
            return false;
        }

        if (imageCopied)
        {
            _notify.Show("نُسخت صورة الوصل: الصقها (Ctrl+V) في المحادثة ثم اضغط إرسال");
        }

        return true;
    }
}
