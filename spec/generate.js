// يولّد spec/vectors.json من المنطق المرجعي (web/js/core.js).
// كل من C# و Kotlin يُختبران على نفس هذه المتجهات، فيحسبان نفس الأرقام تماماً.
// تشغيل:  node spec/generate.js
const fs = require('fs');
const path = require('path');
const Core = require('../legacy/web/js/core.js');
const Demo = require('../legacy/web/js/demo.js');

const T0 = 1700000000000;
const r2 = (n) => Core.r2(n);

function demoDb() {
  const d = Demo.build();
  const idMap = {};
  const products = d.products.map((p, i) => { idMap[p.id] = 'p-' + (i + 1); return { ...p, id: 'p-' + (i + 1), updatedAt: T0 }; });
  const transactions = d.transactions.map((t, i) => ({ ...t, id: 't-' + (i + 1), productId: idMap[t.productId], updatedAt: T0 + i }));
  return { version: 1, deviceId: 'device-A', settings: { shopName: 'المخزن', currency: 'IQD', updatedAt: 0 }, products, transactions };
}

const P = (id, name, o = {}) => ({ id, name, unit: 'قطعة', perPallet: 0, buyPrice: 0, sellPrice: 0, minStock: 0, color: '#0f766e', updatedAt: T0, deleted: false, ...o });
const X = (id, type, productId, qty, price, o = {}) => ({ id, type, productId, qty, price, date: '2026-11-01', party: '', note: '', updatedAt: T0, deleted: false, ...o });

function edgeDb() {
  return {
    version: 1, deviceId: 'device-E', settings: { shopName: 'حالات حدّية', currency: 'IQD', updatedAt: 0 },
    products: [
      P('low', 'قارب النفاد', { minStock: 10, perPallet: 20, buyPrice: 100, sellPrice: 150 }),
      P('neg', 'كمية سالبة', { buyPrice: 10, sellPrice: 12 }),
      P('none', 'بدون حركة', { buyPrice: 500, sellPrice: 700 }),
      P('gone', 'صنف محذوف', { deleted: true }),
      P('kg', 'كغم عشري', { unit: 'كغم', perPallet: 40, buyPrice: 3000, sellPrice: 4000 }),
      P('out', 'نفد', { buyPrice: 5, sellPrice: 9 })
    ],
    transactions: [
      X('l1', 'buy', 'low', 100, 100), X('l2', 'sell', 'low', 95, 150),
      X('n1', 'buy', 'neg', 5, 10), X('n2', 'sell', 'neg', 8, 12),
      X('g1', 'buy', 'gone', 10, 10),
      X('k1', 'buy', 'kg', 12.5, 3000.75), X('k2', 'sell', 'kg', 2.25, 4000),
      X('o1', 'buy', 'out', 10, 5), X('o2', 'sell', 'out', 10, 9),
      X('d1', 'sell', 'out', 3, 9, { deleted: true }),
      X('m1', 'buy', 'missing-product', 1, 1)
    ]
  };
}

function expectedCompute(db) {
  const c = Core.compute(db);
  return {
    rows: c.rows.map((r) => ({
      id: r.id, boughtQty: r2(r.boughtQty), boughtTotal: r2(r.boughtTotal), soldQty: r2(r.soldQty), soldTotal: r2(r.soldTotal),
      avgBuy: r2(r.avgBuy), avgSell: r2(r.avgSell), available: r2(r.available),
      pallets: r.pallets == null ? null : r2(r.pallets), balance: r2(r.balance), profit: r2(r.profit),
      stockValue: r2(r.stockValue), status: r.status
    })),
    totals: { ...c.totals }
  };
}

function mergeCase(name, local, remote) {
  const res = Core.mergeDb(local, remote);
  const norm = (list, extra) => list.map((x) => ({ id: x.id, updatedAt: x.updatedAt, deleted: x.deleted, ...extra(x) })).sort((a, b) => a.id.localeCompare(b.id));
  return {
    name, local, remote,
    expected: {
      added: res.stats.added, updated: res.stats.updated, deviceId: res.db.deviceId,
      settings: res.db.settings,
      products: norm(res.db.products, (p) => ({ name: p.name })),
      transactions: norm(res.db.transactions, (t) => ({ price: t.price, qty: t.qty }))
    }
  };
}

