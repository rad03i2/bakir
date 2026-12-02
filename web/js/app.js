/* app.js — واجهة المخزن (شاشات + نماذج). نص عادي بلا وحدات ES. */
(function () {
  'use strict';

  var C = window.BakirCore;
  var P = window.Platform;
  var APP_VERSION = '0.1.0';

  var state = { db: null, route: 'home', invQuery: '', txType: 'all', txProduct: '', txQuery: '', modalOpen: false };
  var COLORS = ['#38bdf8', '#3b82f6', '#8b5cf6', '#ec4899', '#ef4444', '#fb923c', '#facc15', '#86efac', '#22c55e', '#14b8a6', '#94a3b8', '#78716c'];

  /* ---------- أدوات DOM ---------- */
  var ICONS = {
    home: '<path d="M3 11l9-8 9 8"/><path d="M5 10v10h14V10"/><path d="M10 20v-6h4v6"/>',
    box: '<path d="M21 8l-9-5-9 5 9 5 9-5z"/><path d="M3 8v8l9 5 9-5V8"/><path d="M12 13v8"/>',
    swap: '<path d="M7 4L3 8l4 4"/><path d="M3 8h14"/><path d="M17 20l4-4-4-4"/><path d="M21 16H7"/>',
    tag: '<path d="M3 12V4h8l10 10-8 8L3 12z"/><circle cx="7.5" cy="8.5" r="1.2"/>',
    menu: '<path d="M4 7h16M4 12h16M4 17h16"/>',
    search: '<circle cx="11" cy="11" r="7"/><path d="M20 20l-3.5-3.5"/>',
    edit: '<path d="M4 20h4L19 9l-4-4L4 16v4z"/><path d="M13.5 6.5l4 4"/>',
    trash: '<path d="M4 7h16"/><path d="M9 7V4h6v3"/><path d="M6 7l1 13h10l1-13"/><path d="M10 11v6M14 11v6"/>',
    download: '<path d="M12 4v11"/><path d="M7 11l5 5 5-5"/><path d="M4 20h16"/>',
    upload: '<path d="M12 16V5"/><path d="M7 9l5-5 5 5"/><path d="M4 20h16"/>',
    sync: '<path d="M20 11a8 8 0 0 0-14-4L4 9"/><path d="M4 4v5h5"/><path d="M4 13a8 8 0 0 0 14 4l2-2"/><path d="M20 20v-5h-5"/>',
    plus: '<path d="M12 5v14M5 12h14"/>',
    close: '<path d="M6 6l12 12M18 6L6 18"/>'
  };
  function icon(n) { return '<svg class="i" viewBox="0 0 24 24" aria-hidden="true">' + ICONS[n] + '</svg>'; }
  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function $(sel, root) { return (root || document).querySelector(sel); }
  function num(n, d) { return '<span class="num">' + C.fmt(n, d) + '</span>'; }
  function pal(n) { return '<span class="num">' + (Math.round(n * 100) / 100).toFixed(2) + '</span>'; }
  function cls(n) { return n > 0 ? 'pos' : n < 0 ? 'neg' : ''; }
  function cur() { return state.db.settings.currency || 'IQD'; }
  function signed(n) { return '<span class="num ' + cls(n) + '">' + C.fmt(n) + '</span>'; }

  var STATUS_TEXT = { ok: 'متوفر', low: 'قارب على النفاد', out: 'نفد', negative: 'خطأ: كمية سالبة', none: 'بدون حركة' };

  /* ---------- حفظ وتحديث ---------- */
  function commit(fn) {
    fn(state.db);
    P.save(state.db);
    render();
  }
  function touch(rec) { rec.updatedAt = C.now(); return rec; }

  function toast(msg, isErr) {
    var el = document.createElement('div');
    el.className = 'toast' + (isErr ? ' err' : '');
    el.textContent = msg;
    $('#toast-root').appendChild(el);
    setTimeout(function () { el.remove(); }, isErr ? 5200 : 3200);
  }

  /* ---------- التوجيه ---------- */
  var ROUTES = [
    { id: 'home', label: 'الرئيسية', icon: 'home' },
    { id: 'inventory', label: 'المخزن', icon: 'box' },
    { id: 'transactions', label: 'الحركات', icon: 'swap' },
    { id: 'products', label: 'الأصناف', icon: 'tag' },
    { id: 'more', label: 'المزيد', icon: 'menu' }
  ];

  function readRoute() {
    var h = (location.hash || '').replace(/^#\/?/, '');
    return ROUTES.some(function (r) { return r.id === h; }) ? h : 'home';
  }

  function render() {
    if (!state.db) return;
    state.route = readRoute();
    var r = ROUTES.filter(function (x) { return x.id === state.route; })[0];
    $('#shopName').textContent = state.db.settings.shopName || 'المخزن';
    $('#pageTitle').textContent = r.label;
    $('#nav').innerHTML = ROUTES.map(function (x) {
      return '<a href="#/' + x.id + '" class="' + (x.id === state.route ? 'active' : '') + '">' + icon(x.icon) + '<span>' + x.label + '</span></a>';
    }).join('');
    var c = C.compute(state.db);
    var html = { home: viewHome, inventory: viewInventory, transactions: viewTransactions, products: viewProducts, more: viewMore }[state.route](c);
    var main = $('#main');
    var keep = state.route === 'inventory' || state.route === 'transactions';
    var focused = document.activeElement && document.activeElement.id;
    main.innerHTML = html;
    if (keep && focused && $('#' + focused)) {
      var el = $('#' + focused);
      el.focus();
      try { el.setSelectionRange(el.value.length, el.value.length); } catch (e) { /* ignore */ }
    }
  }

  /* ================= الشاشة: الرئيسية ================= */
  function emptyState(title, text, btns) {
    return '<div class="card empty"><div class="art">' + icon('box') + '</div><h3>' + title + '</h3><p class="muted">' + text + '</p><div class="btns">' + btns + '</div></div>';
  }

  function viewHome(c) {
    if (!c.rows.length) {
      return '<div class="page-head"><h1>مرحباً 👋</h1></div>' +
        emptyState('ابدأ بإضافة أصنافك', 'أضف الأصناف التي تتاجر بها (مثل: بطل 500ml، كاسة...) ثم سجّل عمليات الشراء والبيع، وسيحسب البرنامج المتوفر والباليتات والأرباح تلقائياً.',
          '<button class="btn btn-primary" data-action="new-product">' + icon('plus') + ' إضافة صنف</button>' +
          '<button class="btn" data-action="load-demo">تحميل بيانات تجريبية</button>');
    }
    var t = c.totals;
    var kpi = function (label, val, color, hint) {
      return '<div class="card kpi" style="--kc:' + color + '"><span class="label">' + label + '</span><span class="value">' + val + '<small>' + esc(cur()) + '</small></span>' + (hint ? '<span class="hint">' + hint + '</span>' : '') + '</div>';
    };
    var html = '<div class="kpis">' +
      kpi('إجمالي الشراء', num(t.boughtTotal), '#0ea5e9', 'رأس المال المصروف') +
      kpi('إجمالي المبيعات', num(t.soldTotal), '#f59e0b', 'المقبوض من البيع') +
      kpi('الرصيد', signed(t.balance), t.balance >= 0 ? '#16a34a' : '#dc2626', 'المبيعات − الشراء') +
      kpi('الربح الفعلي', signed(t.profit), t.profit >= 0 ? '#16a34a' : '#dc2626', 'على ما بِعتَه فقط') +
      kpi('قيمة المخزون', num(t.stockValue), '#8b5cf6', 'المتوفر بسعر الشراء') +
      '<div class="card kpi" style="--kc:#64748b"><span class="label">الأصناف</span><span class="value">' + num(t.productCount) + '</span><span class="hint">' +
      (t.lowCount + t.outCount ? '<span class="neg">' + (t.lowCount + t.outCount) + ' تحتاج انتباه</span>' : 'كلها بحالة جيدة') + '</span></div>' +
      '</div>';

    // تنبيهات
    var alerts = c.rows.filter(function (r) { return r.status === 'low' || r.status === 'out' || r.status === 'negative'; });
    var alertsHtml = alerts.length
      ? alerts.map(function (r) {
        return '<div class="row"><span class="dot" style="--c:' + esc(r.product.color) + '"></span><div class="grow"><div class="title">' + esc(r.product.name) + '</div>' +
          '<div class="small muted">المتوفر: ' + num(r.available) + ' ' + esc(r.product.unit) + '</div></div>' +
          '<span class="badge ' + r.status + '">' + STATUS_TEXT[r.status] + '</span></div>';
      }).join('')
      : '<p class="muted small">لا توجد تنبيهات. 👍</p>';

    // أعمدة قيمة المخزون
    var maxV = Math.max.apply(null, c.rows.map(function (r) { return r.stockValue; }).concat([1]));
    var bars = c.rows.filter(function (r) { return r.stockValue > 0; })
      .sort(function (a, b) { return b.stockValue - a.stockValue; }).slice(0, 7)
      .map(function (r) {
        return '<div class="bar-row"><span class="name">' + esc(r.product.name) + '</span><div class="bar"><i style="width:' + Math.max(2, r.stockValue / maxV * 100) + '%;--c:' + esc(r.product.color) + '"></i></div>' + num(r.stockValue) + '</div>';
      }).join('') || '<p class="muted small">لا يوجد مخزون متوفر.</p>';

    // آخر الحركات
    var recent = sortedTx().slice(0, 6).map(function (t2) { return txRow(t2, false); }).join('') || '<p class="muted small">لا توجد حركات بعد.</p>';

    return html +
      '<div class="grid-2" style="margin-top:14px">' +
      '<section class="card"><div class="section-head"><h2>تنبيهات المخزون</h2></div>' + alertsHtml + '</section>' +
      '<section class="card"><div class="section-head"><h2>قيمة المخزون حسب الصنف</h2></div><div class="bars">' + bars + '</div></section>' +
      '</div>' +
      '<section class="card" style="margin-top:14px"><div class="section-head"><h2>آخر الحركات</h2><a href="#/transactions" class="small">عرض الكل</a></div>' + recent + '</section>';
  }

  /* ================= الشاشة: المخزن ================= */
  function viewInventory(c) {
    var q = state.invQuery.trim().toLowerCase();
    var rows = c.rows.filter(function (r) { return !q || r.product.name.toLowerCase().indexOf(q) >= 0; });
    var head = '<div class="page-head"><h1>جدول المخزن</h1><div class="chips"><button class="btn btn-sm" data-action="export-inv">' + icon('download') + ' تصدير Excel</button></div></div>' +
      '<div class="toolbar"><label class="search">' + icon('search') + '<input id="invSearch" type="search" placeholder="ابحث عن صنف…" value="' + esc(state.invQuery) + '"></label></div>';
    if (!c.rows.length) {
      return head + emptyState('لا توجد أصناف', 'أضف صنفاً أولاً ثم سجّل عمليات الشراء والبيع.', '<button class="btn btn-primary" data-action="new-product">' + icon('plus') + ' إضافة صنف</button>');
    }
    var t = c.totals;
    var th = ['المنتج', 'الكمية المشتراة', 'سعر الشراء', 'سعر الشراء الكلي', 'الكمية المباعة', 'سعر البيع', 'سعر البيع الكلي', 'الكمية المتوفرة', 'عدد الباليتات',
      '<span title="المبيعات − الشراء (يقابل عمود الربح في الإكسل)">الرصيد</span>', '<span title="المبيعات − تكلفة ما بيع فقط">الربح الفعلي</span>', ''];
    var table = '<div class="table-wrap"><table class="inv"><thead><tr>' + th.map(function (h) { return '<th>' + h + '</th>'; }).join('') + '</tr></thead><tbody>' +
      rows.map(function (r) {
        var p = r.product;
        return '<tr style="--c:' + esc(p.color) + '"><td class="name" style="background:color-mix(in srgb,var(--c) 16%,transparent)"><span class="dot" style="--c:' + esc(p.color) + '"></span>' + esc(p.name) + '</td>' +
          '<td>' + num(r.boughtQty) + '</td><td>' + num(r.avgBuy) + '</td><td>' + num(r.boughtTotal) + '</td>' +
          '<td>' + num(r.soldQty) + '</td><td>' + (r.soldQty ? num(r.avgSell) : '-') + '</td><td>' + num(r.soldTotal) + '</td>' +
          '<td><span class="badge ' + r.status + '">' + num(r.available) + '</span></td>' +
          '<td>' + (r.pallets == null ? '-' : pal(r.pallets)) + '</td>' +
          '<td>' + signed(r.balance) + '</td><td>' + signed(r.profit) + '</td>' +
          '<td><button class="btn btn-sm" data-action="new-tx" data-type="buy" data-product="' + p.id + '">شراء</button> <button class="btn btn-sm" data-action="new-tx" data-type="sell" data-product="' + p.id + '">بيع</button></td></tr>';
      }).join('') +
      '<tr class="total"><td class="name">المجموع</td><td></td><td></td><td><span class="cur">' + esc(cur()) + '</span>' + num(t.boughtTotal) + '</td><td></td><td></td><td><span class="cur">' + esc(cur()) + '</span>' + num(t.soldTotal) + '</td><td></td><td></td>' +
      '<td>' + num(t.balance) + '</td><td>' + num(t.profit) + '</td><td></td></tr></tbody></table></div>';

    var cards = '<div class="inv-cards">' + rows.map(function (r) {
      var p = r.product;
      var st = function (l, v) { return '<div class="stat"><div class="l">' + l + '</div><div class="v">' + v + '</div></div>'; };
      return '<div class="card inv-card" style="--c:' + esc(p.color) + '"><div class="head"><div class="grow"><div class="title">' + esc(p.name) + '</div>' +
        '<div class="small muted">شراء ' + num(r.avgBuy) + ' · بيع ' + (r.soldQty ? num(r.avgSell) : '-') + '</div></div>' +
        '<span class="badge ' + r.status + '">' + STATUS_TEXT[r.status] + '</span></div>' +
        '<div class="stats">' + st('المتوفر', num(r.available)) + st('الباليتات', r.pallets == null ? '-' : pal(r.pallets)) + st('المباعة', num(r.soldQty)) + '</div>' +
        '<div class="stats">' + st('المشتراة', num(r.boughtQty)) + st('الرصيد', signed(r.balance)) + st('الربح الفعلي', signed(r.profit)) + '</div>' +
        '<div class="actions"><button class="btn btn-sm" data-action="new-tx" data-type="buy" data-product="' + p.id + '">+ شراء</button>' +
        '<button class="btn btn-sm" data-action="new-tx" data-type="sell" data-product="' + p.id + '">+ بيع</button></div></div>';
    }).join('') + '</div>';

    var totals = '<div class="card totals-card"><div class="tl"><span>إجمالي الشراء</span>' + num(t.boughtTotal) + '</div><div class="tl"><span>إجمالي المبيعات</span>' + num(t.soldTotal) + '</div>' +
      '<div class="tl"><span>الرصيد</span>' + num(t.balance) + '</div><div class="tl"><span>الربح الفعلي</span>' + num(t.profit) + '</div></div>';

    if (!rows.length) return head + '<div class="card empty"><p class="muted">لا نتائج مطابقة.</p></div>';
    return head + table + cards + totals;
  }

  /* ================= الشاشة: الحركات ================= */
  function sortedTx() {
    return state.db.transactions.filter(function (t) { return !t.deleted; }).sort(function (a, b) {
      return a.date < b.date ? 1 : a.date > b.date ? -1 : b.updatedAt - a.updatedAt;
    });
  }
  function productOf(id) { return state.db.products.filter(function (p) { return p.id === id; })[0]; }

  function txRow(t, withActions) {
    var p = productOf(t.productId) || { name: '(صنف محذوف)', color: '#999' };
    var total = t.qty * t.price;
    return '<div class="tx"><span class="dot" style="--c:' + esc(p.color) + '"></span>' +
      '<div class="main-line">' + esc(p.name) + '<span class="badge ' + t.type + '">' + (t.type === 'buy' ? 'شراء' : 'بيع') + '</span></div>' +
      '<div class="amount">' + num(total) + '<small>' + num(t.qty) + ' × ' + num(t.price) + '</small></div>' +
      (withActions ? '<div class="tx-actions"><button class="icon-btn" data-action="edit-tx" data-id="' + t.id + '" aria-label="تعديل">' + icon('edit') + '</button>' +
        '<button class="icon-btn danger" data-action="del-tx" data-id="' + t.id + '" aria-label="حذف">' + icon('trash') + '</button></div>' : '<span></span>') +
      '<div class="sub"><span class="num">' + esc(t.date) + '</span>' + (t.party ? ' · ' + esc(t.party) : '') + (t.note ? ' · ' + esc(t.note) : '') + '</div></div>';
  }

  function viewTransactions() {
    var q = state.txQuery.trim().toLowerCase();
    var list = sortedTx().filter(function (t) {
      if (state.txType !== 'all' && t.type !== state.txType) return false;
      if (state.txProduct && t.productId !== state.txProduct) return false;
      if (q) {
        var p = productOf(t.productId);
        var hay = ((p ? p.name : '') + ' ' + t.party + ' ' + t.note + ' ' + t.date).toLowerCase();
        if (hay.indexOf(q) < 0) return false;
      }
      return true;
    });
    var sum = list.reduce(function (a, t) { return a + t.qty * t.price; }, 0);
    var chip = function (id, label) { return '<button class="chip ' + (state.txType === id ? 'on' : '') + '" data-action="tx-filter" data-type="' + id + '">' + label + '</button>'; };
    var prodOpts = '<option value="">كل الأصناف</option>' + state.db.products.filter(function (p) { return !p.deleted; }).map(function (p) {
      return '<option value="' + p.id + '"' + (state.txProduct === p.id ? ' selected' : '') + '>' + esc(p.name) + '</option>';
    }).join('');
    return '<div class="page-head"><h1>الحركات</h1><div class="chips"><button class="btn btn-sm" data-action="export-tx">' + icon('download') + ' تصدير Excel</button>' +
      '<button class="btn btn-primary btn-sm" data-action="new-tx" data-type="buy">' + icon('plus') + ' حركة جديدة</button></div></div>' +
      '<div class="toolbar"><div class="chips">' + chip('all', 'الكل') + chip('buy', 'شراء') + chip('sell', 'بيع') + '</div>' +
      '<select id="txProd" class="chip" style="padding:7px 12px">' + prodOpts + '</select>' +
      '<label class="search">' + icon('search') + '<input id="txSearch" type="search" placeholder="بحث: صنف، زبون، ملاحظة…" value="' + esc(state.txQuery) + '"></label></div>' +
      '<section class="card"><div class="small muted" style="margin-bottom:6px">' + num(list.length) + ' حركة · الإجمالي: ' + num(sum) + ' ' + esc(cur()) + '</div>' +
      (list.length ? list.map(function (t) { return txRow(t, true); }).join('') : '<p class="muted" style="text-align:center;padding:24px 0">لا توجد حركات.</p>') + '</section>';
  }

  /* ================= الشاشة: الأصناف ================= */
  function viewProducts(c) {
    var head = '<div class="page-head"><h1>الأصناف</h1><button class="btn btn-primary btn-sm" data-action="new-product">' + icon('plus') + ' صنف جديد</button></div>';
    if (!c.rows.length) return head + emptyState('لا توجد أصناف', 'أضف أول صنف لتبدأ.', '<button class="btn btn-primary" data-action="new-product">' + icon('plus') + ' إضافة صنف</button>');
    return head + '<div class="products">' + c.rows.map(function (r) {
      var p = r.product;
      return '<div class="card product-card" style="--c:' + esc(p.color) + '"><div class="top"><span class="title">' + esc(p.name) + '</span>' +
        '<button class="icon-btn" data-action="edit-product" data-id="' + p.id + '" aria-label="تعديل">' + icon('edit') + '</button>' +
        '<button class="icon-btn danger" data-action="del-product" data-id="' + p.id + '" aria-label="حذف">' + icon('trash') + '</button></div>' +
        '<div class="kv"><span class="k">سعر الشراء الافتراضي</span><span>' + num(p.buyPrice) + '</span>' +
        '<span class="k">سعر البيع الافتراضي</span><span>' + num(p.sellPrice) + '</span>' +
        '<span class="k">الوحدة</span><span>' + esc(p.unit) + '</span>' +
        '<span class="k">قطع بالباليتة</span><span>' + (p.perPallet ? num(p.perPallet) : '-') + '</span>' +
        '<span class="k">حد التنبيه</span><span>' + (p.minStock ? num(p.minStock) : '-') + '</span>' +
        '<span class="k">المتوفر</span><span><span class="badge ' + r.status + '">' + num(r.available) + '</span></span></div></div>';
    }).join('') + '</div>';
  }

  /* ================= الشاشة: المزيد ================= */
  function lastChange() {
    var m = state.db.settings.updatedAt || 0;
    state.db.products.concat(state.db.transactions).forEach(function (x) { if (x.updatedAt > m) m = x.updatedAt; });
    if (!m) return '-';
    var d = new Date(m);
    return d.getFullYear() + '-' + ('0' + (d.getMonth() + 1)).slice(-2) + '-' + ('0' + d.getDate()).slice(-2) + ' ' + ('0' + d.getHours()).slice(-2) + ':' + ('0' + d.getMinutes()).slice(-2);
  }

  function viewMore() {
    var db = state.db;
    var platformName = { android: 'تطبيق أندرويد', windows: 'برنامج ويندوز', web: 'المتصفح' }[P.kind];
    var isEmpty = !db.products.some(function (p) { return !p.deleted; });
    return '<div class="page-head"><h1>المزيد</h1></div>' +
      '<div class="grid-2">' +
      '<section class="card"><div class="section-head"><h2>بيانات المحل</h2></div>' +
      '<form data-form="settings"><div class="field"><label for="s_shop">اسم المحل / المخزن</label><input id="s_shop" name="shopName" value="' + esc(db.settings.shopName) + '"></div>' +
      '<div class="field"><label for="s_cur">رمز العملة</label><input id="s_cur" name="currency" value="' + esc(db.settings.currency) + '" maxlength="8"></div>' +
      '<button class="btn btn-primary btn-block" type="submit">حفظ</button></form></section>' +

      '<section class="card"><div class="section-head"><h2>التصدير والنسخ الاحتياطي</h2></div><div class="btn-grid">' +
      '<button class="btn" data-action="export-inv">' + icon('download') + ' جدول المخزن (Excel)</button>' +
      '<button class="btn" data-action="export-tx">' + icon('download') + ' الحركات (Excel)</button>' +
      '<button class="btn" data-action="backup">' + icon('download') + ' نسخة احتياطية كاملة</button>' +
      (P.kind === 'android' ? '<button class="btn" data-action="backup-share">' + icon('upload') + ' مشاركة النسخة (واتساب…)</button>' : '') +
      '</div></section>' +

      '<section class="card"><div class="section-head"><h2>' + icon('sync') + ' المزامنة بين الأجهزة</h2></div>' +
      '<p class="notice info">المزامنة التلقائية عبر الإنترنت ستُضاف قريباً. حالياً يمكنك المزامنة يدوياً: صدّر <b>نسخة احتياطية</b> من أحد الجهازين، ثم <b>ادمجها</b> في الآخر — يُدمج الأحدث ولا يضيع شيء.</p>' +
      '<button class="btn btn-primary btn-block" style="margin-top:12px" data-action="import-merge">' + icon('upload') + ' دمج نسخة من جهاز آخر</button>' +
      '<dl class="kvlist" style="margin-top:14px"><dt>آخر تعديل</dt><dd><span class="num">' + esc(lastChange()) + '</span></dd>' +
      '<dt>معرّف هذا الجهاز</dt><dd><span class="num">' + esc(db.deviceId.slice(0, 8)) + '</span></dd></dl></section>' +

      '<section class="card"><div class="section-head"><h2>بيانات وحذف</h2></div><div class="btn-grid">' +
      (isEmpty ? '<button class="btn" data-action="load-demo">تحميل بيانات تجريبية</button>' : '') +
      '<button class="btn btn-danger" data-action="reset">مسح كل بيانات هذا الجهاز</button></div>' +
      '<dl class="kvlist" style="margin-top:14px"><dt>النسخة</dt><dd><span class="num">' + APP_VERSION + '</span></dd><dt>المنصة</dt><dd>' + platformName + '</dd>' +
      (P.info.dataPath ? '<dt>ملف البيانات</dt><dd><span class="num">' + esc(P.info.dataPath) + '</span></dd>' : '') + '</dl></section>' +
      '</div>';
  }

  /* ================= النوافذ المنبثقة ================= */
  function openModal(html) {
    $('#modal-root').innerHTML = '<div class="modal-back" data-action="modal-back"><div class="modal" role="dialog" aria-modal="true">' + html + '</div></div>';
    state.modalOpen = true;
    var f = $('#modal-root input:not([type=hidden]):not([type=radio]), #modal-root select');
    if (f && !/Android|iPhone/i.test(navigator.userAgent)) f.focus();
  }
  function closeModal() {
    $('#modal-root').innerHTML = '';
    state.modalOpen = false;
  }
  window.__onBack = function () { if (state.modalOpen) { closeModal(); return true; } return false; };

  function confirmDialog(text, okLabel, danger) {
    return new Promise(function (resolve) {
      openModal('<h2>تأكيد</h2><p>' + text + '</p><div class="btns"><button class="btn" data-action="confirm-no">إلغاء</button><button class="btn ' + (danger ? 'btn-danger' : 'btn-primary') + '" data-action="confirm-yes">' + esc(okLabel || 'موافق') + '</button></div>');
      state.confirmResolve = function (v) { state.confirmResolve = null; closeModal(); resolve(v); };
    });
  }

  function fieldHtml(id, label, inner, hint) {
    return '<div class="field" id="f_' + id + '"><label for="' + id + '">' + label + '</label>' + inner + (hint ? '<span class="hint">' + hint + '</span>' : '') + '<span class="errmsg"></span></div>';
  }
  function setErr(id, msg) {
    var f = $('#f_' + id);
    if (!f) return;
    f.classList.toggle('err', !!msg);
    $('.errmsg', f).textContent = msg || '';
  }
  function clearErrs() { document.querySelectorAll('#modal-root .field.err').forEach(function (f) { f.classList.remove('err'); $('.errmsg', f).textContent = ''; }); }

  /* ---------- نموذج الصنف ---------- */
  function openProductModal(id) {
    var p = id ? productOf(id) : { name: '', unit: 'قطعة', perPallet: 0, buyPrice: 0, sellPrice: 0, minStock: 0, color: COLORS[state.db.products.length % COLORS.length] };
    var inp = function (name, val, extra) { return '<input id="p_' + name + '" name="' + name + '" value="' + esc(val) + '" ' + (extra || '') + '>'; };
    var dec = 'inputmode="decimal" autocomplete="off"';
    openModal('<h2>' + (id ? 'تعديل صنف' : 'صنف جديد') + '<button class="icon-btn" data-action="modal-close" aria-label="إغلاق">' + icon('close') + '</button></h2>' +
      '<form data-form="product" data-id="' + esc(id || '') + '">' +
      fieldHtml('p_name', 'اسم الصنف', inp('name', p.name, 'placeholder="مثال: بطل 500ml" autocomplete="off"')) +
      '<div class="form-row">' + fieldHtml('p_unit', 'الوحدة', inp('unit', p.unit, 'list="units"') + '<datalist id="units"><option>قطعة</option><option>كرتون</option><option>باليتة</option><option>كغم</option><option>لتر</option></datalist>') +
      fieldHtml('p_perPallet', 'قطع بالباليتة', inp('perPallet', p.perPallet || '', dec + ' placeholder="اختياري"'), 'لحساب عدد الباليتات') + '</div>' +
      '<div class="form-row">' + fieldHtml('p_buyPrice', 'سعر الشراء الافتراضي', inp('buyPrice', p.buyPrice || '', dec)) +
      fieldHtml('p_sellPrice', 'سعر البيع الافتراضي', inp('sellPrice', p.sellPrice || '', dec)) + '</div>' +
      fieldHtml('p_minStock', 'حد التنبيه (اختياري)', inp('minStock', p.minStock || '', dec + ' placeholder="نبّهني إذا قلّ المتوفر عن…"')) +
      '<div class="field"><label>اللون</label><div class="swatches">' + COLORS.map(function (col) {
        return '<label><input type="radio" name="color" value="' + col + '"' + (col === p.color ? ' checked' : '') + '><span style="--c:' + col + '"></span></label>';
      }).join('') + '</div></div>' +
      '<div class="btns"><button type="button" class="btn" data-action="modal-close">إلغاء</button><button type="submit" class="btn btn-primary">حفظ</button></div></form>');
  }

  function submitProduct(form) {
    clearErrs();
    var f = new FormData(form);
    var name = String(f.get('name') || '').trim();
    var id = form.getAttribute('data-id');
    if (!name) { setErr('p_name', 'اكتب اسم الصنف'); return; }
    var dup = state.db.products.some(function (p) { return !p.deleted && p.id !== id && p.name.trim() === name; });
    if (dup) { setErr('p_name', 'يوجد صنف بنفس الاسم'); return; }
    var vals = {
      name: name, unit: String(f.get('unit') || 'قطعة').trim() || 'قطعة',
      perPallet: C.parseNum(f.get('perPallet')), buyPrice: C.parseNum(f.get('buyPrice')), sellPrice: C.parseNum(f.get('sellPrice')),
      minStock: C.parseNum(f.get('minStock')), color: String(f.get('color') || COLORS[0])
    };
    commit(function (db) {
      if (id) { var p = productOf(id); Object.keys(vals).forEach(function (k) { p[k] = vals[k]; }); touch(p); }
      else { vals.id = C.uuid(); vals.deleted = false; db.products.push(touch(vals)); }
    });
    closeModal();
    toast(id ? 'تم تحديث الصنف' : 'تمت إضافة الصنف');
  }

  /* ---------- نموذج الحركة (شراء / بيع) ---------- */
  function openTxModal(opts) {
    opts = opts || {};
    var products = state.db.products.filter(function (p) { return !p.deleted; });
    if (!products.length) { toast('أضف صنفاً أولاً', true); location.hash = '#/products'; openProductModal(); return; }
    var tx = opts.txId ? state.db.transactions.filter(function (t) { return t.id === opts.txId; })[0] : null;
    var type = tx ? tx.type : (opts.type || 'buy');
    var pid = tx ? tx.productId : (opts.productId || products[0].id);
    var prod = productOf(pid);
    var price = tx ? tx.price : (C.lastPrice(state.db, pid, type) || (type === 'buy' ? prod.buyPrice : prod.sellPrice) || '');
    var dec = 'inputmode="decimal" autocomplete="off"';
    openModal('<h2>' + (tx ? 'تعديل حركة' : 'حركة جديدة') + '<button class="icon-btn" data-action="modal-close" aria-label="إغلاق">' + icon('close') + '</button></h2>' +
      '<form data-form="tx" data-id="' + esc(tx ? tx.id : '') + '">' +
      '<div class="seg"><button type="button" data-action="tx-type" data-type="buy" class="' + (type === 'buy' ? 'on' : '') + '">شراء</button><button type="button" data-action="tx-type" data-type="sell" class="' + (type === 'sell' ? 'on' : '') + '">بيع</button></div>' +
      '<input type="hidden" name="type" value="' + type + '">' +
      fieldHtml('t_productId', 'الصنف', '<select id="t_productId" name="productId">' + products.map(function (p) {
        return '<option value="' + p.id + '"' + (p.id === pid ? ' selected' : '') + '>' + esc(p.name) + '</option>';
      }).join('') + '</select>', '<span id="t_avail"></span>') +
      '<div class="form-row">' + fieldHtml('t_qty', 'الكمية', '<input id="t_qty" name="qty" value="' + esc(tx ? tx.qty : '') + '" ' + dec + '>') +
      fieldHtml('t_price', 'السعر للوحدة', '<input id="t_price" name="price" value="' + esc(price) + '" ' + dec + '>') + '</div>' +
      '<div class="summary-box" id="t_sum"><span>الإجمالي</span><span id="t_total">0</span></div>' +
      '<div class="form-row">' + fieldHtml('t_date', 'التاريخ', '<input id="t_date" name="date" type="date" value="' + esc(tx ? tx.date : C.todayStr()) + '">') +
      fieldHtml('t_party', '<span id="t_partyLabel"></span>', '<input id="t_party" name="party" value="' + esc(tx ? tx.party : '') + '" autocomplete="off">') + '</div>' +
      fieldHtml('t_note', 'ملاحظة (اختياري)', '<input id="t_note" name="note" value="' + esc(tx ? tx.note : '') + '" autocomplete="off">') +
      '<div class="btns"><button type="button" class="btn" data-action="modal-close">إلغاء</button><button type="submit" class="btn btn-primary">حفظ</button></div></form>');
    updateTxForm();
  }

  function txFormType() { var h = $('#modal-root input[name=type]'); return h ? h.value : 'buy'; }

  function updateTxForm() {
    var form = $('#modal-root form[data-form=tx]');
    if (!form) return;
    var type = txFormType();
    var qty = C.parseNum($('#t_qty').value), price = C.parseNum($('#t_price').value);
    $('#t_total').innerHTML = num(qty * price) + ' ' + esc(cur());
    $('#t_partyLabel').textContent = type === 'buy' ? 'المورد (اختياري)' : 'الزبون (اختياري)';
    var pid = $('#t_productId').value;
    var av = C.availableFor(state.db, pid, form.getAttribute('data-id'));
    $('#t_avail').textContent = 'المتوفر حالياً: ' + C.fmt(av) + ' ' + (productOf(pid) || {}).unit;
    var bad = type === 'sell' && qty > av;
    $('#t_sum').classList.toggle('bad', bad);
  }

  /* هل ستصبح كمية أي صنف سالبة لو طُبّقت هذه الحركة؟ */
  function negativeProduct(newTx, oldProductId) {
    var list = state.db.transactions.filter(function (t) { return !t.deleted && t.id !== newTx.id; });
    if (!newTx.deleted) list.push(newTx);
    var ids = [newTx.productId]; if (oldProductId && ids.indexOf(oldProductId) < 0) ids.push(oldProductId);
    for (var i = 0; i < ids.length; i++) {
      var q = 0;
      for (var j = 0; j < list.length; j++) if (list[j].productId === ids[i]) q += list[j].type === 'buy' ? list[j].qty : -list[j].qty;
      if (C.r2(q) < 0) return productOf(ids[i]);
    }
    return null;
  }

  function submitTx(form) {
    clearErrs();
    var f = new FormData(form);
    var id = form.getAttribute('data-id');
    var old = id ? state.db.transactions.filter(function (t) { return t.id === id; })[0] : null;
    var t = {
      id: id || C.uuid(), type: f.get('type') === 'sell' ? 'sell' : 'buy', productId: String(f.get('productId')),
      qty: C.parseNum(f.get('qty')), price: C.parseNum(f.get('price')), date: String(f.get('date') || C.todayStr()),
      party: String(f.get('party') || '').trim(), note: String(f.get('note') || '').trim(), deleted: false
    };
    if (!(t.qty > 0)) { setErr('t_qty', 'اكتب كمية أكبر من صفر'); return; }
    if (!(t.price >= 0) || $('#t_price').value.trim() === '') { setErr('t_price', 'اكتب السعر'); return; }
    var neg = negativeProduct(t, old && old.productId);
    if (neg) {
      var av = C.availableFor(state.db, neg.id, id);
      setErr(t.type === 'sell' ? 't_qty' : 't_productId', t.type === 'sell' ? 'الكمية المتوفرة من "' + neg.name + '" هي ' + C.fmt(av) + ' فقط' : 'هذا التعديل يجعل متوفر "' + neg.name + '" سالباً (بيع أكثر مما اشتريت)');
      return;
    }
    commit(function (db) {
      if (old) { Object.keys(t).forEach(function (k) { old[k] = t[k]; }); touch(old); }
      else db.transactions.push(touch(t));
    });
    closeModal();
    toast(old ? 'تم تحديث الحركة' : t.type === 'buy' ? 'تم تسجيل الشراء' : 'تم تسجيل البيع');
  }

  /* ---------- حذف ---------- */
  function deleteTx(id) {
    var t = state.db.transactions.filter(function (x) { return x.id === id; })[0];
    if (!t) return;
    var test = Object.assign({}, t, { deleted: true });
    var neg = negativeProduct(test, null);
    if (neg) { toast('لا يمكن حذف هذه الشراء: سيصبح متوفر "' + neg.name + '" سالباً. احذف حركات البيع أولاً.', true); return; }
    confirmDialog('حذف هذه الحركة؟', 'حذف', true).then(function (ok) {
      if (!ok) return;
      commit(function () { t.deleted = true; touch(t); });
      toast('تم حذف الحركة');
    });
  }

  function deleteProduct(id) {
    var p = productOf(id);
    if (!p) return;
    var used = state.db.transactions.some(function (t) { return !t.deleted && t.productId === id; });
    if (used) { toast('لا يمكن حذف صنف عليه حركات. احذف حركاته أولاً.', true); return; }
    confirmDialog('حذف الصنف «' + esc(p.name) + '»؟', 'حذف', true).then(function (ok) {
      if (!ok) return;
      commit(function () { p.deleted = true; touch(p); });
      toast('تم حذف الصنف');
    });
  }

  /* ---------- تصدير / استيراد ---------- */
  function dateTag() { return C.todayStr(); }
  function saveOut(name, mime, text, share) {
    P.saveFile(name, mime, text, share).then(function (msg) { toast(msg); }).catch(function (e) { toast('تعذّر الحفظ: ' + (e && e.message || e), true); });
  }

  function importMerge() {
    P.pickTextFile().then(function (text) {
      if (text == null) return;
      var raw;
      try { raw = JSON.parse(text.replace(/^﻿/, '')); } catch (e) { toast('الملف ليس نسخة احتياطية صالحة', true); return; }
      if (!raw || !Array.isArray(raw.products) || !Array.isArray(raw.transactions)) { toast('الملف ليس نسخة احتياطية من هذا البرنامج', true); return; }
      var res = C.mergeDb(state.db, raw);
      if (!res.stats.added && !res.stats.updated) { toast('لا جديد في هذه النسخة — بياناتك محدّثة'); return; }
      confirmDialog('سيُضاف <b>' + res.stats.added + '</b> سجل جديد ويُحدَّث <b>' + res.stats.updated + '</b> سجل (الأحدث يفوز). متابعة؟', 'دمج').then(function (ok) {
        if (!ok) return;
        state.db = res.db;
        P.save(state.db);
        render();
        toast('تم الدمج: ' + res.stats.added + ' جديد، ' + res.stats.updated + ' محدّث');
      });
    }).catch(function (e) { toast('تعذّر قراءة الملف: ' + (e && e.message || e), true); });
  }

  function loadDemo() {
    var d = window.BakirDemo.build();
    commit(function (db) { db.products = db.products.concat(d.products); db.transactions = db.transactions.concat(d.transactions); });
    location.hash = '#/inventory';
    toast('تم تحميل بيانات تجريبية من نموذج الإكسل');
  }

  /* ================= الأحداث ================= */
  document.addEventListener('click', function (e) {
    var el = e.target.closest('[data-action]');
    if (!el) return;
    var a = el.getAttribute('data-action');
    if (a === 'modal-back') { if (e.target === el && !state.confirmResolve) closeModal(); return; }
    if (a === 'modal-close') { closeModal(); return; }
    if (a === 'confirm-yes') { state.confirmResolve && state.confirmResolve(true); return; }
    if (a === 'confirm-no') { state.confirmResolve && state.confirmResolve(false); return; }
    var d = function (k) { return el.getAttribute('data-' + k); };
    switch (a) {
      case 'new-tx': openTxModal({ type: d('type'), productId: d('product') || undefined }); break;
      case 'edit-tx': openTxModal({ txId: d('id') }); break;
      case 'del-tx': deleteTx(d('id')); break;
      case 'new-product': openProductModal(); break;
      case 'edit-product': openProductModal(d('id')); break;
      case 'del-product': deleteProduct(d('id')); break;
      case 'tx-filter': state.txType = d('type'); render(); break;
      case 'tx-type':
        $('#modal-root input[name=type]').value = d('type');
        document.querySelectorAll('#modal-root .seg button').forEach(function (b) { b.classList.toggle('on', b === el); });
        var pr = productOf($('#t_productId').value);
        var lp = C.lastPrice(state.db, pr.id, d('type')) || (d('type') === 'buy' ? pr.buyPrice : pr.sellPrice) || '';
        $('#t_price').value = lp;
        updateTxForm();
        break;
      case 'export-inv': saveOut('المخزن-' + dateTag() + '.csv', 'text/csv', '﻿' + C.inventoryCsv(state.db)); break;
      case 'export-tx': saveOut('الحركات-' + dateTag() + '.csv', 'text/csv', '﻿' + C.transactionsCsv(state.db)); break;
      case 'backup': saveOut('makhzan-backup-' + dateTag() + '.json', 'application/json', JSON.stringify(state.db)); break;
      case 'backup-share': saveOut('makhzan-backup-' + dateTag() + '.json', 'application/json', JSON.stringify(state.db), true); break;
      case 'import-merge': importMerge(); break;
      case 'load-demo': loadDemo(); break;
      case 'reset':
        confirmDialog('سيتم مسح <b>كل</b> الأصناف والحركات من هذا الجهاز نهائياً. هل أنت متأكد؟ (يُنصح بأخذ نسخة احتياطية أولاً)', 'مسح الكل', true).then(function (ok) {
          if (!ok) return;
          state.db = C.emptyDb(state.db.deviceId);
          P.save(state.db);
          render();
          toast('تم مسح البيانات');
        });
        break;
    }
  });

  document.addEventListener('submit', function (e) {
    var form = e.target.closest('form[data-form]');
    if (!form) return;
    e.preventDefault();
    var k = form.getAttribute('data-form');
    if (k === 'product') submitProduct(form);
    else if (k === 'tx') submitTx(form);
    else if (k === 'settings') {
      var f = new FormData(form);
      commit(function (db) { db.settings.shopName = String(f.get('shopName') || '').trim() || 'المخزن'; db.settings.currency = String(f.get('currency') || '').trim() || 'IQD'; touch(db.settings); });
      toast('تم حفظ الإعدادات');
    }
  });

  document.addEventListener('input', function (e) {
    var t = e.target;
    if (t.id === 'invSearch') { state.invQuery = t.value; render(); }
    else if (t.id === 'txSearch') { state.txQuery = t.value; render(); }
    else if (t.closest && t.closest('form[data-form=tx]')) updateTxForm();
  });
  document.addEventListener('change', function (e) {
    var t = e.target;
    if (t.id === 'txProd') { state.txProduct = t.value; render(); }
    else if (t.id === 't_productId') {
      var pr = productOf(t.value), type = txFormType();
      $('#t_price').value = C.lastPrice(state.db, pr.id, type) || (type === 'buy' ? pr.buyPrice : pr.sellPrice) || '';
      updateTxForm();
    }
  });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape' && state.modalOpen) { if (state.confirmResolve) state.confirmResolve(false); else closeModal(); } });
  window.addEventListener('hashchange', function () { if (state.modalOpen) closeModal(); render(); window.scrollTo(0, 0); });

  /* ================= الإقلاع ================= */
  function fatal(msg) {
    $('#main').innerHTML = '<div class="card empty"><h3>تعذّر فتح البيانات</h3><p class="muted">' + esc(msg) + '</p><p class="small muted">لم يتم تعديل أي شيء. أعد تشغيل البرنامج، وإن تكرر الخطأ فاحتفظ بملف البيانات.</p></div>';
  }

  P.setErrorHandler(function (e) { toast('تعذّر حفظ البيانات: ' + (e && e.message || e), true); });

  P.init().then(function () { return P.load(); }).then(function (raw) {
    state.db = C.normalize(raw);
    if (!raw) P.save(state.db);
    render();
  }).catch(function (e) { fatal(e && e.message || String(e)); });
})();
