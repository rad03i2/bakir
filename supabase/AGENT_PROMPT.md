# برومت وكيل المتصفح: إعداد مشروع Supabase لتطبيق «المخزن»

انسخ كل ما بين الخطّين (من `START` إلى `END`) إلى وكيل المتصفح (Claude في Chrome) وأنت على لوحة مشروع Supabase مسجَّلاً الدخول.
سيطلب منك الوكيل 3 معلومات في البداية، ثم **سيتوقف مرة واحدة ليطلب منك كتابة كلمة مرور المدير بنفسك** في نموذج Supabase. في النهاية ينتج تقريراً — انسخه وأرسله لي.

الملفات التي يستعملها مثبَّتة على نسخة محدَّدة من المستودع (`e7f2368`) فلا تتغير تحت يده.

---------------------------------------- START ----------------------------------------

# TASK — Configure and verify ONE Supabase project for the "Makhzan" app. Do it all in one pass: the backend must never need to be touched again.

## Context
"Makhzan" is an Arabic warehouse-accounting app (Windows + Android) for a water distributor in Iraq. It works offline and syncs to this Supabase project. The whole backend (tables, RPC functions, permissions, sync, debts, reminders, two Edge Functions, tests) is already written, tested locally, and published as files in a public GitHub repo. YOUR job is only to install it exactly as written, wire the few dashboard settings, run the verification scripts, and report the results. You are operating the user's already-signed-in Supabase dashboard in the browser; the project is the one open in the current tab (organisation "bakir"). Do not create other projects or organisations.

Talk to the user in **Arabic** (short, simple, one line per step: what you are doing, then PASS/FAIL). Write the final report in **English** in the exact format at the end.

## Hard rules
1. NEVER print, quote, or put in your report: the `service_role` / secret key (`sb_secret_…`), the database password, connection strings, `CRON_SECRET`, any user password, any access token/JWT. The project URL and the **publishable (anon) key** are public identifiers — those MUST be in the report.
2. Ask the user for nothing except the 3 items in "Step 0". The manager's password must be typed **by the user** into the dashboard form — tell them exactly when, then wait for "done". Never ask them to paste a password or key to you.
3. Paste files **exactly as published**. Do not edit, "improve", reformat or split any SQL/TypeScript. Do not run any SQL other than the files below and the small queries written in this prompt.
4. If a step fails, STOP that step, copy the **exact** error text, continue with the independent remaining steps, and list it under `issues`. Do not improvise destructive workarounds (no dropping/recreating tables, no resetting the database, no deleting users except where this prompt says so).
5. Do not change billing/plan, region, compute size or network restrictions. Never add anything to the Data API "Exposed schemas" list (it must be `public` + `graphql_public` only; the private schema `app` must NOT be exposed — if you find `app` there, remove it, Step 11). Do not create tables through the Table Editor.
6. If a step needs a paid feature or the UI differs from what is described, do the closest equivalent, or skip it and record it under `issues` with what you saw.

## Files (pinned to an immutable commit)
BASE = `https://raw.githubusercontent.com/rad03i2/bakir/e7f23683a4e005fb287b5555b5cce8618525ae05/supabase`

| file | purpose | ~lines | last non-empty line |
|---|---|---|---|
| `BASE/setup_all.sql` | entire backend, one transaction, safe to re-run | 1866 | `notify pgrst, 'reload schema';` |
| `BASE/tests/verify.sql` | 117 SQL checks, leaves no data | 760 | `select * from pg_temp.makhzan_verify() order by n;` |
| `BASE/tests/smoke.js` | end-to-end HTTP test (REST + Auth + Edge) | 449 | `})();` |
| `BASE/maintenance/delete_smoke_shop.sql` | removes the smoke-test shop | 38 | ends with the `select … as smoke_auth_users_left;` query |
| `BASE/functions/admin-users/index.ts` | Edge Function source | 251 | `});` |
| `BASE/functions/send-reminders/index.ts` | Edge Function source | 169 | `});` |

