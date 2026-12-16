# المخزن — تعليمات العمل على المشروع

برنامج محاسبة مخازن عربي (RTL) بتطبيقين **أصليين** يتشاركان نفس صيغة البيانات والقواعد والهوية البصرية:
**ويندوز = C# / .NET 10 / Avalonia (XAML)**، **أندرويد = Kotlin / Jetpack Compose**.

## البنية
```
spec/      المتجهات الذهبية (vectors.json) + generate.js — مصدر الحقيقة لأرقام الحسابات
desktop/   حل .NET:  Core (منطق) ← Presentation (ViewModels) ← App (Avalonia)  + tests/ (Core, Presentation, App.Tests)
mobile/    Gradle:  :shared (منطق + عرض بلغة Kotlin نقية) ← :app (Compose)
supabase/  الباكند السحابي: migrations (SQL) + دوال Edge (Deno) + اختبارات + AGENT_PROMPT.md — عقد الـAPI في supabase/README.md
design/    أصول التصميم المشتركة: خط IBM Plex Sans Arabic + أيقونات Phosphor — build-assets.py يولّد ملفات التطبيقين؛ sounds/ فيه العيّنات الصوتية (touch، payment_success، payment_failed، subscriber_added، notification من مستودع taha + open)
tools/     montage.py — يضمّ لقطات الشاشة جنباً إلى جنب للمراجعة البصرية
scripts/   test-all.sh و release.sh
legacy/    النسخة الأولى المختلطة (ويب + Go/WebView) — للمرجع فقط؛ spec/generate.js يستعمل web/js/core.js منها
docs/      DESIGN.md ولقطات الشاشة (android-*.png و win-*.png)
releases/  ملفات exe و APK الجاهزة + SHA256SUMS.txt
```

