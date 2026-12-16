using Makhzan.Core.Model;

namespace Makhzan.Presentation.Tests;

public sealed class ProductCatalogTests
{
    [Theory]
    [InlineData("بطل 500ml", "water-bottle")]
    [InlineData("بطل 1.5L سولاف", "water-bottle")]
    [InlineData("دبة 15L", "water-bottle-large")]
    [InlineData("كاسة ضفاف 2", "glass-cup")]
    [InlineData("كولا 2", "local-drink")]
    [InlineData("مواد تنظيف", null)]
    public void The_icon_follows_the_product_name(string name, string? key) => Assert.Equal(key, ProductCatalog.IconKey(name));

    [Fact]
    public void Suggestions_exclude_existing_products_and_keep_the_customers_list()
    {
        Assert.Equal(11, ProductCatalog.Suggestions.Count);
        var left = ProductCatalog.Available([new Product { Id = "1", Name = "بطل 500ml" }, new Product { Id = "2", Name = "دبة 15L", Deleted = true }]);
        Assert.DoesNotContain(left, s => s.Name == "بطل 500ml");
        Assert.Contains(left, s => s.Name == "دبة 15L"); // المحذوف لا يحجب الاسم
        Assert.Equal("200", ProductCatalog.Suggestions[0].PerPalletText);
        Assert.Equal("", ProductCatalog.Suggestions.Single(s => s.Name == "كولا").PerPalletText);
    }
}

public sealed class OwnerAccessTests
{
    [Fact]
    public void Only_the_owner_manages_users()
    {
        var owner = new Makhzan.Core.Cloud.MeInfo { Role = "manager", IsOwner = true };
        var second = new Makhzan.Core.Cloud.MeInfo { Role = "manager", IsOwner = false };
        var legacy = new Makhzan.Core.Cloud.MeInfo { Role = "manager" }; // خادم قديم بلا is_owner
        var supervisor = new Makhzan.Core.Cloud.MeInfo { Role = "supervisor", IsOwner = true };
        Assert.True(new Makhzan.Core.Cloud.Access(owner).CanManageUsers);
        Assert.False(new Makhzan.Core.Cloud.Access(second).CanManageUsers);
        Assert.True(new Makhzan.Core.Cloud.Access(legacy).CanManageUsers);
        Assert.False(new Makhzan.Core.Cloud.Access(supervisor).CanManageUsers);
    }
}
