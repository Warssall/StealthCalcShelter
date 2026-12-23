#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# StealthCalcShelter — reproducible offline build pipeline.
#
# The sandbox used to develop this project has no access to Google Maven or
# Maven Central and no Android SDK.  This script therefore builds the APK with
# the official Android build tools (aapt2, d8, apksigner) and the official
# Kotlin compiler, without Gradle, exactly like `gradlew assembleDebug` would.
# On any normal machine `./gradlew assembleRelease` remains the canonical path.
#
# Requirements (either local or provided by the bootstrap step):
#   * JDK 17            ($JAVA_HOME)
#   * Kotlin compiler   ($KOTLINC_HOME)          — official kotlinc 2.x
#   * Android SDK       ($ANDROID_SDK_ROOT)      — build-tools + platforms
# ---------------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

JAVA_HOME="${JAVA_HOME:?set JAVA_HOME to a JDK 17 installation}"
KOTLINC_HOME="${KOTLINC_HOME:?set KOTLINC_HOME to the official kotlinc distribution}"
ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:?set ANDROID_SDK_ROOT to an Android SDK}"

# Resolve build-tools and the platform jar.  Both a regular SDK layout
# (<sdk>/build-tools/<version>/) and the flattened layout used by the offline
# sandbox (<sdk>/build-tools/) are supported.
if [ -x "$ANDROID_SDK_ROOT/build-tools/aapt2" ]; then
  BUILD_TOOLS="${BUILD_TOOLS:-flat}"
  BT="$ANDROID_SDK_ROOT/build-tools"
else
  BUILD_TOOLS="${BUILD_TOOLS:-$(ls "$ANDROID_SDK_ROOT/build-tools" 2>/dev/null | sort -V | tail -1)}"
  BT="$ANDROID_SDK_ROOT/build-tools/$BUILD_TOOLS"
fi
if [ -n "${PLATFORM:-}" ] && [ -f "$ANDROID_SDK_ROOT/platforms/$PLATFORM/android.jar" ]; then
  :
elif [ -f "$ANDROID_SDK_ROOT/platform/android.jar" ]; then
  PLATFORM="platform"
elif [ -f "$ANDROID_SDK_ROOT/platforms/android.jar" ]; then
  PLATFORM=""
else
  PLATFORM="${PLATFORM:-$(ls "$ANDROID_SDK_ROOT/platforms" 2>/dev/null | sort -V | tail -1)}"
fi
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/$PLATFORM/android.jar"
[ -f "$ANDROID_JAR" ] || ANDROID_JAR="$ANDROID_SDK_ROOT/platform/android.jar"
SDK_TOOLS_PATH="$BT:${ANDROID_SDK_ROOT}/platform-tools"
export PATH="$JAVA_HOME/bin:$SDK_TOOLS_PATH:$PATH"

VARIANT="${1:-debug}"          # debug | release
MIN_SDK="${MIN_SDK:-26}"
TARGET_SDK="${TARGET_SDK:-35}"
COMPILE_MIN_SDK="$MIN_SDK"
# A real debug variant: aapt2 injects android:debuggable="true" (the Gradle path does the same
# through the debug buildType). The release variant stays non-debuggable.
if [ "$VARIANT" = "debug" ]; then
  DEBUG_MODE_FLAG="--debug-mode"
else
  DEBUG_MODE_FLAG=""
fi
OUT="$ROOT/build/manual/$VARIANT"
WORK="$ROOT/build/manual/work-$VARIANT"
rm -rf "$OUT" "$WORK"
mkdir -p "$OUT" "$WORK"/{res,gen,classes,dex}

echo "== toolchain =="
echo "JDK          : $("$JAVA_HOME/bin/java" -version 2>&1 | head -1)"
echo "aapt2        : $("$BT/aapt2" version)"
echo "build-tools  : $BUILD_TOOLS  platform: $PLATFORM"
echo "kotlinc      : $("$KOTLINC_HOME/bin/kotlinc" -version 2>&1 | head -1)"

# ---------------------------------------------------------------------------
# 1. Compile and link resources (AAPT2)
# ---------------------------------------------------------------------------
echo "== resources =="
# AAPT2 compiles one resource directory at a time; multiple directories are merged by `link`.
RES_INPUTS=()
for d in src/main/res src/main/res-overlay/"${VARIANT}"; do
  if [ -d "$d" ]; then
    name="$(basename "$d")-$(echo "$d" | cksum | cut -d' ' -f1)"
    "$BT/aapt2" compile --dir "$d" -o "$WORK/res/$name.zip"
    RES_INPUTS+=("$WORK/res/$name.zip")
  fi
done

MANIFEST="src/main/AndroidManifest.xml"
"$BT/aapt2" link \
  -o "$WORK/base-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST" \
  --java "$WORK/gen" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "${VERSION_CODE:-101}" \
  --version-name "${VERSION_NAME:-1.0.1}" \
  --no-version-vectors \
  --auto-add-overlay \
  ${DEBUG_MODE_FLAG} \
  "${RES_INPUTS[@]}"

# ---------------------------------------------------------------------------
# 2. Compile Kotlin + generated R/BuildConfig
# ---------------------------------------------------------------------------
echo "== kotlin =="
# The Kotlin UI only references resources from the manifest, so no generated R/BuildConfig class is
# required: keeping it out avoids depending on a JDK javac (the offline dev sandbox ships a JRE).
mkdir -p "$WORK/classes"

# Kotlin sources
find src/main/java -name '*.kt' > "$WORK/kotlin-sources.txt"
"$KOTLINC_HOME/bin/kotlinc" \
  -no-stdlib -no-reflect -jvm-target 17 -nowarn \
  -classpath "$KOTLINC_HOME/lib/kotlin-stdlib.jar:$ANDROID_JAR" \
  -d "$WORK/classes" @"$WORK/kotlin-sources.txt"

