#!/usr/bin/env bash
# كل فحوص الباكند محلياً على PostgreSQL عادي (للتطوير فقط). المتغيرات: PGHOST PGPORT PGUSER MK_DB DENO
#  1) تطبيق ملفات الهجرة الخمسة ثم إعادتها (idempotent) + verify.sql
#  2) setup_all.sql: مطابق للمجمَّع من الهجرات، ويعمل في معاملة واحدة، وقابل لإعادة التشغيل، + verify.sql
#  3) سكربتات الصيانة
#  4) الاختبار الدخاني الكامل على المحاكي (يحتاج deno؛ يُتخطى إن لم يوجد)
set -euo pipefail
cd "$(dirname "$0")/.."
export PGHOST="${PGHOST:-/var/run/postgresql}" PGPORT="${PGPORT:-54329}" PGUSER="${PGUSER:-postgres}"
DB="${MK_DB:-mk_test}"
fresh() { psql -X -q -v ON_ERROR_STOP=1 -d postgres -c "drop database if exists $1" -c "create database $1" 2>/dev/null
          psql -X -q -v ON_ERROR_STOP=1 -d "$1" -f tests/local_stub.sql; }
summary() { psql -X -q -tA -d "$1" -f tests/verify.sql | head -1; }

echo "== 1) الهجرات (مرتين) + verify"
fresh "$DB"
for pass in 1 2; do
  for f in migrations/*.sql; do psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f "$f" >/dev/null 2>&1 || { echo "فشل $f في المرور $pass"; exit 1; }; done
done
s="$(summary "$DB")"; echo "$s"; case "$s" in *" 0 فشل"*) ;; *) psql -X -d "$DB" -f tests/verify.sql | grep -E '\| f ' || true; exit 1;; esac

echo "== 2) setup_all.sql"
./build_setup.sh /tmp/setup_all.check.sql
diff -q /tmp/setup_all.check.sql setup_all.sql >/dev/null && echo "محدَّث (مطابق للهجرات)" || { echo "setup_all.sql قديم: شغّل ./build_setup.sh"; exit 1; }
rm -f /tmp/setup_all.check.sql
fresh "${DB}_all"
psql -X -q -v ON_ERROR_STOP=1 --single-transaction -d "${DB}_all" -f setup_all.sql >/dev/null 2>&1 || { echo "فشل setup_all.sql"; exit 1; }
psql -X -q -v ON_ERROR_STOP=1 --single-transaction -d "${DB}_all" -f setup_all.sql >/dev/null 2>&1 || { echo "فشلت إعادة تشغيل setup_all.sql"; exit 1; }
s="$(summary "${DB}_all")"; echo "$s"; case "$s" in *" 0 فشل"*) ;; *) exit 1;; esac
psql -X -q -d postgres -c "drop database ${DB}_all"

echo "== 3) سكربتات الصيانة"
tests/run_maintenance_test.sh | tail -3

echo "== 4) الاختبار الدخاني على المحاكي"
if [ -n "${DENO:-}" ] || command -v deno >/dev/null 2>&1; then
  tests/run_smoke_local.sh | grep -E "الملخص|✗|رمز خروج"
  SHIM_REJECT_INVALID_TLD=1 tests/run_smoke_local.sh | grep -E "الملخص|✗|رمز خروج"
else
  echo "تخطّي: deno غير موجود (ثبّته أو ضع المتغير DENO)"
fi
echo "== انتهى بنجاح"
