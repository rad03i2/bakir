#!/usr/bin/env bash
# يشغّل كل الاختبارات: المتجهات الذهبية، C# (Core + Presentation + واجهة Avalonia بلا شاشة)، Kotlin (shared + واجهة Compose).
# يحتاج: node، .NET 10 SDK، JDK 17+، ANDROID_HOME (لاختبارات واجهة أندرويد).
# لقطات شاشة ويندوز تُحفَظ في $MAKHZAN_SHOTS (أو desktop/tests/Makhzan.App.Tests/bin/**/screenshots)، وأندرويد في mobile/app/build/screenshots.
set -euo pipefail
cd "$(dirname "$0")/.."

echo "== المتجهات الذهبية محدّثة؟"
node spec/generate.js
git diff --exit-code spec/vectors.json

echo "== C# (ويندوز)"
dotnet test desktop/Makhzan.sln

echo "== Kotlin (أندرويد)"
(cd mobile && ./gradlew :shared:test :app:testDebugUnitTest)
echo "✔ كل الاختبارات نجحت"
