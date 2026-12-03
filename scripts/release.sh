#!/usr/bin/env bash
# يبني النسختين النهائيتين إلى releases/ مع مجاميع التحقق.
#   ويندوز: releases/Makhzan-<ver>-windows-x64.exe  (ملف واحد، بلا تثبيت .NET، كود ReadyToRun)
#   أندرويد: releases/Makhzan-<ver>.apk
set -euo pipefail
cd "$(dirname "$0")/.."
VER=$(grep -oP '(?<=<Version>)[^<]+' desktop/Directory.Build.props)
mkdir -p releases build

rm -rf build/publish-win
dotnet publish desktop/src/Makhzan.App -c Release -r win-x64 -o build/publish-win
cp build/publish-win/Makhzan.exe "releases/Makhzan-$VER-windows-x64.exe"

(cd mobile && ./gradlew :app:assembleRelease)
cp mobile/app/build/outputs/apk/release/app-release.apk "releases/Makhzan-$VER.apk"

(cd releases && sha256sum Makhzan-"$VER"* > SHA256SUMS.txt && cat SHA256SUMS.txt)
