using Makhzan.Core.Model;
using Makhzan.Core.Cloud;
using Makhzan.Testing;
using Makhzan.Presentation.Editors;

namespace Makhzan.Presentation.Tests;

public class TruckIntakeTests
{
    [Fact]
    public async Task Intake_is_atomic_and_reuses_existing_product_with_new_default_price()
    {
        var t = await TestApp.CreateAsync();
        var truck = new Truck { Id = "t", ArrivedOn = t.App.Clock.Today };
        await t.App.CommitAsync(db => db with { Trucks = [truck], Products = [new Product { Id = "p", Name = "ماء", SellPrice = 50 }] });
        var first = new IntakeLine("ماء", "20", "30", "55", "10");
        var second = new IntakeLine("عصير", "10", "40", "60", "5");
        var result = TruckIntake.Apply(t.App.Db, t.App.Access, truck.Id, [first, second], () => t.App.Now, () => Guid.NewGuid().ToString());
        var db = Assert.IsType<Database>(result.Database);
        Assert.Equal(2, db.Products.Count);
        Assert.Equal(55, db.Products.Single(p => p.Id == "p").SellPrice);
        Assert.Equal(2, db.Transactions.Count);
        Assert.All(db.Transactions, x => Assert.Equal(truck.Id, x.TruckId));
        Assert.Equal(1000, db.Transactions.Sum(x => x.Qty * x.Price));
        var bad = TruckIntake.Apply(t.App.Db, t.App.Access, truck.Id, [first, second with { Quantity = "0" }], () => t.App.Now, () => Guid.NewGuid().ToString());
        Assert.Null(bad.Database);
        Assert.Empty(t.App.Db.Transactions);
    }

    [Fact]
    public async Task New_sales_require_customer_and_mode_and_cash_leaves_debt_unchanged()
    {
        var t = await TestApp.CreateAsync();
        await t.App.CommitAsync(db => db with {
            Products = [new Product { Id = "p", Name = "ماء", BuyPrice = 30, SellPrice = 50 }],
            Customers = [new Customer { Id = "c", Name = "زبون" }],
            Transactions = [new Transaction { Id = "buy", ProductId = "p", Type = TransactionType.Buy, Qty = 20, Price = 30 }]
        });
        var ed = new TransactionEditorViewModel(t.App, TransactionType.Sell, "p", null, strictSale: true);
        ed.QtyText = "2";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.NotNull(ed.CustomerError);
        ed.SelectedCustomer = ed.Customers.Single(c => c.Id == "c");
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.NotNull(ed.ModeError);
        ed.SaleCash = true;
        ed.PriceText = "45";
        await ed.SaveCommand.ExecuteAsync(null);
        Assert.Equal(0, t.App.AccountOf("c").Balance);
        var next = new TransactionEditorViewModel(t.App, TransactionType.Sell, "p", null, strictSale: true);
        Assert.Equal("50", next.PriceText);
        next.SelectedCustomer = next.Customers.Single(c => c.Id == "c");
        next.SaleDebt = true;
        next.QtyText = "3";
        await next.SaveCommand.ExecuteAsync(null);
        Assert.Equal(150, t.App.AccountOf("c").Balance);
    }
}
