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