function mergeCases() {
  const base = demoDb();
  const clone = (o) => JSON.parse(JSON.stringify(o));
  const later = T0 + 1e6;

  const remote1 = clone(base); remote1.deviceId = 'device-B';
  remote1.transactions[1].price = 999; remote1.transactions[1].updatedAt = later;
  remote1.transactions[2].deleted = true; remote1.transactions[2].updatedAt = later;
  remote1.transactions.push(X('new-1', 'buy', 'p-1', 10, 800, { date: '2026-12-01', updatedAt: later }));

  const remote2 = clone(base); remote2.transactions[0].price = 1; // نفس updatedAt: يبقى المحلي

  const remote3 = clone(base); remote3.settings = { shopName: 'اسم جديد', currency: 'USD', updatedAt: later };
  remote3.products.push(P('p-new', 'صنف من جهاز آخر', { updatedAt: later }));

  const older = clone(base); older.transactions[0].price = 7; older.transactions[0].updatedAt = T0 - 5; // أقدم: لا يغلب

  return [
    mergeCase('add-update-tombstone', base, remote1),
    mergeCase('tie-keeps-local', base, remote2),
    mergeCase('settings-and-new-product', base, remote3),
    mergeCase('older-remote-ignored', base, older),
    mergeCase('empty-local', { version: 1, deviceId: 'device-Z', settings: { shopName: 'المخزن', currency: 'IQD', updatedAt: 0 }, products: [], transactions: [] }, base)
  ];
}


// ---------------------------------------------------------------- الزبائن والديون (0.4)
const C = (id, name, o = {}) => ({ id, name, phone: '', phone2: '', address: '', area: '', category: '', notes: '', openingBalance: 0, openingDate: null, creditLimit: 0, paymentTermDays: 0, remindersEnabled: true, updatedAt: T0, deleted: false, ...o });
const S = (id, cid, qty, price, date, paid, o = {}) => ({ ...X(id, 'sell', 'pr', qty, price, { date, customerId: cid, ...o }), paidAmount: paid });
const Y = (id, cid, amount, kind, date, o = {}) => ({ id, customerId: cid, amount, kind, method: 'cash', date, note: '', receiptNo: '', updatedAt: T0, deleted: false, ...o });
const baseDb = (customers, transactions, payments, trucks = []) => ({
  version: 2, deviceId: 'device-D', settings: { shopName: 'محل الاختبار', updatedAt: 0 },
  products: [P('pr', 'ماء 0.5', { unit: 'كرتون', buyPrice: 500, sellPrice: 1000 })],
  transactions, customers, payments, trucks, messages: []
});
const AS_OF = '2026-12-03';

