#!/usr/bin/env bash
# يجمع migrations/*.sql في ملف واحد setup_all.sql للصق والتشغيل مرة واحدة في محرر SQL.
# المصدر الأصلي يبقى migrations/ (متوافق مع Supabase CLI)؛ هذا الملف مولَّد فلا تعدّله يدوياً.
set -euo pipefail
cd "$(dirname "$0")"
out="${1:-setup_all.sql}"
{
  echo "-- المخزن (Makhzan) — إعداد Supabase كاملاً في ملف واحد (مولَّد من migrations/*.sql بواسطة build_setup.sh)."
  echo "-- يعمل كله أو لا يعمل شيء (معاملة واحدة)، وآمن إعادة تشغيله."
  for f in migrations/*.sql; do
    echo
    echo "-- ###################### $(basename "$f") ######################"
    cat "$f"
  done
} > "$out"
