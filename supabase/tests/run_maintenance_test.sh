#!/usr/bin/env bash
# يختبر supabase/maintenance/*.sql على قاعدة مؤقتة (محلي فقط). المتغيرات: PGHOST PGPORT PGUSER
set -euo pipefail
cd "$(dirname "$0")/.."
export PGHOST="${PGHOST:-/var/run/postgresql}" PGPORT="${PGPORT:-54329}" PGUSER="${PGUSER:-postgres}"
DB="${MK_DB:-mk_test}_maint"
q() { psql -X -q -tA -d "$DB" -c "$1"; }
fail=0
expect() { # الوصف، الاستعلام، القيمة المتوقعة
  local got; got="$(q "$2")"
  if [ "$got" = "$3" ]; then echo "  ✓ $1"; else echo "  ✗ $1 — المتوقع [$3] والفعلي [$got]"; fail=1; fi
}
psql -X -q -v ON_ERROR_STOP=1 -d postgres -c "drop database if exists $DB" -c "create database $DB"
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f tests/local_stub.sql
psql -X -q -v ON_ERROR_STOP=1 --single-transaction -d "$DB" -f setup_all.sql >/dev/null 2>&1
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f tests/maintenance_seed.sql >/dev/null

rows='(select count(*) from app.products p join app.shops s on s.id = p.shop_id where s.name = '"'%s'"')
  + (select count(*) from app.customers c join app.shops s on s.id = c.shop_id where s.name = '"'%s'"')
  + (select count(*) from app.trucks c join app.shops s on s.id = c.shop_id where s.name = '"'%s'"')
  + (select count(*) from app.transactions c join app.shops s on s.id = c.shop_id where s.name = '"'%s'"')
  + (select count(*) from app.payments c join app.shops s on s.id = c.shop_id where s.name = '"'%s'"')
  + (select count(*) from app.outbound_messages c join app.shops s on s.id = c.shop_id where s.name = '"'%s'"')
  + (select count(*) from app.audit_log c join app.shops s on s.id = c.shop_id where s.name = '"'%s'"')'
biz() { printf "select $rows" "$1" "$1" "$1" "$1" "$1" "$1" "$1"; }

echo "== wipe_business_data.sql"
expect "البذور موجودة في المحلين (7 صفوف لكل محل)" "select ($(biz 'WIPE ME')) || ',' || ($(biz 'SMOKE TEST'))" "7,7"
if psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f maintenance/wipe_business_data.sql >/dev/null 2>&1; then
  echo "  ✗ الملف بقيمه الافتراضية يجب أن يرفض"; fail=1
else echo "  ✓ بقيمه الافتراضية يرفض ولا يحذف"; fi
expect "لا شيء حُذف بعد الرفض" "select ($(biz 'WIPE ME'))" "7"

sed -e "s/v_shop_name constant text := '';/v_shop_name constant text := 'WIPE ME';/" \
    -e "s/v_confirm   constant text := 'NO';/v_confirm   constant text := 'YES-WIPE-ALL';/" maintenance/wipe_business_data.sql > /tmp/wipe_test.sql
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f /tmp/wipe_test.sql >/dev/null 2>&1
rm -f /tmp/wipe_test.sql
expect "بيانات WIPE ME صارت صفراً" "select ($(biz 'WIPE ME'))" "0"
expect "بيانات SMOKE TEST سليمة" "select ($(biz 'SMOKE TEST'))" "7"
expect "المحل والمستخدم والجهاز باقون" "select (select count(*) from app.shops where name='WIPE ME') || ',' || (select count(*) from app.profiles p join app.shops s on s.id=p.shop_id where s.name='WIPE ME') || ',' || (select count(*) from app.devices d join app.shops s on s.id=d.shop_id where s.name='WIPE ME')" "1,1,1"
expect "last_run_on أُزيل وبقية إعدادات التذكير باقية" "select coalesce(settings #>> '{reminders,last_run_on}', 'none') || ',' || (settings #>> '{reminders,hour_local}') from app.shops where name='WIPE ME'" "none,8"

echo "== delete_smoke_shop.sql"
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f maintenance/delete_smoke_shop.sql >/dev/null 2>&1
expect "محل SMOKE TEST ومستخدمه اختفيا" "select (select count(*) from app.shops where name='SMOKE TEST') || ',' || (select count(*) from auth.users where email='smoke.m1@example.com') || ',' || ($(biz 'SMOKE TEST'))" "0,0,0"
expect "المحل الآخر ومستخدمه لم يُمسّا" "select (select count(*) from app.shops where name='WIPE ME') || ',' || (select count(*) from auth.users where email='real.m2@example.com') || ',' || (select count(*) from app.profiles)" "1,1,1"
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f maintenance/delete_smoke_shop.sql >/dev/null 2>&1 && echo "  ✓ إعادة التشغيل بلا محل اختبار لا تفشل"

psql -X -q -v ON_ERROR_STOP=1 -d postgres -c "drop database $DB"
[ "$fail" = 0 ] && echo "كل اختبارات الصيانة نجحت" || { echo "فشل بعض اختبارات الصيانة"; exit 1; }
