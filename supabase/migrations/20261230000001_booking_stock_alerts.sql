-- 0.9.8. Keep reservations separate from accounting. Serialize both booking and stock
-- decisions per shop and evaluate a sync batch at its final inventory balance.
begin;
alter table app.shops add column if not exists stock_limit integer not null default 10
 check(stock_limit in (5,10,15,20,30,50));
alter table app.shops add column if not exists stock_revision bigint not null default 0;
alter table app.team_messages add column if not exists stock_product_id uuid;
alter table app.team_messages add column if not exists stock_kind text;
do $guard$
begin
 if not exists (select 1 from pg_constraint where conrelid='app.team_messages'::regclass and conname='team_system_sender') then
  alter table app.team_messages add constraint team_system_sender check (
    sender is not null or (recipient is null and
       ((stock_product_id is not null and coalesce(stock_kind,'') in ('low','out'))
         or (booking_id is not null and coalesce(booking_kind,'') like 'reminder:%'))));
 end if;
end $guard$;
alter table app.team_messages alter column sender drop not null;

create table if not exists app.stock_alert_state (
 shop_id uuid not null, product_id uuid not null,
 level text not null check(level in ('ok','low','out')),
 primary key(shop_id,product_id)
);
alter table app.stock_alert_state enable row level security;
revoke all on app.stock_alert_state from public,anon,authenticated;

create or replace function app.booking_shortage(sid uuid, editing uuid, lines jsonb)
returns text language sql stable set search_path='' as $$
 with request as (
  select (l->>'productId')::uuid pid, sum((l->>'qty')::numeric) wanted
  from jsonb_array_elements(lines) l group by 1
 ), reserved as (
  select (l->>'productId')::uuid pid, sum((l->>'qty')::numeric) qty
  from app.bookings b cross join lateral jsonb_array_elements(b.payload->'lines') l
  where b.shop_id=sid and b.status='confirmed' and b.id is distinct from editing group by 1
 ), stock as (
  select t.product_id pid, round(sum(case when t.type='buy' then t.qty else -t.qty end),2) qty
  from app.transactions t join request r on r.pid=t.product_id
  where t.shop_id=sid and not t.deleted group by 1
 ), limits as (
  select p.name, r.wanted, case when p.deleted then 0
    else greatest(0,coalesce(st.qty,0)-coalesce(res.qty,0)) end as available
  from request r join app.products p on p.id=r.pid and p.shop_id=sid
  left join stock st on st.pid=r.pid left join reserved res on res.pid=r.pid
 )
 select 'الكمية المطلوبة من '||name||' هي '||trim_scale(wanted)||' والمتاح للحجز '||trim_scale(available)
 from limits where wanted>available order by name limit 1
$$;
revoke all on function app.booking_shortage(uuid,uuid,jsonb) from public,anon,authenticated;

create or replace function app.refresh_stock_alert(sid uuid, pid uuid) returns void
language plpgsql security definer set search_path='' as $$
declare prod app.products; balance numeric; level_now text; message_body text;
begin
 perform pg_advisory_xact_lock(hashtextextended(sid::text,981));
 select * into prod from app.products where id=pid and shop_id=sid;
 if not found then return; end if;
 select stock_limit into prod.min_stock from app.shops where id=sid;
 select round(sum(case when type='buy' then qty else -qty end),2)
 into balance from app.transactions where shop_id=sid and product_id=pid and not deleted;
 level_now:=case when prod.deleted or balance is null then 'ok'
    when balance<=0 then 'out'
    when prod.min_stock>0 and balance<=prod.min_stock then 'low' else 'ok' end;
 insert into app.stock_alert_state(shop_id,product_id,level) values(sid,pid,level_now)
 on conflict(shop_id,product_id) do update set level=excluded.level
 where app.stock_alert_state.level is distinct from excluded.level;
 if not found or level_now='ok' then return; end if;
 message_body:=case when level_now='out' then 'نفد منتج '||prod.name||' من المخزن'
  else 'اقترب '||prod.name||' من النفاد · المتبقي '||trim_scale(balance)||' '||left(prod.unit,40)
      ||' · حد التنبيه '||trim_scale(prod.min_stock) end;
 insert into app.team_messages(id,shop_id,sender,recipient,body,stock_product_id,stock_kind)
 values(gen_random_uuid(),sid,null,null,left(message_body,1900),pid,level_now);
end $$;
revoke all on function app.refresh_stock_alert(uuid,uuid) from public,anon,authenticated;

