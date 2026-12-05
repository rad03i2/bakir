using Makhzan.Core.Cloud;
using Makhzan.Core.Logic;
using Makhzan.Core.Model;
using Makhzan.Testing;

namespace Makhzan.Presentation.Tests;

public sealed class ChangeNotifierTests
{
    private static async Task<TestApp> AppAsync(MeInfo? me = null)
    {
        var t = await TestApp.CreateAsync(demo: true, me: me);
        await t.App.ReplaceAsync(SampleData.AddCustomersAndTrucks(t.App.Db, t.App.Now, t.App.Clock.Today));
        return t;
    }

    private static RecordChange New(string table, string id) => new(table, id, true, false);

    [Fact]
    public async Task A_new_credit_sale_names_the_product_quantity_and_customer_and_the_author()
    {
        var t = await AppAsync();
        var n = Assert.Single(ChangeNotifier.Describe(t.App, [New(Tables.Transactions, "s-1")], "علي"));
        Assert.Equal("بيع جديد", n.Title);
        Assert.Contains("بطل 500ml × 30", n.Body);
        Assert.Contains("مطعم الرافدين", n.Body);
        Assert.EndsWith("— علي", n.Body);
        Assert.StartsWith("بيع جديد: ", n.OneLine);
    }

    [Fact]
    public async Task Each_notice_carries_the_page_that_a_tap_opens()
    {
        var t = await AppAsync();
        var sale = t.App.Db.Transactions.First(x => x.Id == "s-1");
        Assert.Equal(NoticeTarget.ForCustomer(sale.CustomerId!), ChangeNotifier.Describe(t.App, [New(Tables.Transactions, "s-1")], null).Single().Destination);
        var item = t.App.Db.Transactions.First(x => x.Id == "ti-1");
        Assert.Equal(NoticeTarget.ForTruck(item.TruckId!), ChangeNotifier.Describe(t.App, [New(Tables.Transactions, "ti-1")], null).Single().Destination);
        var pay = t.App.Db.Payments.First(x => x.Id == "p-1");
        Assert.Equal(NoticeTarget.ForCustomer(pay.CustomerId), ChangeNotifier.Describe(t.App, [New(Tables.Payments, "p-1")], null).Single().Destination);
        Assert.Equal(NoticeTarget.ForCustomer("c-noor"), ChangeNotifier.Describe(t.App, [New(Tables.Customers, "c-noor")], null).Single().Destination);
        Assert.Equal(new NoticeTarget(NoticeTarget.CustomersKind), ChangeNotifier.Describe(t.App, [new RecordChange(Tables.Customers, "c-noor", false, true)], null).Single().Destination);
        Assert.Equal(NoticeTarget.ForTruck("t-2"), ChangeNotifier.Describe(t.App, [New(Tables.Trucks, "t-2")], null).Single().Destination);
        Assert.Equal(new NoticeTarget(NoticeTarget.InventoryKind), ChangeNotifier.Describe(t.App, [New(Tables.Products, t.App.Db.Products[0].Id)], null).Single().Destination);

        // الإشعار المجمَّع بلا وجهة معيّنة: يفتح الرئيسية
        var many = ChangeNotifier.Describe(t.App, [New(Tables.Customers, "c-noor"), New(Tables.Customers, "c-ahmed"), New(Tables.Trucks, "t-1"), New(Tables.Trucks, "t-2")], null).Single();
        Assert.Null(many.Destination);
    }

    [Fact]
    public void Notice_target_keys_round_trip_and_reject_garbage()
    {
        foreach (var target in new[]
        {
            NoticeTarget.ForCustomer("c1"), NoticeTarget.ForTruck("t1"), new NoticeTarget(NoticeTarget.TransactionsKind),
            new NoticeTarget(NoticeTarget.InventoryKind), new NoticeTarget(NoticeTarget.CustomersKind), new NoticeTarget(NoticeTarget.TrucksKind),
        })
        {
            Assert.Equal(target, NoticeTarget.Parse(target.Key));
        }

        Assert.Equal("customer:c1", NoticeTarget.ForCustomer("c1").Key);
        Assert.Null(NoticeTarget.Parse(null));
        Assert.Null(NoticeTarget.Parse(""));
        Assert.Null(NoticeTarget.Parse("customer"));
        Assert.Null(NoticeTarget.Parse("transactions:x"));
        Assert.Null(NoticeTarget.Parse("rm -rf"));
    }

    [Fact]
    public async Task Truck_items_payments_customers_trucks_and_products_have_their_own_wording()
    {
        var t = await AppAsync();
        var d = ChangeNotifier.Describe(t.App, [New(Tables.Transactions, "ti-1")], null).Single();
        Assert.Equal("بند تريلة جديد", d.Title);
        Assert.Contains("تريلة 12", d.Body);
        var pay = ChangeNotifier.Describe(t.App, [New(Tables.Payments, "p-1")], null).Single();
        Assert.Equal("تسديد جديد", pay.Title);
        Assert.Contains("مطعم الرافدين", pay.Body);
        Assert.Contains("200,000", pay.Body);
        Assert.Equal("زبون جديد", ChangeNotifier.Describe(t.App, [New(Tables.Customers, "c-noor")], null).Single().Title);
        Assert.Equal("تريلة جديدة", ChangeNotifier.Describe(t.App, [New(Tables.Trucks, "t-2")], null).Single().Title);
        var prod = t.App.Db.Products[0];
        Assert.Equal("صنف جديد", ChangeNotifier.Describe(t.App, [New(Tables.Products, prod.Id)], null).Single().Title);
        Assert.Equal("تعديل صنف", ChangeNotifier.Describe(t.App, [new RecordChange(Tables.Products, prod.Id, false, false)], null).Single().Title);
        Assert.Equal("حذف زبون", ChangeNotifier.Describe(t.App, [new RecordChange(Tables.Customers, "c-noor", false, true)], null).Single().Title);
    }

    [Fact]
    public async Task Many_changes_collapse_into_one_notice()
    {
        var t = await AppAsync();
        var changes = new[] { New(Tables.Customers, "c-noor"), New(Tables.Customers, "c-ahmed"), New(Tables.Trucks, "t-1"), New(Tables.Trucks, "t-2") };
        var n = Assert.Single(ChangeNotifier.Describe(t.App, changes, "حسن"));
        Assert.Equal("4 تغييرات جديدة", n.Title);
        Assert.Equal("من حسن", n.Body);
    }

    [Fact]
    public async Task Tables_the_user_cannot_see_produce_no_notice()
    {
        var me = InMemoryCloud.Supervisor("s@x", "products.view", "sales.view");
        var t = await AppAsync(me);
        Assert.Empty(ChangeNotifier.Describe(t.App, [New(Tables.Payments, "p-1"), New(Tables.Customers, "c-noor"), New(Tables.Trucks, "t-1")], "علي"));
        Assert.Single(ChangeNotifier.Describe(t.App, [New(Tables.Transactions, "s-1")], null));
    }

    [Fact]
    public async Task Unknown_records_are_ignored()
    {
        var t = await AppAsync();
        Assert.Empty(ChangeNotifier.Describe(t.App, [New(Tables.Customers, "nope")], null));
    }
}
