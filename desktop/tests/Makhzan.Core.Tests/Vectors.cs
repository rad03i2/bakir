using System.Text.Json;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;

namespace Makhzan.Core.Tests;

/// <summary>المتجهات الذهبية (spec/vectors.json) المشتركة بين C# و Kotlin.</summary>
internal static class Vectors
{
    private static readonly Lazy<JsonDocument> Doc = new(() =>
        JsonDocument.Parse(File.ReadAllText(Path.Combine(AppContext.BaseDirectory, "vectors.json"))));

    public static JsonElement Root => Doc.Value.RootElement;

    public static JsonElement Section(string name) => Root.GetProperty(name);

    public static Database Db(JsonElement e) => MakhzanJson.Deserialize(e.GetRawText());

    public static Database Named(string name)
    {
        foreach (var c in Section("compute").EnumerateArray())
        {
            if (c.GetProperty("name").GetString() == name)
            {
                return Db(c.GetProperty("db"));
            }
        }

        throw new KeyNotFoundException(name);
    }

    public static decimal Dec(JsonElement e) => decimal.Parse(e.GetRawText(), System.Globalization.CultureInfo.InvariantCulture);
}