-- A single threshold per shop, with a monotonic version for devices returning online.
create or replace function public.api_set_stock_limit(p_limit integer) returns jsonb
language plpgsql security definer set search_path='' as $$
declare p app.profiles; pid uuid; answer jsonb;
begin
 p:=app.require_member();
 if not ('settings.edit'=any(app.effective_permissions(p.role,p.permissions))) then
   raise exception 'permission_denied: settings.edit' using errcode='42501';
 end if;
 if p_limit is null or p_limit not in (5,10,15,20,30,50) then
   raise exception 'invalid: stock_limit' using errcode='22023';
 end if;
 perform pg_advisory_xact_lock(hashtextextended(p.shop_id::text,981));
 update app.shops set stock_limit=p_limit, stock_revision=stock_revision+1
   where id=p.shop_id and stock_limit<>p_limit;
 if found then
   for pid in select id from app.products where shop_id=p.shop_id and not deleted order by id loop
     perform app.refresh_stock_alert(p.shop_id,pid);
   end loop;
 end if;
 select jsonb_build_object('stock_limit',stock_limit,'stock_revision',stock_revision)
   into answer from app.shops where id=p.shop_id;
 return answer;
end $$;
revoke all on function public.api_set_stock_limit(integer) from public,anon;
grant execute on function public.api_set_stock_limit(integer) to authenticated;

create or replace function app.stock_changed() returns trigger
language plpgsql security definer set search_path='' as $$
begin
 if tg_table_name='products' then
   perform app.refresh_stock_alert(new.shop_id,new.id);
 else
   if tg_op='UPDATE' and old.product_id is distinct from new.product_id then
      perform app.refresh_stock_alert(old.shop_id,old.product_id);
   end if;
   perform app.refresh_stock_alert(new.shop_id,new.product_id);
 end if;
 return null;
end $$;
revoke all on function app.stock_changed() from public,anon,authenticated;
do $guard$
begin
 if not exists (select 1 from pg_trigger where tgrelid='app.transactions'::regclass and tgname='stock_tx_final') then
  create constraint trigger stock_tx_final after insert or update of product_id,type,qty,deleted on app.transactions
   deferrable initially deferred for each row execute function app.stock_changed();
 end if;
 if not exists (select 1 from pg_trigger where tgrelid='app.products'::regclass and tgname='stock_product_final') then
  create constraint trigger stock_product_final after insert or update of deleted on app.products
   deferrable initially deferred for each row execute function app.stock_changed();
 end if;
end $guard$;

