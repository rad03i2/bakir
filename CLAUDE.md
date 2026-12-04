# المخزن — تعليمات العمل على المشروع

برنامج محاسبة مخازن عربي (RTL) بتطبيقين **أصليين** يتشاركان نفس صيغة البيانات والقواعد والهوية البصرية:
**ويندوز = C# / .NET 10 / Avalonia (XAML)**، **أندرويد = Kotlin / Jetpack Compose**.

## البنية
```
spec/      المتجهات الذهبية (vectors.json) + generate.js — مصدر الحقيقة لأرقام الحسابات
desktop/   حل .NET:  Core (منطق) ← Presentation (ViewModels) ← App (Avalonia)  + tests/ (Core, Presentation, App.Tests)
mobile/    Gradle:  :shared (منطق + عرض بلغة Kotlin نقية) ← :app (Compose)
supabase/  الباكند السحابي: migrations (SQL) + دوال Edge (Deno) + اختبارات + AGENT_PROMPT.md — عقد الـAPI في supabase/README.md
design/    أصول التصميم المشتركة: خط IBM Plex Sans Arabic + أيقونات Phosphor — build-assets.py يولّد ملفات التطبيقين
tools/     montage.py — يضمّ لقطات الشاشة جنباً إلى جنب للمراجعة البصرية
scripts/   test-all.sh و release.sh
legacy/    النسخة الأولى المختلطة (ويب + Go/WebView) — للمرجع فقط؛ spec/generate.js يستعمل web/js/core.js منها
docs/      DESIGN.md ولقطات الشاشة (android-*.png و win-*.png)
releases/  ملفات exe و APK الجاهزة + SHA256SUMS.txt
```

