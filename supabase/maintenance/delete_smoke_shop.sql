-- المخزن — تنظيف بيانات الاختبار الدخاني (tests/smoke.js).
--
-- يحذف نهائياً كل محل اسمه بالضبط «SMOKE TEST» مع كل بياناته ومستخدميه (وحساباتهم في Auth).
-- آمن: لا يلمس أي محل باسم آخر، ويتوقف إن وجد أكثر من 5 محلات بهذا الاسم.
-- شغّله في محرر SQL (دور postgres) بعد انتهاء الاختبار. إعادة تشغيله لا تضر.

do $$
declare
  v_shops uuid[];
  v_users uuid[];
begin
  select array_agg(id) into v_shops from app.shops where name = 'SMOKE TEST';
  if v_shops is null then
    raise notice 'لا يوجد محل اسمه SMOKE TEST: لا شيء للحذف';
    return;
  end if;
  if cardinality(v_shops) > 5 then
    raise exception 'عدد غير متوقع من محلات الاختبار (%)، توقف احتياطاً', cardinality(v_shops);
  end if;
  select coalesce(array_agg(id), '{}') into v_users from app.profiles where shop_id = any (v_shops);

  delete from app.audit_log         where shop_id = any (v_shops);
  delete from app.outbound_messages where shop_id = any (v_shops);
  delete from app.payments          where shop_id = any (v_shops);
  delete from app.transactions      where shop_id = any (v_shops);
  delete from app.trucks            where shop_id = any (v_shops);
  delete from app.customers         where shop_id = any (v_shops);
  delete from app.products          where shop_id = any (v_shops);
  delete from app.devices           where shop_id = any (v_shops);
  delete from app.profiles          where shop_id = any (v_shops);
  delete from auth.users            where id = any (v_users);
  delete from app.shops             where id = any (v_shops);
  raise notice 'حُذف % محل اختبار و % مستخدماً', cardinality(v_shops), cardinality(v_users);
end $$;

-- النتيجة المتوقعة: الرقمان صفر
select (select count(*) from app.shops where name = 'SMOKE TEST') as smoke_shops_left,
       (select count(*) from auth.users where email like 'smoke.%' or email like 'makhzan.smoke@%') as smoke_auth_users_left;
