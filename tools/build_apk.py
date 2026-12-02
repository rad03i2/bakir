#!/usr/bin/env python3
"""
يبني android/ => releases/Makhzan.apk بدون Android SDK ولا Gradle ولا أي برنامج ثنائي.
يستعمل فقط: JDK (javac) + ملفات jar من Maven Central + بايثون.

الخطوات:
  1) javac  : MainActivity.java  -> .class        (مقابل android.jar من robolectric/android-all)
  2) dx     : .class -> classes.dex               (dalvik-dx.jar)
  3) AXML   : android/AndroidManifest.xml -> AndroidManifest.xml ثنائي   (مولّد داخل هذا الملف)
  4) ARSC   : resources.arsc بسيط فيه أيقونة التطبيق @mipmap/ic_launcher  (مولّد داخل هذا الملف)
  5) ZIP    : تجميع + محاذاة 4 بايت (شرط أندرويد 11+ لـ resources.arsc)
  6) apksig : توقيع v2 (الحد الأدنى Android 10، لا حاجة لـ v1) ثم تحقق
"""
import os, re, shutil, struct, subprocess, sys, time, urllib.request, zipfile
import xml.etree.ElementTree as ET

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
TOOLS = os.path.join(ROOT, 'build', 'android-tools')
WORK = os.path.join(ROOT, 'build', 'android')
OUT = os.path.join(ROOT, 'releases', 'Makhzan.apk')
KEYSTORE = os.path.join(ROOT, 'android', 'debug.keystore')
KS_ALIAS, KS_PASS = 'androiddebugkey', 'android'
M = 'https://repo.maven.apache.org/maven2/'
DEPS = {
    'android.jar': M + 'org/robolectric/android-all/14-robolectric-10818077/android-all-14-robolectric-10818077.jar',
    'dalvik-dx.jar': M + 'com/jakewharton/android/repackaged/dalvik-dx/14.0.0_r21/dalvik-dx-14.0.0_r21.jar',
    'apksig.jar': M + 'com/android/tools/build/apksig/2.3.0/apksig-2.3.0.jar',
}
ANDROID_NS = 'http://schemas.android.com/apk/res/android'

# معرّفات android.R.attr (مُتحقَّق منها من android.jar عبر javap)
ATTR = {'name': 0x01010003, 'label': 0x01010001, 'icon': 0x01010002, 'theme': 0x01010000, 'exported': 0x01010010,
        'configChanges': 0x0101001f, 'windowSoftInputMode': 0x0101022b, 'versionCode': 0x0101021b,
        'versionName': 0x0101021c, 'minSdkVersion': 0x0101020c, 'targetSdkVersion': 0x01010270,
        'allowBackup': 0x01010280, 'supportsRtl': 0x010103af, 'hardwareAccelerated': 0x010102d3,
        'usesCleartextTraffic': 0x010104ec}
INT_ATTRS = {'versionCode', 'minSdkVersion', 'targetSdkVersion'}
BOOL_ATTRS = {'exported', 'allowBackup', 'supportsRtl', 'hardwareAccelerated', 'usesCleartextTraffic'}
FLAG_ATTRS = {
    'configChanges': {'locale': 0x4, 'keyboard': 0x10, 'keyboardHidden': 0x20, 'orientation': 0x80, 'screenLayout': 0x100,
                      'uiMode': 0x200, 'screenSize': 0x400, 'smallestScreenSize': 0x800, 'density': 0x1000, 'layoutDirection': 0x2000},
    'windowSoftInputMode': {'adjustResize': 0x10},
}
ANDROID_RES = {'@android:style/Theme.DeviceDefault.Light.NoActionBar': 16974124}
APP_RES = {'@mipmap/ic_launcher': 0x7f010000}
DENSITIES = [('mdpi', 160), ('hdpi', 240), ('xhdpi', 320), ('xxhdpi', 480), ('xxxhdpi', 640)]


def run(cmd, **kw):
    r = subprocess.run(cmd, capture_output=True, text=True, **kw)
    out = '\n'.join(l for l in (r.stdout + r.stderr).splitlines() if not l.startswith(('Picked up', 'Note:')))
    if r.returncode != 0:
        sys.exit('FAILED: %s\n%s' % (' '.join(cmd), out))
    return out


def ensure_deps():
    os.makedirs(TOOLS, exist_ok=True)
    for name, url in DEPS.items():
        path = os.path.join(TOOLS, name)
        if os.path.exists(path) and os.path.getsize(path) > 1000:
            continue
        print('تنزيل', name)
        for attempt in range(6):  # Maven Central يحدّ المعدل أحياناً (429)
            try:
                urllib.request.urlretrieve(url, path)
                break
            except Exception as e:
                print('  إعادة المحاولة:', e)
                time.sleep(6 * (attempt + 1))
        else:
            sys.exit('تعذّر تنزيل ' + url)


