#!/usr/bin/env bash
# ينشر Release على GitHub بملفات releases/ — يُشغَّل من جهاز يملك صلاحية الكتابة (gh auth login) أو من GitHub Actions
# (.github/workflows/release.yml، بالمتغير GH_TOKEN). الاستعمال:
#   scripts/publish-release.sh ["ملاحظات الإصدار"]     (دونها تُقرأ من RELEASE_NOTES.md)
# يظهر الإصدار فوراً في زر «تحديث التطبيق» بالتطبيقين (يقرآن releases/latest). (بيئات بلا صلاحية إنشاء Releases: ارفع الملفات يدوياً من صفحة Releases على GitHub.)
# الإصدار الجديد يُنشأ «تجريبياً» (prerelease: لا يراه التطبيقان)، وبعد اكتمال رفع الملفات الأساسية يُنشر آخر إصدار؛ فلا يصل للمستخدمين إصدار ناقص الملفات.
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
# ملفات لا يصح النشر بدونها (يعتمد عليها التطبيقان في التحديث)
REQUIRED=(Makhzan-win-Setup.exe "Makhzan-$VER.apk" releases.win.json SHA256SUMS.txt "Makhzan-$VER-full.nupkg")
TARGET=()
[ -n "${GITHUB_SHA:-}" ] && TARGET=(--target "$GITHUB_SHA")   # الوسم على نفس الإيداع الذي بُني
REPO_SLUG="${GITHUB_REPOSITORY:-$(gh repo view --json nameWithOwner --jq .nameWithOwner 2>/dev/null || echo rad03i2/bakir)}"
api() { gh api "repos/$REPO_SLUG/$1" "${@:2}"; }

if api "releases/tags/$TAG" >/dev/null 2>&1; then
  gh release upload "$TAG" "${EXISTING[@]}" --clobber          # إصدار موجود (ربما ناقص الملفات): نُكمله
else
  gh release create "$TAG" "${EXISTING[@]}" --prerelease --title "مخزن ئاڤا $VER" --notes "$NOTES" ${TARGET[@]+"${TARGET[@]}"}
fi

NAMES=$(api "releases/tags/$TAG" --jq '.assets[].name')
for r in "${REQUIRED[@]}"; do
  grep -qxF "$r" <<<"$NAMES" || { echo "ملف ناقص في الإصدار $TAG: $r — لم يُنشر" >&2; exit 1; }
done
ID=$(api "releases/tags/$TAG" --jq .id)
gh api -X PATCH "repos/$REPO_SLUG/releases/$ID" -F prerelease=false -f make_latest=true --silent
echo "تم: https://github.com/$REPO_SLUG/releases/tag/$TAG"
