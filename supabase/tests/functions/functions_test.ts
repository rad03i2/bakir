// اختبارات منطق دوال Edge (admin-users و send-reminders) بعميل وهمي.
// التشغيل: deno test --import-map=import_map.json --allow-env --allow-read tests/functions/functions_test.ts
// deno-lint-ignore-file no-explicit-any
import { state } from "./mock_supabase.ts";

// نمنع Deno.serve عند الاستيراد
(Deno as any).serve = () => ({});
Deno.env.set("SUPABASE_URL", "http://localhost:54321");
Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", "service-key");

const admin = await import("../../functions/admin-users/index.ts");
const reminders = await import("../../functions/send-reminders/index.ts");

function assert(cond: unknown, msg: string) {
  if (!cond) throw new Error("assertion failed: " + msg);
}
function eq(a: unknown, b: unknown, msg = "") {
  if (JSON.stringify(a) !== JSON.stringify(b)) throw new Error(`not equal ${msg}: ${JSON.stringify(a)} vs ${JSON.stringify(b)}`);
}

const MANAGER = { id: "m-1", shop_id: "shop-1", role: "manager", active: true, is_owner: true };

function reset(profiles: Record<string, any> = {}) {
  state.calls.length = 0;
  state.tokens.clear();
  state.tokens.set("mgr-token", "m-1");
  state.tokens.set("sup-token", "s-1");
  state.tokens.set("mgr2-token", "m-2");
  state.createUser = async () => ({ data: { user: { id: "new-user" } }, error: null });
  state.updateUser = async () => ({ error: null });
  const all: Record<string, any> = { "m-1": MANAGER, "m-2": { id: "m-2", shop_id: "shop-1", role: "manager", active: true, is_owner: false }, "s-1": { id: "s-1", shop_id: "shop-1", role: "supervisor", active: true }, ...profiles };
  state.rpc = async (name, args) => {
    if (name === "svc_get_profile") return { data: all[args.p_user] ?? null, error: null };
    if (name === "svc_create_profile") return { data: { id: args.p_user, role: args.p_role, shop_id: args.p_shop, permissions: args.p_permissions }, error: null };
    if (name === "svc_update_profile") return { data: { id: args.p_user, ...args.p_patch }, error: null };
    return { data: null, error: null };
  };
}

function post(body: unknown, token: string | null = "mgr-token", extra: Record<string, string> = {}) {
  const headers: Record<string, string> = { "Content-Type": "application/json", ...extra };
  if (token) headers["Authorization"] = `Bearer ${token}`;
  return new Request("http://localhost/fn", { method: "POST", headers, body: typeof body === "string" ? body : JSON.stringify(body) });
}

async function run(req: Request, h = admin.handler) {
  const res = await h(req);
  return { status: res.status, body: await res.json().catch(() => null) };
}

Deno.test("admin-users: بلا توكن 401، توكن خاطئ 401، مشرف 403", async () => {
  reset();
  eq((await run(post({ action: "create" }, null))).status, 401);
  eq((await run(post({ action: "create" }, "nope"))).status, 401);
  const r = await run(post({ action: "create" }, "sup-token"));
  eq(r.status, 403);
  eq(r.body.error.code, "forbidden");
  assert(!state.calls.some((c) => c.kind === "createUser"), "no user must be created by a supervisor");
});

Deno.test("admin-users: OPTIONS و GET", async () => {
  reset();
  const o = await admin.handler(new Request("http://x", { method: "OPTIONS" }));
  eq(o.status, 200);
  assert(o.headers.get("Access-Control-Allow-Origin") === "*", "cors");
  eq((await admin.handler(new Request("http://x", { method: "GET" }))).status, 405);
});

Deno.test("admin-users: مدير ليس المالك 403 (المالك وحده يدير المستخدمين)", async () => {
  reset();
  const r = await run(new Request("http://x", {
    method: "POST", headers: { Authorization: "Bearer mgr2-token", "Content-Type": "application/json" },
    body: JSON.stringify({ action: "create", full_name: "علي", password: "12345678", email: "ali@example.com" }),
  }));
  eq(r.status, 403);
  eq(r.body.error.code, "forbidden");
  assert(!state.calls.some((c) => c.kind === "createUser"), "a non-owner manager must not reach auth");
});

