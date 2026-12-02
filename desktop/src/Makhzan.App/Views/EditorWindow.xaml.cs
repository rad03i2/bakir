using System.Windows;
using System.Windows.Input;
using Makhzan.Presentation.Editors;

namespace Makhzan.App.Views;

public partial class EditorWindow : Window
{
    public EditorWindow(EditorViewModel editor)
    {
        InitializeComponent();
        DataContext = editor;
        editor.CloseRequested += saved => DialogResult = saved;
        Loaded += (_, _) => MoveFocus(new TraversalRequest(FocusNavigationDirection.First));
    }
}
