namespace Makhzan.Core.Cloud;
public sealed record TeamMember(string Id, string Name, string Role)
{
    public string DisplayName => Id.Length == 0 ? Name : Name + (Role == "manager" ? " · مدير" : " · مشرف");
}
public sealed record TeamMessage(string Id, string Sender, string Name, string Body, string At, string Cursor, bool Pending = false, string BookingId = "", string BookingKind = "");
public sealed record ActivityEntry(string Id, string Actor, string At, string Table, string Op, string Label)
{
    public string Title => (Op switch { "insert" => "إضافة", "delete" => "حذف", "restore" => "استعادة", _ => "تعديل" })
      + " · " + (Table switch { "products" => "منتج", "customers" => "زبون", "transactions" => "حركة", "trucks" => "تريلة", "payments" => "حساب", "bookings" => "حجز", _ => "رسالة" })
      + (Label.Length > 0 ? " · " + Label : "");
}

public sealed record ChatInboxMessage(string Id, string Sender, string Name, bool Group, string BookingId = "", string BookingKind = "", string Summary = "");
public sealed record ChatInbox(string Cursor, IReadOnlyList<ChatInboxMessage> Items);
