#!/usr/bin/env bash
# ينشر Release على GitHub بملفات releases/ (يلزم gh مصادَق). الاستعمال: scripts/publish-release.sh "ملاحظات الإصدار" [فرع/Commit]
# يظهر الإصدار فوراً في زر «تحديث التطبيق» بالتطبيقين (يقرآن releases/latest).
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
REPO=rad03i2/bakir
NOTES=${1:-"الإصدار $VER"}
TARGET=${2:-$(git rev-parse HEAD)}
TAG="v$VER"

ID=$(gh api "repos/$REPO/releases/tags/$TAG" --jq .id 2>/dev/null || true)
if [ -z "$ID" ]; then
  ID=$(gh api -X POST "repos/$REPO/releases" -f tag_name="$TAG" -f target_commitish="$TARGET" -f name="المخزن $VER" -f body="$NOTES" -F draft=false -F prerelease=false --jq .id)
  echo "أُنشئ Release $TAG (id=$ID)"
fi
for f in releases/Makhzan-win-Setup.exe "releases/Makhzan-$VER-windows-x64.exe" "releases/Makhzan-$VER.apk" releases/SHA256SUMS.txt \
         releases/releases.win.json releases/RELEASES releases/*"$VER"*.nupkg; do
  [ -f "$f" ] || continue
  name=$(basename "$f")
  gh api -X DELETE "repos/$REPO/releases/assets/$(gh api "repos/$REPO/releases/$ID/assets" --jq ".[] | select(.name==\"$name\") | .id")" >/dev/null 2>&1 || true
  echo "رفع $name …"
  gh api -X POST -H "Content-Type: application/octet-stream" --input "$f" "https://uploads.github.com/repos/$REPO/releases/$ID/assets?name=$name" --jq .browser_download_url
done
echo "تم: https://github.com/$REPO/releases/tag/$TAG"
