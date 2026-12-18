#!/usr/bin/env bash
# يبني ملفات الإصدار إلى releases/ مع مجاميع التحقق:
#   ويندوز: Makhzan-win-Setup.exe        مثبّت حقيقي (Velopack): يُثبّت في %LocalAppData% مع اختصارات ويدعم التحديث التلقائي بالفروقات
#           Makhzan-<ver>-full.nupkg وملفات releases.win.json/RELEASES: ملفات التحديث التي يقرؤها التطبيق من GitHub Releases
#           Makhzan-<ver>-windows-x64.exe  نسخة محمولة (للنسخ القديمة المحمولة التي تحدّث نفسها بهذا الملف)
#   أندرويد: Makhzan-<ver>.apk
# ثم انشر الإصدار على GitHub بـ scripts/publish-release.sh (ليظهر زر «تحديث التطبيق» في التطبيقين).
set -euo pipefail
cd "$(dirname "$0")/.."
export PATH="$PATH:$HOME/.dotnet/tools"
VER=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
REPO=https://github.com/rad03i2/bakir
mkdir -p releases build

command -v vpk >/dev/null || dotnet tool install -g vpk --version 1.2.161   # يجب أن يطابق حزمة Velopack في Makhzan.App.csproj

rm -rf build/publish-win build/vpk
dotnet publish desktop/src/Makhzan.App -c Release -r win-x64 -o build/publish-win
rm -f build/publish-win/*.pdb
cp build/publish-win/Makhzan.exe "releases/Makhzan-$VER-windows-x64.exe"

# فروقات التحديث: نُنزّل آخر إصدار منشور (إن وُجد) ليحسب vpk ملف delta صغير
mkdir -p build/vpk
# (القناة win مطلوبة: الافتراضي على لينكس قناة linux فلا يجد ملفات ويندوز)
vpk download github --repoUrl "$REPO" --channel win --outputDir build/vpk ${GH_TOKEN:+--token "$GH_TOKEN"} >/dev/null 2>&1 || echo "لا إصدار سابق على GitHub: حزمة كاملة فقط"
vpk '[win]' pack --packId Makhzan --packVersion "$VER" --packDir build/publish-win --mainExe Makhzan.exe \
  --runtime win-x64 --packTitle "مخزن ئاڤا" --icon desktop/src/Makhzan.App/Assets/icon.ico --outputDir build/vpk

rm -f releases/Makhzan-win-Setup.exe releases/*.nupkg releases/releases.win.json releases/RELEASES releases/assets.win.json
cp build/vpk/Makhzan-win-Setup.exe build/vpk/*"$VER"*.nupkg releases/
cp build/vpk/releases.win.json build/vpk/RELEASES releases/ 2>/dev/null || true

(cd mobile && ./gradlew :app:assembleRelease)
cp mobile/app/build/outputs/apk/release/app-release.apk "releases/Makhzan-$VER.apk"

(cd releases && sha256sum "Makhzan-$VER-windows-x64.exe" "Makhzan-$VER.apk" Makhzan-win-Setup.exe > SHA256SUMS.txt && cat SHA256SUMS.txt)
