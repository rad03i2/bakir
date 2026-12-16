-- ============================================================================
-- المخزن (Makhzan) — سكربت التحقق من الخلفية (Supabase)
--
-- يشغَّل في محرر SQL (أو psql) بعد الملفات الخمسة. يُنشئ مستخدمين ومحلات تجريبية داخل معاملة فرعية
-- ثم يتراجع عن كل شيء في النهاية (لا يبقى أي أثر في بياناتك)، ويعيد جدول نتائج:
--   n | ok | test | detail     (الصف 0 = الملخص). المطلوب: كل الصفوف ok = true.
-- يعمل على Supabase الحقيقي وعلى PostgreSQL المحلي (مع tests/local_stub.sql).
-- ============================================================================

create or replace function pg_temp.r(p_ok boolean, p_name text, p_detail text default null) returns jsonb
language sql as $$
  select jsonb_build_object('ok', coalesce(p_ok, false), 'test', p_name, 'detail', p_detail)
$$;

-- تسجيل الدخول كمستخدم: يضبط JWT والدور authenticated (محلياً داخل المعاملة)
create or replace function pg_temp.login(p_uid uuid) returns void language plpgsql as $$
begin
  perform set_config('request.jwt.claims', json_build_object('sub', p_uid, 'role', 'authenticated')::text, true);
  execute 'set local role authenticated';
end $$;

create or replace function pg_temp.login_anon() returns void language plpgsql as $$
begin
  perform set_config('request.jwt.claims', json_build_object('role', 'anon')::text, true);
  execute 'set local role anon';
end $$;

create or replace function pg_temp.admin() returns void language plpgsql as $$
begin
  execute 'reset role';
  perform set_config('request.jwt.claims', '', true);
end $$;

-- ينفّذ جملة ويعيد 'ok' أو رمز الخطأ SQLSTATE (لاختبار الرفض المتوقع)
create or replace function pg_temp.try(p_sql text) returns text language plpgsql as $$
begin
  execute p_sql;
  return 'ok';
exception when others then
  return sqlstate;
end $$;

create or replace function pg_temp.makhzan_verify() returns table (n int, ok boolean, test text, detail text)
language plpgsql as $$
declare
  v_res   jsonb := '[]'::jsonb;
  v_step  text := 'setup';
  now_ms  bigint := (extract(epoch from clock_timestamp()) * 1000)::bigint;

  m uuid := gen_random_uuid();     -- مدير المحل أ
  s1 uuid := gen_random_uuid();    -- كاشير
  s2 uuid := gen_random_uuid();    -- مشاهد
  s3 uuid := gen_random_uuid();    -- أمين مخزن بلا finance.view
  o uuid := gen_random_uuid();     -- مدير محل آخر ب
  np uuid := gen_random_uuid();    -- حساب بلا ملف تعريف
  m2 uuid := gen_random_uuid();    -- مدير ثانٍ ينشئه المالك (ليس مالكاً)
  shop_a uuid;
  shop_b uuid;
  em text; eo text;

  p1 uuid := gen_random_uuid();  p2 uuid := gen_random_uuid();
  c1 uuid := gen_random_uuid();  c2 uuid := gen_random_uuid();  c3 uuid := gen_random_uuid();
  tr1 uuid := gen_random_uuid();
  b1 uuid := gen_random_uuid();  b2 uuid := gen_random_uuid();
  sl1 uuid := gen_random_uuid(); sl2 uuid := gen_random_uuid(); sl3 uuid := gen_random_uuid(); sl4 uuid := gen_random_uuid();
  pay1 uuid := gen_random_uuid(); pay2 uuid := gen_random_uuid(); ch1 uuid := gen_random_uuid(); dsc1 uuid := gen_random_uuid();
  dev_a uuid := gen_random_uuid(); dev_b uuid := gen_random_uuid(); dev_o uuid := gen_random_uuid();

  j jsonb; j2 jsonb; k jsonb; arr jsonb; row_ jsonb;
  v_since timestamptz; v_loops int; v_ids text[]; v_cnt int; v_state text;
  v_txt text; v_num numeric; v_bool boolean;
  v_rows jsonb;
  v_msg_id uuid;
  v_all int := cardinality(app.all_permissions());
