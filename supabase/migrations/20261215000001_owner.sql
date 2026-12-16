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
