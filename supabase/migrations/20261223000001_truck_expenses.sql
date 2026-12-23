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
