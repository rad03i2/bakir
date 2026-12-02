/*
 * platform.js — يخفي الفروق بين المنصات الثلاث:
 *   android : تطبيق الهاتف (WebView) — التخزين عبر AndroidBridge إلى ملف داخلي
 *   windows : برنامج الحاسوب (Go + WebView2) — التخزين عبر /api/db إلى ملف data.json
 *   web     : فتح الواجهة في متصفح عادي (للتجربة) — التخزين في localStorage
 *
 * لاحقاً: مزامنة السحابة تُضاف هنا (Platform.sync) دون تغيير باقي التطبيق.
 */
(function (root) {
  'use strict';

  var LS_KEY = 'bakir.db.v1';
  var HDR = { 'X-Requested-With': 'bakir' };
  var saveTimer = null;
  var pending = null;
  var onError = function () {};

  var P = {
    kind: typeof root.AndroidBridge !== 'undefined' ? 'android' : 'web',
    info: {},
    setErrorHandler: function (fn) { onError = fn; }
  };

  P.init = function () {
    if (P.kind !== 'web' || !/^https?:$/.test(root.location.protocol)) return Promise.resolve(P.kind);
    return fetch('/api/info', { credentials: 'same-origin', headers: HDR })
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (j) {
        if (j && j.app === 'bakir') { P.kind = 'windows'; P.info = j; startHeartbeat(); }
        return P.kind;
      })
      .catch(function () { return P.kind; });
  };

  /* نبضة حياة: تسمح لبرنامج الويندوز بالإغلاق عند إغلاق نافذة المتصفح البديل */
  function startHeartbeat() {
    setInterval(function () { fetch('/api/ping', { headers: HDR }).catch(function () {}); }, 5000);
  }

  /* ---------- تحميل ---------- */
  P.load = function () {
    if (P.kind === 'android') {
      try {
        var s = root.AndroidBridge.loadDb();
        return Promise.resolve(s ? JSON.parse(s) : null);
      } catch (e) { return Promise.resolve(null); }
    }
    if (P.kind === 'windows') {
      return fetch('/api/db', { credentials: 'same-origin', headers: HDR })
        .then(function (r) { return r.status === 200 ? r.json() : null; });
    }
    try {
      var raw = root.localStorage.getItem(LS_KEY);
      return Promise.resolve(raw ? JSON.parse(raw) : null);
    } catch (e) { return Promise.resolve(null); }
  };

  /* ---------- حفظ (مؤجّل 250ms لتجميع التغييرات) ---------- */
  function writeNow(db) {
    var json = JSON.stringify(db);
    if (P.kind === 'android') {
      if (!root.AndroidBridge.saveDb(json)) throw new Error('android save failed');
      return Promise.resolve();
    }
    if (P.kind === 'windows') {
      return fetch('/api/db', {
        method: 'PUT', credentials: 'same-origin',
        headers: Object.assign({ 'Content-Type': 'application/json' }, HDR), body: json
      }).then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); });
    }
    root.localStorage.setItem(LS_KEY, json);
    return Promise.resolve();
  }

  P.save = function (db) {
    pending = db;
    clearTimeout(saveTimer);
    saveTimer = setTimeout(P.flush, 250);
  };

  P.flush = function () {
    clearTimeout(saveTimer);
    if (!pending) return Promise.resolve();
    var db = pending;
    pending = null;
    try {
      return writeNow(db).catch(function (e) { onError(e); });
    } catch (e) { onError(e); return Promise.resolve(); }
  };

  root.addEventListener('pagehide', function () { P.flush(); });
  root.addEventListener('visibilitychange', function () { if (root.document.hidden) P.flush(); });

  /* ---------- حفظ ملف للمستخدم (تصدير) ---------- */
  /* يُرجع وعداً بنص يصف مكان الحفظ */
  P.saveFile = function (name, mime, text, share) {
    if (P.kind === 'android') {
      try {
        var msg = root.AndroidBridge.saveFile(name, mime, text, !!share);
        return Promise.resolve(msg || 'تم الحفظ');
      } catch (e) { return Promise.reject(e); }
    }
    if (P.kind === 'windows') {
      return fetch('/api/save?name=' + encodeURIComponent(name), {
        method: 'POST', credentials: 'same-origin',
        headers: Object.assign({ 'Content-Type': 'application/octet-stream' }, HDR), body: text
      }).then(function (r) { if (!r.ok) throw new Error('HTTP ' + r.status); return r.json(); })
        .then(function (j) { return 'تم الحفظ في: ' + j.path; });
    }
    var blob = new Blob([text], { type: mime + ';charset=utf-8' });
    var a = root.document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = name;
    root.document.body.appendChild(a);
    a.click();
    setTimeout(function () { URL.revokeObjectURL(a.href); a.remove(); }, 1000);
    return Promise.resolve('تم التنزيل: ' + name);
  };

  /* ---------- اختيار ملف نصي (استيراد) ---------- */
  P.pickTextFile = function () {
    return new Promise(function (resolve, reject) {
      var inp = root.document.createElement('input');
      inp.type = 'file';
      inp.style.display = 'none';
      root.document.body.appendChild(inp);
      inp.addEventListener('change', function () {
        var f = inp.files && inp.files[0];
        inp.remove();
        if (!f) return resolve(null);
        var rd = new FileReader();
        rd.onload = function () { resolve(String(rd.result)); };
        rd.onerror = function () { reject(rd.error); };
        rd.readAsText(f);
      });
      inp.click();
    });
  };

  root.Platform = P;
})(typeof self !== 'undefined' ? self : this);
