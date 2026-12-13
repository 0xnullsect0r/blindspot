#!/usr/bin/env bash
# The no-GMS guard (PLAN §13 M0): fails if any Google Play Services or Play Core class is in a
# build's dex, in either flavour. Usage: scripts/check-no-gms.sh <apk|aab>...
set -euo pipefail
status=0
for f in "$@"; do
  tmp=$(mktemp -d)
  unzip -q -o "$f" '*.dex' -d "$tmp" 2>/dev/null || true
  hits=$(grep -l -a -E 'Lcom/google/android/(gms|play)/' $(find "$tmp" -name '*.dex') 2>/dev/null || true)
  if [ -n "$hits" ]; then
    echo "FAIL $f contains Google Play Services / Play classes:"
    for d in $hits; do grep -a -o -E 'Lcom/google/android/(gms|play)/[A-Za-z0-9/$_]+' "$d" | sort -u | head -5; done
    status=1
  else
    echo "ok   $f: no com.google.android.gms / com.google.android.play classes"
  fi
  rm -rf "$tmp"
done
exit $status
