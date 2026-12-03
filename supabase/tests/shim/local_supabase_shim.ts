// محاكي محلي لـ Supabase — للاختبار فقط، لا يُنشر ولا يُستعمل في الإنتاج.
//
// يقدّم فوق قاعدة PostgreSQL المحلية ما يقدّمه Supabase للتطبيقات:
//   • PostgREST:  POST /rest/v1/rpc/<fn>   (أسماء الوسائط من جسم JSON، تحويل أخطاء SQLSTATE إلى HTTP كما يفعل PostgREST)
//   • GoTrue:     POST /auth/v1/token?grant_type=password ، GET /auth/v1/user ، واجهة /auth/v1/admin/users (إنشاء/تعديل/حذف)
//   • Edge:       POST /functions/v1/admin-users و /functions/v1/send-reminders — يشغّل كود الدالتين الحقيقي
//                 (ومعه مكتبة supabase-js الحقيقية موجَّهة إلى هذا المحاكي).
// الهدف: تجربة supabase/tests/smoke.js وكود الدوال من الطرف إلى الطرف قبل لمس المشروع الحقيقي.
// الفرق المقصود عن الحقيقة: التوكنات هنا غير موقَّعة، وكلمات المرور تُخزَّن كنص صريح بالبادئة plain:.
//
// تشغيل: deno run --allow-net --allow-env --allow-read --allow-write=/var/run/postgresql tests/shim/local_supabase_shim.ts   (الكتابة لازمة لمقبس يونكس)
// متغيرات: SHIM_PORT (54399) MK_DB (mk_test) PGHOST PGPORT PGUSER SHIM_ANON_KEY SHIM_SERVICE_KEY
//          SHIM_REJECT_INVALID_TLD=1 لمحاكاة رفض Auth لعناوين .invalid (لتجربة مسار البريد البديل)
// deno-lint-ignore-file no-explicit-any
import postgres from "npm:postgres@3";

const PORT = Number(Deno.env.get("SHIM_PORT") ?? 54399);
const DB = Deno.env.get("MK_DB") ?? "mk_test";
const ANON = Deno.env.get("SHIM_ANON_KEY") ?? "anon-test-key";
const SERVICE = Deno.env.get("SHIM_SERVICE_KEY") ?? "service-test-key";
const REJECT_INVALID = Deno.env.get("SHIM_REJECT_INVALID_TLD") === "1";

const sql = postgres({
  host: Deno.env.get("PGHOST") ?? "/var/run/postgresql",
  port: Number(Deno.env.get("PGPORT") ?? 54329),
  username: Deno.env.get("PGUSER") ?? "postgres",
  database: DB,
  max: 5,
  onnotice: () => {},
});

// دوال Edge تستدعي Deno.serve عند الاستيراد؛ نعطّلها مؤقتاً ونوجّه الطلبات إليها بأنفسنا
const realServe = Deno.serve.bind(Deno);
(Deno as any).serve = () => ({});
Deno.env.set("SUPABASE_URL", `http://127.0.0.1:${PORT}`);
Deno.env.set("SUPABASE_SERVICE_ROLE_KEY", SERVICE);
const adminFn = await import("../../functions/admin-users/index.ts");
const remindersFn = await import("../../functions/send-reminders/index.ts");
(Deno as any).serve = realServe;

