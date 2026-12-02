using System.Windows;
using Makhzan.App.Views;
using Makhzan.Presentation.Editors;
using Makhzan.Presentation.Services;

namespace Makhzan.App.Services;

/// <summary>يعرض نوافذ التأكيد والتحرير كنوافذ مودال فوق النافذة الرئيسية.</summary>
public sealed class WpfDialogService : IDialogService
{
    public Window? Owner { get; set; }

    public Task<bool> ConfirmAsync(string message, string okText, bool danger = false) =>
        Task.FromResult(new ConfirmWindow(message, okText, danger) { Owner = Owner }.ShowDialog() == true);

    public Task<bool> ShowEditorAsync(EditorViewModel editor) =>
        Task.FromResult(new EditorWindow(editor) { Owner = Owner }.ShowDialog() == true);
}
