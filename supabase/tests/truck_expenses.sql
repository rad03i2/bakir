-- Run as database owner after the migration. No production rows are edited.
begin;
do $test$
declare
  shop uuid := gen_random_uuid();
  tid uuid := gen_random_uuid();
  other_tid uuid := gen_random_uuid();
  author_id uuid := gen_random_uuid();
  perms text[] := array['trucks.create','trucks.view','trucks.edit','finance.view'];
  base jsonb := jsonb_build_object('id',tid,'truck_no','TEST','arrived_on',current_date,'freight_cost',75,'other_costs',50,'updated_at',10);
  fuel jsonb := jsonb_build_object('id',gen_random_uuid(),'description','تفويل سيارة','amount',25,'updated_at',30,'deleted',false);
  repair jsonb := jsonb_build_object('id',gen_random_uuid(),'description','صيانة','amount',20,'updated_at',20,'deleted',false);
  a jsonb;
  b jsonb;
  r jsonb;
begin
  insert into app.shops(id,name) values(shop,'truck_expense_rollback_test');
  perform app.apply_change('trucks',base,shop,author_id,perms,null,1000);
  perform app.apply_change('trucks',base||jsonb_build_object('id',other_tid),shop,author_id,perms,null,1000);
  a := base || jsonb_build_object('updated_at',30,'truck_no','NEW','extra',jsonb_build_object('expenses',jsonb_build_array(fuel)));
  b := base || jsonb_build_object('updated_at',20,'extra',jsonb_build_object('expenses',jsonb_build_array(repair)));
  perform app.apply_change('trucks',a,shop,author_id,perms,null,1000);
  perform app.apply_change('trucks',b,shop,author_id,perms,null,1000);
  perform app.apply_change('trucks',b,shop,author_id,perms,null,1000);
  select to_jsonb(t) into strict r from app.trucks t where id=tid;
  if r->>'truck_no' <> 'NEW' or (r->>'other_costs')::numeric <> 95 or jsonb_array_length(r#>'{extra,expenses}') <> 3
     or (r->>'freight_cost')::numeric <> 75 or (select other_costs from app.trucks where id=other_tid) <> 50 then
    raise exception 'concurrent additions, isolation or replay failed';
  end if;
  perform app.apply_change('trucks',base||'{"updated_at":60,"extra":{"closed_on":"2026-12-23"}}',shop,author_id,perms,null,1000);
  perform app.apply_change('trucks',a||'{"updated_at":70,"other_costs":0}',shop,author_id,array['trucks.view','trucks.edit'],null,1000);
  select to_jsonb(t) into strict r from app.trucks t where id=tid;
  if (r->>'other_costs')::numeric <> 95 or jsonb_array_length(r#>'{extra,expenses}') <> 3 then
    raise exception 'old client or masked update erased expenses';
  end if;
  a := base || jsonb_build_object('updated_at',80,'extra',jsonb_build_object('expenses',jsonb_build_array(
    fuel||'{"updated_at":80,"deleted":true}',repair||'{"updated_at":80,"amount":32.25}')));
  perform app.apply_change('trucks',a,shop,author_id,perms,null,1000);
  perform app.apply_change('trucks',b||'{"updated_at":90}',shop,author_id,perms,null,1000);
  if (select other_costs from app.trucks where id=tid) <> 82.25 then raise exception 'edit or removal failed'; end if;
  begin
    perform app.apply_change('trucks',jsonb_set(a,'{extra,expenses,0,amount}','-1'),shop,author_id,perms,null,1000);
    raise exception 'accepted invalid amount';
  exception when sqlstate '22023' then null; end;
  begin
    perform app.apply_change('trucks',jsonb_set(a,'{extra,expenses,1,description}','"  "'),shop,author_id,perms,null,1000);
    raise exception 'accepted empty description';
  exception when sqlstate '22023' then null; end;
  if ((r - 'shop_id' - 'server_ts') #- '{extra,expenses}' || '{"freight_cost":null,"other_costs":null}'::jsonb) #> '{extra,expenses}' is not null
     or position('#- ''{extra,expenses}''' in pg_get_functiondef('public.api_sync_pull(timestamptz,int)'::regprocedure))=0 then
    raise exception 'unmasked expense list';
  end if;
end $test$;
rollback;
select 'PASS' as truck_expenses, not exists(select 1 from app.shops where name='truck_expense_rollback_test') as rolled_back;
