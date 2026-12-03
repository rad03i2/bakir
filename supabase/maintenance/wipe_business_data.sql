-- المخزن — مسح بيانات العمل لمحل واحد قبل التسليم (إزالة بيانات التجربة).
--
-- يحذف نهائياً من المحل المحدَّد: الأصناف والزبائن والشاحنات والحركات والدفعات والرسائل وسجل التدقيق.
-- يُبقي: المحل نفسه وإعداداته، والمستخدمين وصلاحياتهم، والأجهزة.
-- ⚠ لا رجعة فيه، ولا تغطيه نسخة احتياطية في الخطة المجانية.
-- ⚠ بعد التشغيل امسح البيانات المحلية على كل جهاز (إعادة تثبيت التطبيق أو «مسح البيانات»)،
--   وإلا سيعيد الجهاز رفع بياناته القديمة إلى الخادم.
--
-- للاستعمال: عدّل السطرين التاليين ثم شغّل الملف كله مرة واحدة.
--   v_shop_name = الاسم الحرفي للمحل  |  v_confirm = YES-WIPE-ALL  (أي قيمة أخرى = لا يحذف شيئاً)

do $$
declare
  v_shop_name constant text := '';
  v_confirm   constant text := 'NO';
  v_ids uuid[];
  v_shop uuid;
begin
  if v_confirm <> 'YES-WIPE-ALL' then
    raise exception 'لم يُحذف شيء: ضع v_confirm = YES-WIPE-ALL بعد التأكد من اسم المحل';
  end if;
  select array_agg(id) into v_ids from app.shops where name = v_shop_name;
  if v_ids is null then
    raise exception 'لا يوجد محل بالاسم "%"', v_shop_name;
  end if;
  if cardinality(v_ids) <> 1 then
    raise exception 'يوجد % محلات بالاسم "%": أوقفت العملية احتياطاً', cardinality(v_ids), v_shop_name;
  end if;
  v_shop := v_ids[1];

  delete from app.audit_log         where shop_id = v_shop;
  delete from app.outbound_messages where shop_id = v_shop;
  delete from app.payments          where shop_id = v_shop;
  delete from app.transactions      where shop_id = v_shop;
  delete from app.trucks            where shop_id = v_shop;
  delete from app.customers         where shop_id = v_shop;
  delete from app.products          where shop_id = v_shop;
  -- إعادة التذكير اليومي كي لا يُحسب «تم اليوم» من تشغيل سابق
  update app.shops
     set settings = settings #- '{reminders,last_run_on}'
   where id = v_shop;
  raise notice 'مُسحت بيانات المحل "%"', v_shop_name;
end $$;