# ---------------------------------------------------------------- string pool
def string_pool(strings):
    data, offsets = b'', []
    for s in strings:
        offsets.append(len(data))
        n = len(s)
        data += (struct.pack('<HH', 0x8000 | (n >> 16), n & 0xFFFF) if n > 0x7FFF else struct.pack('<H', n))
        data += s.encode('utf-16-le') + b'\x00\x00'
    data += b'\x00' * (-len(data) % 4)
    start = 28 + 4 * len(strings)
    return (struct.pack('<HHI', 0x0001, 28, start + len(data)) +
            struct.pack('<IIIII', len(strings), 0, 0, start, 0) +
            b''.join(struct.pack('<I', o) for o in offsets) + data)


# ---------------------------------------------------------------- binary XML
def compile_manifest(path):
    root = ET.parse(path).getroot()
    pkg = root.get('package')

    def attr_list(el):
        out = []
        for k, v in el.attrib.items():
            if k.startswith('{' + ANDROID_NS + '}'):
                out.append((k.split('}')[1], v, True))
            else:
                out.append((k, v, False))
        return out

    # كل الأسماء ذات المعرّفات أولاً (مرتبة بالمعرّف) كي تطابق resource map
    used = set()
    def collect(el):
        for n, v, a in attr_list(el):
            if a:
                if n not in ATTR: sys.exit('سمة غير معروفة: ' + n)
                used.add(n)
        for c in el: collect(c)
    collect(root)
    res_names = sorted(used, key=lambda n: ATTR[n])

    strings = list(res_names)
    def sidx(s):
        if s not in strings: strings.append(s)
        return strings.index(s)
    prefix_i, uri_i = sidx('android'), sidx(ANDROID_NS)

    def value_of(name, val, is_android):
        if not is_android:  # package وغيره: نص
            i = sidx(val); return i, 0x03, i
        if name in INT_ATTRS: return 0xFFFFFFFF, 0x10, int(val)
        if name in BOOL_ATTRS: return 0xFFFFFFFF, 0x12, 0xFFFFFFFF if val == 'true' else 0
        if name in FLAG_ATTRS:
            return 0xFFFFFFFF, 0x11, sum(FLAG_ATTRS[name][f] for f in val.split('|'))
        if val.startswith('@'):
            table = {**ANDROID_RES, **APP_RES}
            if val not in table: sys.exit('مورد غير معروف: ' + val)
            return 0xFFFFFFFF, 0x01, table[val]
        if name == 'name' and val.startswith('.'): val = pkg + val
        i = sidx(val); return i, 0x03, i

    body = b''
    line = [1]
    def node(typ, ext):
        line[0] += 1
        return struct.pack('<HHIII', typ, 16, 16 + len(ext), line[0], 0xFFFFFFFF) + ext

    body += node(0x0100, struct.pack('<II', prefix_i, uri_i))

    def emit(el):
        nonlocal body
        name_i = sidx(el.tag)
        attrs = []
        for n, v, a in attr_list(el):
            raw, typ, data = value_of(n, v, a)
            ns = uri_i if a else 0xFFFFFFFF
            attrs.append((ATTR[n] if a else 0xFFFFFFFF, sidx(n), ns, raw, typ, data))
        attrs.sort(key=lambda t: (t[0] == 0xFFFFFFFF, t[0]))
        ext = struct.pack('<IIHHHHHH', 0xFFFFFFFF, name_i, 20, 20, len(attrs), 0, 0, 0)
        for _, ni, ns, raw, typ, data in attrs:
            ext += struct.pack('<IIIHBBI', ns, ni, raw, 8, 0, typ, data)
        body += node(0x0102, ext)
        for c in el: emit(c)
        body += node(0x0103, struct.pack('<II', 0xFFFFFFFF, name_i))

    emit(root)
    body += node(0x0101, struct.pack('<II', prefix_i, uri_i))

    pool = string_pool(strings)
    resmap = struct.pack('<HHI', 0x0180, 8, 8 + 4 * len(res_names)) + b''.join(struct.pack('<I', ATTR[n]) for n in res_names)
    total = 8 + len(pool) + len(resmap) + len(body)
    return struct.pack('<HHI', 0x0003, 8, total) + pool + resmap + body


# ---------------------------------------------------------------- resources.arsc
def compile_arsc(package):
    paths = ['res/mipmap-%s/ic_launcher.png' % d for d, _ in DENSITIES]
    gpool, tpool, kpool = string_pool(paths), string_pool(['mipmap']), string_pool(['ic_launcher'])
    hdr = 288
    spec = struct.pack('<HHI', 0x0202, 16, 20) + struct.pack('<BBH', 1, 0, 0) + struct.pack('<II', 1, 0x100)
    types = b''
    for i, (_, dpi) in enumerate(DENSITIES):
        cfg = struct.pack('<I', 28) + b'\0' * 4 + b'\0' * 4 + struct.pack('<BBH', 0, 0, dpi) + b'\0' * 12
        assert len(cfg) == 28
        entry = struct.pack('<HHI', 8, 0, 0) + struct.pack('<HBBI', 8, 0, 0x03, i)
        t = (struct.pack('<HHI', 0x0201, 48, 52 + len(entry)) + struct.pack('<BBHII', 1, 0, 0, 1, 52) + cfg +
             struct.pack('<I', 0) + entry)
        types += t
    name = package.encode('utf-16-le')[:254].ljust(256, b'\0')
    body = tpool + kpool + spec + types
    pkg = (struct.pack('<HHI', 0x0200, hdr, hdr + len(body)) + struct.pack('<I', 0x7f) + name +
           struct.pack('<IIIII', hdr, 1, hdr + len(tpool), 1, 0) + body)
    return struct.pack('<HHII', 0x0002, 12, 12 + len(gpool) + len(pkg), 1) + gpool + pkg


