#!/usr/bin/env bash
# يشغّل tests/smoke.js على المحاكي المحلي (tests/shim) فوق قاعدة مؤقتة — محلي فقط.
# يتطلب: PostgreSQL محلياً (PGHOST PGPORT PGUSER) و deno (المتغير DENO أو في PATH).
# اختياري: SHIM_REJECT_INVALID_TLD=1 لتجربة مسار «Auth يرفض البريد الوهمي».  SMOKE_SKIP_EDGE=1 لتخطي دوال Edge.
set -euo pipefail
cd "$(dirname "$0")/.."
export PGHOST="${PGHOST:-/var/run/postgresql}" PGPORT="${PGPORT:-54329}" PGUSER="${PGUSER:-postgres}"
DENO="${DENO:-deno}"
PORT="${SHIM_PORT:-54399}"
DB="${MK_DB:-mk_test}_smoke"
ANON="anon-test-key"; SERVICE="service-test-key"
URL="http://127.0.0.1:$PORT"
EMAIL="makhzan.smoke@example.com"; PASS="Smoke-local-$RANDOM$RANDOM"

psql -X -q -v ON_ERROR_STOP=1 -d postgres -c "drop database if exists $DB" -c "create database $DB" 2>/dev/null
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f tests/local_stub.sql
psql -X -q -v ON_ERROR_STOP=1 --single-transaction -d "$DB" -f setup_all.sql >/dev/null 2>&1

MK_DB="$DB" SHIM_PORT="$PORT" SHIM_ANON_KEY="$ANON" SHIM_SERVICE_KEY="$SERVICE" \
  "$DENO" run --allow-net --allow-env --allow-read --allow-write=/var/run/postgresql tests/shim/local_supabase_shim.ts > "${TMPDIR:-/tmp}/makhzan_shim.log" 2>&1 &
SHIM_PID=$!
cleanup() { kill "$SHIM_PID" 2>/dev/null || true; [ "${KEEP_DB:-0}" = 1 ] || psql -X -q -d postgres -c "drop database if exists $DB" >/dev/null 2>&1 || true; }
trap cleanup EXIT

# انتظار جاهزية المحاكي بلا sleep (إعادة محاولة curl)
curl -s -o /dev/null --retry 60 --retry-connrefused --retry-delay 1 -H "apikey: $ANON" -X POST "$URL/rest/v1/rpc/api_ping" -d '{}' -H 'Content-Type: application/json'

# كما سيفعل الوكيل في لوحة Supabase: إنشاء مستخدم Auth ثم تهيئته مديراً لمحل «SMOKE TEST»
curl -s -f -X POST "$URL/auth/v1/admin/users" -H "apikey: $SERVICE" -H "Authorization: Bearer $SERVICE" -H 'Content-Type: application/json' \
  -d "{\"email\":\"$EMAIL\",\"password\":\"$PASS\",\"email_confirm\":true}" > /dev/null
psql -X -q -tA -v ON_ERROR_STOP=1 -d "$DB" -c "select app.bootstrap_first_manager('$EMAIL', 'SMOKE TEST', 'Smoke Manager')" | cut -c1-120

SMOKE_URL="$URL" SMOKE_KEY="$ANON" SMOKE_EMAIL="$EMAIL" SMOKE_PASSWORD="$PASS" \
  "$DENO" run --allow-net --allow-env tests/smoke.js > "${TMPDIR:-/tmp}/makhzan_smoke.out" 2>&1 && rc=0 || rc=$?
python3 - "${TMPDIR:-/tmp}/makhzan_smoke.out" <<'PY'
import json, sys
text = open(sys.argv[1], encoding="utf-8").read()
line = next((l for l in text.splitlines() if l.startswith("SMOKE REPORT ")), None)
if line is None:
    print(text[-3000:]); sys.exit(2)
r = json.loads(line[len("SMOKE REPORT "):])
print("الملخص:", r["summary"])
print("المعلومات:", json.dumps(r["info"], ensure_ascii=False))
for f in r["failed"]:
    print("  ✗", f["n"], f["name"], "—", f.get("detail"))
print("عيّنات أخطاء HTTP:")
for s in r["http_error_samples"]:
    print("  ", s)
PY
echo "== رمز خروج الاختبار: $rc"

# قبل التنظيف: مستخدمو Auth الذين أنشأهم الاختبار
if [ "${KEEP_DB:-0}" = 1 ]; then psql -X -q -tA -d "$DB" -c "select email from auth.users order by email"; fi
# التنظيف بالسكربت الحقيقي
psql -X -q -tA -d "$DB" -f maintenance/delete_smoke_shop.sql 2>&1 | tail -1
exit "$rc"
