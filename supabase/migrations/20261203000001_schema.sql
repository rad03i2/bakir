-- ============================================================================
-- المخزن (Makhzan) — Supabase backend — الملف 1 من 5: الجداول والقواعد الأساسية
--
-- المبدأ الأمني: كل الجداول في مخطط خاص `app` غير مكشوف عبر الـ API، مع تفعيل RLS
-- وبلا أي صلاحية لـ anon/authenticated. الوصول الوحيد عبر دوال RPC (security definer)
-- في المخطط `public` تتحقق من هوية المستخدم وصلاحياته (انظر الملفات 2 و3 و4).
--
-- الملف قابل لإعادة التشغيل (idempotent): create ... if not exists / create or replace.
-- لا يحتوي أي أمر حذف جداول أو بيانات.
-- ============================================================================

create schema if not exists app;
revoke all on schema app from public;
revoke all on schema app from anon, authenticated;

-- ---------------------------------------------------------------------------
-- إعدادات عامة للنظام (صف واحد)
-- ---------------------------------------------------------------------------
create table if not exists app.app_config (
  id                 boolean primary key default true check (id),
  schema_version     int  not null default 1,
  -- أقل إصدار من التطبيقات مسموح له بالمزامنة (يرفع عند تغيير غير متوافق)
  min_client_version text not null default '0.0.0',
  -- عنوان دوال Edge (https://<ref>.supabase.co/functions/v1) لاستدعاء الإرسال التلقائي من cron
  functions_base_url text,
  -- سرّ استدعاء الدالة من cron (يُنشأ في خطوة الإعداد ولا يُطبع)
  cron_secret        text,
  updated_at         timestamptz not null default now()
);
insert into app.app_config (id) values (true) on conflict (id) do nothing;

-- ---------------------------------------------------------------------------
-- المحل (يدعم عدة محلات مستقبلاً؛ اليوم محل واحد)
-- ---------------------------------------------------------------------------
create table if not exists app.shops (
  id              uuid primary key default gen_random_uuid(),
  name            text not null check (length(btrim(name)) between 1 and 120),
  phone           text not null default '',
  address         text not null default '',
  -- العملة ثابتة: دينار عراقي. لا تُغيَّر من التطبيقات.
  currency_code   text not null default 'IQD',
  currency_symbol text not null default 'د.ع',
  timezone        text not null default 'Asia/Baghdad',
  -- إعدادات: reminders {...} و receipt {...} (انظر الملف 4)
  settings        jsonb not null default '{}'::jsonb,
  created_at      timestamptz not null default now()
);

-- ---------------------------------------------------------------------------
-- المستخدمون: ملف تعريف لكل حساب في auth.users
-- ---------------------------------------------------------------------------
create table if not exists app.profiles (
  id          uuid primary key references auth.users (id) on delete cascade,
  shop_id     uuid not null references app.shops (id),
  full_name   text not null default '',
  phone       text not null default '',
  role        text not null check (role in ('manager', 'supervisor')),
  -- صلاحيات المشرف (المدير يملك كل شيء ولا يُنظر لهذا العمود)
  permissions text[] not null default '{}',
  -- اسم القالب المستعمل عند الإنشاء (للعرض فقط): all | accountant | cashier | warehouse | viewer | custom
  preset      text,
  active      boolean not null default true,
  created_at  timestamptz not null default now(),
  created_by  uuid,
  updated_at  timestamptz not null default now()
);
create index if not exists profiles_shop_idx on app.profiles (shop_id);

-- ---------------------------------------------------------------------------
-- الأجهزة: لكل جهاز رمز قصير (A, B, ... AA) يدخل في ترقيم الوصولات A-0001
-- ---------------------------------------------------------------------------
create table if not exists app.devices (
  id           uuid primary key,
  shop_id      uuid not null references app.shops (id),
  user_id      uuid references auth.users (id) on delete set null,
  name         text not null default '',
  platform     text not null default 'other' check (platform in ('windows', 'android', 'other')),
  code         text not null,
  app_version  text not null default '',
  last_seen_at timestamptz not null default now(),
  created_at   timestamptz not null default now(),
  unique (shop_id, code)
);

-- ---------------------------------------------------------------------------
-- الجداول المتزامنة. أعمدة مشتركة في كلها:
--   id          uuid من التطبيق
--   updated_at  توقيت التعديل بالمللي ثانية من التطبيق (الأحدث يفوز LWW)
--   deleted     حذف ناعم (لا حذف فعلي أبداً)
--   server_ts   توقيت الخادم عند آخر كتابة — مؤشر المزامنة (pull)
--   extra       حقل مرن لإضافات مستقبلية بلا تغيير في قاعدة البيانات
-- لا يُخزَّن أي رقم مشتق (المتوفر، الأرباح، رصيد الزبون...): يُحسب من الحركات.
-- ---------------------------------------------------------------------------

create table if not exists app.products (
  id          uuid primary key,
  shop_id     uuid not null references app.shops (id),
  name        text not null check (length(btrim(name)) between 1 and 200),
  unit        text not null default 'قطعة',
  per_pallet  numeric not null default 0 check (per_pallet >= 0),
  buy_price   numeric not null default 0 check (buy_price >= 0),
  sell_price  numeric not null default 0 check (sell_price >= 0),
  min_stock   numeric not null default 0 check (min_stock >= 0),
  color       text not null default '#0f766e',
  extra       jsonb not null default '{}'::jsonb,
  updated_at  bigint not null check (updated_at > 0),
  deleted     boolean not null default false,
  server_ts   timestamptz not null default clock_timestamp(),
  created_at  timestamptz not null default now(),
  created_by  uuid,
  updated_by  uuid,
  unique (id, shop_id)
);

create table if not exists app.customers (
  id                uuid primary key,
  shop_id           uuid not null references app.shops (id),
  name              text not null check (length(btrim(name)) between 1 and 200),
  phone             text not null default '',
  phone2            text not null default '',
  address           text not null default '',
  area              text not null default '',
  category          text not null default '',
  notes             text not null default '',
  -- الدين السابق (قبل استعمال البرنامج) وتاريخه
  opening_balance   numeric not null default 0 check (opening_balance >= 0),
  opening_date      date,
  -- 0 = بلا حد
  credit_limit      numeric not null default 0 check (credit_limit >= 0),
  -- مهلة السداد بالأيام بعد تاريخ الدين
  payment_term_days int not null default 0 check (payment_term_days between 0 and 3650),
  reminders_enabled boolean not null default true,
  extra             jsonb not null default '{}'::jsonb,
  updated_at        bigint not null check (updated_at > 0),
  deleted           boolean not null default false,
  server_ts         timestamptz not null default clock_timestamp(),
  created_at        timestamptz not null default now(),
  created_by        uuid,
  updated_by        uuid,
  unique (id, shop_id),
  -- الدين السابق يحتاج تاريخاً (لحساب أقدم دين غير مسدَّد وأيام التأخير)
  constraint customers_opening_needs_date check (opening_balance = 0 or opening_date is not null)
);

-- الشاحنة = وصول بضاعة. بنودها هي حركات شراء (transactions.truck_id) فتدخل المخزن تلقائياً.
create table if not exists app.trucks (
  id           uuid primary key,
  shop_id      uuid not null references app.shops (id),
  truck_no     text not null default '',
  plate        text not null default '',
  driver_name  text not null default '',
  driver_phone text not null default '',
  supplier     text not null default '',
  arrived_on   date not null,
  arrived_time text check (arrived_time is null or arrived_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
  freight_cost numeric not null default 0 check (freight_cost >= 0),
  other_costs  numeric not null default 0 check (other_costs >= 0),
  note         text not null default '',
  extra        jsonb not null default '{}'::jsonb,
  updated_at   bigint not null check (updated_at > 0),
  deleted      boolean not null default false,
  server_ts    timestamptz not null default clock_timestamp(),
  created_at   timestamptz not null default now(),
  created_by   uuid,
  updated_by   uuid,
  unique (id, shop_id)
);

create table if not exists app.transactions (
  id          uuid primary key,
  shop_id     uuid not null references app.shops (id),
  type        text not null check (type in ('buy', 'sell')),
  product_id  uuid not null,
  qty         numeric not null check (qty > 0),
  price       numeric not null check (price >= 0),
  date        date not null,
  -- المورد (شراء) أو اسم الزبون (بيع) كنص حر
  party       text not null default '',
  note        text not null default '',
  -- بيع لزبون مسجَّل (للدين)
  customer_id uuid,
  -- المبلغ المدفوع عند البيع. null = دُفع كاملاً نقداً. الدين = الإجمالي − المدفوع
  paid_amount numeric check (paid_amount >= 0),
  -- بند ضمن شاحنة (شراء فقط)
  truck_id    uuid,
  receipt_no  text not null default '',
  device_id   uuid,
  extra       jsonb not null default '{}'::jsonb,
  updated_at  bigint not null check (updated_at > 0),
  deleted     boolean not null default false,
  server_ts   timestamptz not null default clock_timestamp(),
  created_at  timestamptz not null default now(),
  created_by  uuid,
  updated_by  uuid,
  foreign key (product_id, shop_id) references app.products (id, shop_id),
  foreign key (customer_id, shop_id) references app.customers (id, shop_id),
  foreign key (truck_id, shop_id) references app.trucks (id, shop_id),
  constraint tx_customer_only_sell check (customer_id is null or type = 'sell'),
  constraint tx_truck_only_buy check (truck_id is null or type = 'buy'),
  constraint tx_paid_only_sell check (paid_amount is null or type = 'sell'),
  constraint tx_paid_needs_customer check (paid_amount is null or customer_id is not null),
  constraint tx_paid_le_total check (paid_amount is null or paid_amount <= round(qty * price, 2))
);

-- دفعات الزبائن. kind: payment (تسديد) | discount (خصم/إعفاء) | charge (زيادة على الدين)
create table if not exists app.payments (
  id          uuid primary key,
  shop_id     uuid not null references app.shops (id),
  customer_id uuid not null,
  amount      numeric not null check (amount > 0),
  kind        text not null default 'payment' check (kind in ('payment', 'discount', 'charge')),
  method      text not null default 'cash' check (method in ('cash', 'transfer', 'check', 'other')),
  date        date not null,
  note        text not null default '',
  receipt_no  text not null default '',
  device_id   uuid,
  extra       jsonb not null default '{}'::jsonb,
  updated_at  bigint not null check (updated_at > 0),
  deleted     boolean not null default false,
  server_ts   timestamptz not null default clock_timestamp(),
  created_at  timestamptz not null default now(),
  created_by  uuid,
  updated_by  uuid,
  foreign key (customer_id, shop_id) references app.customers (id, shop_id)
);

-- طابور الرسائل (تذكيرات الدين، وصولات، كشوفات). الإرسال اليدوي يتم من التطبيق عبر wa.me،
-- والإرسال التلقائي الكامل عبر دالة Edge + WhatsApp Cloud API (اختياري).
create table if not exists app.outbound_messages (
  id               uuid primary key,
  shop_id          uuid not null references app.shops (id),
  kind             text not null check (kind in ('reminder', 'receipt', 'statement', 'custom')),
  mode             text not null default 'manual' check (mode in ('manual', 'auto')),
  channel          text not null default 'whatsapp' check (channel in ('whatsapp')),
  status           text not null default 'queued'
                   check (status in ('queued', 'sending', 'sent', 'failed', 'skipped', 'cancelled')),
  customer_id      uuid,
  phone_wa         text not null default '',
  body             text not null default '',
  ref_type         text,
  ref_id           uuid,
  scheduled_for    timestamptz not null default now(),
  sent_at          timestamptz,
  attempts         int not null default 0,
  error            text,
  provider_message_id text,
  balance_snapshot numeric,
  extra            jsonb not null default '{}'::jsonb,
  updated_at       bigint not null check (updated_at > 0),
  deleted          boolean not null default false,
  server_ts        timestamptz not null default clock_timestamp(),
  created_at       timestamptz not null default now(),
  created_by       uuid,
  updated_by       uuid,
  foreign key (customer_id, shop_id) references app.customers (id, shop_id)
);

-- سجل تدقيق مختصر: من عدّل/حذف ماذا ومتى (يُملأ تلقائياً بمشغّل)
create table if not exists app.audit_log (
  id      bigint generated always as identity primary key,
  shop_id uuid not null,
  at      timestamptz not null default now(),
  actor   uuid,
  tbl     text not null,
  row_id  uuid not null,
  op      text not null check (op in ('update', 'delete', 'restore')),
  changes jsonb not null default '{}'::jsonb
);

-- ---------------------------------------------------------------------------
-- فهارس المزامنة والاستعلام
-- ---------------------------------------------------------------------------
create index if not exists products_sync_idx          on app.products          (shop_id, server_ts, id);
create index if not exists customers_sync_idx         on app.customers         (shop_id, server_ts, id);
create index if not exists trucks_sync_idx            on app.trucks            (shop_id, server_ts, id);
create index if not exists transactions_sync_idx      on app.transactions      (shop_id, server_ts, id);
create index if not exists payments_sync_idx          on app.payments          (shop_id, server_ts, id);
create index if not exists outbound_messages_sync_idx on app.outbound_messages (shop_id, server_ts, id);

create index if not exists transactions_customer_idx on app.transactions (customer_id) where customer_id is not null;
create index if not exists transactions_truck_idx    on app.transactions (truck_id)    where truck_id is not null;
create index if not exists transactions_product_idx  on app.transactions (product_id);
create index if not exists payments_customer_idx     on app.payments     (customer_id);
create index if not exists outbound_queue_idx        on app.outbound_messages (shop_id, status, scheduled_for)
  where status in ('queued', 'sending');
-- تذكير واحد فعّال لكل زبون في كل وقت (يمنع التكرار عند تشغيلين متزامنين)
create unique index if not exists outbound_one_open_reminder_idx
  on app.outbound_messages (customer_id)
  where kind = 'reminder' and status in ('queued', 'sending') and not deleted;
create index if not exists audit_log_idx on app.audit_log (shop_id, at desc);

-- ---------------------------------------------------------------------------
-- مشغّلات
-- ---------------------------------------------------------------------------

-- مؤشر المزامنة: كل كتابة تأخذ توقيت الخادم بدقة الميكروثانية
create or replace function app.tg_touch() returns trigger
language plpgsql set search_path = '' as $$
begin
  new.server_ts := clock_timestamp();
  return new;
end $$;

-- فرق بين صفين jsonb: {col: [القديم, الجديد]} بلا الأعمدة الإدارية
create or replace function app.jsonb_diff(p_old jsonb, p_new jsonb) returns jsonb
language sql immutable set search_path = '' as $$
  select coalesce(jsonb_object_agg(n.key, jsonb_build_array(p_old -> n.key, n.value)), '{}'::jsonb)
    from jsonb_each(p_new) n
   where n.key not in ('server_ts', 'updated_at', 'updated_by', 'created_at', 'created_by')
     and (p_old -> n.key) is distinct from n.value
$$;

create or replace function app.tg_audit() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  v_old  jsonb := to_jsonb(old);
  v_new  jsonb := to_jsonb(new);
  v_diff jsonb := app.jsonb_diff(to_jsonb(old), to_jsonb(new));
  v_op   text;
begin
  if v_diff = '{}'::jsonb then
    return new;
  end if;
  v_op := case
            when (v_new ->> 'deleted')::boolean and not (v_old ->> 'deleted')::boolean then 'delete'
            when not (v_new ->> 'deleted')::boolean and (v_old ->> 'deleted')::boolean then 'restore'
            else 'update'
          end;
  insert into app.audit_log (shop_id, actor, tbl, row_id, op, changes)
  values (new.shop_id, auth.uid(), tg_table_name, new.id, v_op, v_diff);
  return new;
end $$;

do $$
declare t text;
begin
  foreach t in array array['products', 'customers', 'trucks', 'transactions', 'payments', 'outbound_messages'] loop
    execute format('create or replace trigger touch_%1$s before insert or update on app.%1$I
                    for each row execute function app.tg_touch()', t);
    execute format('create or replace trigger audit_%1$s after update on app.%1$I
                    for each row execute function app.tg_audit()', t);
  end loop;
end $$;

-- ---------------------------------------------------------------------------
-- RLS: مفعّل على كل شيء وبلا سياسات = لا وصول مباشر لأي دور (حتى لو مُنحت صلاحية بالخطأ).
-- الدوال (security definer) يملكها مالك الجداول فتتجاوز RLS عمداً بعد فحص الصلاحيات.
-- ---------------------------------------------------------------------------
do $$
declare t text;
begin
  foreach t in array array['app_config', 'shops', 'profiles', 'devices', 'products', 'customers', 'trucks',
                           'transactions', 'payments', 'outbound_messages', 'audit_log'] loop
    execute format('alter table app.%I enable row level security', t);
    execute format('revoke all on app.%I from public, anon, authenticated', t);
  end loop;
end $$;

-- ---------------------------------------------------------------------------
-- دوال مساعدة عامة
-- ---------------------------------------------------------------------------

-- الآن بالمللي ثانية (توقيت LWW عندما يكتب الخادم نفسه)
create or replace function app.now_ms() returns bigint
language sql stable set search_path = '' as $$
  select (extract(epoch from clock_timestamp()) * 1000)::bigint
$$;

-- رقم واتساب بالصيغة الدولية بلا + (للروابط wa.me). للعراق: 0770… و 770… و +964… و 00964… كلها → 964770…
-- نتيجة فارغة = رقم غير صالح. يطابقها التطبيقان (ويندوز وأندرويد) بمتجهات ذهبية.
create or replace function app.normalize_phone(p text) returns text
language plpgsql immutable set search_path = '' as $$
declare d text;
begin
  if p is null then return ''; end if;
  d := regexp_replace(translate(p, '٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹', '01234567890123456789'), '[^0-9]', '', 'g');
  if d = '' then return ''; end if;
  if left(d, 2) = '00' then
    d := substr(d, 3);
  end if;
  if left(d, 4) = '9640' then
    d := '964' || substr(d, 5);
  elsif left(d, 3) = '964' then
    null;
  elsif left(d, 1) = '0' then
    d := '964' || substr(d, 2);
  elsif left(d, 1) = '7' and length(d) = 10 then
    d := '964' || d;
  end if;
  if length(d) < 10 or length(d) > 15 then return ''; end if;
  return d;
end $$;

-- إشعار الأجهزة بتغيير (اختياري، يعمل فقط إن كان Realtime متاحاً؛ لا يُفشل أي عملية أبداً)
create or replace function app.notify_shop(p_shop uuid, p_event text, p_payload jsonb default '{}'::jsonb) returns void
language plpgsql security definer set search_path = '' as $$
begin
  if to_regprocedure('realtime.send(jsonb,text,text,boolean)') is not null then
    execute 'select realtime.send($1, $2, $3, true)'
      using p_payload, p_event, 'shop:' || p_shop::text;
  end if;
exception when others then
  null;
end $$;

notify pgrst, 'reload schema';
