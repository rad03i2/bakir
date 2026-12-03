// المخزن — إرسال تذكيرات الديون عبر واتساب تلقائياً (Edge Function)
//
// تستدعيها قاعدة البيانات كل ساعة (pg_cron + pg_net) بالترويسة x-cron-secret، أو المدير يدوياً بتوكنه.
// تحجز الرسائل المستحقة (mode = 'auto') وترسلها عبر WhatsApp Cloud API ثم تسجّل النتيجة.
//
// معطّلة افتراضياً: إن لم تُضبط الأسرار التالية ترد { enabled: false } ولا تلمس أي رسالة:
//   WHATSAPP_TOKEN            توكن دائم لتطبيق Meta (System User)
//   WHATSAPP_PHONE_NUMBER_ID  معرّف رقم الإرسال في WhatsApp Business
//   WHATSAPP_TEMPLATE_NAME    اسم القالب المعتمد (الافتراضي payment_reminder) — ثلاثة متغيرات بالترتيب:
//                             {{1}} اسم الزبون  {{2}} المبلغ مع العملة  {{3}} اسم المحل
//   WHATSAPP_TEMPLATE_LANG    رمز اللغة (الافتراضي ar)
//   WHATSAPP_API_VERSION      (اختياري) الافتراضي v21.0
//   CRON_SECRET               سرّ الاستدعاء من cron (نفس القيمة في app_config.cron_secret)
// ملاحظة: واتساب لا يسمح بالإرسال التلقائي الأول للزبون إلا بقالب معتمد من Meta.
import { createClient } from "npm:@supabase/supabase-js@2";

const CORS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-cron-secret",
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

// مقارنة ثابتة الزمن لسرّ الاستدعاء
function safeEqual(a: string, b: string): boolean {
  const ea = new TextEncoder().encode(a);
  const eb = new TextEncoder().encode(b);
  if (ea.length !== eb.length) return false;
  let diff = 0;
  for (let i = 0; i < ea.length; i++) diff |= ea[i] ^ eb[i];
  return diff === 0;
}

// معاملات قوالب واتساب لا تقبل أسطراً جديدة ولا مسافات متتابعة كثيرة
function clean(v: unknown, max = 200): string {
  return String(v ?? "").replace(/\s+/g, " ").trim().slice(0, max) || "-";
}

export async function handler(req: Request, fetchImpl: typeof fetch = fetch): Promise<Response> {
  if (req.method === "OPTIONS") return new Response("ok", { headers: CORS });
  if (req.method !== "POST") return fail(405, "method_not_allowed", "use POST");

  const url = Deno.env.get("SUPABASE_URL");
  const key = serviceKey();
  if (!url || !key) return fail(500, "server_misconfigured", "SUPABASE_URL and a service key (SUPABASE_SECRET_KEYS or SUPABASE_SERVICE_ROLE_KEY) are required");
  const admin = createClient(url, key, { auth: { persistSession: false, autoRefreshToken: false } });

  // من المتصل؟ cron بالسرّ، أو مدير بتوكنه
  const cronSecret = Deno.env.get("CRON_SECRET");
  const provided = req.headers.get("x-cron-secret");
  let allowed = Boolean(cronSecret && provided && safeEqual(provided, cronSecret));
  if (!allowed) {
    const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
    if (token) {
      const { data: who } = await admin.auth.getUser(token);
      if (who?.user) {
        const prof = await admin.rpc("svc_get_profile", { p_user: who.user.id });
        const me = prof.data as Obj | null;
        allowed = Boolean(me && me.role === "manager" && me.active === true);
      }
    }
  }
  if (!allowed) return fail(401, "unauthorized", "x-cron-secret or a manager token is required");

  const waToken = Deno.env.get("WHATSAPP_TOKEN");
  const phoneId = Deno.env.get("WHATSAPP_PHONE_NUMBER_ID");
  if (!waToken || !phoneId) {
    return json(200, { ok: true, enabled: false, reason: "WHATSAPP_TOKEN / WHATSAPP_PHONE_NUMBER_ID are not set; nothing was sent" });
  }
  const template = Deno.env.get("WHATSAPP_TEMPLATE_NAME") ?? "payment_reminder";
  const lang = Deno.env.get("WHATSAPP_TEMPLATE_LANG") ?? "ar";
  const version = Deno.env.get("WHATSAPP_API_VERSION") ?? "v21.0";
  const endpoint = `https://graph.facebook.com/${version}/${phoneId}/messages`;

  const startedAt = Date.now();
  let claimedTotal = 0;
  let sent = 0;
  let failed = 0;
  const errors: string[] = [];

  // دفعات حتى تفرغ الطابور أو يُستنفد الوقت/الحد
  while (claimedTotal < 200 && Date.now() - startedAt < 100_000) {
    const claim = await admin.rpc("svc_claim_messages", { p_limit: 50 });
    if (claim.error) return fail(500, "db_error", claim.error.message);
    const batch = (claim.data ?? []) as Obj[];
    if (batch.length === 0) break;
    claimedTotal += batch.length;

    for (const m of batch) {
      const vars = ((m.extra as Obj | null)?.vars ?? {}) as Obj;
      const payload = {
        messaging_product: "whatsapp",
        to: String(m.phone_wa),
        type: "template",
        template: {
          name: template,
          language: { code: lang },
          components: [{
            type: "body",
            parameters: [
              { type: "text", text: clean(vars.name) },
              { type: "text", text: clean(`${vars.amount ?? ""} ${vars.currency ?? ""}`) },
              { type: "text", text: clean(vars.shop ?? m.shop_name) },
            ],
          }],
        },
      };
      try {
        const res = await fetchImpl(endpoint, {
          method: "POST",
          headers: { Authorization: `Bearer ${waToken}`, "Content-Type": "application/json" },
          body: JSON.stringify(payload),
        });
        const out = (await res.json().catch(() => ({}))) as Obj;
        const providerId = ((out.messages as Obj[] | undefined)?.[0]?.id as string | undefined) ?? null;
        if (res.ok && providerId) {
          await admin.rpc("svc_finish_message", { p_id: m.id, p_ok: true, p_provider_id: providerId, p_error: null });
          sent++;
        } else {
          const msg = ((out.error as Obj | undefined)?.message as string | undefined) ?? `HTTP ${res.status}`;
          await admin.rpc("svc_finish_message", { p_id: m.id, p_ok: false, p_provider_id: null, p_error: msg });
          failed++;
          if (errors.length < 5) errors.push(msg);
        }
      } catch (e) {
        const msg = e instanceof Error ? e.message : "network error";
        await admin.rpc("svc_finish_message", { p_id: m.id, p_ok: false, p_provider_id: null, p_error: msg });
        failed++;
        if (errors.length < 5) errors.push(msg);
      }
    }
  }

  return json(200, { ok: true, enabled: true, claimed: claimedTotal, sent, failed, errors });
}

Deno.serve(async (req: Request) => {
  try {
    return await handler(req);
  } catch (e) {
    console.error("send-reminders failed", e);
    return fail(500, "internal", e instanceof Error ? e.message : "unexpected error");
  }
});
