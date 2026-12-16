// المخزن — إدارة المستخدمين (Edge Function)
//
// يستدعيها تطبيقا ويندوز وأندرويد من شاشة "المستخدمون" بتوكن المدير:
//   POST  { "action": "create", "email" | "username", "password", "full_name", "role", "permissions", "phone", "preset" }
//   POST  { "action": "update", "user_id", "full_name"?, "phone"?, "role"?, "permissions"?, "preset"?, "active"? }
//   POST  { "action": "set_password", "user_id", "password" }
// الرد: { "ok": true, ... } أو { "ok": false, "error": { "code", "message" } }
//
// الأمان: تُنشر مع إيقاف "Verify JWT" (لأن المشاريع الجديدة تستعمل مفاتيح توقيع غير متماثلة)، وتتحقق بنفسها:
//   1) التوكن صالح (auth.getUser)  2) صاحبه مدير فعّال في المحل  3) الهدف في نفس المحل.
// مفتاح service_role يأتي من متغيرات البيئة الجاهزة في Supabase ولا يغادر هذه الدالة.
import { createClient } from "npm:@supabase/supabase-js@2";

const CORS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS, "Content-Type": "application/json; charset=utf-8" },
  });
}

const fail = (status: number, code: string, message: string) =>
  json(status, { ok: false, error: { code, message } });

// أخطاء قاعدة البيانات (SQLSTATE) → رد HTTP
function pgFail(err: { code?: string; message?: string }): Response {
  const message = err.message ?? "database error";
  switch (err.code) {
    case "42501":
      return fail(403, "forbidden", message);
    case "22023":
      return fail(400, "invalid", message);
    case "P0002":
      return fail(404, "not_found", message);
    case "23505":
      return fail(409, "conflict", message);
    default:
      return fail(500, "db_error", message);
  }
}

const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const USERNAME_RE = /^[a-z0-9][a-z0-9._-]{2,29}$/;
const BAN_FOREVER = "876000h"; // ~100 سنة

type Obj = Record<string, unknown>;

// مفتاح الخدمة: المشاريع الجديدة تحقن مفاتيح sb_secret_… في SUPABASE_SECRET_KEYS (JSON)، والقديمة SUPABASE_SERVICE_ROLE_KEY.
// نفضّل الجديد إن وُجد (المفتاح القديم قد يكون مُعطَّلاً). المفتاح لا يغادر هذه الدالة ولا يُسجَّل في أي رد أو سجل.
function serviceKey(): string | null {
  const multi = Deno.env.get("SUPABASE_SECRET_KEYS");
  if (multi) {
    try {
      const o = JSON.parse(multi) as Record<string, unknown>;
      const v = o.default ?? Object.values(o)[0];
      if (typeof v === "string" && v) return v;
    } catch { /* نتابع إلى المفتاح القديم */ }
  }
  return Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? null;
}

function str(v: unknown, max: number): string | null {
  if (typeof v !== "string") return null;
  const t = v.trim();
  return t.length <= max ? t : null;
}

function validPassword(p: unknown): p is string {
  return typeof p === "string" && p.length >= 8 && p.length <= 72;
}

function permissionsOf(v: unknown): string[] | null {
  if (!Array.isArray(v) || v.length > 60) return null;
  const out: string[] = [];
  for (const x of v) {
    if (typeof x !== "string" || x.length > 40) return null;
    out.push(x);
  }
  return out;
}