create or replace function app.booking_event(b app.bookings,k text, title text) returns void
language plpgsql security definer set search_path='' as $$
begin
 insert into app.team_messages(id,shop_id,sender,recipient,body,booking_id,booking_kind,booking_revision)
 values(gen_random_uuid(),b.shop_id,case when k like 'reminder:%' then null else b.actor end,null,
  title||' · '||left(b.payload->>'name',100)||' · '||to_char(b.arrival at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI'),
  b.id,k,b.updated_at) on conflict do nothing;
end $$;

create or replace function public.api_bookings_sync(p_items jsonb default '[]'::jsonb) returns jsonb
language plpgsql security definer set search_path='' as $$
declare p app.profiles; perms text[]; item jsonb; line jsonb; booking_id uuid; old app.bookings; b app.bookings;
 stamp bigint; arrival_at timestamptz; is_new boolean; customer_id uuid; kind text;
 shortage text; rejected jsonb:='{}'::jsonb;
begin
 p:=app.require_member(); perms:=app.effective_permissions(p.role,p.permissions);
 if not app.booking_can_view(p) then raise exception 'permission_denied: bookings' using errcode='42501'; end if;
 if jsonb_typeof(p_items) is distinct from 'array' or jsonb_array_length(p_items)>100 then raise exception 'invalid: booking batch' using errcode='22023'; end if;
 if jsonb_array_length(p_items)>0 then
   perform pg_advisory_xact_lock(hashtextextended(p.shop_id::text,981));
 end if;
 -- Apply releases first when a cancellation/delivery and a new booking are uploaded together.
 for item in select value from jsonb_array_elements(p_items) with ordinality
     order by (value->>'status'='confirmed'),ordinality loop
   booking_id:=(item->>'id')::uuid;
   perform pg_catalog.pg_advisory_xact_lock(pg_catalog.hashtextextended(booking_id::text,0));
   select * into old from app.bookings where id=booking_id;
   is_new:=not found;
   if not is_new and old.shop_id<>p.shop_id then raise exception 'permission_denied: booking' using errcode='42501'; end if;
   stamp:=(item->>'updatedAt')::bigint;
   if not is_new and stamp<=old.updated_at then continue; end if;
   if (is_new and not ('sales.create'=any(perms))) or (not is_new and not ('sales.edit'=any(perms))) then
     raise exception 'permission_denied: booking write' using errcode='42501'; end if;
   if coalesce(stamp,0)<=0 or stamp>(extract(epoch from clock_timestamp())*1000+300000)::bigint
      or char_length(btrim(coalesce(item->>'name',''))) not between 1 and 200
      or coalesce(app.normalize_phone(item->>'phone'),'')=''
      or char_length(btrim(coalesce(item->>'location',''))) not between 1 and 500
      or coalesce(item->>'date','') !~ '^\d{4}-\d{2}-\d{2}$'
      or coalesce(item->>'time','') !~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'
      or coalesce(item->>'payment','') not in ('cash','debt')
      or coalesce(item->>'status','') not in ('confirmed','delivered','cancelled')
      or jsonb_typeof(item->'lines') is distinct from 'array'
      or jsonb_array_length(item->'lines') not between 1 and 40
      or jsonb_typeof(item->'reminders') is distinct from 'array'
      or jsonb_array_length(item->'reminders') not between 1 and 6
     then raise exception 'invalid: required booking fields' using errcode='22023'; end if;
   if exists(select 1 from jsonb_array_elements_text(item->'reminders') x where x !~ '^\d+$' or x::int not between 0 and 10080)
      or (select count(distinct x) from jsonb_array_elements_text(item->'reminders') x)<>jsonb_array_length(item->'reminders')
     then raise exception 'invalid: booking reminders' using errcode='22023'; end if;
   arrival_at:=((item->>'date')||' '||(item->>'time'))::timestamp at time zone 'Asia/Baghdad';
   customer_id:=(item->>'customerId')::uuid;
   if not exists(select 1 from app.customers where id=customer_id and shop_id=p.shop_id) then
     raise exception 'missing_reference: customer' using errcode='23503'; end if;
   for line in select value from jsonb_array_elements(item->'lines') loop
      if coalesce((line->>'qty')::numeric,0)<=0 or coalesce((line->>'price')::numeric,0)<=0 or char_length(btrim(coalesce(line->>'name',''))) not between 1 and 200
      or not exists(select 1 from app.products where id=(line->>'productId')::uuid and shop_id=p.shop_id) then
        raise exception 'invalid: booking product, quantity or price' using errcode='22023'; end if;
   end loop;
   item:=item-'stockError'-'rejectedAt';
   rejected:=rejected-booking_id::text;
   if item->>'status'='confirmed' then
     shortage:=app.booking_shortage(p.shop_id,booking_id,item->'lines');
     if shortage is not null then
       -- Reply to this device only. No audit, customer debt, reminder or team message for a refused booking.
       rejected:=rejected||jsonb_build_object(booking_id::text,
         (case when is_new then item||jsonb_build_object('status','conflict') else old.payload end)
         ||jsonb_build_object('pending',false,'rejectedAt',stamp,
             'stockError',case when is_new then 'لم يتأكد الحجز · ' else 'لم يُعتمد التعديل وبقي الحجز السابق · ' end||shortage));
       continue;
     end if;
   end if;
   item:=item||jsonb_build_object('pending',false,'actor',p.full_name);
   insert into app.bookings(id,shop_id,payload,updated_at,actor,arrival,status)
   values(booking_id,p.shop_id,item,stamp,p.id,arrival_at,item->>'status')
   on conflict(id) do update set payload=excluded.payload,updated_at=excluded.updated_at,actor=excluded.actor,arrival=excluded.arrival,status=excluded.status
   returning * into b;
   kind:=case when is_new then 'created' when b.status='delivered' then 'delivered' when b.status='cancelled' then 'cancelled' else 'updated' end;
   perform app.booking_event(b,kind,case kind when 'created' then 'حجز جديد' when 'delivered' then 'تم تسليم الحجز' when 'cancelled' then 'أُلغي الحجز' else 'تعديل حجز' end);
   insert into app.audit_log(shop_id,actor,tbl,row_id,op,changes,action_at,label,actor_name)
   values(p.shop_id,p.id,'bookings',booking_id,case when is_new then 'insert' else 'update' end,'{}',to_timestamp(stamp::double precision/1000),item->>'name',p.full_name);
 end loop;
 perform app.booking_due(p.shop_id);
 return coalesce((select jsonb_agg(payload order by arrival,id) from app.bookings where shop_id=p.shop_id and not (rejected ? id::text)),'[]'::jsonb)
     ||coalesce((select jsonb_agg(value) from jsonb_each(rejected)),'[]'::jsonb);
end $$;
revoke all on function public.api_bookings_sync(jsonb) from public,anon;
grant execute on function public.api_bookings_sync(jsonb) to authenticated;

-- Extend the existing chat without breaking older clients. Booking links are visible only to staff allowed to see bookings.
create or replace function public.api_chat_read(p_peer uuid default null, p_before timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; can_book boolean; can_stock boolean; shop_name text;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 can_stock:='products.view'=any(app.effective_permissions(p.role,p.permissions));
 select name into shop_name from app.shops where id=p.shop_id;
 if p_peer is not null and not exists(select 1 from app.profiles where id=p_peer and shop_id=p.shop_id) then raise exception 'permission_denied' using errcode='42501'; end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id',m.id,'sender',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then 'system' else m.sender::text end,
    'name',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then shop_name else pr.full_name end,
    'stock_product_id',coalesce(m.stock_product_id::text,''),'body',m.body,
    'at',to_char(m.at at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),'cursor',m.at,'booking_id',m.booking_id,'booking_kind',m.booking_kind) order by m.at,m.id) from
    (select * from app.team_messages where shop_id=p.shop_id and (p_before is null or at<p_before)
      and (booking_id is null or can_book) and (stock_product_id is null or can_stock)
      and ((p_peer is null and recipient is null) or (p_peer is not null and ((sender=p.id and recipient=p_peer) or (sender=p_peer and recipient=p.id))))
      order by at desc,id desc limit 100) m left join app.profiles pr on pr.id=m.sender),'[]'::jsonb);
