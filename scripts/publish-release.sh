#!/usr/bin/env bash
# ينشر Release على GitHub بملفات releases/ — يُشغَّل من جهاز يملك صلاحية الكتابة (gh auth login). الاستعمال:
#   scripts/publish-release.sh "ملاحظات الإصدار"
# يظهر الإصدار فوراً في زر «تحديث التطبيق» بالتطبيقين (يقرآن releases/latest). (بيئات بلا صلاحية إنشاء Releases: ارفع الملفات يدوياً من صفحة Releases على GitHub.)
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
TAG="v$VER"
NOTES=${1:-"الإصدار $VER"}
FILES=(releases/Makhzan-win-Setup.exe "releases/Makhzan-$VER-windows-x64.exe" "releases/Makhzan-$VER.apk" releases/SHA256SUMS.txt releases/releases.win.json releases/RELEASES releases/*"$VER"*.nupkg)
EXISTING=()
for f in "${FILES[@]}"; do [ -f "$f" ] && EXISTING+=("$f"); done
if gh release view "$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" "${EXISTING[@]}" --clobber
else
  gh release create "$TAG" "${EXISTING[@]}" --title "المخزن $VER" --notes "$NOTES" --latest
fi
echo "تم: $(gh release view "$TAG" --json url --jq .url)"