Deno.test("admin-users: create — التحقق من المدخلات", async () => {
  reset();
  const base = { action: "create", full_name: "علي", password: "12345678", email: "ali@example.com", role: "supervisor", permissions: [] };
  eq((await run(post({ ...base, full_name: "" }))).status, 400);
  eq((await run(post({ ...base, password: "123" }))).status, 400);
  eq((await run(post({ ...base, password: "x".repeat(73) }))).status, 400);
  eq((await run(post({ ...base, email: "not-an-email" }))).status, 400);
  eq((await run(post({ ...base, email: undefined }))).status, 400);
  eq((await run(post({ ...base, email: undefined, username: "A" }))).status, 400);
  eq((await run(post({ ...base, role: "root" }))).status, 400);
  eq((await run(post({ ...base, permissions: "all" }))).status, 400);
  eq((await run(post("not json"))).status, 400);
  eq((await run(post({ action: "explode" }))).status, 400);
  assert(!state.calls.some((c) => c.kind === "createUser"), "invalid input must not reach auth");
});

Deno.test("admin-users: create — بريد حقيقي", async () => {
  reset();
  const r = await run(post({ action: "create", full_name: " علي ", password: "12345678", email: "Ali@Example.com", role: "supervisor", permissions: ["sales.create"], preset: "cashier" }));
  eq(r.status, 200);
  eq(r.body.ok, true);
  const cu = state.calls.find((c) => c.kind === "createUser")!;
  eq(cu.args.email, "ali@example.com");
  eq(cu.args.email_confirm, true);
  const cp = state.calls.find((c) => c.kind === "rpc:svc_create_profile")!;
  eq(cp.args.p_shop, "shop-1");
  eq(cp.args.p_created_by, "m-1");
  eq(cp.args.p_full_name, "علي");
  eq(cp.args.p_permissions, ["sales.create"]);
});

Deno.test("admin-users: create — اسم مستخدم يتحول لبريد اصطناعي", async () => {
  reset();
  const r = await run(post({ action: "create", full_name: "سارة", password: "12345678", username: "Sara_01" }));
  eq(r.status, 200);
  eq(state.calls.find((c) => c.kind === "createUser")!.args.email, "sara_01@users.makhzan.invalid");
  Deno.env.set("USERNAME_EMAIL_DOMAIN", "shop.example");
  reset();
  await run(post({ action: "create", full_name: "سارة", password: "12345678", username: "sara" }));
  eq(state.calls.find((c) => c.kind === "createUser")!.args.email, "sara@shop.example");
  Deno.env.delete("USERNAME_EMAIL_DOMAIN");
});

Deno.test("admin-users: create — بريد مكرر 409", async () => {
  reset();
  state.createUser = async () => ({ data: null, error: { message: "A user with this email address has already been registered" } });
  const r = await run(post({ action: "create", full_name: "علي", password: "12345678", email: "ali@example.com" }));
  eq(r.status, 409);
  eq(r.body.error.code, "email_exists");
});

Deno.test("admin-users: create — فشل الملف الشخصي يحذف حساب Auth (تراجع)", async () => {
  reset();
  state.rpc = async (name, args) => {
    if (name === "svc_get_profile") return { data: args.p_user === "m-1" ? MANAGER : null, error: null };
    if (name === "svc_create_profile") return { data: null, error: { code: "22023", message: "invalid_permission: sales.fly" } };
    return { data: null, error: null };
  };
  const r = await run(post({ action: "create", full_name: "علي", password: "12345678", email: "ali@example.com", permissions: ["sales.fly"] }));
  eq(r.status, 400);
  assert(state.calls.some((c) => c.kind === "deleteUser" && c.args === "new-user"), "auth user must be rolled back");
});

Deno.test("admin-users: update — تعطيل يحظر الدخول، تفعيل يرفع الحظر", async () => {
  reset();
  let r = await run(post({ action: "update", user_id: "s-1", active: false }));
  eq(r.status, 200);
  let up = state.calls.find((c) => c.kind === "updateUserById")!;
  eq(up.args.attrs.ban_duration, "876000h");
  reset();
  r = await run(post({ action: "update", user_id: "s-1", active: true }));
  up = state.calls.find((c) => c.kind === "updateUserById")!;
  eq(up.args.attrs.ban_duration, "none");
  // لا حظر عند تعديل غير الحالة
  reset();
  await run(post({ action: "update", user_id: "s-1", full_name: "اسم جديد", permissions: ["sales.view"] }));
  assert(!state.calls.some((c) => c.kind === "updateUserById"), "no ban change");
  const su = state.calls.find((c) => c.kind === "rpc:svc_update_profile")!;
  eq(su.args.p_actor, "m-1");
  eq(su.args.p_patch, { full_name: "اسم جديد", permissions: ["sales.view"] });
});

