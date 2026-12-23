#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Structural verification of a built APK.  It does NOT run the app (no emulator
# is available in the offline sandbox); it proves that the artefact is a valid,
# correctly signed, framework-only package and that the expected components are
# present.
#
#   ./tools/verify_apk.sh build/manual/debug/StealthCalcShelter-debug-signed.apk
# ---------------------------------------------------------------------------
set -euo pipefail
APK="${1:?usage: verify_apk.sh <apk>}"
SDK="${ANDROID_SDK_ROOT:-$HOME/toolchain/android}"
if [ -x "$SDK/build-tools/aapt2" ]; then BT="$SDK/build-tools"; else BT="$(ls -d "$SDK"/build-tools/*/ | sort -V | tail -1)"; fi
export JAVA_HOME="${JAVA_HOME:-$HOME/jdk/jre17}"
export PATH="$HOME/jdk/bin:$JAVA_HOME/bin:$PATH"

fail=0
check() { if [ "$2" = "OK" ]; then printf '  ✓ %s\n' "$1"; else printf '  ✗ %s (%s)\n' "$1" "$3"; fail=1; fi }

echo "APK: $APK"
[ -f "$APK" ] || { echo "missing file"; exit 1; }
printf '  size: %s\n' "$(du -h "$APK" | cut -f1)"

echo "[signature]"
if "$BT/apksigner" verify "$APK" >/dev/null 2>&1; then check "apksigner verify" OK; else check "apksigner verify" FAIL; fi
"$BT/apksigner" verify --print-certs "$APK" 2>/dev/null | grep -E 'certificate SHA-256' | sed 's/^/  /'

echo "[manifest]"
BADGING="$("$BT/aapt2" dump badging "$APK" 2>/dev/null)"
echo "$BADGING" | grep -E "^package:|^sdkVersion|^targetSdkVersion|^launchable-activity" | sed 's/^/  /'
echo "$BADGING" | grep -q "package: name='es.arena.stealthcalc'" && check "package id" OK || check "package id" FAIL
echo "$BADGING" | grep -q "launchable-activity: name='es.arena.stealthcalc.ui.CalculatorActivity'" && check "launcher activity" OK || check "launcher activity" FAIL
if echo "$BADGING" | grep -q "android.permission.INTERNET"; then check "no INTERNET permission" FAIL; else check "no INTERNET permission" OK; fi
if echo "$BADGING" | grep -q "android.permission.CAMERA"; then check "no CAMERA permission" FAIL; else check "no CAMERA permission" OK; fi

echo "[dex]"
TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
unzip -o -q "$APK" 'classes*.dex' -d "$TMP"
CLASSES="$("$BT/dexdump" -f "$TMP"/classes*.dex 2>/dev/null | grep -c 'Class descriptor' || true)"
echo "  classes: $CLASSES"
[ "$CLASSES" -gt 100 ] && check "dex content" OK || check "dex content" FAIL
"$BT/dexdump" -f "$TMP"/classes*.dex 2>/dev/null | grep 'Class descriptor' | sed "s/.*: '//; s/';//" | sort -u > "$TMP/classes.txt"
for c in CalculatorActivity CalculatorScreen VaultScreen ToolsSheet SettingsScreen LockScreen GateScreen AppLockManager ApkValidator VirtualAppStore TextExpressionEngine EquationSolver; do
  if grep -q "/${c};" "$TMP/classes.txt"; then
    printf '  ✓ class %s\n' "$c"
  else
    printf '  ✗ class %s missing\n' "$c"; fail=1
  fi
done

# Kotlin runtime: a dex that calls Kotlin.* without defining it closes the process on the first
# method that runs (silent crash, no dialog).  Stats must always ship kotlin-stdlib.
if grep -q 'Lkotlin/jvm/internal/Intrinsics' "$TMP/classes.txt" || \
   "$BT/dexdump" -d "$TMP"/classes*.dex 2>/dev/null | grep -q 'Lkotlin/jvm/internal/Intrinsics'; then
  if grep -q 'kotlin/jvm/internal/Intrinsics' "$TMP/classes.txt"; then
    check "kotlin-stdlib packaged" OK
  else
    printf '  ✗ kotlin-stdlib referenced but NOT packaged (app would crash at startup)\n'; fail=1
  fi
else
  printf '  ✗ Kotlin runtime absent from the dex (app would crash at startup)\n'; fail=1
fi

echo "[resources]"
unzip -l "$APK" | grep -q 'res/mipmap-anydpi-v26/ic_launcher.xml' && check "adaptive icon" OK || check "adaptive icon" FAIL
unzip -l "$APK" | grep -q 'res/xml/data_extraction_rules.xml' && check "backup exclusion rules" OK || check "backup exclusion rules" FAIL
if unzip -l "$APK" | grep -qE 'classes[0-9]*\.dex'; then check "dex packaged" OK; else check "dex packaged" FAIL; fi

echo
if [ "$fail" -eq 0 ]; then echo "RESULT: OK"; else echo "RESULT: FAILURES"; exit 1; fi
