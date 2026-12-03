-- اختبار ضغط محلي (ليس للتشغيل على Supabase): 20 ألف حركة + ترقيم مع تعادل تواقيت.
\timing off
\set ON_ERROR_STOP on
create or replace function pg_temp.stress() returns table (what text, value text) language plpgsql as $$
declare
  m uuid := gen_random_uuid(); shop uuid; j jsonb; i int; t0 timestamptz; v_since timestamptz;
  p uuid := gen_random_uuid(); c uuid := gen_random_uuid(); now_ms bigint := (extract(epoch from clock_timestamp())*1000)::bigint;
  v_total int := 0; v_loops int := 0; v_seen text[] := '{}'; v_cnt int;
begin
  insert into auth.users (id, email, aud, role) values (m, 'stress-' || m || '@example.invalid', 'authenticated', 'authenticated');
  shop := (app.bootstrap_first_manager('stress-' || m || '@example.invalid', 'ضغط', 'م') ->> 'shop_id')::uuid;
  execute 'set local role authenticated';
  perform set_config('request.jwt.claims', json_build_object('sub', m, 'role', 'authenticated')::text, true);
  j := public.api_sync_push(jsonb_build_object('products', jsonb_build_array(jsonb_build_object('id', p, 'name', 'ص', 'updated_at', now_ms)),
                                               'customers', jsonb_build_array(jsonb_build_object('id', c, 'name', 'ز', 'updated_at', now_ms))));
  t0 := clock_timestamp();
  for i in 1..40 loop
    j := public.api_sync_push(jsonb_build_object('transactions', (
      select jsonb_agg(jsonb_build_object('id', gen_random_uuid(), 'type', 'sell', 'product_id', p, 'qty', 1 + (g % 5), 'price', 1000,
                                          'date', date '2026-01-01' + (g % 300), 'customer_id', c, 'paid_amount', 500,
                                          'party', 'زبون ' || g, 'updated_at', now_ms + g))
        from generate_series(1, 500) g)));
    v_total := v_total + (j #>> '{applied,transactions}')::int;
  end loop;
  what := 'push 40x500 rows: applied'; value := v_total::text; return next;
  what := 'push total seconds'; value := round(extract(epoch from clock_timestamp() - t0)::numeric, 2)::text; return next;
  what := 'avg ms per push call (500 rows)'; value := round((extract(epoch from clock_timestamp() - t0) * 1000 / 40)::numeric)::text; return next;

  t0 := clock_timestamp(); v_since := null;
  loop
    j := public.api_sync_pull(v_since, 1000);
    v_loops := v_loops + 1;
    select v_seen || array_agg(e ->> 'id') into v_seen from jsonb_array_elements(j -> 'transactions') e;
    exit when not (j ->> 'has_more')::boolean or v_loops > 100;
    v_since := (j ->> 'next_since')::timestamptz;
  end loop;
  select count(distinct x) into v_cnt from unnest(v_seen) x;
  what := 'pull all (limit 1000): loops'; value := v_loops::text; return next;
  what := 'pull all: distinct rows'; value := v_cnt::text; return next;
  what := 'pull total seconds'; value := round(extract(epoch from clock_timestamp() - t0)::numeric, 2)::text; return next;

  -- تعادل التواقيت: كل الصفوف بنفس server_ts تماماً (تجاوز المشغّل)
  execute 'reset role';
  alter table app.transactions disable trigger touch_transactions;
  update app.transactions set server_ts = timestamptz '2030-01-01 00:00:00+00' where shop_id = shop;
  alter table app.transactions enable trigger touch_transactions;
  execute 'set local role authenticated';
  v_seen := '{}'; v_loops := 0; v_since := null;
  loop
    j := public.api_sync_pull(v_since, 1000);
    v_loops := v_loops + 1;
    select v_seen || array_agg(e ->> 'id') into v_seen from jsonb_array_elements(j -> 'transactions') e;
    exit when not (j ->> 'has_more')::boolean or v_loops > 100;
    v_since := (j ->> 'next_since')::timestamptz;
  end loop;
  select count(distinct x) into v_cnt from unnest(v_seen) x;
  what := 'ties: loops (should be 1)'; value := v_loops::text; return next;
  what := 'ties: distinct rows (should be 20000)'; value := v_cnt::text; return next;

  -- تعادل جزئي: نصف الصفوف بتوقيت والنصف الآخر بتوقيت بعده
  execute 'reset role';
  alter table app.transactions disable trigger touch_transactions;
  update app.transactions set server_ts = timestamptz '2030-01-01 00:00:01+00' where shop_id = shop and updated_at % 2 = 0;
  alter table app.transactions enable trigger touch_transactions;
  execute 'set local role authenticated';
  v_seen := '{}'; v_loops := 0; v_since := null;
  loop
    j := public.api_sync_pull(v_since, 700);
    v_loops := v_loops + 1;
    select v_seen || array_agg(e ->> 'id') into v_seen from jsonb_array_elements(j -> 'transactions') e;
    exit when not (j ->> 'has_more')::boolean or v_loops > 100;
    v_since := (j ->> 'next_since')::timestamptz;
  end loop;
  select count(distinct x) into v_cnt from unnest(v_seen) x;
  what := 'two-tie-groups: loops'; value := v_loops::text; return next;
  what := 'two-tie-groups: distinct rows (should be 20000)'; value := v_cnt::text; return next;
  execute 'reset role';
  raise exception using errcode = 'P9999';
exception when sqlstate 'P9999' then
  return;
end $$;
select * from pg_temp.stress();
