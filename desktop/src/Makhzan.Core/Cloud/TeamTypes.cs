namespace Makhzan.Core.Cloud;
public sealed record TeamMember(string Id, string Name, string Role)
{
    public string DisplayName => Id.Length == 0 ? Name : Name + (Role == "manager" ? " · مدير" : " · مشرف");
}
public sealed record TeamMessage(string Id, string Sender, string Name, string Body, string At, string Cursor, bool Pending = false, string BookingId = "", string BookingKind = "");
public sealed record ActivityEntry(string Id, string Actor, string At, string Table, string Op, string Label,
    string RowId = "", string CustomerId = "", string TruckId = "", string Headline = "", string Detail = "")
{
    [System.Text.Json.Serialization.JsonIgnore]
    public string Title
    {
        get
        {
            if (!string.IsNullOrWhiteSpace(Headline)) return Headline;
            var verb = Op switch { "insert" => "سجّل", "delete" => "حذف", "restore" => "استعاد", _ => "عدّل" };
            var noun = Table switch { "products" => "منتج", "customers" => "زبون", "transactions" => "عملية", "trucks" => "تريلة", "payments" => "قيد", "bookings" => "حجز", _ => "رسالة" };
            return $"{verb} {(string.IsNullOrWhiteSpace(Actor) ? "النظام" : Actor)} {noun} {Label}".Trim();
        }
    }

    [System.Text.Json.Serialization.JsonIgnore]
    public string Icon => Op == "delete" ? "trash" : Table switch
    {
        "payments" => "hand-coins", "transactions" => "receipt", "trucks" => "truck-trailer", "products" => "package",
        "customers" => "user-circle", "bookings" => "calendar-check", _ => "paper-plane-tilt"
    };
}

public sealed record ChatInboxMessage(string Id, string Sender, string Name, bool Group, string BookingId = "", string BookingKind = "", string Summary = "", string StockProductId = "");
public sealed record StockLimit(int Limit, long Revision);
public sealed record ChatInbox(string Cursor, IReadOnlyList<ChatInboxMessage> Items, StockLimit? Stock = null);
