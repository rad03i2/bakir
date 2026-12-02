// اختبار واجهة شامل بمتصفح Chromium.
// تشغيل:  node tests/ui-smoke.js [URL] [مجلد_اللقطات]
// الافتراضي: يفتح web/index.html عبر file:// (نفس طريقة تطبيق أندرويد).
const { chromium } = require('playwright');
const path = require('path');
const fs = require('fs');
const assert = require('node:assert/strict');

const URL_ = process.argv[2] || 'file://' + path.resolve(__dirname, '../web/index.html');
const STATE = process.env.BAKIR_STATE ? { storageState: process.env.BAKIR_STATE } : {};
const OUT = process.argv[3] || path.resolve(__dirname, '../docs/screenshots');
fs.mkdirSync(OUT, { recursive: true });

async function run() {
  const browser = await chromium.launch();
  const errors = [];

  // ===== موبايل =====
  const mctx = await browser.newContext({ viewport: { width: 390, height: 844 }, deviceScaleFactor: 2, isMobile: true, hasTouch: true, locale: 'ar', ...STATE });
  const m = await mctx.newPage();
  m.on('pageerror', (e) => errors.push('pageerror: ' + e.message));
  m.on('console', (msg) => { if (msg.type() === 'error') errors.push('console: ' + msg.text()); });
  await m.goto(URL_);
  await m.waitForSelector('.empty');
  await m.screenshot({ path: `${OUT}/mobile-0-empty.png` });

  // بيانات تجريبية
  await m.click('[data-action=load-demo]');
  await m.waitForSelector('.inv-card');
  assert.equal(await m.locator('.inv-card').count(), 10);
  await m.screenshot({ path: `${OUT}/mobile-1-inventory.png` });

  await m.goto(URL_ + '#/');
  await m.waitForSelector('.kpis');
  const kpiText = await m.locator('.kpis').innerText();
  assert.match(kpiText, /5,160,720/);
  assert.match(kpiText, /2,229,925/);
  assert.match(kpiText, /-2,930,795/);
  assert.match(kpiText, /305,305/);
  await m.screenshot({ path: `${OUT}/mobile-2-home.png`, fullPage: true });

  // بيع أكثر من المتوفر -> يُرفض
  await m.click('.topbar [data-action=new-tx][data-type=sell]');
  await m.waitForSelector('.modal');
  await m.selectOption('#t_productId', { label: 'كولا' });
  await m.fill('#t_qty', '5');
  await m.fill('#t_price', '8500');
  await m.click('.modal button[type=submit]');
  assert.match(await m.locator('#f_t_qty .errmsg').innerText(), /0 فقط/);
  await m.screenshot({ path: `${OUT}/mobile-3-sell-blocked.png` });

  // شراء ثم بيع صحيح (أرقام عربية)
  await m.click('.modal [data-action=tx-type][data-type=buy]');
  await m.fill('#t_qty', '٢٠'); // أرقام عربية
  await m.fill('#t_price', '8000');
  await m.click('.modal button[type=submit]');
  await m.waitForSelector('.toast');
  await m.goto(URL_ + '#/inventory');
  const cola = m.locator('.inv-card', { hasText: 'كولا' });
  assert.match(await cola.innerText(), /20/);

  // الحركات + فلتر
  await m.goto(URL_ + '#/transactions');
  await m.waitForSelector('.tx');
  await m.screenshot({ path: `${OUT}/mobile-4-transactions.png` });
  await m.click('[data-action=tx-filter][data-type=buy]');
  assert.equal(await m.locator('.tx .badge.sell').count(), 0);

  // الأصناف
  await m.goto(URL_ + '#/products');
  await m.waitForSelector('.product-card');
  await m.screenshot({ path: `${OUT}/mobile-5-products.png` });
  // لا يمكن حذف صنف عليه حركات
  await m.locator('.product-card', { hasText: 'كولا' }).locator('[data-action=del-product]').click();
  assert.match(await m.locator('.toast.err').first().innerText(), /عليه حركات/);

  // المزيد
  await m.goto(URL_ + '#/more');
  await m.screenshot({ path: `${OUT}/mobile-6-more.png`, fullPage: true });

  // استمرار البيانات بعد إعادة التحميل
  await m.reload();
  await m.goto(URL_ + '#/inventory');
  await m.waitForSelector('.inv-card');
  assert.equal(await m.locator('.inv-card').count(), 10);

  // نموذج صنف جديد + تحقق
  await m.goto(URL_ + '#/products');
  await m.click('.page-head [data-action=new-product]');
  await m.click('.modal button[type=submit]');
  assert.match(await m.locator('#f_p_name .errmsg').innerText(), /اكتب اسم/);
  await m.fill('#p_name', 'صنف تجريبي ٢');
  await m.fill('#p_buyPrice', '١٬٢٥٠');
  await m.click('.modal button[type=submit]');
  await m.waitForSelector('.product-card:has-text("صنف تجريبي ٢")');
  assert.match(await m.locator('.product-card', { hasText: 'صنف تجريبي ٢' }).innerText(), /1,250/);

  // ===== سطح المكتب =====
  const dctx = await browser.newContext({ viewport: { width: 1360, height: 820 }, deviceScaleFactor: 1, locale: 'ar', ...STATE });
  const d = await dctx.newPage();
  d.on('pageerror', (e) => errors.push('pageerror: ' + e.message));
  d.on('console', (msg) => { if (msg.type() === 'error') errors.push('console: ' + msg.text()); });
  await d.goto(URL_);
  // في وضع ملف الخادم البيانات مشتركة بين الجزأين: نفرّغها
  if (await d.evaluate(() => { try { return Platform.kind !== 'web'; } catch (e) { return false; } })) {
    await d.evaluate(() => fetch('/api/db', { method: 'PUT', headers: { 'X-Requested-With': 'bakir' }, body: '{}' }));
    await d.reload();
  }
  await d.waitForSelector('.empty');
  await d.click('[data-action=load-demo]');
  await d.waitForSelector('table.inv');
  assert.equal(await d.locator('table.inv tbody tr').count(), 11); // 10 صنف + المجموع
  const totalRow = await d.locator('table.inv tr.total').innerText();
  assert.match(totalRow, /5,160,720/);
  assert.match(totalRow, /-2,930,795/);
  // صف بطل 420ml: المتوفر 2,845 (وليس 3,605 كما في الإكسل)
  const r420 = await d.locator('table.inv tbody tr', { hasText: 'بطل 420ml' }).innerText();
  assert.match(r420, /2,845/);
  assert.match(r420, /-2,182,505/);
  await d.screenshot({ path: `${OUT}/desktop-1-inventory.png` });
  await d.goto(URL_ + '#/');
  await d.waitForSelector('.kpis');
  await d.screenshot({ path: `${OUT}/desktop-2-home.png` });
  await d.click('.topbar [data-action=new-tx][data-type=sell]');
  await d.waitForSelector('.modal');
  await d.waitForTimeout(400);
  await d.screenshot({ path: `${OUT}/desktop-3-modal.png` });

  // ===== ملف احتياطي ودمج =====
  await d.waitForTimeout(600); // انتظار الحفظ المؤجّل
  const backup = await d.evaluate(async () => {
    if (Platform.kind === 'web') return localStorage.getItem('bakir.db.v1');
    const r = await fetch('/api/db', { headers: { 'X-Requested-With': 'bakir' } });
    return r.text();
  });
  assert.ok(backup && JSON.parse(backup).products.length === 10);
  console.log('نوع المنصة المُكتشف:', await d.evaluate(() => Platform.kind));

  await browser.close();
  if (errors.length) { console.error('أخطاء في المتصفح:\n' + errors.join('\n')); process.exit(1); }
  console.log('✔ اختبار الواجهة نجح (موبايل + سطح المكتب)');
}

run().catch((e) => { console.error(e); process.exit(1); });
