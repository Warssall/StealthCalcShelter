#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Hard gate: the packaged APK must contain the Kotlin runtime.
#
# A Kotlin app whose dex omits kotlin-stdlib installs fine, opens, and closes
# instantly with no dialog (NoClassDefFoundError on the first Intrinsics call).
# This check exists because that exact regression shipped once.
#
#   ./tools/check_apk_runtime.sh build/manual/release/StealthCalcShelter-release-signed.apk
# ---------------------------------------------------------------------------
set -euo pipefail
APK="${1:?usage: check_apk_runtime.sh <apk>}"
BT="${ANDROID_BUILD_TOOLS:-$HOME/toolchain/android/build-tools}"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT

unzip -o -q "$APK" 'classes*.dex' -d "$TMP"
"$BT/dexdump" -f "$TMP"/classes*.dex > "$TMP/header.txt" 2>/dev/null || true
"$BT/dexdump" -d "$TMP"/classes*.dex > "$TMP/code.txt" 2>/dev/null || true

CLASSES="$(sed -n 's/^class_defs_size *: *//p' "$TMP/header.txt" | head -1)"
echo "class_defs_size: ${CLASSES:-unreadable}"

fail=0
grep -q 'Lkotlin/jvm/internal/Intrinsics' "$TMP/code.txt" \
  || { echo "!! app code makes no Kotlin calls (wrong artefact?)"; fail=1; }
grep -q "Class descriptor  : 'Lkotlin/jvm/internal/Intrinsics;'" "$TMP/code.txt" \
  || { echo "!! kotlin-stdlib is NOT packaged: the app would close at startup"; fail=1; }
grep -q "Class descriptor  : 'Lkotlin/collections/CollectionsKt" "$TMP/code.txt" \
  || { echo "!! kotlin-stdlib collections are NOT packaged"; fail=1; }

if [ "$fail" -ne 0 ]; then
  echo "RESULT: FAILED"
  exit 1
fi
echo "RESULT: OK (kotlin runtime packaged)"
