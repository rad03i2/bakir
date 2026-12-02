// يحاكي AndroidBridge (كما يقدمه MainActivity.java) داخل Chromium لاختبار مسار أندرويد في الواجهة.
// تشغيل:  NODE_PATH=$(npm root -g) node tests/android-bridge-sim.js
const { chromium } = require('playwright');
const path = require('path');
const assert = require('node:assert/strict');

const URL_ = 'file://' + path.resolve(__dirname, '../web/index.html');

const BRIDGE = () => {
  window.__store = { db: '', files: [], dbWrites: 0 };
  window.AndroidBridge = {
    loadDb: () => window.__store.db,
    saveDb: (json) => { window.__store.db = json; window.__store.dbWrites++; return true; },
    saveFile: (name, mime, text, share) => { window.__store.files.push({ name, mime, text, share }); return 'تم الحفظ في: التنزيلات/Makhzan/' + name; }
  };
};

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({ viewport: { width: 390, height: 844 }, isMobile: true });
  const page = await ctx.newPage();
  const errors = [];
  page.on('pageerror', (e) => errors.push(e.message));

  // الجسر في صفحة جديدة، والمخزن يُنقل بين التحميلين لمحاكاة إعادة تشغيل التطبيق
  await page.addInitScript(BRIDGE);
  await page.addInitScript(() => { const s = sessionStorage.getItem('__db'); if (s) window.__store.db = s; });
  await page.goto(URL_);
  await page.waitForSelector('.empty');
  assert.equal(await page.evaluate(() => Platform.kind), 'android');

  await page.click('[data-action=load-demo]');
  await page.waitForSelector('.inv-card');
  await page.waitForTimeout(500);
  const saved = await page.evaluate(() => window.__store.db);
  assert.equal(JSON.parse(saved).products.length, 10, 'الحفظ عبر الجسر');
  await page.evaluate(() => sessionStorage.setItem('__db', window.__store.db));

  // إعادة تشغيل التطبيق: البيانات تعود من الجسر
  await page.reload();
  await page.waitForSelector('.inv-card');
  assert.equal(await page.locator('.inv-card').count(), 10, 'التحميل من الجسر بعد إعادة التشغيل');

  // تصدير CSV + نسخة احتياطية + مشاركة
  await page.goto(URL_ + '#/more');
  await page.click('[data-action=export-inv]');
  await page.click('[data-action=backup]');
  await page.click('[data-action=backup-share]');
  await page.waitForSelector('.toast');
  const files = await page.evaluate(() => window.__store.files);
  assert.equal(files.length, 3);
  assert.match(files[0].name, /^المخزن-\d{4}-\d\d-\d\d\.csv$/);
  assert.ok(files[0].text.startsWith('﻿'), 'BOM لفتح العربية في الإكسل');
  assert.match(files[1].name, /^makhzan-backup-.*\.json$/);
  assert.equal(files[1].share, false);
  assert.equal(files[2].share, true);
  assert.equal(JSON.parse(files[1].text).transactions.length, 18);

  // دمج نسخة من جهاز آخر (بيع جديد + تعديل سعر)
  const other = JSON.parse(files[1].text);
  other.deviceId = 'other-device';
  other.transactions.push({ id: 'remote-1', type: 'buy', productId: other.products[0].id, qty: 50, price: 840, date: '2026-12-01', party: '', note: '', updatedAt: Date.now() + 5000, deleted: false });
  other.transactions[0].price = 850; other.transactions[0].updatedAt = Date.now() + 5000;
  const [chooser] = await Promise.all([page.waitForEvent('filechooser'), page.click('[data-action=import-merge]')]);
  await chooser.setFiles({ name: 'other.json', mimeType: 'application/json', buffer: Buffer.from(JSON.stringify(other)) });
  await page.waitForSelector('.modal');
  assert.match(await page.locator('.modal').innerText(), /يُضاف 1 سجل جديد ويُحدَّث 1 سجل/);
  await page.click('[data-action=confirm-yes]');
  await page.waitForSelector('.toast:has-text("تم الدمج")');
  await page.goto(URL_ + '#/inventory');
  const card = page.locator('.inv-card', { hasText: 'بطل 500ml' });
  assert.match(await card.innerText(), /260/); // المتوفر 210 + 50 المشتراة الجديدة

  // ملف غير صالح يُرفض برسالة
  await page.goto(URL_ + '#/more');
  const [ch2] = await Promise.all([page.waitForEvent('filechooser'), page.click('[data-action=import-merge]')]);
  await ch2.setFiles({ name: 'bad.json', mimeType: 'application/json', buffer: Buffer.from('not json') });
  await page.waitForSelector('.toast.err');

  // زر الرجوع: إغلاق نافذة منبثقة ثم لا شيء
  await page.click('[data-action=new-product]').catch(() => {});
  await page.goto(URL_ + '#/products');
  await page.click('.page-head [data-action=new-product]');
  assert.equal(await page.evaluate(() => window.__onBack()), true);
  assert.equal(await page.evaluate(() => window.__onBack()), false);

  await browser.close();
  assert.deepEqual(errors, []);
  console.log('✔ محاكاة جسر أندرويد: حفظ/تحميل/تصدير/دمج/زر الرجوع');
})().catch((e) => { console.error(e); process.exit(1); });
