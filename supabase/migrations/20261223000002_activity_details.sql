-- 0.9.6. The audit log is read only. No additional writes in the sale/payment path.
begin;
create index if not exists audit_row_history_idx on app.audit_log(shop_id,tbl,row_id,id);

create or replace function app.activity_number(n numeric) returns text
language sql immutable strict set search_path='' as $$
  select case when abs(n)>=1e21 then trim_scale(n)::text else
    to_char(trunc(abs(n)),'FM999,999,999,999,999,999,990')
    || case when n=trunc(n) then '' else '.'||split_part(trim_scale(abs(n))::text,'.',2) end end
$$;
revoke all on function app.activity_number(numeric) from public,anon,authenticated;

-- Never expose raw changes, notes, message bodies or contact details.
create or replace function app.activity_summary(a app.audit_log, perms text[], person text) returns jsonb
language plpgsql stable set search_path='' as $$
declare
  s jsonb;
  x jsonb;
  verb text := case a.op when 'delete' then 'حذف' when 'restore' then 'استعاد' when 'insert' then 'سجّل' else 'عدّل' end;
  subject text;
  detail text := '';
  cid uuid;
  tid uuid;
  customer text;
  product text;
  unit_name text;
  truck text;
  amount numeric;
  sold boolean;
  expenses text;
  fin boolean := 'finance.view'=any(perms);
