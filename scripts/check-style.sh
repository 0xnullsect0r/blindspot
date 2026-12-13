#!/usr/bin/env bash
# The colour guard (PLAN §8): no colour, font family or radius defined in app code outside
# ui/theme (and the generated Tokens.kt). Run from the repo root.
set -euo pipefail
src=apps/android/app/src/main/java
bad=$(grep -rnE 'Color\(0x|Color\.(Red|Blue|Green|Black|White|Gray|Yellow|Cyan|Magenta)\b|"#[0-9A-Fa-f]{6}"|FontFamily\(|RoundedCornerShape\([1-9]|CircleShape|shadow\(' "$src" \
  --include='*.kt' | grep -v "/ui/theme/" || true)
if [ -n "$bad" ]; then
  echo "Colour/font/radius defined outside ui/theme:"; echo "$bad"; exit 1
fi
python3 scripts/gen-tokens.py --check
echo "style guard: ok"
