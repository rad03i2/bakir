#!/usr/bin/env python3
"""
يولّد أصول التصميم المشتركة للتطبيقين من مصدر واحد:

  الخط  : IBM Plex Sans Arabic (OFL)  → woff إلى TTF ثابت (400/500/600/700) بأسماء موحّدة
  الأيقونات: Phosphor Icons (MIT)      → Vector Drawable (أندرويد) + مسارات C# (أفالونيا)

الاستعمال:   python3 design/build-assets.py
المخرجات (تُرفع إلى المستودع كي لا يحتاج البناء إلى npm):
  mobile/app/src/main/res/font/ibm_plex_sans_arabic_*.ttf
  mobile/app/src/main/res/drawable/ph_*.xml  +  mobile/app/src/main/kotlin/.../ui/theme/PhIcons.kt
  desktop/src/Makhzan.App/Assets/Fonts/*.ttf  +  Assets/PhIconData.g.cs
"""
import os
import re
import subprocess
import sys

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..'))
D = os.path.join(ROOT, 'design')
NM = os.path.join(D, 'node_modules')

ANDROID_RES = os.path.join(ROOT, 'mobile/app/src/main/res')
ANDROID_KT = os.path.join(ROOT, 'mobile/app/src/main/kotlin/com/bakir/makhzan/ui/theme/PhIcons.kt')
DESKTOP_ASSETS = os.path.join(ROOT, 'desktop/src/Makhzan.App/Assets')

FONT_FAMILY = 'IBM Plex Sans Arabic'
WEIGHTS = {'Regular': 400, 'Medium': 500, 'SemiBold': 600, 'Bold': 700}


def ensure_node_modules():
    if not os.path.isdir(NM):
        subprocess.run(['npm', 'install', '--no-audit', '--no-fund'], cwd=D, check=True)


def build_fonts():
    from fontTools.ttLib import TTFont
    src = os.path.join(NM, '@ibm/plex-sans-arabic/fonts/complete/woff')
    os.makedirs(os.path.join(ANDROID_RES, 'font'), exist_ok=True)
    os.makedirs(os.path.join(DESKTOP_ASSETS, 'Fonts'), exist_ok=True)
    for style, weight in WEIGHTS.items():
        f = TTFont(os.path.join(src, f'IBMPlexSansArabic-{style}.woff'))
        f.flavor = None
        # اسم العائلة موحّد والوزن من OS/2: يُجمّع Skia/FreeType الأوزان الأربعة تحت عائلة واحدة
        name = f['name']
        full = FONT_FAMILY if style == 'Regular' else f'{FONT_FAMILY} {style}'
        ps = 'IBMPlexSansArabic-' + style
        for rec in list(name.names):
            if rec.nameID in (1, 16):
                rec.string = FONT_FAMILY
            elif rec.nameID in (2, 17):
                rec.string = 'Regular' if rec.nameID == 2 else style
            elif rec.nameID == 4:
                rec.string = full
            elif rec.nameID == 6:
                rec.string = ps
        f['OS/2'].usWeightClass = weight
        f['OS/2'].fsSelection = (f['OS/2'].fsSelection & ~0b1100001) | (0b1000000 if weight == 400 else 0)
        f['head'].macStyle = 1 if weight == 700 else 0
        out_a = os.path.join(ANDROID_RES, 'font', f'ibm_plex_sans_arabic_{style.lower()}.ttf')
        f.save(out_a)
        out_d = os.path.join(DESKTOP_ASSETS, 'Fonts', f'IBMPlexSansArabic-{style}.ttf')
        f.save(out_d)
        print('font', style, os.path.getsize(out_a) // 1024, 'KB')


def read_icon_names():
    names = []
    for line in open(os.path.join(D, 'icons.txt'), encoding='utf-8'):
        line = line.strip()
        if line and not line.startswith('#'):
            names.append(line)
    return names


PATH_RE = re.compile(r'<path[^>]*\sd="([^"]+)"')


def icon_path(weight, name):
    fn = f'{name}.svg' if weight == 'regular' else f'{name}-{weight}.svg'
    p = os.path.join(NM, '@phosphor-icons/core/assets', weight, fn)
    if not os.path.exists(p):
        sys.exit(f'أيقونة غير موجودة: {weight}/{fn}')
    svg = open(p, encoding='utf-8').read()
    paths = PATH_RE.findall(svg)
    if not paths:
        sys.exit(f'لا مسار في {fn}')
    return ' '.join(paths)


def ident(name):  # arrows-left-right -> ArrowsLeftRight
    return ''.join(p.capitalize() for p in name.split('-'))


def build_icons():
    names = read_icon_names()
    os.makedirs(os.path.join(ANDROID_RES, 'drawable'), exist_ok=True)
    os.makedirs(DESKTOP_ASSETS, exist_ok=True)
    kt, cs = [], []
    for n in names:
        for weight, suffix in (('regular', ''), ('fill', '_fill')):
            d = icon_path(weight, n)
            res = 'ph_' + n.replace('-', '_') + suffix
            xml = ('<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                   '    android:width="24dp"\n    android:height="24dp"\n'
                   '    android:viewportWidth="256"\n    android:viewportHeight="256">\n'
                   f'    <path\n        android:fillColor="#FF000000"\n        android:pathData="{d}" />\n</vector>\n')
            open(os.path.join(ANDROID_RES, 'drawable', res + '.xml'), 'w', encoding='utf-8').write(xml)
            kt.append(f'    val {ident(n)}{"Fill" if suffix else ""} = R.drawable.{res}')
            cs.append(f'        ["{n}{"-fill" if suffix else ""}"] = "{d}",')
    os.makedirs(os.path.dirname(ANDROID_KT), exist_ok=True)
    open(ANDROID_KT, 'w', encoding='utf-8').write(
        '// مُولَّد بـ design/build-assets.py — لا تعدّله يدوياً.\n'
        'package com.bakir.makhzan.ui.theme\n\nimport com.bakir.makhzan.R\n\n'
        '/** أيقونات Phosphor (https://phosphoricons.com، MIT): العادية، ومعها الممتلئة بلاحقة Fill. */\n'
        'object Ph {\n' + '\n'.join(kt) + '\n}\n')
    open(os.path.join(DESKTOP_ASSETS, 'PhIconData.g.cs'), 'w', encoding='utf-8').write(
        '// <auto-generated>مُولَّد بـ design/build-assets.py — لا تعدّله يدوياً.</auto-generated>\n'
        'namespace Makhzan.App.Assets;\n\n'
        '/// <summary>مسارات أيقونات Phosphor (MIT) داخل مساحة 256×256. المفتاح: الاسم، أو الاسم-fill للممتلئة.</summary>\n'
        'internal static class PhIconData\n{\n    public static readonly Dictionary<string, string> Paths = new()\n    {\n'
        + '\n'.join(cs) + '\n    };\n}\n')
    print('icons', len(names), 'x2')


if __name__ == '__main__':
    ensure_node_modules()
    build_fonts()
    build_icons()
