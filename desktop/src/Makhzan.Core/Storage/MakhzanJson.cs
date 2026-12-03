using System.Globalization;
using System.Text.Json;
using System.Text.Json.Serialization;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;

namespace Makhzan.Core.Storage;

/// <summary>إعدادات JSON المشتركة: camelCase، تقبل أرقاماً كنصوص، وتحفظ التواريخ بصيغة yyyy-MM-dd.</summary>
public static class MakhzanJson
{
    public static JsonSerializerOptions Options { get; } = CreateOptions(JsonNamingPolicy.CamelCase);

    /// <summary>خيارات JSON بسياسة تسمية معيّنة (camelCase للملف المحلي، snake_case للخادم).</summary>
    public static JsonSerializerOptions CreateOptions(JsonNamingPolicy naming)
    {
        var o = new JsonSerializerOptions
        {
            PropertyNamingPolicy = naming,
            PropertyNameCaseInsensitive = true,
            NumberHandling = JsonNumberHandling.AllowReadingFromString,
            WriteIndented = false,
        };
        o.Converters.Add(new JsonStringEnumConverter<TransactionType>(naming));
        o.Converters.Add(new JsonStringEnumConverter<PaymentKind>(naming));
        o.Converters.Add(new JsonStringEnumConverter<PaymentMethod>(naming));
        o.Converters.Add(new LenientDateOnlyConverter());
        o.Converters.Add(new TrimmedDecimalConverter());
        o.Converters.Add(new LenientInt64Converter());
        return o;
    }

    public static string Serialize(Database db) => JsonSerializer.Serialize(db, Options);

    /// <summary>يقرأ ثم ينظّف. يرمي <see cref="JsonException"/> إن لم يكن النص JSON صالحاً.</summary>
    public static Database Deserialize(string json)
    {
        var db = JsonSerializer.Deserialize<Database>(json, Options)
                 ?? throw new JsonException("الملف فارغ");
        return Normalizer.Normalize(db);
    }
}

/// <summary>التاريخ: يقبل "2026-12-02" أو "2026-12-02T10:00:00Z" (أول 10 محارف)، وغير ذلك يصبح اليوم.</summary>
internal sealed class LenientDateOnlyConverter : JsonConverter<DateOnly>
{
    private const string Format = "yyyy-MM-dd";

    public override DateOnly Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options)
    {
        var s = reader.TokenType == JsonTokenType.String ? reader.GetString() : null;
        if (s is { Length: >= 10 } &&
            DateOnly.TryParseExact(s[..10], Format, CultureInfo.InvariantCulture, DateTimeStyles.None, out var d))
        {
            return d;
        }

        return DateOnly.FromDateTime(DateTime.Today);
    }

    public override void Write(Utf8JsonWriter writer, DateOnly value, JsonSerializerOptions options) =>
        writer.WriteStringValue(value.ToString(Format, CultureInfo.InvariantCulture));
}

/// <summary>decimal يُكتب بلا أصفار زائدة (100 لا 100.00) ويُقرأ من رقم أو نص عربي/لاتيني.</summary>
internal sealed class TrimmedDecimalConverter : JsonConverter<decimal>
{
    // null (مثل سعر الشراء المخفي عمّن لا يملك finance.view) يُقرأ صفراً
    public override bool HandleNull => true;

    public override decimal Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options) =>
        reader.TokenType switch
        {
            JsonTokenType.Number => reader.TryGetDecimal(out var d) ? d : (decimal)reader.GetDouble(),
            JsonTokenType.String => Numbers.Parse(reader.GetString()),
            _ => 0m,
        };

    public override void Write(Utf8JsonWriter writer, decimal value, JsonSerializerOptions options) =>
        writer.WriteRawValue(Numbers.Plain(value), skipInputValidation: true);
}

/// <summary>طابع الوقت (مللي ثانية): يقبل رقماً صحيحاً أو عشرياً أو نصاً.</summary>
internal sealed class LenientInt64Converter : JsonConverter<long>
{
    public override bool HandleNull => true;

    public override long Read(ref Utf8JsonReader reader, Type typeToConvert, JsonSerializerOptions options) =>
        reader.TokenType switch
        {
            JsonTokenType.Number => reader.TryGetInt64(out var l) ? l : (long)reader.GetDouble(),
            JsonTokenType.String => (long)Numbers.Parse(reader.GetString()),
            _ => 0L,
        };

    public override void Write(Utf8JsonWriter writer, long value, JsonSerializerOptions options) =>
        writer.WriteNumberValue(value);
}