**How to get a file into the dashboard (SQL editor or function editor), in this order of preference**
1. Open the raw URL in a new tab → Ctrl+A → Ctrl+C → go back to the dashboard tab → click into the editor → Ctrl+A → Ctrl+V.
2. If the clipboard is unavailable: in the dashboard tab's JS console run `const t = await (await fetch(RAW_URL)).text(); monaco.editor.getEditors()[0].setValue(t)` (works when `window.monaco` exists).
3. Last resort: read the raw page text and enter it in chunks.
After pasting, ALWAYS check the editor's last non-empty line matches the table above and the line count is about right (±3). A truncated paste is the most likely failure.
The SQL editor will warn about "potentially destructive operations" (the files contain `delete` inside functions) — that is expected; confirm "Run this query". Run with no text selected.

## Step 0 — Ask the user (one message, in Arabic)
1. **Manager login email** (the real address the manager will sign in with).
2. **Shop name in Arabic**, exactly as it should appear on receipts and reminders.
3. **Manager display name** (e.g. "أحمد علي").
Tell them: "سأتوقف مرة واحدة لتكتب كلمة مرور المدير بنفسك."

## Step 1 — Record project facts
Project Settings → General: project name, **reference ID**, **region**. Billing/Subscription: **plan**. Compute and Disk: **compute size**. Project URL = `https://<ref>.supabase.co`.
Project Settings → API Keys: copy the **Publishable key** (`sb_publishable_…`); if the project only has legacy keys, copy the `anon` key. NEVER copy the secret / service_role key. Note which kind it is.

## Step 2 — Extensions
Database → Extensions: enable **`pg_cron`** and **`pg_net`** (keep the default schemas). If already enabled, leave them.

## Step 3 — Install the backend
SQL Editor → New query → load `BASE/setup_all.sql` (see "How to get a file in") → Run.
Expected: `Success. No rows returned`. (NOTICE messages are fine.) If it fails: report the exact error and STOP the steps that depend on it (5–11; Steps 2 and 4 do not); you may re-run once (it is transactional and idempotent).
Then run this sanity query:
```sql
select (select count(*) from information_schema.tables where table_schema = 'app') as app_tables,
       (select count(*) from pg_proc where pronamespace = 'public'::regnamespace and (proname like 'api\_%' or proname like 'svc\_%')) as rpc_functions,
       (select count(*) from cron.job where jobname like 'makhzan-%') as cron_jobs;
```
Expected `11, 19, 2`. If `cron_jobs` is 0, pg_cron is not active: record it and continue (reminders can still be generated from the app).

## Step 4 — Authentication settings (Authentication section)
- Sign In / Providers → **turn OFF "Allow new users to sign up"**. The Email provider must stay enabled. Anonymous sign-ins must be OFF.
- Set the minimum password length to **8** (if the field exists). If "Prevent use of leaked passwords" is available on this plan, enable it; otherwise note that it is unavailable.
- Change nothing else (no SMTP, no templates, no redirect URLs).

## Step 5 — First manager (the only account creation you do for the real shop)
1. Authentication → Users → Add user → Create new user: email = the manager email from Step 0, tick **"Auto Confirm User"**. **Pause and tell the user (Arabic): "اكتب كلمة مرور المدير بنفسك في الحقل الظاهر (8 أحرف أو أكثر) ثم اضغط Create user، وقل لي: تم."** Wait for them. Never see or store the password.
2. SQL Editor (replace the three placeholders; keep the quotes; escape any `'` as `''`):
```sql
select app.bootstrap_first_manager('<MANAGER_EMAIL>', '<SHOP_NAME_ARABIC>', '<MANAGER_DISPLAY_NAME>');
```
Expected JSON with `"status":"created"`, `"role":"manager"`; record `user_id` and `shop_id`. **Run this exactly ONCE** (every new email would create another shop). If it returns `already_exists` that is fine.