Deno.test("admin-users: update — أخطاء قاعدة البيانات تُترجم", async () => {
  reset();
  state.rpc = async (name, args) => {
    if (name === "svc_get_profile") return { data: args.p_user === "m-1" ? MANAGER : null, error: null };
    return { data: null, error: { code: "22023", message: "invalid: the shop must keep at least one active manager" } };
  };
  let r = await run(post({ action: "update", user_id: "m-1", active: false }));
  eq(r.status, 400);
  assert(!state.calls.some((c) => c.kind === "updateUserById"), "no auth change when the profile update fails");
  state.rpc = async (name, args) => {
    if (name === "svc_get_profile") return { data: args.p_user === "m-1" ? MANAGER : null, error: null };
    return { data: null, error: { code: "P0002", message: "not_found" } };
  };
  r = await run(post({ action: "update", user_id: "zzz", full_name: "x" }));
  eq(r.status, 404);
  eq((await run(post({ action: "update", user_id: "s-1" }))).status, 400);
  eq((await run(post({ action: "update", user_id: "s-1", active: "yes" }))).status, 400);
  eq((await run(post({ action: "update", user_id: "s-1", role: "root" }))).status, 400);
});

Deno.test("admin-users: set_password — نفس المحل فقط", async () => {
  reset({ "other-1": { id: "other-1", shop_id: "shop-2", role: "supervisor", active: true } });
  eq((await run(post({ action: "set_password", user_id: "s-1", password: "short" }))).status, 400);
  eq((await run(post({ action: "set_password", user_id: "other-1", password: "12345678" }))).status, 404);
  eq((await run(post({ action: "set_password", user_id: "nobody", password: "12345678" }))).status, 404);
  assert(!state.calls.some((c) => c.kind === "updateUserById"), "no password change outside the shop");
  const r = await run(post({ action: "set_password", user_id: "s-1", password: "12345678" }));
  eq(r.status, 200);
  eq(state.calls.find((c) => c.kind === "updateUserById")!.args.attrs, { password: "12345678" });
});

// ---------------------------------------------------------------- send-reminders
function envReminders(on: boolean) {
  for (const k of ["WHATSAPP_TOKEN", "WHATSAPP_PHONE_NUMBER_ID", "WHATSAPP_TEMPLATE_NAME", "WHATSAPP_TEMPLATE_LANG", "CRON_SECRET"]) Deno.env.delete(k);
  Deno.env.set("CRON_SECRET", "s3cret");
  if (on) {
    Deno.env.set("WHATSAPP_TOKEN", "wa-token");
    Deno.env.set("WHATSAPP_PHONE_NUMBER_ID", "12345");
  }
}

Deno.test("send-reminders: بلا سرّ ولا مدير 401", async () => {
  reset();
  envReminders(true);
  eq((await run(post({}, null), reminders.handler)).status, 401);
  eq((await run(post({}, null, { "x-cron-secret": "wrong" }), reminders.handler)).status, 401);
  eq((await run(post({}, "sup-token"), reminders.handler)).status, 401);
  assert(!state.calls.some((c) => c.kind === "rpc:svc_claim_messages"), "nothing claimed when unauthorized");
});

Deno.test("send-reminders: بلا مفاتيح واتساب = معطّلة ولا تحجز شيئاً", async () => {
  reset();
  envReminders(false);
  const r = await run(post({}, null, { "x-cron-secret": "s3cret" }), reminders.handler);
  eq(r.status, 200);
  eq(r.body.enabled, false);
  assert(!state.calls.some((c) => c.kind === "rpc:svc_claim_messages"), "must not claim");
});