end $$;
create or replace function public.api_chat_inbox(p_after timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; result jsonb; settings jsonb; edge timestamptz; can_book boolean; can_stock boolean; shop_name text;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 can_stock:='products.view'=any(app.effective_permissions(p.role,p.permissions));
 select name,jsonb_build_object('stock_limit',stock_limit,'stock_revision',stock_revision)
   into shop_name,settings from app.shops where id=p.shop_id;
 if p_after is null then return settings||jsonb_build_object('cursor',clock_timestamp(),'items','[]'::jsonb); end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'sender',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then 'system' else m.sender::text end,
    'name',case when m.stock_product_id is not null or m.booking_kind like 'reminder:%' then shop_name else pr.full_name end,
    'stock_product_id',coalesce(m.stock_product_id::text,''),'group',m.recipient is null,
    'booking_id',m.booking_id,'booking_kind',m.booking_kind,'summary',case when m.booking_id is not null or m.stock_product_id is not null then m.body else '' end) order by m.at,m.id),'[]'::jsonb),max(m.at)
 into result,edge from
 (select * from app.team_messages where shop_id=p.shop_id and (sender<>p.id or booking_id is not null or stock_product_id is not null)
  and (booking_id is null or can_book) and (stock_product_id is null or can_stock) and (recipient is null or recipient=p.id) and at>p_after order by at,id limit 100) m left join app.profiles pr on pr.id=m.sender;
 return settings||jsonb_build_object('cursor',coalesce(edge,p_after),'items',result);
end $$;
-- The same event appears once under the bell and once in team chat. The activity list
-- reuses existing product and booking navigation without inventing edits to either record.
create or replace function app.record_system_notice() returns trigger
language plpgsql security definer set search_path='' as $$
begin
 insert into app.audit_log(shop_id,tbl,row_id,op,changes,action_at,label,actor_name)
 select new.shop_id,case when new.stock_product_id is not null then 'stock_alert' else 'booking_reminder' end,
    coalesce(new.stock_product_id,new.booking_id),'insert','{}',new.at,new.body,s.name
 from app.shops s where s.id=new.shop_id;
 return new;
end $$;
revoke all on function app.record_system_notice() from public,anon,authenticated;
create or replace trigger team_system_notice after insert on app.team_messages
 for each row when (new.stock_product_id is not null or new.booking_kind like 'reminder:%')
 execute function app.record_system_notice();

create or replace function app.activity_page(p app.profiles, p_before bigint) returns jsonb
language plpgsql stable set search_path = '' as $$
declare perms text[];
begin
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) ||
      case when a.tbl in ('stock_alert','booking_reminder') then
        jsonb_build_object('table',case when a.tbl='stock_alert' then 'products' else 'bookings' end,
          'row_id',a.row_id::text,'headline',a.actor_name,'detail',a.label)
      else app.activity_summary(a::app.audit_log,perms,coalesce(nullif(btrim(a.actor_name),''),nullif(btrim(pr.full_name),''),'النظام')) end order by a.id desc)
    from (select * from app.audit_log where shop_id=p.shop_id and (p_before is null or id<p_before)
      and case tbl when 'stock_alert' then 'products.view'=any(perms)
      when 'booking_reminder' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'products' then 'products.view'=any(perms)
      when 'customers' then 'customers.view'=any(perms)
      when 'trucks' then 'trucks.view'=any(perms)
      when 'transactions' then (case when label is null then p.role='manager' when label='بيع' then 'sales.view'=any(perms) else ('purchases.view'=any(perms) or 'trucks.view'=any(perms)) end)
      when 'payments' then 'payments.view'=any(perms)
      when 'bookings' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor and pr.shop_id=p.shop_id),'[]'::jsonb);
end $$;

revoke all on function app.activity_page(app.profiles,bigint) from public,anon,authenticated;

commit;
