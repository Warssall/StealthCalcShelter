#!/usr/bin/env bash
# ---------------------------------------------------------------------------
# Offline build used by the development sandbox.
#
# `tools/build.sh` is the canonical, portable pipeline (any JDK 17 + Android SDK
# + kotlinc).  This wrapper only points it at the toolchain that was bootstrapped
# inside the container, so a fresh checkout can rebuild the APK without network.
#
#   ./tools/build-local.sh            # debug APK
#   ./tools/build-local.sh release    # release APK
# ---------------------------------------------------------------------------
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

export JAVA_HOME="${JAVA_HOME:-$HOME/jdk/jre17}"
export PATH="$HOME/jdk/bin:$JAVA_HOME/bin:$PATH"
export KOTLINC_HOME="${KOTLINC_HOME:-$HOME/kc2/package}"
export ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-$HOME/toolchain/android}"
export PLATFORM="${PLATFORM:-platform}"
export BUILD_TOOLS="${BUILD_TOOLS:-37.0.0}"
export ZIPALIGN_SKIP_PAGE_ALIGN_CHECK=1

exec bash "$ROOT/tools/build.sh" "$@"