## القاعدة الذهبية: تطابق اللغتين
أي تغيير في **الحسابات أو الدمج أو الوصولات والتذكيرات أو قواعد التحقق أو حساب التريلات** يجب أن يُطبَّق في C# **و** Kotlin **و** المنطق المرجعي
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
python3 design/build-assets.py   # يعيد توليد الخط والأيقونات للتطبيقين (يحتاج npm مرة واحدة داخل design/؛ يعيد كتابة ملفات الخط بتغيّر ثنائي لا معنى له: ارجع عنه بـ git checkout إن لم تُغيّر الخط)
python3 tools/gen-baseline-prof.py # بعد ./gradlew :app:assembleRelease: يعيد توليد mobile/app/src/main/baseline-prof.txt بقواعد صريحة لكل صفوف التطبيق (الأنماط العامة com/bakir/** لا تتوسع في AGP هذا)
supabase/tests/run_local.sh      # الباكند: الهجرات مرتين + 122 فحص SQL + setup_all + الصيانة + اختبار دخاني على محاكي (PostgreSQL محلي + deno)
supabase/build_setup.sh          # يعيد توليد supabase/setup_all.sql بعد أي تعديل على migrations/
```
متطلبات: .NET 10 SDK، JDK 17+، Android SDK (`ANDROID_HOME`، منصة 36 وbuild-tools 35)، node.
الإصدار في مكانين يجب أن يتطابقا (الإصدار الحالي 0.8.0؛ «تحديث التطبيق» يقارنه بوسم أحدث Release على GitHub): `desktop/Directory.Build.props` (`Version`) و`mobile/app/build.gradle.kts` (`versionName` و`versionCode`).

## الإصدار والنشر (ليظهر «تحديث التطبيق» في التطبيقين)
1. ارفع الرقم في مكانيه (ملف `desktop/Directory.Build.props` و`mobile/app/build.gradle.kts`) وحدّث `RELEASE_NOTES.md` (نص الإصدار الذي يظهر على GitHub) وشغّل `./scripts/test-all.sh`.
2. `./scripts/release.sh` يبني ملفات `releases/` (يحمّل الإصدار السابق بقناة `win` ليولّد ملف فروقات صغيراً).
3. النشر على GitHub Releases (هو ما يقرؤه الزر): **جلسات Claude السحابية ممنوعة من إنشاء Releases** (HTTP 403 «not permitted for this session type») ومن تعديلها، ولا يُلتفّ على هذا المنع.
   - **تلقائياً (المعتمد)**: `.github/workflows/release.yml` (أضافه المالك في e6f97c0 وجُرّب فعلاً: أول تشغيل بنى ونشر v0.6.0 في نحو 4 دقائق) يبني وينشر عند دفع رقم إصدار لا Release كاملاً له على الفرع الافتراضي
     (يُنشأ تجريبياً ثم يُنشر آخر إصدار بعد اكتمال الملفات). المسار: ارفع الرقم + حدّث `RELEASE_NOTES.md` + ادفع ← ينشره GitHub ← يضغط المستخدم «تحديث» في التطبيقين. تحقّق منه بقراءة `gh api repos/rad03i2/bakir/releases/latest` (REST فقط؛ `gh release ...` يستعمل GraphQL الممنوع في جلسات Claude).
   - **لا تعدّل `.github/workflows/*` من جلسة Claude** (ولا تنشئ Releases): تعديلها من حساب المالك أو من وكيل متصفح بإذنه (انظر مثال البرومت في المحادثة: يفتح رابط `github.com/<repo>/new/<branch>?filename=…&value=…` المعبّأ مسبقاً). النسخة المرجعية `scripts/ci/release.yml` تبقى مطابقة للمُفعَّلة (`cmp`) وتُفحص بـ `actionlint`.
   - الفحص الآلي `.github/workflows/build.yml` أخضر (اختبارات + exe + APK) بعد استبدال `android-actions/setup-android` بقبول التراخيص يدوياً (8739c30).
   - يدوياً: `scripts/publish-release.sh` من جهاز عليه `gh auth login`، أو رفع ملفات `releases/` من صفحة Releases (التسمية `v<الإصدار>`).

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
- **المصطلحات (طلب العميل)**: «منتج/منتجات» لا «صنف/أصناف»، ولا كلمة «بند» أبداً (بند التريلة = «منتج»)، و«تريلة» لا «شاحنة». أسماء الشيفرة (`Product`...) لا تتغير، وصلاحيات الخادم نصوصها من الخادم.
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

## التريلات: حساب كل تريلة بوحدها (0.6.0)
طلب العميل (وهو قادم من ملف إكسل كان يعمل عليه): كل **تريلة** بحسابها المستقل: تاريخ دخول وتاريخ شراء وتاريخ انتهاء الكمية وتاريخ انتهاء التريلة، وربحها بمفردها، ومعها مصروفاتها وإيجارها.
- **كتلة الإكسل = تريلة**: «تاريخ التريلة من (…) لغاية (…)» ثم صف لكل صنف: المشترى وسعر الشراء، والمباع بشرائح أسعار (194 × 875 · 1106 × 850 …)، والمتوفر والباليتات، و«الربح» = المبيعات − الشراء (سالب حتى تُسترجع التكلفة).
- `TrailerReports` (C# و Kotlin) ≡ `trailerReports` في `legacy/web/js/core.js`: دفعات الشراء لكل صنف مرتّبة (دخول التريلة، وقتها، تاريخ الحركة، المعرّف) والمبيعات مرتّبة (التاريخ ثم المعرّف) تستهلك الدفعات الأقدم أولاً (**FIFO**)،
  وما زاد على المتوفر يُهمَل، وشراء بلا تريلة (أو تريلته محذوفة) دفعة بلا تريلة. المبيعات ليس لها `truckId`: النسبة للتريلة تُشتق دائماً بهذا الترتيب ولا تُخزَّن.
- **انتهاء الكمية** = تاريخ آخر بيع استنفد كل دفعات التريلة. **انتهاء التريلة** = الإغلاق اليدوي (`Extra.ClosedOn`) وإلا انتهاء الكمية؛ ومن دونهما فهي **جارية** (مدتها حتى اليوم).
- **الصافي** = المبيعات − (الشراء + الإيجار + المصروفات) ويقابل «الربح» في إكسل (سالب حتى تُسترجع التكلفة)، و**الربح** = المبيعات − تكلفة المباع − حصّة الإيجار والمصروفات بنسبة المباع من الشراء؛ للتريلة المباعة كلها يتساويان.
- الإيجار = `FreightCost` والمصروفات = `OtherCosts` (مقنَّعان بلا `finance.view`)، وتاريخ الشراء والإغلاق اليدوي في `Truck.Extra` (`purchasedOn`, `closedOn`) المخزَّن في عمود `extra` (jsonb) الموجود أصلاً في الخادم: لا هجرة ولا تغيير في الباكند
  (جُرّب على PostgreSQL: يصل `extra` لمن لا يملك `finance.view` ولا يُمسح عند دفع نسخة قديمة لا تعرفه). تاريخ بنود التريلة يتبع تاريخ شراءها (يُنقل معها عند تعديله).
- المتجهات الذهبية `trailers`: الحالة `excel-real` هي كتل العميل الفعلية الثلاث (مشتريات 5,519,120 / 5,485,720 / 5,523,304) ويفحص `generate.js` مطابقتها لأرقام إكسل قبل الكتابة؛ ثم حالة بإيجار ومصروفات وإغلاق يدوي، وحالة حدّية للترتيب والتوزيع.
- بلا `finance.view` لا تُعرض مبالغ التريلة أبداً (الكميات والتواريخ فقط). الواجهة تقول «تريلة» بدل «شاحنة» (مصطلح العميل)؛ أسماء الشيفرة والجداول ما زالت `truck`.

## السلاسة والأصوات والتحديث اليدوي والإشعارات (0.7.0)
طلب العميل: تسريع التطبيقين (أندرويد خصوصاً: «عدم السلاسة»)، وإزالة حركة الأرقام المتصاعدة، وسحب الشاشة للتحديث، وأصوات رسمية لكل شيء، وإشعارات أفضل. **لم يُجرَّب شيء من هذا على جهاز حقيقي** (لا أصوات مسموعة ولا قياس سلاسة).
- **أندرويد — أسباب التقطيع التي أُزيلت** (لا تُعدها): المزامنة كانت تجري على `Dispatchers.Main` (دمج + `AppState.of` + حفظ JSON مع fsync) ← `MakhzanViewModel.syncScope` على IO؛ `AppModel.now()` كان يشارك قفل الحفظ الثقيل مع خيط الواجهة ← `stampLock` مستقل؛
  مشتقات ثقيلة تُحسب أثناء التركيب (`accounts`، `TrailerReports.compute` في كل ضغطة بحث، لوحة الرئيسية) ← تُحسب مرة لكل حالة وتُسخَّن في الخلفية قبل النشر (`AppState.warm()` عبر `collectLatest` في الـViewModel، والشاشات تقرأ `state.dashboard/debtStats/trailerReports`)؛
  أنيميشن تُقرأ في التركيب (عدّاد `countUp`، `LevelBar`، `WeekBars`، الدونات) ← حُذفت؛
  بطاقة بصفوف كثيرة كانت عنصر LazyColumn واحداً (Column) فيُركَّب كل ما فيها دفعة واحدة (كشف حساب زبون بمئات القيود، يوم بعشرات الحركات) ← `cardRows` في `ui/components/LazyCards.kt`: كل صف عنصر Lazy والبطاقة تُرسم على شرائح (القائمة بلا `spacedBy`، والتباعد padding لكل عنصر)؛ `AnimatedContent` بانزلاق يعيد قياس شاشتين ← تلاشٍ 120ms. ملف `baseline-prof.txt` مولَّد (تُعاد توليده بعد إضافة صفوف كثيرة). R8 يبقى مُعطَّلاً (لا جهاز لتجربة الإصدار المُصغَّر).
- **ويندوز — أسباب البطء التي أُزيلت**: كل صفحات `PageViewModel` (8 + تفاصيل) كانت تعيد بناء قوائمها مع كل `AppModel.Changed` ولو مخفية، وصفحات التفاصيل المفتوحة (زبون/تريلة) تبقى مشتركة إلى الأبد (تسرّب يتراكم مع الاستعمال)
  ← `PageViewModel.IsActive` (المخفية «متّسخة» وتُبنى عند فتحها) و`Dispose()` عند إغلاق التفاصيل واستبدال الإطار؛ `BulkObservableCollection.ReplaceAll` (إشعار Reset واحد بدل إشعار لكل صف)؛ `AppModel.Now` بقفل مستقل؛ `PersistAsync` على `Task.Run` (التسلسل والنسخة اليومية كانتا على خيط الواجهة).
  قياس على 20 ألف حركة: معالجة تعديل واحد 40ms ← 4ms.
- **التحديث اليدوي** (`RefreshController` + `RefreshResult` في Kotlin وC# بالنصوص نفسها): مزامنة واحدة في كل مرة، المؤشر 0.7s حداً أدنى. أندرويد `PullToRefreshBox` حول محتوى `MainScaffold` كله (يعمل مع كل قائمة)؛ ويندوز زر `RefreshButton` + `F5`/`Ctrl+R` (بلا سحب لمسي: جُرّب `RefreshContainer` لكن لا يمكن اختبار تعارضه مع التمرير اللمسي على لينكس فأُزيل). للضرورة فقط: المزامنة اللحظية تبقى تلقائية.
- **الأصوات (0.7.2)**: أُلغيت الأصوات المولَّدة واعتُمدت عيّنات من مستودع العميل `rad03i2/taha` (`www/sounds`): `touch` ← نقرة/اختيار/تبويب/مفتاح، `payment_success` ← نجاح/تسديد، `subscriber_added` ← إضافة، `payment_failed` ← خطأ/حذف، `notification` ← إشعار (وصوت قناة أندرويد `changes_v4`)، ويبقى `open` القديم للانبثاق (ويندوز نسخة مقصوصة البداية 45ms). المفاتيح الباقية (`refresh`، `synced`، `warning`، `close`، `welcome`، `logout`) صامتة.
  المصدر الوحيد للربط `SoundCue.file` (Kotlin) و`SoundCue.File` (C#)؛ ملفات العيّنات في `design/sounds` + نسخها `mobile/app/src/main/res/raw/snd_<file>.wav` و`desktop/src/Makhzan.App/Assets/Sounds/<file>.wav` (يفحصها اختبار). مفتاح بلا عيّنة صامت. البنية: `SoundCue` وSoundGate وUiSounds/WinSoundPlayer (الأصوات تُحمَّل مسبقاً). ويندوز 0.7.3: `WinSoundPlayer` يبقي جهاز الصوت مفتوحاً (NAudio `WaveOutEvent` + `MixingSampleProvider`) فيبدأ الصوت فوراً بعد النقرة؛ `PlaySound` كان يفتح الجهاز عند كل صوت (تأخر محسوس) وبقي احتياطاً. النقرة المؤجَّلة (لمعرفة هل فُتحت نافذة) بأولوية `Send` لا `Background` (كانت تنتظر الرسم)..
  قواعد العميل: **أندرويد** زر «+» صوته الانبثاق وحده (`tapCue.mute()`)، وبقية النوافذ (تريلة/بيع/شراء/تسديد) بلا صوت فتح فتبقى النقرة الجديدة وحدها (فتح/إغلاق `overlay` يُصدر صوتاً لورقة `QuickAdd` فقط). **ويندوز** الزر الذي يفتح نافذة يُصدر صوت الانبثاق وحده (النقرة تُؤجَّل وتُلغى إن فُتحت نافذة: `DialogHost.LastOpenedMs`)، والأصوات تُحمَّل مسبقاً عند الإقلاع.
  خطّافات النقر (أندرويد `Modifier.tapSounds()` + `TapCue`، وويندوز `Button.ClickEvent`) باقية كما وُصفت: `tapSounds` يراقب الرفع «المستهلَك» بلا تحريك أكثر من حد اللمس؛ الصوت الأدق عبر `LocalTapCue.current.next(SoundCue.X)`؛ النتائج عبر `vm.notify(text, isError, cue)` وويندوز `INotificationService.Show(msg, isError, cue)`.
- **الإشعارات (0.7.4)**: تظهر **في كل الحالات**: أندرويد إشعار نظام دائماً (حتى والتطبيق مفتوح) + رسالة داخلية إن كان ظاهراً؛ ويندوز النافذة المنبثقة دائماً (حتى والنافذة نشطة). **من فعلها يظهر في العنوان** («باكر: بيع جديد») عبر إشارة الوقت الفعلي (صالحة 60ث؛ السحب الدوري بلا اسم).
- **الإشعارات**: `ChangeNotice.Target`/`NoticeTarget` (customer:id، truck:id، transactions، inventory، customers، trucks؛ فارغ = الرئيسية) متطابق في اللغتين. أندرويد: قناة `changes_v4` بصوت `snd_notification` (صوت القناة يتثبّت عند إنشائها: عند اعتماد صوت إشعار جديد ابنِ قناة بمعرّف جديد واحذف القديمة)، مجموعة + ملخص (`GROUP_ALERT_CHILDREN` فالصوت للأبناء فقط)، النقر يفتح الصفحة (`EXTRA_TARGET` ← `vm.openTarget`)، وتُمسح عند فتح التطبيق.
  ويندوز: `PopupNotifier` بالنقر يستدعي `ShellViewModel.OpenNotice(key)`.

## وصل الصورة والمنتجات الجاهزة والإشعارات الخلفية (0.7.5)
- **وصل الصورة**: `ReceiptCard` (Kotlin `presentation/ReceiptCard.kt` ≡ C# `ReceiptCard.cs`) = محتوى بيع/قبض/تذكير/كشف (`ReceiptCards.sale/payment/reminder/statement`) يضعه `Messaging` في `ComposedMessage.card`؛ الاسم الظاهر `ReceiptBrand` (اسم المحل من الخادم، وإن كان «المخزن» الافتراضي فـ«مخزن آفا»)؛ رمز الحساب في الكشف = أول 6 خانات من معرّف الزبون (لا حقل كود في النموذج). النص المرافق للكشف قصير (الجدول في الصورة).
  أندرويد يرسمها بـ`ReceiptImage` (Canvas + StaticLayout + خط IBM Plex، عرض 1080) ويشاركها `Launch.whatsappImage`: `ACTION_SEND` image/png + `EXTRA_TEXT` + `jid=<رقم>@s.whatsapp.net` + حزمة `com.whatsapp` ثم `com.whatsapp.w4b` (مسار FileProvider `receipts` و`<queries>` في المانيفست)؛ إن لم يكن واتساب مثبّتاً رجع لرابط wa.me بالنص. **لم تُجرَّب على جهاز حقيقي** (إرفاق `jid` سلوك غير موثّق رسمياً لواتساب).
  ويندوز يرسمها بـ`ReceiptCardView.axaml` + `ReceiptImageRenderer` (نافذة مخفية خارج الشاشة + `LayoutTransformControl` ×2 + `RenderTargetBitmap`، ألوان ثابتة عمداً) وتُنسخ إلى الحافظة (`ILauncher.CopyImageAsync`) مع فتح المحادثة؛ لا إرفاق تلقائي في واتساب ويندوز.
- **المنتجات الجاهزة**: `ProductCatalog` (Kotlin وC#) = 11 اقتراحاً من كتل إكسل العميل تظهر كأزرار في «منتج جديد» (الأسماء غير الموجودة فقط)، و`iconKey(name)` يشتق أيقونة (water-bottle، water-bottle-large، glass-cup، local-drink) من الاسم (لا حقل في الخادم). الأيقونات من Material Symbols (Apache-2.0) في `design/product-icons/` يحوّلها `build-assets.py` إلى شبكة 256 ضمن `Ph`/`PhIconData`.
- **أندرويد: صوت النقر** `tapSounds()` يتجاهل «الرفع» المُصطنع الناتج عن إلغاء اللمس بإيماءة النظام (حدث بلا `motionEvent` حقيقي).
- **أندرويد: الإشعارات خارج التطبيق** (`BackgroundGuard.kt`): بلا FCM في المشروع، فالاعتماد على الخدمة الأمامية + `KeepAliveReceiver` (منبّه `setAndAllowWhileIdle` كل ~4 دقائق) + `PullJobService` (JobScheduler دورية 15 دقيقة، `setPersisted`) + `onTaskRemoved`/`MY_PACKAGE_REPLACED` لإعادة التشغيل + طلب استثناء توفير البطارية بعد الدخول (مرة) وحالته في «المزيد» + زر «التشغيل التلقائي» لشاشات الشركات المصنِّعة. الحد المعروف: بعض الأجهزة تقتل كل ذلك دون إذن المستخدم؛ الحل الكامل الوحيد دفع FCM (يحتاج مشروع Firebase وتعديل الباكند) ولم يُنفَّذ. **لم يُجرَّب على جهاز حقيقي.**
- «خصم» أُزيل زراً من ملف الزبون في التطبيقين (نوع الدفعة `Discount` يبقى في البيانات والحسابات والكشف).

## الدخول والمالك (0.8.0)
- **الدخول إلزامي** (شاشة `LoginScreen.kt` ≡ `LoginView.axaml`: رأس تدرّج + «مخزن آفا» + حقلا اسم المستخدم وكلمة المرور + عين `RevealPassword`) ولا **تسجيل خروج** في التطبيقين (أُزيل الزر و`MoreViewModel.LogoutCommand` و`MakhzanViewModel.logout`)؛ انتهاء الجلسة/تعطيل الحساب يعيدان لشاشة الدخول كما كان.
- **المالك (باكر)**: `MeInfo.IsOwner/isOwner` من `api_me` (`is_owner`، وnull لخادم قديم ⇒ كل مدير مالك). `Access.CanManageUsers = IsManager && (IsOwner ?? true)`. الخادم: `app.is_owner(profile)` = مدير و`created_by = id` (من أنشأه `bootstrap_first_manager`)؛ `api_list_users/api_list_devices` ودالة `admin-users` ترفض غير المالك (هجرة `20261215000001_owner.sql` + إعادة نشر الدالة؛ برومت `supabase/DEPLOY_OWNER_PROMPT.md`). تصفير الباكند وإنشاء باكر: `supabase/RESET_PROMPT.md`.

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