Deno.test("send-reminders: يرسل بقالب ويسجّل النتيجة (نجاح وفشل)", async () => {
  reset();
  envReminders(true);
  Deno.env.set("WHATSAPP_TEMPLATE_NAME", "tpl");
  let claimed = false;
  const finished: any[] = [];
  state.rpc = async (name, args) => {
    if (name === "svc_claim_messages") {
      if (claimed) return { data: [], error: null };
      claimed = true;
      return {
        data: [
          { id: "m1", phone_wa: "9647701234567", shop_name: "محل", extra: { vars: { name: "علي\nحسن", amount: "35,000", currency: "د.ع", shop: "محل" } } },
          { id: "m2", phone_wa: "9647801112222", shop_name: "محل", extra: { vars: { name: "سارة", amount: "1,000", currency: "د.ع", shop: "محل" } } },
          { id: "m3", phone_wa: "9647901112222", shop_name: "محل", extra: { vars: { name: "كريم", amount: "2,000", currency: "د.ع", shop: "محل" } } },
        ],
        error: null,
      };
    }
    if (name === "svc_finish_message") finished.push(args);
    return { data: null, error: null };
  };
  const sentBodies: any[] = [];
  let n = 0;
  const fakeFetch = (async (url: string, init: any) => {
    n++;
    sentBodies.push({ url, init, body: JSON.parse(init.body) });
    if (n === 1) return new Response(JSON.stringify({ messages: [{ id: "wamid.A" }] }), { status: 200 });
    if (n === 2) return new Response(JSON.stringify({ error: { message: "template not approved" } }), { status: 400 });
    throw new Error("network down");
  }) as unknown as typeof fetch;
  const res = await reminders.handler(post({}, null, { "x-cron-secret": "s3cret" }), fakeFetch);
  const body = await res.json();
  eq(res.status, 200);
  eq([body.enabled, body.claimed, body.sent, body.failed], [true, 3, 1, 2]);
  eq(sentBodies[0].url, "https://graph.facebook.com/v21.0/12345/messages");
  eq(sentBodies[0].init.headers.Authorization, "Bearer wa-token");
  eq(sentBodies[0].body.to, "9647701234567");
  eq(sentBodies[0].body.template.name, "tpl");
  eq(sentBodies[0].body.template.language.code, "ar");
  eq(sentBodies[0].body.template.components[0].parameters.map((p: any) => p.text), ["علي حسن", "35,000 د.ع", "محل"]);
  eq(finished.map((f) => [f.p_id, f.p_ok, f.p_provider_id]), [["m1", true, "wamid.A"], ["m2", false, null], ["m3", false, null]]);
  eq(finished[1].p_error, "template not approved");
  eq(finished[2].p_error, "network down");
});

Deno.test("send-reminders: المدير بتوكنه يستطيع التشغيل اليدوي", async () => {
  reset();
  envReminders(true);
  state.rpc = async (name, args) => {
    if (name === "svc_get_profile") return { data: args.p_user === "m-1" ? MANAGER : null, error: null };
    return { data: [], error: null };
  };
  const r = await run(post({}, "mgr-token"), reminders.handler);
  eq(r.status, 200);
  eq(r.body.claimed, 0);
});

Deno.test("مفتاح الخدمة: sb_secret_ من SUPABASE_SECRET_KEYS مفضَّل، ثم القديم، وبلا مفتاح 500", async () => {
  const saveLegacy = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY");
  try {
    reset();
    Deno.env.set("SUPABASE_SECRET_KEYS", JSON.stringify({ default: "sb_secret_new" }));
    await run(post({ action: "bogus" }));
    eq(state.keys.at(-1), "sb_secret_new", "new secret key preferred");

    Deno.env.set("SUPABASE_SECRET_KEYS", "not json");
    await run(post({ action: "bogus" }));
    eq(state.keys.at(-1), "service-key", "falls back to the legacy key on bad JSON");

    Deno.env.delete("SUPABASE_SECRET_KEYS");
    Deno.env.delete("SUPABASE_SERVICE_ROLE_KEY");
    const r = await run(post({ action: "bogus" }));
    eq(r.status, 500);
    eq(r.body.error.code, "server_misconfigured");
    const r2 = await run(post({}), reminders.handler);
    eq(r2.status, 500);
  } finally {
    Deno.env.delete("SUPABASE_SECRET_KEYS");
    if (saveLegacy) Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", saveLegacy);
  }
});
