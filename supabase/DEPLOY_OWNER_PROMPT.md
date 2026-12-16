# برومت وكيل المتصفح: تفعيل «المالك» (باكر وحده يدير المستخدمين) على Supabase

شغّله **بعد** برومت التصفير `RESET_PROMPT.md` (أي بعد وجود حساب باكر). يطبّق هجرة صغيرة (`create or replace` فقط، آمنة التكرار) ويعيد نشر دالة `admin-users`، ثم يتحقق. لا يمسح بيانات.
الملفات مثبَّتة على الإيداع `9044af128c16e6531f9aa89339012f82df7a904e`.

---------------------------------------- START ----------------------------------------

# TASK — Deploy the "owner" change to the Makhzan Supabase project (one small migration + one Edge Function redeploy), then verify.

## Context
Only the main manager ("Baker", the account created by `app.bootstrap_first_manager`) may manage users from now on. Managers he creates later keep all business permissions but cannot list users/devices or call `admin-users`. You operate the user's signed-in Supabase dashboard in the project open in the current tab. Change nothing else: no tables, data, Auth settings, other functions, secrets, billing.

Talk to the user in **Arabic** (short: what you do, then PASS/FAIL). Final report in **English** (format at the end).

## Hard rules
1. NEVER print or put in the report any key (`service_role`/secret), DB password, connection string, `CRON_SECRET`, user password or token. The project ref is fine.
2. Paste files EXACTLY as published (no edits). Run no SQL other than the file below and the small queries in this prompt.
3. On any failure: STOP that step, copy the exact error, continue only with independent steps, list it under `issues`. No destructive workarounds.

## Files (immutable commit)
BASE = `https://raw.githubusercontent.com/rad03i2/bakir/9044af128c16e6531f9aa89339012f82df7a904e/supabase`
| file | purpose | last non-empty line |
|---|---|---|
| `BASE/migrations/20261215000001_owner.sql` | the owner migration (~90 lines) | `end $$;` |
| `BASE/functions/admin-users/index.ts` | Edge Function source | `});` |
| `BASE/tests/verify.sql` | 122 SQL checks, leaves no data | `select * from pg_temp.makhzan_verify() order by n;` |

How to load a file into an editor: open the raw URL in a new tab → Ctrl+A → Ctrl+C → return to the dashboard → click into the editor → Ctrl+A → Ctrl+V. (Fallback: in the dashboard console `const t = await (await fetch(RAW_URL)).text(); monaco.editor.getEditors()[0].setValue(t)`.) ALWAYS check the last non-empty line matches the table. The SQL editor warns about destructive operations: expected, confirm "Run this query" with no text selected.

## Step 1 — Migration
SQL Editor → New query → load `BASE/migrations/20261215000001_owner.sql` → Run. Expected: `Success. No rows returned`.
Then run:
```sql
select (select count(*) from pg_proc where proname = 'is_owner' and pronamespace = 'app'::regnamespace) as is_owner_fn,
       (select count(*) from pg_proc where proname = 'api_me' and pronamespace = 'public'::regnamespace and prosrc like '%is_owner%') as api_me_has_owner;
```
Expected `1, 1`.

## Step 2 — Redeploy `admin-users`
Edge Functions → `admin-users` → Code (editor) → replace ALL the code with `BASE/functions/admin-users/index.ts` → Deploy.
Then open the function's settings and confirm **"Verify JWT" is OFF** (turn it off and save if the redeploy re-enabled it).
Probe from the dashboard tab's JS console (replace `<REF>`):
```js
const r = await fetch('https://<REF>.supabase.co/functions/v1/admin-users', {method:'POST'}); console.log(r.status, await r.text());
```
Expected HTTP **401** with JSON like `{"ok":false,"error":{"code":"unauthenticated"…}}` (a `{"code":401,"message":"Invalid JWT"}` body means Verify JWT is still ON).

## Step 3 — Verification
1. SQL Editor → load `BASE/tests/verify.sql` → Run. First row (`n = 0`) expected: **`122 نجح، 0 فشل`**. If anything fails, copy every row with `ok = f` (n, test, detail).
2. Run:
```sql
select u.email, p.full_name, p.role, app.is_owner(p) as is_owner from app.profiles p join auth.users u on u.id = p.id order by p.created_at;
```
Expected: exactly the main manager with `role = manager` and `is_owner = true`.

## Final report (English, exactly this shape)
```
RESULT: PASS | FAIL
project: <name> / <ref>
migration: ok | failed — <is_owner_fn, api_me_has_owner>
function_admin_users: deployed | failed — verify_jwt_off=yes|no — probe=<status>
verify_sql: <summary line, e.g. "122 نجح، 0 فشل">
owner_row: <email / role / is_owner>
issues: <none, or exact errors>
```
No secrets anywhere.

---------------------------------------- END ----------------------------------------
