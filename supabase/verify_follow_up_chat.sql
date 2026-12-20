-- Run as the project's database administrator after the follow-up/chat migration.
-- Synthetic product, SMS, and team messages are rolled back; no message is sent externally.
-- Uses transaction-local JWT claims to exercise the actual RPCs without revealing account IDs.
begin;
set local lock_timeout = '5s';

do $verify$
declare 
  mgr app.profiles; peer app.profiles; 
  mid uuid:=gen_random_uuid(); dm uuid:=gen_random_uuid(); prod uuid:=gen_random_uuid(); sms uuid:=gen_random_uuid();
  marker text:='__makhzan_transactional_verification__';
  inbox_from timestamptz:=clock_timestamp()-interval '1 second';
  j jsonb;
begin
  select * into mgr from app.profiles where active and role='manager' limit 1;
  if mgr.id is null then raise exception 'Verification requires active manager'; end if;
  perform set_config('request.jwt.claim.sub',mgr.id::text,true);
  perform set_config('request.jwt.claims',jsonb_build_object('sub',mgr.id::text,'role','authenticated')::text,true);
  if auth.uid() is distinct from mgr.id then raise exception 'Authentication simulation failed'; end if;
  j:=public.api_chat_members();
  if jsonb_typeof(j)<>'array' then raise exception 'Chat members failed'; end if;
  perform public.api_chat_send(mid,null,marker);
  perform public.api_chat_send(mid,null,marker);
  if (select count(*) from app.team_messages where id=mid)<>1 then raise exception 'Chat replay was not idempotent'; end if;
  if not exists(select 1 from jsonb_array_elements(public.api_chat_read(null,null)) x where x->>'id'=mid::text) then raise exception 'Group chat read failed'; end if;
  select * into peer from app.profiles where active and shop_id=mgr.shop_id and id<>mgr.id limit 1;
  if peer.id is not null then
    perform public.api_chat_send(dm,peer.id,marker);
    if exists(select 1 from jsonb_array_elements(public.api_chat_read(null,null)) x where x->>'id'=dm::text) then raise exception 'Private chat leaked into group'; end if;
    perform set_config('request.jwt.claim.sub',peer.id::text,true);
    perform set_config('request.jwt.claims',jsonb_build_object('sub',peer.id::text,'role','authenticated')::text,true);
    if not exists(select 1 from jsonb_array_elements(public.api_chat_read(mgr.id,null)) x where x->>'id'=dm::text) then raise exception 'Private recipient read failed'; end if;
    j:=public.api_chat_inbox(inbox_from);
    if not exists(select 1 from jsonb_array_elements(j->'items') x where x->>'id'=dm::text and not (x ? 'body')) then raise exception 'Private inbox failed'; end if;
    perform set_config('request.jwt.claim.sub',mgr.id::text,true);
    perform set_config('request.jwt.claims',jsonb_build_object('sub',mgr.id::text,'role','authenticated')::text,true);
  end if;
  insert into app.products(id,shop_id,name,updated_at) values(prod,mgr.shop_id,marker,app.now_ms());
  update app.products set name=marker||'_updated',updated_at=app.now_ms() where id=prod;
  insert into app.outbound_messages(id,shop_id,kind,channel,status,body,updated_at) values(sms,mgr.shop_id,'reminder','sms','sent',marker,app.now_ms());
  if (select count(*) from app.audit_log where row_id=prod and actor=mgr.id and action_at is not null and actor_name=mgr.full_name) <> 2 then raise exception 'Insert/update audit failed'; end if;
  if not exists(select 1 from app.audit_log where row_id=sms and op='insert' and label like '%SMS%') then raise exception 'SMS audit failed'; end if;
  if not exists(select 1 from jsonb_array_elements(public.api_activity_feed(null)) x where x->>'label'=marker||'_updated') then raise exception 'Activity feed failed'; end if;
  if has_table_privilege('authenticated','app.team_messages','SELECT') or has_table_privilege('anon','app.team_messages','SELECT') then raise exception 'Direct table access is unsafe'; end if;
  if has_function_privilege('anon','public.api_chat_send(uuid,uuid,text)','EXECUTE') or not has_function_privilege('authenticated','public.api_chat_send(uuid,uuid,text)','EXECUTE') then raise exception 'Chat grants failed'; end if;
end $verify$;
rollback to 
rollback;
select 'follow_up_chat_verified_no_test_rows_persisted' as result;
