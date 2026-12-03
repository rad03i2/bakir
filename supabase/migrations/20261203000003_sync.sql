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
