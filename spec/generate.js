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

const demo = demoDb(), edge = edgeDb();
const colaId = demo.products.find((p) => p.name === 'كولا').id;
const colaSale = demo.transactions.find((t) => t.productId === colaId && t.type === 'sell').id;

const out = {
  meta: { generatedBy: 'spec/generate.js', note: 'لا تعدّل يدوياً. أعد التوليد بعد أي تغيير في المنطق المرجعي.' },
  compute: [
    { name: 'demo', db: demo, expected: expectedCompute(demo) },
    { name: 'edge', db: edge, expected: expectedCompute(edge) }
  ],
  csv: [
    { db: 'demo', inventory: Core.inventoryCsv(demo), transactions: Core.transactionsCsv(demo) },
    { db: 'edge', inventory: Core.inventoryCsv(edge), transactions: Core.transactionsCsv(edge) }
  ],
  merge: mergeCases(),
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
console.log('vectors.json OK —', out.compute.length, 'compute،', out.merge.length, 'merge');
