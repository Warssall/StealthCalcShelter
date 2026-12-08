#!/usr/bin/env bash
# Compila el APK de Refugio (release). Requiere JDK 17 + Android SDK 35.
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleRelease
echo "APK: app/build/outputs/apk/release/app-release.apk (sin firmar; ver docs/07)"
