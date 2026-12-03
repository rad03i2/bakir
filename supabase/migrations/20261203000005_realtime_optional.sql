-- ============================================================================
-- المخزن (Makhzan) — الملف 5 من 5 (اختياري): إشعار فوري للأجهزة عبر Supabase Realtime
--
-- بعد كل push ناجح يبثّ الخادم حدث "changed" على قناة خاصة اسمها shop:<shop_id>
-- (انظر app.notify_shop في الملف 1). الأجهزة المشتركة في القناة تسحب فوراً بدل انتظار الدورة الدورية.
-- هذا الملف يضيف فقط سياسة السماح بالاستماع. إن فشل أو تم تخطيه فلا يتأثر شيء:
-- التطبيقات تسحب دورياً كل 15–30 ثانية على أي حال.
-- ============================================================================

-- هل يحق للمستخدم الاستماع لهذه القناة؟ (قناة محله فقط)
create or replace function public.rt_can_listen(p_topic text) returns boolean
language plpgsql security definer set search_path = '' as $$
declare p app.profiles;
begin
  select * into p from app.profiles where id = auth.uid() and active;
  return found and p_topic = 'shop:' || p.shop_id::text;
end $$;
revoke all on function public.rt_can_listen(text) from public, anon, authenticated, service_role;
grant execute on function public.rt_can_listen(text) to authenticated;

do $$
begin
  if to_regclass('realtime.messages') is null then
    raise notice 'realtime.messages not found: realtime broadcast skipped (polling is used)';
  elsif not exists (select 1 from pg_policies
                     where schemaname = 'realtime' and tablename = 'messages'
                       and policyname = 'makhzan_listen_shop_channel') then
    execute $p$
      create policy makhzan_listen_shop_channel on realtime.messages
        for select to authenticated
        using (public.rt_can_listen(realtime.topic()))
    $p$;
  end if;
exception when others then
  raise notice 'realtime policy skipped: %', sqlerrm;
end $$;

notify pgrst, 'reload schema';