// ------------------------------------------------------------------------------------------ أدوات
const json = (status: number, body: unknown) =>
  new Response(body === undefined ? null : JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
const b64 = (o: unknown) => btoa(JSON.stringify(o)).replace(/=+$/, "").replace(/\+/g, "-").replace(/\//g, "_");
const mkToken = (u: { id: string; email: string }) =>
  `${b64({ alg: "none", typ: "JWT" })}.${b64({ sub: u.id, role: "authenticated", aud: "authenticated", email: u.email, exp: Math.floor(Date.now() / 1000) + 3600 })}.shim`;
function parseToken(tok: string): any | null {
  try {
    const c = JSON.parse(atob(tok.split(".")[1].replace(/-/g, "+").replace(/_/g, "/")));
    return c && c.sub && c.exp * 1000 > Date.now() ? c : null;
  } catch {
    return null;
  }
}
const bearer = (req: Request) => (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();

type Ctx = { role: "anon" | "authenticated" | "service_role"; claims: any };
function authCtx(req: Request): Ctx | Response {
  const apikey = req.headers.get("apikey");
  const tok = bearer(req);
  if (!apikey && !tok) return json(401, { message: "No API key found in request", hint: "No `apikey` request header or url param was found." });
  if (apikey && apikey !== ANON && apikey !== SERVICE) return json(401, { message: "Invalid API key" });
  const t = tok || apikey!;
  if (t === SERVICE) return { role: "service_role", claims: { role: "service_role" } };
  if (t === ANON) return { role: "anon", claims: { role: "anon" } };
  const c = parseToken(t);
  if (!c) return json(401, { code: "PGRST301", message: "JWT invalid or expired" });
  return { role: "authenticated", claims: c };
}

// SQLSTATE → حالة HTTP كما يفعل PostgREST
function pgStatus(code: string, role: string): number {
  if (code === "42501") return role === "anon" ? 401 : 403;
  if (code === "P0001") return 400;
  if (code === "23503" || code === "23505") return 409;
  if (code === "42883" || code === "42P01") return 404;
  if (code.startsWith("P0")) return 500;
  if (code.startsWith("22") || code.startsWith("23") || code.startsWith("42")) return 400;
  return 500;
}

// ------------------------------------------------------------------------------------------ REST
async function rest(req: Request, url: URL): Promise<Response> {
  const ctx = authCtx(req);
  if (ctx instanceof Response) return ctx;
  const profile = req.headers.get("accept-profile") ?? req.headers.get("content-profile");
  if (profile && profile !== "public") {
    return json(406, { code: "PGRST106", message: "The schema must be one of the following: public, graphql_public", details: null, hint: null });
  }
  const m = url.pathname.match(/^\/rest\/v1\/rpc\/([A-Za-z0-9_]+)$/);
  if (!m) {
    const t = url.pathname.replace(/^\/rest\/v1\/?/, "");
    if (t === "") return json(200, { swagger: "2.0" });
    return json(404, { code: "PGRST205", message: `Could not find the table 'public.${t}' in the schema cache`, details: null, hint: null });
  }
  if (req.method !== "POST") return json(405, { message: "rpc: use POST in this shim" });
  const name = m[1];
  const body = (await req.json().catch(() => ({}))) ?? {};

  const meta = await sql`
    select coalesce(p.proargnames, '{}'::text[]) as argnames,
           (select coalesce(array_agg(format_type(t, null) order by o), '{}') from unnest(p.proargtypes::oid[]) with ordinality as x(t, o)) as argtypes
      from pg_proc p where p.pronamespace = 'public'::regnamespace and p.proname = ${name}`;
  if (meta.length !== 1) {
    return json(404, { code: "PGRST202", message: `Could not find the function public.${name} in the schema cache`, details: null, hint: null });
  }
  const argnames: string[] = meta[0].argnames;
  const argtypes: string[] = meta[0].argtypes;
  const parts: string[] = [];
  const params: (string | null)[] = [];
  argnames.forEach((a, i) => {
    if (!(a in body)) return;
    const v = body[a];
    params.push(v === null || v === undefined ? null : typeof v === "string" && argtypes[i] !== "jsonb" && argtypes[i] !== "text[]" ? v : JSON.stringify(v));
    const n = params.length;
    const t = argtypes[i];
    if (t === "text[]") parts.push(`${a} := coalesce((select array_agg(x) from jsonb_array_elements_text($${n}::text::jsonb) x), '{}'::text[])`);
    else parts.push(`${a} := $${n}::text::${t}`);
  });
  try {
    const out = await sql.begin(async (tx) => {
      await tx.unsafe(`select set_config('request.jwt.claims', $1, true), set_config('role', $2, true)`, [JSON.stringify(ctx.claims), ctx.role]);
      const rows = await tx.unsafe(`select public.${name}(${parts.join(", ")}) as r`, params as any);
      return rows[0]?.r ?? null;
    });
    return json(200, out);
  } catch (e: any) {
    const code = String(e.code ?? "XX000");
    return json(pgStatus(code, ctx.role), { code, message: e.message, details: e.detail ?? null, hint: e.hint ?? null });
  }
}

// ------------------------------------------------------------------------------------------ GoTrue
const userJson = (u: any) => ({ id: u.id, aud: "authenticated", role: "authenticated", email: u.email, email_confirmed_at: u.email_confirmed_at, created_at: u.created_at, user_metadata: u.raw_user_meta_data ?? {} });

async function auth(req: Request, url: URL): Promise<Response> {
  const apikey = req.headers.get("apikey");
  if (apikey !== ANON && apikey !== SERVICE) return json(401, { code: 401, error_code: "no_authorization", msg: "No API key found in request" });
  const path = url.pathname.replace(/^\/auth\/v1/, "");

  if (path === "/token" && req.method === "POST" && url.searchParams.get("grant_type") === "password") {
    const b = await req.json().catch(() => ({}));
    const rows = await sql`select id, email, encrypted_password, banned_until from auth.users where lower(email) = lower(${String(b.email ?? "")})`;
    if (rows.length === 0 || rows[0].encrypted_password !== "plain:" + b.password) {
      return json(400, { code: 400, error_code: "invalid_credentials", msg: "Invalid login credentials" });
    }
    if (rows[0].banned_until && new Date(rows[0].banned_until) > new Date()) {
      return json(400, { code: 400, error_code: "user_banned", msg: "User is banned" });
    }
    await sql`update auth.users set last_sign_in_at = now() where id = ${rows[0].id}`;
    return json(200, { access_token: mkToken(rows[0] as any), token_type: "bearer", expires_in: 3600, refresh_token: "shim-refresh", user: { id: rows[0].id, email: rows[0].email } });
  }

  if (path === "/user" && req.method === "GET") {
    const c = parseToken(bearer(req));
    if (!c) return json(401, { code: 401, error_code: "bad_jwt", msg: "invalid JWT: unable to parse or verify signature" });
    const rows = await sql`select * from auth.users where id = ${c.sub}`;
    return rows.length ? json(200, userJson(rows[0])) : json(404, { code: 404, error_code: "user_not_found", msg: "User from sub claim in JWT does not exist" });
  }

  if (path.startsWith("/admin/users")) {
    if (bearer(req) !== SERVICE) return json(403, { code: 403, error_code: "not_admin", msg: "User not allowed" });
    const id = path.split("/")[3];
    if (req.method === "POST" && !id) {
      const b = await req.json().catch(() => ({}));
      const email = String(b.email ?? "").trim().toLowerCase();
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) || (REJECT_INVALID && email.endsWith(".invalid"))) {
        return json(422, { code: 422, error_code: "email_address_invalid", msg: `Email address "${email}" is invalid` });
      }
      if (typeof b.password === "string" && b.password.length < 6) return json(422, { code: 422, error_code: "weak_password", msg: "Password should be at least 6 characters." });
      try {
        const rows = await sql`
          insert into auth.users (id, aud, role, email, email_confirmed_at, encrypted_password, raw_user_meta_data)
          values (gen_random_uuid(), 'authenticated', 'authenticated', ${email}, ${b.email_confirm ? sql`now()` : null}, ${"plain:" + (b.password ?? "")}, ${sql.json(b.user_metadata ?? {})})
          returning *`;
        return json(200, userJson(rows[0]));
      } catch (e: any) {
        if (e.code === "23505") return json(422, { code: 422, error_code: "email_exists", msg: "A user with this email address has already been registered" });
        throw e;
      }
    }
    if (req.method === "GET" && id) { // supabase-js يجلب المستخدم قبل حذفه
      const rows = await sql`select * from auth.users where id = ${id}`;
      return rows.length ? json(200, userJson(rows[0])) : json(404, { code: 404, error_code: "user_not_found", msg: "User not found" });
    }
    if (req.method === "PUT" && id) {
      const b = await req.json().catch(() => ({}));
      const rows = await sql`select id from auth.users where id = ${id}`;
      if (!rows.length) return json(404, { code: 404, error_code: "user_not_found", msg: "User not found" });
      if (typeof b.password === "string") await sql`update auth.users set encrypted_password = ${"plain:" + b.password} where id = ${id}`;
      if (typeof b.ban_duration === "string") {
        if (b.ban_duration === "none") await sql`update auth.users set banned_until = null where id = ${id}`;
        else {
          const h = Number(b.ban_duration.replace(/h$/, ""));
          await sql`update auth.users set banned_until = now() + make_interval(hours => ${h}) where id = ${id}`;
        }
      }
      const u = await sql`select * from auth.users where id = ${id}`;
      return json(200, userJson(u[0]));
    }
    if (req.method === "DELETE" && id) {
      await sql`delete from auth.users where id = ${id}`;
      return json(200, {});
    }
  }
  return json(404, { code: 404, error_code: "not_found", msg: "shim: unsupported auth route " + path });
}

// ------------------------------------------------------------------------------------------ التوجيه
const LOG = Deno.env.get("SHIM_LOG") === "1";
Deno.serve({ port: PORT, hostname: "127.0.0.1", onListen: () => console.log(`shim listening on ${PORT} (db ${DB})`) }, async (req) => {
  const url = new URL(req.url);
  if (LOG) console.log(req.method, url.pathname + url.search);
  try {
    if (url.pathname.startsWith("/rest/v1")) return await rest(req, url);
    if (url.pathname.startsWith("/auth/v1")) return await auth(req, url);
    if (url.pathname === "/functions/v1/admin-users") return await adminFn.handler(req);
    if (url.pathname === "/functions/v1/send-reminders") return await remindersFn.handler(req);
    return json(404, { message: "shim: unknown route " + url.pathname });
  } catch (e: any) {
    console.error("shim error", e);
    return json(500, { message: String(e?.message ?? e) });
  }
});