# ---------------------------------------------------------------------------
# 3. Dex, package and sign
# ---------------------------------------------------------------------------
echo "== dex =="
find "$WORK/classes" -name '*.class' > "$WORK/classes.txt"

# The Kotlin standard library is a hard runtime dependency: every Kotlin method starts with an
# `Intrinsics` null-check, so shipping the app classes without kotlin-stdlib makes the process die
# on the very first call (a silent close, no dialog).  It must be dexed into the APK.
#
# Older kotlinc distributions ship stdlib as `lib/kotlin-stdlib.jar`; from Kotlin 2.x the JVM
# distribution bundles the shaded `lib/kotlin-stdlib-2.x.jar` / `kotlin-runner.jar` layout, so the
# exact file is resolved instead of assumed.  `-no-stdlib` above only disables the *compile-time*
# implicit classpath; the runtime copy still has to be packaged here.
KOTLIN_STDLIB="${KOTLIN_STDLIB_JAR:-}"
if [ -z "$KOTLIN_STDLIB" ]; then
  for candidate in \
    "$KOTLINC_HOME/lib/kotlin-stdlib.jar" \
    "$KOTLINC_HOME/lib/kotlin-stdlib-"*".jar"; do
    if [ -f "$candidate" ]; then KOTLIN_STDLIB="$candidate"; break; fi
  done
fi
if [ -z "$KOTLIN_STDLIB" ] || [ ! -f "$KOTLIN_STDLIB" ]; then
  echo "!! kotlin-stdlib.jar not found under $KOTLINC_HOME/lib" >&2
  echo "   Set KOTLIN_STDLIB_JAR to the stdlib jar that matches the compiler." >&2
  exit 1
fi
echo "kotlin-stdlib: $KOTLIN_STDLIB"

# `-no-stdlib` at compile time means the app classes were compiled against the stdlib API but the
# classes live in the stdlib jar; d8 needs both on its input list.
append_jar_classes() {
  local jar="$1"
  unzip -Z1 "$jar" 2>/dev/null | grep -E '^[^/].*\.class$' | grep -v '^META-INF/' | \
    while read -r entry; do printf '%s!%s\n' "$jar" "$entry"; done >> "$WORK/jar-classes.txt"
}

rm -f "$WORK/jar-classes.txt"
# d8 accepts .class files inside jars directly when given the jar; it also accepts jar paths in the
# argument list, so the stdlib jar itself is simply appended.
: > "$WORK/d8-inputs.txt"
cat "$WORK/classes.txt" >> "$WORK/d8-inputs.txt"
printf '%s\n' "$KOTLIN_STDLIB" >> "$WORK/d8-inputs.txt"

# The offline sandbox ships d8 without R8's shrinker: `--release` keeps debug assertions out but
# tree-shaking/obfuscation are only applied by Gradle + R8 in the canonical build.
"$BT/d8" --release --min-api "$MIN_SDK" --lib "$ANDROID_JAR" \
  --output "$WORK/dex" @"$WORK/d8-inputs.txt"

# Fail the build rather than ship an APK that cannot start: the stdlib must be in the dex.
DEX_CLASSES="$("$BT/dexdump" -f "$WORK/dex/classes.dex" 2>/dev/null | sed -n 's/^class_defs_size *: *//p')"
if [ -z "$DEX_CLASSES" ]; then
  echo "!! dex verification failed (unreadable dex header)" >&2
  exit 1
fi
# Every Kotlin method starts with an Intrinsics null-check, so a dex without it cannot run.
# (dexdump is dumped to a file first: `grep -q` closes the pipe early and, with `pipefail`, the
# resulting SIGPIPE would make this check fail even when the class is present.)
"$BT/dexdump" -d "$WORK/dex/classes.dex" 2>/dev/null > "$WORK/dex-dump.txt" || true
if ! grep -q 'Lkotlin/jvm/internal/Intrinsics' "$WORK/dex-dump.txt"; then
  echo "!! kotlin-stdlib is missing from the dex: the app would crash at startup" >&2
  exit 1
fi
if ! grep -q 'Lkotlin/collections/CollectionsKt' "$WORK/dex-dump.txt"; then
  echo "!! stdlib collection helpers missing from the dex" >&2
  exit 1
fi
echo "dex classes: $DEX_CLASSES"

cp "$WORK/base-unsigned.apk" "$WORK/app.apk"
( cd "$WORK/dex" && zip -q -X "$WORK/app.apk" classes.dex )

"$BT/zipalign" -f -p 4 "$WORK/app.apk" "$WORK/app-aligned.apk"

echo "== signing =="
KS="$ROOT/keystore/stealthcalc-release.jks"
if [ ! -f "$KS" ]; then
  echo "!! signing keystore not found, generating a development key"
  mkdir -p "$ROOT/keystore"
  keytool -genkeypair -keystore "$KS" -storepass stealthcalc -keypass stealthcalc \
    -alias stealthcalc -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=StealthCalcShelter, O=StealthCalcShelter, C=ES" >/dev/null 2>&1
fi
cp "$WORK/app-aligned.apk" "$OUT/StealthCalcShelter-$VARIANT-unsigned.apk"
"$BT/apksigner" sign \
  --ks "$KS" --ks-pass pass:stealthcalc --key-pass pass:stealthcalc \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --out "$OUT/StealthCalcShelter-$VARIANT-signed.apk" \
  "$WORK/app-aligned.apk"
"$BT/apksigner" verify --print-certs "$OUT/StealthCalcShelter-$VARIANT-signed.apk"

echo "== done =="
ls -la "$OUT"