begin
  case a.tbl
    when 'payments' then select to_jsonb(t) into s from app.payments t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'transactions' then select to_jsonb(t) into s from app.transactions t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'trucks' then select to_jsonb(t) into s from app.trucks t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'customers' then select to_jsonb(t) into s from app.customers t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'products' then select to_jsonb(t) into s from app.products t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'outbound_messages' then select to_jsonb(t) into s from app.outbound_messages t where t.shop_id=a.shop_id and t.id=a.row_id;
    when 'bookings' then
      -- Earlier booking events only retained a customer name. Never attach a later appointment to them.
      select b.payload into s from app.bookings b where b.shop_id=a.shop_id and b.id=a.row_id
        and b.updated_at=round(extract(epoch from a.action_at)*1000);
    else return '{}'::jsonb;
  end case;
  -- For an earlier operation, undo later edits by taking the first prior value for each field.
  if a.tbl <> 'bookings' then
    if a.op='insert' then
      s := '{}'::jsonb;
    else
      select jsonb_object_agg(key,old_value) into x from (
        select distinct on (e.key) e.key,e.value->0 as old_value
        from app.audit_log n cross join lateral jsonb_each(n.changes) e
        where n.shop_id=a.shop_id and n.tbl=a.tbl and n.row_id=a.row_id and n.id>a.id
        order by e.key,n.id
      ) hist;
      s := coalesce(s,'{}') || coalesce(x,'{}');
    end if;
    select jsonb_object_agg(e.key,e.value->1) into x from jsonb_each(a.changes) e;
    s := s || coalesce(x,'{}');
  end if;

  if 'customers.view'=any(perms) then
    cid := (s->>'customer_id')::uuid;
    select t.name into customer from app.customers t where t.shop_id=a.shop_id and t.id=cid;
  end if;
  if 'trucks.view'=any(perms) then
    tid := (s->>'truck_id')::uuid;
    select coalesce(nullif(t.truck_no,''),t.arrived_on::text) into truck from app.trucks t where t.shop_id=a.shop_id and t.id=tid;
  end if;
  case a.tbl
  when 'payments' then
    subject := case s->>'kind' when 'charge' then 'زيادة على الدين' when 'discount' then 'خصماً'
      else 'تسديداً' end;
    if a.op<>'insert' then subject := case s->>'kind' when 'charge' then 'زيادة الدين' when 'discount' then 'خصم' else 'تسديد' end; end if;
    subject := subject || coalesce((case when s->>'kind'='payment' then ' من ' else ' لحساب ' end)||customer,'');
    detail := concat_ws('  ·  ',app.activity_number((s->>'amount')::numeric)||' د.ع',
      case s->>'method' when 'cash' then 'نقداً' when 'transfer' then 'تحويل' when 'check' then 'صك' end,
      case when a.op='update' then 'المبلغ السابق '||app.activity_number((a.changes#>>'{amount,0}')::numeric)||' د.ع' end);
  when 'transactions' then
    sold := coalesce(s->>'type'='sell',a.label='بيع',false);
    if 'products.view'=any(perms) then
      select t.name,t.unit into product,unit_name from app.products t where t.shop_id=a.shop_id and t.id=(s->>'product_id')::uuid;
    end if;
    if sold then
      if 'customers.view'=any(perms) then customer := coalesce(customer,nullif(s->>'party','')); end if;
      subject := 'عملية بيع'||coalesce(' للزبون '||customer,'');
    else
      subject := 'عملية شراء'||coalesce(' للتريلة '||truck,'');
    end if;
    if sold or fin then amount := round((s->>'qty')::numeric*(s->>'price')::numeric,2); end if;
    detail := concat_ws('  ·  ',nullif(concat_ws(' ',app.activity_number((s->>'qty')::numeric),unit_name,product),''),
      case when amount is not null then 'سعر الوحدة '||app.activity_number((s->>'price')::numeric)||' د.ع' end,
      'الإجمالي '||app.activity_number(amount)||' د.ع',
      case when sold and amount is not null then case
        when coalesce((s->>'paid_amount')::numeric,amount)>=amount then 'مدفوع بالكامل'
        else 'المتبقي '||app.activity_number(amount-(s->>'paid_amount')::numeric)||' د.ع' end end,
      case when a.op='update' and (sold or fin) then 'السعر السابق '||app.activity_number((a.changes#>>'{price,0}')::numeric)||' د.ع' end,
      case when a.op='update' then 'الكمية السابقة '||app.activity_number((a.changes#>>'{qty,0}')::numeric) end);
  when 'trucks' then
    subject := 'التريلة '||coalesce(nullif(s->>'truck_no',''),nullif(a.label,''),s->>'arrived_on','');
    if a.op='update' and (a.changes ? 'other_costs' or
      (a.changes#>'{extra,0,expenses}') is distinct from (a.changes#>'{extra,1,expenses}')) then
      subject := 'مصروفات '||subject;
      if fin then
        select string_agg(item,'  ·  ') into expenses from (
          select (case when e->>'deleted'='true' then 'حذف ' else '' end) || (e->>'description')||' '||
            app.activity_number((e->>'amount')::numeric)||' د.ع' item
          from jsonb_array_elements(case when jsonb_typeof(s#>'{extra,expenses}')='array' then s#>'{extra,expenses}' else '[]' end) e
          where jsonb_typeof(e->'amount')='number' and not coalesce(a.changes#>'{extra,0,expenses}','[]') @> jsonb_build_array(e)
          limit 3
        ) changed;
        detail := concat_ws('  ·  ',expenses,'المجموع '||app.activity_number((s->>'other_costs')::numeric)||' د.ع');
      end if;
    else
      if a.op='update' and (a.changes#>>'{extra,0,closed_on}') is distinct from (a.changes#>>'{extra,1,closed_on}') then
        verb := case when s#>>'{extra,closed_on}' is null then 'أعاد' else 'أنهى' end;
        if verb='أعاد' then subject := 'فتح '||subject; end if;
      end if;
      detail := concat_ws('  ·  ',nullif(s->>'supplier',''),'الوصول '||(s->>'arrived_on'),
        case when fin then 'الإيجار '||app.activity_number((s->>'freight_cost')::numeric)||' د.ع' end);
    end if;
  when 'products' then
    subject := 'المنتج '||coalesce(a.label,s->>'name','');
    detail := concat_ws('  ·  ',s->>'unit','سعر البيع '||app.activity_number((s->>'sell_price')::numeric)||' د.ع',
      case when a.op='update' then 'الاسم السابق '||(a.changes#>>'{name,0}') end);
  when 'customers' then
    subject := 'الزبون '||coalesce(a.label,s->>'name','');
    detail := concat_ws('  ·  ',nullif(s->>'area',''),nullif(s->>'category',''),
      case when a.op='update' then 'الاسم السابق '||(a.changes#>>'{name,0}') end);
  when 'bookings' then
    subject := 'حجز '||coalesce(a.label,s->>'name','');
    if a.op='update' then verb := case s->>'status' when 'delivered' then 'سلّم' when 'cancelled' then 'ألغى' else verb end; end if;
    detail := concat_ws('  ·  ',s->>'date',s->>'time',s->>'location');
  else
    if s->>'status'='sent' and a.op in ('insert','update') then verb:='أرسل'; end if;
    subject := coalesce(a.label,'رسالة')||coalesce(' إلى '||customer,'');
    detail := case s->>'status' when 'failed' then 'تعذّر الإرسال' when 'queued' then 'بانتظار الإرسال' else '' end;
  end case;
  if a.tbl in ('payments','transactions') then
    detail := concat_ws('  ·  ',nullif(detail,''),'وصل '||nullif(s->>'receipt_no',''),'تاريخ العملية '||(s->>'date'));
  end if;
  return jsonb_strip_nulls(jsonb_build_object('headline',concat_ws(' ',verb,person,subject),
    'detail',detail,'row_id',a.row_id,'customer_id',cid,'truck_id',tid));
end $$;
revoke all on function app.activity_summary(app.audit_log,text[],text) from public,anon,authenticated;

create or replace function app.activity_page(p app.profiles, p_before bigint) returns jsonb
language plpgsql stable set search_path = '' as $$
declare perms text[];
begin
  perms := app.effective_permissions(p.role,p.permissions);
  return coalesce((
    select jsonb_agg(jsonb_build_object('id',a.id::text,'actor_name',coalesce(a.actor_name,pr.full_name,'النظام'),
      'at',to_char(coalesce(a.action_at,a.at) at time zone 'Asia/Baghdad','YYYY-MM-DD HH24:MI:SS'),
      'table',a.tbl,'op',a.op,'label',coalesce(a.label,'')) ||
      app.activity_summary(a::app.audit_log,perms,coalesce(nullif(btrim(a.actor_name),''),nullif(btrim(pr.full_name),''),'النظام')) order by a.id desc)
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
    left join app.profiles pr on pr.id=a.actor and pr.shop_id=p.shop_id),'[]'::jsonb);
end $$;

revoke all on function app.activity_page(app.profiles,bigint) from public,anon,authenticated;

create or replace function public.api_activity_feed(p_before bigint default null) returns jsonb
language plpgsql security definer set search_path = '' as $$
begin
  return app.activity_page(app.require_member(),p_before);
end $$;
revoke all on function public.api_activity_feed(bigint) from public,anon;
grant execute on function public.api_activity_feed(bigint) to authenticated;

notify pgrst,'reload schema';
commit;
