-- Transactional journal tests. No existing profile, customer or transaction is used.
begin;
do $test$
declare
  p app.profiles;
  shop uuid := gen_random_uuid();
  cid uuid := gen_random_uuid();
  tid uuid := gen_random_uuid();
  prod uuid := gen_random_uuid();
  sale uuid := gen_random_uuid();
  pay uuid := gen_random_uuid();
  rows jsonb;
  r jsonb;
  last_id bigint;
begin
  p.shop_id:=shop;
  p.role:='manager';
  p.permissions:='{}';
  insert into app.shops(id,name) values(shop,'ava_activity_test_rollback');
  insert into app.customers(id,shop_id,name,updated_at) values(cid,shop,'أحمد',1000);
  insert into app.products(id,shop_id,name,unit,updated_at) values(prod,shop,'ماء','كرتون',1100);
  insert into app.trucks(id,shop_id,truck_no,arrived_on,updated_at) values(tid,shop,'12',current_date,1200);
  update app.trucks set other_costs=25000, extra='{"expenses":[{"description":"تفويل سيارة","amount":25000,"deleted":false}]}',updated_at=1300 where id=tid;
  insert into app.transactions(id,shop_id,type,product_id,qty,price,date,truck_id,updated_at)
    values(gen_random_uuid(),shop,'buy',prod,100,7654,current_date,tid,1400);
  insert into app.transactions(id,shop_id,type,product_id,qty,price,date,customer_id,receipt_no,paid_amount,updated_at)
    values(sale,shop,'sell',prod,20,5000,current_date,cid,'A-23',55000,1500);
  update app.transactions set deleted=true,updated_at=1600 where id=sale;
  insert into app.payments(id,shop_id,customer_id,amount,kind,date,updated_at)
    values(pay,shop,cid,15000,'payment',current_date,1700);
  update app.payments set amount=32000,updated_at=1800 where id=pay;
  update app.payments set amount=42000,updated_at=1900 where id=pay;
  update app.audit_log set actor_name='باكر' where shop_id=shop;
  rows:=app.activity_page(p,null);
  if jsonb_array_length(rows)<>10 then raise exception 'unexpected row count'; end if;
  if (rows#>>'{0,headline}') not like '%باكر%أحمد%' or (rows#>>'{0,detail}') not like '%42,000%32,000%'
      or (rows#>>'{1,detail}') not like '%32,000%15,000%' or (rows#>>'{2,detail}') not like '%15,000%'
      or (rows#>>'{0,row_id}')::uuid<>pay then raise exception 'payment history %',rows->0; end if;
  r:=rows->3;
  if r->>'op'<>'delete' or (r->>'row_id')::uuid<>sale or r->>'headline' not like 'حذف باكر%أحمد%'
     or r->>'detail' not like '%20%ماء%100,000%45,000%A-23%' then raise exception 'deleted sale %',r; end if;
  if rows#>>'{6,detail}' not like '%تفويل سيارة%25,000%' or rows#>>'{5,detail}' not like '%7,654%' then
    raise exception 'finance details % %',rows->6,rows->5;
  end if;
  last_id:=(rows#>>'{3,id}')::bigint;
  if jsonb_array_length(app.activity_page(p,last_id))<>6 then raise exception 'cursor'; end if;
  p.role:='supervisor';
  p.permissions:=array['trucks.view'];
  rows:=app.activity_page(p,null);
  if jsonb_array_length(rows)<>4 or rows::text like '%7,654%' or rows::text like '%تفويل%' or rows::text like '%أحمد%'
     or rows::text like '%25,000%' then raise exception 'restricted data leaked'; end if;
  p.shop_id:=gen_random_uuid();
  if app.activity_page(p,null)<>'[]' then raise exception 'shop isolation failed'; end if;
  if has_function_privilege('authenticated','app.activity_page(app.profiles,bigint)','execute')
     or has_function_privilege('anon','public.api_activity_feed(bigint)','execute')
     or not has_function_privilege('authenticated','public.api_activity_feed(bigint)','execute') then
      raise exception 'unexpected grants';
  end if;
end $test$;
rollback;
select 'PASS' as activity, not exists(select 1 from app.shops where name='ava_activity_test_rollback') as rolled_back;