const debtCases = [
  { name: 'simple', db: baseDb(
      [C('a', 'زبون أ', { openingBalance: 5000, openingDate: '2026-11-03' })],
      [S('s1', 'a', 10, 1000, '2026-12-03', 4000)], [Y('y1', 'a', 2000, 'payment', '2026-12-03')]) },
  { name: 'fifo-consumes-opening', db: baseDb(
      [C('a', 'زبون أ', { openingBalance: 5000, openingDate: '2026-11-01', paymentTermDays: 10 })],
      [S('s1', 'a', 12, 1000, '2026-11-20', 6000)], [Y('y1', 'a', 5500, 'payment', '2026-11-25')]) },
  { name: 'discount-and-charge', db: baseDb(
      [C('a', 'زبون أ', { openingBalance: 1000, openingDate: '2026-10-01' })],
      [S('s1', 'a', 3, 700, '2026-10-15', 0)],
      [Y('y1', 'a', 300, 'discount', '2026-10-20'), Y('y2', 'a', 400, 'charge', '2026-11-05'), Y('y3', 'a', 2500, 'payment', '2026-11-10')]) },
  { name: 'overpaid', db: baseDb(
      [C('a', 'زبون أ', { openingBalance: 1000, openingDate: '2026-10-01' })], [],
      [Y('y1', 'a', 1500, 'payment', '2026-11-10')]) },
  { name: 'walk-in-deleted-and-paid-in-full', db: baseDb(
      [C('a', 'زبون أ'), C('b', 'زبون محذوف', { deleted: true, openingBalance: 99, openingDate: '2026-01-01' })],
      [S('s1', 'a', 4, 250, '2026-11-30', null), X('w1', 'sell', 'pr', 5, 1000, { date: '2026-11-30' }),
       S('s2', 'a', 2, 500, '2026-12-01', 0, { deleted: true })],
      [Y('y1', 'a', 100, 'payment', '2026-12-02', { deleted: true })]) },
  { name: 'nothing', db: baseDb([C('a', 'زبون فارغ')], [], []) },
  { name: 'rounding', db: baseDb(
      [C('a', 'زبون أ')],
      [S('s1', 'a', 2.5, 333.33, '2026-11-20', 100.1), S('s2', 'a', 3, 0.335, '2026-11-21', 0)], []) },
  { name: 'within-term', db: baseDb(
      [C('a', 'زبون أ', { paymentTermDays: 30 })],
      [S('s1', 'a', 1, 1000, '2026-11-20', 0), S('s2', 'a', 1, 1000, '2026-11-01', 0)], []) },
  { name: 'two-customers', db: baseDb(
      [C('a', 'زبون أ', { openingBalance: 800, openingDate: '2026-09-01', paymentTermDays: 7 }), C('b', 'زبون ب', { paymentTermDays: 14 })],
      [S('s1', 'b', 2, 1000, '2026-11-01', 500), S('s2', 'a', 1, 1000, '2026-11-02', 1000)],
      [Y('y1', 'b', 600, 'payment', '2026-11-15'), Y('y2', 'a', 800, 'payment', '2026-11-16')]) },
].map((c) => ({
  name: c.name, db: c.db, asOf: AS_OF,
  expected: c.db.customers.filter((x) => !x.deleted).map((cu) => {
    const a = Core.customerAccount(c.db, cu, AS_OF);
    return { ...a, statement: Core.customerStatement(c.db, cu) };
  })
}));

const phoneCases = [
  '0770 123 4567', '+964 770 123 4567', '00964 770 123 4567', '9647701234567', '7701234567', '٠٧٧٠١٢٣٤٥٦٧', '۰۷۷۰۱۲۳۴۵۶۷',
  '07701234567', '0964 770 123 4567', '(0770) 123-4567', '123', '', '   ', 'abc', '+1 415 555 2671', '0750 1234567', '780 123 4567', '12345678901234567'
].map((x) => [x, Core.normalizePhone(x)]);

const moneyCases = [9000, 1234.5, 0, -1500, 0.004, 1234567.891, 1000000, 0.5, -0.5, 99.995].map((v) => [v, Core.money(v)]);

const templateCases = [
  { template: 'السلام عليكم {name}، رصيدكم {amount} {currency} لدى {shop} منذ {days} يوماً.', vars: { name: 'أحمد', amount: '9,000', currency: 'د.ع', shop: 'مخزن الماء', days: 30 } },
  { template: 'بلا متغيرات', vars: { name: 'x', amount: '1', currency: 'د.ع', shop: 's', days: 0 } },
  { template: '{name}{name} {days}', vars: { name: 'ب', amount: '1', currency: 'د.ع', shop: 's', days: 5 } }
].map((c) => ({ ...c, expected: Core.renderTemplate(c.template, c.vars) }));

const receiptCases = {
  sale: [
    { shop: 'مخزن الماء', receiptNo: 'A-0001', date: '2026-12-03', customerName: 'زبون أ', productName: 'ماء 0.5 لتر', unit: 'كرتون', qty: 10, price: 1000, total: 10000, paid: 4000, balance: 9000, footer: 'شكراً لتعاملكم', currency: 'د.ع' },
    { shop: 'مخزن الماء', receiptNo: '', date: '2026-12-03', customerName: '', productName: 'كاسات', unit: 'علبة', qty: 2.5, price: 333.33, total: 833.33, paid: 833.33, balance: null, footer: '', currency: 'د.ع' }
  ].map((i) => ({ input: i, expected: Core.saleReceiptText(i) })),
  payment: [
    { shop: 'مخزن الماء', receiptNo: 'B-0007', date: '2026-12-03', customerName: 'زبون أ', kind: 'payment', method: 'transfer', amount: 2000, note: 'دفعة أولى', balance: 7000, footer: 'شكراً لتعاملكم', currency: 'د.ع' },
    { shop: 'مخزن الماء', receiptNo: 'B-0008', date: '2026-12-04', customerName: 'زبون أ', kind: 'discount', method: 'cash', amount: 100, note: '', balance: 6900, footer: '', currency: 'د.ع' },
    { shop: 'مخزن الماء', receiptNo: '', date: '2026-12-05', customerName: 'زبون ب', kind: 'charge', method: 'cash', amount: 400.5, note: '', balance: null, footer: '', currency: 'د.ع' }
  ].map((i) => ({ input: i, expected: Core.paymentReceiptText(i) }))
};

