#!/usr/bin/env bash
# Ejecuta todas las pruebas: referencia Python, servidor y unitarias de Android.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 -m pytest tools/refimpl/tests -q || (cd tools/refimpl && PYTHONPATH=. python3 -m pytest tests -q)
(cd server && python3 -m pytest tests -q)
./gradlew :app:testDebugUnitTest
echo "Todas las pruebas en verde."