## القاعدة الذهبية: تطابق اللغتين
أي تغيير في **الحسابات أو الدمج أو الوصولات والتذكيرات أو قواعد التحقق** يجب أن يُطبَّق في C# **و** Kotlin **و** المنطق المرجعي
(`legacy/web/js/core.js`)، ثم `node spec/generate.js` لتحديث `spec/vectors.json`.
اختبارات اللغتين (`GoldenTests.cs` و`GoldenTest.kt`) تقرأ نفس الملف فيكشف أي اختلاف فوراً.
الأرقام المالية بـ `decimal` (C#) و`BigDecimal` (Kotlin) — لا `double`. التقريب: نصف للأعلى (`Numbers.R2`).
وكذلك طبقة العرض (`Presentation` في C# و`shared.presentation` في Kotlin): نفس الأسماء والنصوص والترتيب وكل منهما باختباراتها.

## أوامر
```bash
./scripts/test-all.sh            # كل الاختبارات
./scripts/release.sh             # يبني المثبّت Makhzan-win-Setup.exe (Velopack) وملفات التحديث والنسخة المحمولة و .apk (يحتاج vpk)
./scripts/publish-release.sh "ملاحظات"   # ينشر Release على GitHub ليظهر التحديث في التطبيقين (يلزم gh)
dotnet test desktop/Makhzan.sln  # C# فقط (تشمل اختبارات الواجهة وتلتقط صوراً)
(cd mobile && ./gradlew :shared:test :app:testDebugUnitTest)   # Kotlin فقط
python3 design/build-assets.py   # يعيد توليد الخط والأيقونات للتطبيقين (يحتاج npm مرة واحدة داخل design/)
supabase/tests/run_local.sh      # الباكند: الهجرات مرتين + 117 فحص SQL + setup_all + الصيانة + اختبار دخاني على محاكي (PostgreSQL محلي + deno)
supabase/build_setup.sh          # يعيد توليد supabase/setup_all.sql بعد أي تعديل على migrations/
```
متطلبات: .NET 10 SDK، JDK 17+، Android SDK (`ANDROID_HOME`، منصة 36 وbuild-tools 35)، node.
الإصدار في مكانين يجب أن يتطابقا (الإصدار الحالي 0.5.0؛ «تحديث التطبيق» يقارنه بوسم أحدث Release على GitHub): `desktop/Directory.Build.props` (`Version`) و`mobile/app/build.gradle.kts` (`versionName` و`versionCode`).

## اختبارات الواجهة (تعمل كلها على لينكس)
- **ويندوز / Avalonia**: `desktop/tests/Makhzan.App.Tests` يفتح `MainWindow` الحقيقي بلا شاشة (Avalonia.Headless + Skia).
  - `ScreenshotTests.cs`: يرسم كل صفحة ومحرر وحوار بالفاتح والداكن ويحفظ PNG في `MAKHZAN_SHOTS` (أو `bin/.../screenshots`).
    **راجع اللقطات بعينك بعد أي تعديل بصري** (`tools/montage.py out.png a.png b.png --w 800` لضمّ عدة لقطات).
  - `InteractionTests.cs`: ضغط مفاتيح (Ctrl+B/S/P/D1..D5/F وEsc وEnter) ونقر وكتابة ثم فحص النتيجة؛ وملف تالف لا يُكتب فوقه.
  - الربط مُترجَم (`AvaloniaUseCompiledBindingsByDefault`): خاصية ناقصة في الـ ViewModel = خطأ ترجمة، لا خطأ صامت. استعمل `x:DataType` في كل View.
- **أندرويد / Compose**: `ScreensTest.kt` (Robolectric + Roborazzi) يعرض الشاشات ويلتقط صوراً إلى `mobile/app/build/screenshots/`.
- أي لقطة جديدة تُنسخ إلى `docs/screenshots/` فقط عند الإصدار (أسماؤها `win-*.png` و`android-*.png`).
- exe ويندوز لا يمكن تشغيله على لينكس: الذي يُفحص هنا هو الواجهة نفسها (نفس الكود والأنماط)، لا الحزمة النهائية؛ شغّله على ويندوز قبل التسليم.

## دروس Avalonia و RTL (تعلّمناها بالتجربة — لا تُعد اكتشافها)
- النافذة `FlowDirection=RightToLeft`: `HorizontalAlignment=Left` تضع العنصر عند **بداية** السطر (يميناً)، وأول عمود في `Grid` يميناً،
  و`BorderThickness="0,0,1,0"` يرسم على اليسار، والـ `Margin/Padding` بإحداثيات معكوسة، وشريط التمرير العمودي يظهر يساراً.
- **الاتجاه الثنائي (Bidi)**: محرك نصوص Avalonia يتجاهل `LRI/PDI` و`LRE/PDF`. لعزل مقطع لاتيني/رقمي داخل نص عربي استعمل
  `Display.Ltr(text)` = `LRM + النص + RLM` (الـ RLM بعده يمنع اندماجه مع لاتيني يليه). أندرويد (Compose) يدعم العزل العادي.
  للأرقام الصرفة استعمل الصنف `num` (TextBlock بـ LTR) كي تبقى الإشارة السالبة والفواصل في مكانها.
- الأنماط بلا «خصوصية CSS»: **الأخير يغلب**، والأنماط المحلية داخل الـ View تغلب أنماط التطبيق. لا تضع `Foreground` على `TextBlock` عاماً (يحجب الوراثة من الأزرار).
- أي `Control` مخصّص حجمه 0 ما لم تُعطه `Width` أو تمدّه (`LevelBar` مثلاً).
- اختصارات لوحة المفاتيح بالأرقام تُكتب `Ctrl+D1` لا `Ctrl+1` (الثانية تُقرأ رمز المفتاح رقم 1 = Cancel ولا تعمل أبداً).
- `LinearGradientBrush` وغيره يُعرَّف في `Styles/Tokens.axaml` بفرش تتبع السمة؛ الألوان الفاتحة/الداكنة في `ThemeDictionaries`. لا ألوان ثابتة داخل الـ Views (عدا تراكبات الأبيض الشفاف فوق بطاقات التدرّج الداكنة).
- أغلب أنماط Fluent الافتراضية (تحديد القوائم، شريط التمرير، التقويم) تُضبط بمفاتيح الموارد في `Tokens.axaml` لا بتقليد القوالب.
- التقويم: `UiCulture.Apply()` يضبط ثقافة `ar-IQ` (أسماء أشهر وأيام عربية) **مع أرقام وفواصل ثابتة** (`NumberFormat` الثابت) كي لا يتأثر أي تحليل للأرقام.
- القوائم الطويلة: `ItemsControl` بقالب يحوي `ScrollViewer` و`VirtualizingStackPanel`؛ أوامر الصفوف عبر `$parent[ItemsControl].((vm:Type)DataContext).Command`.

## قواعد التصميم (واجهة)
- الهوية واحدة في التطبيقين: الخط IBM Plex Sans Arabic، أيقونات Phosphor (عادي + `-fill` للمحدد)، اللون الأساسي teal `#0F766E`،
  أخضر للبيع `#059669`، نيلي للشراء `#4F46E5`، أحمر للسالب `#E11D48`، برتقالي للتنبيه `#D97706`، وسمة داكنة كاملة.
- المكوّنات: بطاقات مدوّرة بظل ناعم، شارات ملونة، أقراص أيقونات، شريط مستوى للمخزون، حوارات كطبقات داخل النافذة، إشعارات منبثقة، حركة ظهور قصيرة.
- أي تغيير بصري في تطبيق يُقابَل بنظيره في الآخر ما أمكن، ويُراجع بلقطة شاشة قبل الالتزام.

## المزامنة اللحظية والإشعارات والتحديث (0.5.0)
- **المزامنة**: `SyncEngine` فيه دورة كاملة (`SyncAsync`: هوية + رفع + سحب + بصمة) ودورة **سريعة** (`SyncFastAsync`/`syncFast`: رفع + سحب فقط، والهوية والبصمة بمهلة 60/120 ثانية). `SyncCoordinator` (نسختان متطابقتان) يرفع بعد ~30ms من كل تعديل ثم يبثّ إشارة، ويسحب فوراً عند إشارة من جهاز آخر؛ وسحب احتياطي كل 20ث (5ث إن انقطع الوقت الفعلي).
- **الوقت الفعلي**: `RealtimeClient` (C# عبر `ClientWebSocket`، وKotlin عبر `RawWebSocket` بلا مكتبات) على قناة Broadcast **عامة** باسم `makhzan-<shopId>` بالمفتاح العام نفسه — لا إعداد في الباكند ولا بيانات في الرسالة (اسم المرسل وعدد التغييرات فقط).
  الخادم لا يقيّد القنوات العامة؛ سريّة المعرّف (UUID) هي الحماية، والبيانات تُسحب دائماً عبر RPC بصلاحيات المستخدم.
- **ملاحظة سباق**: وسم التعديل للرفع يسبق ظهور السجل في `Db` داخل قفل الحفظ؛ لذلك لا يمسح المحرك علامة سجل «ناقص» إلا بعد غيابه في 3 دورات مختلفة (اختبار `LiveSync` يضغط 20 تعديلاً متتالياً).
- **الإشعارات**: `ChangeNotifier` (C# و Kotlin بنصوص متطابقة) يحوّل `report.Incoming` إلى إشعارات بحسب `Access.CanSee`. ويندوز: `PopupNotifier` (نافذة منبثقة) + أيقونة الشريط + إغلاق النافذة يخفيها (`HideOnClose`) + `SingleInstance` توقظ النسخة المخفية. أندرويد: `SyncService` (خدمة أمامية `specialUse`) + `AndroidNotifier` + `BootReceiver`؛ والمحرك (`MakhzanViewModel`) يعيش في `MakhzanApplication` لا في ViewModel.
- **التحديث**: ويندوز المثبَّت بـ Velopack (`VelopackApp.Run()` أول `Main`، `GithubSource`) والمحمول بالطريقة القديمة؛ أندرويد `UpdateChecker`. أصول الإصدار: `Makhzan-win-Setup.exe`، `*-full.nupkg`، `releases.win.json`، `Makhzan-<ver>-windows-x64.exe` (للنسخ المحمولة القديمة)، `Makhzan-<ver>.apk`، `SHA256SUMS.txt`.
  ملفات `releases/` الثنائية الجديدة لا تُرفع إلى git (تُنشر على GitHub Releases) — انظر `.gitignore`.

## قواعد البيانات
- لا يُخزَّن أي رقم مشتق (المتوفر، الأرباح...): يُحسب من الحركات.
- كل سجل: `id` (UUID) + `updatedAt` (ms) + `deleted` (حذف ناعم). الدمج: الأحدث يفوز (LWW). لا حذف فعلي.
- ملف البيانات: ويندوز `%APPDATA%\Makhzan\data.json` (أو `MAKHZAN_DATA_DIR`)، أندرويد `files/data.json`. ملف تالف = لا نكتب فوقه أبداً.
- تفضيل المظهر (تلقائي/فاتح/داكن) في ويندوز: `ui.json` بجانب البيانات.
- منع الكمية السالبة (`Ledger.ProductGoingNegative`) عند الإضافة/التعديل/الحذف، ومنع حذف صنف عليه حركات.

## الباكند (Supabase)
- **العقد:** `supabase/README.md` هو مرجع الـAPI بين الباكند والتطبيقين (الدوال، الصلاحيات، بروتوكول المزامنة، قواعد العميل). أي تغيير في السلوك يُحدَّث فيه وفي التطبيقين معاً.
- كل الجداول في مخطط `app` الخاص؛ التطبيقان يستدعيان دوال `public.api_*` فقط (RPC). **مفتاح `service_role` وكلمات المرور وسرّ `CRON_SECRET` لا تدخل التطبيقين ولا المستودع ولا أي تقرير.**
- تغيير المخطط = ملف هجرة جديد **قابل لإعادة التشغيل** (بلا `drop`) ثم `supabase/build_setup.sh` و`supabase/tests/run_local.sh`.
- منطق الأرصدة (الدين السابق + المبيعات الآجلة + الزيادات − التسديدات − الخصومات، FIFO، أيام التأخير) و`normalize_phone` يُطبَّقان في SQL وC# وKotlin بنتائج متطابقة؛ أضف أي تغيير إلى المتجهات الذهبية.
- تجربة الإعداد على المشروع الحقيقي تتم بـ`supabase/AGENT_PROMPT.md` (وكيل متصفح) ثم تقريره؛ لا تعدّل لوحة Supabase يدوياً دون توثيق ذلك في README.

## ملاحظات بيئة السحابة
- Maven Central يردّ 429 أحياناً: أعد المحاولة، أو أضف مرآة `maven-central.storage-download.googleapis.com` في `~/.gradle/init.d`.
- Robolectric يحتاج `android-all-instrumented` في `~/.m2` (نزّله من المرآة إن فشل التحميل التلقائي).
- مفتاح التوقيع `mobile/app/sideload.keystore` تجريبي (كلمة المرور `android`) — للنشر العام أنشئ مفتاحاً خاصاً.
- بناء exe من لينكس يعمل (`dotnet publish -r win-x64` مع ReadyToRun) لكنه لا يُشغَّل إلا على ويندوز.