export async function handler(req: Request): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return fail(405, "method_not_allowed", "use POST");

  const url = Deno.env.get("SUPABASE_URL");
  const key = serviceKey();
  if (!url || !key) return fail(500, "server_misconfigured", "SUPABASE_URL and a service key (SUPABASE_SECRET_KEYS or SUPABASE_SERVICE_ROLE_KEY) are required");
  const admin = createClient(url, key, { auth: { persistSession: false, autoRefreshToken: false } });

  // 1) من المتصل؟
  const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
  if (!token) return fail(401, "unauthenticated", "missing bearer token");
  const { data: who, error: whoErr } = await admin.auth.getUser(token);
  if (whoErr || !who?.user) return fail(401, "unauthenticated", "invalid or expired token");
  const callerId = who.user.id;

  // 2) هل هو المالك (المدير الأساسي) وفعّال؟ المدراء الآخرون لا يديرون المستخدمين
  const prof = await admin.rpc("svc_get_profile", { p_user: callerId });
  if (prof.error) return pgFail(prof.error);
  const me = prof.data as Obj | null;
  if (!me || me.role !== "manager" || me.active !== true || me.is_owner !== true) {
    return fail(403, "forbidden", "owner only");
  }
  const shopId = me.shop_id as string;

  let body: Obj;
  try {
    body = (await req.json()) as Obj;
  } catch {
    return fail(400, "invalid", "body must be JSON");
  }
  if (typeof body !== "object" || body === null) return fail(400, "invalid", "body must be a JSON object");

  switch (body.action) {
    // ------------------------------------------------------------ إنشاء
    case "create": {
      const fullName = str(body.full_name, 100);
      if (!fullName) return fail(400, "invalid", "full_name is required (max 100 chars)");
      if (!validPassword(body.password)) return fail(400, "invalid", "password must be 8-72 characters");
      const role = body.role === "manager" ? "manager" : body.role === undefined || body.role === "supervisor" ? "supervisor" : null;
      if (!role) return fail(400, "invalid", "role must be manager or supervisor");
      const perms = body.permissions === undefined ? [] : permissionsOf(body.permissions);
      if (perms === null) return fail(400, "invalid", "permissions must be an array of strings");
      const phone = body.phone === undefined ? "" : str(body.phone, 30);
      if (phone === null) return fail(400, "invalid", "phone is too long");
      const preset = body.preset === undefined ? null : str(body.preset, 30);

      let email: string;
      if (typeof body.email === "string" && body.email.trim() !== "") {
        email = body.email.trim().toLowerCase();
        if (!EMAIL_RE.test(email)) return fail(400, "invalid", "email is not valid");
      } else if (typeof body.username === "string") {
        const u = body.username.trim().toLowerCase();
        if (!USERNAME_RE.test(u)) return fail(400, "invalid", "username must be 3-30 chars: a-z 0-9 . _ -");
        const domain = Deno.env.get("USERNAME_EMAIL_DOMAIN") ?? "users.makhzan.invalid";
        email = `${u}@${domain}`;
      } else {
        return fail(400, "invalid", "email or username is required");
      }

      const created = await admin.auth.admin.createUser({
        email,
        password: body.password,
        email_confirm: true,
        user_metadata: { full_name: fullName },
      });
      if (created.error || !created.data?.user) {
        const msg = created.error?.message ?? "could not create the auth user";
        const exists = /already|registered|exists/i.test(msg);
        return fail(exists ? 409 : 400, exists ? "email_exists" : "auth_error", msg);
      }
      const newId = created.data.user.id;

      const made = await admin.rpc("svc_create_profile", {
        p_user: newId,
        p_shop: shopId,
        p_full_name: fullName,
        p_role: role,
        p_permissions: perms,
        p_phone: phone,
        p_preset: preset,
        p_created_by: callerId,
      });
      if (made.error) {
        // تراجع: لا نترك حساب Auth بلا ملف تعريف
        await admin.auth.admin.deleteUser(newId);
        return pgFail(made.error);
      }
      return json(200, { ok: true, user: { ...(made.data as Obj), email } });
    }

    // ------------------------------------------------------------ تعديل
    case "update": {
      const userId = str(body.user_id, 64);
      if (!userId) return fail(400, "invalid", "user_id is required");
      const patch: Obj = {};
      if (body.full_name !== undefined) {
        const v = str(body.full_name, 100);
        if (!v) return fail(400, "invalid", "full_name is invalid");
        patch.full_name = v;
      }
      if (body.phone !== undefined) {
        const v = str(body.phone, 30);
        if (v === null) return fail(400, "invalid", "phone is invalid");
        patch.phone = v;
      }
      if (body.role !== undefined) {
        if (body.role !== "manager" && body.role !== "supervisor") return fail(400, "invalid", "role must be manager or supervisor");
        patch.role = body.role;
      }
      if (body.permissions !== undefined) {
        const v = permissionsOf(body.permissions);
        if (v === null) return fail(400, "invalid", "permissions must be an array of strings");
        patch.permissions = v;
      }
      if (body.preset !== undefined) {
        const v = str(body.preset, 30);
        if (v === null) return fail(400, "invalid", "preset is invalid");
        patch.preset = v;
      }
      if (body.active !== undefined) {
        if (typeof body.active !== "boolean") return fail(400, "invalid", "active must be boolean");
        patch.active = body.active;
      }
      if (Object.keys(patch).length === 0) return fail(400, "invalid", "nothing to update");

      const res = await admin.rpc("svc_update_profile", { p_user: userId, p_patch: patch, p_actor: callerId });
      if (res.error) return pgFail(res.error);

      if (typeof patch.active === "boolean") {
        const ban = await admin.auth.admin.updateUserById(userId, { ban_duration: patch.active ? "none" : BAN_FOREVER });
        if (ban.error) {
          return fail(502, "auth_update_failed", `profile updated but login state could not be changed: ${ban.error.message}`);
        }
      }
      return json(200, { ok: true, user: res.data });
    }

    // ------------------------------------------------------------ كلمة المرور
    case "set_password": {
      const userId = str(body.user_id, 64);
      if (!userId) return fail(400, "invalid", "user_id is required");
      if (!validPassword(body.password)) return fail(400, "invalid", "password must be 8-72 characters");
      const target = await admin.rpc("svc_get_profile", { p_user: userId });
      if (target.error) return pgFail(target.error);
      const t = target.data as Obj | null;
      if (!t || t.shop_id !== shopId) return fail(404, "not_found", "user not found");
      const res = await admin.auth.admin.updateUserById(userId, { password: body.password });
      if (res.error) return fail(400, "auth_error", res.error.message);
      return json(200, { ok: true });
    }

    default:
      return fail(400, "invalid", "unknown action (create | update | set_password)");
  }
}

Deno.serve(async (req: Request) => {
  try {
    return await handler(req);
  } catch (e) {
    console.error("admin-users failed", e);
    return fail(500, "internal", e instanceof Error ? e.message : "unexpected error");
  }
});
