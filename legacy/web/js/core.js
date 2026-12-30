/*
 * core.js — منطق المخزن (بدون أي اعتماد على الواجهة أو المنصة).
 * يعمل في المتصفح / أندرويد WebView / ويندوز WebView2 / Node (للاختبارات).
 *
 * نموذج البيانات (جاهز للمزامنة):
 *   db = { version, deviceId, settings{shopName,currency,updatedAt},
 *          products[], transactions[], customers[], payments[], trucks[], messages[] }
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
      else if (r.available <= ((db.settings && db.settings.stockAlertLimit) || 10)) r.status = 'low';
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


  /* ======================================================================
   * الإصدار 0.4: الزبائن والديون والشاحنات والوصولات (المرجع لـ C# و Kotlin وSQL)
   * ====================================================================== */

  /* رقم واتساب دولي بلا + (للعراق: 0770… و 770… و +964… و 00964… ← 964770…). فارغ = غير صالح.
     مطابق لـ app.normalize_phone في Supabase. */
  function phoneDigits(p) {
    if (p == null) return '';
    var d = String(p)
      .replace(/[٠-٩]/g, function (c) { return String(c.charCodeAt(0) - 0x0660); })
      .replace(/[۰-۹]/g, function (c) { return String(c.charCodeAt(0) - 0x06f0); })
      .replace(/[^0-9]/g, '');
    return d;
  }

  function localPhone(p) {
    var n = normalizePhone(p);
    return /^9647[0-9]{9}$/.test(n) ? '0' + n.slice(3) : phoneDigits(p);
  }

  function normalizePhone(p) {
    var d = phoneDigits(p);
    if (d === '') return '';
    if (d.slice(0, 2) === '00') d = d.slice(2);
    if (d.slice(0, 4) === '9640') d = '964' + d.slice(4);
    else if (d.slice(0, 3) === '964') { /* كما هو */ }
    else if (d.slice(0, 1) === '0') d = '964' + d.slice(1);
    else if (d.slice(0, 1) === '7' && d.length === 10) d = '964' + d;
    if (d.length < 10 || d.length > 15) return '';
    return d;
  }

  function waLink(phone, text) {
    var n = normalizePhone(phone);
    if (!n) return '';
    return 'https://wa.me/' + n + '?text=' + encodeURIComponent(text || '');
  }

  /* مبلغ للعرض: صحيح بفواصل آلاف، وغير الصحيح بخانتين ثابتتين (مطابق لنص التذكير في الخادم) */
  function money(n) {
    var v = r2(n);
    if (v === 0) v = 0;
    var neg = v < 0;
    var a = Math.abs(v);
    var s = Number.isInteger(a)
      ? a.toLocaleString('en-US', { maximumFractionDigits: 0 })
      : a.toLocaleString('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    return (neg ? '-' : '') + s;
  }

  function dayNumber(ymd) {
    var m = /^(\d{4})-(\d{2})-(\d{2})/.exec(ymd || '');
    return m ? Date.UTC(+m[1], +m[2] - 1, +m[3]) / 86400000 : null;
  }
  function addDays(ymd, n) {
    var d = new Date(dayNumber(ymd) * 86400000 + n * 86400000);
    return d.getUTCFullYear() + '-' + pad(d.getUTCMonth() + 1) + '-' + pad(d.getUTCDate());
  }

  function list(db, name) { return Array.isArray(db[name]) ? db[name] : []; }

  /*
   * حساب الزبون: الرصيد = الدين السابق + باقي المبيعات الآجلة + الزيادات − التسديدات − الخصومات.
   * باقي البيع = r2(الكمية×السعر) − المدفوع (المدفوع غير المحدد = دُفع كاملاً).
   * FIFO: التسديدات والخصومات تُسدّد الأقدم أولاً (الدين السابق ثم المبيعات الآجلة والزيادات بالتاريخ).
   * أيام التأخير = max(0, asOf − (تاريخ أقدم دين غير مسدَّد + مهلة السداد)) وتكون صفراً إن لم يكن هناك رصيد.
   */
  function customerAccount(db, customer, asOf) {
    var layers = [];
    var sales = 0, paidOnSale = 0, payments = 0, discounts = 0;
    var lastSale = null, lastPay = null;
    if (customer.openingBalance > 0) {
      layers.push({ d: customer.openingDate || asOf, rk: 0, id: '', amt: customer.openingBalance });
    }
    list(db, 'transactions').forEach(function (t) {
      if (t.deleted || t.type !== 'sell' || t.customerId !== customer.id) return;
      var total = r2(t.qty * t.price);
      var paid = t.paidAmount == null ? total : t.paidAmount;
      sales += total; paidOnSale += paid;
      if (lastSale == null || t.date > lastSale) lastSale = t.date;
      if (total - paid > 0) layers.push({ d: t.date, rk: 1, id: t.id, amt: total - paid });
    });
    list(db, 'payments').forEach(function (p) {
      if (p.deleted || p.customerId !== customer.id) return;
      if (p.kind === 'charge') layers.push({ d: p.date, rk: 2, id: p.id, amt: p.amount });
      else if (p.kind === 'discount') discounts += p.amount;
      else { payments += p.amount; if (lastPay == null || p.date > lastPay) lastPay = p.date; }
    });
    var credits = payments + discounts;
    var layerTotal = layers.reduce(function (a, l) { return a + l.amt; }, 0);
    var balance = r2(layerTotal - credits);
    var oldest = null;
    if (balance > 0) {
      layers.sort(function (a, b) { return a.d < b.d ? -1 : a.d > b.d ? 1 : a.rk - b.rk || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0); });
      var cum = 0;
      for (var i = 0; i < layers.length; i++) {
        cum += layers[i].amt;
        if (cum > credits) { oldest = layers[i].d; break; }
      }
    }
    var overdue = 0;
    if (balance > 0 && oldest != null) {
      overdue = Math.max(0, dayNumber(asOf) - dayNumber(addDays(oldest, customer.paymentTermDays || 0)));
    }
    return {
      customerId: customer.id, balance: balance, totalSales: r2(sales), totalPaid: r2(paidOnSale + payments),
      totalDiscounts: r2(discounts), lastSaleDate: lastSale, lastPaymentDate: lastPay,
      oldestUnpaidDate: oldest, overdueDays: overdue
    };
  }

  /* كشف حساب الزبون: سطر لكل دين سابق/بيع/زيادة/تسديد/خصم مع الرصيد الجاري */
  function customerStatement(db, customer) {
    var rows = [];
    if (customer.openingBalance > 0) {
      rows.push({ date: customer.openingDate, rk: 0, id: '', kind: 'opening', debit: customer.openingBalance, credit: 0, total: customer.openingBalance, paid: 0 });
    }
    list(db, 'transactions').forEach(function (t) {
      if (t.deleted || t.type !== 'sell' || t.customerId !== customer.id) return;
      var total = r2(t.qty * t.price);
      var paid = t.paidAmount == null ? total : t.paidAmount;
      rows.push({ date: t.date, rk: 1, id: t.id, kind: 'sale', debit: r2(total - paid), credit: 0, total: total, paid: paid });
    });
    list(db, 'payments').forEach(function (p) {
      if (p.deleted || p.customerId !== customer.id) return;
      var isCharge = p.kind === 'charge';
      rows.push({ date: p.date, rk: isCharge ? 2 : 3, id: p.id, kind: p.kind, debit: isCharge ? p.amount : 0, credit: isCharge ? 0 : p.amount, total: p.amount, paid: 0 });
    });
    rows.sort(function (a, b) { return a.date < b.date ? -1 : a.date > b.date ? 1 : a.rk - b.rk || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0); });
    var bal = 0;
    return rows.map(function (r) {
      bal = r2(bal + r.debit - r.credit);
      return { date: r.date, kind: r.kind, id: r.id, debit: r.debit, credit: r.credit, total: r.total, paid: r.paid, balance: bal };
    });
  }

  /* إجماليات الشاحنة: بنودها حركات شراء (truckId) */
  function truckTotals(db, truck) {
    var items = 0, qty = 0, n = 0;
    list(db, 'transactions').forEach(function (t) {
      if (t.deleted || t.type !== 'buy' || t.truckId !== truck.id) return;
      items += t.qty * t.price; qty += t.qty; n++;
    });
    var extra = (truck.freightCost || 0) + (truck.otherCosts || 0);
    return { itemCount: n, totalQty: r2(qty), itemsTotal: r2(items), extraCosts: r2(extra), grandTotal: r2(items + extra) };
  }

  /*
   * تقرير التريلات: كل شاحنة (تريلة) بحسابها المستقل، كما في ملف إكسل العميل (كتلة «تاريخ التريلة من … لغاية …» لكل تريلة).
   *  - دفعات الشراء لكل صنف: كل حركات الشراء (شاحنات وغيرها) مرتّبة من الأقدم: تاريخ دخول الشاحنة (أو تاريخ الشراء إن لم تكن من شاحنة)
   *    ثم وقت دخولها ثم تاريخ الشراء ثم المعرّف.
   *  - المبيعات لكل صنف مرتّبة بالتاريخ ثم المعرّف وتستهلك الدفعات الأقدم أولاً (FIFO): فتُنسَب كل مبيعة (أو جزء منها) إلى التريلة
   *    التي خرجت منها البضاعة، وما زاد على المتوفر يُهمَل.
   *  - تاريخ انتهاء الكمية = تاريخ آخر بيع استنفد كل دفعات التريلة (وإلا null = جارية). الإغلاق اليدوي (extra.closedOn) يغلب عليه.
   *  - الرصيد = المبيعات − (الشراء + الإيجار + المصروفات)  (يقابل عمود «الربح» في الإكسل: سالب حتى تُسترجع التكلفة).
   *  - الربح الفعلي = المبيعات − تكلفة ما بيع − حصّة الإيجار والمصروفات بنسبة المباع من تكلفة الشراء.
   *  - شرائح الأسعار: كمية كل سعر بيع (مرتّبة بأول ظهور) كما في صفوف السعر المتعددة للصنف الواحد في الإكسل.
   */
  function trailerReports(db, asOf) {
    var trucks = {};
    list(db, 'trucks').forEach(function (t) { if (!t.deleted) trucks[t.id] = t; });
    var products = {}, pIndex = {};
    list(db, 'products').forEach(function (p, i) { products[p.id] = p; pIndex[p.id] = i; });
    var by = {};
    function slot(pid) { return by[pid] || (by[pid] = { lots: [], sales: [] }); }
    list(db, 'transactions').forEach(function (t) {
      if (t.deleted || !(t.qty > 0)) return;
      if (t.type === 'buy') {
        var tr = t.truckId ? trucks[t.truckId] : null;
        slot(t.productId).lots.push({
          truckId: tr ? tr.id : null, k1: tr ? tr.arrivedOn : t.date, k2: tr ? (tr.arrivedTime || '') : '', k3: t.date, id: t.id,
          qty: t.qty, price: t.price, sold: 0, allocs: []
        });
      } else if (t.type === 'sell') {
        slot(t.productId).sales.push({ id: t.id, date: t.date, qty: t.qty, price: t.price, truckId: t.truckId || null });
      }
    });
    function cmp(a, b) { return a < b ? -1 : a > b ? 1 : 0; }
    Object.keys(by).forEach(function (pid) {
      var s = by[pid];
      s.lots.sort(function (a, b) { return cmp(a.k1, b.k1) || cmp(a.k2, b.k2) || cmp(a.k3, b.k3) || cmp(a.id, b.id); });
      s.sales.sort(function (a, b) { return cmp(a.date, b.date) || cmp(a.id, b.id); });
      s.sales.filter(function(x){return !!x.truckId;}).concat(s.sales.filter(function(x){return !x.truckId;})).forEach(function (sale) {
        var rem = sale.qty;
        s.lots.forEach(function(lot){
          if (rem <= 0 || (sale.truckId && lot.truckId !== sale.truckId)) return;
          var avail = lot.qty - lot.sold;
          if (avail <= 0) return;
          var take = Math.min(rem,avail);
          lot.allocs.push({date:sale.date,qty:take,price:sale.price});
          lot.sold += take; rem -= take;
        });
      });
    });
    var reports = [];
    list(db, 'trucks').forEach(function (tr) {
      if (tr.deleted) return;
      var extra = tr.extra || {};
      var entry = tr.arrivedOn;
      var perProduct = {};
      var all = [];
      Object.keys(by).forEach(function (pid) {
        by[pid].lots.forEach(function (lot) {
          if (lot.truckId !== tr.id) return;
          (perProduct[pid] || (perProduct[pid] = [])).push(lot);
          all.push(lot);
        });
      });
      var pids = Object.keys(perProduct).sort(function (a, b) {
        var ia = pIndex[a] == null ? 1e9 : pIndex[a], ib = pIndex[b] == null ? 1e9 : pIndex[b];
        return ia - ib || cmp(a, b);
      });
      var lines = pids.map(function (pid) {
        var lots = perProduct[pid];
        var pq = 0, pt = 0, sq = 0, st = 0, sc = 0, tiers = [], tierAt = {};
        lots.forEach(function (lot) {
          pq += lot.qty; pt += lot.qty * lot.price; sq += lot.sold; sc += lot.sold * lot.price;
          lot.allocs.forEach(function (a) {
            st += a.qty * a.price;
            var k = String(a.price);
            if (tierAt[k] == null) { tierAt[k] = tiers.length; tiers.push({ price: a.price, qty: 0, total: 0 }); }
            tiers[tierAt[k]].qty += a.qty; tiers[tierAt[k]].total += a.qty * a.price;
          });
        });
        var perPallet = products[pid] ? products[pid].perPallet || 0 : 0;
        var avail = r2(pq - sq);
        return {
          productId: pid, purchasedQty: r2(pq), purchaseTotal: r2(pt), soldQty: r2(sq), salesTotal: r2(st), soldCost: r2(sc),
          availableQty: avail, pallets: perPallet > 0 ? r2(avail / perPallet) : null,
          balance: r2(r2(st) - r2(pt)), profit: r2(r2(st) - r2(sc)),
          tiers: tiers.map(function (x) { return { price: x.price, qty: r2(x.qty), total: r2(x.total) }; })
        };
      });
      var sum = function (f) { return r2(lines.reduce(function (a, l) { return a + l[f]; }, 0)); };
      var purchases = sum('purchaseTotal'), sales = sum('salesTotal'), soldCost = sum('soldCost');
      var rent = r2(tr.freightCost || 0), expenses = r2(tr.otherCosts || 0);
      var cost = r2(purchases + rent + expenses);
      var share = purchases > 0 ? r2((rent + expenses) * soldCost / purchases) : 0;
      var allSold = all.length > 0 && all.every(function (l) { return l.qty - l.sold <= 0; });
      var ended = null, first = null;
      all.forEach(function (l) {
        l.allocs.forEach(function (a) {
          if (first == null || a.date < first) first = a.date;
          if (allSold && (ended == null || a.date > ended)) ended = a.date;
        });
      });
      var closedOn = extra.closedOn || null;
      var end = closedOn || ended;
      var days = Math.max(0, dayNumber(end || asOf) - dayNumber(entry));
      reports.push({
        truckId: tr.id, entryDate: entry, purchaseDate: extra.purchasedOn || entry, closedOn: closedOn, quantityEndedOn: ended, firstSaleOn: first,
        endDate: end, isClosed: end != null, days: days, lines: lines,
        totals: {
          purchases: purchases, sales: sales, soldCost: soldCost, rent: rent, expenses: expenses, cost: cost,
          balance: r2(sales - cost), profit: r2(sales - soldCost - share), availableCost: r2(purchases - soldCost)
        }
      });
    });
    return reports;
  }

  /* قالب التذكير: {name} {amount} {currency} {shop} {days} */
  function renderTemplate(tpl, v) {
    return String(tpl)
      .split('{name}').join(v.name).split('{amount}').join(v.amount).split('{currency}').join(v.currency)
      .split('{shop}').join(v.shop).split('{days}').join(String(v.days));
  }

  var METHOD_TEXT = { cash: 'نقداً', transfer: 'تحويل', check: 'صك', other: 'أخرى' };
  var RULE = '━━━━━━━━━━';

  /* نص وصل بيع (يُرسل واتساب أو يُشارَك). المبالغ أرقام تُنسَّق بـ money. */
  function saleReceiptText(i) {
    var cur = i.currency;
    return [
      '*' + i.shop + '*',
      i.receiptNo ? 'وصل بيع رقم ' + i.receiptNo : 'وصل بيع',
      'التاريخ: ' + i.date,
      i.customerName ? 'الزبون: ' + i.customerName : '',
      RULE,
      i.productName,
      money(i.qty) + ' ' + i.unit + ' × ' + money(i.price) + ' = ' + money(i.total) + ' ' + cur,
      RULE,
      'الإجمالي: ' + money(i.total) + ' ' + cur,
      'المدفوع: ' + money(i.paid) + ' ' + cur,
      'المتبقي: ' + money(i.total - i.paid) + ' ' + cur,
      i.balance != null ? 'رصيدكم الحالي: ' + money(i.balance) + ' ' + cur : '',
      i.footer || ''
    ].filter(function (x) { return x !== ''; }).join('\n');
  }

  /* نص وصل قبض/خصم/زيادة */
  function paymentReceiptText(i) {
    var cur = i.currency;
    var title = i.kind === 'discount' ? 'وصل خصم' : i.kind === 'charge' ? 'إشعار زيادة' : 'وصل قبض';
    var label = i.kind === 'discount' ? 'مبلغ الخصم' : i.kind === 'charge' ? 'مبلغ الزيادة' : 'المبلغ المقبوض';
    return [
      '*' + i.shop + '*',
      i.receiptNo ? title + ' رقم ' + i.receiptNo : title,
      'التاريخ: ' + i.date,
      i.customerName ? 'الزبون: ' + i.customerName : '',
      RULE,
      label + ': ' + money(i.amount) + ' ' + cur,
      i.kind === 'payment' ? 'طريقة الدفع: ' + (METHOD_TEXT[i.method] || METHOD_TEXT.other) : '',
      i.note ? 'ملاحظة: ' + i.note : '',
      RULE,
      i.balance != null ? 'رصيدكم الآن: ' + money(i.balance) + ' ' + cur : '',
      i.footer || ''
    ].filter(function (x) { return x !== ''; }).join('\n');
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

  function cashReceipts(db) {
    function latest(rows) {
      const byId = new Map();
      for (const r of rows) {
        const prior = byId.get(r.id);
        if (!prior || (r.updatedAt || 0) > (prior.updatedAt || 0)) byId.set(r.id,r);
      }
      return [...byId.values()].filter(r => !r.deleted);
    }
    return latest(db.transactions).filter(t => t.type === 'sell')
      .map(t => ({date:t.date, id:t.id, source:'sale', amount:t.paidAmount == null ? r2(t.qty*t.price) : t.paidAmount}))
      .concat(latest(db.payments).filter(p => (p.kind || 'payment') === 'payment')
        .map(p => ({date:p.date,id:p.id,source:'payment',amount:p.amount}))).filter(x => x.amount > 0);
  }

  function bookingStock(stock, bookings, editing, lines) {
    var free = Object.assign(Object.create(null), stock);
    var requested = Object.create(null);
    bookings.filter(b => b.status === 'confirmed' && b.id !== editing).forEach(b =>
      b.lines.forEach(l => { free[l.productId] = Math.max(0, (free[l.productId] || 0) - l.qty); }));
    lines.forEach(l => { requested[l.productId] = (requested[l.productId] || 0) + Math.max(0, l.qty); });
    return { free, over: Object.keys(requested).filter(id => requested[id] > Math.max(free[id] || 0, 0) + 1e-10) };
  }

  return {
    DB_VERSION: DB_VERSION,
    cashReceipts: cashReceipts,
    localPhone: localPhone, bookingStock: bookingStock,
    uuid: uuid, now: now, todayStr: todayStr, parseNum: parseNum, r2: r2, fmt: fmt,
    emptyDb: emptyDb, normalize: normalize, compute: compute,
    availableFor: availableFor, lastPrice: lastPrice,
    mergeDb: mergeDb, toCsv: toCsv, inventoryCsv: inventoryCsv, transactionsCsv: transactionsCsv,
    normalizePhone: normalizePhone, waLink: waLink, money: money, customerAccount: customerAccount,
    customerStatement: customerStatement, truckTotals: truckTotals, trailerReports: trailerReports, renderTemplate: renderTemplate,
    saleReceiptText: saleReceiptText, paymentReceiptText: paymentReceiptText
  };
});