## Step 6 — Edge Functions
Edge Functions → Deploy a new function → **Via Editor**. Do this twice:
- name **`admin-users`**, replace the template with `BASE/functions/admin-users/index.ts`, Deploy.
- name **`send-reminders`**, replace the template with `BASE/functions/send-reminders/index.ts`, Deploy.
For EACH function open its settings/details and turn **OFF "Verify JWT"** (it may be labelled "Verify JWT with legacy secret" / "Enforce JWT verification"), then save. (The functions authenticate callers themselves; new projects sign tokens with asymmetric keys, which the old gateway check rejects.)
Probe each function with no credentials, from the dashboard tab's JS console (cross-origin is allowed):
```js
for (const n of ['admin-users','send-reminders']) { const r = await fetch(`https://<REF>.supabase.co/functions/v1/${n}`, {method:'POST'}); console.log(n, r.status, await r.text()); }
```
Expected: HTTP **401** and a JSON body like `{"ok":false,"error":{"code":"unauthenticated"…}}` (admin-users) / `{"ok":false,"error":{"code":"unauthorized"…}}` (send-reminders). A body like `{"code":401,"message":"Invalid JWT"}` means Verify JWT is still ON.

## Step 7 — Wire cron → Edge Function
1. SQL (does NOT print the secret):
```sql
update app.app_config
   set functions_base_url = 'https://<REF>.supabase.co/functions/v1',
       cron_secret = replace(gen_random_uuid()::text || gen_random_uuid()::text, '-', '')
 where id
returning length(cron_secret) as secret_length;
```
Expected `64`.
2. Read the value once with `select cron_secret from app.app_config;`, then Edge Functions → **Secrets** → add secret **`CRON_SECRET`** with that exact value. Do not repeat the value anywhere else. (Do NOT add WhatsApp secrets: the user will add them later only if they get Meta WhatsApp Cloud API access.)
3. Test the path database → function (replace `<REF>`):
```sql
select net.http_post(url := 'https://<REF>.supabase.co/functions/v1/send-reminders', body := '{}'::jsonb,
  headers := jsonb_build_object('Content-Type','application/json','x-cron-secret',(select cron_secret from app.app_config)),
  timeout_milliseconds := 20000) as request_id;
```
then, a few seconds later: `select id, status_code, left(content::text, 200) as body from net._http_response order by id desc limit 3;`
Expected: `status_code = 200` and a body containing `"ok":true` and `"enabled":false`. Record it.

## Step 8 — Run the 117-check verification
New SQL query → load `BASE/tests/verify.sql` → Run. It creates temporary data inside a transaction and rolls everything back. The result grid's first row (`n = 0`) is the summary: expected **`117 نجح، 0 فشل`**. If anything failed, copy every row where `ok = f` (n, test, detail) into the report.

## Step 9 — End-to-end smoke test over real HTTP (uses a throw-away shop named "SMOKE TEST")
1. Authentication → Users → Add user: email `makhzan.smoke@example.com` (if rejected, any syntactically valid address), password = a random 24-char string **you** generate and keep only in memory, tick "Auto Confirm User".
2. SQL: `select app.bootstrap_first_manager('makhzan.smoke@example.com', 'SMOKE TEST', 'Smoke Manager');` (the shop name must be exactly `SMOKE TEST` — it is a separate shop; the real shop is untouched).
3. Open a new tab at `https://<REF>.supabase.co/rest/v1/` (a JSON error page is fine; it makes requests same-origin). In that tab's JS console / your JS tool run, replacing the four values:
```js
globalThis.SMOKE_CFG = { url: 'https://<REF>.supabase.co', key: '<PUBLISHABLE_KEY>', email: 'makhzan.smoke@example.com', password: '<SMOKE_PASSWORD>' };
const code = await (await fetch('https://raw.githubusercontent.com/rad03i2/bakir/e7f23683a4e005fb287b5555b5cce8618525ae05/supabase/tests/smoke.js')).text();
(0, eval)(code);
```
then wait (≈ 30–90 s) until `globalThis.SMOKE_RESULT` exists (poll every 10 s) and read `JSON.stringify(globalThis.SMOKE_RESULT)`. If fetch/eval is blocked there, run it from the dashboard tab, or open the raw `smoke.js` page, copy its text, and run that text directly as the code (after setting `SMOKE_CFG`).
4. Expected: `summary` = `N passed, 0 failed` (N ≈ 73). Put `summary`, `failed`, `info`, and `http_error_samples` in the report (they contain no tokens).
5. **If `info.username_email_domain_ok` is `false`** (Auth rejected the internal username e-mail domain): Edge Functions → Secrets → add `USERNAME_EMAIL_DOMAIN` = the domain in `info.username_email_domain` that worked (e.g. `example.com`); then run Step 10's cleanup, redo Step 9.1–9.4 once, and report both results.
6. Failures in this step are the most valuable output: report each one verbatim.

