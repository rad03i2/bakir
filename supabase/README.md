# المخزن — الباكند (Supabase)

قاعدة البيانات السحابية المشتركة بين تطبيقي **ويندوز** و**أندرويد**: حسابات المدير والمشرفين وصلاحياتهم، مزامنة البيانات بين الأجهزة،
ديون الزبائن والأرصدة، طابور التذكيرات (واتساب)، والإحصاءات. التطبيقان يعملان دون إنترنت على نسخة محلية كاملة ويتزامنان مع هذا الباكند.

> هذا المجلد هو **مصدر الحقيقة** لعقد الـAPI بين الباكند والتطبيقين. أي تغيير في السلوك هنا يجب أن يقابله تغيير في التطبيقين
> (C# و Kotlin) وفي المتجهات الذهبية `spec/` عند مسّ الحسابات.

## المحتويات

```
supabase/
├─ migrations/        5 ملفات SQL مرقَّمة، كلها قابلة لإعادة التشغيل (create … if not exists / create or replace)
├─ setup_all.sql      المجمَّع من الملفات الخمسة في ملف واحد ومعاملة واحدة (مولَّد: ./build_setup.sh — لا يُعدَّل يدوياً)
├─ functions/         دالتا Edge (Deno): admin-users و send-reminders
├─ config.toml        verify_jwt = false للدالتين (تتحققان من الهوية بنفسيهما)
├─ maintenance/       delete_smoke_shop.sql (تنظيف الاختبار) و wipe_business_data.sql (تصفير بيانات محل قبل التسليم)
├─ tests/             verify.sql (122 فحصاً SQL) · smoke.js (اختبار HTTP شامل) · shim/ (محاكي Supabase محلي) · run_local.sh
└─ AGENT_PROMPT.md    برومت وكيل المتصفح الذي يُعِدّ مشروع Supabase بالكامل ويتحقق منه
```

## الإعداد على مشروع Supabase

**الطريقة الموصى بها:** سلّم `AGENT_PROMPT.md` لوكيل المتصفح (Claude في Chrome) — ينفّذ كل الخطوات ويتحقق ويعيد تقريراً بصيغة ثابتة.

الخطوات يدوياً (ملخص): تفعيل الإضافتين `pg_cron` و`pg_net` ← تشغيل `setup_all.sql` في محرر SQL ← إغلاق التسجيل العام في Auth ←
إنشاء حساب المدير من Authentication ثم `select app.bootstrap_first_manager('<email>', '<اسم المحل>', '<اسم المدير>');` ←
نشر الدالتين مع **إيقاف Verify JWT** ← ضبط `app.app_config.functions_base_url` و`cron_secret` وسرّ `CRON_SECRET` للدالتين ←
تشغيل `tests/verify.sql` (المتوقع: 122 نجح، 0 فشل) ← `tests/smoke.js` على محل اختبار ثم `maintenance/delete_smoke_shop.sql`.

## التصميم والأمان

- كل الجداول في مخطط خاص **`app`** غير مكشوف عبر REST، مع تفعيل RLS **وبلا أي سياسات ولا صلاحيات** لـ anon وauthenticated.
  الوصول الوحيد عبر دوال RPC في `public` من نوع `security definer` و`set search_path = ''` تفحص الهوية والصلاحيات بنفسها.
- دوال `api_*` يستدعيها المسجَّلون (`authenticated`) فقط (`api_ping` مفتوحة أيضاً). دوال `svc_*` لـ `service_role` فقط (تستعملها دوال Edge).
- محل متعدد المستأجرين (`shop_id` في كل جدول وقيود مفاتيح أجنبية مركّبة) رغم أن المشروع اليوم لمحل واحد.
- **لا يُخزَّن أي رقم مشتق** (المتوفر، الأرباح، رصيد الزبون): يُحسب من الحركات، في التطبيقات وفي الخادم بالقاعدة نفسها (انظر «الأرصدة»).
- كل سجل: `id` (UUID من التطبيق) + `updated_at` (مللي ثانية من التطبيق، الأحدث يفوز LWW) + `deleted` (حذف ناعم، لا حذف فعلي أبداً)
  + `server_ts` (توقيت الخادم عند آخر كتابة — مؤشر المزامنة) + `extra` (jsonb لإضافات مستقبلية بلا تغيير في القاعدة).
- سجل تدقيق تلقائي (`api_audit_log`): من عدّل أو حذف ماذا ومتى (يُحتفظ به 400 يوماً).

## الأدوار والصلاحيات

- **المالك (`is_owner`، «باكر»)**: المدير الأساسي الذي أُنشئ بـ `app.bootstrap_first_manager` (`created_by = id`). **وحده** يرى «المستخدمون والصلاحيات» والأجهزة ويستدعي `admin-users`
  (إنشاء/تعديل/تعطيل/كلمة المرور). `api_me` و`svc_get_profile` يعيدان `is_owner`؛ `api_list_users` و`api_list_devices` ودالة `admin-users` ترفض غيره (403).
- **المدير (`manager`)**: كل صلاحيات العمل. المدراء الذين ينشئهم المالك لا يديرون المستخدمين (`is_owner = false`). يمكن وجود أكثر من مدير؛
  لا يخفض نفسه ولا يعطّل نفسه، ولا يُترك المحل بلا مدير فعّال. المستخدمون **يُعطَّلون ولا يُحذفون**.
- **تعدد الأجهزة**: الحساب الواحد يدخل من أي عدد من الأجهزة معاً (لكل جهاز جلسته ورمز تحديثه ورمز جهازه A/B/… في `app.devices`)؛ التطبيقان لا يستدعيان `/auth/v1/logout` (نطاقه الافتراضي عام ويُنهي كل الجلسات). في لوحة Supabase يجب أن يبقى «Single session per user» (Authentication ← Sessions، من خطة Pro) **مطفأً**.
- **المشرف (`supervisor`)**: صلاحيات يحددها المدير (أو «كلها» = مثل المدير عدا إدارة المستخدمين).

| المفتاح | المعنى |
|---|---|
| `products.*` `sales.*` `purchases.*` `trucks.*` `customers.*` `payments.*` | كل مجموعة: `view` عرض · `create` إضافة · `edit` تعديل · `delete` حذف |
| `reminders.send` | إرسال التذكيرات والوصولات (يرى الطابور) |
| `reminders.manage` | إعدادات التذكير وتوليده |
| `finance.view` | رؤية أسعار الشراء وتكاليف الشاحنات (الأرباح) |
| `reports.view` | التقارير والإحصائيات — **للواجهة فقط** (البيانات نفسها محكومة بصلاحيات العرض أعلاه) |
| `settings.edit` | اسم المحل وهاتفه وعنوانه وإعدادات الوصل |
| `users.manage` | للمدير فقط ولا يُمنح لمشرف |

**الصلاحيات الضمنية للمشرف** (تُحسب في `effective_permissions`): إضافة/تعديل/حذف مورد ⇒ عرضه · المبيعات/المشتريات/الشاحنات ⇒ عرض الأصناف ·
المشتريات ⇒ عرض الشاحنات · المبيعات/الدفعات ⇒ عرض الزبائن · عرض الزبائن ⇒ عرض دفعاتهم (لحساب الرصيد).
واجهة التطبيق تبني القوائم والأزرار على `effective_permissions` من `api_me`، والخادم يفرضها دائماً (الواجهة ليست حماية).

**أي صلاحية تحكم أي كتابة:** `products` ← `products.*` · `customers` ← `customers.*` · `trucks` ← `trucks.*` · `payments` ← `payments.*` ·
`transactions`: البيع ← `sales.*` · الشراء المرتبط بشاحنة (`truck_id`) ← `trucks.*` · الشراء بلا شاحنة ← `purchases.*`
(عند التعديل تُفحص الفئتان القديمة والجديدة، ولا يتغير `type` أبداً) · `outbound_messages` ← `reminders.send|manage`
(أو `sales.create|payments.create` للوصولات والكشوفات). الفعل: `create` للجديد أو الاستعادة، `delete` عند `deleted: true`، وإلا `edit`.

**القراءة (pull):** الأصناف والحركات تحتاج `products.view` (المخزون يعتمد على كل الحركات) · الزبائن `customers.view` ·
الدفعات `payments.view` · الشاحنات `trucks.view` · الرسائل `reminders.send|manage`. جدول لا يحق لك رؤيته يرجع مصفوفة فارغة.
**بلا `finance.view`:** `products.buy_price` و`trucks.freight_cost` و`trucks.other_costs` وسعر حركات **الشراء** تصل `null`، ولا يمكن الكتابة فوقها.

القوالب الجاهزة (تعيدها `api_permission_catalog`): `all` · `accountant` · `cashier` · `warehouse` · `viewer`.

## واجهة التطبيقات

### الاتصال والهوية

- العنوان: `https://<ref>.supabase.co`. المفتاح العام (`sb_publishable_…` أو مفتاح `anon` القديم) **يُضمَّن في التطبيقين**؛ هو معرِّف عام وليس سراً.
  **مفتاح `service_role`/`secret` لا يدخل أي تطبيق أو مستودع أبداً.**
- كل طلب: ترويسة `apikey: <المفتاح العام>`؛ وبعد الدخول `Authorization: Bearer <access_token>` (ولا تُرسَل المفتاح العام نفسه كـ Bearer).
- الدخول: `POST /auth/v1/token?grant_type=password` بجسم `{"email","password"}` ← `access_token` (JWT ساعة) و`refresh_token`.
  التجديد: `POST /auth/v1/token?grant_type=refresh_token` بجسم `{"refresh_token"}`. خزّن الـrefresh token في مخزن آمن (Keystore/DPAPI).
- **اسم المستخدم:** المشرف الذي ينشئه المدير باسم مستخدم يُسجَّل في Auth ببريد داخلي `<username>@<USERNAME_EMAIL_DOMAIN>`
  (الافتراضي `users.makhzan.invalid`؛ القيمة الفعلية يذكرها تقرير الإعداد). شاشة الدخول: إن لم يحتوِ المُدخَل على `@` فحوِّله إلى هذا البريد.
  الأسماء بأحرف صغيرة `[a-z0-9][a-z0-9._-]{2,29}`.
- أول استدعاء بعد الدخول: `api_me` (الهوية والصلاحيات والمحل والإعدادات وفرق الساعة).

### الدوال (POST `/rest/v1/rpc/<name>` بجسم JSON بأسماء الوسائط)

| الدالة | الوسائط (الافتراضي) | من يستدعيها | الناتج |
|---|---|---|---|
| `api_ping` | — | بلا دخول | `{ok, server_time, server_ms}` |
| `api_me` | — | أي عضو فعّال | `{server_time, server_ms, user{id,email,full_name,phone,role,preset,active,permissions[],effective_permissions[]}, shop{id,name,phone,address,currency_code,currency_symbol,timezone,settings{reminders{…},receipt{…}}}, config{schema_version,min_client_version}}` |
| `api_register_device` | `p_device_id uuid`, `p_name=''`, `p_platform='other'` (`windows`\|`android`), `p_app_version=''` | عضو | `{device_id, code, server_time}` — `code` = `A`..`Z` ثم `AA`.. لترقيم الوصولات |
| `api_team` | — | عضو | `[{id,full_name,role,active}]` (للعرض «من أضاف») |
| `api_permission_catalog` | — | عضو | `{groups[{key,label,permissions[{key,label}]}], presets[{key,label,permissions[]}]}` |
| `api_sync_pull` | `p_since timestamptz=null`, `p_limit int=1000` (حتى 5000 لكل جدول) | عضو | `{server_time, has_more, next_since, products[], customers[], trucks[], transactions[], payments[], outbound_messages[]}` |
| `api_sync_push` | `p_changes jsonb` (≤ 500 صف) | عضو | `{server_time, applied{جدول:عدد}, skipped{…}, rejected[{table,id,code,message,constraint}]}` |
| `api_customer_balances` | `p_as_of date=null` (اليوم بتوقيت المحل) | `customers.view` | `{as_of, customers[{customer_id,balance,total_sales,total_paid,total_discounts,last_sale_date,last_payment_date,oldest_unpaid_date,overdue_days}]}` |
| `api_stats` | — | عضو | `{server_time, tables{جدول:{total,active,last_server_ts,checksum}}, negative_stock_products, debts{receivable,customers_with_debt,customers_overdue}, queued_reminders}` (`tables` تضم الجداول المرئية لك فقط، والحقول `negative_stock_products` و`debts` و`queued_reminders` تكون `null` إن لم تملك صلاحيتها) |
| `api_generate_reminders_now` | `p_ignore_repeat=false` | `reminders.send\|manage` | `{created, server_time}` |
| `api_update_shop` | `p_patch jsonb` | انظر أدناه | كائن المحل المحدَّث |
| `api_list_users` | — | مدير | `[{id,email,full_name,phone,role,preset,permissions,effective_permissions,active,created_at,last_sign_in_at,devices}]` |
| `api_list_devices` | — | مدير | `[{id,code,name,platform,app_version,user_id,user_name,last_seen_at,created_at}]` |
| `api_audit_log` | `p_limit=100` (≤500), `p_before bigint=null` | مدير | `[{id,at,actor,actor_name,table,row_id,op,changes}]` الأحدث أولاً؛ للصفحة التالية مرّر آخر `id` في `p_before` |

`api_update_shop`: مفاتيح `p_patch` — `name` `phone` `address` `timezone` `receipt{footer,show_balance}` تحتاج `settings.edit`؛
`reminders{enabled,auto_send,min_balance,min_days,repeat_every_days,hour_local,template}` تحتاج `reminders.manage`.
**العملة ثابتة** (`IQD` / رمز `د.ع`) ولا تتغير من التطبيقات. افتراضيات التذكير: `enabled=false` `auto_send=false` `min_balance=1` `min_days=7`
`repeat_every_days=7` `hour_local=9` وقالب نص عربي فيه `{name} {amount} {currency} {shop} {days}`.

### الأخطاء

- PostgREST: جسم الخطأ `{"code":"<SQLSTATE>","message":"…","details":null,"hint":null}`. `message` يبدأ بكلمة ثابتة يعتمد عليها التطبيق:

| الحالة | SQLSTATE | الرسالة | سلوك التطبيق |
|---|---|---|---|
| 401 من البوابة | — | `JWT expired` أو توكن غير صالح | جدّد التوكن بالـrefresh token مرة واحدة ثم أعد الطلب، وإلا اطلب تسجيل الدخول |
| 401/403 | `42501` | `not_authenticated` · `not_a_member` | الجلسة غير صالحة ← كما سبق |
| 403 | `42501` | `account_disabled` | عُطِّل الحساب ← اخرج وامسح النسخة المحلية السحابية |
| 403 | `42501` | `permission_denied: <المفتاح>` | الميزة خارج صلاحيتك |
| 400 | `22023` | `invalid: …` · `too_many_rows` · `invalid_permission: …` | خطأ في الطلب (خلل برمجي أو إدخال) |
| 5xx / انقطاع | — | — | أعد المحاولة لاحقاً بتأخير متزايد؛ الطابور المحلي لا يضيع |

- داخل `rejected` (حالة HTTP تبقى 200، وكل سجل معزول): `code` = `permission_denied` (ارجع لحالة الخادم عند السحب وأعلم المستخدم) ·
  `missing_reference` (الأب غير موجود — ارفع الأب أولاً ثم أعد) · `invalid` (قيد أو قيمة خاطئة — أظهر `message`) · `conflict` · `error`.
  `constraint` اسم القيد المخالَف (`tx_paid_le_total` ونحوه).

### دوال Edge (إدارة المستخدمين والإرسال)

`POST https://<ref>.supabase.co/functions/v1/<name>` برأس `Authorization: Bearer <access_token المدير>` و`Content-Type: application/json`.
الرد دائماً `{"ok":true,…}` أو `{"ok":false,"error":{"code","message"}}`. الدالتان تتحققان بنفسيهما: التوكن صالح ← صاحبه **مدير فعّال** ← الهدف في محله.

**`admin-users`**
- `{"action":"create","email" | "username","password"(8–72),"full_name"(≤100),"role":"manager"|"supervisor","permissions":[…],"preset","phone"}`
  ← `{ok, user{id,shop_id,email,full_name,phone,role,preset,active,permissions,effective_permissions}}`. يُنشئ حساب Auth مؤكَّداً ثم الملف، ويتراجع عن الحساب إن فشل الملف.
- `{"action":"update","user_id", …(full_name|phone|role|permissions|preset|active)}` ← `{ok,user}`. التعطيل يحظر الدخول في Auth أيضاً (`ban_duration`) ويرفضه الـAPI فوراً حتى بتوكن ساري.
- `{"action":"set_password","user_id","password"}` ← `{ok:true}`. (إعادة تعيين كلمة المرور يقوم بها مدير؛ لا بريد استرجاع في الخطة المجانية.)
- رموز الخطأ: `unauthenticated` 401 · `forbidden` 403 · `invalid` 400 · `email_exists` 409 · `auth_error` 400 · `not_found` 404 · `conflict` 409 · `db_error` 500 · `auth_update_failed` 502.

**`send-reminders`** — يستدعيها cron كل ساعة (برأس `x-cron-secret`) أو مدير يدوياً. معطّلة (`{ok:true,enabled:false}`) ما لم تُضبط أسرار
`WHATSAPP_TOKEN` و`WHATSAPP_PHONE_NUMBER_ID` (و`WHATSAPP_TEMPLATE_NAME` الافتراضي `payment_reminder` بثلاثة متغيرات: الاسم، المبلغ مع العملة، المحل).

### المزامنة

**الجداول:** `products` · `customers` · `trucks` · `transactions` · `payments` · `outbound_messages` (بهذا الترتيب أيضاً عند الرفع).

**السحب (pull)** — حلقة التطبيق:
```
since = المؤشر المحفوظ − 5 دقائق          (أو null في أول مزامنة)
حلقة:  r = api_sync_pull(since, 1000)
       ادمج صفوف r (الدمج متكرر الأمان)
       إن r.has_more:  since = r.next_since  وكرّر
المؤشر المحفوظ = r.server_time من آخر صفحة
```
- الـ5 دقائق تغطي كتابات تأخر تثبيتها؛ والتقييم `server_ts >= since` شامل (الصفوف المتكررة طبيعية).
- **تعامل مع كل التوقيتات نصوصاً معتمة** (ميكروثانية) ولا تحوّلها إلى `Date` وتعيد كتابتها، إلا لطرح الدقائق الخمس.

**الرفع (push)** — `p_changes = {"device_id": "<uuid>", "products":[…], "customers":[…], "trucks":[…], "transactions":[…], "payments":[…], "outbound_messages":[…]}`:
- حتى **500 صف** في الاستدعاء (وإلا `too_many_rows`). قسّم الأكبر بحيث تسبق الآباء (الأصناف/الزبائن/الشاحنات) أبناءها (الحركات والدفعات).
  داخل الاستدعاء الواحد يطبّق الخادم الجداول بالترتيب أعلاه.
- **الأحدث يفوز:** يُطبَّق الصف إن كان `updated_at` الوارد **أكبر تماماً** من المخزَّن؛ وإلا `skipped` (التعادل يبقي ما في الخادم) — فالرفع المتكرر آمن.
- الصف الجزئي يندمج مع الموجود (أرسل الأعمدة التي تغيّرت + `id` + `updated_at`). `null` الصريح يفرّغ **الأعمدة التي تقبل null فقط**
  (`customers.opening_date` · `trucks.arrived_time` · `transactions.customer_id|paid_amount|truck_id|device_id` · `payments.device_id` · وبعض أعمدة الرسائل) ويُهمَل لغيرها.
- `updated_at` أكبر من الخادم بـ10 دقائق يُقصّ إلى «الآن + 10 دقائق». `shop_id` و`server_ts` و`created_*` و`updated_by` يملؤها الخادم (تُهمَل إن أُرسلت).

**قواعد العميل (إلزامية للتطابق):**
1. `updated_at = max(الآن + فرق_الساعة, updated_at السابق + 1)`؛ `فرق_الساعة = server_ms − ساعة الجهاز` من `api_ping` أو `api_me`. هكذا لا يخسر جهاز ساعته متأخرة.
2. الأرقام المالية والكميات تُقرأ **عشرية دقيقة** (`decimal` / `BigDecimal`) لا `double`.
3. دمج المحلي: اقبل صف الخادم إن كان `updated_at` الخادم ≥ المحلي أو لم يكن للمحلي تعديل معلَّق؛ وإلا أبقِ المحلي (سيُرفع).
4. القيمة `null` في عمود مُخفى (بلا `finance.view`) تعني «غير متاح» لا «صفر»؛ لا ترسله ولا تعرضه كـ0. وعند إنشاء حركة شراء وسعرها مخفي أرسل `price: 0`.
5. جدول فرغ في الرد لأن صلاحيته سُحبت: **امسحه محلياً** عند تغيّر `effective_permissions`.
6. الحذف الناعم فقط (`deleted: true`)؛ لا تحذف سجلاً محلياً بعد المزامنة، واخفِ المحذوف في الواجهة.
7. ما يُرفض بـ`permission_denied` أو `invalid` لا تعد رفعه تلقائياً: أعد جلب حالة الخادم وأظهر السبب للمستخدم.
8. اجعل طابور التعديلات المعلَّقة **دائماً على القرص**؛ انقطاع الشبكة لا يضيّع شيئاً. أعد المحاولة بتأخير متزايد.
9. سجّل الجهاز (`api_register_device`) عند كل تشغيل وخزّن `code`. رقم الوصل `CODE-NNNN` (مثل `A-0001`) بعدّاد محلي لكل جهاز (أكبر رقم موجود بهذا الرمز + 1).
10. بصمة التحقق: من وقت لآخر قارن `api_stats().tables[t].checksum` بما تحسبه محلياً — `md5` لسلسلة `id:updated_at:t|f` لكل سجل (بما فيها المحذوف)
    مرتَّبة بالمعرّف (مقارنة ordinal للنص بأحرف صغيرة = ترتيب بايتات UUID) ومفصولة بفاصلة. الاختلاف ← سحب كامل `since=null` ودمج.
11. **التزامن اللحظي اختياري:** الخادم يبثّ حدث `changed` على قناة Realtime الخاصة `shop:<shop_id>` بعد كل رفع ناجح (يحتاج الملف 5)؛
    إن لم يُستعمل فاسحب دورياً كل 15–30 ثانية وعند فتح التطبيق وبعد كل رفع.

### أشكال السجلات

الأعمدة القابلة للرفع (snake_case). المطلوب عند **الإنشاء** مسطَّر بـ*، والباقي له افتراضي. كل جدول فيه أيضاً `id`* و`updated_at`* و`deleted` و`extra` (jsonb).

| الجدول | الأعمدة |
|---|---|
| `products` | `name`* `unit`('قطعة') `per_pallet` `buy_price` `sell_price` `min_stock` `color`('#0f766e') |
| `customers` | `name`* `phone` `phone2` `address` `area` `category` `notes` `opening_balance`(الدين السابق ≥0) `opening_date`(مطلوب إن وُجد دين سابق) `credit_limit`(0=بلا حد) `payment_term_days`(مهلة السداد 0–3650) `reminders_enabled`(true) |
| `trucks` | `arrived_on`* `arrived_time`('HH:MM' أو null) `truck_no` `plate` `driver_name` `driver_phone` `supplier` `freight_cost` `other_costs` `note` |
| `transactions` | `type`*(`buy`\|`sell`، لا يتغير) `product_id`* `qty`*(>0) `price`*(≥0) `date`* `party` `note` `customer_id`(بيع فقط) `paid_amount`(بيع لزبون فقط؛ null = دُفع كاملاً؛ ≤ الإجمالي) `truck_id`(شراء فقط) `receipt_no` `device_id` |
| `payments` | `customer_id`* `amount`*(>0) `date`* `kind`(`payment` تسديد \| `discount` خصم/إعفاء \| `charge` زيادة على الدين) `method`(`cash` `transfer` `check` `other`) `note` `receipt_no` `device_id` |
| `outbound_messages` | `kind`*(`reminder` `receipt` `statement` `custom`) `mode`(`manual`\|`auto`) `status`(`queued` `sending` `sent` `failed` `skipped` `cancelled`) `customer_id` `phone_wa` `body` `ref_type` `ref_id` `scheduled_for` `sent_at` `attempts` `error` `provider_message_id` `balance_snapshot` |

**الشاحنة:** هي سجل وصول بضاعة (`trucks`)، وبنودها هي **حركات شراء** (`transactions` من نوع `buy` و`truck_id` = الشاحنة) — فتدخل المخزون تلقائياً كأي شراء،
وإجمالي الشاحنة وتكلفة الوحدة محسوبان في التطبيق من البنود + `freight_cost` + `other_costs`.

**حقول التريلة الإضافية (0.6.0):** التطبيقان يخزّنان في `trucks.extra` الكائن `{"purchased_on": "YYYY-MM-DD" | null, "closed_on": "YYYY-MM-DD" | null}`
(تاريخ شراء التريلة، وتاريخ انتهائها اليدوي). العمود غير مقنَّع (ليس مالياً) فيصل لكل من يرى التريلات، ولا يُمسح عند دفع نسخة قديمة لا تعرفه (الدفع يُحدّث الأعمدة المُرسَلة فقط).
أما **الإيجار** فهو `freight_cost` و**المصروفات** `other_costs` (مقنَّعان بلا `finance.view`). تواريخ الدخول وانتهاء الكمية والربح تُحسب في التطبيق (`TrailerReports`) ولا تُخزَّن.

### الأرصدة (ديون الزبائن)

`رصيد الزبون = الدين السابق + Σ باقي المبيعات الآجلة + Σ الزيادات (charge) − Σ التسديدات (payment) − Σ الخصومات (discount)`
حيث باقي البيع الآجل = `round(qty × price, 2) − paid_amount` (و`paid_amount = null` يعني دُفع كاملاً). المبيعات بلا زبون مسجَّل تُدفع كاملة دائماً.
التطبيقان يحسبانه محلياً بالمتجهات الذهبية، و`api_customer_balances` تحسبه في الخادم بالقاعدة نفسها (للتحقق وللإحصاءات الخفيفة).

- **FIFO:** التسديدات والخصومات تُسدِّد الأقدم أولاً (الدين السابق عند `opening_date`، ثم المبيعات الآجلة والزيادات بترتيب التاريخ).
- `oldest_unpaid_date` = تاريخ أقدم طبقة لم تُسدَّد بالكامل · `overdue_days = max(0, اليوم − (oldest_unpaid_date + payment_term_days))`.
  `as_of` يؤثر في أيام التأخير فقط.

### التذكيرات والوصولات

- **توليد يومي في الخادم:** `pg_cron` كل ساعة يشغّل `app.run_reminder_tick()`: لكل محل مفعَّل التذكير وبلغت الساعة `hour_local` ولم يُشغَّل اليوم، يُنشئ في `outbound_messages`
  رسالة `reminder` بحالة `queued` لكل زبون: رصيده ≥ `min_balance` وتأخره ≥ `min_days` وله رقم صالح ولم تُرسَل له رسالة خلال `repeat_every_days`، وليس له تذكير معلَّق.
  التذكيرات المعلَّقة التي زال سببها (سُدِّد الدين) تُلغى (`cancelled`). زر «حدّث التذكيرات» في التطبيق = `api_generate_reminders_now`.
- **إرسال يدوي (الافتراضي):** التطبيق يفتح `https://wa.me/<phone_wa>?text=<body>` بنقرة واحدة ثم يرفع `status='sent'` و`sent_at`.
  `phone_wa` رقم دولي بلا `+` (للعراق: `0770…` أو `770…` أو `+964…` أو `00964…` ← `964770…`؛ تُقبل الأرقام العربية) — مطابق لـ`app.normalize_phone` ويجب أن يطابقه التطبيقان بمتجهات ذهبية.
- **إرسال تلقائي كامل (اختياري):** `reminders.auto_send=true` + أسرار واتساب Cloud API ← تحجز دالة Edge الرسائل (`mode='auto'`) وترسلها بقالب معتمد وتسجّل النتيجة
  (حتى 3 محاولات بفاصل متزايد). **يتطلب حساب Meta Business وقالباً معتمداً ورسوماً**؛ دونه تبقى الرسائل للإرسال اليدوي.
- **الوصل المرتب:** يولّده التطبيق من الحركة/الدفعة ويرسله نصاً (`kind='receipt'`) أو يشاركه كصورة/PDF؛ `receipt.footer` و`receipt.show_balance` من إعدادات المحل. رقم الوصل `receipt_no` كما في قواعد العميل.

## الاختبارات

```bash
supabase/tests/run_local.sh   # على PostgreSQL محلي: الهجرات مرتين + verify.sql + setup_all.sql + الصيانة + الاختبار الدخاني على المحاكي (يحتاج deno)
supabase/build_setup.sh       # يعيد توليد setup_all.sql بعد أي تعديل على migrations/
(cd supabase && deno test --import-map=tests/functions/import_map.json --allow-env --allow-read tests/functions/functions_test.ts)   # اختبارات الدالتين بعميل وهمي
```

- `tests/verify.sql` يعمل **محلياً وعلى Supabase الحقيقي** ولا يترك أثراً (يتراجع عن كل شيء). النتيجة: الصف 0 هو الملخص «122 نجح، 0 فشل».
- `tests/smoke.js` اختبار HTTP حقيقي (REST + Auth + Edge) على **محل اختبار منفصل** `SMOKE TEST`، ثم تنظيفه بـ`maintenance/delete_smoke_shop.sql`.
- المحاكي المحلي `tests/shim/` يقلّد PostgREST وGoTrue ويشغّل كود دالتي Edge الحقيقي؛ هو لتجربة السكربتات فقط وليس بديلاً عن تجربتها على المشروع الحقيقي.
- `tests/stress.sql` اختبار حمل محلي فقط (20 ألف صف: زمن الرفع والسحب والتعادلات في `server_ts`). `tests/run_maintenance_test.sh` يجرّب سكربتي الصيانة.

## تغيير المخطط لاحقاً

أضف ملف هجرة جديداً بالرقم التالي (`migrations/2026…_name.sql`) **قابلاً لإعادة التشغيل** (لا `drop`)، ثم `./build_setup.sh` و`tests/run_local.sh`.
للنشر: الصق الملف الجديد في محرر SQL (أو شغّل `setup_all.sql` كله — آمن)، واذكر `notify pgrst, 'reload schema'` في آخره.
ارفع `app_config.min_client_version` فقط عند تغيير غير متوافق مع التطبيقات القديمة (يقرؤه التطبيق من `api_me().config`).

## قيود وملاحظات تشغيل

- **الخطة المجانية:** لا نسخ احتياطية تلقائية على Supabase، والمشروع **يتوقف تلقائياً بعد أسبوع بلا نشاط** (يُستأنف بزر «Restore» من لوحة التحكم).
  التخفيف: كل جهاز يحتفظ بنسخة محلية كاملة ونسخ يومية محلية، ويستطيع أي جهاز إعادة ملء مشروع فارغ برفع بياناته (الرفع متكرر الأمان).
  للإنتاج الجاد: خطة Pro (نسخ يومية ولا إيقاف تلقائي).
- **المنطقة:** مشروع سنغافورة أبطأ قليلاً من أوروبا/مومباي للعراق؛ الأداء مقبول (الاستدعاءات صغيرة) لكن المنطقة لا تتغير بعد الإنشاء.
- **الحصة:** حجم الحساب NANO يكفي محلاً صغيراً. مهلة الاستعلام لدور `authenticated` الافتراضية في Supabase قصيرة؛ لذلك صفحات السحب 1000 صف/جدول والرفع ≤ 500 صف.
- **عدم فرض المخزون في الخادم:** منع الكمية السالبة قاعدة في التطبيقين (`Ledger.ProductGoingNegative`)؛ الخادم لا يرفض لكنه يعدّ `negative_stock_products` في `api_stats` للتنبيه.
- **تفعيل واتساب التلقائي لاحقاً بلا تغيير كود:** أضف أسرار `WHATSAPP_TOKEN` و`WHATSAPP_PHONE_NUMBER_ID` (و`WHATSAPP_TEMPLATE_NAME` إن اختلف اسم القالب عن `payment_reminder`) في Edge Functions ← Secrets، ثم فعّل `reminders.auto_send` من إعدادات التذكير في التطبيق. القالب المعتمد من Meta بثلاثة متغيرات: الاسم، المبلغ مع العملة، اسم المحل.
- **التسجيل العام معطَّل** في Auth؛ الحسابات يُنشئها المدير فقط عبر `admin-users`. يُنصح بمديرين اثنين (واحد احتياطي) لأن استرجاع كلمة المرور يتم بمدير آخر أو من لوحة Supabase.
- أزرار «بيانات تجريبية» و«إعادة الضبط» في التطبيقين يجب أن تُعطَّل في الوضع السحابي (تكتب أو تمسح بيانات مشتركة). لتصفير محل قبل التسليم استعمل `maintenance/wipe_business_data.sql` ثم امسح البيانات المحلية على الأجهزة.

## المتابعة والمحادثات (تحديث 0.9.2)

طبّق الهجرة `20261220000001_follow_up_chat.sql` قبل نشر التطبيقين. هي قابلة لإعادة التشغيل وتحافظ على البيانات الحالية.
- `api_activity_feed(p_before)` يسحب آخر 100 عملية مرئية للمستخدم ويعرض اسم المنفذ والوقت بتوقيت بغداد إلى الثانية. عمليات الإدخال الجديدة أصبحت جزءاً من سجل التدقيق. يحتفظ سجل التدقيق بمدة الاحتفاظ السابقة؛ العمليات القديمة التي لم يسجلها الخادم لا يمكن استعادتها.
- `api_chat_members()` يعيد أعضاء المحل الفعّالين فقط. `api_chat_read(p_peer,p_before)` يعيد رسائل الفريق أو رسائل المحادثة الثنائية. `api_chat_send(p_id,p_peer,p_body)` يتحقق من العضوية والمرسل والمستلم، ومعرّف الرسالة UUID يمنع تكرار الإرسال بعد انقطاع الاتصال.
- الرسائل المعلقة تحفظ محلياً بحسب الحساب وتُعاد محاولة رفعها تلقائياً. قناة تذكير الدين `whatsapp` أو `sms`، ويُسجّل الإرسال بعد تأكيد المستخدم فقط. يفتح Windows رابط SMS إن كان هناك معالج مثبت؛ عند عدم توفره ينسخ النص.
- لا يوجد إرسال آلي من واتساب الشخصي أو SMS دون تأكيد المستخدم.
