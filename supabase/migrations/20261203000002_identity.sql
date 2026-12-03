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
