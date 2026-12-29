-- المخزن (Makhzan) — إعداد Supabase كاملاً في ملف واحد (مولَّد من migrations/*.sql بواسطة build_setup.sh).
-- يعمل كله أو لا يعمل شيء (معاملة واحدة)، وآمن إعادة تشغيله.

-- ###################### 20261203000001_schema.sql ######################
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

-- ###################### 20261203000002_identity.sql ######################
-- ============================================================================
-- المخزن (Makhzan) — الملف 2 من 5: الهوية والصلاحيات وإدارة المستخدمين والمحل
--
-- كل دالة public.api_* : security definer + search_path فارغ + تفحص الهوية والصلاحية بنفسها.
-- التنفيذ مسموح لـ authenticated فقط (api_ping لـ anon أيضاً). دوال svc_* لـ service_role فقط
-- (تستعملها دوال Edge). قابل لإعادة التشغيل.
-- ============================================================================

-- ---------------------------------------------------------------------------
-- كتالوج الصلاحيات
-- ---------------------------------------------------------------------------
create or replace function app.all_permissions() returns text[]
language sql immutable set search_path = '' as $$
  select array[
    'products.view', 'products.create', 'products.edit', 'products.delete',
    'sales.view', 'sales.create', 'sales.edit', 'sales.delete',
    'purchases.view', 'purchases.create', 'purchases.edit', 'purchases.delete',
    'trucks.view', 'trucks.create', 'trucks.edit', 'trucks.delete',
    'customers.view', 'customers.create', 'customers.edit', 'customers.delete',
    'payments.view', 'payments.create', 'payments.edit', 'payments.delete',
    'reminders.send', 'reminders.manage',
    'finance.view', 'reports.view', 'settings.edit', 'users.manage'
  ]
$$;

-- الصلاحيات الفعلية: المدير = كل شيء. المشرف = ما مُنح + ما يلزمه ضمنياً:
--  • إضافة/تعديل/حذف مورد ⇒ عرضه  • المبيعات/المشتريات/الشاحنات ⇒ عرض الأصناف
--  • المشتريات ⇒ عرض الشاحنات  • المبيعات/الدفعات ⇒ عرض الزبائن  • عرض الزبائن ⇒ عرض دفعاتهم (لحساب الرصيد)
create or replace function app.effective_permissions(p_role text, p_perms text[]) returns text[]
language plpgsql immutable set search_path = '' as $$
declare
  v text[];
  r text;
begin
  if p_role = 'manager' then
    return app.all_permissions();
  end if;
  select coalesce(array_agg(distinct k), '{}') into v
    from unnest(coalesce(p_perms, '{}')) k
   where k = any (app.all_permissions()) and k <> 'users.manage';
  foreach r in array array['products', 'sales', 'purchases', 'trucks', 'customers', 'payments'] loop
    if (r || '.create') = any (v) or (r || '.edit') = any (v) or (r || '.delete') = any (v) then
      v := array_append(v, r || '.view');
    end if;
  end loop;
  if 'purchases.view' = any (v) then v := array_append(v, 'trucks.view'); end if;
  if 'sales.view' = any (v) or 'purchases.view' = any (v) or 'trucks.view' = any (v) then
    v := array_append(v, 'products.view');
  end if;
  if 'sales.view' = any (v) or 'payments.view' = any (v) then v := array_append(v, 'customers.view'); end if;
  if 'customers.view' = any (v) then v := array_append(v, 'payments.view'); end if;
  select coalesce(array_agg(distinct k order by k), '{}') into v from unnest(v) k;
  return v;
end $$;

-- تحقق من قائمة صلاحيات مُدخلة: كلها معروفة، ولا users.manage للمشرف
create or replace function app.validate_permissions(p_perms text[]) returns text[]
language plpgsql immutable set search_path = '' as $$
declare k text; v text[] := '{}';
begin
  foreach k in array coalesce(p_perms, '{}') loop
    if not (k = any (app.all_permissions())) then
      raise exception 'invalid_permission: %', k using errcode = '22023';
    end if;
    if k = 'users.manage' then
      raise exception 'invalid_permission: users.manage is for managers only' using errcode = '22023';
    end if;
    if not (k = any (v)) then v := array_append(v, k); end if;
  end loop;
  return v;
end $$;

-- ---------------------------------------------------------------------------
-- العضو الحالي (يرفض غير المسجّل أو المعطّل)
-- ---------------------------------------------------------------------------
create or replace function app.require_member() returns app.profiles
language plpgsql security definer set search_path = '' as $$
declare v app.profiles;
begin
  if auth.uid() is null then
    raise exception 'not_authenticated' using errcode = '42501';
  end if;
  select * into v from app.profiles where id = auth.uid();
  if not found then
    raise exception 'not_a_member' using errcode = '42501';
  end if;
  if not v.active then
    raise exception 'account_disabled' using errcode = '42501';
  end if;
  return v;
end $$;

-- ---------------------------------------------------------------------------
-- الإعدادات الافتراضية للمحل (تُدمج مع المخزَّن عند القراءة)
-- ---------------------------------------------------------------------------
create or replace function app.default_settings() returns jsonb
language sql immutable set search_path = '' as $$
  select jsonb_build_object(
    'reminders', jsonb_build_object(
      'enabled', false,            -- تشغيل التوليد اليومي التلقائي لطابور التذكيرات
      'auto_send', false,          -- إرسال تلقائي كامل (يحتاج WhatsApp Cloud API) وإلا يبقى الطابور للإرسال بنقرة
      'min_balance', 1,            -- أقل رصيد (بالدينار) يُذكَّر به
      'min_days', 7,               -- أقل عدد أيام تأخير بعد استحقاق أقدم دين
      'repeat_every_days', 7,      -- أقل فاصل بين تذكيرين لنفس الزبون
      'hour_local', 9,             -- ساعة التوليد اليومية بتوقيت المحل
      'template', E'السلام عليكم {name}،\nنذكّركم بأن رصيدكم المستحق لدى {shop} هو {amount} {currency}.\nنرجو التفضل بالتسديد. شكراً لتعاملكم.'
    ),
    'receipt', jsonb_build_object(
      'footer', 'شكراً لتعاملكم',
      'show_balance', true
    )
  )
$$;

create or replace function app.shop_settings(p_settings jsonb) returns jsonb
language sql immutable set search_path = '' as $$
  select jsonb_build_object(
    'reminders', (app.default_settings() -> 'reminders') || coalesce(p_settings -> 'reminders', '{}'::jsonb),
    'receipt',   (app.default_settings() -> 'receipt')   || coalesce(p_settings -> 'receipt', '{}'::jsonb)
  )
$$;

-- ---------------------------------------------------------------------------
-- تهيئة أول مدير (تُشغَّل مرة واحدة من محرر SQL بعد إنشاء حسابه من لوحة Auth)
-- ---------------------------------------------------------------------------
create or replace function app.bootstrap_first_manager(p_email text, p_shop_name text, p_full_name text default '')
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v_user uuid;
  v_shop uuid;
  v_existing app.profiles;
begin
  select id into v_user from auth.users where lower(email) = lower(btrim(p_email)) order by created_at limit 1;
  if v_user is null then
    raise exception 'auth user not found for email %, create it first in Authentication > Users', p_email;
  end if;
  select * into v_existing from app.profiles where id = v_user;
  if found then
    return jsonb_build_object('status', 'already_exists', 'user_id', v_user, 'shop_id', v_existing.shop_id, 'role', v_existing.role);
  end if;
  insert into app.shops (name) values (coalesce(nullif(btrim(p_shop_name), ''), 'المخزن')) returning id into v_shop;
  insert into app.profiles (id, shop_id, full_name, role, preset, created_by)
  values (v_user, v_shop, coalesce(nullif(btrim(p_full_name), ''), 'المدير'), 'manager', 'all', v_user);
  return jsonb_build_object('status', 'created', 'user_id', v_user, 'shop_id', v_shop, 'role', 'manager');
end $$;
revoke all on function app.bootstrap_first_manager(text, text, text) from public, anon, authenticated;

-- ---------------------------------------------------------------------------
-- رمز الجهاز: A..Z ثم AA, AB, ...
-- ---------------------------------------------------------------------------
create or replace function app.device_code(n int) returns text
language plpgsql immutable set search_path = '' as $$
declare s text := ''; x int := n + 1;
begin
  while x > 0 loop
    s := chr(65 + (x - 1) % 26) || s;
    x := (x - 1) / 26;
  end loop;
  return s;
end $$;

-- ============================================================================
-- واجهة الـ API (public) — تُستدعى من التطبيقين عبر /rest/v1/rpc/<name>
-- ============================================================================

-- اتصال وفحص ساعة الجهاز (مفتوحة بلا تسجيل دخول)
create or replace function public.api_ping() returns jsonb
language sql security definer set search_path = '' as $$
  select jsonb_build_object('ok', true, 'server_time', clock_timestamp(), 'server_ms', app.now_ms())
$$;

-- من أنا: المستخدم والصلاحيات والمحل والإعدادات. أول استدعاء بعد تسجيل الدخول.
create or replace function public.api_me() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  s app.shops;
  c app.app_config;
  v_email text;
begin
  p := app.require_member();
  select * into s from app.shops where id = p.shop_id;
  select * into c from app.app_config limit 1;
  select email into v_email from auth.users where id = p.id;
  return jsonb_build_object(
    'server_time', clock_timestamp(),
    'server_ms', app.now_ms(),
    'user', jsonb_build_object(
      'id', p.id, 'email', v_email, 'full_name', p.full_name, 'phone', p.phone,
      'role', p.role, 'preset', p.preset, 'active', p.active,
      'permissions', to_jsonb(p.permissions),
      'effective_permissions', to_jsonb(app.effective_permissions(p.role, p.permissions))),
    'shop', jsonb_build_object(
      'id', s.id, 'name', s.name, 'phone', s.phone, 'address', s.address,
      'currency_code', s.currency_code, 'currency_symbol', s.currency_symbol, 'timezone', s.timezone,
      'settings', app.shop_settings(s.settings)),
    'config', jsonb_build_object('schema_version', c.schema_version, 'min_client_version', c.min_client_version)
  );
end $$;

-- تسجيل الجهاز (عند كل تشغيل): يعيد رمز الجهاز المستعمل في ترقيم الوصولات
create or replace function public.api_register_device(
  p_device_id uuid, p_name text default '', p_platform text default 'other', p_app_version text default ''
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  d app.devices;
  v_code text;
  v_n int;
  v_platform text := case when p_platform in ('windows', 'android') then p_platform else 'other' end;
begin
  p := app.require_member();
  if p_device_id is null then
    raise exception 'invalid: device_id is required' using errcode = '22023';
  end if;
  select * into d from app.devices where id = p_device_id;
  if found then
    if d.shop_id <> p.shop_id then
      raise exception 'id_conflict' using errcode = '42501';
    end if;
    update app.devices
       set user_id = p.id,
           name = coalesce(nullif(btrim(p_name), ''), name),
           platform = v_platform,
           app_version = coalesce(nullif(btrim(p_app_version), ''), app_version),
           last_seen_at = now()
     where id = p_device_id
     returning * into d;
  else
    perform pg_advisory_xact_lock(hashtext('makhzan:devices:' || p.shop_id::text));
    select count(*) into v_n from app.devices where shop_id = p.shop_id;
    loop
      v_code := app.device_code(v_n);
      exit when not exists (select 1 from app.devices where shop_id = p.shop_id and code = v_code);
      v_n := v_n + 1;
    end loop;
    insert into app.devices (id, shop_id, user_id, name, platform, code, app_version)
    values (p_device_id, p.shop_id, p.id, coalesce(btrim(p_name), ''), v_platform, v_code, coalesce(btrim(p_app_version), ''))
    returning * into d;
  end if;
  return jsonb_build_object('device_id', d.id, 'code', d.code, 'server_time', clock_timestamp());
end $$;

-- أعضاء الفريق (أسماء فقط) لعرض "من أضاف" في السجلات — متاحة لكل عضو
create or replace function public.api_team() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  p := app.require_member();
  return coalesce((
    select jsonb_agg(jsonb_build_object('id', x.id, 'full_name', x.full_name, 'role', x.role, 'active', x.active)
                     order by x.created_at)
      from app.profiles x where x.shop_id = p.shop_id), '[]'::jsonb);
end $$;

-- قائمة المستخدمين بكل التفاصيل — المدير فقط
create or replace function public.api_list_users() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  p := app.require_member();
  if p.role <> 'manager' then
    raise exception 'permission_denied: users.manage' using errcode = '42501';
  end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
             'id', x.id, 'email', u.email, 'full_name', x.full_name, 'phone', x.phone,
             'role', x.role, 'preset', x.preset, 'permissions', to_jsonb(x.permissions),
             'effective_permissions', to_jsonb(app.effective_permissions(x.role, x.permissions)),
             'active', x.active, 'created_at', x.created_at, 'last_sign_in_at', u.last_sign_in_at,
             'devices', (select count(*) from app.devices d where d.user_id = x.id))
           order by x.created_at)
      from app.profiles x
      left join auth.users u on u.id = x.id
     where x.shop_id = p.shop_id), '[]'::jsonb);
end $$;

-- أجهزة المحل (المدير فقط): الاسم والمنصة والنسخة وآخر ظهور
create or replace function public.api_list_devices() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  p := app.require_member();
  if p.role <> 'manager' then
    raise exception 'permission_denied: users.manage' using errcode = '42501';
  end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
             'id', d.id, 'code', d.code, 'name', d.name, 'platform', d.platform, 'app_version', d.app_version,
             'user_id', d.user_id, 'user_name', pr.full_name, 'last_seen_at', d.last_seen_at, 'created_at', d.created_at)
           order by d.code)
      from app.devices d
      left join app.profiles pr on pr.id = d.user_id
     where d.shop_id = p.shop_id), '[]'::jsonb);
end $$;

-- كتالوج الصلاحيات والقوالب الجاهزة (تعتمده شاشة إدارة المستخدمين)
create or replace function public.api_permission_catalog() returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
  perform app.require_member();
  return jsonb_build_object(
    'groups', jsonb_build_array(
      jsonb_build_object('key', 'products', 'label', 'الأصناف', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'products.view', 'label', 'عرض'), jsonb_build_object('key', 'products.create', 'label', 'إضافة'),
        jsonb_build_object('key', 'products.edit', 'label', 'تعديل'), jsonb_build_object('key', 'products.delete', 'label', 'حذف'))),
      jsonb_build_object('key', 'sales', 'label', 'المبيعات', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'sales.view', 'label', 'عرض'), jsonb_build_object('key', 'sales.create', 'label', 'إضافة'),
        jsonb_build_object('key', 'sales.edit', 'label', 'تعديل'), jsonb_build_object('key', 'sales.delete', 'label', 'حذف'))),
      jsonb_build_object('key', 'purchases', 'label', 'المشتريات', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'purchases.view', 'label', 'عرض'), jsonb_build_object('key', 'purchases.create', 'label', 'إضافة'),
        jsonb_build_object('key', 'purchases.edit', 'label', 'تعديل'), jsonb_build_object('key', 'purchases.delete', 'label', 'حذف'))),
      jsonb_build_object('key', 'trucks', 'label', 'الشاحنات', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'trucks.view', 'label', 'عرض'), jsonb_build_object('key', 'trucks.create', 'label', 'إضافة'),
        jsonb_build_object('key', 'trucks.edit', 'label', 'تعديل'), jsonb_build_object('key', 'trucks.delete', 'label', 'حذف'))),
      jsonb_build_object('key', 'customers', 'label', 'الزبائن', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'customers.view', 'label', 'عرض'), jsonb_build_object('key', 'customers.create', 'label', 'إضافة'),
        jsonb_build_object('key', 'customers.edit', 'label', 'تعديل'), jsonb_build_object('key', 'customers.delete', 'label', 'حذف'))),
      jsonb_build_object('key', 'payments', 'label', 'دفعات الزبائن', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'payments.view', 'label', 'عرض'), jsonb_build_object('key', 'payments.create', 'label', 'إضافة'),
        jsonb_build_object('key', 'payments.edit', 'label', 'تعديل'), jsonb_build_object('key', 'payments.delete', 'label', 'حذف'))),
      jsonb_build_object('key', 'other', 'label', 'أخرى', 'permissions', jsonb_build_array(
        jsonb_build_object('key', 'reminders.send', 'label', 'إرسال التذكيرات والوصولات'),
        jsonb_build_object('key', 'reminders.manage', 'label', 'إدارة التذكيرات وإعداداتها'),
        jsonb_build_object('key', 'finance.view', 'label', 'عرض أسعار الشراء والتكاليف والأرباح'),
        jsonb_build_object('key', 'reports.view', 'label', 'التقارير والإحصائيات'),
        jsonb_build_object('key', 'settings.edit', 'label', 'إعدادات المحل'),
        jsonb_build_object('key', 'users.manage', 'label', 'إدارة المستخدمين (للمدير فقط)')))
    ),
    'presets', jsonb_build_array(
      jsonb_build_object('key', 'all', 'label', 'كل الصلاحيات (مثل المدير بلا إدارة المستخدمين)',
        'permissions', to_jsonb(array_remove(app.all_permissions(), 'users.manage'))),
      jsonb_build_object('key', 'accountant', 'label', 'محاسب',
        'permissions', jsonb_build_array('products.view', 'sales.view', 'purchases.view', 'trucks.view',
          'customers.view', 'customers.create', 'customers.edit', 'payments.view', 'payments.create', 'payments.edit',
          'reminders.send', 'reminders.manage', 'finance.view', 'reports.view')),
      jsonb_build_object('key', 'cashier', 'label', 'كاشير (بيع وتسديد)',
        'permissions', jsonb_build_array('products.view', 'sales.view', 'sales.create', 'customers.view',
          'customers.create', 'customers.edit', 'payments.view', 'payments.create', 'reminders.send')),
      jsonb_build_object('key', 'warehouse', 'label', 'أمين مخزن (أصناف وشراء وشاحنات)',
        'permissions', jsonb_build_array('products.view', 'products.create', 'products.edit', 'purchases.view',
          'purchases.create', 'purchases.edit', 'trucks.view', 'trucks.create', 'trucks.edit')),
      jsonb_build_object('key', 'viewer', 'label', 'عرض فقط',
        'permissions', jsonb_build_array('products.view', 'sales.view', 'purchases.view', 'trucks.view',
          'customers.view', 'payments.view', 'reports.view'))
    )
  );
end $$;

-- تعديل بيانات المحل (الاسم/الهاتف/العنوان/المنطقة الزمنية + إعدادات التذكير والوصل). العملة ثابتة ولا تتغير.
create or replace function public.api_update_shop(p_patch jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  s app.shops;
  v_rem jsonb;
  v_rec jsonb;
  v_settings jsonb;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);
  if p_patch is null or jsonb_typeof(p_patch) <> 'object' then
    raise exception 'invalid: patch must be an object' using errcode = '22023';
  end if;
  select * into s from app.shops where id = p.shop_id for update;
  v_settings := coalesce(s.settings, '{}'::jsonb);

  if p_patch ?| array['name', 'phone', 'address', 'timezone', 'receipt'] and not ('settings.edit' = any (perms)) then
    raise exception 'permission_denied: settings.edit' using errcode = '42501';
  end if;
  if p_patch ? 'reminders' and not ('reminders.manage' = any (perms)) then
    raise exception 'permission_denied: reminders.manage' using errcode = '42501';
  end if;

  if p_patch ? 'timezone' and not exists (select 1 from pg_catalog.pg_timezone_names where name = p_patch ->> 'timezone') then
    raise exception 'invalid: timezone' using errcode = '22023';
  end if;

  if p_patch ? 'reminders' then
    v_rem := p_patch -> 'reminders';
    if jsonb_typeof(v_rem) <> 'object' then raise exception 'invalid: reminders' using errcode = '22023'; end if;
    if v_rem ? 'enabled' and jsonb_typeof(v_rem -> 'enabled') <> 'boolean' then raise exception 'invalid: reminders.enabled' using errcode = '22023'; end if;
    if v_rem ? 'auto_send' and jsonb_typeof(v_rem -> 'auto_send') <> 'boolean' then raise exception 'invalid: reminders.auto_send' using errcode = '22023'; end if;
    if v_rem ? 'min_balance' and (jsonb_typeof(v_rem -> 'min_balance') <> 'number' or (v_rem ->> 'min_balance')::numeric < 0) then raise exception 'invalid: reminders.min_balance' using errcode = '22023'; end if;
    if v_rem ? 'min_days' and (jsonb_typeof(v_rem -> 'min_days') <> 'number' or (v_rem ->> 'min_days')::numeric not between 0 and 365) then raise exception 'invalid: reminders.min_days' using errcode = '22023'; end if;
    if v_rem ? 'repeat_every_days' and (jsonb_typeof(v_rem -> 'repeat_every_days') <> 'number' or (v_rem ->> 'repeat_every_days')::numeric not between 1 and 90) then raise exception 'invalid: reminders.repeat_every_days' using errcode = '22023'; end if;
    if v_rem ? 'hour_local' and (jsonb_typeof(v_rem -> 'hour_local') <> 'number' or (v_rem ->> 'hour_local')::numeric not between 0 and 23) then raise exception 'invalid: reminders.hour_local' using errcode = '22023'; end if;
    if v_rem ? 'template' and (jsonb_typeof(v_rem -> 'template') <> 'string' or length(v_rem ->> 'template') not between 1 and 1000) then raise exception 'invalid: reminders.template' using errcode = '22023'; end if;
    v_settings := jsonb_set(v_settings, '{reminders}',
      coalesce(v_settings -> 'reminders', '{}'::jsonb) || (v_rem - 'last_run_on'), true);
  end if;

  if p_patch ? 'receipt' then
    v_rec := p_patch -> 'receipt';
    if jsonb_typeof(v_rec) <> 'object' then raise exception 'invalid: receipt' using errcode = '22023'; end if;
    if v_rec ? 'footer' and (jsonb_typeof(v_rec -> 'footer') <> 'string' or length(v_rec ->> 'footer') > 300) then raise exception 'invalid: receipt.footer' using errcode = '22023'; end if;
    if v_rec ? 'show_balance' and jsonb_typeof(v_rec -> 'show_balance') <> 'boolean' then raise exception 'invalid: receipt.show_balance' using errcode = '22023'; end if;
    v_settings := jsonb_set(v_settings, '{receipt}', coalesce(v_settings -> 'receipt', '{}'::jsonb) || v_rec, true);
  end if;

  update app.shops
     set name     = case when p_patch ? 'name' then coalesce(nullif(btrim(p_patch ->> 'name'), ''), name) else name end,
         phone    = case when p_patch ? 'phone' then coalesce(btrim(p_patch ->> 'phone'), '') else phone end,
         address  = case when p_patch ? 'address' then coalesce(btrim(p_patch ->> 'address'), '') else address end,
         timezone = case when p_patch ? 'timezone' then p_patch ->> 'timezone' else timezone end,
         settings = v_settings
   where id = p.shop_id
   returning * into s;

  return jsonb_build_object(
    'id', s.id, 'name', s.name, 'phone', s.phone, 'address', s.address,
    'currency_code', s.currency_code, 'currency_symbol', s.currency_symbol, 'timezone', s.timezone,
    'settings', app.shop_settings(s.settings));
end $$;

-- سجل التدقيق (المدير فقط): آخر التعديلات والحذف
create or replace function public.api_audit_log(p_limit int default 100, p_before bigint default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  p := app.require_member();
  if p.role <> 'manager' then
    raise exception 'permission_denied: users.manage' using errcode = '42501';
  end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
             'id', a.id, 'at', a.at, 'actor', a.actor, 'actor_name', pr.full_name,
             'table', a.tbl, 'row_id', a.row_id, 'op', a.op, 'changes', a.changes)
           order by a.id desc)
      from (select * from app.audit_log
             where shop_id = p.shop_id and (p_before is null or id < p_before)
             order by id desc limit least(greatest(coalesce(p_limit, 100), 1), 500)) a
      left join app.profiles pr on pr.id = a.actor), '[]'::jsonb);
end $$;

-- ============================================================================
-- دوال لـ service_role فقط (تستدعيها دوال Edge: admin-users و send-reminders)
-- ============================================================================

-- هل المستخدم مدير فعّال؟ يعيد ملفه (للتفويض داخل الدالة)
create or replace function public.svc_get_profile(p_user uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; v_email text;
begin
  select * into p from app.profiles where id = p_user;
  if not found then return null; end if;
  select email into v_email from auth.users where id = p.id;
  return jsonb_build_object(
    'id', p.id, 'shop_id', p.shop_id, 'email', v_email, 'full_name', p.full_name, 'phone', p.phone,
    'role', p.role, 'preset', p.preset, 'active', p.active,
    'permissions', to_jsonb(p.permissions),
    'effective_permissions', to_jsonb(app.effective_permissions(p.role, p.permissions)));
end $$;

-- إنشاء ملف تعريف بعد إنشاء حساب Auth
create or replace function public.svc_create_profile(
  p_user uuid, p_shop uuid, p_full_name text, p_role text, p_permissions text[],
  p_phone text default '', p_preset text default null, p_created_by uuid default null
) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare v_perms text[];
begin
  if p_role not in ('manager', 'supervisor') then
    raise exception 'invalid: role' using errcode = '22023';
  end if;
  if not exists (select 1 from app.shops where id = p_shop) then
    raise exception 'invalid: shop' using errcode = '22023';
  end if;
  v_perms := case when p_role = 'manager' then '{}' else app.validate_permissions(p_permissions) end;
  insert into app.profiles (id, shop_id, full_name, phone, role, permissions, preset, created_by)
  values (p_user, p_shop, coalesce(btrim(p_full_name), ''), coalesce(btrim(p_phone), ''), p_role, v_perms,
          case when p_role = 'manager' then 'all' else coalesce(p_preset, 'custom') end, p_created_by);
  return public.svc_get_profile(p_user);
end $$;

-- تعديل ملف مستخدم. p_actor = المدير المنفِّذ (يُتحقَّق أنه مدير فعّال في نفس المحل)
create or replace function public.svc_update_profile(p_user uuid, p_patch jsonb, p_actor uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  a app.profiles;
  t app.profiles;
  v_role text;
  v_active boolean;
  v_other_managers int;
begin
  select * into a from app.profiles where id = p_actor;
  if not found or a.role <> 'manager' or not a.active then
    raise exception 'permission_denied: users.manage' using errcode = '42501';
  end if;
  select * into t from app.profiles where id = p_user for update;
  if not found or t.shop_id <> a.shop_id then
    raise exception 'not_found' using errcode = 'P0002';
  end if;
  v_role := coalesce(p_patch ->> 'role', t.role);
  v_active := coalesce((p_patch ->> 'active')::boolean, t.active);
  if v_role not in ('manager', 'supervisor') then
    raise exception 'invalid: role' using errcode = '22023';
  end if;
  if t.id = a.id and (v_role <> t.role or v_active is not true) then
    raise exception 'invalid: you cannot demote or disable yourself' using errcode = '22023';
  end if;
  if t.role = 'manager' and t.active and (v_role <> 'manager' or not v_active) then
    select count(*) into v_other_managers
      from app.profiles where shop_id = t.shop_id and role = 'manager' and active and id <> t.id;
    if v_other_managers = 0 then
      raise exception 'invalid: the shop must keep at least one active manager' using errcode = '22023';
    end if;
  end if;
  update app.profiles
     set full_name   = case when p_patch ? 'full_name' then coalesce(btrim(p_patch ->> 'full_name'), '') else full_name end,
         phone       = case when p_patch ? 'phone' then coalesce(btrim(p_patch ->> 'phone'), '') else phone end,
         role        = v_role,
         active      = v_active,
         permissions = case
                         when v_role = 'manager' then '{}'
                         when p_patch ? 'permissions' then app.validate_permissions(
                           array(select jsonb_array_elements_text(p_patch -> 'permissions')))
                         else permissions end,
         preset      = case
                         when v_role = 'manager' then 'all'
                         when p_patch ? 'preset' then p_patch ->> 'preset'
                         when p_patch ? 'permissions' then 'custom'
                         else preset end,
         updated_at  = now()
   where id = p_user;
  return public.svc_get_profile(p_user);
end $$;

-- ---------------------------------------------------------------------------
-- الصلاحيات التنفيذية للدوال (ننزع الافتراضي ثم نمنح بدقة)
-- ---------------------------------------------------------------------------
do $$
declare f text;
begin
  -- دوال العميل المسجَّل
  foreach f in array array[
    'public.api_me()', 'public.api_register_device(uuid,text,text,text)', 'public.api_team()',
    'public.api_list_users()', 'public.api_list_devices()', 'public.api_permission_catalog()',
    'public.api_update_shop(jsonb)', 'public.api_audit_log(int,bigint)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated, service_role', f);
    execute format('grant execute on function %s to authenticated', f);
  end loop;
  -- فحص الاتصال: مفتوح
  revoke all on function public.api_ping() from public;
  grant execute on function public.api_ping() to anon, authenticated;
  -- دوال الخادم فقط
  foreach f in array array[
    'public.svc_get_profile(uuid)',
    'public.svc_create_profile(uuid,uuid,text,text,text[],text,text,uuid)',
    'public.svc_update_profile(uuid,jsonb,uuid)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated', f);
    execute format('grant execute on function %s to service_role', f);
  end loop;
end $$;

notify pgrst, 'reload schema';

-- ###################### 20261203000003_sync.sql ######################
-- ============================================================================
-- المخزن (Makhzan) — الملف 3 من 5: المزامنة بين الأجهزة (pull / push)
--
-- النموذج: التطبيقات تعمل دون إنترنت على نسخة محلية كاملة، وتتزامن مع الخادم:
--   • push: ترسل السجلات التي تغيّرت محلياً (حتى 500 سجل في الاستدعاء الواحد).
--   • pull: تجلب كل ما تغيّر في الخادم منذ آخر مرة (مؤشر زمني server_ts).
-- الدمج: الأحدث يفوز (LWW) حسب updated_at (مللي ثانية من التطبيق) لكل سجل، والتعادل يبقي ما في الخادم.
-- الحذف ناعم (deleted=true) فينتشر بين الأجهزة. لا شيء يُحذف فعلياً.
--
-- بروتوكول pull (للتطبيقات):
--   since = (cursor المحفوظ − 5 دقائق)  أو null في أول مزامنة
--   حلقة: r = api_sync_pull(since); دمج الصفوف؛ إن كان r.has_more فـ since = r.next_since وكرّر
--   عند الانتهاء: cursor = r.server_time من آخر صفحة.
--   (الـ 5 دقائق تغطي عمليات كتابة تأخر تثبيتها؛ الدمج متكرر الأمان idempotent)
-- ============================================================================

-- ---------------------------------------------------------------------------
-- فحص صلاحية الكتابة لسجل واحد
-- ---------------------------------------------------------------------------
create or replace function app.tx_resource(p_row jsonb) returns text
language sql immutable set search_path = '' as $$
  select case
           when p_row ->> 'type' = 'sell' then 'sales'
           when p_row ->> 'type' = 'buy' and p_row ->> 'truck_id' is not null then 'trucks'
           else 'purchases'
         end
$$;

create or replace function app.check_write(p_table text, p_action text, p_old jsonb, p_new jsonb, p_perms text[])
returns void
language plpgsql immutable set search_path = '' as $$
declare
  v_res text;
  v_kind text;
begin
  if p_table = 'outbound_messages' then
    v_kind := coalesce(p_new ->> 'kind', p_old ->> 'kind');
    if 'reminders.send' = any (p_perms) or 'reminders.manage' = any (p_perms) then
      return;
    end if;
    if v_kind in ('receipt', 'statement', 'custom')
       and ('sales.create' = any (p_perms) or 'payments.create' = any (p_perms)) then
      return;
    end if;
    raise exception 'permission_denied: reminders.send' using errcode = '42501';
  end if;

  if p_table = 'transactions' then
    -- يلزم إذن الفئة الجديدة، وإذن الفئة القديمة أيضاً عند التعديل (لا تحويل بند خارج صلاحيتك)
    v_res := app.tx_resource(p_new);
    if not ((v_res || '.' || p_action) = any (p_perms)) then
      raise exception 'permission_denied: %.%', v_res, p_action using errcode = '42501';
    end if;
    if p_old is not null and app.tx_resource(p_old) <> v_res then
      v_res := app.tx_resource(p_old);
      if not ((v_res || '.' || 'edit') = any (p_perms)) then
        raise exception 'permission_denied: %.edit', v_res using errcode = '42501';
      end if;
    end if;
    return;
  end if;

  if not ((p_table || '.' || p_action) = any (p_perms)) then
    raise exception 'permission_denied: %.%', p_table, p_action using errcode = '42501';
  end if;
end $$;

-- ---------------------------------------------------------------------------
-- تطبيق تغيير واحد (upsert بشرط الأحدث يفوز). يعيد 'applied' أو 'skipped' ويرمي استثناء عند الرفض.
-- ---------------------------------------------------------------------------
create or replace function app.apply_change(
  p_table text, p_row jsonb, p_shop uuid, p_uid uuid, p_perms text[], p_device uuid, p_now_ms bigint
) returns text
language plpgsql set search_path = '' as $$
declare
  v_cols      text[];
  v_nullable  text[];
  v_defaults  jsonb;
  v_id        uuid;
  v_old       jsonb;
  v_base      jsonb;
  v_in        jsonb;
  v_row       jsonb;
  v_updated   bigint;
  v_deleted   boolean;
  v_action    text;
  v_fin       boolean := 'finance.view' = any (p_perms);
  v_collist   text;
  v_vallist   text;
  v_setlist   text;
  v_n         int;
begin
  if p_row is null or jsonb_typeof(p_row) <> 'object' then
    raise exception 'invalid: row must be an object' using errcode = '22023';
  end if;

  case p_table
    when 'products' then
      v_cols := array['name', 'unit', 'per_pallet', 'buy_price', 'sell_price', 'min_stock', 'color', 'extra', 'updated_at', 'deleted'];
      v_nullable := '{}';
      v_defaults := '{"unit":"قطعة","per_pallet":0,"buy_price":0,"sell_price":0,"min_stock":0,"color":"#0f766e","extra":{},"deleted":false}';
    when 'customers' then
      v_cols := array['name', 'phone', 'phone2', 'address', 'area', 'category', 'notes', 'opening_balance', 'opening_date',
                      'credit_limit', 'payment_term_days', 'reminders_enabled', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['opening_date'];
      v_defaults := '{"phone":"","phone2":"","address":"","area":"","category":"","notes":"","opening_balance":0,"credit_limit":0,"payment_term_days":0,"reminders_enabled":true,"extra":{},"deleted":false}';
    when 'trucks' then
      v_cols := array['truck_no', 'plate', 'driver_name', 'driver_phone', 'supplier', 'arrived_on', 'arrived_time',
                      'freight_cost', 'other_costs', 'note', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['arrived_time'];
      v_defaults := '{"truck_no":"","plate":"","driver_name":"","driver_phone":"","supplier":"","freight_cost":0,"other_costs":0,"note":"","extra":{},"deleted":false}';
    when 'transactions' then
      v_cols := array['type', 'product_id', 'qty', 'price', 'date', 'party', 'note', 'customer_id', 'paid_amount',
                      'truck_id', 'receipt_no', 'device_id', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['customer_id', 'paid_amount', 'truck_id', 'device_id'];
      v_defaults := '{"party":"","note":"","receipt_no":"","extra":{},"deleted":false}';
    when 'payments' then
      v_cols := array['customer_id', 'amount', 'kind', 'method', 'date', 'note', 'receipt_no', 'device_id', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['device_id'];
      v_defaults := '{"kind":"payment","method":"cash","note":"","receipt_no":"","extra":{},"deleted":false}';
    when 'outbound_messages' then
      v_cols := array['kind', 'mode', 'channel', 'status', 'customer_id', 'phone_wa', 'body', 'ref_type', 'ref_id',
                      'scheduled_for', 'sent_at', 'attempts', 'error', 'provider_message_id', 'balance_snapshot',
                      'extra', 'updated_at', 'deleted'];
      v_nullable := array['customer_id', 'ref_type', 'ref_id', 'sent_at', 'error', 'provider_message_id', 'balance_snapshot'];
      v_defaults := '{"mode":"manual","channel":"whatsapp","status":"queued","phone_wa":"","body":"","attempts":0,"extra":{},"deleted":false}';
    else
      raise exception 'invalid: unknown table %', p_table using errcode = '22023';
  end case;

  v_id := nullif(p_row ->> 'id', '')::uuid;
  if v_id is null then
    raise exception 'invalid: id is required' using errcode = '22023';
  end if;

  -- القيم الواردة: الأعمدة المسموحة فقط؛ null يعني "فرّغ" للأعمدة التي تقبله، ويُهمل لغيرها
  select coalesce(jsonb_object_agg(e.key, e.value), '{}'::jsonb) into v_in
    from jsonb_each(p_row) e
   where e.key = any (v_cols)
     and (e.value <> 'null'::jsonb or e.key = any (v_nullable));

  if not (v_in ? 'updated_at') then
    raise exception 'invalid: updated_at is required' using errcode = '22023';
  end if;
  v_updated := (v_in ->> 'updated_at')::bigint;
  if v_updated <= 0 then
    raise exception 'invalid: updated_at must be positive' using errcode = '22023';
  end if;
  -- ساعة جهاز متقدمة أكثر من 10 دقائق لا تُمنح فوز دائم
  v_in := v_in || jsonb_build_object('updated_at', least(v_updated, p_now_ms + 600000));

  execute format('select to_jsonb(t) from app.%I t where t.id = $1', p_table) into v_old using v_id;
  if v_old is not null and (v_old ->> 'shop_id')::uuid <> p_shop then
    raise exception 'id_conflict' using errcode = '42501';
  end if;

  -- أساس السجل: القيم الحالية عند التعديل، أو القيم الافتراضية عند الإنشاء
  if v_old is null then
    v_base := v_defaults;
  else
    select coalesce(jsonb_object_agg(e.key, e.value), '{}'::jsonb) into v_base
      from jsonb_each(v_old) e where e.key = any (v_cols);
  end if;
  v_row := v_base || v_in || jsonb_build_object('id', v_id);

  if p_table in ('transactions', 'payments') and p_device is not null and (v_row ->> 'device_id') is null then
    v_row := v_row || jsonb_build_object('device_id', p_device);
  end if;

  -- أعمدة افتراضيتها دالة (لا تُطبَّق عبر jsonb_populate_record)
  if p_table = 'outbound_messages' and (v_row ->> 'scheduled_for') is null then
    v_row := v_row || jsonb_build_object('scheduled_for', now());
  end if;

  v_deleted := coalesce((v_row ->> 'deleted')::boolean, false);
  v_action := case
                when v_old is null then 'create'
                when v_deleted and not (v_old ->> 'deleted')::boolean then 'delete'
                when not v_deleted and (v_old ->> 'deleted')::boolean then 'create'
                else 'edit'
              end;

  if p_table = 'transactions' and v_old is not null and (v_old ->> 'type') <> (v_row ->> 'type') then
    raise exception 'invalid: transaction type cannot change' using errcode = '22023';
  end if;

  perform app.check_write(p_table, v_action, v_old, v_row, p_perms);

  -- بناء جملة الإدراج/التحديث
  select string_agg(format('%I', c), ', '), string_agg(format('r.%I', c), ', '), string_agg(
           case
             when p_table = 'products' and c = 'buy_price'
               then 'buy_price = case when $4 then excluded.buy_price else t.buy_price end'
             when p_table = 'trucks' and c in ('freight_cost', 'other_costs')
               then format('%1$I = case when $4 then excluded.%1$I else t.%1$I end', c)
             when p_table = 'transactions' and c = 'price'
               then 'price = case when $4 or t.type <> ''buy'' then excluded.price else t.price end'
             else format('%1$I = excluded.%1$I', c)
           end, ', ')
    into v_collist, v_vallist, v_setlist
    from unnest(v_cols) c;

  execute format(
    'insert into app.%1$I as t (id, shop_id, created_by, updated_by, %2$s)
     select r.id, $2, $3, $3, %3$s from jsonb_populate_record(null::app.%1$I, $1) r
     on conflict (id) do update set %4$s, updated_by = $3
       where t.shop_id = $2 and t.updated_at < excluded.updated_at',
    p_table, v_collist, v_vallist, v_setlist)
  using v_row, p_shop, p_uid, v_fin;

  get diagnostics v_n = row_count;
  return case when v_n > 0 then 'applied' else 'skipped' end;
end $$;

-- ---------------------------------------------------------------------------
-- pull: ما تغيّر منذ مؤشر زمني، بحد أقصى p_limit لكل جدول (الافتراضي 1000، الأقصى 5000)
-- يخفي ما لا يحق للمستخدم رؤيته: جداول كاملة حسب الصلاحية، والتكاليف بلا finance.view.
-- ---------------------------------------------------------------------------
create or replace function public.api_sync_pull(p_since timestamptz default null, p_limit int default 1000)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  v_now timestamptz := clock_timestamp();
  v_since timestamptz := coalesce(p_since, '-infinity'::timestamptz);
  v_limit int := least(greatest(coalesce(p_limit, 1000), 1), 5000);
  v_fin boolean;
  v_t text;
  v_visible boolean;
  v_expr text;
  v_rows jsonb;
  v_edge timestamptz;
  v_more boolean;
  v_has_more boolean := false;
  v_next timestamptz;
  v_out jsonb := '{}'::jsonb;
  v_base constant text := $b$(to_jsonb(t) - 'shop_id' - 'server_ts')$b$;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);
  v_fin := 'finance.view' = any (perms);

  foreach v_t in array array['products', 'customers', 'trucks', 'transactions', 'payments', 'outbound_messages'] loop
    v_visible := case v_t
                   when 'products' then 'products.view' = any (perms)
                   when 'transactions' then 'products.view' = any (perms)
                   when 'customers' then 'customers.view' = any (perms)
                   when 'trucks' then 'trucks.view' = any (perms)
                   when 'payments' then 'payments.view' = any (perms)
                   else 'reminders.send' = any (perms) or 'reminders.manage' = any (perms)
                 end;
    if not v_visible then
      v_out := v_out || jsonb_build_object(v_t, '[]'::jsonb);
      continue;
    end if;

    v_expr := case
                when v_t = 'products' and not v_fin then v_base || $m$ || '{"buy_price": null}'::jsonb$m$
                when v_t = 'trucks' and not v_fin then v_base || $m$ || '{"freight_cost": null, "other_costs": null}'::jsonb$m$
                when v_t = 'transactions' and not v_fin
                  then v_base || $m$ || case when t.type = 'buy' then '{"price": null}'::jsonb else '{}'::jsonb end$m$
                else v_base
              end;

    execute format(
      'with edge as (
         select max(s.server_ts) as m from (
           select x.server_ts from app.%1$I x
            where x.shop_id = $1 and x.server_ts >= $2
            order by x.server_ts, x.id limit $3) s)
       select coalesce(jsonb_agg(%2$s order by t.server_ts, t.id), ''[]''::jsonb),
              (select m from edge),
              exists (select 1 from app.%1$I y where y.shop_id = $1 and y.server_ts > (select m from edge))
         from app.%1$I t
        where t.shop_id = $1 and t.server_ts >= $2 and t.server_ts <= (select m from edge)',
      v_t, v_expr)
      into v_rows, v_edge, v_more
      using p.shop_id, v_since, v_limit;

    v_out := v_out || jsonb_build_object(v_t, v_rows);
    if v_more then
      v_has_more := true;
      v_next := least(coalesce(v_next, v_edge + interval '1 microsecond'), v_edge + interval '1 microsecond');
    end if;
  end loop;

  return jsonb_build_object('server_time', v_now, 'has_more', v_has_more, 'next_since', v_next) || v_out;
end $$;

-- ---------------------------------------------------------------------------
-- push: تغييرات الجهاز. الشكل:
--   { "device_id": "<uuid>", "products": [..], "customers": [..], "trucks": [..],
--     "transactions": [..], "payments": [..], "outbound_messages": [..] }
-- كل سجل = كل أعمدة الجدول (بأسماء snake_case) ما عدا shop_id وما يملأه الخادم.
-- يعيد: applied / skipped (لم يكن أحدث) لكل جدول، وrejected لكل سجل مرفوض مع السبب.
-- كل سجل معزول: رفض سجل لا يُفشل البقية.
-- ---------------------------------------------------------------------------
create or replace function public.api_sync_push(p_changes jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  v_now_ms bigint := app.now_ms();
  v_tables constant text[] := array['products', 'customers', 'trucks', 'transactions', 'payments', 'outbound_messages'];
  v_dev uuid;
  v_t text;
  v_r jsonb;
  v_res text;
  v_a int;
  v_s int;
  v_total int := 0;
  v_applied jsonb := '{}'::jsonb;
  v_skipped jsonb := '{}'::jsonb;
  v_rejected jsonb := '[]'::jsonb;
  v_state text;
  v_msg text;
  v_cons text;
  v_code text;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);
  if p_changes is null or jsonb_typeof(p_changes) <> 'object' then
    raise exception 'invalid: changes must be an object' using errcode = '22023';
  end if;

  select coalesce(sum(jsonb_array_length(e.value)), 0) into v_total
    from jsonb_each(p_changes) e
   where e.key = any (v_tables) and jsonb_typeof(e.value) = 'array';
  if v_total > 500 then
    raise exception 'too_many_rows: at most 500 rows per call (got %)', v_total using errcode = '22023';
  end if;

  begin
    v_dev := nullif(p_changes ->> 'device_id', '')::uuid;
  exception when others then
    v_dev := null;
  end;
  if v_dev is not null and not exists (select 1 from app.devices d where d.id = v_dev and d.shop_id = p.shop_id) then
    v_dev := null;
  end if;

  foreach v_t in array v_tables loop
    v_a := 0;
    v_s := 0;
    if p_changes ? v_t and jsonb_typeof(p_changes -> v_t) = 'array' then
      for v_r in select e.value from jsonb_array_elements(p_changes -> v_t) e loop
        begin
          v_res := app.apply_change(v_t, v_r, p.shop_id, p.id, perms, v_dev, v_now_ms);
          if v_res = 'applied' then v_a := v_a + 1; else v_s := v_s + 1; end if;
        exception when others then
          get stacked diagnostics v_state = returned_sqlstate, v_msg = message_text, v_cons = constraint_name;
          v_code := case v_state
                      when '42501' then 'permission_denied'
                      when '23503' then 'missing_reference'
                      when '23502' then 'invalid'
                      when '23514' then 'invalid'
                      when '22P02' then 'invalid'
                      when '22023' then 'invalid'
                      when '22007' then 'invalid'
                      when '22003' then 'invalid'
                      when '23505' then 'conflict'
                      else 'error'
                    end;
          v_rejected := v_rejected || jsonb_build_array(jsonb_build_object(
            'table', v_t, 'id', v_r ->> 'id', 'code', v_code, 'message', left(v_msg, 300), 'constraint', v_cons));
        end;
      end loop;
    end if;
    v_applied := v_applied || jsonb_build_object(v_t, v_a);
    v_skipped := v_skipped || jsonb_build_object(v_t, v_s);
  end loop;

  if v_dev is not null then
    update app.devices set last_seen_at = now(), user_id = p.id where id = v_dev;
  end if;
  if (select coalesce(sum(value::int), 0) from jsonb_each_text(v_applied)) > 0 then
    perform app.notify_shop(p.shop_id, 'changed', jsonb_build_object('by', v_dev));
  end if;

  return jsonb_build_object('server_time', clock_timestamp(), 'applied', v_applied,
                            'skipped', v_skipped, 'rejected', v_rejected);
end $$;

do $$
declare f text;
begin
  foreach f in array array['public.api_sync_pull(timestamptz,int)', 'public.api_sync_push(jsonb)'] loop
    execute format('revoke all on function %s from public, anon, authenticated, service_role', f);
    execute format('grant execute on function %s to authenticated', f);
  end loop;
end $$;

notify pgrst, 'reload schema';

-- ###################### 20261203000004_debts_reminders.sql ######################
-- ============================================================================
-- المخزن (Makhzan) — الملف 4 من 5: ديون الزبائن والتذكيرات والإحصاءات والجدولة
--
-- لا يُخزَّن أي رصيد: الرصيد يُحسب دائماً من (الدين السابق + المبيعات الآجلة + الزيادات − التسديدات − الخصومات).
-- الحساب مطابق تماماً لما تحسبه التطبيقات محلياً (متجهات ذهبية مشتركة في spec/).
--
-- قاعدة التخصيص FIFO: التسديدات تُسدِّد أقدم دين أولاً (الدين السابق ثم المبيعات الآجلة والزيادات بترتيب التاريخ)؛
-- أقدم دين لم يُسدَّد بالكامل يحدد "أيام التأخير" = اليوم − (تاريخه + مهلة السداد للزبون).
-- ============================================================================

-- ---------------------------------------------------------------------------
-- حساب الزبون
-- ---------------------------------------------------------------------------
create or replace function app.customer_account(p_shop uuid, p_as_of date)
returns table (
  customer_id        uuid,
  balance            numeric,
  total_sales        numeric,
  total_paid         numeric,
  total_discounts    numeric,
  last_sale_date     date,
  last_payment_date  date,
  oldest_unpaid_date date,
  overdue_days       int
)
language sql stable security definer set search_path = '' as $$
  with cust as (
    select c.id, c.opening_balance, c.opening_date, c.payment_term_days
      from app.customers c
     where c.shop_id = p_shop and not c.deleted
  ),
  sales as (
    select t.id, t.customer_id as cid, t.date as d,
           round(t.qty * t.price, 2) as total,
           coalesce(t.paid_amount, round(t.qty * t.price, 2)) as paid
      from app.transactions t
      join cust c on c.id = t.customer_id
     where t.shop_id = p_shop and not t.deleted and t.type = 'sell'
  ),
  pays as (
    select p.id, p.customer_id as cid, p.date as d, p.amount, p.kind
      from app.payments p
      join cust c on c.id = p.customer_id
     where p.shop_id = p_shop and not p.deleted
  ),
  layers as (
    select c.id as cid, c.opening_date as d, 0 as rk,
           '00000000-0000-0000-0000-000000000000'::uuid as lid, c.opening_balance as amt
      from cust c where c.opening_balance > 0
    union all
    select s.cid, s.d, 1, s.id, s.total - s.paid from sales s where s.total - s.paid > 0
    union all
    select y.cid, y.d, 2, y.id, y.amount from pays y where y.kind = 'charge'
  ),
  ordered as (
    select l.*, sum(l.amt) over (partition by l.cid order by l.d, l.rk, l.lid) as cum from layers l
  ),
  layer_total as (select l.cid, sum(l.amt) as amt from layers l group by l.cid),
  credits as (
    select y.cid, sum(y.amount) as amt from pays y where y.kind in ('payment', 'discount') group by y.cid
  ),
  oldest as (
    select o.cid, min(o.d) as d
      from ordered o left join credits cr on cr.cid = o.cid
     where o.cum > coalesce(cr.amt, 0)
     group by o.cid
  ),
  s_agg as (
    select s.cid, sum(s.total) as total, sum(s.paid) as paid, max(s.d) as last_d from sales s group by s.cid
  ),
  p_agg as (
    select y.cid,
           sum(y.amount) filter (where y.kind = 'payment')  as paid,
           sum(y.amount) filter (where y.kind = 'discount') as disc,
           max(y.d) filter (where y.kind = 'payment')       as last_d
      from pays y group by y.cid
  )
  select c.id,
         coalesce(lt.amt, 0) - coalesce(cr.amt, 0),
         coalesce(sa.total, 0),
         coalesce(sa.paid, 0) + coalesce(pa.paid, 0),
         coalesce(pa.disc, 0),
         sa.last_d,
         pa.last_d,
         case when coalesce(lt.amt, 0) - coalesce(cr.amt, 0) > 0 then ol.d end,
         case when coalesce(lt.amt, 0) - coalesce(cr.amt, 0) > 0 and ol.d is not null
              then greatest(0, p_as_of - (ol.d + c.payment_term_days))
              else 0 end
    from cust c
    left join layer_total lt on lt.cid = c.id
    left join credits cr on cr.cid = c.id
    left join oldest ol on ol.cid = c.id
    left join s_agg sa on sa.cid = c.id
    left join p_agg pa on pa.cid = c.id
$$;

-- أرصدة كل الزبائن (للتحقق من تطابق الحساب المحلي، ولشاشات الإحصاءات الخفيفة)
create or replace function public.api_customer_balances(p_as_of date default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  v_as_of date;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);
  if not ('customers.view' = any (perms)) then
    raise exception 'permission_denied: customers.view' using errcode = '42501';
  end if;
  select coalesce(p_as_of, (now() at time zone s.timezone)::date) into v_as_of
    from app.shops s where s.id = p.shop_id;
  return jsonb_build_object(
    'as_of', v_as_of,
    'customers', coalesce((
      select jsonb_agg(to_jsonb(a) order by a.balance desc, a.customer_id)
        from app.customer_account(p.shop_id, v_as_of) a), '[]'::jsonb));
end $$;

-- ---------------------------------------------------------------------------
-- إحصاءات وبصمات للتحقق من تطابق النسخ بين الأجهزة
--   checksum = md5( "id:updated_at:t|f" لكل سجل مرتَّبة بالمعرّف ومفصولة بفاصلة )
--   يحسبها التطبيق على نسخته المحلية؛ الاختلاف = مزامنة كاملة من جديد.
-- ---------------------------------------------------------------------------
create or replace function public.api_stats() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  v_t text;
  v_visible boolean;
  v_row jsonb;
  v_tables jsonb := '{}'::jsonb;
  v_as_of date;
  v_neg int := null;
  v_debt jsonb := null;
  v_queued int := null;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);

  foreach v_t in array array['products', 'customers', 'trucks', 'transactions', 'payments', 'outbound_messages'] loop
    v_visible := case v_t
                   when 'products' then 'products.view' = any (perms)
                   when 'transactions' then 'products.view' = any (perms)
                   when 'customers' then 'customers.view' = any (perms)
                   when 'trucks' then 'trucks.view' = any (perms)
                   when 'payments' then 'payments.view' = any (perms)
                   else 'reminders.send' = any (perms) or 'reminders.manage' = any (perms)
                 end;
    continue when not v_visible;
    execute format(
      'select jsonb_build_object(
                 ''total'', count(*),
                 ''active'', count(*) filter (where not deleted),
                 ''last_server_ts'', max(server_ts),
                 ''checksum'', md5(coalesce(string_agg(id::text || '':'' || updated_at::text || '':'' ||
                                   case when deleted then ''t'' else ''f'' end, '','' order by id), '''')))
         from app.%I where shop_id = $1', v_t)
      into v_row using p.shop_id;
    v_tables := v_tables || jsonb_build_object(v_t, v_row);
  end loop;

  select (now() at time zone s.timezone)::date into v_as_of from app.shops s where s.id = p.shop_id;

  if 'products.view' = any (perms) then
    select count(*) into v_neg
      from app.products pr
      left join (select t.product_id, sum(case when t.type = 'buy' then t.qty else -t.qty end) as q
                   from app.transactions t
                  where t.shop_id = p.shop_id and not t.deleted
                  group by t.product_id) st on st.product_id = pr.id
     where pr.shop_id = p.shop_id and not pr.deleted and coalesce(st.q, 0) < 0;
  end if;

  if 'customers.view' = any (perms) then
    select jsonb_build_object(
             'receivable', coalesce(sum(a.balance) filter (where a.balance > 0), 0),
             'customers_with_debt', count(*) filter (where a.balance > 0),
             'customers_overdue', count(*) filter (where a.balance > 0 and a.overdue_days > 0))
      into v_debt
      from app.customer_account(p.shop_id, v_as_of) a;
  end if;

  if 'reminders.send' = any (perms) or 'reminders.manage' = any (perms) then
    select count(*) into v_queued from app.outbound_messages m
     where m.shop_id = p.shop_id and m.kind = 'reminder' and m.status = 'queued' and not m.deleted;
  end if;

  return jsonb_build_object(
    'server_time', clock_timestamp(),
    'tables', v_tables,
    'negative_stock_products', v_neg,
    'debts', v_debt,
    'queued_reminders', v_queued);
end $$;

-- ---------------------------------------------------------------------------
-- توليد التذكيرات
-- ---------------------------------------------------------------------------
create or replace function app.generate_reminders(p_shop uuid, p_ignore_repeat boolean default false)
returns int
language plpgsql security definer set search_path = '' as $$
declare
  s app.shops;
  cfg jsonb;
  v_as_of date;
  v_min_balance numeric;
  v_min_days int;
  v_repeat int;
  v_mode text;
  v_tpl text;
  a record;
  v_phone text;
  v_amount text;
  v_body text;
  v_last date;
  v_n int := 0;
  v_k int;
begin
  select * into s from app.shops where id = p_shop;
  if not found then
    return 0;
  end if;
  cfg := app.shop_settings(s.settings) -> 'reminders';
  v_as_of := (now() at time zone s.timezone)::date;
  v_min_balance := (cfg ->> 'min_balance')::numeric;
  v_min_days := (cfg ->> 'min_days')::int;
  v_repeat := (cfg ->> 'repeat_every_days')::int;
  v_mode := case when coalesce((cfg ->> 'auto_send')::boolean, false) then 'auto' else 'manual' end;
  v_tpl := cfg ->> 'template';

  -- إلغاء تذكيرات معلّقة لم تعد لازمة (سُدِّد الدين أو عُطِّل التذكير أو حُذف الزبون)
  update app.outbound_messages m
     set status = 'cancelled', error = 'balance_cleared',
         updated_at = greatest(m.updated_at + 1, app.now_ms())
   where m.shop_id = p_shop and m.kind = 'reminder' and m.status = 'queued' and not m.deleted
     and not exists (
       select 1
         from app.customer_account(p_shop, v_as_of) x
         join app.customers c on c.id = x.customer_id
        where x.customer_id = m.customer_id and x.balance > 0 and x.balance >= v_min_balance
          and c.reminders_enabled);

  for a in
    select x.customer_id, x.balance, x.overdue_days, c.name, c.phone, c.phone2
      from app.customer_account(p_shop, v_as_of) x
      join app.customers c on c.id = x.customer_id
     where c.reminders_enabled and x.balance > 0 and x.balance >= v_min_balance and x.overdue_days >= v_min_days
     order by x.balance desc, x.customer_id
  loop
    v_phone := coalesce(nullif(app.normalize_phone(a.phone), ''), nullif(app.normalize_phone(a.phone2), ''), '');
    continue when v_phone = '';

    continue when exists (
      select 1 from app.outbound_messages m
       where m.customer_id = a.customer_id and m.kind = 'reminder'
         and m.status in ('queued', 'sending') and not m.deleted);

    if not p_ignore_repeat then
      select max((coalesce(m.sent_at, m.scheduled_for) at time zone s.timezone)::date) into v_last
        from app.outbound_messages m
       where m.shop_id = p_shop and m.customer_id = a.customer_id and m.kind = 'reminder'
         and m.status = 'sent' and not m.deleted;
      continue when v_last is not null and (v_as_of - v_last) < v_repeat;
    end if;

    v_amount := case when a.balance = trunc(a.balance)
                     then to_char(a.balance, 'FM999,999,999,999,990')
                     else to_char(a.balance, 'FM999,999,999,999,990.00') end;
    v_body := replace(replace(replace(replace(replace(v_tpl,
                '{name}', a.name), '{amount}', v_amount), '{currency}', s.currency_symbol),
                '{shop}', s.name), '{days}', a.overdue_days::text);

    insert into app.outbound_messages
      (id, shop_id, kind, mode, status, customer_id, phone_wa, body, scheduled_for, balance_snapshot, extra, updated_at)
    values
      (gen_random_uuid(), p_shop, 'reminder', v_mode, 'queued', a.customer_id, v_phone, v_body, now(), a.balance,
       jsonb_build_object('vars', jsonb_build_object(
         'name', a.name, 'amount', v_amount, 'currency', s.currency_symbol, 'shop', s.name, 'days', a.overdue_days)),
       app.now_ms())
    on conflict do nothing;
    get diagnostics v_k = row_count;
    v_n := v_n + v_k;
  end loop;

  return v_n;
end $$;

-- توليد يدوي من التطبيق (زر "حدّث التذكيرات")
create or replace function public.api_generate_reminders_now(p_ignore_repeat boolean default false) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  v_n int;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);
  if not ('reminders.manage' = any (perms) or 'reminders.send' = any (perms)) then
    raise exception 'permission_denied: reminders.send' using errcode = '42501';
  end if;
  v_n := app.generate_reminders(p.shop_id, coalesce(p_ignore_repeat, false));
  return jsonb_build_object('created', v_n, 'server_time', clock_timestamp());
end $$;

-- ---------------------------------------------------------------------------
-- المهام الدورية (يستدعيها pg_cron كل ساعة)
-- ---------------------------------------------------------------------------
create or replace function app.run_reminder_tick() returns void
language plpgsql security definer set search_path = '' as $$
declare
  s app.shops;
  cfg jsonb;
  v_local timestamp;
  v_today date;
  v_any_auto boolean := false;
  c app.app_config;
begin
  for s in select * from app.shops loop
    cfg := app.shop_settings(s.settings) -> 'reminders';
    continue when not coalesce((cfg ->> 'enabled')::boolean, false);
    if coalesce((cfg ->> 'auto_send')::boolean, false) then
      v_any_auto := true;
    end if;
    v_local := now() at time zone s.timezone;
    v_today := v_local::date;
    continue when extract(hour from v_local)::int < (cfg ->> 'hour_local')::int;
    continue when (s.settings -> 'reminders' ->> 'last_run_on') = v_today::text;
    perform app.generate_reminders(s.id);
    update app.shops
       set settings = coalesce(settings, '{}'::jsonb) || jsonb_build_object(
             'reminders', coalesce(settings -> 'reminders', '{}'::jsonb) || jsonb_build_object('last_run_on', v_today::text))
     where id = s.id;
  end loop;

  -- الإرسال التلقائي الكامل: استدعاء دالة Edge (تعمل فقط إن ضُبطت مفاتيح واتساب Cloud API)
  if v_any_auto then
    select * into c from app.app_config limit 1;
    if c.functions_base_url is not null and c.cron_secret is not null
       and to_regprocedure('net.http_post(text,jsonb,jsonb,jsonb,integer)') is not null then
      begin
        execute 'select net.http_post(url := $1, body := ''{}''::jsonb, headers := $2, timeout_milliseconds := 20000)'
          using rtrim(c.functions_base_url, '/') || '/send-reminders',
                jsonb_build_object('Content-Type', 'application/json', 'x-cron-secret', c.cron_secret);
      exception when others then
        raise notice 'send-reminders call failed: %', sqlerrm;
      end;
    end if;
  end if;
end $$;

create or replace function app.run_daily_maintenance() returns void
language plpgsql security definer set search_path = '' as $$
begin
  -- سجل التدقيق يُحتفظ به 400 يوماً
  delete from app.audit_log where at < now() - interval '400 days';
end $$;

-- ---------------------------------------------------------------------------
-- دوال الإرسال التلقائي لدالة Edge (service_role فقط)
-- ---------------------------------------------------------------------------
create or replace function public.svc_claim_messages(p_limit int default 50) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  v jsonb;
begin
  -- إنقاذ رسائل علقت في "sending" أكثر من 15 دقيقة (انقطع التنفيذ)
  update app.outbound_messages
     set status = 'queued', updated_at = greatest(updated_at + 1, app.now_ms())
   where status = 'sending' and server_ts < now() - interval '15 minutes';

  with c as (
    select m.id
      from app.outbound_messages m
     where m.mode = 'auto' and m.status = 'queued' and not m.deleted and m.kind = 'reminder'
       and m.scheduled_for <= now() and m.phone_wa <> ''
     order by m.scheduled_for, m.id
     limit least(greatest(coalesce(p_limit, 50), 1), 200)
       for update skip locked
  ), u as (
    update app.outbound_messages m
       set status = 'sending', attempts = m.attempts + 1,
           updated_at = greatest(m.updated_at + 1, app.now_ms())
      from c where m.id = c.id
    returning m.*
  )
  select coalesce(jsonb_agg(jsonb_build_object(
           'id', u.id, 'shop_id', u.shop_id, 'phone_wa', u.phone_wa, 'body', u.body, 'kind', u.kind,
           'extra', u.extra, 'attempts', u.attempts, 'shop_name', s.name, 'currency', s.currency_symbol)
         order by u.scheduled_for, u.id), '[]'::jsonb)
    into v
    from u join app.shops s on s.id = u.shop_id;
  return v;
end $$;

create or replace function public.svc_finish_message(
  p_id uuid, p_ok boolean, p_provider_id text default null, p_error text default null
) returns text
language plpgsql security definer set search_path = '' as $$
declare v_status text;
begin
  update app.outbound_messages m
     set status = case when p_ok then 'sent' when m.attempts >= 3 then 'failed' else 'queued' end,
         sent_at = case when p_ok then now() else m.sent_at end,
         provider_message_id = coalesce(p_provider_id, m.provider_message_id),
         error = case when p_ok then null else left(coalesce(p_error, 'error'), 500) end,
         scheduled_for = case when not p_ok and m.attempts < 3
                              then now() + interval '30 minutes' * m.attempts else m.scheduled_for end,
         updated_at = greatest(m.updated_at + 1, app.now_ms())
   where m.id = p_id and m.status = 'sending'
   returning m.status into v_status;
  return v_status;
end $$;

-- ---------------------------------------------------------------------------
-- الصلاحيات التنفيذية
-- ---------------------------------------------------------------------------
do $$
declare f text;
begin
  foreach f in array array[
    'public.api_customer_balances(date)', 'public.api_stats()', 'public.api_generate_reminders_now(boolean)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated, service_role', f);
    execute format('grant execute on function %s to authenticated', f);
  end loop;
  foreach f in array array[
    'public.svc_claim_messages(int)', 'public.svc_finish_message(uuid,boolean,text,text)'
  ] loop
    execute format('revoke all on function %s from public, anon, authenticated', f);
    execute format('grant execute on function %s to service_role', f);
  end loop;
end $$;

-- ---------------------------------------------------------------------------
-- الجدولة (pg_cron) — تُهمَل بأمان إن لم تكن الإضافة متاحة؛ عندها يولَّد الطابور من التطبيق
-- ---------------------------------------------------------------------------
do $$
begin
  begin
    create extension if not exists pg_cron;
  exception when others then
    raise notice 'pg_cron unavailable: %', sqlerrm;
  end;
  if to_regprocedure('cron.schedule(text,text,text)') is not null then
    perform cron.schedule('makhzan-reminders', '5 * * * *', 'select app.run_reminder_tick()');
    perform cron.schedule('makhzan-maintenance', '30 0 * * *', 'select app.run_daily_maintenance()');
  else
    raise notice 'pg_cron is not enabled: scheduled reminders are off (use api_generate_reminders_now from the app)';
  end if;
exception when others then
  raise notice 'cron scheduling skipped: %', sqlerrm;
end $$;

notify pgrst, 'reload schema';

-- ###################### 20261203000005_realtime_optional.sql ######################
-- ============================================================================
-- المخزن (Makhzan) — الملف 5 من 5 (اختياري): إشعار فوري للأجهزة عبر Supabase Realtime
--
-- بعد كل push ناجح يبثّ الخادم حدث "changed" على قناة خاصة اسمها shop:<shop_id>
-- (انظر app.notify_shop في الملف 1). الأجهزة المشتركة في القناة تسحب فوراً بدل انتظار الدورة الدورية.
-- هذا الملف يضيف فقط سياسة السماح بالاستماع. إن فشل أو تم تخطيه فلا يتأثر شيء:
-- التطبيقات تسحب دورياً كل 15–30 ثانية على أي حال.
-- ============================================================================

-- هل يحق للمستخدم الاستماع لهذه القناة؟ (قناة محله فقط)
create or replace function public.rt_can_listen(p_topic text) returns boolean
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  select * into p from app.profiles where id = auth.uid() and active;
  return found and p_topic = 'shop:' || p.shop_id::text;
end $$;
revoke all on function public.rt_can_listen(text) from public, anon, authenticated, service_role;
grant execute on function public.rt_can_listen(text) to authenticated;

do $$
begin
  if to_regclass('realtime.messages') is null then
    raise notice 'realtime.messages not found: realtime broadcast skipped (polling is used)';
  elsif not exists (select 1 from pg_policies
                     where schemaname = 'realtime' and tablename = 'messages'
                       and policyname = 'makhzan_listen_shop_channel') then
    execute $p$
      create policy makhzan_listen_shop_channel on realtime.messages
        for select to authenticated
        using (public.rt_can_listen(realtime.topic()))
    $p$;
  end if;
exception when others then
  raise notice 'realtime policy skipped: %', sqlerrm;
end $$;

notify pgrst, 'reload schema';

-- ###################### 20261215000001_owner.sql ######################
-- المخزن — «المالك» (باكر): وحده يدير المستخدمين والصلاحيات.
-- المالك = من أُنشئ ملفه ذاتياً بـ app.bootstrap_first_manager (created_by = id). المدراء الذين ينشئهم المالك (created_by = المالك)
-- يملكون كل صلاحيات العمل لكن لا يرون المستخدمين ولا الأجهزة ولا يستطيعون استدعاء admin-users.
-- قابل لإعادة التشغيل (create or replace فقط): لا تغيير في الجداول.

create or replace function app.is_owner(p app.profiles) returns boolean
language sql immutable set search_path = '' as $$
  select p.role = 'manager' and p.created_by is not null and p.created_by = p.id
$$;

-- من أنا: + is_owner (يبني التطبيقان زر «المستخدمون والصلاحيات» عليه)
create or replace function public.api_me() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  s app.shops;
  c app.app_config;
  v_email text;
begin
  p := app.require_member();
  select * into s from app.shops where id = p.shop_id;
  select * into c from app.app_config limit 1;
  select email into v_email from auth.users where id = p.id;
  return jsonb_build_object(
    'server_time', clock_timestamp(),
    'server_ms', app.now_ms(),
    'user', jsonb_build_object(
      'id', p.id, 'email', v_email, 'full_name', p.full_name, 'phone', p.phone,
      'role', p.role, 'preset', p.preset, 'active', p.active,
      'is_owner', app.is_owner(p),
      'permissions', to_jsonb(p.permissions),
      'effective_permissions', to_jsonb(app.effective_permissions(p.role, p.permissions))),
    'shop', jsonb_build_object(
      'id', s.id, 'name', s.name, 'phone', s.phone, 'address', s.address,
      'currency_code', s.currency_code, 'currency_symbol', s.currency_symbol, 'timezone', s.timezone,
      'settings', app.shop_settings(s.settings)),
    'config', jsonb_build_object('schema_version', c.schema_version, 'min_client_version', c.min_client_version)
  );
end $$;

-- ملف المستخدم لدوال Edge: + is_owner
create or replace function public.svc_get_profile(p_user uuid) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; v_email text;
begin
  select * into p from app.profiles where id = p_user;
  if not found then return null; end if;
  select email into v_email from auth.users where id = p.id;
  return jsonb_build_object(
    'id', p.id, 'shop_id', p.shop_id, 'email', v_email, 'full_name', p.full_name, 'phone', p.phone,
    'role', p.role, 'preset', p.preset, 'active', p.active,
    'is_owner', app.is_owner(p),
    'permissions', to_jsonb(p.permissions),
    'effective_permissions', to_jsonb(app.effective_permissions(p.role, p.permissions)));
end $$;

-- قائمة المستخدمين والأجهزة: المالك فقط
create or replace function public.api_list_users() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  p := app.require_member();
  if not app.is_owner(p) then
    raise exception 'permission_denied: users.manage' using errcode = '42501';
  end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
             'id', x.id, 'email', u.email, 'full_name', x.full_name, 'phone', x.phone,
             'role', x.role, 'preset', x.preset, 'permissions', to_jsonb(x.permissions),
             'effective_permissions', to_jsonb(app.effective_permissions(x.role, x.permissions)),
             'active', x.active, 'created_at', x.created_at, 'last_sign_in_at', u.last_sign_in_at,
             'devices', (select count(*) from app.devices d where d.user_id = x.id))
           order by x.created_at)
      from app.profiles x
      left join auth.users u on u.id = x.id
     where x.shop_id = p.shop_id), '[]'::jsonb);
end $$;

create or replace function public.api_list_devices() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  p := app.require_member();
  if not app.is_owner(p) then
    raise exception 'permission_denied: users.manage' using errcode = '42501';
  end if;
  return coalesce((
    select jsonb_agg(jsonb_build_object(
             'id', d.id, 'code', d.code, 'name', d.name, 'platform', d.platform, 'app_version', d.app_version,
             'user_id', d.user_id, 'user_name', pr.full_name, 'last_seen_at', d.last_seen_at, 'created_at', d.created_at)
           order by d.code)
      from app.devices d
      left join app.profiles pr on pr.id = d.user_id
     where d.shop_id = p.shop_id), '[]'::jsonb);
end $$;

-- ###################### 20261220000001_follow_up_chat.sql ######################
-- Confirmed reminders, activity history, and private same-shop chat.
begin;
alter table app.outbound_messages drop constraint if exists outbound_messages_channel_check;
alter table app.outbound_messages add constraint outbound_messages_channel_check check (channel in ('whatsapp','sms'));
alter table app.audit_log drop constraint if exists audit_log_op_check;
alter table app.audit_log add constraint audit_log_op_check check (op in ('insert','update','delete','restore'));
alter table app.audit_log add column if not exists action_at timestamptz;
alter table app.audit_log add column if not exists label text;
alter table app.audit_log add column if not exists actor_name text;
create index if not exists audit_log_shop_id_idx on app.audit_log(shop_id,id desc);
create or replace function app.tg_audit() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  v_new jsonb := to_jsonb(new);
  v_old jsonb := case when tg_op = 'INSERT' then '{}'::jsonb else to_jsonb(old) end;
  v_diff jsonb := app.jsonb_diff(v_old, v_new);
  v_op text;
  v_label text;
begin
  if v_diff = '{}'::jsonb then return new; end if;
  v_op := case when tg_op = 'INSERT' then 'insert'
            when new.deleted and not old.deleted then 'delete'
            when not new.deleted and old.deleted then 'restore' else 'update' end;
  v_label := case tg_table_name
    when 'products' then v_new->>'name'
    when 'customers' then v_new->>'name'
    when 'trucks' then v_new->>'truck_no'
    when 'transactions' then case when v_new->>'type' = 'sell' then 'بيع' else 'شراء' end
    when 'payments' then case v_new->>'kind' when 'payment' then 'تسديد' when 'charge' then 'زيادة' else 'خصم' end
    when 'outbound_messages' then case v_new->>'kind' when 'reminder' then 'تذكير' when 'statement' then 'كشف حساب' else 'وصل' end
       || case when v_new->>'status' = 'sent' then ' — ' || upper(coalesce(v_new->>'channel','whatsapp')) else '' end
  end;
  insert into app.audit_log(shop_id,actor,tbl,row_id,op,changes,action_at,label,actor_name)
  values(new.shop_id,auth.uid(),tg_table_name,new.id,v_op,v_diff,
      to_timestamp((v_new->>'updated_at')::double precision / 1000),v_label,(select full_name from app.profiles where id=auth.uid()));
  return new;
end $$;
do $$
declare t text;
begin
  foreach t in array array['products','customers','trucks','transactions','payments','outbound_messages'] loop
    execute format('create or replace trigger audit_%1$s after insert or update on app.%1$I for each row execute function app.tg_audit()', t);
  end loop;
end $$;
-- Feed returns safe summaries to permitted shop members. The full existing audit RPC remains manager-only.
create or replace function public.api_activity_feed(p_before bigint default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; perms text[];
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) order by a.id desc)
    from (select * from app.audit_log where shop_id=p.shop_id and (p_before is null or id<p_before)
      and case tbl when 'products' then 'products.view'=any(perms)
      when 'customers' then 'customers.view'=any(perms)
      when 'trucks' then 'trucks.view'=any(perms)
      when 'transactions' then (case when label is null then p.role='manager' when label='بيع' then 'sales.view'=any(perms) else ('purchases.view'=any(perms) or 'trucks.view'=any(perms)) end)
      when 'payments' then 'payments.view'=any(perms)
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor),'[]'::jsonb);
end $$;

create table if not exists app.team_messages (
  id uuid primary key,
  shop_id uuid not null references app.shops(id),
  sender uuid not null references app.profiles(id),
  recipient uuid references app.profiles(id),
  body text not null check (char_length(btrim(body)) between 1 and 2000),
  at timestamptz not null default clock_timestamp()
);
create index if not exists team_messages_shop_at_idx on app.team_messages(shop_id,at desc,id);
alter table app.team_messages enable row level security;
revoke all on app.team_messages from public, anon, authenticated;
create or replace function public.api_chat_members() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
 p:=app.require_member();
 return coalesce((select jsonb_agg(jsonb_build_object('id',id,'name',full_name,'role',role) order by full_name) from app.profiles where shop_id=p.shop_id and active and id<>p.id),'[]'::jsonb);
end $$;
create or replace function public.api_chat_read(p_peer uuid default null, p_before timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
 p:=app.require_member();
 if p_peer is not null and not exists(select 1 from app.profiles where id=p_peer and shop_id=p.shop_id) then raise exception 'permission_denied' using errcode='42501'; end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'body',m.body,
    'at',to_char(m.at at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),'cursor',m.at) order by m.at,m.id) from
    (select * from app.team_messages where shop_id=p.shop_id and (p_before is null or at<p_before)
      and ((p_peer is null and recipient is null) or (p_peer is not null and ((sender=p.id and recipient=p_peer) or (sender=p_peer and recipient=p.id))))
      order by at desc,id desc limit 100) m join app.profiles pr on pr.id=m.sender),'[]'::jsonb);
end $$;
create or replace function public.api_chat_send(p_id uuid,p_peer uuid,p_body text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
 p:=app.require_member();
 if char_length(btrim(coalesce(p_body,''))) not between 1 and 2000 then raise exception 'invalid: body' using errcode='22023'; end if;
 if p_peer is not null and (p_peer=p.id or not exists(select 1 from app.profiles where shop_id=p.shop_id and id=p_peer and active)) then raise exception 'permission_denied' using errcode='42501'; end if;
 insert into app.team_messages(id,shop_id,sender,recipient,body) values(p_id,p.shop_id,p.id,p_peer,btrim(p_body)) on conflict(id) do nothing;
 if not exists(select 1 from app.team_messages where id=p_id and shop_id=p.shop_id and sender=p.id and recipient is not distinct from p_peer and body=btrim(p_body)) then raise exception 'permission_denied' using errcode='42501'; end if;
 return jsonb_build_object('id',p_id);
end $$;
-- Notifications contain metadata only; private message bodies never leave their conversation.
create or replace function public.api_chat_inbox(p_after timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; result jsonb; edge timestamptz;
begin
 p:=app.require_member();
 if p_after is null then
   return jsonb_build_object('cursor',clock_timestamp(),'items','[]'::jsonb);
 end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'group',m.recipient is null) order by m.at,m.id),'[]'::jsonb),max(m.at)
 into result,edge from
 (select * from app.team_messages where shop_id=p.shop_id and sender<>p.id and (recipient is null or recipient=p.id) and at>p_after order by at,id limit 100) m
 join app.profiles pr on pr.id=m.sender;
 return jsonb_build_object('cursor',coalesce(edge,p_after),'items',result);
end $$;
revoke all on function public.api_chat_inbox(timestamptz) from public,anon;
grant execute on function public.api_chat_inbox(timestamptz) to authenticated;
revoke all on function public.api_activity_feed(bigint),public.api_chat_members(),public.api_chat_read(uuid,timestamptz),public.api_chat_send(uuid,uuid,text) from public,anon;
grant execute on function public.api_activity_feed(bigint),public.api_chat_members(),public.api_chat_read(uuid,timestamptz),public.api_chat_send(uuid,uuid,text) to authenticated;
notify pgrst, 'reload schema';
commit;

-- ###################### 20261220000002_trailer_sales.sql ######################
-- Allow a sale to identify the truck that supplied its stock.
-- Additive semantics only: no existing records are deleted or updated.
alter table app.transactions drop constraint if exists tx_truck_only_buy;

create or replace function app.guard_trailer_sale() returns trigger
language plpgsql set search_path = '' as $$
declare
  k record;
  v_bought numeric;
  v_sold numeric;
  old_truck uuid;
  old_product uuid;
begin
  if tg_op = 'UPDATE' then
    old_truck := old.truck_id;
    old_product := old.product_id;
  end if;
  -- Serialize the two affected product stock pools in a stable order.
  for k in select distinct x.product_id
    from (values (new.product_id), (old_product)) x(product_id)
    where x.product_id is not null order by x.product_id
  loop
    perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(new.shop_id::text || ':' || k.product_id::text, 0));
  end loop;

  for k in select distinct x.truck_id, x.product_id
    from (values (new.truck_id,new.product_id),(old_truck,old_product)) x(truck_id,product_id)
    where x.truck_id is not null
  loop
    select coalesce(sum(qty) filter(where type='buy'),0), coalesce(sum(qty) filter(where type='sell'),0)
    into v_bought,v_sold
    from app.transactions
    where shop_id=new.shop_id and product_id=k.product_id and truck_id=k.truck_id
      and not deleted and id<>new.id;
    if not new.deleted and new.truck_id=k.truck_id and new.product_id=k.product_id then
      if new.type='buy' then v_bought := v_bought+new.qty;
      else v_sold := v_sold+new.qty; end if;
    end if;
    if v_sold>v_bought then
      raise exception 'invalid: trailer_stock_insufficient' using errcode='23514';
    end if;
  end loop;
  return new;
end $$;

drop trigger if exists guard_trailer_sale on app.transactions;
create trigger guard_trailer_sale before insert or update of truck_id, product_id, qty, deleted
on app.transactions for each row execute function app.guard_trailer_sale();

-- ###################### 20261220000003_bookings.sql ######################
-- Booking data and typed team messages. All existing customer, inventory and transaction rows are untouched.
begin;
create table if not exists app.bookings (
 id uuid primary key,
 shop_id uuid not null references app.shops(id),
 payload jsonb not null,
 updated_at bigint not null,
 actor uuid not null references app.profiles(id),
 arrival timestamptz not null,
 status text not null check (status in ('confirmed','delivered','cancelled'))
);
alter table app.bookings enable row level security;
revoke all on app.bookings from public,anon,authenticated;
create index if not exists bookings_shop_arrival_idx on app.bookings(shop_id,arrival);
alter table app.team_messages add column if not exists booking_id uuid;
alter table app.team_messages add column if not exists booking_kind text;
alter table app.team_messages add column if not exists booking_revision bigint;
create unique index if not exists team_booking_event_idx on app.team_messages(booking_id,booking_revision,booking_kind) where booking_id is not null;

create or replace function app.booking_can_view(p app.profiles) returns boolean
language sql stable set search_path='' as $$
 select array['sales.view','customers.view','products.view'] <@ app.effective_permissions((p).role,(p).permissions)
$$;
create or replace function app.booking_event(b app.bookings,k text, title text) returns void
language plpgsql security definer set search_path='' as $$
begin
 insert into app.team_messages(id,shop_id,sender,recipient,body,booking_id,booking_kind,booking_revision)
 values(gen_random_uuid(),b.shop_id,b.actor,null,
  title||' · '||left(b.payload->>'name',100)||' · '||to_char(b.arrival at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI'),
  b.id,k,b.updated_at) on conflict do nothing;
end $$;
revoke all on function app.booking_event(app.bookings,text,text) from public,anon,authenticated;

create or replace function app.booking_due(p_shop uuid default null) returns void
language plpgsql security definer set search_path='' as $$
declare b app.bookings; minutes integer; due timestamptz;
begin
 for b in select * from app.bookings where status='confirmed' and (p_shop is null or shop_id=p_shop)
      and arrival between clock_timestamp()-interval '24 hours' and clock_timestamp()+interval '7 days'
 loop
   for minutes in select value::int from jsonb_array_elements_text(b.payload->'reminders') loop
     due:=b.arrival-make_interval(mins=>minutes);
     if due<=clock_timestamp() and due>=clock_timestamp()-interval '24 hours'
       and due>=to_timestamp(b.updated_at::double precision/1000)-interval '1 minute' then
       perform app.booking_event(b,'reminder:'||minutes,
          case when minutes=0 then 'حان موعد الوصول' else 'تذكير الحجز قبل '||minutes||' دقيقة' end);
     end if;
   end loop;
 end loop;
end $$;
revoke all on function app.booking_due(uuid) from public,anon,authenticated;

create or replace function public.api_bookings_sync(p_items jsonb default '[]'::jsonb) returns jsonb
language plpgsql security definer set search_path='' as $$
declare p app.profiles; perms text[]; item jsonb; line jsonb; booking_id uuid; old app.bookings; b app.bookings;
 stamp bigint; arrival_at timestamptz; is_new boolean; customer_id uuid; kind text;
begin
 p:=app.require_member(); perms:=app.effective_permissions(p.role,p.permissions);
 if not app.booking_can_view(p) then raise exception 'permission_denied: bookings' using errcode='42501'; end if;
 if jsonb_typeof(p_items) is distinct from 'array' or jsonb_array_length(p_items)>100 then raise exception 'invalid: booking batch' using errcode='22023'; end if;
 for item in select value from jsonb_array_elements(p_items) loop
   booking_id:=(item->>'id')::uuid;
   perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(booking_id::text,0));
   select * into old from app.bookings where id=booking_id;
   is_new:=not found;
   if not is_new and old.shop_id<>p.shop_id then raise exception 'permission_denied: booking' using errcode='42501'; end if;
   stamp:=(item->>'updatedAt')::bigint;
   if not is_new and stamp<=old.updated_at then continue; end if;
   if (is_new and not ('sales.create'=any(perms))) or (not is_new and not ('sales.edit'=any(perms))) then
     raise exception 'permission_denied: booking write' using errcode='42501'; end if;
   if coalesce(stamp,0)<=0 or stamp>(extract(epoch from clock_timestamp())*1000+300000)::bigint
      or char_length(btrim(coalesce(item->>'name',''))) not between 1 and 200
      or coalesce(app.normalize_phone(item->>'phone'),'')=''
      or char_length(btrim(coalesce(item->>'location',''))) not between 1 and 500
      or coalesce(item->>'date','') !~ '^\d{4}-\d{2}-\d{2}$'
      or coalesce(item->>'time','') !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'
      or coalesce(item->>'payment','') not in ('cash','debt')
      or coalesce(item->>'status','') not in ('confirmed','delivered','cancelled')
      or jsonb_typeof(item->'lines') is distinct from 'array'
      or jsonb_array_length(item->'lines') not between 1 and 40
      or jsonb_typeof(item->'reminders') is distinct from 'array'
      or jsonb_array_length(item->'reminders') not between 1 and 6
     then raise exception 'invalid: required booking fields' using errcode='22023'; end if;
   if exists(select 1 from jsonb_array_elements_text(item->'reminders') x where x !~ '^\d+$' or x::int not between 0 and 10080)
      or (select count(distinct x) from jsonb_array_elements_text(item->'reminders') x)<>jsonb_array_length(item->'reminders')
     then raise exception 'invalid: booking reminders' using errcode='22023'; end if;
   arrival_at:=((item->>'date')||' '||(item->>'time'))::timestamp at time zone 'Asia/Baghdad';
   customer_id:=(item->>'customerId')::uuid;
   if not exists(select 1 from app.customers where id=customer_id and shop_id=p.shop_id) then
     raise exception 'missing_reference: customer' using errcode='23503'; end if;
   for line in select value from jsonb_array_elements(item->'lines') loop
      if coalesce((line->>'qty')::numeric,0)<=0 or coalesce((line->>'price')::numeric,0)<=0 or char_length(btrim(coalesce(line->>'name',''))) not between 1 and 200
      or not exists(select 1 from app.products where id=(line->>'productId')::uuid and shop_id=p.shop_id) then
        raise exception 'invalid: booking product, quantity or price' using errcode='22023'; end if;
   end loop;
   item:=item||jsonb_build_object('pending',false,'actor',p.full_name);
   insert into app.bookings(id,shop_id,payload,updated_at,actor,arrival,status)
   values(booking_id,p.shop_id,item,stamp,p.id,arrival_at,item->>'status')
   on conflict(id) do update set payload=excluded.payload,updated_at=excluded.updated_at,actor=excluded.actor,arrival=excluded.arrival,status=excluded.status
   returning * into b;
   kind:=case when is_new then 'created' when b.status='delivered' then 'delivered' when b.status='cancelled' then 'cancelled' else 'updated' end;
   perform app.booking_event(b,kind,case kind when 'created' then 'حجز جديد' when 'delivered' then 'تم تسليم الحجز' when 'cancelled' then 'أُلغي الحجز' else 'تعديل حجز' end);
   insert into app.audit_log(shop_id,actor,tbl,row_id,op,changes,action_at,label,actor_name)
   values(p.shop_id,p.id,'bookings',booking_id,case when is_new then 'insert' else 'update' end,'{}',to_timestamp(stamp::double precision/1000),item->>'name',p.full_name);
 end loop;
 perform app.booking_due(p.shop_id);
 return coalesce((select jsonb_agg(payload order by arrival,id) from app.bookings where shop_id=p.shop_id),'[]'::jsonb);
end $$;
revoke all on function public.api_bookings_sync(jsonb) from public,anon;
grant execute on function public.api_bookings_sync(jsonb) to authenticated;

-- Extend the existing chat without breaking older clients. Booking links are visible only to staff allowed to see bookings.
create or replace function public.api_chat_read(p_peer uuid default null, p_before timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; can_book boolean;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 if p_peer is not null and not exists(select 1 from app.profiles where id=p_peer and shop_id=p.shop_id) then raise exception 'permission_denied' using errcode='42501'; end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'body',m.body,
    'at',to_char(m.at at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),'cursor',m.at,'booking_id',m.booking_id,'booking_kind',m.booking_kind) order by m.at,m.id) from
    (select * from app.team_messages where shop_id=p.shop_id and (p_before is null or at<p_before)
      and (booking_id is null or can_book)
      and ((p_peer is null and recipient is null) or (p_peer is not null and ((sender=p.id and recipient=p_peer) or (sender=p_peer and recipient=p.id))))
      order by at desc,id desc limit 100) m join app.profiles pr on pr.id=m.sender),'[]'::jsonb);
end $$;
create or replace function public.api_chat_inbox(p_after timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; result jsonb; edge timestamptz; can_book boolean;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 if p_after is null then return jsonb_build_object('cursor',clock_timestamp(),'items','[]'::jsonb); end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'group',m.recipient is null,
    'booking_id',m.booking_id,'booking_kind',m.booking_kind,'summary',case when m.booking_id is not null then m.body else '' end) order by m.at,m.id),'[]'::jsonb),max(m.at)
 into result,edge from
 (select * from app.team_messages where shop_id=p.shop_id and (sender<>p.id or booking_id is not null)
  and (booking_id is null or can_book) and (recipient is null or recipient=p.id) and at>p_after order by at,id limit 100) m join app.profiles pr on pr.id=m.sender;
 return jsonb_build_object('cursor',coalesce(edge,p_after),'items',result);
end $$;
-- Use a server cron so reminder messages are produced even when no client is open; the sync RPC also runs the due-event fallback.
do $$
begin
 create extension if not exists pg_cron;
 perform cron.schedule('ava-booking-reminders','* * * * *','select app.booking_due(null)');
exception when others then
 raise warning 'Booking cron was not enabled: %',sqlerrm;
end $$;
create or replace function public.api_activity_feed(p_before bigint default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; perms text[];
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) order by a.id desc)
    from (select * from app.audit_log where shop_id=p.shop_id and (p_before is null or id<p_before)
      and case tbl when 'products' then 'products.view'=any(perms)
      when 'customers' then 'customers.view'=any(perms)
      when 'trucks' then 'trucks.view'=any(perms)
      when 'transactions' then (case when label is null then p.role='manager' when label='بيع' then 'sales.view'=any(perms) else ('purchases.view'=any(perms) or 'trucks.view'=any(perms)) end)
      when 'payments' then 'payments.view'=any(perms)
      when 'bookings' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor),'[]'::jsonb);
end $$;

notify pgrst,'reload schema';
commit;

-- ###################### 20261223000001_truck_expenses.sql ######################
-- 0.9.5. Individual costs travel inside trucks.extra. The old numeric column
-- remains the authoritative total for accounting and older app versions.
begin;

create or replace function app.merge_truck_expenses(p_old jsonb, p_row jsonb, p_perms text[], p_now_ms bigint)
returns jsonb language plpgsql immutable set search_path = '' as $$
declare
  existing jsonb := coalesce(p_old #> '{extra,expenses}', '[]'::jsonb);
  incoming jsonb := coalesce(p_row #> '{extra,expenses}', '[]'::jsonb);
  can_read boolean := coalesce('finance.view' = any(p_perms),false);
  can_edit boolean := can_read and coalesce(array['trucks.view','trucks.edit'] <@ p_perms,false);
  old_stamp bigint := coalesce((p_old->>'updated_at')::bigint,0);
  stamp bigint := (p_row->>'updated_at')::bigint;
  merged jsonb;
  result_row jsonb := p_row;
  amount_sum numeric;
  item jsonb;
begin
  if jsonb_typeof(p_row->'extra') is distinct from 'object' then
    raise exception 'invalid: truck metadata' using errcode='22023';
  end if;
  if not can_edit then
    incoming := '[]'::jsonb;
    result_row := result_row #- '{extra,expenses}';
    if not can_read then
      result_row := result_row || jsonb_build_object('other_costs', coalesce((p_old->>'other_costs')::numeric,0));
    end if;
  end if;
  if incoming = '[]'::jsonb and existing = '[]'::jsonb then
    return result_row;
  end if;
  if jsonb_typeof(incoming) is distinct from 'array' then
    raise exception 'invalid: expenses must be an array' using errcode='22023';
  end if;
  -- Before the first itemization, preserve the old amount even on a stale device.
  if existing = '[]'::jsonb and (p_old->>'other_costs')::numeric > 0 then
    existing := jsonb_build_array(jsonb_build_object('id','legacy','description','مصروفات سابقة',
        'amount', (p_old->>'other_costs')::numeric, 'updated_at',0,'deleted',false));
  end if;
  for item in select value from jsonb_array_elements(incoming) loop
    if jsonb_typeof(item) <> 'object'
       or not (item ?& array['id','description','amount','updated_at','deleted'])
       or jsonb_typeof(item->'id') <> 'string'
       or (item->>'id') !~ '^(legacy|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$'
       or jsonb_typeof(item->'description') <> 'string'
       or (item->>'description') !~ '[^[:space:]]'
       or length(item->>'description') > 160
       or jsonb_typeof(item->'amount') <> 'number'
       or (item->>'amount')::numeric <= 0
       or (item->>'amount')::numeric > 999999999999.99
       or round((item->>'amount')::numeric,2) <> (item->>'amount')::numeric
       or jsonb_typeof(item->'updated_at') <> 'number'
       or (item->>'updated_at') !~ '^[0-9]{1,16}$'
       or (item->>'updated_at')::bigint > p_now_ms + 600000
       or ((item->>'updated_at')::bigint = 0 and item->>'id' <> 'legacy')
       or jsonb_typeof(item->'deleted') <> 'boolean' then
      raise exception 'invalid: truck expense' using errcode='22023';
    end if;
  end loop;
  if exists (select 1 from jsonb_array_elements(incoming) e group by e->>'id' having count(*)>1) then
    raise exception 'invalid: duplicate expense' using errcode='22023';
  end if;

  -- New IDs are additive, edits use per-expense stamps, and deleted rows
  -- remain tombstones. Ties keep the server row. An old client omitting the
  -- list can edit the trailer without erasing itemized costs.
  with candidates as (
    select value e, ordinality pos, 0 src from jsonb_array_elements(existing) with ordinality
    union all
    select value, ordinality, 1 from jsonb_array_elements(incoming) with ordinality
  ), winners as (
    select distinct on (e->>'id') e, coalesce(max(pos) filter (where src=1) over (partition by e->>'id'),pos+jsonb_array_length(incoming)) as pos
    from candidates order by e->>'id', (e->>'updated_at')::bigint desc, src
  )
  select jsonb_agg(e order by pos,e->>'id'),
         coalesce(sum((e->>'amount')::numeric) filter (where not (e->>'deleted')::boolean),0)
  into merged, amount_sum from winners;
  if stamp <= old_stamp then
    if existing @> merged and merged @> existing then return p_row; end if;
    -- A delayed addition must never revert a more recent edit to other fields.
    result_row := p_old;
  end if;
  if stamp <= old_stamp or (can_read and (incoming <> merged or (p_row->>'other_costs')::numeric is distinct from amount_sum)) then
    stamp := greatest(stamp,old_stamp) + 1;
  end if;
  return jsonb_set(result_row,'{extra,expenses}',merged) ||
         jsonb_build_object('other_costs',amount_sum,'updated_at',stamp);
end $$;
revoke all on function app.merge_truck_expenses(jsonb,jsonb,text[],bigint) from public, anon, authenticated;

create or replace function app.apply_change(
  p_table text, p_row jsonb, p_shop uuid, p_uid uuid, p_perms text[], p_device uuid, p_now_ms bigint
) returns text
language plpgsql set search_path = '' as $$
declare
  v_cols      text[];
  v_nullable  text[];
  v_defaults  jsonb;
  v_id        uuid;
  v_old       jsonb;
  v_base      jsonb;
  v_in        jsonb;
  v_row       jsonb;
  v_updated   bigint;
  v_deleted   boolean;
  v_action    text;
  v_fin       boolean := 'finance.view' = any (p_perms);
  v_collist   text;
  v_vallist   text;
  v_setlist   text;
  v_n         int;
begin
  if p_row is null or jsonb_typeof(p_row) <> 'object' then
    raise exception 'invalid: row must be an object' using errcode = '22023';
  end if;

  case p_table
    when 'products' then
      v_cols := array['name', 'unit', 'per_pallet', 'buy_price', 'sell_price', 'min_stock', 'color', 'extra', 'updated_at', 'deleted'];
      v_nullable := '{}';
      v_defaults := '{"unit":"قطعة","per_pallet":0,"buy_price":0,"sell_price":0,"min_stock":0,"color":"#0f766e","extra":{},"deleted":false}';
    when 'customers' then
      v_cols := array['name', 'phone', 'phone2', 'address', 'area', 'category', 'notes', 'opening_balance', 'opening_date',
                      'credit_limit', 'payment_term_days', 'reminders_enabled', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['opening_date'];
      v_defaults := '{"phone":"","phone2":"","address":"","area":"","category":"","notes":"","opening_balance":0,"credit_limit":0,"payment_term_days":0,"reminders_enabled":true,"extra":{},"deleted":false}';
    when 'trucks' then
      v_cols := array['truck_no', 'plate', 'driver_name', 'driver_phone', 'supplier', 'arrived_on', 'arrived_time',
                      'freight_cost', 'other_costs', 'note', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['arrived_time'];
      v_defaults := '{"truck_no":"","plate":"","driver_name":"","driver_phone":"","supplier":"","freight_cost":0,"other_costs":0,"note":"","extra":{},"deleted":false}';
    when 'transactions' then
      v_cols := array['type', 'product_id', 'qty', 'price', 'date', 'party', 'note', 'customer_id', 'paid_amount',
                      'truck_id', 'receipt_no', 'device_id', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['customer_id', 'paid_amount', 'truck_id', 'device_id'];
      v_defaults := '{"party":"","note":"","receipt_no":"","extra":{},"deleted":false}';
    when 'payments' then
      v_cols := array['customer_id', 'amount', 'kind', 'method', 'date', 'note', 'receipt_no', 'device_id', 'extra', 'updated_at', 'deleted'];
      v_nullable := array['device_id'];
      v_defaults := '{"kind":"payment","method":"cash","note":"","receipt_no":"","extra":{},"deleted":false}';
    when 'outbound_messages' then
      v_cols := array['kind', 'mode', 'channel', 'status', 'customer_id', 'phone_wa', 'body', 'ref_type', 'ref_id',
                      'scheduled_for', 'sent_at', 'attempts', 'error', 'provider_message_id', 'balance_snapshot',
                      'extra', 'updated_at', 'deleted'];
      v_nullable := array['customer_id', 'ref_type', 'ref_id', 'sent_at', 'error', 'provider_message_id', 'balance_snapshot'];
      v_defaults := '{"mode":"manual","channel":"whatsapp","status":"queued","phone_wa":"","body":"","attempts":0,"extra":{},"deleted":false}';
    else
      raise exception 'invalid: unknown table %', p_table using errcode = '22023';
  end case;

  v_id := nullif(p_row ->> 'id', '')::uuid;
  if v_id is null then
    raise exception 'invalid: id is required' using errcode = '22023';
  end if;

  -- القيم الواردة: الأعمدة المسموحة فقط؛ null يعني "فرّغ" للأعمدة التي تقبله، ويُهمل لغيرها
  select coalesce(jsonb_object_agg(e.key, e.value), '{}'::jsonb) into v_in
    from jsonb_each(p_row) e
   where e.key = any (v_cols)
     and (e.value <> 'null'::jsonb or e.key = any (v_nullable));

  if not (v_in ? 'updated_at') then
    raise exception 'invalid: updated_at is required' using errcode = '22023';
  end if;
  v_updated := (v_in ->> 'updated_at')::bigint;
  if v_updated <= 0 then
    raise exception 'invalid: updated_at must be positive' using errcode = '22023';
  end if;
  -- ساعة جهاز متقدمة أكثر من 10 دقائق لا تُمنح فوز دائم
  v_in := v_in || jsonb_build_object('updated_at', least(v_updated, p_now_ms + 600000));

  if p_table = 'trucks' then
    select to_jsonb(t) into v_old from app.trucks t where t.id = v_id for update;
  else
    execute format('select to_jsonb(t) from app.%I t where t.id = $1', p_table) into v_old using v_id;
  end if;
  if v_old is not null and (v_old ->> 'shop_id')::uuid <> p_shop then
    raise exception 'id_conflict' using errcode = '42501';
  end if;

  -- أساس السجل: القيم الحالية عند التعديل، أو القيم الافتراضية عند الإنشاء
  if v_old is null then
    v_base := v_defaults;
  else
    select coalesce(jsonb_object_agg(e.key, e.value), '{}'::jsonb) into v_base
      from jsonb_each(v_old) e where e.key = any (v_cols);
  end if;
  v_row := v_base || v_in || jsonb_build_object('id', v_id);

  if p_table in ('transactions', 'payments') and p_device is not null and (v_row ->> 'device_id') is null then
    v_row := v_row || jsonb_build_object('device_id', p_device);
  end if;

  -- أعمدة افتراضيتها دالة (لا تُطبَّق عبر jsonb_populate_record)
  if p_table = 'outbound_messages' and (v_row ->> 'scheduled_for') is null then
    v_row := v_row || jsonb_build_object('scheduled_for', now());
  end if;

  v_deleted := coalesce((v_row ->> 'deleted')::boolean, false);
  v_action := case
                when v_old is null then 'create'
                when v_deleted and not (v_old ->> 'deleted')::boolean then 'delete'
                when not v_deleted and (v_old ->> 'deleted')::boolean then 'create'
                else 'edit'
              end;

  if p_table = 'transactions' and v_old is not null and (v_old ->> 'type') <> (v_row ->> 'type') then
    raise exception 'invalid: transaction type cannot change' using errcode = '22023';
  end if;

  perform app.check_write(p_table, v_action, v_old, v_row, p_perms);

  if p_table = 'trucks' then
    v_row := app.merge_truck_expenses(v_old,v_row,p_perms,p_now_ms);
  end if;

  -- بناء جملة الإدراج/التحديث
  select string_agg(format('%I', c), ', '), string_agg(format('r.%I', c), ', '), string_agg(
           case
             when p_table = 'products' and c = 'buy_price'
               then 'buy_price = case when $4 then excluded.buy_price else t.buy_price end'
             when p_table = 'trucks' and c in ('freight_cost', 'other_costs')
               then format('%1$I = case when $4 then excluded.%1$I else t.%1$I end', c)
             when p_table = 'transactions' and c = 'price'
               then 'price = case when $4 or t.type <> ''buy'' then excluded.price else t.price end'
             else format('%1$I = excluded.%1$I', c)
           end, ', ')
    into v_collist, v_vallist, v_setlist
    from unnest(v_cols) c;

  execute format(
    'insert into app.%1$I as t (id, shop_id, created_by, updated_by, %2$s)
     select r.id, $2, $3, $3, %3$s from jsonb_populate_record(null::app.%1$I, $1) r
     on conflict (id) do update set %4$s, updated_by = $3
       where t.shop_id = $2 and t.updated_at < excluded.updated_at',
    p_table, v_collist, v_vallist, v_setlist)
  using v_row, p_shop, p_uid, v_fin;

  get diagnostics v_n = row_count;
  return case when v_n > 0 then 'applied' else 'skipped' end;
end $$;

create or replace function public.api_sync_pull(p_since timestamptz default null, p_limit int default 1000)
returns jsonb
language plpgsql security definer set search_path = '' as $$
declare
  p app.profiles;
  perms text[];
  v_now timestamptz := clock_timestamp();
  v_since timestamptz := coalesce(p_since, '-infinity'::timestamptz);
  v_limit int := least(greatest(coalesce(p_limit, 1000), 1), 5000);
  v_fin boolean;
  v_t text;
  v_visible boolean;
  v_expr text;
  v_rows jsonb;
  v_edge timestamptz;
  v_more boolean;
  v_has_more boolean := false;
  v_next timestamptz;
  v_out jsonb := '{}'::jsonb;
  v_base constant text := $b$(to_jsonb(t) - 'shop_id' - 'server_ts')$b$;
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role, p.permissions);
  v_fin := 'finance.view' = any (perms);

  foreach v_t in array array['products', 'customers', 'trucks', 'transactions', 'payments', 'outbound_messages'] loop
    v_visible := case v_t
                   when 'products' then 'products.view' = any (perms)
                   when 'transactions' then 'products.view' = any (perms)
                   when 'customers' then 'customers.view' = any (perms)
                   when 'trucks' then 'trucks.view' = any (perms)
                   when 'payments' then 'payments.view' = any (perms)
                   else 'reminders.send' = any (perms) or 'reminders.manage' = any (perms)
                 end;
    if not v_visible then
      v_out := v_out || jsonb_build_object(v_t, '[]'::jsonb);
      continue;
    end if;

    v_expr := case
                when v_t = 'products' and not v_fin then v_base || $m$ || '{"buy_price": null}'::jsonb$m$
                when v_t = 'trucks' and not v_fin then v_base || $m$ #- '{extra,expenses}' || '{"freight_cost": null, "other_costs": null}'::jsonb$m$
                when v_t = 'transactions' and not v_fin
                  then v_base || $m$ || case when t.type = 'buy' then '{"price": null}'::jsonb else '{}'::jsonb end$m$
                else v_base
              end;

    execute format(
      'with edge as (
         select max(s.server_ts) as m from (
           select x.server_ts from app.%1$I x
            where x.shop_id = $1 and x.server_ts >= $2
            order by x.server_ts, x.id limit $3) s)
       select coalesce(jsonb_agg(%2$s order by t.server_ts, t.id), ''[]''::jsonb),
              (select m from edge),
              exists (select 1 from app.%1$I y where y.shop_id = $1 and y.server_ts > (select m from edge))
         from app.%1$I t
        where t.shop_id = $1 and t.server_ts >= $2 and t.server_ts <= (select m from edge)',
      v_t, v_expr)
      into v_rows, v_edge, v_more
      using p.shop_id, v_since, v_limit;

    v_out := v_out || jsonb_build_object(v_t, v_rows);
    if v_more then
      v_has_more := true;
      v_next := least(coalesce(v_next, v_edge + interval '1 microsecond'), v_edge + interval '1 microsecond');
    end if;
  end loop;

  return jsonb_build_object('server_time', v_now, 'has_more', v_has_more, 'next_since', v_next) || v_out;
end $$;

commit;

-- ###################### 20261223000002_activity_details.sql ######################
-- 0.9.6. The audit log is read only. No additional writes in the sale/payment path.
begin;
create index if not exists audit_row_history_idx on app.audit_log(shop_id,tbl,row_id,id);

create or replace function app.activity_number(n numeric) returns text
language sql immutable strict set search_path='' as $$
  select case when abs(n)>=1e21 then trim_scale(n)::text else
    to_char(trunc(abs(n)),'FM999,999,999,999,999,999,990')
    || case when n=trunc(n) then '' else '.'||split_part(trim_scale(abs(n))::text,'.',2) end end
$$;
revoke all on function app.activity_number(numeric) from public,anon,authenticated;

-- Never expose raw changes, notes, message bodies or contact details.
create or replace function app.activity_summary(a app.audit_log, perms text[], person text) returns jsonb
language plpgsql stable set search_path='' as $$
declare
  s jsonb;
  x jsonb;
  verb text := case a.op when 'delete' then 'حذف' when 'restore' then 'استعاد' when 'insert' then 'سجّل' else 'عدّل' end;
  subject text;
  detail text := '';
  cid uuid;
  tid uuid;
  customer text;
  product text;
  unit_name text;
  truck text;
  amount numeric;
  sold boolean;
  expenses text;
  fin boolean := 'finance.view'=any(perms);
begin
  case a.tbl
    when 'payments' then select to_jsonb(t) into s from app.payments t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'transactions' then select to_jsonb(t) into s from app.transactions t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'trucks' then select to_jsonb(t) into s from app.trucks t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'customers' then select to_jsonb(t) into s from app.customers t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'products' then select to_jsonb(t) into s from app.products t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'outbound_messages' then select to_jsonb(t) into s from app.outbound_messages t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'bookings' then
      -- Earlier booking events only retained a customer name. Never attach a later appointment to them.
      select b.payload into s from app.bookings b where b.shop_id=a.shop_id and b.id=a.row_id
        and b.updated_at=round(extract(epoch from a.action_at)*1000);
    else return '{}'::jsonb;
  end case;
  -- For an earlier operation, undo later edits by taking the first prior value for each field.
  if a.tbl <> 'bookings' then
    if a.op='insert' then
      s := '{}'::jsonb;
    else
      select jsonb_object_agg(key,old_value) into x from (
        select distinct on (e.key) e.key,e.value->0 as old_value
        from app.audit_log n cross join lateral jsonb_each(n.changes) e
        where n.shop_id=a.shop_id and n.tbl=a.tbl and n.row_id=a.row_id and n.id>a.id
        order by e.key,n.id
      ) hist;
      s := coalesce(s,'{}') || coalesce(x,'{}');
    end if;
    select jsonb_object_agg(e.key,e.value->1) into x from jsonb_each(a.changes) e;
    s := s || coalesce(x,'{}');
  end if;

  if 'customers.view'=any(perms) then
    cid := (s->>'customer_id')::uuid;
    select t.name into customer from app.customers t where t.shop_id=a.shop_id and t.id=cid;
  end if;
  if 'trucks.view'=any(perms) then
    tid := (s->>'truck_id')::uuid;
    select coalesce(nullif(t.truck_no,''),t.arrived_on::text) into truck from app.trucks t where t.shop_id=a.shop_id and t.id=tid;
  end if;
  case a.tbl
  when 'payments' then
    subject := case s->>'kind' when 'charge' then 'زيادة على الدين' when 'discount' then 'خصماً'
      else 'تسديداً' end;
    if a.op<>'insert' then subject := case s->>'kind' when 'charge' then 'زيادة الدين' when 'discount' then 'خصم' else 'تسديد' end; end if;
    subject := subject || coalesce((case when s->>'kind'='payment' then ' من ' else ' لحساب ' end)||customer,'');
    detail := concat_ws('  ·  ',app.activity_number((s->>'amount')::numeric)||' د.ع',
      case s->>'method' when 'cash' then 'نقداً' when 'transfer' then 'تحويل' when 'check' then 'صك' end,
      case when a.op='update' then 'المبلغ السابق '||app.activity_number((a.changes#>>'{amount,0}')::numeric)||' د.ع' end);
  when 'transactions' then
    sold := coalesce(s->>'type'='sell',a.label='بيع',false);
    if 'products.view'=any(perms) then
      select t.name,t.unit into product,unit_name from app.products t where t.shop_id=a.shop_id and t.id=(s->>'product_id')::uuid;
    end if;
    if sold then
      if 'customers.view'=any(perms) then customer := coalesce(customer,nullif(s->>'party','')); end if;
      subject := 'عملية بيع'||coalesce(' للزبون '||customer,'');
    else
      subject := 'عملية شراء'||coalesce(' للتريلة '||truck,'');
    end if;
    if sold or fin then amount := round((s->>'qty')::numeric*(s->>'price')::numeric,2); end if;
    detail := concat_ws('  ·  ',nullif(concat_ws(' ',app.activity_number((s->>'qty')::numeric),unit_name,product),''),
      case when amount is not null then 'سعر الوحدة '||app.activity_number((s->>'price')::numeric)||' د.ع' end,
      'الإجمالي '||app.activity_number(amount)||' د.ع',
      case when sold and amount is not null then case
        when coalesce((s->>'paid_amount')::numeric,amount)>=amount then 'مدفوع بالكامل'
        else 'المتبقي '||app.activity_number(amount-(s->>'paid_amount')::numeric)||' د.ع' end end,
      case when a.op='update' and (sold or fin) then 'السعر السابق '||app.activity_number((a.changes#>>'{price,0}')::numeric)||' د.ع' end,
      case when a.op='update' then 'الكمية السابقة '||app.activity_number((a.changes#>>'{qty,0}')::numeric) end);
  when 'trucks' then
    subject := 'التريلة '||coalesce(nullif(s->>'truck_no',''),nullif(a.label,''),s->>'arrived_on','');
    if a.op='update' and (a.changes ? 'other_costs' or
      (a.changes#>'{extra,0,expenses}') is distinct from (a.changes#>'{extra,1,expenses}')) then
      subject := 'مصروفات '||subject;
      if fin then
        select string_agg(item,'  ·  ') into expenses from (
          select (case when e->>'deleted'='true' then 'حذف ' else '' end) || (e->>'description')||' '||
            app.activity_number((e->>'amount')::numeric)||' د.ع' item
          from jsonb_array_elements(case when jsonb_typeof(s#>'{extra,expenses}')='array' then s#>'{extra,expenses}' else '[]' end) e
          where jsonb_typeof(e->'amount')='number' and not coalesce(a.changes#>'{extra,0,expenses}','[]') @> jsonb_build_array(e)
          limit 3
        ) changed;
        detail := concat_ws('  ·  ',expenses,'المجموع '||app.activity_number((s->>'other_costs')::numeric)||' د.ع');
      end if;
    else
      if a.op='update' and (a.changes#>>'{extra,0,closed_on}') is distinct from (a.changes#>>'{extra,1,closed_on}') then
        verb := case when s#>>'{extra,closed_on}' is null then 'أعاد' else 'أنهى' end;
        if verb='أعاد' then subject := 'فتح '||subject; end if;
      end if;
      detail := concat_ws('  ·  ',nullif(s->>'supplier',''),'الوصول '||(s->>'arrived_on'),
        case when fin then 'الإيجار '||app.activity_number((s->>'freight_cost')::numeric)||' د.ع' end);
    end if;
  when 'products' then
    subject := 'المنتج '||coalesce(a.label,s->>'name','');
    detail := concat_ws('  ·  ',s->>'unit','سعر البيع '||app.activity_number((s->>'sell_price')::numeric)||' د.ع',
      case when a.op='update' then 'الاسم السابق '||(a.changes#>>'{name,0}') end);
  when 'customers' then
    subject := 'الزبون '||coalesce(a.label,s->>'name','');
    detail := concat_ws('  ·  ',nullif(s->>'area',''),nullif(s->>'category',''),
      case when a.op='update' then 'الاسم السابق '||(a.changes#>>'{name,0}') end);
  when 'bookings' then
    subject := 'حجز '||coalesce(a.label,s->>'name','');
    if a.op='update' then verb := case s->>'status' when 'delivered' then 'سلّم' when 'cancelled' then 'ألغى' else verb end; end if;
    detail := concat_ws('  ·  ',s->>'date',s->>'time',s->>'location');
  else
    if s->>'status'='sent' and a.op in ('insert','update') then verb:='أرسل'; end if;
    subject := coalesce(a.label,'رسالة')||coalesce(' إلى '||customer,'');
    detail := case s->>'status' when 'failed' then 'تعذّر الإرسال' when 'queued' then 'بانتظار الإرسال' else '' end;
  end case;
  if a.tbl in ('payments','transactions') then
    detail := concat_ws('  ·  ',nullif(detail,''),'وصل '||nullif(s->>'receipt_no',''),'تاريخ العملية '||(s->>'date'));
  end if;
  return jsonb_strip_nulls(jsonb_build_object('headline',concat_ws(' ',verb,person,subject),
    'detail',detail,'row_id',a.row_id,'customer_id',cid,'truck_id',tid));
end $$;
revoke all on function app.activity_summary(app.audit_log,text[],text) from public,anon,authenticated;

create or replace function app.activity_page(p app.profiles, p_before bigint) returns jsonb
language plpgsql stable set search_path = '' as $$
declare perms text[];
begin
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) ||
      app.activity_summary(a::app.audit_log,perms,coalesce(nullif(btrim(a.actor_name),''),nullif(btrim(pr.full_name),''),'النظام')) order by a.id desc)
    from (select * from app.audit_log where shop_id=p.shop_id and (p_before is null or id<p_before)
      and case tbl when 'products' then 'products.view'=any(perms)
      when 'customers' then 'customers.view'=any(perms)
      when 'trucks' then 'trucks.view'=any(perms)
      when 'transactions' then (case when label is null then p.role='manager' when label='بيع' then 'sales.view'=any(perms) else ('purchases.view'=any(perms) or 'trucks.view'=any(perms)) end)
      when 'payments' then 'payments.view'=any(perms)
      when 'bookings' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor and pr.shop_id=p.shop_id),'[]'::jsonb);
end $$;

revoke all on function app.activity_page(app.profiles,bigint) from public,anon,authenticated;

create or replace function public.api_activity_feed(p_before bigint default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
  return app.activity_page(app.require_member(),p_before);
end $$;
revoke all on function public.api_activity_feed(bigint) from public,anon;
grant execute on function public.api_activity_feed(bigint) to authenticated;

notify pgrst,'reload schema';
commit;

-- ###################### 20261230000001_booking_stock_alerts.sql ######################
-- 0.9.8. Keep reservations separate from accounting. Serialize both booking and stock
-- decisions per shop and evaluate a sync batch at its final inventory balance.
begin;
alter table app.shops add column if not exists stock_limit integer not null default 10
 check(stock_limit in (5,10,15,20,30,50));
alter table app.shops add column if not exists stock_revision bigint not null default 0;
alter table app.team_messages add column if not exists stock_product_id uuid;
alter table app.team_messages add column if not exists stock_kind text;
do $guard$
begin
 if not exists (select 1 from pg_constraint where conrelid='app.team_messages'::regclass and conname='team_system_sender') then
  alter table app.team_messages add constraint team_system_sender check (
    sender is not null or (recipient is null and
       ((stock_product_id is not null and coalesce(stock_kind,'') in ('low','out'))
         or (booking_id is not null and coalesce(booking_kind,'') like 'reminder:%'))));
 end if;
end $guard$;
alter table app.team_messages alter column sender drop not null;

create table if not exists app.stock_alert_state (
 shop_id uuid not null, product_id uuid not null,
 level text not null check(level in ('ok','low','out')),
 primary key(shop_id,product_id)
);
alter table app.stock_alert_state enable row level security;
revoke all on app.stock_alert_state from public,anon,authenticated;

create or replace function app.booking_shortage(sid uuid, editing uuid, lines jsonb)
returns text language sql stable set search_path='' as $$
 with request as (
  select (l->>'productId')::uuid pid, sum((l->>'qty')::numeric) wanted
  from jsonb_array_elements(lines) l group by 1
 ), reserved as (
  select (l->>'productId')::uuid pid, sum((l->>'qty')::numeric) qty
  from app.bookings b cross join lateral jsonb_array_elements(b.payload->'lines') l
  where b.shop_id=sid and b.status='confirmed' and b.id is distinct from editing group by 1
 ), stock as (
  select t.product_id pid, round(sum(case when t.type='buy' then t.qty else -t.qty end),2) qty
  from app.transactions t join request r on r.pid=t.product_id
  where t.shop_id=sid and not t.deleted group by 1
 ), limits as (
  select p.name, r.wanted, case when p.deleted then 0
    else greatest(0,coalesce(st.qty,0)-coalesce(res.qty,0)) end as available
  from request r join app.products p on p.id=r.pid and p.shop_id=sid
  left join stock st on st.pid=r.pid left join reserved res on res.pid=r.pid
 )
 select 'الكمية المطلوبة من '||name||' هي '||trim_scale(wanted)||' والمتاح للحجز '||trim_scale(available)
 from limits where wanted>available order by name limit 1
$$;
revoke all on function app.booking_shortage(uuid,uuid,jsonb) from public,anon,authenticated;

create or replace function app.refresh_stock_alert(sid uuid, pid uuid) returns void
language plpgsql security definer set search_path='' as $$
declare prod app.products; balance numeric; level_now text; message_body text;
begin
 perform pg_advisory_xact_lock(hashtextextended(sid::text,981));
 select * into prod from app.products where id=pid and shop_id=sid;
 if not found then return; end if;
 select stock_limit into prod.min_stock from app.shops where id=sid;
 select round(sum(case when type='buy' then qty else -qty end),2)
 into balance from app.transactions where shop_id=sid and product_id=pid and not deleted;
 level_now:=case when prod.deleted or balance is null then 'ok'
    when balance<=0 then 'out'
    when prod.min_stock>0 and balance<=prod.min_stock then 'low' else 'ok' end;
 insert into app.stock_alert_state(shop_id,product_id,level) values(sid,pid,level_now)
 on conflict(shop_id,product_id) do update set level=excluded.level
 where app.stock_alert_state.level is distinct from excluded.level;
 if not found or level_now='ok' then return; end if;
 message_body:=case when level_now='out' then 'نفد منتج '||prod.name||' من المخزن'
  else 'اقترب '||prod.name||' من النفاد · المتبقي '||trim_scale(balance)||' '||left(prod.unit,40)
      ||' · حد التنبيه '||trim_scale(prod.min_stock) end;
 insert into app.team_messages(id,shop_id,sender,recipient,body,stock_product_id,stock_kind)
 values(gen_random_uuid(),sid,null,null,left(message_body,1900),pid,level_now);
end $$;
revoke all on function app.refresh_stock_alert(uuid,uuid) from public,anon,authenticated;

-- A single threshold per shop, with a monotonic version for devices returning online.
create or replace function public.api_set_stock_limit(p_limit integer) returns jsonb
language plpgsql security definer set search_path='' as $$
declare p app.profiles; pid uuid; answer jsonb;
begin
 p:=app.require_member();
 if not ('settings.edit'=any(app.effective_permissions(p.role,p.permissions))) then
   raise exception 'permission_denied: settings.edit' using errcode='42501';
 end if;
 if p_limit is null or p_limit not in (5,10,15,20,30,50) then
   raise exception 'invalid: stock_limit' using errcode='22023';
 end if;
 perform pg_advisory_xact_lock(hashtextextended(p.shop_id::text,981));
 update app.shops set stock_limit=p_limit, stock_revision=stock_revision+1
   where id=p.shop_id and stock_limit<>p_limit;
 if found then
   for pid in select id from app.products where shop_id=p.shop_id and not deleted order by id loop
     perform app.refresh_stock_alert(p.shop_id,pid);
   end loop;
 end if;
 select jsonb_build_object('stock_limit',stock_limit,'stock_revision',stock_revision)
   into answer from app.shops where id=p.shop_id;
 return answer;
end $$;
revoke all on function public.api_set_stock_limit(integer) from public,anon;
grant execute on function public.api_set_stock_limit(integer) to authenticated;

create or replace function app.stock_changed() returns trigger
language plpgsql security definer set search_path='' as $$
begin
 if tg_table_name='products' then
   perform app.refresh_stock_alert(new.shop_id,new.id);
 else
   if tg_op='UPDATE' and old.product_id is distinct from new.product_id then
      perform app.refresh_stock_alert(old.shop_id,old.product_id);
   end if;
   perform app.refresh_stock_alert(new.shop_id,new.product_id);
 end if;
 return null;
end $$;
revoke all on function app.stock_changed() from public,anon,authenticated;
do $guard$
begin
 if not exists (select 1 from pg_trigger where tgrelid='app.transactions'::regclass and tgname='stock_tx_final') then
  create constraint trigger stock_tx_final after insert or update of product_id,type,qty,deleted on app.transactions
   deferrable initially deferred for each row execute function app.stock_changed();
 end if;
 if not exists (select 1 from pg_trigger where tgrelid='app.products'::regclass and tgname='stock_product_final') then
  create constraint trigger stock_product_final after insert or update of deleted on app.products
   deferrable initially deferred for each row execute function app.stock_changed();
 end if;
end $guard$;

create or replace function app.booking_event(b app.bookings,k text, title text) returns void
language plpgsql security definer set search_path='' as $$
begin
 insert into app.team_messages(id,shop_id,sender,recipient,body,booking_id,booking_kind,booking_revision)
 values(gen_random_uuid(),b.shop_id,case when k like 'reminder:%' then null else b.actor end,null,
  title||' · '||left(b.payload->>'name',100)||' · '||to_char(b.arrival at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI'),
  b.id,k,b.updated_at) on conflict do nothing;
end $$;

create or replace function public.api_bookings_sync(p_items jsonb default '[]'::jsonb) returns jsonb
language plpgsql security definer set search_path='' as $$
declare p app.profiles; perms text[]; item jsonb; line jsonb; booking_id uuid; old app.bookings; b app.bookings;
 stamp bigint; arrival_at timestamptz; is_new boolean; customer_id uuid; kind text;
 shortage text; rejected jsonb:='{}'::jsonb;
begin
 p:=app.require_member(); perms:=app.effective_permissions(p.role,p.permissions);
 if not app.booking_can_view(p) then raise exception 'permission_denied: bookings' using errcode='42501'; end if;
 if jsonb_typeof(p_items) is distinct from 'array' or jsonb_array_length(p_items)>100 then raise exception 'invalid: booking batch' using errcode='22023'; end if;
 if jsonb_array_length(p_items)>0 then
   perform pg_advisory_xact_lock(hashtextextended(p.shop_id::text,981));
 end if;
 -- Apply releases first when a cancellation/delivery and a new booking are uploaded together.
 for item in select value from jsonb_array_elements(p_items) with ordinality
     order by (value->>'status'='confirmed'),ordinality loop
   booking_id:=(item->>'id')::uuid;
   perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(booking_id::text,0));
   select * into old from app.bookings where id=booking_id;
   is_new:=not found;
   if not is_new and old.shop_id<>p.shop_id then raise exception 'permission_denied: booking' using errcode='42501'; end if;
   stamp:=(item->>'updatedAt')::bigint;
   if not is_new and stamp<=old.updated_at then continue; end if;
   if (is_new and not ('sales.create'=any(perms))) or (not is_new and not ('sales.edit'=any(perms))) then
     raise exception 'permission_denied: booking write' using errcode='42501'; end if;
   if coalesce(stamp,0)<=0 or stamp>(extract(epoch from clock_timestamp())*1000+300000)::bigint
      or char_length(btrim(coalesce(item->>'name',''))) not between 1 and 200
      or coalesce(app.normalize_phone(item->>'phone'),'')=''
      or char_length(btrim(coalesce(item->>'location',''))) not between 1 and 500
      or coalesce(item->>'date','') !~ '^\d{4}-\d{2}-\d{2}$'
      or coalesce(item->>'time','') !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'
      or coalesce(item->>'payment','') not in ('cash','debt')
      or coalesce(item->>'status','') not in ('confirmed','delivered','cancelled')
      or jsonb_typeof(item->'lines') is distinct from 'array'
      or jsonb_array_length(item->'lines') not between 1 and 40
      or jsonb_typeof(item->'reminders') is distinct from 'array'
      or jsonb_array_length(item->'reminders') not between 1 and 6
     then raise exception 'invalid: required booking fields' using errcode='22023'; end if;
   if exists(select 1 from jsonb_array_elements_text(item->'reminders') x where x !~ '^\d+$' or x::int not between 0 and 10080)
      or (select count(distinct x) from jsonb_array_elements_text(item->'reminders') x)<>jsonb_array_length(item->'reminders')
     then raise exception 'invalid: booking reminders' using errcode='22023'; end if;
   arrival_at:=((item->>'date')||' '||(item->>'time'))::timestamp at time zone 'Asia/Baghdad';
   customer_id:=(item->>'customerId')::uuid;
   if not exists(select 1 from app.customers where id=customer_id and shop_id=p.shop_id) then
     raise exception 'missing_reference: customer' using errcode='23503'; end if;
   for line in select value from jsonb_array_elements(item->'lines') loop
      if coalesce((line->>'qty')::numeric,0)<=0 or coalesce((line->>'price')::numeric,0)<=0 or char_length(btrim(coalesce(line->>'name',''))) not between 1 and 200
      or not exists(select 1 from app.products where id=(line->>'productId')::uuid and shop_id=p.shop_id) then
        raise exception 'invalid: booking product, quantity or price' using errcode='22023'; end if;
   end loop;
   item:=item-'stockError'-'rejectedAt';
   rejected:=rejected-booking_id::text;
   if item->>'status'='confirmed' then
     shortage:=app.booking_shortage(p.shop_id,booking_id,item->'lines');
     if shortage is not null then
       -- Reply to this device only. No audit, customer debt, reminder or team message for a refused booking.
       rejected:=rejected||jsonb_build_object(booking_id::text,
         (case when is_new then item||jsonb_build_object('status','conflict') else old.payload end)
         ||jsonb_build_object('pending',false,'rejectedAt',stamp,
             'stockError',case when is_new then 'لم يتأكد الحجز · ' else 'لم يُعتمد التعديل وبقي الحجز السابق · ' end||shortage));
       continue;
     end if;
   end if;
   item:=item||jsonb_build_object('pending',false,'actor',p.full_name);
   insert into app.bookings(id,shop_id,payload,updated_at,actor,arrival,status)
   values(booking_id,p.shop_id,item,stamp,p.id,arrival_at,item->>'status')
   on conflict(id) do update set payload=excluded.payload,updated_at=excluded.updated_at,actor=excluded.actor,arrival=excluded.arrival,status=excluded.status
   returning * into b;
   kind:=case when is_new then 'created' when b.status='delivered' then 'delivered' when b.status='cancelled' then 'cancelled' else 'updated' end;
   perform app.booking_event(b,kind,case kind when 'created' then 'حجز جديد' when 'delivered' then 'تم تسليم الحجز' when 'cancelled' then 'أُلغي الحجز' else 'تعديل حجز' end);
   insert into app.audit_log(shop_id,actor,tbl,row_id,op,changes,action_at,label,actor_name)
   values(p.shop_id,p.id,'bookings',booking_id,case when is_new then 'insert' else 'update' end,'{}',to_timestamp(stamp::double precision/1000),item->>'name',p.full_name);
 end loop;
 perform app.booking_due(p.shop_id);
 return coalesce((select jsonb_agg(payload order by arrival,id) from app.bookings where shop_id=p.shop_id and not (rejected ? id::text)),'[]'::jsonb)
     ||coalesce((select jsonb_agg(value) from jsonb_each(rejected)),'[]'::jsonb);
end $$;
revoke all on function public.api_bookings_sync(jsonb) from public,anon;
grant execute on function public.api_bookings_sync(jsonb) to authenticated;

-- Extend the existing chat without breaking older clients. Booking links are visible only to staff allowed to see bookings.
create or replace function public.api_chat_read(p_peer uuid default null, p_before timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; can_book boolean; can_stock boolean; shop_name text;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 can_stock:='products.view'=any(app.effective_permissions(p.role,p.permissions));
 select name into shop_name from app.shops where id=p.shop_id;
 if p_peer is not null and not exists(select 1 from app.profiles where id=p_peer and shop_id=p.shop_id) then raise exception 'permission_denied' using errcode='42501'; end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id',m.id,'sender',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then 'system' else m.sender::text end,
    'name',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then shop_name else pr.full_name end,
    'stock_product_id',coalesce(m.stock_product_id::text,''),'body',m.body,
    'at',to_char(m.at at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),'cursor',m.at,'booking_id',m.booking_id,'booking_kind',m.booking_kind) order by m.at,m.id) from
    (select * from app.team_messages where shop_id=p.shop_id and (p_before is null or at<p_before)
      and (booking_id is null or can_book) and (stock_product_id is null or can_stock)
      and ((p_peer is null and recipient is null) or (p_peer is not null and ((sender=p.id and recipient=p_peer) or (sender=p_peer and recipient=p.id))))
      order by at desc,id desc limit 100) m left join app.profiles pr on pr.id=m.sender),'[]'::jsonb);
end $$;
create or replace function public.api_chat_inbox(p_after timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; result jsonb; settings jsonb; edge timestamptz; can_book boolean; can_stock boolean; shop_name text;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 can_stock:='products.view'=any(app.effective_permissions(p.role,p.permissions));
 select name,jsonb_build_object('stock_limit',stock_limit,'stock_revision',stock_revision)
   into shop_name,settings from app.shops where id=p.shop_id;
 if p_after is null then return settings||jsonb_build_object('cursor',clock_timestamp(),'items','[]'::jsonb); end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'sender',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then 'system' else m.sender::text end,
    'name',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then shop_name else pr.full_name end,
    'stock_product_id',coalesce(m.stock_product_id::text,''),'group',m.recipient is null,
    'booking_id',m.booking_id,'booking_kind',m.booking_kind,'summary',case when m.booking_id is not null or m.stock_product_id is not null then m.body else '' end) order by m.at,m.id),'[]'::jsonb),max(m.at)
 into result,edge from
 (select * from app.team_messages where shop_id=p.shop_id and (sender<>p.id or booking_id is not null or stock_product_id is not null)
  and (booking_id is null or can_book) and (stock_product_id is null or can_stock) and (recipient is null or recipient=p.id) and at>p_after order by at,id limit 100) m left join app.profiles pr on pr.id=m.sender;
 return settings||jsonb_build_object('cursor',coalesce(edge,p_after),'items',result);
end $$;
-- The same event appears once under the bell and once in team chat. The activity list
-- reuses existing product and booking navigation without inventing edits to either record.
create or replace function app.record_system_notice() returns trigger
language plpgsql security definer set search_path='' as $$
begin
 insert into app.audit_log(shop_id,tbl,row_id,op,changes,action_at,label,actor_name)
 select new.shop_id,case when new.stock_product_id is not null then 'stock_alert' else 'booking_reminder' end,
    coalesce(new.stock_product_id,new.booking_id),'insert','{}',new.at,new.body,s.name
 from app.shops s where s.id=new.shop_id;
 return new;
end $$;
revoke all on function app.record_system_notice() from public,anon,authenticated;
create or replace trigger team_system_notice after insert on app.team_messages
 for each row when (new.stock_product_id is not null or new.booking_kind like 'reminder:%')
 execute function app.record_system_notice();

create or replace function app.activity_page(p app.profiles, p_before bigint) returns jsonb
language plpgsql stable set search_path = '' as $$
declare perms text[];
begin
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) ||
      case when a.tbl in ('stock_alert','booking_reminder') then
        jsonb_build_object('table',case when a.tbl='stock_alert' then 'products' else 'bookings' end,
          'row_id',a.row_id::text,'headline',a.actor_name,'detail',a.label)
      else app.activity_summary(a::app.audit_log,perms,coalesce(nullif(btrim(a.actor_name),''),nullif(btrim(pr.full_name),''),'النظام')) end order by a.id desc)
    from (select * from app.audit_log where shop_id=p.shop_id and (p_before is null or id<p_before)
      and case tbl when 'stock_alert' then 'products.view'=any(perms)
      when 'booking_reminder' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'products' then 'products.view'=any(perms)
      when 'customers' then 'customers.view'=any(perms)
      when 'trucks' then 'trucks.view'=any(perms)
      when 'transactions' then (case when label is null then p.role='manager' when label='بيع' then 'sales.view'=any(perms) else ('purchases.view'=any(perms) or 'trucks.view'=any(perms)) end)
      when 'payments' then 'payments.view'=any(perms)
      when 'bookings' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor and pr.shop_id=p.shop_id),'[]'::jsonb);
end $$;

revoke all on function app.activity_page(app.profiles,bigint) from public,anon,authenticated;

commit;
