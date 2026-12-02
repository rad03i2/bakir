using System.Collections;
using System.Reflection;
using System.Text.RegularExpressions;
using System.Xml.Linq;

namespace Makhzan.Presentation.Tests;

/// <summary>
/// WPF لا يُبلغ عن أخطاء الربط (Binding) أثناء الترجمة بل يتجاهلها بصمت فتظهر شاشة فارغة.
/// هذه الاختبارات تفحص ملفات XAML مباشرة (وتعمل على لينكس بلا WPF):
///  - كل مسار ربط يطابق خاصية فعلية في الـ ViewModel الموافق (مع الخصائص المتداخلة وعناصر القوائم)
///  - كل مورد ثابت/ديناميكي مستعمل معرَّف في مكان ما
/// </summary>
public partial class XamlTests
{
    private static readonly XNamespace Wpf = "http://schemas.microsoft.com/winfx/2006/xaml/presentation";
    private static readonly XNamespace X = "http://schemas.microsoft.com/winfx/2006/xaml";
    private static readonly XNamespace D = "http://schemas.microsoft.com/expression/blend/2008";
    private static readonly Assembly Vms = typeof(ShellViewModel).Assembly;

    private static string AppDir()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir is not null && !Directory.Exists(Path.Combine(dir.FullName, "src", "Makhzan.App")))
        {
            dir = dir.Parent;
        }

        return Path.Combine(dir?.FullName ?? throw new DirectoryNotFoundException("desktop/src/Makhzan.App"), "src", "Makhzan.App");
    }

    public static IEnumerable<object[]> ViewFiles() =>
        Directory.GetFiles(Path.Combine(AppDir(), "Views"), "*.xaml")
            .Append(Path.Combine(AppDir(), "MainWindow.xaml"))
            .Select(f => new object[] { Path.GetFileName(f) });

    private static string PathOf(string name) =>
        File.Exists(Path.Combine(AppDir(), "Views", name)) ? Path.Combine(AppDir(), "Views", name) : Path.Combine(AppDir(), name);

    [Fact]
    public void Xaml_files_were_found() => Assert.True(ViewFiles().Count() >= 9);

    [Theory]
    [MemberData(nameof(ViewFiles))]
    public void Every_binding_path_exists_on_its_view_model(string file)
    {
        var doc = XDocument.Load(PathOf(file));
        var root = doc.Root!;
        var dc = (string?)root.Attribute(D + "DataContext");
        if (dc is null)
        {
            return; // نافذة بلا سياق تصميم (مثل ConfirmWindow): لا ربط على ViewModel
        }

        var type = ResolveDesignType(dc);
        var errors = new List<string>();
        Walk(root, type, file, errors);
        Assert.True(errors.Count == 0, string.Join(Environment.NewLine, errors));
    }

    [Fact]
    public void Every_resource_reference_is_defined()
    {
        var defined = new HashSet<string>(StringComparer.Ordinal);
        foreach (var f in new[] { "Theme/Colors.xaml", "Theme/Styles.xaml", "App.xaml" })
        {
            foreach (var el in XDocument.Load(Path.Combine(AppDir(), f)).Descendants())
            {
                if ((string?)el.Attribute(X + "Key") is { } k)
                {
                    defined.Add(k);
                }
            }
        }

        var errors = new List<string>();
        foreach (var file in Directory.GetFiles(AppDir(), "*.xaml", SearchOption.AllDirectories).Where(f => !f.Contains(Path.Combine("obj", ""), StringComparison.Ordinal)))
        {
            var text = File.ReadAllText(file);
            var local = new HashSet<string>(XDocument.Parse(text).Descendants().Select(e => (string?)e.Attribute(X + "Key")).Where(k => k is not null)!, StringComparer.Ordinal);
            foreach (Match m in ResourceRef().Matches(text))
            {
                var key = m.Groups[1].Value;
                if (!defined.Contains(key) && !local.Contains(key))
                {
                    errors.Add($"{Path.GetFileName(file)}: المورد «{key}» غير معرّف");
                }
            }
        }

        Assert.True(errors.Count == 0, string.Join(Environment.NewLine, errors));
    }

    [Fact]
    public void Every_view_model_has_a_view_registered_in_App_xaml()
    {
        var app = File.ReadAllText(Path.Combine(AppDir(), "App.xaml"));
        foreach (var name in new[] { "DashboardViewModel", "InventoryViewModel", "TransactionsViewModel", "ProductsViewModel", "MoreViewModel", "ProductEditorViewModel", "TransactionEditorViewModel" })
        {
            Assert.Contains($"{{x:Type", app, StringComparison.Ordinal);
            Assert.Contains(name, app, StringComparison.Ordinal);
        }
    }

    // ---------------------------------------------------------------- تنفيذ

    private static Type ResolveDesignType(string designInstance)
    {
        var m = DesignType().Match(designInstance);
        Assert.True(m.Success, "d:DataContext غير مفهوم: " + designInstance);
        var name = m.Groups[1].Value;
        return Vms.GetTypes().Single(t => t.Name == name);
    }

    private static void Walk(XElement el, Type? ctx, string file, List<string> errors)
    {
        foreach (var a in el.Attributes())
        {
            if (a.Name.Namespace == D || a.Name.LocalName == "DataContext" || !a.Value.StartsWith("{Binding", StringComparison.Ordinal))
            {
                continue;
            }

            CheckBinding(a.Value, ctx, $"{file}: <{el.Name.LocalName} {a.Name.LocalName}>", errors);
        }

        // نوع عنصر القائمة إن كان لهذا العنصر ItemsSource
        Type? itemType = null;
        var hasItemScope = false;
        if ((string?)el.Attribute("ItemsSource") is { } src && src.StartsWith("{Binding", StringComparison.Ordinal))
        {
            hasItemScope = true;
            // مصدر خارجي (RelativeSource...) = نوع العناصر مجهول فنتجاوز فحص قوالبها
            itemType = IsExternal(src) ? null : ElementType(PropertyType(ctx, BindingPath(src)));
        }

        foreach (var child in el.Elements())
        {
            var isItemScope = hasItemScope &&
                (child.Name.LocalName.EndsWith(".ItemTemplate", StringComparison.Ordinal)
                 || child.Name.LocalName.EndsWith(".Columns", StringComparison.Ordinal)
                 || child.Name.LocalName.EndsWith(".CellTemplate", StringComparison.Ordinal));
            Walk(child, isItemScope ? itemType : ctx, file, errors);
        }
    }

    private static bool IsExternal(string binding) =>
        binding.Contains("RelativeSource", StringComparison.Ordinal) || binding.Contains("ElementName", StringComparison.Ordinal)
        || binding.Contains("Source=", StringComparison.Ordinal) || binding.Contains("x:Static", StringComparison.Ordinal);

    private static void CheckBinding(string binding, Type? ctx, string where, List<string> errors)
    {
        if (IsExternal(binding) || ctx is null)
        {
            return;
        }

        var path = BindingPath(binding);
        if (path.Length == 0 || path == ".")
        {
            return; // {Binding} على العنصر نفسه
        }

        if (PropertyType(ctx, path) is null)
        {
            errors.Add($"{where}: المسار «{path}» غير موجود في {ctx.Name}");
        }
    }

    private static string BindingPath(string binding)
    {
        var inner = binding.Trim().TrimStart('{').TrimEnd('}').Trim();
        inner = inner["Binding".Length..].Trim();
        if (inner.Length == 0)
        {
            return "";
        }

        var first = inner.Split(',')[0].Trim();
        if (first.StartsWith("Path=", StringComparison.Ordinal))
        {
            first = first["Path=".Length..];
        }
        else if (first.Contains('=', StringComparison.Ordinal))
        {
            return ""; // معاملات فقط (Converter=... إلخ)
        }

        return first.Trim();
    }

    /// <summary>يمشي على المسار (a.b.c) ويُرجع نوع آخر عنصر، أو null إن لم يوجد.</summary>
    private static Type? PropertyType(Type? start, string path)
    {
        var t = start;
        foreach (var raw in path.Split('.'))
        {
            var name = raw.Split('[')[0];
            if (t is null)
            {
                return null;
            }

            var p = t.GetProperty(name, BindingFlags.Public | BindingFlags.Instance | BindingFlags.Static);
            if (p is null)
            {
                return null;
            }

            t = p.PropertyType;
        }

        return t;
    }

    private static Type? ElementType(Type? collection)
    {
        if (collection is null)
        {
            return null;
        }

        if (collection.IsArray)
        {
            return collection.GetElementType();
        }

        var enumerable = collection.GetInterfaces().Append(collection)
            .FirstOrDefault(i => i.IsGenericType && i.GetGenericTypeDefinition() == typeof(IEnumerable<>));
        return enumerable?.GetGenericArguments()[0] ?? (typeof(IEnumerable).IsAssignableFrom(collection) ? typeof(object) : null);
    }

    [GeneratedRegex(@"\{(?:Static|Dynamic)Resource\s+([A-Za-z_][A-Za-z0-9_]*)\}")]
    private static partial Regex ResourceRef();

    [GeneratedRegex(@"Type=\w+:(\w+)")]
    private static partial Regex DesignType();
}