# ---------------------------------------------------------------- zip
def build_zip(path, entries):
    """entries: [(name, bytes, stored_aligned4)] — بتواريخ ثابتة لبناء قابل للتكرار."""
    with zipfile.ZipFile(path, 'w') as zf:
        for name, data, stored in entries:
            zi = zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0))
            zi.external_attr = 0o644 << 16
            if stored:
                zi.compress_type = zipfile.ZIP_STORED
                off = zf.fp.tell() + 30 + len(name.encode())
                zi.extra = b'\0' * (-off % 4)
            else:
                zi.compress_type = zipfile.ZIP_DEFLATED
            zf.writestr(zi, data)


def main():
    ensure_deps()
    shutil.rmtree(WORK, ignore_errors=True)
    classes = os.path.join(WORK, 'classes')
    os.makedirs(classes)
    cp = os.path.join(TOOLS, 'android.jar')

    print('1) javac')
    srcs = [os.path.join(dp, f) for dp, _, fs in os.walk(os.path.join(ROOT, 'android', 'src')) for f in fs if f.endswith('.java')]
    run(['javac', '-nowarn', '--release', '8', '-cp', cp, '-d', classes] + srcs)

    print('2) dx')
    dex = os.path.join(WORK, 'classes.dex')
    run(['java', '-cp', os.path.join(TOOLS, 'dalvik-dx.jar'), 'com.android.dx.command.Main', '--dex',
         '--min-sdk-version=29', '--output=' + dex, classes])

    print('3) AndroidManifest (ثنائي) + 4) resources.arsc')
    manifest = compile_manifest(os.path.join(ROOT, 'android', 'AndroidManifest.xml'))
    pkg = ET.parse(os.path.join(ROOT, 'android', 'AndroidManifest.xml')).getroot().get('package')
    arsc = compile_arsc(pkg)

    print('5) تجميع الـ APK')
    entries = [('AndroidManifest.xml', manifest, False), ('resources.arsc', arsc, True),
               ('classes.dex', open(dex, 'rb').read(), False)]
    for d, _ in DENSITIES:
        p = os.path.join(ROOT, 'android', 'res', 'mipmap-' + d, 'ic_launcher.png')
        entries.append(('res/mipmap-%s/ic_launcher.png' % d, open(p, 'rb').read(), False))
    webdir = os.path.join(ROOT, 'web')
    for dp, _, fs in sorted(os.walk(webdir)):
        for f in sorted(fs):
            if f.endswith('.go'):  # embed.go خاص بالويندوز
                continue
            full = os.path.join(dp, f)
            entries.append(('assets/' + os.path.relpath(full, webdir).replace(os.sep, '/'), open(full, 'rb').read(), False))
    unsigned = os.path.join(WORK, 'unsigned.apk')
    build_zip(unsigned, entries)

    print('6) توقيع v2 (الحد الأدنى Android 10، لا حاجة لـ v1)')
    if not os.path.exists(KEYSTORE):
        run(['keytool', '-genkeypair', '-keystore', KEYSTORE, '-storetype', 'PKCS12', '-alias', KS_ALIAS,
             '-storepass', KS_PASS, '-keypass', KS_PASS, '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000',
             '-dname', 'CN=Makhzan Debug,O=Makhzan,C=IQ'])
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    apksig = os.path.join(TOOLS, 'apksig.jar')
    # apksig 2.3.0 قديمة وتستعمل فئات داخلية من JDK
    jx = ['--add-exports=java.base/sun.security.x509=ALL-UNNAMED', '--add-exports=java.base/sun.security.pkcs=ALL-UNNAMED',
          '--add-exports=java.base/sun.security.util=ALL-UNNAMED']
    print(run(['java'] + jx + ['-cp', apksig, os.path.join(ROOT, 'tools/android/Sign.java'), unsigned, OUT, KEYSTORE, KS_ALIAS, KS_PASS]).strip())
    print(run(['java'] + jx + ['-cp', apksig, os.path.join(ROOT, 'tools/android/Verify.java'), OUT]).strip())
    print('OK  %s  (%d KB)' % (OUT, os.path.getsize(OUT) // 1024))


if __name__ == '__main__':
    main()
