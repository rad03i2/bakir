using System.Text.Json;
using System.Text.Json.Serialization;
using Makhzan.Core.Model;
using Makhzan.Core.Storage;

namespace Makhzan.Core.Cloud;

/// <summary>JSON الخاص بالخادم: snake_case، يكتب null صراحةً (لتفريغ الأعمدة)، ويقبل null للأرقام المخفية.</summary>
public static class CloudJson
{
    public static JsonSerializerOptions Options { get; } = Create();

    private static JsonSerializerOptions Create()
    {
        var o = MakhzanJson.CreateOptions(JsonNamingPolicy.SnakeCaseLower);
        o.DefaultIgnoreCondition = JsonIgnoreCondition.Never;
        return o;
    }
}
