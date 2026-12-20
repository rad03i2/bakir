-- Booking data and typed team messages. All existing customer, inventory and transaction rows are untouched.
begin;
create table if not exists app.bookings (
 id uuid primary key,
 shop_id uuid not null references app.shops(id),
 payload jsonb not null,
 updated_at bigint not null,
 actor uuid not null references app.profiles(id),
 arrival timestamptz not null,
 status text not null check (status in ('confirmed','delivered','cancelled'))
);
alter table app.bookings enable row level security;
revoke all on app.bookings from public,anon,authenticated;
create index if not exists bookings_shop_arrival_idx on app.bookings(shop_id,arrival);
alter table app.team_messages add column if not exists booking_id uuid;
alter table app.team_messages add column if not exists booking_kind text;
alter table app.team_messages add column if not exists booking_revision bigint;
create unique index if not exists team_booking_event_idx on app.team_messages(booking_id,booking_revision,booking_kind) where booking_id is not null;

create or replace function app.booking_can_view(p app.profiles) returns boolean
language sql stable set search_path='' as $$
 select array['sales.view','customers.view','products.view'] <@ app.effective_permissions((p).role,(p).permissions)
$$;
create or replace function app.booking_event(b app.bookings,k text, title text) returns void
language plpgsql security definer set search_path='' as $$
begin
 insert into app.team_messages(id,shop_id,sender,recipient,body,booking_id,booking_kind,booking_revision)
 values(gen_random_uuid(),b.shop_id,b.actor,null,
  title||' · '||left(b.payload->>'name',100)||' · '||to_char(b.arrival at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI'),
  b.id,k,b.updated_at) on conflict do nothing;
end $$;
revoke all on function app.booking_event(app.bookings,text,text) from public,anon,authenticated;

create or replace function app.booking_due(p_shop uuid default null) returns void
language plpgsql security definer set search_path='' as $$
declare b app.bookings; minutes integer; due timestamptz;
begin
 for b in select * from app.bookings where status='confirmed' and (p_shop is null or shop_id=p_shop)
      and arrival between clock_timestamp()-interval '24 hours' and clock_timestamp()+interval '7 days'
 loop
   for minutes in select value::int from jsonb_array_elements_text(b.payload->'reminders') loop
     due:=b.arrival-make_interval(mins=>minutes);
     if due<=clock_timestamp() and due>=clock_timestamp()-interval '24 hours'
       and due>=to_timestamp(b.updated_at::double precision/1000)-interval '1 minute' then
       perform app.booking_event(b,'reminder:'||minutes,
          case when minutes=0 then 'حان موعد الوصول' else 'تذكير الحجز قبل '||minutes||' دقيقة' end);
     end if;
   end loop;
 end loop;
end $$;
revoke all on function app.booking_due(uuid) from public,anon,authenticated;

create or replace function public.api_bookings_sync(p_items jsonb default '[]'::jsonb) returns jsonb
language plpgsql security definer set search_path='' as $$
declare p app.profiles; perms text[]; item jsonb; line jsonb; booking_id uuid; old app.bookings; b app.bookings;
 stamp bigint; arrival_at timestamptz; is_new boolean; customer_id uuid; kind text;
begin
 p:=app.require_member(); perms:=app.effective_permissions(p.role,p.permissions);
 if not app.booking_can_view(p) then raise exception 'permission_denied: bookings' using errcode='42501'; end if;
 if jsonb_typeof(p_items) is distinct from 'array' or jsonb_array_length(p_items)>100 then raise exception 'invalid: booking batch' using errcode='22023'; end if;
 for item in select value from jsonb_array_elements(p_items) loop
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
 return coalesce((select jsonb_agg(payload order by arrival,id) from app.bookings where shop_id=p.shop_id),'[]'::jsonb);
end $$;
revoke all on function public.api_bookings_sync(jsonb) from public,anon;
grant execute on function public.api_bookings_sync(jsonb) to authenticated;

-- Extend the existing chat without breaking older clients. Booking links are visible only to staff allowed to see bookings.
create or replace function public.api_chat_read(p_peer uuid default null, p_before timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; can_book boolean;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 if p_peer is not null and not exists(select 1 from app.profiles where id=p_peer and shop_id=p.shop_id) then raise exception 'permission_denied' using errcode='42501'; end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'body',m.body,
    'at',to_char(m.at at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),'cursor',m.at,'booking_id',m.booking_id,'booking_kind',m.booking_kind) order by m.at,m.id) from
    (select * from app.team_messages where shop_id=p.shop_id and (p_before is null or at<p_before)
      and (booking_id is null or can_book)
      and ((p_peer is null and recipient is null) or (p_peer is not null and ((sender=p.id and recipient=p_peer) or (sender=p_peer and recipient=p.id))))
      order by at desc,id desc limit 100) m join app.profiles pr on pr.id=m.sender),'[]'::jsonb);
end $$;
create or replace function public.api_chat_inbox(p_after timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; result jsonb; edge timestamptz; can_book boolean;
begin
 p:=app.require_member(); can_book:=app.booking_can_view(p);
 if p_after is null then return jsonb_build_object('cursor',clock_timestamp(),'items','[]'::jsonb); end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'group',m.recipient is null,
    'booking_id',m.booking_id,'booking_kind',m.booking_kind,'summary',case when m.booking_id is not null then m.body else '' end) order by m.at,m.id),'[]'::jsonb),max(m.at)
 into result,edge from
 (select * from app.team_messages where shop_id=p.shop_id and (sender<>p.id or booking_id is not null)
  and (booking_id is null or can_book) and (recipient is null or recipient=p.id) and at>p_after order by at,id limit 100) m join app.profiles pr on pr.id=m.sender;
 return jsonb_build_object('cursor',coalesce(edge,p_after),'items',result);
end $$;
-- Use a server cron so reminder messages are produced even when no client is open; the sync RPC also runs the due-event fallback.
do $$
begin
 create extension if not exists pg_cron;
 perform cron.schedule('ava-booking-reminders','* * * * *','select app.booking_due(null)');
exception when others then
 raise warning 'Booking cron was not enabled: %',sqlerrm;
end $$;
create or replace function public.api_activity_feed(p_before bigint default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; perms text[];
begin
  p := app.require_member();
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) order by a.id desc)
    from (select * from app.audit_log where shop_id=p.shop_id and (p_before is null or id<p_before)
      and case tbl when 'products' then 'products.view'=any(perms)
      when 'customers' then 'customers.view'=any(perms)
      when 'trucks' then 'trucks.view'=any(perms)
      when 'transactions' then (case when label is null then p.role='manager' when label='بيع' then 'sales.view'=any(perms) else ('purchases.view'=any(perms) or 'trucks.view'=any(perms)) end)
      when 'payments' then 'payments.view'=any(perms)
      when 'bookings' then 'sales.view'=any(perms) and 'customers.view'=any(perms) and 'products.view'=any(perms)
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor),'[]'::jsonb);
end $$;

notify pgrst,'reload schema';
commit;
