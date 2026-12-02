# المخزن — تعليمات العمل على المشروع

برنامج محاسبة مخازن عربي (RTL) بتطبيقين **أصليين** يتشاركان نفس صيغة البيانات والقواعد:
**ويندوز = C# / .NET 10 / WPF**، **أندرويد = Kotlin / Jetpack Compose**.

## البنية
```
spec/      المتجهات الذهبية (vectors.json) + generate.js — مصدر الحقيقة لأرقام الحسابات
desktop/   حل .NET:  Core (منطق) ← Presentation (ViewModels) ← App (WPF)  + tests/
mobile/    Gradle:  :shared (منطق + عرض بلغة Kotlin نقية) ← :app (Compose)
scripts/   test-all.sh و release.sh
legacy/    النسخة الأولى المختلطة (ويب + Go/WebView) — للمرجع فقط؛ spec/generate.js يستعمل web/js/core.js منها
docs/      DESIGN.md ولقطات شاشة أندرويد
releases/  ملفات exe و APK الجاهزة + SHA256SUMS.txt
```

## القاعدة الذهبية: تطابق اللغتين
أي تغيير في **الحسابات أو الدمج أو CSV أو قواعد التحقق** يجب أن يُطبَّق في C# **و** Kotlin **و** المنطق المرجعي
(`legacy/web/js/core.js`)، ثم `node spec/generate.js` لتحديث `spec/vectors.json`.
اختبارات اللغتين (`GoldenTests.cs` و`GoldenTest.kt`) تقرأ نفس الملف فيكشف أي اختلاف فوراً.
الأرقام المالية بـ `decimal` (C#) و`BigDecimal` (Kotlin) — لا `double`. التقريب: نصف للأعلى (`Numbers.R2`).

## أوامر
```bash
./scripts/test-all.sh            # كل الاختبارات
./scripts/release.sh             # يبني releases/Makhzan-<ver>-windows-x64.exe و .apk
dotnet test desktop/Makhzan.sln  # C# فقط
(cd mobile && ./gradlew :shared:test :app:testDebugUnitTest)   # Kotlin فقط
```
متطلبات: .NET 10 SDK، JDK 17+، Android SDK (`ANDROID_HOME`، منصة 36 وbuild-tools 35)، node.
WPF يُترجم وينشر من لينكس (`EnableWindowsTargeting`)، لكنه **لا يُشغَّل** إلا على ويندوز.

## اختبارات الواجهة
- **WPF**: لا يمكن تشغيله على لينكس؛ `XamlTests.cs` يفحص كل Binding ومورد في ملفات XAML (أخطاء الربط في WPF صامتة).
  لا تُضف `{Binding X}` دون خاصية `X` في الـ ViewModel، ولا مورداً دون تعريفه. استعمل `d:DataContext` في كل View جديد.
- **Compose**: `ScreensTest.kt` (Robolectric + Roborazzi) يعرض الشاشات ويلتقط صوراً إلى `mobile/app/build/screenshots/`.

## قواعد التصميم والبيانات
- لا يُخزَّن أي رقم مشتق (المتوفر، الأرباح...): يُحسب من الحركات.
- كل سجل: `id` (UUID) + `updatedAt` (ms) + `deleted` (حذف ناعم). الدمج: الأحدث يفوز (LWW). لا حذف فعلي.
- ملف البيانات: ويندوز `%APPDATA%\Makhzan\data.json`، أندرويد `files/data.json`. ملف تالف = لا نكتب فوقه أبداً.
- منع الكمية السالبة (`Ledger.ProductGoingNegative`) عند الإضافة/التعديل/الحذف، ومنع حذف صنف عليه حركات.

## ملاحظات بيئة السحابة
- Maven Central يردّ 429 أحياناً: أعد المحاولة، أو أضف مرآة `maven-central.storage-download.googleapis.com` في `~/.gradle/init.d`.
- Robolectric يحتاج `android-all-instrumented` في `~/.m2` (نزّله من المرآة إن فشل التحميل التلقائي).
- مفتاح التوقيع `mobile/app/sideload.keystore` تجريبي (كلمة المرور `android`) — للنشر العام أنشئ مفتاحاً خاصاً.
