#!/usr/bin/env bash
# ينشر Release على GitHub بملفات releases/ — يُشغَّل من جهاز يملك صلاحية الكتابة (gh auth login) أو من GitHub Actions
# (.github/workflows/release.yml، بالمتغير GH_TOKEN). الاستعمال:
#   scripts/publish-release.sh ["ملاحظات الإصدار"]     (دونها تُقرأ من RELEASE_NOTES.md)
# يظهر الإصدار فوراً في زر «تحديث التطبيق» بالتطبيقين (يقرآن releases/latest). (بيئات بلا صلاحية إنشاء Releases: ارفع الملفات يدوياً من صفحة Releases على GitHub.)
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
TAG="v$VER"
NOTES=${1:-}
if [ -z "$NOTES" ]; then
  if [ -f RELEASE_NOTES.md ]; then NOTES=$(cat RELEASE_NOTES.md); else NOTES="الإصدار $VER"; fi
fi
FILES=(releases/Makhzan-win-Setup.exe "releases/Makhzan-$VER-windows-x64.exe" "releases/Makhzan-$VER.apk" releases/SHA256SUMS.txt releases/releases.win.json releases/RELEASES releases/*"$VER"*.nupkg)
EXISTING=()
for f in "${FILES[@]}"; do [ -f "$f" ] && EXISTING+=("$f"); done
TARGET=()
[ -n "${GITHUB_SHA:-}" ] && TARGET=(--target "$GITHUB_SHA")   # الوسم على نفس الإيداع الذي بُني
REPO_SLUG="${GITHUB_REPOSITORY:-$(gh repo view --json nameWithOwner --jq .nameWithOwner 2>/dev/null || echo rad03i2/bakir)}"
if gh api "repos/$REPO_SLUG/releases/tags/$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" "${EXISTING[@]}" --clobber
else
  gh release create "$TAG" "${EXISTING[@]}" --title "المخزن $VER" --notes "$NOTES" --latest ${TARGET[@]+"${TARGET[@]}"}
fi
echo "تم: https://github.com/$REPO_SLUG/releases/tag/$TAG"
