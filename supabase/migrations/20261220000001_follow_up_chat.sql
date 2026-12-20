-- Confirmed reminders, activity history, and private same-shop chat.
begin;
alter table app.outbound_messages drop constraint if exists outbound_messages_channel_check;
alter table app.outbound_messages add constraint outbound_messages_channel_check check (channel in ('whatsapp','sms'));
alter table app.audit_log drop constraint if exists audit_log_op_check;
alter table app.audit_log add constraint audit_log_op_check check (op in ('insert','update','delete','restore'));
alter table app.audit_log add column if not exists action_at timestamptz;
alter table app.audit_log add column if not exists label text;
alter table app.audit_log add column if not exists actor_name text;
create index if not exists audit_log_shop_id_idx on app.audit_log(shop_id,id desc);
create or replace function app.tg_audit() returns trigger
language plpgsql security definer set search_path = '' as $$
declare
  v_new jsonb := to_jsonb(new);
  v_old jsonb := case when tg_op = 'INSERT' then '{}'::jsonb else to_jsonb(old) end;
  v_diff jsonb := app.jsonb_diff(v_old, v_new);
  v_op text;
  v_label text;
begin
  if v_diff = '{}'::jsonb then return new; end if;
  v_op := case when tg_op = 'INSERT' then 'insert'
            when new.deleted and not old.deleted then 'delete'
            when not new.deleted and old.deleted then 'restore' else 'update' end;
  v_label := case tg_table_name
    when 'products' then v_new->>'name'
    when 'customers' then v_new->>'name'
    when 'trucks' then v_new->>'truck_no'
    when 'transactions' then case when v_new->>'type' = 'sell' then 'بيع' else 'شراء' end
    when 'payments' then case v_new->>'kind' when 'payment' then 'تسديد' when 'charge' then 'زيادة' else 'خصم' end
    when 'outbound_messages' then case v_new->>'kind' when 'reminder' then 'تذكير' when 'statement' then 'كشف حساب' else 'وصل' end
       || case when v_new->>'status' = 'sent' then ' — ' || upper(coalesce(v_new->>'channel','whatsapp')) else '' end
  end;
  insert into app.audit_log(shop_id,actor,tbl,row_id,op,changes,action_at,label,actor_name)
  values(new.shop_id,auth.uid(),tg_table_name,new.id,v_op,v_diff,
      to_timestamp((v_new->>'updated_at')::double precision / 1000),v_label,(select full_name from app.profiles where id=auth.uid()));
  return new;
end $$;
do $$
declare t text;
begin
  foreach t in array array['products','customers','trucks','transactions','payments','outbound_messages'] loop
    execute format('create or replace trigger audit_%1$s after insert or update on app.%1$I for each row execute function app.tg_audit()', t);
  end loop;
end $$;
-- Feed returns safe summaries to permitted shop members. The full existing audit RPC remains manager-only.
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
      when 'outbound_messages' then 'reminders.send'=any(perms) or 'reminders.manage'=any(perms)
      else false end
      order by id desc limit 100) a
    left join app.profiles pr on pr.id=a.actor),'[]'::jsonb);
end $$;

create table if not exists app.team_messages (
  id uuid primary key,
  shop_id uuid not null references app.shops(id),
  sender uuid not null references app.profiles(id),
  recipient uuid references app.profiles(id),
  body text not null check (char_length(btrim(body)) between 1 and 2000),
  at timestamptz not null default clock_timestamp()
);
create index if not exists team_messages_shop_at_idx on app.team_messages(shop_id,at desc,id);
alter table app.team_messages enable row level security;
revoke all on app.team_messages from public, anon, authenticated;
create or replace function public.api_chat_members() returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
 p:=app.require_member();
 return coalesce((select jsonb_agg(jsonb_build_object('id',id,'name',full_name,'role',role) order by full_name) from app.profiles where shop_id=p.shop_id and active and id<>p.id),'[]'::jsonb);
end $$;
create or replace function public.api_chat_read(p_peer uuid default null, p_before timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
 p:=app.require_member();
 if p_peer is not null and not exists(select 1 from app.profiles where id=p_peer and shop_id=p.shop_id) then raise exception 'permission_denied' using errcode='42501'; end if;
 return coalesce((select jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'body',m.body,
    'at',to_char(m.at at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),'cursor',m.at) order by m.at,m.id) from
    (select * from app.team_messages where shop_id=p.shop_id and (p_before is null or at<p_before)
      and ((p_peer is null and recipient is null) or (p_peer is not null and ((sender=p.id and recipient=p_peer) or (sender=p_peer and recipient=p.id))))
      order by at desc,id desc limit 100) m join app.profiles pr on pr.id=m.sender),'[]'::jsonb);
end $$;
create or replace function public.api_chat_send(p_id uuid,p_peer uuid,p_body text) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
 p:=app.require_member();
 if char_length(btrim(coalesce(p_body,''))) not between 1 and 2000 then raise exception 'invalid: body' using errcode='22023'; end if;
 if p_peer is not null and (p_peer=p.id or not exists(select 1 from app.profiles where shop_id=p.shop_id and id=p_peer and active)) then raise exception 'permission_denied' using errcode='42501'; end if;
 insert into app.team_messages(id,shop_id,sender,recipient,body) values(p_id,p.shop_id,p.id,p_peer,btrim(p_body)) on conflict(id) do nothing;
 if not exists(select 1 from app.team_messages where id=p_id and shop_id=p.shop_id and sender=p.id and recipient is not distinct from p_peer and body=btrim(p_body)) then raise exception 'permission_denied' using errcode='42501'; end if;
 return jsonb_build_object('id',p_id);
end $$;
-- Notifications contain metadata only; private message bodies never leave their conversation.
create or replace function public.api_chat_inbox(p_after timestamptz default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare p app.profiles; result jsonb; edge timestamptz;
begin
 p:=app.require_member();
 if p_after is null then
   return jsonb_build_object('cursor',clock_timestamp(),'items','[]'::jsonb);
 end if;
 select coalesce(jsonb_agg(jsonb_build_object('id',m.id,'sender',m.sender,'name',pr.full_name,'group',m.recipient is null) order by m.at,m.id),'[]'::jsonb),max(m.at)
 into result,edge from
 (select * from app.team_messages where shop_id=p.shop_id and sender<>p.id and (recipient is null or recipient=p.id) and at>p_after order by at,id limit 100) m
 join app.profiles pr on pr.id=m.sender;
 return jsonb_build_object('cursor',coalesce(edge,p_after),'items',result);
end $$;
revoke all on function public.api_chat_inbox(timestamptz) from public,anon;
grant execute on function public.api_chat_inbox(timestamptz) to authenticated;
revoke all on function public.api_activity_feed(bigint),public.api_chat_members(),public.api_chat_read(uuid,timestamptz),public.api_chat_send(uuid,uuid,text) from public,anon;
grant execute on function public.api_activity_feed(bigint),public.api_chat_members(),public.api_chat_read(uuid,timestamptz),public.api_chat_send(uuid,uuid,text) to authenticated;
notify pgrst, 'reload schema';
commit;
