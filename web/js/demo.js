/*
 * demo.js — بيانات تجريبية مأخوذة من نموذج الإكسل الذي أرسله العميل.
 * الغرض: تجربة البرنامج والتحقق من الحسابات. التواريخ تجريبية.
 * يعمل أيضاً داخل Node (للاختبارات).
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory(require('./core.js'));
  else root.BakirDemo = factory(root.BakirCore);
})(typeof self !== 'undefined' ? self : this, function (Core) {
  'use strict';

  // [الاسم, عدد القطع بالباليتة, سعر الشراء, سعر البيع, اللون, حد التنبيه]
  var PRODUCTS = [
    ['بطل 500ml', 200, 833, 935, '#38bdf8', 50],
    ['بطل 420ml', 220, 808, 925, '#facc15', 200],
    ['بطل 330ml', 0, 1598, 1950, '#94a3b8', 0],
    ['بطل 1.5L سولاف', 140, 933, 1250, '#fb923c', 30],
    ['كاسة سولاف', 90, 1568, 2000, '#86efac', 20],
    ['دبة 15L', 50, 1598, 2125, '#cbd5e1', 0],
    ['كولا', 0, 8000, 8500, '#3b82f6', 0],
    ['كاسة ضفاف 2', 0, 1550, 1750, '#ea580c', 0],
    ['كاسة الضيف', 0, 1400, 1750, '#22c55e', 0],
    ['كاسة الاين', 90, 1350, 1750, '#ef4444', 0]
  ];

  // [اسم الصنف, نوع, كمية, سعر]
  var TX = [
    ['بطل 500ml', 'buy', 400, 833], ['بطل 500ml', 'sell', 100, 935], ['بطل 500ml', 'sell', 90, 925],
    ['بطل 420ml', 'buy', 3960, 808], ['بطل 420ml', 'sell', 355, 925], ['بطل 420ml', 'sell', 320, 915], ['بطل 420ml', 'sell', 440, 900],
    ['بطل 1.5L سولاف', 'buy', 140, 933], ['بطل 1.5L سولاف', 'sell', 40, 1250],
    ['كاسة سولاف', 'buy', 90, 1568], ['كاسة سولاف', 'sell', 45, 2000],
    ['دبة 15L', 'buy', 100, 1598],
    ['كولا', 'buy', 35, 8000], ['كولا', 'sell', 35, 8500],
    ['كاسة الضيف', 'buy', 317, 1400], ['كاسة الضيف', 'sell', 317, 1750],
    ['كاسة الاين', 'buy', 350, 1350], ['كاسة الاين', 'sell', 25, 1750]
  ];

  /* يُرجع { products, transactions } جاهزة للإضافة إلى db */
  function build() {
    var t0 = Core.now();
    var ids = {};
    var products = PRODUCTS.map(function (p) {
      var id = Core.uuid();
      ids[p[0]] = id;
      return {
        id: id, name: p[0], unit: 'قطعة', perPallet: p[1], buyPrice: p[2], sellPrice: p[3],
        color: p[4], minStock: p[5], updatedAt: t0, deleted: false
      };
    });
    var transactions = TX.map(function (t, i) {
      return {
        id: Core.uuid(), type: t[1], productId: ids[t[0]], qty: t[2], price: t[3],
        date: t[1] === 'buy' ? '2026-11-01' : '2026-11-' + (10 + (i % 15)),
        party: t[1] === 'buy' ? 'مورد تجريبي' : 'زبون تجريبي', note: '', updatedAt: t0 + i, deleted: false
      };
    });
    return { products: products, transactions: transactions };
  }

  return { build: build };
});
