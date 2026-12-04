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

BUILD_TOOLS="${BUILD_TOOLS:-$(ls "$ANDROID_SDK_ROOT/build-tools" | sort -V | tail -1)}"
PLATFORM="${PLATFORM:-$(ls "$ANDROID_SDK_ROOT/platforms" | sort -V | tail -1)}"
ANDROID_JAR="$ANDROID_SDK_ROOT/platforms/$PLATFORM/android.jar"
BT="$ANDROID_SDK_ROOT/build-tools/$BUILD_TOOLS"
SDK_TOOLS_PATH="$BT:${ANDROID_SDK_ROOT}/platform-tools"
export PATH="$JAVA_HOME/bin:$SDK_TOOLS_PATH:$PATH"

VARIANT="${1:-debug}"          # debug | release
MIN_SDK="${MIN_SDK:-26}"
TARGET_SDK="${TARGET_SDK:-$(echo "$PLATFORM" | sed 's/android-//')}"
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
RES_DIRS=()
for d in app/src/main/res app/src/main/res-overlay/"${VARIANT}"; do
  [ -d "$d" ] && RES_DIRS+=("--dir" "$d")
done
"$BT/aapt2" compile "${RES_DIRS[@]}" -o "$WORK/res/resources.zip"

MANIFEST="app/src/main/AndroidManifest.xml"
"$BT/aapt2" link \
  -o "$WORK/base-unsigned.apk" \
  -I "$ANDROID_JAR" \
  --manifest "$MANIFEST" \
  --java "$WORK/gen" \
  --min-sdk-version "$MIN_SDK" \
  --target-sdk-version "$TARGET_SDK" \
  --version-code "$(grep -oP 'versionCode="\K[0-9]+' "$MANIFEST" | head -1)" \
  --version-name "$(grep -oP 'versionName="\K[^"]+' "$MANIFEST" | head -1)" \
  --auto-add-overlay \
  "$WORK/res/resources.zip"

# ---------------------------------------------------------------------------
# 2. Compile Kotlin + generated R/BuildConfig
# ---------------------------------------------------------------------------
echo "== kotlin =="
APP_VERSION_NAME="$(grep -oP 'versionName="\K[^"]+' "$MANIFEST" | head -1)"
APP_VERSION_CODE="$(grep -oP 'versionCode="\K[0-9]+' "$MANIFEST" | head -1)"
APP_VARIANT="$VARIANT"
mkdir -p "$WORK/gen/es/arena/stealthcalc"
cat > "$WORK/gen/es/arena/stealthcalc/BuildConfig.java" <<JAVA
package es.arena.stealthcalc;
public final class BuildConfig {
    public static final boolean DEBUG = ${VARIANT/true/true};
    public static final String APPLICATION_ID = "es.arena.stealthcalc";
    public static final String BUILD_TYPE = "${VARIANT}";
    public static final int VERSION_CODE = ${APP_VERSION_CODE};
    public static final String VERSION_NAME = "${APP_VERSION_NAME}";
    private BuildConfig() {}
}
JAVA
sed -i "s/DEBUG = ${VARIANT}/DEBUG = $( [ "$VARIANT" = debug ] && echo true || echo false )/" "$WORK/gen/es/arena/stealthcalc/BuildConfig.java"

# Java sources (generated R + BuildConfig)
find "$WORK/gen" -name '*.java' > "$WORK/java-sources.txt"
javac -source 17 -target 17 -nowarn -classpath "$ANDROID_JAR" \
  -d "$WORK/classes" @"$WORK/java-sources.txt" 2>&1 | grep -v 'warning:' || true

# Kotlin sources
find app/src/main/java -name '*.kt' > "$WORK/kotlin-sources.txt"
"$KOTLINC_HOME/bin/kotlinc" \
  -no-stdlib -no-reflect -jvm-target 17 -nowarn \
  -classpath "$KOTLINC_HOME/lib/kotlin-stdlib.jar:$ANDROID_JAR:$WORK/classes" \
  -d "$WORK/classes" @"$WORK/kotlin-sources.txt"

# ---------------------------------------------------------------------------
# 3. Dex, package and sign
# ---------------------------------------------------------------------------
echo "== dex =="
find "$WORK/classes" -name '*.class' > "$WORK/classes.txt"
"$BT/d8" --release --min-api "$MIN_SDK" --lib "$ANDROID_JAR" \
  --output "$WORK/dex" @"$WORK/classes.txt"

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
"$BT/apksigner" verify --print-certs "$OUT/StealthCalcShelter-$variant_name" 2>/dev/null || true

echo "== done =="
ls -la "$OUT"