const truckDb = baseDb([], [
  X('b1', 'buy', 'pr', 100, 500, { truckId: 'tr1' }), X('b2', 'buy', 'pr', 50.5, 480.25, { truckId: 'tr1' }),
  X('b3', 'buy', 'pr', 10, 500, { truckId: 'tr1', deleted: true }), X('b4', 'buy', 'pr', 7, 500, { truckId: 'tr2' }), X('b5', 'buy', 'pr', 9, 9)
], [], [
  { id: 'tr1', truckNo: 'T-1', plate: '123456', driverName: 'سائق', driverPhone: '', supplier: 'مورد', arrivedOn: '2026-12-01', arrivedTime: null, freightCost: 20000, otherCosts: 5000.5, note: '', updatedAt: T0, deleted: false },
  { id: 'tr2', truckNo: 'T-2', plate: '', driverName: '', driverPhone: '', supplier: '', arrivedOn: '2026-12-02', arrivedTime: '08:30', freightCost: 0, otherCosts: 0, note: '', updatedAt: T0, deleted: false },
  { id: 'tr3', truckNo: 'T-3', plate: '', driverName: '', driverPhone: '', supplier: '', arrivedOn: '2026-12-02', arrivedTime: null, freightCost: 1000, otherCosts: 0, note: '', updatedAt: T0, deleted: false }
]);
const truckCases = [{ name: 'trucks', db: truckDb, expected: truckDb.trucks.map((t) => ({ id: t.id, ...Core.truckTotals(truckDb, t) })) }];

const demo = demoDb(), edge = edgeDb();
const colaId = demo.products.find((p) => p.name === 'كولا').id;
const colaSale = demo.transactions.find((t) => t.productId === colaId && t.type === 'sell').id;

const out = {
  meta: { generatedBy: 'spec/generate.js', note: 'لا تعدّل يدوياً. أعد التوليد بعد أي تغيير في المنطق المرجعي.' },
  compute: [
    { name: 'demo', db: demo, expected: expectedCompute(demo) },
    { name: 'edge', db: edge, expected: expectedCompute(edge) }
  ],
  merge: mergeCases(),
  debts: debtCases,
  phone: phoneCases,
  money: moneyCases,
  template: templateCases,
  receipts: receiptCases,
  trucks: truckCases,
  parseNum: [['١٢٣٤', 1234], ['1,234.5', 1234.5], ['١٬٢٣٤٫٥', 1234.5], ['abc', 0], ['', 0], ['  12 ', 12], ['۱۲۳', 123], ['-5', -5]],
  fmt: [[1234567, '1,234,567'], [-156450, '-156,450'], [-0.001, '0'], [1234.5, '1,234.5'], [1234.567, '1,234.57'], [0, '0'], [2845, '2,845']],
  availableFor: [
    { db: 'demo', productId: colaId, exclude: null, expected: 0 },
    { db: 'demo', productId: colaId, exclude: colaSale, expected: 35 },
    { db: 'edge', productId: 'kg', exclude: null, expected: 10.25 }
  ],
  lastPrice: [
    { db: 'demo', productId: 'p-2', type: 'sell', expected: Core.lastPrice(demo, 'p-2', 'sell') },
    { db: 'demo', productId: 'p-2', type: 'buy', expected: 808 },
    { db: 'demo', productId: 'p-3', type: 'buy', expected: null }
  ]
};

fs.writeFileSync(path.join(__dirname, 'vectors.json'), JSON.stringify(out, null, 1), 'utf8');
console.log('vectors.json OK —', out.compute.length, 'compute،', out.merge.length, 'merge،', out.debts.length, 'debts');
