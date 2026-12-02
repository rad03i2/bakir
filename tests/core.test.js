// تشغيل:  node --test tests/
const test = require('node:test');
const assert = require('node:assert/strict');
const Core = require('../web/js/core.js');
const Demo = require('../web/js/demo.js');

function demoDb() {
  const db = Core.emptyDb('dev-A');
  const d = Demo.build();
  db.products = d.products;
  db.transactions = d.transactions;
  return db;
}

test('إجماليات ملف الإكسل: الشراء والمبيعات', () => {
  const c = Core.compute(demoDb());
  assert.equal(c.totals.boughtTotal, 5160720); // نفس خلية المجموع في الإكسل
  assert.equal(c.totals.soldTotal, 2229925);   // نفس خلية المجموع في الإكسل
});

test('بطل 420ml: كل حركات البيع الثلاث محسوبة (خطأ الإكسل مصحّح)', () => {
  const c = Core.compute(demoDb());
  const r = Object.values(c.byId).find((x) => x.product.name === 'بطل 420ml');
  assert.equal(r.soldQty, 1115);
  assert.equal(r.available, 2845);               // الإكسل يعرض 3605 (خطأ)
  assert.equal(r.balance, -2182505);             // الإكسل يعرض -2,871,305 (خطأ)
  assert.equal(Core.r2(r.pallets), 12.93);
});

test('الرصيد الإجمالي والربح الفعلي وقيمة المخزون', () => {
  const c = Core.compute(demoDb());
  assert.equal(c.totals.balance, -2930795);
  assert.equal(c.totals.profit, 305305);
  assert.equal(c.totals.stockValue, 3236100);
  // الرصيد + قيمة المخزون = الربح الفعلي
  assert.equal(c.totals.balance + c.totals.stockValue, c.totals.profit);
});

test('الأصناف الأخرى تطابق الإكسل (الباليتات والرصيد)', () => {
  const c = Core.compute(demoDb());
  const by = (n) => Object.values(c.byId).find((x) => x.product.name === n);
  assert.equal(by('بطل 500ml').balance, -156450);
  assert.equal(Core.r2(by('بطل 500ml').pallets), 1.05);
  assert.equal(by('بطل 1.5L سولاف').balance, -80620);
  assert.equal(by('كاسة سولاف').balance, -51120);
  assert.equal(by('دبة 15L').balance, -159800);
  assert.equal(by('كولا').balance, 17500);
  assert.equal(by('كاسة الضيف').balance, 110950);
  assert.equal(by('كاسة الاين').balance, -428750);
  assert.equal(Core.r2(by('كاسة الاين').pallets), 3.61);
});

test('حالات المخزون', () => {
  const c = Core.compute(demoDb());
  const by = (n) => Object.values(c.byId).find((x) => x.product.name === n);
  assert.equal(by('كولا').status, 'out');
  assert.equal(by('بطل 330ml').status, 'none');
  assert.equal(by('بطل 1.5L سولاف').status, 'ok');
});

test('availableFor يستثني الحركة المعدّلة', () => {
  const db = demoDb();
  const p = db.products.find((x) => x.name === 'كولا');
  assert.equal(Core.availableFor(db, p.id), 0);
  const sale = db.transactions.find((t) => t.productId === p.id && t.type === 'sell');
  assert.equal(Core.availableFor(db, p.id, sale.id), 35);
});

test('الحذف الناعم يخرج الحركة من الحساب', () => {
  const db = demoDb();
  const p = db.products.find((x) => x.name === 'كولا');
  db.transactions.find((t) => t.productId === p.id && t.type === 'sell').deleted = true;
  const r = Core.compute(db).byId[p.id];
  assert.equal(r.available, 35);
});

test('parseNum يقبل الأرقام العربية والفواصل', () => {
  assert.equal(Core.parseNum('١٢٣٤'), 1234);
  assert.equal(Core.parseNum('1,234.5'), 1234.5);
  assert.equal(Core.parseNum('١٬٢٣٤٫٥'), 1234.5);
  assert.equal(Core.parseNum('abc'), 0);
});

test('fmt: فواصل آلاف ولا "-0"', () => {
  assert.equal(Core.fmt(1234567), '1,234,567');
  assert.equal(Core.fmt(-156450), '-156,450');
  assert.equal(Core.fmt(-0.001), '0');
  assert.equal(Core.fmt(null), '-');
});

test('الدمج: يضيف الجديد ويأخذ الأحدث ويحفظ الحذف', () => {
  const a = demoDb();
  const b = JSON.parse(JSON.stringify(a));
  b.deviceId = 'dev-B';

  // الجهاز B: يعدّل سعراً، يحذف حركة، ويضيف حركة جديدة
  const tx1 = b.transactions[1];
  tx1.price = 999; tx1.updatedAt = Core.now() + 1000;
  const tx2 = b.transactions[2];
  tx2.deleted = true; tx2.updatedAt = Core.now() + 1000;
  b.transactions.push({ id: 'new-1', type: 'buy', productId: b.products[0].id, qty: 10, price: 800,
    date: '2026-12-01', party: '', note: '', updatedAt: Core.now() + 1000, deleted: false });

  const { db, stats } = Core.mergeDb(a, b);
  assert.equal(db.deviceId, 'dev-A');                    // يبقى معرّف الجهاز المحلي
  assert.equal(stats.added, 1);
  assert.equal(stats.updated, 2);
  assert.equal(db.transactions.find((t) => t.id === tx1.id).price, 999);
  assert.equal(db.transactions.find((t) => t.id === tx2.id).deleted, true);

  // الدمج متماثل (idempotent): إعادته لا تغيّر شيئاً
  const again = Core.mergeDb(db, b);
  assert.equal(again.stats.added + again.stats.updated, 0);
  // الجهاز الأقدم لا يطغى على الأحدث
  const rev = Core.mergeDb(b, a);
  assert.equal(rev.db.transactions.find((t) => t.id === tx1.id).price, 999);
});

test('normalize يتحمل بيانات تالفة', () => {
  assert.deepEqual(Core.normalize(null, 'x').products, []);
  const db = Core.normalize({ products: [{ id: 'p', name: ' ', buyPrice: '5' }, null, {}], transactions: [{ id: 't' }] }, 'x');
  assert.equal(db.products.length, 1);
  assert.equal(db.products[0].buyPrice, 5);
  assert.equal(db.transactions.length, 0);
});

test('CSV: ترويسة عربية وتهريب الفواصل والاقتباس', () => {
  const csv = Core.toCsv(['a', 'b'], [['x,y', 'say "hi"']]);
  assert.equal(csv, 'a,b\r\n"x,y","say ""hi"""');
  const inv = Core.inventoryCsv(demoDb());
  assert.match(inv, /^المنتج,/);
  assert.match(inv, /المجموع/);
});
