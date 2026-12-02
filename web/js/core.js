/*
 * core.js — منطق المخزن (بدون أي اعتماد على الواجهة أو المنصة).
 * يعمل في المتصفح / أندرويد WebView / ويندوز WebView2 / Node (للاختبارات).
 *
 * نموذج البيانات (جاهز للمزامنة):
 *   db = { version, deviceId, settings{shopName,currency,updatedAt},
 *          products[], transactions[] }
 *   كل سجل: id (UUID) + updatedAt (ms) + deleted (حذف ناعم "tombstone")
 *   الدمج بين جهازين = لكل id يفوز الأحدث updatedAt  (Last-Write-Wins).
 */
(function (root, factory) {
  if (typeof module === 'object' && module.exports) module.exports = factory();
  else root.BakirCore = factory();
})(typeof self !== 'undefined' ? self : this, function () {
  'use strict';

  var DB_VERSION = 1;

  /* ---------- أدوات عامة ---------- */
  function uuid() {
    if (typeof crypto !== 'undefined' && crypto.randomUUID) return crypto.randomUUID();
    return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, function (c) {
      var r = (Math.random() * 16) | 0;
      return (c === 'x' ? r : (r & 3) | 8).toString(16);
    });
  }

  function now() { return Date.now(); }

  function todayStr() {
    var d = new Date();
    return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate());
  }
  function pad(n) { return n < 10 ? '0' + n : '' + n; }

  /* تحويل نص رقمي (يقبل الأرقام العربية والفواصل) إلى رقم */
  function parseNum(v) {
    if (typeof v === 'number') return isFinite(v) ? v : 0;
    if (v == null) return 0;
    var s = String(v)
      .replace(/[٠-٩]/g, function (d) { return String(d.charCodeAt(0) - 0x0660); })
      .replace(/[۰-۹]/g, function (d) { return String(d.charCodeAt(0) - 0x06f0); })
      .replace(/[٬,\s]/g, '')
      .replace(/٫/g, '.');
    var n = parseFloat(s);
    return isFinite(n) ? n : 0;
  }

  function r2(n) { return Math.round((n + Number.EPSILON) * 100) / 100; }

  /* تنسيق الأرقام: فواصل آلاف وأرقام لاتينية كما في ملف الإكسل */
  function fmt(n, maxFrac) {
    if (n == null || typeof n !== 'number' || !isFinite(n)) return '-';
    var v = r2(n);
    if (v === 0) v = 0; // يمنع "-0"
    return v.toLocaleString('en-US', { maximumFractionDigits: maxFrac == null ? 2 : maxFrac });
  }

  /* ---------- بنية قاعدة البيانات ---------- */
  function emptyDb(deviceId) {
    return {
      version: DB_VERSION,
      deviceId: deviceId || uuid(),
      settings: { shopName: 'المخزن', currency: 'IQD', updatedAt: 0 },
      products: [],
      transactions: []
    };
  }

  /* يضمن سلامة الشكل ويحوّل الأنواع (يُستعمل عند التحميل والاستيراد) */
  function normalize(raw, deviceId) {
    var db = emptyDb(deviceId);
    if (!raw || typeof raw !== 'object') return db;
    if (raw.deviceId && typeof raw.deviceId === 'string') db.deviceId = raw.deviceId;
    if (raw.settings && typeof raw.settings === 'object') {
      db.settings.shopName = String(raw.settings.shopName || db.settings.shopName);
      db.settings.currency = String(raw.settings.currency || db.settings.currency);
      db.settings.updatedAt = parseNum(raw.settings.updatedAt);
    }
    db.products = (Array.isArray(raw.products) ? raw.products : [])
      .filter(function (p) { return p && typeof p === 'object' && p.id; })
      .map(function (p) {
        return {
          id: String(p.id),
          name: String(p.name || '').trim() || 'بدون اسم',
          unit: String(p.unit || 'قطعة'),
          perPallet: Math.max(0, parseNum(p.perPallet)),
          buyPrice: Math.max(0, parseNum(p.buyPrice)),
          sellPrice: Math.max(0, parseNum(p.sellPrice)),
          minStock: Math.max(0, parseNum(p.minStock)),
          color: String(p.color || '#0f766e'),
          updatedAt: parseNum(p.updatedAt),
          deleted: !!p.deleted
        };
      });
    db.transactions = (Array.isArray(raw.transactions) ? raw.transactions : [])
      .filter(function (t) { return t && typeof t === 'object' && t.id && t.productId; })
      .map(function (t) {
        return {
          id: String(t.id),
          type: t.type === 'sell' ? 'sell' : 'buy',
          productId: String(t.productId),
          qty: Math.max(0, parseNum(t.qty)),
          price: Math.max(0, parseNum(t.price)),
          date: String(t.date || todayStr()).slice(0, 10),
          party: String(t.party || ''),
          note: String(t.note || ''),
          updatedAt: parseNum(t.updatedAt),
          deleted: !!t.deleted
        };
      });
    return db;
  }

  /* ---------- الحسابات ---------- */
  /*
   * لكل صنف:
   *  boughtQty/boughtTotal  = مجموع كل حركات الشراء
   *  soldQty/soldTotal      = مجموع كل حركات البيع (أسعار مختلفة مسموحة)
   *  avgBuy                 = متوسط سعر الشراء المرجّح
   *  available              = المشترى − المباع
   *  pallets                = المتوفر ÷ عدد القطع في الباليتة
   *  balance                = المبيعات − الشراء   (هذا هو عمود "الربح" في ملف الإكسل)
   *  profit                 = الربح الفعلي = المبيعات − (المباع × متوسط الشراء)
   *  stockValue             = المتوفر × متوسط الشراء
   */
  function compute(db) {
    var map = {};
    var rows = [];
    db.products.forEach(function (p) {
      if (p.deleted) return;
      var r = {
        product: p, id: p.id,
        boughtQty: 0, boughtTotal: 0, soldQty: 0, soldTotal: 0,
        buyCount: 0, sellCount: 0
      };
      map[p.id] = r;
      rows.push(r);
    });

    db.transactions.forEach(function (t) {
      if (t.deleted) return;
      var r = map[t.productId];
      if (!r) return;
      var total = t.qty * t.price;
      if (t.type === 'buy') { r.boughtQty += t.qty; r.boughtTotal += total; r.buyCount++; }
      else { r.soldQty += t.qty; r.soldTotal += total; r.sellCount++; }
    });

    var totals = {
      boughtTotal: 0, soldTotal: 0, balance: 0, profit: 0, stockValue: 0,
      productCount: rows.length, lowCount: 0, outCount: 0
    };

    rows.forEach(function (r) {
      var p = r.product;
      r.avgBuy = r.boughtQty > 0 ? r.boughtTotal / r.boughtQty : p.buyPrice;
      r.avgSell = r.soldQty > 0 ? r.soldTotal / r.soldQty : p.sellPrice;
      r.available = r2(r.boughtQty - r.soldQty);
      r.pallets = p.perPallet > 0 ? r.available / p.perPallet : null;
      r.balance = r.soldTotal - r.boughtTotal;
      r.profit = r.soldTotal - r.soldQty * r.avgBuy;
      r.stockValue = Math.max(0, r.available) * r.avgBuy;
      if (r.boughtQty === 0 && r.soldQty === 0) r.status = 'none';
      else if (r.available < 0) r.status = 'negative';
      else if (r.available === 0) r.status = 'out';
      else if (p.minStock > 0 && r.available <= p.minStock) r.status = 'low';
      else r.status = 'ok';
      if (r.status === 'low') totals.lowCount++;
      if (r.status === 'out') totals.outCount++;
      totals.boughtTotal += r.boughtTotal;
      totals.soldTotal += r.soldTotal;
      totals.balance += r.balance;
      totals.profit += r.profit;
      totals.stockValue += r.stockValue;
    });

    ['boughtTotal', 'soldTotal', 'balance', 'profit', 'stockValue'].forEach(function (k) {
      totals[k] = r2(totals[k]);
    });
    return { rows: rows, byId: map, totals: totals };
  }

  /* الكمية المتوفرة لصنف مع استثناء حركة (عند التعديل) */
  function availableFor(db, productId, excludeTxId) {
    var q = 0;
    db.transactions.forEach(function (t) {
      if (t.deleted || t.productId !== productId || t.id === excludeTxId) return;
      q += t.type === 'buy' ? t.qty : -t.qty;
    });
    return r2(q);
  }

  /* آخر سعر مستعمل لصنف ونوع حركة */
  function lastPrice(db, productId, type) {
    var best = null;
    db.transactions.forEach(function (t) {
      if (t.deleted || t.productId !== productId || t.type !== type) return;
      if (!best || t.updatedAt >= best.updatedAt) best = t;
    });
    return best ? best.price : null;
  }

  /* ---------- الدمج (أساس المزامنة) ---------- */
  function mergeList(localList, remoteList, stats) {
    var byId = {};
    localList.forEach(function (x) { byId[x.id] = x; });
    remoteList.forEach(function (x) {
      var cur = byId[x.id];
      if (!cur) { byId[x.id] = x; stats.added++; }
      else if (x.updatedAt > cur.updatedAt) { byId[x.id] = x; stats.updated++; }
    });
    return Object.keys(byId).map(function (k) { return byId[k]; });
  }

  /* يدمج remote داخل local ويُرجع { db, stats } — لا يغيّر المدخلات */
  function mergeDb(local, remote) {
    var stats = { added: 0, updated: 0 };
    var l = normalize(local, local && local.deviceId);
    var r = normalize(remote);
    var out = emptyDb(l.deviceId);
    out.settings = r.settings.updatedAt > l.settings.updatedAt ? r.settings : l.settings;
    out.products = mergeList(l.products, r.products, stats);
    out.transactions = mergeList(l.transactions, r.transactions, stats);
    return { db: out, stats: stats };
  }

  /* ---------- CSV (يفتح في الإكسل) ---------- */
  function csvCell(v) {
    var s = v == null ? '' : String(v);
    return /[",\n\r]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s;
  }
  function toCsv(header, rows) {
    return [header].concat(rows).map(function (r) { return r.map(csvCell).join(','); }).join('\r\n');
  }

  function inventoryCsv(db) {
    var c = compute(db);
    var header = ['المنتج', 'الكمية المشتراة', 'متوسط سعر الشراء', 'سعر الشراء الكلي',
      'الكمية المباعة', 'متوسط سعر البيع', 'سعر البيع الكلي', 'الكمية المتوفرة',
      'عدد الباليتات', 'الرصيد (مبيعات - شراء)', 'الربح الفعلي', 'قيمة المخزون'];
    var rows = c.rows.map(function (r) {
      return [r.product.name, r.boughtQty, r2(r.avgBuy), r2(r.boughtTotal), r.soldQty, r2(r.avgSell),
        r2(r.soldTotal), r.available, r.pallets == null ? '' : r2(r.pallets), r2(r.balance), r2(r.profit), r2(r.stockValue)];
    });
    rows.push(['المجموع', '', '', c.totals.boughtTotal, '', '', c.totals.soldTotal, '', '',
      c.totals.balance, c.totals.profit, c.totals.stockValue]);
    return toCsv(header, rows);
  }

  function transactionsCsv(db) {
    var names = {};
    db.products.forEach(function (p) { names[p.id] = p.name; });
    var header = ['التاريخ', 'النوع', 'المنتج', 'الكمية', 'السعر', 'الإجمالي', 'الطرف (مورد/زبون)', 'ملاحظة'];
    var list = db.transactions.filter(function (t) { return !t.deleted; })
      .sort(function (a, b) { return a.date < b.date ? -1 : a.date > b.date ? 1 : a.updatedAt - b.updatedAt; });
    return toCsv(header, list.map(function (t) {
      return [t.date, t.type === 'buy' ? 'شراء' : 'بيع', names[t.productId] || '?', t.qty, t.price,
        r2(t.qty * t.price), t.party, t.note];
    }));
  }

  return {
    DB_VERSION: DB_VERSION,
    uuid: uuid, now: now, todayStr: todayStr, parseNum: parseNum, r2: r2, fmt: fmt,
    emptyDb: emptyDb, normalize: normalize, compute: compute,
    availableFor: availableFor, lastPrice: lastPrice,
    mergeDb: mergeDb, toCsv: toCsv, inventoryCsv: inventoryCsv, transactionsCsv: transactionsCsv
  };
});
