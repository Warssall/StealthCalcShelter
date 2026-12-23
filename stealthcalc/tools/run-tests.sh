#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Offline unit-test runner.
#
# `./gradlew test` is the canonical path (the tests are plain JUnit 4 and need
# nothing else).  This script exists because the development sandbox cannot
# reach Maven Central, so it compiles `tools/junitlite` — a small, source-only
# subset of the JUnit 4 API plus a reflective runner — and executes exactly the
# same test sources that Gradle would run.
#
#   ./tools/run-tests.sh
#
# Exit code 0 means every test passed.
# ---------------------------------------------------------------------------
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-$HOME/jdk/jre17}"
export PATH="$HOME/jdk/bin:$JAVA_HOME/bin:$PATH"
KC="${KOTLINC_HOME:-$HOME/kc2/package}"
SDK="${ANDROID_SDK_ROOT:-$HOME/toolchain/android}"
if [ -f "$SDK/platform/android.jar" ]; then
  AJ="$SDK/platform/android.jar"
else
  AJ="$(ls -d "$SDK"/platforms/*/ | sort -V | tail -1)android.jar"
fi
OUT="${TEST_OUT:-$ROOT/build/test-jvm}"
rm -rf "$OUT"
mkdir -p "$OUT/lite" "$OUT/main" "$OUT/runner"

echo "== junit-lite =="
"$KC/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 -nowarn \
  -classpath "$KC/lib/kotlin-stdlib.jar" -d "$OUT/lite" tools/junitlite/JUnitLite.kt

echo "== production sources under test =="
"$KC/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 -nowarn \
  -classpath "$KC/lib/kotlin-stdlib.jar:$AJ:$OUT/lite" -d "$OUT/main" \
  src/main/java/es/arena/stealthcalc/calculator/TextExpressionEngine.kt \
  src/main/java/es/arena/stealthcalc/calculator/ExpressionEditor.kt \
  src/main/java/es/arena/stealthcalc/calculator/ExactEngineBridge.kt \
  src/main/java/es/arena/stealthcalc/calculator/EquationSolver.kt \
  src/main/java/es/arena/stealthcalc/calculator/MatrixMath.kt \
  src/main/java/es/arena/stealthcalc/calculator/UnitsAndConstants.kt \
  src/main/java/es/arena/stealthcalc/calculator/GraphMath.kt \
  src/main/java/es/arena/stealthcalc/core/security/VaultSessionCore.kt \
  src/main/java/es/arena/stealthcalc/core/security/VaultSessionManager.kt \
  src/main/java/es/arena/stealthcalc/core/security/VaultCryptoEngine.kt \
  src/main/java/es/arena/stealthcalc/core/security/DiscreetAccessGate.kt \
  src/main/java/es/arena/stealthcalc/core/security/AppLockPolicy.kt \
  $(find src/main/java/es/arena/stealthcalc/core/engine -name '*.kt' | sort)

echo "== tests =="
"$KC/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 -nowarn \
  -classpath "$KC/lib/kotlin-stdlib.jar:$AJ:$OUT/lite:$OUT/main" -d "$OUT/main" \
  $(find src/test/java -name '*.kt' | sort)

echo "== runner =="
"$KC/bin/kotlinc" -no-stdlib -no-reflect -jvm-target 17 -nowarn \
  -classpath "$KC/lib/kotlin-stdlib.jar:$OUT/lite" -d "$OUT/runner" tools/junitlite/Runner.kt

CLASSES=(
  es.arena.stealthcalc.calculator.ExpressionEngineTest
  es.arena.stealthcalc.calculator.ScientificNotationTest
  es.arena.stealthcalc.calculator.EquationSolverTest
  es.arena.stealthcalc.calculator.MatrixUnitsGraphTest
  es.arena.stealthcalc.calculator.ExpressionEditorTest
  es.arena.stealthcalc.core.GateAndVaultSessionTest
  es.arena.stealthcalc.core.AppLockPolicyTest
)

echo
"$JAVA_HOME/bin/java" -cp "$KC/lib/kotlin-stdlib.jar:$OUT/lite:$OUT/runner:$OUT/main" RunnerKt "${CLASSES[@]}"
