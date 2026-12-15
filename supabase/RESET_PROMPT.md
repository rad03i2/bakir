# برومت وكيل المتصفح: تصفير قاعدة بيانات «المخزن» وإنشاء حساب باكر فقط

انسخ ما بين `START` و`END` إلى وكيل المتصفح (Claude في Chrome) وأنت على لوحة مشروع Supabase الخاص بالمخزن (مسجَّلاً الدخول).
الوكيل سيسألك عن بريد باكر وسيطلب تأكيدك **قبل المسح** (لا رجعة فيه)، ثم سيتوقف ليتيح لك كتابة كلمة المرور بنفسك.
لا يلمس الجداول ولا الدوال ولا دوال Edge ولا الإعدادات: يمسح البيانات والمستخدمين فقط، ثم ينشئ حساباً واحداً.

---------------------------------------- START ----------------------------------------

# TASK — Wipe ALL data of the "Makhzan" Supabase project and leave exactly ONE account: the main manager "Baker".

## Context
The backend (tables `app.*`, RPC functions, Edge Functions, cron) is already installed and must stay exactly as it is. We only want to (1) delete every data row and every user, then (2) create one manager account whose login (username) is an email address and whose password the USER types himself. You operate the user's already-signed-in Supabase dashboard in the project open in the current tab. Do not create projects/organisations, do not change billing, region, compute, network, Auth settings, Edge Functions or secrets.

Talk to the user in **Arabic** (short, one line per step: what you are doing, then PASS/FAIL). Write the final report in **English**, in the format at the end.

## Hard rules
1. NEVER print, quote or put in the report: the `service_role`/secret key, the database password, connection strings, `CRON_SECRET`, any user password or token. Never ask the user to paste a password to you: he types it himself in the dashboard form.
2. Run ONLY the SQL written in this prompt, exactly as written (no edits, no extra statements). Never drop/recreate tables, schemas, functions, extensions, cron jobs; never touch `app.app_config`; never change Authentication settings (sign-ups must stay OFF).
3. The deletion is irreversible. Before Step 3 you MUST get an explicit "نعم" from the user to the confirmation question in Step 0. If he says anything else, stop.
4. If any step fails, STOP, copy the exact error text, do NOT improvise destructive workarounds, and report it.
5. The SQL editor will warn about "potentially destructive operations": that is expected, confirm "Run this query". Run with no text selected.

## Step 0 — Ask the user (one message, in Arabic)
1. "ما هو البريد الإلكتروني الذي سيكون اسم دخول باكر؟" (that exact email is the username).
2. Confirmation: "سأحذف **كل** البيانات (المنتجات، الزبائن، التريلات، الحركات، الدفعات، الرسائل، السجل، الأجهزة، **وكل المستخدمين بمن فيهم حساب باكر الحالي**) ولا يمكن التراجع، ثم أنشئ حساب باكر فقط. هل تؤكد؟ (نعم/لا)". Continue only on "نعم".
Tell him: "سأتوقف مرة واحدة لتكتب كلمة مرور باكر بنفسك."

## Step 1 — Show what exists (read-only)
```sql
select (select count(*) from app.shops) as shops, (select count(*) from app.profiles) as profiles, (select count(*) from auth.users) as auth_users,
       (select count(*) from app.products) as products, (select count(*) from app.customers) as customers, (select count(*) from app.trucks) as trucks,
       (select count(*) from app.transactions) as transactions, (select count(*) from app.payments) as payments,
       (select count(*) from app.outbound_messages) as messages, (select count(*) from app.audit_log) as audit, (select count(*) from app.devices) as devices;
```
Record the numbers ("before" in the report).

## Step 2 — Remember the project facts
Project Settings → General: project name and reference ID (for the report only).

## Step 3 — Wipe everything (ONE statement, one transaction)
```sql
begin;
delete from app.audit_log;
delete from app.outbound_messages;
delete from app.payments;
delete from app.transactions;
delete from app.trucks;
delete from app.customers;
delete from app.products;
delete from app.devices;
delete from app.profiles;
delete from app.shops;
delete from auth.users;
commit;
```
Expected: success with no rows returned. If it fails with a foreign-key/permission error, the transaction rolls back: copy the exact error into the report and STOP (do not try other statements).
Then re-run the Step 1 query: every number must be 0. Record it ("after wipe").

## Step 4 — Create Baker's login (the user types the password)
1. Authentication → Users → Add user → Create new user: email = the email from Step 0, tick **"Auto Confirm User"**.
2. **Pause** and tell the user (Arabic): "اكتب كلمة مرور باكر بنفسك في الحقل الظاهر (8 أحرف أو أكثر) ثم اضغط Create user، وقل لي: تم." Wait for "تم". Never see, ask for, or store the password.

## Step 5 — Make him the main manager (run EXACTLY ONCE)
Replace `<EMAIL>` with the email (keep the quotes; escape any `'` as `''`):
```sql
select app.bootstrap_first_manager('<EMAIL>', 'مخزن آفا', 'باكر');
```
Expected JSON with `"status":"created"` and `"role":"manager"`. Record `shop_id` and `user_id` (they are not secrets). If it says `already_exists`, that is fine; do not run it again.

## Step 6 — Verify
```sql
select (select count(*) from app.shops) as shops, (select name from app.shops limit 1) as shop_name,
       (select count(*) from app.profiles) as profiles, (select count(*) from auth.users) as auth_users,
       (select string_agg(p.full_name || ' / ' || p.role || ' / ' || u.email, '; ') from app.profiles p join auth.users u on u.id = p.id) as the_user,
       (select count(*) from app.products) + (select count(*) from app.customers) + (select count(*) from app.trucks)
       + (select count(*) from app.transactions) + (select count(*) from app.payments) as business_rows;
```
Expected: `shops = 1`, `shop_name = مخزن آفا`, `profiles = 1`, `auth_users = 1`, `the_user` = `باكر / manager / <the email>`, `business_rows = 0`.
Also open Authentication → Users: exactly one user. Authentication → Sign In / Providers: "Allow new users to sign up" must still be OFF (do not change it; just report).

## Final report (English, exactly this shape)
```
RESULT: PASS | FAIL
project: <name> / <ref>
before: <the counts from Step 1>
after_wipe: <all zeros?>
manager: created | already_exists | failed — shop_id=<…> user_id=<…> email=<the email>
verify: <the Step 6 row>
signups_off: yes | no
issues: <none, or exact error text per step>
```
Do not include any password, key or secret anywhere.

---------------------------------------- END ----------------------------------------

## ملاحظات لك (ليست للوكيل)
- بعد التنفيذ كل نسخ التطبيق المثبّتة عندك ستحتفظ ببيانات محلية قديمة؛ عند تسجيل الدخول بحساب باكر الجديد (محل جديد) يمسحها التطبيق تلقائياً.
- مدراء ينشئهم باكر لاحقاً: لجعل زر «المستخدمون والصلاحيات» لباكر وحده سأعدّل التطبيقين، ويحتاج تعديلاً صغيراً في دالة Edge `admin-users` (يرفض غير باكر) سأعطيك له برومت نشر منفصلاً بعد التنفيذ.
