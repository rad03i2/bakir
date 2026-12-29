-- Isolated, non-login test identity and shop. Never commit any fixtures.
begin;
set local lock_timeout='3s';
do $test$
declare
 sid uuid:=gen_random_uuid(); uid uuid:=gen_random_uuid(); pid uuid:=gen_random_uuid();
 cid uuid:=gen_random_uuid(); bid uuid:=gen_random_uuid(); second_id uuid:=gen_random_uuid();
 stamp bigint:=app.now_ms()-5000; checkpoint timestamptz:=clock_timestamp();
 item jsonb; part jsonb; reply jsonb; entry jsonb; messages jsonb; booking app.bookings;
begin
 insert into auth.users(id) values(uid);
 insert into app.shops(id,name) values(sid,'ava_stock_test_rollback');
 insert into app.profiles(id,shop_id,role,full_name) values(uid,sid,'manager','test manager');
 perform set_config('request.jwt.claim.sub',uid::text,true);
 perform set_config('request.jwt.claims',jsonb_build_object('sub',uid)::text,true);
 insert into app.products(id,shop_id,name,min_stock,updated_at) values(pid,sid,'ماء',3,stamp);
 insert into app.customers(id,shop_id,name,updated_at) values(cid,sid,'test customer',stamp);
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'buy',pid,13,100,current_date,stamp);
 set constraints all immediate;
 if exists(select 1 from app.team_messages where shop_id=sid) then raise exception 'unexpected healthy stock alert'; end if;
 if public.api_chat_inbox()->>'stock_limit' is distinct from '10' then raise exception 'default 10'; end if;
 begin
   perform public.api_set_stock_limit(17);
   raise exception 'invalid stock setting accepted';
 exception when invalid_parameter_value then null;
 end;
 part:=jsonb_build_object('productId',pid,'qty',5,'price',100,'name','ماء');
 item:=jsonb_build_object('id',bid,'customerId',cid,'name','test customer','phone','07700000000',
    'date',to_char(current_date+10,'YYYY-MM-DD'),'time','12:00','location','test location','payment','cash',
    'status','confirmed','reminders','[0,60]'::jsonb,'updatedAt',stamp,'lines',jsonb_build_array(part));
 reply:=public.api_bookings_sync(jsonb_build_array(jsonb_set(item,'{lines,0,qty}','15')));
 if reply->0->>'status' is distinct from 'conflict' or exists(select 1 from app.bookings where id=bid)
    then raise exception '15 of 13 accepted'; end if;
 reply:=public.api_bookings_sync(jsonb_build_array(item));
 if reply->0->>'status' is distinct from 'confirmed' then raise exception 'first booking'; end if;
 reply:=public.api_bookings_sync(jsonb_build_array(item||jsonb_build_object('id',second_id,
    'lines',jsonb_build_array(part,part||'{"qty":4}'::jsonb))));
 if not exists(select 1 from jsonb_array_elements(reply) x where x->>'status'='conflict'
     and x->>'stockError' like '%8' and (x->>'rejectedAt')::bigint=stamp)
    then raise exception '5+4 exceeds 8'; end if;
 reply:=public.api_bookings_sync(jsonb_build_array(item||jsonb_build_object('id',second_id,
    'lines',jsonb_build_array(part,part||'{"qty":3}'::jsonb))));
 if (select count(*) from app.bookings where shop_id=sid and status='confirmed')<>2 then raise exception 'exact boundary'; end if;
 reply:=public.api_bookings_sync(jsonb_build_array(jsonb_set(item,'{lines,0,qty}','6')||jsonb_build_object('updatedAt',stamp+1)));
 if not exists(select 1 from jsonb_array_elements(reply) x where x->>'id'=bid::text and
    (x->>'rejectedAt')::bigint=stamp+1 and x#>>'{lines,0,qty}'='5') then raise exception 'preserve original'; end if;
 reply:=public.api_bookings_sync(jsonb_build_array(item||jsonb_build_object('updatedAt',stamp+2)));
 if (select updated_at from app.bookings where id=bid)<>stamp+2 then raise exception 'editing own booking'; end if;
 reply:=public.api_bookings_sync(jsonb_build_array(jsonb_set(item,'{lines,0,qty}','13')||jsonb_build_object('updatedAt',stamp+3),
    item||jsonb_build_object('id',second_id,'status','cancelled','updatedAt',stamp+3)));
 select * into strict booking from app.bookings where id=bid;
 if booking.payload#>>'{lines,0,qty}' is distinct from '13' then raise exception 'cancel releases stock'; end if;
 if (select count(*) from app.transactions where shop_id=sid)<>1 or exists(select 1 from app.payments where shop_id=sid) then
   raise exception 'changed accounting'; end if;
 perform app.booking_event(booking,'reminder:60','تذكير بالحجز');
 perform app.booking_event(booking,'reminder:60','تذكير بالحجز');
 set constraints all deferred;
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'sell',pid,13,120,current_date,stamp),(gen_random_uuid(),sid,'buy',pid,3,100,current_date,stamp);
 set constraints all immediate;
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'sell',pid,1,120,current_date,stamp);
 if (select count(*) from app.team_messages where shop_id=sid and stock_product_id=pid)<>1 then raise exception 'batch/transient duplicate'; end if;
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'sell',pid,2,120,current_date,stamp);
 messages:=public.api_chat_read();
 if (select count(*) from jsonb_array_elements(messages) x where x->>'sender'='system' and x->>'name'='ava_stock_test_rollback')<>3
    then raise exception 'system name or reminder dedup'; end if;
 if not exists(select 1 from jsonb_array_elements(messages) x where x->>'sender'=uid::text and x->>'booking_kind'='created')
    then raise exception 'human attribution'; end if;
 messages:=public.api_chat_inbox(checkpoint)->'items';
 if (select count(*) from jsonb_array_elements(messages) x where x->>'stock_product_id'=pid::text and x->>'sender'='system' and x->>'summary' like '%ماء%')<>2
    then raise exception 'stock notifications'; end if;
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'buy',pid,12,100,current_date,stamp);
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'sell',pid,9,120,current_date,stamp);
 if (select count(*) from app.team_messages where shop_id=sid and stock_kind='low')<>2 then raise exception 'rearm after restock'; end if;
 -- 3 in stock. First restock to 11, then check the default 10 threshold and remote changes.
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'buy',pid,8,100,current_date,stamp);
 insert into app.transactions(id,shop_id,type,product_id,qty,price,date,updated_at)
 values(gen_random_uuid(),sid,'sell',pid,1,120,current_date,stamp);
 if (select count(*) from app.team_messages where shop_id=sid and stock_kind='low')<>3 then raise exception 'default threshold'; end if;
 perform public.api_set_stock_limit(5);
 if (select level from app.stock_alert_state where shop_id=sid and product_id=pid) is distinct from 'ok'
    then raise exception 'lowered limit'; end if;
 perform public.api_set_stock_limit(20);
 perform public.api_set_stock_limit(20);
 if (select count(*) from app.team_messages where shop_id=sid and stock_kind='low')<>4
    or public.api_chat_inbox(checkpoint)->>'stock_limit' is distinct from '20'
    or public.api_chat_inbox()->>'stock_revision' is distinct from '2' then raise exception 'sync changed threshold'; end if;
 messages:=public.api_activity_feed();
 if (select count(*) from jsonb_array_elements(messages) x where x->>'row_id'=pid::text and x->>'table'='products'
    and x->>'headline'='ava_stock_test_rollback')<>5 then raise exception 'bell stock entries'; end if;
 if (select count(*) from jsonb_array_elements(messages) x where x->>'row_id'=bid::text and x->>'table'='bookings'
    and x->>'headline'='ava_stock_test_rollback')<>1 then raise exception 'bell booking entries'; end if;
 update app.profiles set role='supervisor',permissions='{}' where id=uid;
 begin
   perform public.api_set_stock_limit(50);
   raise exception 'supervisor changed setting';
 exception when insufficient_privilege then null;
 end;
 if exists(select 1 from jsonb_array_elements(public.api_chat_read()) x where x->>'sender'='system')
    or exists(select 1 from jsonb_array_elements(public.api_chat_inbox(checkpoint)->'items') x where x->>'sender'='system')
    or exists(select 1 from jsonb_array_elements(public.api_activity_feed()) x where x->>'headline'='ava_stock_test_rollback')
    then raise exception 'permission leak'; end if;
end $test$;
rollback;
select 'PASS 0.9.8 booking, accounting, chat, stock and permissions' as verified;
