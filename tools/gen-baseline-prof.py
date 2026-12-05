#!/usr/bin/env python3
"""يولّد mobile/app/src/main/baseline-prof.txt من صفوف التطبيق الموجودة في ملفات dex لحزمة APK (إصدار).

لماذا قواعد صريحة؟ أدوات AGP تتجاهل أنماط الصفوف العامة (com/bakir/**) عند تجميع الملف، فتُكتب كل صف على حدة:
    HSPL<صف>;->**(**)**   (طرائق ساخنة/إقلاع/بعد الإقلاع)   +   L<صف>;   (الصف نفسه)
فيترجم النظام صفوف التطبيق مسبقاً عند التثبيت (androidx.profileinstaller) بدل تفسيرها في أول استعمال.
الاستعمال (بعد بناء الإصدار):  python3 tools/gen-baseline-prof.py [مسار.apk]
"""
import os
import re
import subprocess
import sys
import tempfile
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APK = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "mobile/app/build/outputs/apk/release/app-release.apk")
OUT = os.path.join(ROOT, "mobile/app/src/main/baseline-prof.txt")
PREFIX = "Lcom/bakir/makhzan/"


def dexdump_tool() -> str:
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
    tools = sorted(os.listdir(os.path.join(sdk, "build-tools")))
    return os.path.join(sdk, "build-tools", tools[-1], "dexdump")


def main() -> None:
    if not os.path.exists(APK):
        sys.exit(f"لا توجد حزمة: {APK} (ابنِ الإصدار أولاً: ./gradlew :app:assembleRelease)")
    classes: set[str] = set()
    with tempfile.TemporaryDirectory() as tmp, zipfile.ZipFile(APK) as z:
        for name in z.namelist():
            if re.fullmatch(r"classes\d*\.dex", name):
                path = z.extract(name, tmp)
                out = subprocess.run([dexdump_tool(), "-f", path], capture_output=True, check=True).stdout.decode("utf-8", "replace")
                for m in re.finditer(r"Class descriptor\s*:\s*'([^']+)'", out):
                    if m.group(1).startswith(PREFIX):
                        classes.add(m.group(1))
    lines = [
        "# Baseline Profile للتطبيق — مولَّد بـ tools/gen-baseline-prof.py (لا تعدّله يدوياً).",
        "# يُحزَّم في الإصدار ويثبّته androidx.profileinstaller عند أول تشغيل: يُترجَم كود التطبيق مسبقاً فيقلّ التقطيع في أول استعمال.",
    ]
    for c in sorted(classes):
        lines.append(f"HSP{c}->**(**)**")
        lines.append(c)
    with open(OUT, "w", encoding="utf-8") as f:
        f.write("\n".join(lines) + "\n")
    print(f"{len(classes)} صفاً -> {OUT}")


main()
