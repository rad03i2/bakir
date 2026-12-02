#!/usr/bin/env bash
# يبني Makhzan.exe (ويندوز 64-بت) من أي نظام عليه Go — لا يحتاج ويندوز ولا مترجم C.
# الناتج: releases/Makhzan.exe
set -euo pipefail
cd "$(dirname "$0")/.."

# أيقونة + manifest (ترتيب المعرّفات: manifest=1، مجموعة الأيقونات=2 — يطابق iconResourceID في ui_windows.go)
if [ ! -f windows/rsrc_windows_amd64.syso ] || [ windows/icon.ico -nt windows/rsrc_windows_amd64.syso ]; then
  (cd /tmp && GOFLAGS=-mod=mod go run github.com/akavel/rsrc@v0.10.2 \
    -manifest "$OLDPWD/windows/app.manifest" -ico "$OLDPWD/windows/icon.ico" -arch amd64 \
    -o "$OLDPWD/windows/rsrc_windows_amd64.syso")
fi

mkdir -p releases
GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath \
  -ldflags="-H=windowsgui -s -w" -o releases/Makhzan.exe ./windows/
ls -la releases/Makhzan.exe
