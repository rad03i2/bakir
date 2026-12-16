// المخزن — اختبار دخاني شامل عبر HTTP الحقيقي (REST + Auth + Edge Functions) على مشروع Supabase.
//
// يثبت أن المسار الكامل الذي ستستعمله التطبيقات يعمل: تسجيل الدخول، الصلاحيات، إنشاء المستخدمين،
// المزامنة بين جهازين (push/pull)، الأرصدة والتذكيرات، وإخفاء الأسعار عمّن لا يملك finance.view.
// يعمل في: وحدة تحكم المتصفح (Console) — Node 18+ — Deno. لا يعتمد على أي مكتبة.
//
// الإعداد (واحد من الاثنين):
//   متصفح:  globalThis.SMOKE_CFG = { url, key, email, password }   ثم شغّل هذا الملف
//   Node/Deno: متغيرات البيئة SMOKE_URL SMOKE_KEY SMOKE_EMAIL SMOKE_PASSWORD
//     url      = https://<ref>.supabase.co
//     key      = المفتاح العام (publishable / anon) — ليس مفتاح service_role أبداً
//     email/password = مدير الاختبار (محل منفصل اسمه SMOKE TEST) وليس مدير المحل الحقيقي
// الخيارات: SMOKE_CFG.skipEdge = true لتخطي اختبارات دوال Edge.
//
// يُنتج تقريراً في globalThis.SMOKE_RESULT ويطبعه سطراً واحداً "SMOKE REPORT {...}".
// ملاحظة: يكتب بيانات اختبار في محل المدير المُعطى فقط؛ نظّفها بـ supabase/maintenance/delete_smoke_shop.sql
globalThis.SMOKE_PROMISE = (async () => {
  const envGet = (k) => {
    try { if (typeof Deno !== 'undefined') return Deno.env.get(k) ?? undefined; } catch { /* بلا صلاحية */ }
    if (typeof process !== 'undefined' && process.env) return process.env[k];
    return undefined;
  };
  const cfg = Object.assign({
    url: envGet('SMOKE_URL'), key: envGet('SMOKE_KEY'), email: envGet('SMOKE_EMAIL'), password: envGet('SMOKE_PASSWORD'),
    skipEdge: envGet('SMOKE_SKIP_EDGE') === '1',
  }, globalThis.SMOKE_CFG || {});
  if (!cfg.url || !cfg.key || !cfg.email || !cfg.password) {
    throw new Error('SMOKE_CFG مفقود: url و key و email و password مطلوبة');
  }
  const base = String(cfg.url).replace(/\/+$/, '');

  // ----------------------------------------------------------------------------------------- أدوات
  const results = [];
  const info = { api_key_kind: /^sb_publishable_/.test(cfg.key) ? 'publishable' : /^eyJ/.test(cfg.key) ? 'legacy_jwt' : 'other' };
  const errorSamples = [];
  const scrub = (v) => JSON.stringify(v, (k, x) => (['access_token', 'refresh_token', 'password', 'token'].includes(k) ? '[hidden]' : x));
  const check = (name, ok, detail) => {
    results.push({ n: results.length + 1, ok: !!ok, name, detail: ok ? undefined : String(scrub(detail)).slice(0, 700) });
    return !!ok;
  };
  const sample = (label, r) => errorSamples.push({
    case: label, status: r.status,
    code: r.body && (r.body.code ?? (r.body.error && r.body.error.code) ?? r.body.error_code) || null,
    message: r.body && String(r.body.message ?? (r.body.error && r.body.error.message) ?? r.body.msg ?? '').slice(0, 160) || null,
  });

  async function http(method, path, { token, body, headers } = {}) {
    const t0 = Date.now();
    const h = { apikey: cfg.key, ...(headers || {}) };
    if (body !== undefined) h['Content-Type'] = 'application/json';
    if (token) h.Authorization = 'Bearer ' + token;
    const res = await fetch(base + path, { method, headers: h, body: body === undefined ? undefined : JSON.stringify(body) });
    const text = await res.text();
    let json = null;
    try { json = text ? JSON.parse(text) : null; } catch { json = text; }
    return { status: res.status, body: json, ms: Date.now() - t0 };
  }
  const rpc = (name, args, token) => http('POST', '/rest/v1/rpc/' + name, { token, body: args || {} });
  const fn = (name, body, token) => http('POST', '/functions/v1/' + name, { token, body });
  async function login(email, password) {
    const r = await http('POST', '/auth/v1/token?grant_type=password', { body: { email, password } });
    return { ...r, token: r.body && r.body.access_token };
  }
  const uid = () => crypto.randomUUID();
  const num = (x) => (x === null || x === undefined ? NaN : Number(x));
  const ymd = (offsetDays = 0) => new Date(Date.now() + 3 * 3600e3 + offsetDays * 86400e3).toISOString().slice(0, 10); // توقيت بغداد
  const msgOf = (r) => String((r.body && (r.body.message ?? r.body.msg)) ?? '');
  const rand = () => uid().replace(/-/g, '').slice(0, 10);

  // ساعة الخادم: updated_at = توقيت الجهاز + فرق الساعة، ويزداد دائماً (قاعدة العملاء)
  let skew = 0;
  let tick = 0;
  const nowMs = () => Date.now() + skew;
  const ts = () => nowMs() + (++tick);

  let M = null; // توكن المدير
  try {
    // ------------------------------------------------------------------------------------- الاتصال
    const ping = await http('POST', '/rest/v1/rpc/api_ping', { body: {} });
    check('api_ping يعمل بلا تسجيل دخول', ping.status === 200 && ping.body && ping.body.ok === true, ping);
    if (ping.body && ping.body.server_ms) skew = Number(ping.body.server_ms) - Date.now();
    info.clock_skew_ms = skew;
    const lat = [];
    for (let i = 0; i < 5; i++) lat.push((await rpc('api_ping', {}, null)).ms);
    lat.sort((a, b) => a - b);
    info.latency_ms_median = lat[2];

    const anonMe = await rpc('api_me', {}, null);
    check('api_me بلا تسجيل دخول مرفوض (401/403)', [401, 403].includes(anonMe.status), anonMe);
    sample('api_me بلا دخول', anonMe);

    // ------------------------------------------------------------------------------------- المدير
    const lm = await login(cfg.email, cfg.password);
    check('تسجيل دخول مدير الاختبار (Auth)', lm.status === 200 && !!lm.token, lm);
    if (!lm.token) throw new Error('تعذّر تسجيل الدخول؛ لا يمكن المتابعة');
    M = lm.token;

    const direct = await http('GET', '/rest/v1/products?select=*', { token: M });
    check('الجداول غير مكشوفة عبر REST (GET /products)', [401, 403, 404].includes(direct.status), direct);
    const prof = await http('GET', '/rest/v1/products?select=*', { token: M, headers: { 'Accept-Profile': 'app' } });
    check('مخطط app غير مكشوف (Accept-Profile: app مرفوض)', [401, 403, 404, 406].includes(prof.status), prof);
    sample('قراءة جدول مباشرة من app', prof);

    const me = await rpc('api_me', {}, M);
    const meb = me.body || {};
    check('api_me: مدير بكل الصلاحيات الـ 30', me.status === 200 && meb.user && meb.user.role === 'manager'
      && meb.user.effective_permissions.length === 30, me);
    check('api_me: العملة د.ع ومنطقة بغداد', meb.shop && meb.shop.currency_symbol === 'د.ع' && meb.shop.timezone === 'Asia/Baghdad', meb.shop);
    const managerId = meb.user && meb.user.id;
    info.shop_name = meb.shop && meb.shop.name;

    const st0 = await rpc('api_stats', {}, M);
    info.fresh_shop = !!(st0.body && st0.body.tables && st0.body.tables.products && st0.body.tables.products.total === 0);
    check('المحل فارغ قبل الاختبار (محل اختبار منفصل)', info.fresh_shop, st0.body);

    const devM = uid();
    const rd = await rpc('api_register_device', { p_device_id: devM, p_name: 'smoke-manager', p_platform: 'windows', p_app_version: 'smoke' }, M);
    check('api_register_device: رمز جهاز (A..Z)', rd.status === 200 && /^[A-Z]+$/.test(rd.body && rd.body.code), rd);
    const rd2 = await rpc('api_register_device', { p_device_id: devM, p_name: 'smoke-manager', p_platform: 'windows', p_app_version: 'smoke' }, M);
    check('api_register_device: إعادة التسجيل تعطي الرمز نفسه', rd2.status === 200 && rd2.body.code === rd.body.code, rd2);

    const cat = await rpc('api_permission_catalog', {}, M);
    check('كتالوج الصلاحيات: 7 مجموعات و5 قوالب', cat.status === 200 && cat.body.groups.length === 7 && cat.body.presets.length === 5, cat.body && Object.keys(cat.body));

    // ------------------------------------------------------------------------------------- دوال Edge: المستخدمون
    let S = null;          // توكن المشرف (كاشير)
    let supId = null;
    let supEmail = null;
    let supPass = null;
    let bossOk = false;
    const cashier = ['products.view', 'sales.view', 'sales.create', 'customers.view', 'customers.create', 'customers.edit',
      'payments.view', 'payments.create', 'reminders.send'];
    if (!cfg.skipEdge) {
      const e0 = await fn('admin-users', { action: 'create' }, null);
      check('admin-users بلا توكن: 401 من الدالة نفسها', e0.status === 401 && e0.body && e0.body.error && e0.body.error.code === 'unauthenticated', e0);
      const e1 = await fn('admin-users', { action: 'bogus' }, M);
      check('admin-users بتوكن المدير يصل للدالة (Verify JWT معطّل): 400 invalid', e1.status === 400 && e1.body && e1.body.error && e1.body.error.code === 'invalid', e1);

      // إنشاء مستخدم: نجرّب اسم المستخدم (بريد وهمي داخلياً) أولاً؛ إن رفضه Auth نجرّب بريداً عادياً كي يكتمل الاختبار
      const mkUser = async (extra) => {
        const pass = 'Sm-' + rand() + rand();
        const label = extra.label;
        delete extra.label;
        let r = null;
        if (info.username_email_domain_ok !== false) {
          r = await fn('admin-users', { action: 'create', username: `smoke.${label}.${rand().slice(0, 6)}`, password: pass, ...extra }, M);
          if (info.username_email_domain_ok === undefined) {
            info.username_email_domain_ok = r.status === 200;
            if (r.status !== 200) {
              sample('إنشاء مستخدم باسم مستخدم (بريد وهمي)', r);
              info.username_email_error = msgOf(r) || (r.body && r.body.error && r.body.error.message) || null;
            }
          }
        }
        if (!r || r.status !== 200) {
          r = await fn('admin-users', { action: 'create', email: `smoke.${label}.${rand()}@example.com`, password: pass, ...extra }, M);
          if (info.example_com_email_ok === undefined) info.example_com_email_ok = r.status === 200;
        }
        return { r, pass, email: r.body && r.body.user && r.body.user.email, id: r.body && r.body.user && r.body.user.id };
      };

      const cu = await mkUser({ label: 'cashier', full_name: 'كاشير اختبار', role: 'supervisor', preset: 'cashier', permissions: cashier });
      check('admin-users create: أُنشئ مشرف (كاشير)', cu.r.status === 200 && cu.r.body.ok && cu.r.body.user.role === 'supervisor' && !!cu.email, cu.r);
      supEmail = cu.email;
      supId = cu.id;
      supPass = cu.pass;
      info.username_email_domain = supEmail ? supEmail.split('@')[1] : null;

      const c2 = await fn('admin-users', { action: 'create', username: 'smoke.bad.' + rand().slice(0, 5), password: 'Passw0rd-xx', full_name: 'x', role: 'supervisor', permissions: ['users.manage'] }, M);
      check('admin-users: منح users.manage لمشرف مرفوض (400)', c2.status === 400, c2);
      sample('create مع صلاحية غير مسموحة', c2);
      const c3 = await fn('admin-users', { action: 'create', username: 'smoke.short.' + rand().slice(0, 5), password: 'short', full_name: 'x', role: 'supervisor', permissions: [] }, M);
      check('admin-users: كلمة مرور قصيرة مرفوضة (400)', c3.status === 400, c3);

      const boss = await mkUser({ label: 'boss', full_name: 'مدير ثانٍ', role: 'manager', phone: '0770 000 0000' });
      bossOk = boss.r.status === 200 && boss.r.body.ok && boss.r.body.user.role === 'manager';
      check('admin-users create: مدير ثانٍ', bossOk, boss.r);
      if (boss.email) {
        const lb2 = await login(boss.email, boss.pass);
        const mb2 = lb2.token ? await rpc('api_me', {}, lb2.token) : null;
        check('المدير الثاني يدخل ويملك كل الصلاحيات الـ 30', lb2.status === 200 && mb2 && mb2.body.user.role === 'manager' && mb2.body.user.effective_permissions.length === 30, mb2 || lb2);
        // المالك وحده يدير المستخدمين: المدير الثاني ليس مالكاً (is_owner=false) ولا يستدعي api_list_users ولا admin-users
        check('api_me للمدير الثاني: is_owner = false', !!mb2 && mb2.body.user.is_owner === false, mb2 && mb2.body.user);
        if (lb2.token) {
          const lu2 = await rpc('api_list_users', {}, lb2.token);
          check('api_list_users للمدير غير المالك مرفوض (403)', lu2.status === 403 && /permission_denied/.test(msgOf(lu2)), lu2);
          const au2 = await fn('admin-users', { action: 'create', username: 'smoke.deny.' + rand().slice(0, 5), password: 'Passw0rd-xx', full_name: 'x', role: 'supervisor', permissions: [] }, lb2.token);
          check('admin-users للمدير غير المالك مرفوض (403)', au2.status === 403 && au2.body && au2.body.error && au2.body.error.code === 'forbidden', au2);
        }
      }

      if (supEmail) {
        const ls = await login(supEmail, supPass);
        check('تسجيل دخول المشرف الجديد', ls.status === 200 && !!ls.token, ls);
        S = ls.token || null;
        const lbad = await login(supEmail, supPass + 'x');
        check('كلمة مرور خاطئة مرفوضة (400)', lbad.status === 400, lbad);
        sample('تسجيل دخول بكلمة مرور خاطئة', lbad);
      }
    } else {
      info.edge_skipped = true;
    }

    // ------------------------------------------------------------------------------------- المشرف: صلاحيات القراءة
    if (S) {
      const sm = await rpc('api_me', {}, S);
      check('api_me للمشرف: 9 صلاحيات فعّالة بلا users.manage', sm.status === 200 && sm.body.user.role === 'supervisor'
        && sm.body.user.effective_permissions.length === 9 && !sm.body.user.effective_permissions.includes('users.manage'), sm.body && sm.body.user);
      const lu = await rpc('api_list_users', {}, S);
      check('api_list_users للمشرف مرفوض (403)', lu.status === 403 && /permission_denied/.test(msgOf(lu)), lu);
      sample('مشرف يستدعي api_list_users', lu);
      const al = await rpc('api_audit_log', {}, S);
      check('api_audit_log للمشرف مرفوض', al.status === 403, al);
      const ea = await fn('admin-users', { action: 'create' }, S);
      check('admin-users بتوكن مشرف: 403 forbidden', ea.status === 403 && ea.body.error.code === 'forbidden', ea);
      const er = await fn('send-reminders', {}, S);
      check('send-reminders بتوكن مشرف: 401', er.status === 401, er);
    }

    // ------------------------------------------------------------------------------------- المزامنة: المدير يرفع
    const P1 = uid(), C1 = uid(), T1 = uid(), B1 = uid(), S1 = uid(), PAY1 = uid();
    const p1row = { id: P1, name: 'ماء 0.5 لتر (اختبار)', unit: 'كرتون', per_pallet: 100, buy_price: 500, sell_price: 1000, min_stock: 10, color: '#0f766e', updated_at: ts() };
    const push1 = await rpc('api_sync_push', {
      p_changes: {
        device_id: devM,
        products: [p1row],
        customers: [{ id: C1, name: 'زبون اختبار', phone: '0770 123 4567', opening_balance: 5000, opening_date: ymd(-30), payment_term_days: 0, updated_at: ts() }],
        trucks: [{ id: T1, truck_no: 'T-1', plate: '123456', driver_name: 'سائق الاختبار', arrived_on: ymd(0), freight_cost: 20000, other_costs: 5000, updated_at: ts() }],
        transactions: [{ id: B1, type: 'buy', product_id: P1, qty: 100, price: 500, date: ymd(0), truck_id: T1, party: 'مورد الاختبار', updated_at: ts() }],
      },
    }, M);
    const ap = push1.body && push1.body.applied;
    check('push (مدير): صنف + زبون + شاحنة + بند شاحنة', push1.status === 200 && ap && ap.products === 1 && ap.customers === 1 && ap.trucks === 1
      && ap.transactions === 1 && push1.body.rejected.length === 0, push1);

    const again = await rpc('api_sync_push', { p_changes: { device_id: devM, products: [p1row] } }, M);
    check('push متكرر بالتوقيت نفسه: skipped لا applied (idempotent)', again.status === 200 && again.body.applied.products === 0 && again.body.skipped.products === 1, again.body);

    const mp = await rpc('api_sync_pull', { p_since: null, p_limit: 1000 }, M);
    const mb = mp.body || {};
    check('pull (مدير): يرى كل شيء بالأسعار', mp.status === 200 && mb.products.length === 1 && num(mb.products[0].buy_price) === 500
      && mb.trucks.length === 1 && num(mb.trucks[0].freight_cost) === 20000 && mb.transactions.length === 1 && num(mb.transactions[0].price) === 500, mb);
    check('pull: server_time وhas_more=false بلا next_since', typeof mb.server_time === 'string' && mb.has_more === false && mb.next_since === null, { st: mb.server_time, hm: mb.has_more, ns: mb.next_since });

    // ------------------------------------------------------------------------------------- المشرف يسحب ويبيع
    let sCursor = null;
    let devS = null;
    if (S) {
      devS = uid();
      const rds = await rpc('api_register_device', { p_device_id: devS, p_name: 'smoke-cashier', p_platform: 'android', p_app_version: 'smoke' }, S);
      check('جهاز المشرف برمز مختلف عن جهاز المدير', rds.status === 200 && rds.body.code !== rd.body.code, rds);

      const sp = await rpc('api_sync_pull', { p_since: null }, S);
      const sb = sp.body || {};
      sCursor = sb.server_time;
      check('pull (كاشير): الأصناف بلا سعر الشراء', sp.status === 200 && sb.products.length === 1 && sb.products[0].buy_price === null && num(sb.products[0].sell_price) === 1000, sb.products);
      check('pull (كاشير): الشاحنات مخفية (لا trucks.view)', sb.trucks.length === 0, sb.trucks);
      check('pull (كاشير): سعر بند الشراء مخفي', sb.transactions.length === 1 && sb.transactions[0].price === null, sb.transactions);
      check('pull (كاشير): يرى الزبائن', sb.customers.length === 1 && sb.customers[0].name === 'زبون اختبار', sb.customers);

      const sale = await rpc('api_sync_push', {
        p_changes: {
          device_id: devS,
          transactions: [{ id: S1, type: 'sell', product_id: P1, qty: 10, price: 1000, date: ymd(0), customer_id: C1, paid_amount: 4000, receipt_no: 'B-0001', party: 'زبون اختبار', updated_at: ts() }],
          payments: [{ id: PAY1, customer_id: C1, amount: 2000, kind: 'payment', method: 'cash', date: ymd(0), receipt_no: 'B-0002', updated_at: ts() }],
        },
      }, S);
      check('push (كاشير): بيع آجل (مدفوع 4000) + تسديد 2000', sale.status === 200 && sale.body.applied.transactions === 1 && sale.body.applied.payments === 1
        && sale.body.rejected.length === 0, sale.body);

      const forbidden = await rpc('api_sync_push', {
        p_changes: {
          device_id: devS,
          transactions: [
            { id: uid(), type: 'buy', product_id: P1, qty: 5, price: 500, date: ymd(0), updated_at: ts() },            // شراء بلا purchases.create
            { id: B1, qty: 5, updated_at: ts() },                                                                       // تعديل بند شاحنة
          ],
          products: [{ id: P1, sell_price: 1, updated_at: ts() }],                                                      // تعديل صنف
          trucks: [{ id: T1, truck_no: 'X', updated_at: ts() }],                                                        // تعديل شاحنة
        },
      }, S);
      const rj = (forbidden.body && forbidden.body.rejected) || [];
      check('push (كاشير): 4 كتابات ممنوعة كلها مرفوضة بسبب permission_denied',
        forbidden.status === 200 && rj.length === 4 && rj.every((x) => x.code === 'permission_denied'), forbidden.body);
      const mAfter = await rpc('api_sync_pull', { p_since: null }, M);
      const pAfter = mAfter.body.products.find((x) => x.id === P1);
      check('المرفوض لم يغيّر شيئاً (سعر البيع ما زال 1000)', pAfter && num(pAfter.sell_price) === 1000, pAfter);
      sample('push مرفوض: permission_denied داخل rejected', { status: forbidden.status, body: rj[0] || null });
    }

    // ------------------------------------------------------------------------------------- الأرصدة والإحصاءات
    const bal = await rpc('api_customer_balances', {}, M);
    const row = bal.body && bal.body.customers && bal.body.customers.find((x) => x.customer_id === C1);
    if (S) {
      // 5000 دين سابق + (10×1000 − 4000) − 2000 = 9000
      check('api_customer_balances: رصيد الزبون 9000 وأقدم دين قبل 30 يوماً وتأخر ≥ 29', bal.status === 200 && row && num(row.balance) === 9000
        && num(row.total_sales) === 10000 && num(row.overdue_days) >= 29 && row.oldest_unpaid_date === ymd(-30), row);
      const st = await rpc('api_stats', {}, M);
      check('api_stats: إجمالي الذمم 9000 وزبون واحد مدين ولا مخزون سالب',
        st.status === 200 && num(st.body.debts.receivable) === 9000 && st.body.debts.customers_with_debt === 1
        && st.body.negative_stock_products === 0 && st.body.tables.transactions.active === 2 && /^[0-9a-f]{32}$/.test(st.body.tables.products.checksum), st.body);
    } else {
      check('api_customer_balances: زبون واحد (دين سابق 5000)', bal.status === 200 && row && num(row.balance) === 5000, row);
    }

    // ------------------------------------------------------------------------------------- مزامنة بين جهازين
    if (S) {
      const P2 = uid();
      const push2 = await rpc('api_sync_push', {
        p_changes: { device_id: devM, products: [{ id: P2, name: 'قارورة 1.5 لتر', unit: 'كرتون', buy_price: 900, sell_price: 1500, updated_at: ts() }, { id: P1, sell_price: 1100, updated_at: ts() }] },
      }, M);
      check('push ثانٍ من جهاز المدير (صنف جديد + تعديل سعر)', push2.status === 200 && push2.body.applied.products === 2, push2.body);
      const since = new Date(Date.parse(sCursor) - 5 * 60 * 1000).toISOString(); // مؤشر محفوظ − 5 دقائق
      const sp2 = await rpc('api_sync_pull', { p_since: since }, S);
      const got = sp2.body && sp2.body.products;
      const g1 = got && got.find((x) => x.id === P1);
      const g2 = got && got.find((x) => x.id === P2);
      check('جهاز المشرف يلتقط تغييرات المدير (صنف جديد + سعر 1100) بلا سعر شراء', sp2.status === 200 && g1 && num(g1.sell_price) === 1100 && g2 && g2.buy_price === null && num(g2.sell_price) === 1500, got);
    }

    // ------------------------------------------------------------------------------------- الأحدث يفوز (LWW) والرفض
    const oldTs = nowMs() - 3600e3;
    const lwwOld = await rpc('api_sync_push', { p_changes: { device_id: devM, customers: [{ id: C1, name: 'اسم قديم', updated_at: oldTs }] } }, M);
    check('LWW: تعديل أقدم يُتجاهل (skipped)', lwwOld.status === 200 && lwwOld.body.applied.customers === 0 && lwwOld.body.skipped.customers === 1, lwwOld.body);
    const lwwNew = await rpc('api_sync_push', { p_changes: { device_id: devM, customers: [{ id: C1, name: 'زبون اختبار (معدّل)', updated_at: ts() }] } }, M);
    check('LWW: تعديل أحدث يُطبَّق ويدمج مع الصف الحالي (الهاتف باقٍ)', lwwNew.status === 200 && lwwNew.body.applied.customers === 1, lwwNew.body);
    const chk = (await rpc('api_sync_pull', { p_since: null }, M)).body.customers.find((x) => x.id === C1);
    check('بعد LWW: الاسم الجديد والهاتف الأصلي والدين السابق كما هي', chk && chk.name === 'زبون اختبار (معدّل)' && chk.phone === '0770 123 4567' && num(chk.opening_balance) === 5000, chk);

    const bad = await rpc('api_sync_push', {
      p_changes: {
        device_id: devM,
        transactions: [
          { id: uid(), type: 'sell', product_id: P1, qty: -1, price: 1000, date: ymd(0), updated_at: ts() },                       // كمية سالبة
          { id: uid(), type: 'sell', product_id: uid(), qty: 1, price: 1000, date: ymd(0), updated_at: ts() },                      // صنف غير موجود
          { id: uid(), type: 'sell', product_id: P1, qty: 1, price: 1000, date: ymd(0), customer_id: C1, paid_amount: 999999, updated_at: ts() }, // مدفوع أكثر من الإجمالي
        ],
      },
    }, M);
    const brj = (bad.body && bad.body.rejected) || [];
    check('رفض السجلات الفاسدة بلا إفشال الباقي: invalid + missing_reference + invalid',
      bad.status === 200 && brj.length === 3 && brj[0].code === 'invalid' && brj[1].code === 'missing_reference' && brj[2].code === 'invalid', bad.body);

    // ------------------------------------------------------------------------------------- التذكيرات
    const upd = await rpc('api_update_shop', { p_patch: { reminders: { enabled: true, min_days: 0, min_balance: 1, repeat_every_days: 1 }, receipt: { footer: 'شكراً لتعاملكم (اختبار)' } } }, M);
    check('api_update_shop: ضبط التذكير والوصل', upd.status === 200 && upd.body.settings.reminders.enabled === true && upd.body.settings.receipt.footer.includes('اختبار'), upd.body);
    const cur = await rpc('api_update_shop', { p_patch: { currency_symbol: 'USD' } }, M);
    check('العملة ثابتة: تجاهل currency_symbol', cur.status === 200 && cur.body.currency_symbol === 'د.ع', cur.body);
    const gen = await rpc('api_generate_reminders_now', { p_ignore_repeat: true }, M);
    check('api_generate_reminders_now: تذكير واحد للزبون المدين', gen.status === 200 && gen.body.created === 1, gen.body);
    const mq = (await rpc('api_sync_pull', { p_since: null }, M)).body.outbound_messages;
    const msg = mq && mq[0];
    check('الطابور: رسالة بالرقم الدولي 9647701234567 واسم الزبون والرصيد', mq.length === 1 && msg.phone_wa === '9647701234567' && msg.status === 'queued'
      && msg.mode === 'manual' && (S ? /9,000/ : /5,000/).test(msg.body) && msg.body.includes('زبون اختبار'), msg);

    if (S && msg) {
      const sq = (await rpc('api_sync_pull', { p_since: null }, S)).body.outbound_messages;
      check('المشرف (reminders.send) يرى الطابور', sq.length === 1 && sq[0].id === msg.id, sq);
      const mark = await rpc('api_sync_push', { p_changes: { device_id: devS, outbound_messages: [{ id: msg.id, status: 'sent', sent_at: new Date().toISOString(), updated_at: ts() }] } }, S);
      check('المشرف يسجّل الرسالة "sent" (إرسال يدوي عبر wa.me)', mark.status === 200 && mark.body.applied.outbound_messages === 1 && mark.body.rejected.length === 0, mark.body);
      const gen2 = await rpc('api_generate_reminders_now', { p_ignore_repeat: false }, M);
      check('لا تذكير مكرر قبل انقضاء فاصل التكرار', gen2.status === 200 && gen2.body.created === 0, gen2.body);
    }

    // ------------------------------------------------------------------------------------- إدارة المستخدمين (Edge)
    if (!cfg.skipEdge && supId && supEmail) {
      const up1 = await fn('admin-users', { action: 'update', user_id: supId, permissions: cashier.concat(['trucks.view']), preset: 'custom' }, M);
      check('admin-users update: إضافة trucks.view للمشرف', up1.status === 200 && up1.body.ok && up1.body.user.effective_permissions.includes('trucks.view') && up1.body.user.effective_permissions.length === 10, up1);
      if (S) {
        const tr = (await rpc('api_sync_pull', { p_since: null }, S)).body.trucks;
        check('بعد الصلاحية: الكاشير يرى الشاحنة لكن بلا تكاليفها (freight/other = null)', tr.length === 1 && tr[0].freight_cost === null && tr[0].other_costs === null && tr[0].truck_no === 'T-1', tr);
      }
      const sp = await fn('admin-users', { action: 'set_password', user_id: supId, password: supPass + '-new' }, M);
      check('admin-users set_password', sp.status === 200 && sp.body.ok, sp);
      const lo = await login(supEmail, supPass);
      const ln = await login(supEmail, supPass + '-new');
      check('كلمة المرور القديمة لا تعمل والجديدة تعمل', lo.status === 400 && ln.status === 200 && !!ln.token, { old: lo.status, new: ln.status });
      const S2 = ln.token;
      const off = await fn('admin-users', { action: 'update', user_id: supId, active: false }, M);
      check('admin-users update: تعطيل المشرف', off.status === 200 && off.body.user.active === false, off);
      if (S2) {
        const dis = await rpc('api_me', {}, S2);
        check('المشرف المعطَّل يُرفض فوراً حتى بتوكن ساري (account_disabled)', dis.status === 403 && /account_disabled/.test(msgOf(dis)), dis);
        sample('حساب معطَّل', dis);
        const dpush = await rpc('api_sync_push', { p_changes: { products: [] } }, S2);
        check('المشرف المعطَّل لا يرفع بيانات', dpush.status === 403, dpush);
      }
      const lb = await login(supEmail, supPass + '-new');
      check('المشرف المعطَّل لا يستطيع تسجيل دخول جديد (محظور في Auth)', lb.status >= 400 && lb.status < 500, lb);
      sample('تسجيل دخول لحساب معطَّل', lb);
      const on = await fn('admin-users', { action: 'update', user_id: supId, active: true }, M);
      const lr = await login(supEmail, supPass + '-new');
      check('إعادة التفعيل تعيد الدخول', on.status === 200 && lr.status === 200, { on: on.status, login: lr.status });

      const selfDemote = await fn('admin-users', { action: 'update', user_id: managerId, role: 'supervisor' }, M);
      check('المدير لا يخفض نفسه (400)', selfDemote.status === 400, selfDemote);
      const other = await fn('admin-users', { action: 'update', user_id: uid() }, M);
      check('update بلا حقول: 400', other.status === 400, other);
      const ghost = await fn('admin-users', { action: 'update', user_id: uid(), full_name: 'x' }, M);
      check('مستخدم غير موجود: 404', ghost.status === 404, ghost);

      const lu = await rpc('api_list_users', {}, M);
      check('api_list_users (مدير): المدير والكاشير والمدير الثاني', lu.status === 200 && lu.body.length === (bossOk ? 3 : 2), lu.body && lu.body.map((x) => x.full_name));
      const ld = await rpc('api_list_devices', {}, M);
      check('api_list_devices (مدير): جهازان على الأقل', ld.status === 200 && ld.body.length >= (S ? 2 : 1), ld.body);
      const ssr = await fn('send-reminders', {}, M);
      check('send-reminders بتوكن المدير: ok (معطّل بلا مفاتيح واتساب أو يعمل)', ssr.status === 200 && ssr.body.ok === true, ssr);
      info.whatsapp_auto_enabled = !!(ssr.body && ssr.body.enabled);
      const sr0 = await fn('send-reminders', {}, null);
      check('send-reminders بلا توكن: 401', sr0.status === 401, sr0);
    }
    const au = await rpc('api_audit_log', { p_limit: 50 }, M);
    check('api_audit_log (مدير): سجل التعديلات غير فارغ', au.status === 200 && au.body.length > 0, au.body);
    const team = await rpc('api_team', {}, M);
    check('api_team: أسماء الفريق', team.status === 200 && team.body.length >= 1, team);

    // ------------------------------------------------------------------------------------- حجم: 500 صف دفعة واحدة + ترقيم الصفحات
    const bulk = [];
    for (let i = 1; i <= 500; i++) bulk.push({ id: uid(), name: `SMOKE-BULK-${i}`, unit: 'قطعة', buy_price: 1, sell_price: 2, updated_at: ts() });
    const pb = await rpc('api_sync_push', { p_changes: { device_id: devM, products: bulk } }, M);
    info.push_500_rows_ms = pb.ms;
    check('push حجمه 500 صف في استدعاء واحد (ضمن مهلة الخادم)', pb.status === 200 && pb.body.applied.products === 500 && pb.body.rejected.length === 0, pb);
    const over = await rpc('api_sync_push', { p_changes: { products: bulk.concat([{ id: uid(), name: 'x', updated_at: ts() }]) } }, M);
    check('push بأكثر من 500 صف مرفوض (too_many_rows)', over.status >= 400 && /too_many_rows/.test(msgOf(over)), over);
    sample('push أكثر من 500', over);

    let since = null, pages = 0, guard = 0, pullMs = 0;
    const seen = new Set();
    do {
      const r = await rpc('api_sync_pull', { p_since: since, p_limit: 200 }, M);
      pullMs += r.ms;
      pages++;
      ((r.body && r.body.products) || []).forEach((x) => seen.add(x.id));
      since = r.body && r.body.has_more ? r.body.next_since : null;
    } while (since && ++guard < 50);
    info.pull_pages = pages;
    info.pull_total_ms = pullMs;
    const wantSeen = 500 + 1 + (S ? 1 : 0);
    check(`ترقيم الصفحات (limit=200): كل الأصناف الـ ${wantSeen} بلا فقد`, seen.size === wantSeen && pages >= 3, { seen: seen.size, pages });
  } catch (e) {
    check('اكتمال الاختبار بلا استثناء غير متوقع', false, String((e && e.stack) || e).slice(0, 500));
  }

  const failed = results.filter((r) => !r.ok);
  const report = {
    summary: `${results.length - failed.length} passed, ${failed.length} failed`,
    failed,
    info,
    http_error_samples: errorSamples,
    results: results.map((r) => ({ n: r.n, ok: r.ok, name: r.name })),
  };
  globalThis.SMOKE_RESULT = report;
  console.log('SMOKE REPORT ' + JSON.stringify(report));
  if (typeof Deno !== 'undefined' && 'exitCode' in Deno) Deno.exitCode = failed.length ? 1 : 0;
  else if (typeof process !== 'undefined' && process.exitCode !== undefined) process.exitCode = failed.length ? 1 : 0;
  return report;
})();