begin
  begin
    -- ======================================================================
    v_step := 'إنشاء المستخدمين والمحلات';
    -- ======================================================================
    em := 'verify-m-' || m || '@example.invalid';
    eo := 'verify-o-' || o || '@example.invalid';
    insert into auth.users (id, email, aud, role, email_confirmed_at) values
      (m,  em, 'authenticated', 'authenticated', now()),
      (s1, 'verify-s1-' || s1 || '@example.invalid', 'authenticated', 'authenticated', now()),
      (s2, 'verify-s2-' || s2 || '@example.invalid', 'authenticated', 'authenticated', now()),
      (s3, 'verify-s3-' || s3 || '@example.invalid', 'authenticated', 'authenticated', now()),
      (o,  eo, 'authenticated', 'authenticated', now()),
      (np, 'verify-np-' || np || '@example.invalid', 'authenticated', 'authenticated', now()),
      (m2, 'verify-m2-' || m2 || '@example.invalid', 'authenticated', 'authenticated', now());

    j := app.bootstrap_first_manager(em, 'محل الاختبار', 'مدير الاختبار');
    shop_a := (j ->> 'shop_id')::uuid;
    v_res := v_res || pg_temp.r(j ->> 'status' = 'created' and j ->> 'role' = 'manager', 'bootstrap: إنشاء أول مدير ومحل', j::text);
    j := app.bootstrap_first_manager(em, 'اسم آخر', 'x');
    v_res := v_res || pg_temp.r(j ->> 'status' = 'already_exists' and (j ->> 'shop_id')::uuid = shop_a, 'bootstrap: إعادة التشغيل آمنة (لا محل مكرر)');
    j := app.bootstrap_first_manager(eo, 'محل آخر', 'مدير آخر');
    shop_b := (j ->> 'shop_id')::uuid;

    perform public.svc_create_profile(s1, shop_a, 'كاشير', 'supervisor',
      array['sales.create', 'customers.create', 'customers.edit', 'payments.create', 'reminders.send'], '', 'cashier', m);
    perform public.svc_create_profile(s2, shop_a, 'مشاهد', 'supervisor', array['products.view', 'sales.view'], '', 'viewer', m);
    perform public.svc_create_profile(s3, shop_a, 'أمين مخزن', 'supervisor',
      array['products.edit', 'purchases.create', 'trucks.create', 'trucks.edit'], '', 'warehouse', m);

    -- ======================================================================
    v_step := 'الصلاحيات: الأمان الأساسي';
    -- ======================================================================
    v_res := v_res || pg_temp.r(
      not has_schema_privilege('anon', 'app', 'usage') and not has_schema_privilege('authenticated', 'app', 'usage'),
      'أمان: لا وصول لمخطط app لـ anon/authenticated');
    v_res := v_res || pg_temp.r(
      not has_table_privilege('authenticated', 'app.customers', 'select')
      and not has_table_privilege('anon', 'app.transactions', 'select')
      and not has_table_privilege('authenticated', 'app.profiles', 'select'),
      'أمان: لا صلاحية مباشرة على الجداول');
    v_res := v_res || pg_temp.r(
      (select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
        where n.nspname = 'app' and c.relkind = 'r' and not c.relrowsecurity) = 0,
      'أمان: RLS مفعّل على كل جداول app');
    v_res := v_res || pg_temp.r(
      (select count(*) from pg_class c join pg_namespace n on n.oid = c.relnamespace
        where n.nspname = 'public' and c.relkind in ('r', 'v', 'm', 'p')
          and (c.relkind <> 'r' or not c.relrowsecurity)
          and (has_table_privilege('anon', c.oid, 'select') or has_table_privilege('authenticated', c.oid, 'select'))) = 0,
      'أمان: لا جدول/مشهد في public مقروء بلا RLS (لا شيء مكشوف عبر REST)');
    v_res := v_res || pg_temp.r(
      not has_function_privilege('anon', 'public.api_me()', 'execute')
      and has_function_privilege('authenticated', 'public.api_me()', 'execute')
      and not has_function_privilege('authenticated', 'public.svc_get_profile(uuid)', 'execute')
      and not has_function_privilege('anon', 'public.svc_claim_messages(int)', 'execute')
      and has_function_privilege('service_role', 'public.svc_claim_messages(int)', 'execute')
      and has_function_privilege('anon', 'public.api_ping()', 'execute'),
      'أمان: صلاحيات تنفيذ الدوال (api للمسجَّلين، svc للخادم فقط، ping مفتوحة)');

    v_res := v_res || pg_temp.r(
      (select count(*) from pg_proc where pronamespace = 'public'::regnamespace and proname like 'api\_%') = 14
      and (select count(*) from pg_proc where pronamespace = 'public'::regnamespace and proname like 'svc\_%') = 5
      and to_regprocedure('public.rt_can_listen(text)') is not null,
      'اكتمال الدوال: 14 دالة api و5 دوال svc و rt_can_listen');
    perform pg_temp.login_anon();
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_me()') = '42501', 'anon لا يستدعي api_me');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_sync_pull()') = '42501', 'anon لا يستدعي api_sync_pull');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_ping()') = 'ok', 'anon يستدعي api_ping');
    perform pg_temp.login(m);
    v_res := v_res || pg_temp.r(pg_temp.try('select * from app.customers') = '42501', 'المدير لا يقرأ الجداول مباشرة (permission denied)');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.svc_get_profile(gen_random_uuid())') = '42501', 'المدير لا يستدعي دوال svc');
    perform pg_temp.login(np);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_me()') = '42501', 'حساب بلا ملف تعريف مرفوض');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_sync_push(''{}''::jsonb)') = '42501', 'حساب بلا ملف تعريف لا يرفع بيانات');
    perform pg_temp.admin();

    -- ======================================================================
    v_step := 'الهوية والمستخدمون';
    -- ======================================================================
    perform pg_temp.login(m);
    j := public.api_me();
    v_res := v_res || pg_temp.r(
      j #>> '{user,role}' = 'manager' and jsonb_array_length(j #> '{user,effective_permissions}') = v_all,
      'api_me: المدير يملك كل الصلاحيات', j #>> '{user,role}');
    v_res := v_res || pg_temp.r(
      j #>> '{shop,currency_symbol}' = 'د.ع' and j #>> '{shop,currency_code}' = 'IQD' and j #>> '{shop,timezone}' = 'Asia/Baghdad',
      'api_me: العملة د.ع/IQD والمنطقة الزمنية بغداد');
    v_res := v_res || pg_temp.r(j #>> '{shop,name}' = 'محل الاختبار' and (j #>> '{shop,settings,reminders,hour_local}')::int = 9,
      'api_me: اسم المحل والإعدادات الافتراضية');
    v_res := v_res || pg_temp.r(j ? 'server_time' and (j ->> 'server_ms')::bigint > 0 and j #>> '{config,min_client_version}' is not null,
      'api_me: server_time وإعدادات النظام');

    perform pg_temp.login(s1);
    j := public.api_me();
    v_res := v_res || pg_temp.r(
      j #>> '{user,role}' = 'supervisor'
      and (j #> '{user,effective_permissions}') ? 'sales.view'
      and (j #> '{user,effective_permissions}') ? 'products.view'
      and (j #> '{user,effective_permissions}') ? 'customers.view'
      and not (j #> '{user,effective_permissions}') ? 'purchases.view'
      and not (j #> '{user,effective_permissions}') ? 'finance.view',
      'الصلاحيات الضمنية: المبيعات تفرض عرض الأصناف والزبائن ولا تمنح الشراء/المالية', (j #> '{user,effective_permissions}')::text);

    perform pg_temp.login(m);
    j := public.api_register_device(dev_a, 'حاسوب المكتب', 'windows', '0.4.0');
    j2 := public.api_register_device(dev_b, 'هاتف', 'android', '0.4.0');
    v_res := v_res || pg_temp.r(j ->> 'code' = 'A' and j2 ->> 'code' = 'B', 'الأجهزة: رموز A ثم B', j::text || j2::text);
    j := public.api_register_device(dev_a, 'حاسوب المكتب 2', 'windows', '0.4.1');
    v_res := v_res || pg_temp.r(j ->> 'code' = 'A', 'الأجهزة: إعادة التسجيل تبقي نفس الرمز');
    perform pg_temp.login(o);
    v_res := v_res || pg_temp.r(
      pg_temp.try(format('select public.api_register_device(%L::uuid, ''x'', ''android'', ''1'')', dev_a)) = '42501',
      'الأجهزة: لا يمكن الاستيلاء على جهاز محل آخر');
    j := public.api_register_device(dev_o, 'جهاز ب', 'android', '1');
    v_res := v_res || pg_temp.r(j ->> 'code' = 'A', 'الأجهزة: ترقيم الرموز لكل محل على حدة');

    perform pg_temp.login(s1);
    j := public.api_team();
    v_res := v_res || pg_temp.r(jsonb_array_length(j) = 4 and not (j -> 0) ? 'email', 'api_team: أسماء الفريق بلا بيانات حساسة', j::text);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_list_users()') = '42501', 'api_list_users: المشرف مرفوض');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_audit_log()') = '42501', 'api_audit_log: المشرف مرفوض');
    perform pg_temp.login(m);
    j := public.api_list_users();
    v_res := v_res || pg_temp.r(jsonb_array_length(j) = 4 and (j -> 0) ? 'email', 'api_list_users: المدير يرى الجميع بالتفاصيل');
    j := public.api_permission_catalog();
    v_res := v_res || pg_temp.r(jsonb_array_length(j -> 'groups') >= 7 and jsonb_array_length(j -> 'presets') = 5, 'api_permission_catalog');
    j := public.api_list_devices();
    v_res := v_res || pg_temp.r(jsonb_array_length(j) = 2 and j #>> '{0,code}' = 'A' and j #>> '{0,platform}' = 'windows' and j #>> '{0,app_version}' = '0.4.1',
      'api_list_devices: المدير يرى الأجهزة', j::text);
    perform pg_temp.login(s1);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_list_devices()') = '42501', 'api_list_devices: المشرف مرفوض');
    perform pg_temp.login(m);

    -- المالك وحده يدير المستخدمين: مدير ثانٍ ينشئه المالك لا يرى المستخدمين ولا الأجهزة
    j := public.api_me();
    v_res := v_res || pg_temp.r((j #>> '{user,is_owner}')::boolean, 'api_me: المدير الأساسي is_owner = true', j::text);
    perform pg_temp.admin();
    perform public.svc_create_profile(m2, shop_a, 'مدير ثانٍ', 'manager', '{}', '', null, m);
    j := public.svc_get_profile(m2);
    v_res := v_res || pg_temp.r(not (j ->> 'is_owner')::boolean and j ->> 'role' = 'manager', 'svc_get_profile: المدير المُنشأ ليس مالكاً', j::text);
    perform pg_temp.login(m2);
    j := public.api_me();
    v_res := v_res || pg_temp.r(not (j #>> '{user,is_owner}')::boolean and jsonb_array_length(j #> '{user,effective_permissions}') = v_all,
      'api_me: المدير الثاني بكل صلاحيات العمل لكن is_owner = false', j::text);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_list_users()') = '42501', 'api_list_users: المدير غير المالك مرفوض');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_list_devices()') = '42501', 'api_list_devices: المدير غير المالك مرفوض');
    perform pg_temp.admin();
    delete from app.profiles where id = m2;
    perform pg_temp.login(m);

    -- تعديل المحل
    j := public.api_update_shop('{"name":"محل الاختبار 2","phone":"07701234567","currency_symbol":"$","currency_code":"USD"}'::jsonb);
    v_res := v_res || pg_temp.r(j ->> 'name' = 'محل الاختبار 2' and j ->> 'currency_symbol' = 'د.ع' and j ->> 'currency_code' = 'IQD',
      'api_update_shop: الاسم يتغير والعملة ثابتة (محاولة تغييرها تُتجاهل)', j::text);
    v_res := v_res || pg_temp.r(
      pg_temp.try('select public.api_update_shop(''{"reminders":{"hour_local":99}}''::jsonb)') = '22023',
      'api_update_shop: رفض قيمة تذكير غير صالحة');
    v_res := v_res || pg_temp.r(
      pg_temp.try('select public.api_update_shop(''{"timezone":"Mars/Base"}''::jsonb)') = '22023',
      'api_update_shop: رفض منطقة زمنية غير صالحة');
    perform pg_temp.login(s1);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_update_shop(''{"name":"x"}''::jsonb)') = '42501', 'api_update_shop: المشرف بلا settings.edit مرفوض');
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_update_shop(''{"reminders":{"enabled":true}}''::jsonb)') = '42501', 'api_update_shop: التذكير يحتاج reminders.manage');

    -- إدارة الملفات (svc_*)
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"role":"supervisor"}''::jsonb, %L)', m, m)) = '22023',
      'المدير لا يخفض نفسه');
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"active":false}''::jsonb, %L)', m, m)) = '22023',
      'المدير لا يعطّل نفسه');
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"permissions":["sales.fly"]}''::jsonb, %L)', s1, m)) = '22023',
      'رفض صلاحية غير معروفة');
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"permissions":["users.manage"]}''::jsonb, %L)', s1, m)) = '22023',
      'users.manage للمدير فقط');
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"active":false}''::jsonb, %L)', s1, s2)) = '42501',
      'المشرف لا يعدّل المستخدمين');
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"active":false}''::jsonb, %L)', s1, o)) = 'P0002',
      'مدير محل آخر لا يرى ولا يعدّل مستخدمي محلي');
    -- ترقية مشرف إلى مدير ثم خفض الأول
    j := public.svc_update_profile(s2, '{"role":"manager"}'::jsonb, m);
    v_res := v_res || pg_temp.r(j ->> 'role' = 'manager' and jsonb_array_length(j -> 'effective_permissions') = v_all,
      'ترقية مشرف إلى مدير');
    j := public.svc_update_profile(m, '{"role":"supervisor"}'::jsonb, s2);
    v_res := v_res || pg_temp.r(j ->> 'role' = 'supervisor', 'مدير ثانٍ يخفض الأول (يبقى مدير فعّال)');
    v_res := v_res || pg_temp.r(pg_temp.try(format('select public.svc_update_profile(%L, ''{"active":false}''::jsonb, %L)', s2, s2)) = '22023',
      'لا يُترك المحل بلا مدير فعّال');
    j := public.svc_update_profile(m, '{"role":"manager"}'::jsonb, s2);
    j := public.svc_update_profile(s2, '{"role":"supervisor","permissions":["products.view","sales.view"],"preset":"viewer"}'::jsonb, m);
    v_res := v_res || pg_temp.r(j ->> 'role' = 'supervisor' and j ->> 'preset' = 'viewer', 'إعادة المشاهد إلى مشرف');
    -- تعطيل وتفعيل مشرف
    j := public.svc_update_profile(s3, '{"active":false}'::jsonb, m);
    perform pg_temp.login(s3);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_me()') = '42501', 'مشرف معطّل يُرفض فوراً في كل الدوال');
    perform pg_temp.admin();
    j := public.svc_update_profile(s3, '{"active":true}'::jsonb, m);
    perform pg_temp.login(s3);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_me()') = 'ok', 'إعادة التفعيل');
    perform pg_temp.admin();

    -- ======================================================================
    v_step := 'المزامنة: رفع بيانات المدير';
    -- ======================================================================
    perform pg_temp.login(m);
    j := public.api_sync_push(jsonb_build_object(
      'device_id', dev_a,
      'products', jsonb_build_array(
        jsonb_build_object('id', p1, 'name', 'ماء 500 مل', 'unit', 'كرتون', 'per_pallet', 100, 'buy_price', 800, 'sell_price', 1000, 'min_stock', 20, 'updated_at', now_ms),
        jsonb_build_object('id', p2, 'name', 'ماء 1.5 لتر', 'unit', 'كرتون', 'buy_price', 1200, 'sell_price', 1500, 'updated_at', now_ms)),
      'customers', jsonb_build_array(
        jsonb_build_object('id', c1, 'name', 'مطعم الزهراء', 'phone', '0770 123 4567', 'opening_balance', 100000, 'opening_date', '2026-01-01', 'notes', 'زبون قديم', 'updated_at', now_ms),
        jsonb_build_object('id', c2, 'name', 'بقالة النور', 'updated_at', now_ms),
        jsonb_build_object('id', c3, 'name', 'كشك السلام', 'phone', '07801112222', 'reminders_enabled', false, 'updated_at', now_ms)),
      'trucks', jsonb_build_array(
        jsonb_build_object('id', tr1, 'truck_no', 'T-1', 'plate', 'بغداد 12345', 'driver_name', 'علي', 'supplier', 'مصنع النهر',
                           'arrived_on', '2026-02-10', 'arrived_time', '14:30', 'freight_cost', 50000, 'other_costs', 10000, 'updated_at', now_ms)),
      'transactions', jsonb_build_array(
        jsonb_build_object('id', b1, 'type', 'buy', 'product_id', p1, 'qty', 1000, 'price', 800, 'date', '2026-02-10', 'truck_id', tr1, 'party', 'مصنع النهر', 'updated_at', now_ms),
        jsonb_build_object('id', b2, 'type', 'buy', 'product_id', p2, 'qty', 500, 'price', 1200, 'date', '2026-02-10', 'truck_id', tr1, 'updated_at', now_ms),
        jsonb_build_object('id', sl1, 'type', 'sell', 'product_id', p1, 'qty', 10, 'price', 5000, 'date', '2026-02-01', 'customer_id', c1, 'paid_amount', 20000, 'party', 'مطعم الزهراء', 'receipt_no', 'A-0001', 'updated_at', now_ms),
        jsonb_build_object('id', sl2, 'type', 'sell', 'product_id', p1, 'qty', 4, 'price', 25000, 'date', '2026-03-01', 'customer_id', c1, 'updated_at', now_ms),
        jsonb_build_object('id', sl3, 'type', 'sell', 'product_id', p2, 'qty', 2, 'price', 1500, 'date', '2026-03-02', 'updated_at', now_ms)),
      'payments', jsonb_build_array(
        jsonb_build_object('id', ch1, 'customer_id', c1, 'amount', 10000, 'kind', 'charge', 'date', '2026-03-15', 'updated_at', now_ms),
        jsonb_build_object('id', pay1, 'customer_id', c1, 'amount', 90000, 'kind', 'payment', 'method', 'transfer', 'date', '2026-04-01', 'receipt_no', 'A-0002', 'updated_at', now_ms),
        jsonb_build_object('id', dsc1, 'customer_id', c1, 'amount', 5000, 'kind', 'discount', 'date', '2026-04-02', 'updated_at', now_ms))
    ));
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'rejected') = 0
      and (j #>> '{applied,products}')::int = 2 and (j #>> '{applied,customers}')::int = 3 and (j #>> '{applied,trucks}')::int = 1
      and (j #>> '{applied,transactions}')::int = 5 and (j #>> '{applied,payments}')::int = 3,
      'push: رفع بيانات كاملة (أصناف، زبائن، شاحنة، حركات، دفعات)', j::text);

    j := public.api_sync_push(jsonb_build_object(
      'products', jsonb_build_array(jsonb_build_object('id', p1, 'name', 'ماء 500 مل', 'updated_at', now_ms))));
    v_res := v_res || pg_temp.r((j #>> '{skipped,products}')::int = 1 and (j #>> '{applied,products}')::int = 0, 'push: إعادة إرسال نفس الإصدار تُتخطّى (idempotent)', j::text);

    -- الأحدث يفوز
    j := public.api_sync_push(jsonb_build_object('products', jsonb_build_array(
      jsonb_build_object('id', p1, 'name', 'ماء 500 مل (قديم)', 'updated_at', now_ms - 5000))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select name from app.products where id = p1) = 'ماء 500 مل' and (j #>> '{skipped,products}')::int = 1,
      'LWW: تعديل أقدم لا يغلب الأحدث');
    perform pg_temp.login(m);
    j := public.api_sync_push(jsonb_build_object('products', jsonb_build_array(
      jsonb_build_object('id', p1, 'name', 'ماء 500 مل (جديد)', 'buy_price', 810, 'sell_price', 1000, 'updated_at', now_ms + 5000))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select name from app.products where id = p1) = 'ماء 500 مل (جديد)' and (j #>> '{applied,products}')::int = 1,
      'LWW: تعديل أحدث يغلب');
    perform pg_temp.login(m);
    -- تعديل جزئي: الحقول الغائبة تبقى كما هي
    j := public.api_sync_push(jsonb_build_object('products', jsonb_build_array(
      jsonb_build_object('id', p1, 'sell_price', 1100, 'updated_at', now_ms + 6000))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select (sell_price = 1100 and buy_price = 810 and name = 'ماء 500 مل (جديد)' and per_pallet = 100) from app.products where id = p1),
      'push: التعديل الجزئي يُبقي الحقول الغائبة', j::text);
    perform pg_temp.login(m);
    -- ساعة مستقبلية تُقصّ
    j := public.api_sync_push(jsonb_build_object('products', jsonb_build_array(
      jsonb_build_object('id', p2, 'name', 'ماء 1.5 لتر', 'updated_at', now_ms + 86400000::bigint * 365))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select updated_at from app.products where id = p2) <= (extract(epoch from clock_timestamp()) * 1000)::bigint + 650000,
      'push: updated_at المستقبلي يُقصّ إلى +10 دقائق');
    perform pg_temp.login(m);
    -- تفريغ حقل يقبل null
    j := public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', sl1, 'type', 'sell', 'product_id', p1, 'qty', 10, 'price', 5000, 'date', '2026-02-01', 'customer_id', c1, 'paid_amount', null, 'updated_at', now_ms + 7000))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r((select paid_amount is null from app.transactions where id = sl1), 'push: null صريح يفرّغ الحقل القابل للفراغ (paid_amount)');
    perform pg_temp.login(m);
    j := public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', sl1, 'type', 'sell', 'product_id', p1, 'qty', 10, 'price', 5000, 'date', '2026-02-01', 'customer_id', c1, 'paid_amount', 20000, 'updated_at', now_ms + 8000))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r((select paid_amount = 20000 from app.transactions where id = sl1), 'push: إعادة المبلغ المدفوع');
    perform pg_temp.login(m);

    -- رفض سجل واحد لا يوقف البقية
    j := public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', gen_random_uuid(), 'qty', 1, 'price', 1, 'date', '2026-03-03', 'updated_at', now_ms),
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', -5, 'price', 1, 'date', '2026-03-03', 'updated_at', now_ms),
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1000, 'date', 'not-a-date', 'updated_at', now_ms),
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1000, 'paid_amount', 500, 'date', '2026-03-03', 'updated_at', now_ms),
      jsonb_build_object('id', gen_random_uuid(), 'type', 'buy', 'product_id', p1, 'qty', 1, 'price', 1000, 'customer_id', c1, 'date', '2026-03-03', 'updated_at', now_ms),
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1000, 'paid_amount', 5000, 'customer_id', c1, 'date', '2026-03-03', 'updated_at', now_ms),
      jsonb_build_object('type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1, 'date', '2026-03-03', 'updated_at', now_ms),
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1000, 'date', '2026-03-03'),
      jsonb_build_object('id', sl4, 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1100, 'date', '2026-03-03', 'updated_at', now_ms))));
    v_res := v_res || pg_temp.r(
      (j #>> '{applied,transactions}')::int = 1 and jsonb_array_length(j -> 'rejected') = 8
      and j #>> '{rejected,0,code}' = 'missing_reference' and j #>> '{rejected,1,code}' = 'invalid' and j #>> '{rejected,2,code}' = 'invalid'
      and j #>> '{rejected,3,code}' = 'invalid' and j #>> '{rejected,4,code}' = 'invalid' and j #>> '{rejected,5,code}' = 'invalid'
      and j #>> '{rejected,6,code}' = 'invalid' and j #>> '{rejected,7,code}' = 'invalid',
      'push: 8 سجلات سيئة (مرجع ناقص، كمية سالبة، تاريخ، مدفوع بلا زبون، زبون في شراء، مدفوع أكبر من الإجمالي، بلا id، بلا updated_at) والتاسع سليم يُقبل', j::text);

    j := public.api_sync_push(jsonb_build_object('customers', jsonb_build_array(
      jsonb_build_object('id', gen_random_uuid(), 'name', 'دين بلا تاريخ', 'opening_balance', 5000, 'updated_at', now_ms))));
    v_res := v_res || pg_temp.r(j #>> '{rejected,0,code}' = 'invalid', 'push: دين سابق بلا تاريخ مرفوض', j::text);

    -- حد عدد الصفوف
    v_res := v_res || pg_temp.r(
      pg_temp.try(format('select public.api_sync_push(jsonb_build_object(''products'', (select jsonb_agg(jsonb_build_object(''id'', gen_random_uuid(), ''name'', ''x'', ''updated_at'', %s)) from generate_series(1, 501))))', now_ms)) = '22023',
      'push: أكثر من 500 سجل مرفوض');

    -- نوع الحركة لا يتغير
    j := public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', sl3, 'type', 'buy', 'product_id', p2, 'qty', 2, 'price', 1500, 'date', '2026-03-02', 'updated_at', now_ms + 9000))));
    v_res := v_res || pg_temp.r(j #>> '{rejected,0,code}' = 'invalid', 'push: تغيير نوع الحركة مرفوض', j::text);

    -- نسب الجهاز
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r((select device_id = dev_a from app.transactions where id = sl2), 'push: device_id من الظرف يُسجَّل في الحركة');
    perform pg_temp.login(m);

    -- ======================================================================
    v_step := 'المزامنة: السحب والصفحات';
    -- ======================================================================
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(
      not (j ->> 'has_more')::boolean and jsonb_array_length(j -> 'products') = 2 and jsonb_array_length(j -> 'customers') = 3
      and jsonb_array_length(j -> 'trucks') = 1 and jsonb_array_length(j -> 'transactions') = 6 and jsonb_array_length(j -> 'payments') = 3
      and j ->> 'next_since' is null and (j ->> 'server_time') is not null,
      'pull: سحب كامل للمدير', (select string_agg(key || '=' || coalesce(jsonb_array_length(value)::text, 'x'), ' ') from jsonb_each(j) where jsonb_typeof(value) = 'array'));
    row_ := (select e from jsonb_array_elements(j -> 'transactions') e where e ->> 'id' = sl1::text);
    v_res := v_res || pg_temp.r(
      not row_ ? 'shop_id' and not row_ ? 'server_ts' and row_ ? 'created_at' and row_ ->> 'paid_amount' = '20000' and row_ ->> 'receipt_no' = 'A-0001'
      and row_ ->> 'type' = 'sell' and row_ ->> 'date' = '2026-02-01',
      'pull: شكل الصف (snake_case، بلا shop_id/server_ts، أرقام وتواريخ صحيحة)', row_::text);
    row_ := (select e from jsonb_array_elements(j -> 'products') e where e ->> 'id' = p1::text);
    v_res := v_res || pg_temp.r((row_ ->> 'buy_price')::numeric = 810 and (row_ ->> 'sell_price')::numeric = 1100, 'pull: المدير يرى أسعار الشراء');
    row_ := (select e from jsonb_array_elements(j -> 'trucks') e where true limit 1);
    v_res := v_res || pg_temp.r((row_ ->> 'freight_cost')::numeric = 50000 and row_ ->> 'arrived_time' = '14:30', 'pull: المدير يرى تكاليف الشاحنة');

    -- ترقيم الصفحات بحد صغير
    v_since := null; v_loops := 0; v_ids := '{}';
    loop
      j := public.api_sync_pull(v_since, 2);
      v_loops := v_loops + 1;
      select v_ids || coalesce(array_agg(t.k || ':' || (e ->> 'id')), '{}') into v_ids
        from (select 'products' k, value e from jsonb_array_elements(j -> 'products')
              union all select 'customers', value from jsonb_array_elements(j -> 'customers')
              union all select 'trucks', value from jsonb_array_elements(j -> 'trucks')
              union all select 'transactions', value from jsonb_array_elements(j -> 'transactions')
              union all select 'payments', value from jsonb_array_elements(j -> 'payments')) t;
      exit when not (j ->> 'has_more')::boolean or v_loops > 50;
      v_since := (j ->> 'next_since')::timestamptz;
    end loop;
    select count(distinct x) into v_cnt from unnest(v_ids) x;
    v_res := v_res || pg_temp.r(v_cnt = 15 and v_loops between 3 and 50, 'pull: الترقيم بحد 2 يجمع كل الصفوف (15) بلا نقص', 'rows=' || v_cnt || ' loops=' || v_loops);

    -- سحب تزايدي
    j := public.api_sync_pull(null, 1000);
    v_since := (j ->> 'server_time')::timestamptz;
    j2 := public.api_sync_push(jsonb_build_object('customers', jsonb_build_array(
      jsonb_build_object('id', c2, 'name', 'بقالة النور', 'phone', '07901234567', 'updated_at', now_ms + 10000))));
    j := public.api_sync_pull(v_since, 1000);
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'customers') = 1 and jsonb_array_length(j -> 'products') = 0 and jsonb_array_length(j -> 'transactions') = 0,
      'pull: السحب التزايدي يعيد المتغيّر فقط');

    -- ======================================================================
    v_step := 'حذف ناعم واستعادة';
    -- ======================================================================
    j := public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', sl4, 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1100, 'date', '2026-03-03', 'deleted', true, 'updated_at', now_ms + 11000))));
    j2 := public.api_sync_pull(v_since, 1000);
    v_res := v_res || pg_temp.r(
      (j #>> '{applied,transactions}')::int = 1
      and (select bool_or((e ->> 'deleted')::boolean) from jsonb_array_elements(j2 -> 'transactions') e where e ->> 'id' = sl4::text),
      'الحذف الناعم ينتشر كسجل deleted=true');
    j := public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', sl4, 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1100, 'date', '2026-03-03', 'deleted', false, 'updated_at', now_ms + 12000))));
    v_res := v_res || pg_temp.r((j #>> '{applied,transactions}')::int = 1, 'الاستعادة (deleted=false) تُقبل');
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select count(*) from app.audit_log where shop_id = shop_a and tbl = 'transactions' and row_id = sl4 and op in ('delete', 'restore')) = 2,
      'سجل التدقيق يسجّل الحذف والاستعادة');
    perform pg_temp.login(m);
    j := public.api_audit_log(50, null);
    v_res := v_res || pg_temp.r(jsonb_array_length(j) > 0 and (j -> 0) ? 'actor_name' and (j -> 0) ? 'changes', 'api_audit_log للمدير');

    -- ======================================================================
    v_step := 'الصلاحيات في المزامنة';
    -- ======================================================================
    -- الكاشير
    perform pg_temp.login(s1);
    j := public.api_sync_push(jsonb_build_object('device_id', dev_b,
      'transactions', jsonb_build_array(
        jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1000, 'date', '2026-03-05', 'updated_at', now_ms + 13000),
        jsonb_build_object('id', gen_random_uuid(), 'type', 'buy', 'product_id', p1, 'qty', 1, 'price', 700, 'date', '2026-03-05', 'updated_at', now_ms + 13000),
        jsonb_build_object('id', sl4, 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1100, 'date', '2026-03-03', 'deleted', true, 'updated_at', now_ms + 14000),
        jsonb_build_object('id', sl3, 'type', 'sell', 'product_id', p2, 'qty', 3, 'price', 1500, 'date', '2026-03-02', 'updated_at', now_ms + 14000)),
      'products', jsonb_build_array(jsonb_build_object('id', p1, 'name', 'تخريب', 'updated_at', now_ms + 14000)),
      'payments', jsonb_build_array(
        jsonb_build_object('id', pay2, 'customer_id', c1, 'amount', 10000, 'kind', 'payment', 'date', '2026-04-10', 'updated_at', now_ms + 14000),
        jsonb_build_object('id', pay1, 'customer_id', c1, 'amount', 1, 'kind', 'payment', 'date', '2026-04-01', 'updated_at', now_ms + 14000)),
      'customers', jsonb_build_array(jsonb_build_object('id', c3, 'name', 'كشك السلام', 'reminders_enabled', false, 'notes', 'عدّله الكاشير', 'updated_at', now_ms + 14000)),
      'trucks', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'arrived_on', '2026-03-05', 'updated_at', now_ms + 14000))));
    v_res := v_res || pg_temp.r(
      (j #>> '{applied,transactions}')::int = 1 and (j #>> '{applied,payments}')::int = 1 and (j #>> '{applied,customers}')::int = 1
      and jsonb_array_length(j -> 'rejected') = 6
      and not exists (select 1 from jsonb_array_elements(j -> 'rejected') e where e ->> 'code' <> 'permission_denied'),
      'الكاشير: يبيع ويسدّد ويعدّل زبوناً؛ وشراء/حذف بيع/تعديل بيع/تعديل صنف/تعديل دفعة/شاحنة كلها permission_denied', j::text);
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'products') = 2 and jsonb_array_length(j -> 'customers') = 3 and jsonb_array_length(j -> 'trucks') = 0
      and jsonb_array_length(j -> 'payments') >= 3,
      'الكاشير يرى الأصناف والزبائن والدفعات ولا يرى الشاحنات');
    v_res := v_res || pg_temp.r(
      (select bool_and(e -> 'buy_price' = 'null'::jsonb) from jsonb_array_elements(j -> 'products') e)
      and (select bool_and(e -> 'price' = 'null'::jsonb) from jsonb_array_elements(j -> 'transactions') e where e ->> 'type' = 'buy')
      and (select bool_and((e ->> 'price') is not null and e -> 'price' <> 'null'::jsonb) from jsonb_array_elements(j -> 'transactions') e where e ->> 'type' = 'sell'),
      'الإخفاء: بلا finance.view تُخفى أسعار الشراء، وأسعار البيع ظاهرة');
    row_ := public.api_stats();
    v_res := v_res || pg_temp.r(row_ #> '{tables}' ? 'customers' and not (row_ #> '{tables}') ? 'trucks' and row_ -> 'debts' is not null, 'api_stats: يعرض ما يحق للكاشير فقط');

    -- المشاهد (sales.view + products.view)
    perform pg_temp.login(s2);
    j := public.api_sync_push(jsonb_build_object(
      'products', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'name', 'x', 'updated_at', now_ms)),
      'transactions', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1, 'date', '2026-03-05', 'updated_at', now_ms)),
      'customers', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'name', 'x', 'updated_at', now_ms)),
      'outbound_messages', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'kind', 'reminder', 'updated_at', now_ms))));
    v_res := v_res || pg_temp.r(jsonb_array_length(j -> 'rejected') = 4 and (j #>> '{applied,products}')::int = 0, 'المشاهد: كل محاولات الكتابة مرفوضة', j::text);
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'products') = 2 and jsonb_array_length(j -> 'trucks') = 0 and jsonb_array_length(j -> 'outbound_messages') = 0,
      'المشاهد: يرى الأصناف (ضمنياً) ولا يرى الشاحنات ولا التذكيرات');

    -- أمين المخزن بلا finance.view
    perform pg_temp.login(s3);
    j := public.api_sync_push(jsonb_build_object(
      'products', jsonb_build_array(jsonb_build_object('id', p1, 'name', 'ماء 500 مل (جديد)', 'buy_price', 1, 'sell_price', 1100, 'min_stock', 30, 'updated_at', now_ms + 15000)),
      'trucks', jsonb_build_array(jsonb_build_object('id', tr1, 'truck_no', 'T-1', 'arrived_on', '2026-02-10', 'freight_cost', 1, 'other_costs', 1, 'driver_name', 'علي حسن', 'updated_at', now_ms + 15000)),
      'transactions', jsonb_build_array(
        jsonb_build_object('id', b1, 'type', 'buy', 'product_id', p1, 'qty', 1000, 'price', 1, 'date', '2026-02-10', 'truck_id', tr1, 'updated_at', now_ms + 15000),
        jsonb_build_object('id', gen_random_uuid(), 'type', 'buy', 'product_id', p2, 'qty', 10, 'price', 0, 'date', '2026-02-11', 'truck_id', tr1, 'updated_at', now_ms + 15000),
        jsonb_build_object('id', gen_random_uuid(), 'type', 'buy', 'product_id', p2, 'qty', 5, 'price', 0, 'date', '2026-02-12', 'updated_at', now_ms + 15000),
        jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p2, 'qty', 1, 'price', 1500, 'date', '2026-02-12', 'updated_at', now_ms + 15000))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select buy_price = 810 and min_stock = 30 from app.products where id = p1)
      and (select freight_cost = 50000 and other_costs = 10000 and driver_name = 'علي حسن' from app.trucks where id = tr1)
      and (select price = 800 from app.transactions where id = b1)
      and (j #>> '{applied,transactions}')::int = 3 and jsonb_array_length(j -> 'rejected') = 1 and j #>> '{rejected,0,code}' = 'permission_denied',
      'بلا finance.view: التعديل يغيّر الحقول العادية ولا يغيّر أسعار الشراء ولا تكاليف الشاحنة؛ والبيع مرفوض', j::text);
    perform pg_temp.login(s3);
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'trucks') = 1 and (j #> '{trucks,0}') -> 'freight_cost' = 'null'::jsonb and (j #> '{trucks,0}') -> 'other_costs' = 'null'::jsonb
      and jsonb_array_length(j -> 'customers') = 0 and jsonb_array_length(j -> 'payments') = 0,
      'أمين المخزن يرى الشاحنات بلا تكاليف ولا يرى الزبائن/الدفعات');

    -- ======================================================================
    v_step := 'عزل المحلات';
    -- ======================================================================
    perform pg_temp.login(o);
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'products') = 0 and jsonb_array_length(j -> 'customers') = 0 and jsonb_array_length(j -> 'transactions') = 0
      and jsonb_array_length(j -> 'payments') = 0 and jsonb_array_length(j -> 'trucks') = 0,
      'العزل: مدير محل آخر لا يرى أي بيانات');
    j := public.api_sync_push(jsonb_build_object(
      'products', jsonb_build_array(jsonb_build_object('id', p1, 'name', 'سرقة', 'updated_at', now_ms + 99999)),
      'transactions', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p1, 'qty', 1, 'price', 1, 'date', '2026-03-05', 'updated_at', now_ms)),
      'payments', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'customer_id', c1, 'amount', 1, 'date', '2026-03-05', 'updated_at', now_ms))));
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'rejected') = 3 and j #>> '{rejected,0,code}' = 'permission_denied' and j #>> '{rejected,1,code}' = 'missing_reference'
      and j #>> '{rejected,2,code}' = 'missing_reference' and (select name from app.products where id = p1) = 'ماء 500 مل (جديد)',
      'العزل: لا كتابة على سجل محل آخر ولا ربط بسجلاته (id_conflict / مرجع ناقص)', j::text);
    perform pg_temp.login(o);
    j := public.api_sync_push(jsonb_build_object(
      'products', jsonb_build_array(jsonb_build_object('id', gen_random_uuid(), 'name', 'صنف ب', 'updated_at', now_ms))));
    v_res := v_res || pg_temp.r((j #>> '{applied,products}')::int = 1, 'العزل: المحل ب يعمل باستقلال');
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(jsonb_array_length(j -> 'products') = 1, 'العزل: المحل ب يرى صنفه فقط');
    perform pg_temp.login(m);
    j := public.api_sync_pull(null, 1000);
    v_res := v_res || pg_temp.r(jsonb_array_length(j -> 'products') = 2, 'العزل: المحل أ لا يرى صنف ب');


    -- ======================================================================
    v_step := 'ديون الزبائن';
    -- ======================================================================
    perform pg_temp.login(m);
    -- الحالة: دين سابق 100000 (2026-01-01) + بيع آجل متبقٍ 30000 (2026-02-01) + زيادة 10000 (2026-03-15)
    -- تسديد 90000 + خصم 5000 → الرصيد 45000 وأقدم دين غير مسدَّد 2026-01-01.
    -- (نحذف مؤقتاً تسديد الكاشير pay2 = 10000 لنفحص الحالة الأولى)
    perform public.api_sync_push(jsonb_build_object('payments', jsonb_build_array(
      jsonb_build_object('id', pay2, 'customer_id', c1, 'amount', 10000, 'kind', 'payment', 'date', '2026-04-10', 'deleted', true, 'updated_at', now_ms + 16000))));
    j := public.api_customer_balances(date '2026-05-01');
    row_ := (select e from jsonb_array_elements(j -> 'customers') e where e ->> 'customer_id' = c1::text);
    v_res := v_res || pg_temp.r(
      (row_ ->> 'balance')::numeric = 45000 and row_ ->> 'oldest_unpaid_date' = '2026-01-01' and (row_ ->> 'overdue_days')::int = 120
      and (row_ ->> 'total_sales')::numeric = 150000 and (row_ ->> 'total_paid')::numeric = 210000
      and (row_ ->> 'total_discounts')::numeric = 5000 and row_ ->> 'last_sale_date' = '2026-03-01' and row_ ->> 'last_payment_date' = '2026-04-01',
      'الديون: الرصيد وأقدم دين وأيام التأخير والإحصاءات (FIFO)', row_::text);
    v_res := v_res || pg_temp.r(
      (select (e ->> 'balance')::numeric from jsonb_array_elements(j -> 'customers') e where e ->> 'customer_id' = c2::text) = 0
      and (select e ->> 'oldest_unpaid_date' from jsonb_array_elements(j -> 'customers') e where e ->> 'customer_id' = c2::text) is null,
      'الديون: زبون بلا حركات رصيده صفر');
    -- استعادة تسديد الكاشير: يصبح الرصيد 35000 وأقدم دين 2026-02-01 (الاستهلاك من الأقدم أولاً)
    perform public.api_sync_push(jsonb_build_object('payments', jsonb_build_array(
      jsonb_build_object('id', pay2, 'customer_id', c1, 'amount', 10000, 'kind', 'payment', 'date', '2026-04-10', 'deleted', false, 'updated_at', now_ms + 17000))));
    row_ := (select e from jsonb_array_elements((public.api_customer_balances(date '2026-05-01')) -> 'customers') e where e ->> 'customer_id' = c1::text);
    v_res := v_res || pg_temp.r(
      (row_ ->> 'balance')::numeric = 35000 and row_ ->> 'oldest_unpaid_date' = '2026-02-01' and (row_ ->> 'overdue_days')::int = 89
      and (row_ ->> 'total_paid')::numeric = 220000 and row_ ->> 'last_payment_date' = '2026-04-10',
      'الديون: تسديد جديد يحرّك أقدم دين (الاستهلاك من الأقدم أولاً)', row_::text);
    -- مهلة السداد 30 يوماً
    perform public.api_sync_push(jsonb_build_object('customers', jsonb_build_array(
      jsonb_build_object('id', c1, 'name', 'مطعم الزهراء', 'phone', '0770 123 4567', 'opening_balance', 100000, 'opening_date', '2026-01-01',
                         'payment_term_days', 30, 'notes', 'زبون قديم', 'updated_at', now_ms + 20000))));
    row_ := (select e from jsonb_array_elements((public.api_customer_balances(date '2026-05-01')) -> 'customers') e where e ->> 'customer_id' = c1::text);
    v_res := v_res || pg_temp.r((row_ ->> 'overdue_days')::int = 59, 'الديون: مهلة السداد تُطرح من أيام التأخير', row_::text);
    row_ := (select e from jsonb_array_elements((public.api_customer_balances(date '2026-02-10')) -> 'customers') e where e ->> 'customer_id' = c1::text);
    v_res := v_res || pg_temp.r((row_ ->> 'overdue_days')::int = 0 and (row_ ->> 'balance')::numeric > 0, 'الديون: قبل انتهاء المهلة لا تأخير');
    perform pg_temp.login(s3);
    v_res := v_res || pg_temp.r(pg_temp.try('select public.api_customer_balances()') = '42501', 'الديون: أمين المخزن لا يرى الأرصدة');

    -- ======================================================================
    v_step := 'رقم واتساب ورمز الجهاز';
    -- ======================================================================
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      app.normalize_phone('0770 123 4567') = '9647701234567'
      and app.normalize_phone('+964 770 123 4567') = '9647701234567'
      and app.normalize_phone('00964-770-1234567') = '9647701234567'
      and app.normalize_phone('7701234567') = '9647701234567'
      and app.normalize_phone('٠٧٧٠١٢٣٤٥٦٧') = '9647701234567'
      and app.normalize_phone('+964 0770 123 4567') = '9647701234567'
      and app.normalize_phone('123') = '' and app.normalize_phone(null) = '' and app.normalize_phone('') = ''
      and app.normalize_phone('+44 7911 123456') = '447911123456',
      'normalize_phone: صيغ العراق والدولي والأرقام العربية');
    v_res := v_res || pg_temp.r(
      app.device_code(0) = 'A' and app.device_code(25) = 'Z' and app.device_code(26) = 'AA' and app.device_code(27) = 'AB'
      and app.device_code(51) = 'AZ' and app.device_code(52) = 'BA' and app.device_code(701) = 'ZZ' and app.device_code(702) = 'AAA',
      'device_code: A..Z ثم AA..');

    -- ======================================================================
    v_step := 'التذكيرات';
    -- ======================================================================
    perform pg_temp.login(m);
    j := public.api_update_shop('{"reminders":{"enabled":true,"min_days":7,"repeat_every_days":7,"min_balance":1}}'::jsonb);
    v_res := v_res || pg_temp.r((j #>> '{settings,reminders,enabled}')::boolean and (j #>> '{settings,reminders,min_days}')::int = 7, 'إعداد التذكيرات');
    perform public.api_sync_push(jsonb_build_object(
      'customers', jsonb_build_array(
        jsonb_build_object('id', c1, 'name', 'مطعم الزهراء', 'phone', '0770 123 4567', 'opening_balance', 100000, 'opening_date', '2026-01-01', 'payment_term_days', 0, 'updated_at', now_ms + 21000)),
      'transactions', jsonb_build_array(
        jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p2, 'qty', 10, 'price', 1500, 'date', '2026-02-01', 'customer_id', c2, 'paid_amount', 0, 'updated_at', now_ms + 21000),
        jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p2, 'qty', 10, 'price', 1500, 'date', '2026-02-01', 'customer_id', c3, 'paid_amount', 0, 'updated_at', now_ms + 21000))));
    j := public.api_generate_reminders_now();
    -- c1 (35000) وc2 (15000 ولها رقم) يُذكَّران؛ c3 معطّل التذكير
    v_res := v_res || pg_temp.r((j ->> 'created')::int = 2, 'التذكيرات: توليد تذكيرين (الزبون المعطّل لا يُذكَّر)', j::text);
    j := public.api_generate_reminders_now();
    v_res := v_res || pg_temp.r((j ->> 'created')::int = 0, 'التذكيرات: لا تكرار ما دام تذكير معلّق');
    j := public.api_sync_pull(null, 1000);
    row_ := (select e from jsonb_array_elements(j -> 'outbound_messages') e where e ->> 'customer_id' = c1::text);
    v_res := v_res || pg_temp.r(
      jsonb_array_length(j -> 'outbound_messages') = 2 and row_ ->> 'status' = 'queued' and row_ ->> 'mode' = 'manual'
      and row_ ->> 'phone_wa' = '9647701234567' and row_ ->> 'body' like '%مطعم الزهراء%' and row_ ->> 'body' like '%35,000%'
      and row_ ->> 'body' like '%د.ع%' and row_ ->> 'body' like '%محل الاختبار 2%' and row_ ->> 'kind' = 'reminder',
      'التذكيرات: نص الرسالة والرقم والحالة', row_ ->> 'body');
    perform pg_temp.login(s1);
    j := public.api_sync_pull(null, 1000);
    v_msg_id := (select (e ->> 'id')::uuid from jsonb_array_elements(j -> 'outbound_messages') e where e ->> 'customer_id' = c1::text);
    v_res := v_res || pg_temp.r(v_msg_id is not null, 'التذكيرات: الكاشير يرى الطابور');
    j := public.api_sync_push(jsonb_build_object('outbound_messages', jsonb_build_array(
      jsonb_build_object('id', v_msg_id, 'kind', 'reminder', 'status', 'sent', 'sent_at', now(), 'customer_id', c1, 'updated_at', now_ms + 30000))));
    v_res := v_res || pg_temp.r((j #>> '{applied,outbound_messages}')::int = 1, 'التذكيرات: تسجيل الإرسال من التطبيق', j::text);
    j := public.api_sync_push(jsonb_build_object('outbound_messages', jsonb_build_array(
      jsonb_build_object('id', gen_random_uuid(), 'kind', 'receipt', 'status', 'sent', 'customer_id', c1, 'phone_wa', '9647701234567', 'body', 'وصل A-0002',
                         'ref_type', 'payment', 'ref_id', pay1, 'sent_at', now(), 'updated_at', now_ms + 30000))));
    v_res := v_res || pg_temp.r((j #>> '{applied,outbound_messages}')::int = 1, 'الوصولات: تسجيل وصل مرسل', j::text);
    perform pg_temp.login(m);
    j := public.api_generate_reminders_now();
    v_res := v_res || pg_temp.r((j ->> 'created')::int = 0, 'التذكيرات: فترة التكرار تمنع التذكير مجدداً');
    j := public.api_generate_reminders_now(true);
    v_res := v_res || pg_temp.r((j ->> 'created')::int = 1, 'التذكيرات: تجاهل فترة التكرار عند الطلب', j::text);
    perform public.api_sync_push(jsonb_build_object('payments', jsonb_build_array(
      jsonb_build_object('id', gen_random_uuid(), 'customer_id', c1, 'amount', 35000, 'kind', 'payment', 'date', '2026-05-02', 'updated_at', now_ms + 40000))));
    j := public.api_generate_reminders_now(true);
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      (select count(*) from app.outbound_messages where customer_id = c1 and kind = 'reminder' and status = 'cancelled') = 1
      and (select count(*) from app.outbound_messages where customer_id = c1 and kind = 'reminder' and status = 'queued') = 0,
      'التذكيرات: تسديد الدين يلغي التذكير المعلّق');

    -- المهمة الدورية (ما يستدعيه pg_cron كل ساعة)
    update app.outbound_messages set status = 'cancelled' where shop_id = shop_a and status = 'queued';
    perform pg_temp.login(m);
    perform public.api_update_shop('{"reminders":{"hour_local":0}}'::jsonb);
    perform pg_temp.admin();
    perform app.run_reminder_tick();
    v_res := v_res || pg_temp.r(
      (select count(*) from app.outbound_messages where shop_id = shop_a and kind = 'reminder' and status = 'queued' and customer_id = c2) = 1
      and (select settings -> 'reminders' ->> 'last_run_on' from app.shops where id = shop_a) = (now() at time zone 'Asia/Baghdad')::date::text
      and (select settings from app.shops where id = shop_b) = '{}'::jsonb,
      'run_reminder_tick: يولّد طابور المحل المفعّل مرة يومياً ولا يلمس المحلات الأخرى');
    update app.outbound_messages set status = 'cancelled' where shop_id = shop_a and status = 'queued';
    perform app.run_reminder_tick();
    v_res := v_res || pg_temp.r(
      (select count(*) from app.outbound_messages where shop_id = shop_a and kind = 'reminder' and status = 'queued') = 0,
      'run_reminder_tick: لا يعمل مرتين في اليوم');

    -- ======================================================================
    v_step := 'الإرسال التلقائي (دوال الخادم)';
    -- ======================================================================
    perform pg_temp.login(m);
    perform public.api_update_shop('{"reminders":{"auto_send":true}}'::jsonb);
    j := public.api_generate_reminders_now(true);
    v_res := v_res || pg_temp.r((j ->> 'created')::int = 1, 'الإرسال التلقائي: توليد رسالة بنمط auto', j::text);
    perform pg_temp.admin();
    k := public.svc_claim_messages(10);
    v_msg_id := (k -> 0 ->> 'id')::uuid;
    v_res := v_res || pg_temp.r(
      jsonb_array_length(k) = 1 and k -> 0 ->> 'phone_wa' = '9647901234567' and k #>> '{0,extra,vars,name}' = 'بقالة النور'
      and k #>> '{0,currency}' = 'د.ع' and (k #>> '{0,attempts}')::int = 1
      and (select status from app.outbound_messages where id = v_msg_id) = 'sending',
      'svc_claim_messages: يحجز الرسالة (sending) ويعيد ما يلزم للإرسال', k::text);
    v_res := v_res || pg_temp.r(jsonb_array_length(public.svc_claim_messages(10)) = 0, 'svc_claim_messages: لا يحجز المحجوز مرتين');
    v_txt := public.svc_finish_message(v_msg_id, false, null, 'boom');
    v_res := v_res || pg_temp.r(v_txt = 'queued'
      and (select scheduled_for > now() and error = 'boom' from app.outbound_messages where id = v_msg_id),
      'svc_finish_message: الفشل يعيد الرسالة للطابور بعد 30 دقيقة');
    v_res := v_res || pg_temp.r(public.svc_finish_message(v_msg_id, true, 'x', null) is null, 'svc_finish_message: لا يُنهي رسالة ليست في sending');
    v_res := v_res || pg_temp.r(jsonb_array_length(public.svc_claim_messages(10)) = 0, 'svc_claim_messages: لا يحجز رسالة لم يحن موعدها');
    update app.outbound_messages set scheduled_for = now() where id = v_msg_id;
    k := public.svc_claim_messages(10);
    v_res := v_res || pg_temp.r(jsonb_array_length(k) = 1 and (k #>> '{0,attempts}')::int = 2, 'svc_claim_messages: المحاولة الثانية');
    v_txt := public.svc_finish_message(v_msg_id, false, null, 'boom2');
    update app.outbound_messages set scheduled_for = now() where id = v_msg_id;
    k := public.svc_claim_messages(10);
    v_txt := public.svc_finish_message(v_msg_id, false, null, 'boom3');
    v_res := v_res || pg_temp.r(v_txt = 'failed' and (select attempts = 3 and status = 'failed' from app.outbound_messages where id = v_msg_id),
      'svc_finish_message: بعد 3 محاولات فاشلة الحالة failed');
    perform pg_temp.login(m);
    j := public.api_generate_reminders_now(true);
    perform pg_temp.admin();
    k := public.svc_claim_messages(10);
    v_msg_id := (k -> 0 ->> 'id')::uuid;
    v_txt := public.svc_finish_message(v_msg_id, true, 'wamid.TEST', null);
    v_res := v_res || pg_temp.r(
      v_txt = 'sent' and (select sent_at is not null and provider_message_id = 'wamid.TEST' and error is null from app.outbound_messages where id = v_msg_id),
      'svc_finish_message: النجاح يسجّل sent ومعرّف الرسالة');
    -- إنقاذ رسالة علقت في sending
    perform pg_temp.login(m);
    j := public.api_generate_reminders_now(true);
    perform pg_temp.admin();
    k := public.svc_claim_messages(10);
    v_msg_id := (k -> 0 ->> 'id')::uuid;
    alter table app.outbound_messages disable trigger touch_outbound_messages;
    update app.outbound_messages set server_ts = now() - interval '20 minutes' where id = v_msg_id;
    alter table app.outbound_messages enable trigger touch_outbound_messages;
    k := public.svc_claim_messages(10);
    v_res := v_res || pg_temp.r(jsonb_array_length(k) = 1 and (k #>> '{0,attempts}')::int = 2, 'svc_claim_messages: تُنقَذ الرسالة العالقة في sending أكثر من 15 دقيقة');
    -- بعد انتهاء التذكير الآلي نعيد الوضع اليدوي
    update app.outbound_messages set status = 'cancelled' where shop_id = shop_a and status in ('queued', 'sending');

    -- ======================================================================
    v_step := 'الإحصاءات والبصمات';
    -- ======================================================================
    perform pg_temp.login(m);
    j := public.api_stats();
    perform pg_temp.admin();
    v_res := v_res || pg_temp.r(
      j #>> '{tables,products,checksum}' = (select md5(coalesce(string_agg(id::text || ':' || updated_at::text || ':' || case when deleted then 't' else 'f' end, ',' order by id), '')) from app.products where shop_id = shop_a)
      and j #>> '{tables,customers,checksum}' = (select md5(coalesce(string_agg(id::text || ':' || updated_at::text || ':' || case when deleted then 't' else 'f' end, ',' order by id), '')) from app.customers where shop_id = shop_a)
      and j #>> '{tables,transactions,checksum}' = (select md5(coalesce(string_agg(id::text || ':' || updated_at::text || ':' || case when deleted then 't' else 'f' end, ',' order by id), '')) from app.transactions where shop_id = shop_a)
      and j #>> '{tables,payments,checksum}' = (select md5(coalesce(string_agg(id::text || ':' || updated_at::text || ':' || case when deleted then 't' else 'f' end, ',' order by id), '')) from app.payments where shop_id = shop_a),
      'api_stats: البصمات تطابق الصيغة id:updated_at:t|f مرتبة بالمعرّف', (j #> '{tables,products}')::text);
    v_res := v_res || pg_temp.r(
      (j #>> '{tables,products,active}')::int = 2 and (j #>> '{tables,customers,total}')::int = 3 and (j ->> 'negative_stock_products')::int = 0
      and (j #>> '{debts,customers_with_debt}')::int >= 1 and (j #>> '{debts,receivable}')::numeric >= 15000 and (j ->> 'queued_reminders') is not null,
      'api_stats: العدّادات والديون والمخزون السالب', j::text);
    perform pg_temp.login(m);
    perform public.api_sync_push(jsonb_build_object('transactions', jsonb_build_array(
      jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p2, 'qty', 100000, 'price', 1500, 'date', '2026-06-01', 'updated_at', now_ms + 50000))));
    j := public.api_stats();
    v_res := v_res || pg_temp.r((j ->> 'negative_stock_products')::int = 1, 'api_stats: يكشف الصنف ذا المخزون السالب');

    raise exception using errcode = 'P9999', message = 'rollback';
  exception
    when sqlstate 'P9999' then
      null;
    when others then
      v_res := v_res || pg_temp.r(false, 'خطأ غير متوقع أثناء: ' || v_step, sqlstate || ' — ' || sqlerrm);
  end;

  return query
    select 0,
           (select bool_and((e ->> 'ok')::boolean) from jsonb_array_elements(v_res) e),
           'الملخص: ' || (select count(*) filter (where (e ->> 'ok')::boolean) from jsonb_array_elements(v_res) e)
             || ' نجح، ' || (select count(*) filter (where not (e ->> 'ok')::boolean) from jsonb_array_elements(v_res) e) || ' فشل',
           null::text
    union all
    select (x.ord)::int, (x.v ->> 'ok')::boolean, x.v ->> 'test', x.v ->> 'detail'
      from jsonb_array_elements(v_res) with ordinality x(v, ord);
end $$;

select * from pg_temp.makhzan_verify() order by n;
