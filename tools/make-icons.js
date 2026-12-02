// يولّد أيقونات أندرويد (PNG) وأيقونة ويندوز (ICO) من web/icons/icon.svg
// تشغيل:  NODE_PATH=$(npm root -g) node tools/make-icons.js
const { chromium } = require('playwright');
const fs = require('fs');
const path = require('path');

const root = path.resolve(__dirname, '..');
const svg = fs.readFileSync(path.join(root, 'web/icons/icon.svg'), 'utf8');

const ANDROID = { 'mipmap-mdpi': 48, 'mipmap-hdpi': 72, 'mipmap-xhdpi': 96, 'mipmap-xxhdpi': 144, 'mipmap-xxxhdpi': 192 };
const ICO_SIZES = [16, 32, 48, 64, 128, 256];

async function render(browser, size) {
  const page = await browser.newPage({ viewport: { width: size, height: size }, deviceScaleFactor: 1 });
  await page.setContent(`<html><body style="margin:0;background:transparent">${svg.replace('<svg ', `<svg width="${size}" height="${size}" `)}</body></html>`);
  const buf = await page.screenshot({ omitBackground: true, clip: { x: 0, y: 0, width: size, height: size } });
  await page.close();
  return buf;
}

// ICO يحتوي صور PNG مباشرة (مدعوم منذ Vista)
function buildIco(images) {
  const head = Buffer.alloc(6);
  head.writeUInt16LE(0, 0); head.writeUInt16LE(1, 2); head.writeUInt16LE(images.length, 4);
  let offset = 6 + 16 * images.length;
  const entries = images.map(({ size, buf }) => {
    const e = Buffer.alloc(16);
    e.writeUInt8(size >= 256 ? 0 : size, 0); e.writeUInt8(size >= 256 ? 0 : size, 1);
    e.writeUInt16LE(1, 4); e.writeUInt16LE(32, 6);
    e.writeUInt32LE(buf.length, 8); e.writeUInt32LE(offset, 12);
    offset += buf.length;
    return e;
  });
  return Buffer.concat([head, ...entries, ...images.map((i) => i.buf)]);
}

(async () => {
  const browser = await chromium.launch();
  for (const [dir, size] of Object.entries(ANDROID)) {
    const out = path.join(root, 'android/res', dir);
    fs.mkdirSync(out, { recursive: true });
    fs.writeFileSync(path.join(out, 'ic_launcher.png'), await render(browser, size));
  }
  const images = [];
  for (const size of ICO_SIZES) images.push({ size, buf: await render(browser, size) });
  fs.writeFileSync(path.join(root, 'windows/icon.ico'), buildIco(images));
  fs.writeFileSync(path.join(root, 'docs/icon-512.png'), await render(browser, 512));
  await browser.close();
  console.log('icons ok');
})();