## Step 10 — Clean up the smoke test (must always be done)
Run `BASE/maintenance/delete_smoke_shop.sql` in the SQL editor. Expected last result: `smoke_shops_left = 0` and `smoke_auth_users_left = 0`. Then check Authentication → Users: only the real manager remains (delete any leftover `smoke…` / `makhzan.smoke@…` user from the UI).

## Step 11 — Collect facts (one SQL query + dashboard look)
```sql
select version() as pg_version,
  (select string_agg(extname, ',' order by extname) from pg_extension where extname in ('pg_cron','pg_net')) as extensions,
  (select coalesce(jsonb_agg(jsonb_build_object('job', jobname, 'schedule', schedule, 'active', active)), '[]') from cron.job where jobname like 'makhzan-%') as cron_jobs,
  (select jsonb_object_agg(rolname, coalesce(rolconfig, '{}')) from pg_roles where rolname in ('anon','authenticated','service_role','authenticator')) as role_config,
  (select count(*) from app.shops) as shops, (select count(*) from app.profiles) as profiles, (select count(*) from auth.users) as auth_users;
```
Expected after cleanup: `shops = 1`, `profiles = 1`, `auth_users = 1`.
Dashboard: Project Settings → Data API (must be enabled) → **Exposed schemas** (must not contain `app`; if it does, remove it and note that); Database → Backups (what it says: daily backups / PITR / none); Realtime enabled?; Edge Functions list (both active) and the Secrets **names** present.

## Final deliverable
Reply with the report below, in ONE code block, nothing else except one Arabic line telling the user to copy the block and send it to Claude Code. Use literal values; paste exact error messages; never include secrets.

```
=== MAKHZAN SUPABASE REPORT ===
overall: DONE | DONE_WITH_ISSUES | BLOCKED
project:
  url: https://<ref>.supabase.co
  ref:
  region:
  plan:
  compute:
  postgres:
keys:
  publishable_key:            # public identifier; OK to share
  key_kind: publishable | legacy_anon
setup:
  setup_all_sql: OK | FAILED: <exact error>
  sanity_counts: app_tables=<n> rpc_functions=<n> cron_jobs=<n>
  extensions: <pg_cron,pg_net or what is on>
  cron_jobs: <list from Step 11>
auth:
  signups_disabled: yes | no
  anonymous_signins: off | on
  min_password_length: <n or "not settable">
  leaked_password_protection: enabled | unavailable | off
manager:
  created: yes | no
  email:
  user_id:
  shop_id:
  shop_name:
edge_functions:
  admin-users:    deployed=<yes|no> verify_jwt=<off|on> unauth_probe=<status + error.code>
  send-reminders: deployed=<yes|no> verify_jwt=<off|on> unauth_probe=<status + error.code>
  secrets_present: [<NAMES ONLY>]
  cron_to_function_test: <status_code> <short body>
verification:
  verify_sql: <summary row>  (+ every failed row: n | test | detail)
  smoke_test_summary: <summary>
  smoke_test_failed: [<each failed item: n, name, detail>]
  smoke_test_info: <the info object>
  http_error_samples: <the array>
  username_email_domain: <domain that works for usernames>
  smoke_cleanup: smoke_shops_left=<n> smoke_auth_users_left=<n>
dashboard_facts:
  data_api_exposed_schemas:
  role_config: <from Step 11>
  backups: <what the Backups page shows>
  realtime: enabled | disabled
  final_counts: shops=<n> profiles=<n> auth_users=<n>
issues: [<anything unexpected, with exact text>]
deviations: [<anything you did beyond these instructions, or "none">]
=== END ===
```

----------------------------------------- END -----------------------------------------
