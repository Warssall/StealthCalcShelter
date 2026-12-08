# 07 — Compilación, firma y distribución

## Requisitos

- JDK 17, Android SDK Platform 35 + build-tools 35.0.0, Gradle 8.13
  (o `./gradlew` con el wrapper incluido).
- Python 3.11+ para servidor/herramientas.

## Compilar

```bash
# pruebas unitarias (incluye la prueba de ida y vuelta con libsignal)
./gradlew :app:testDebugUnitTest

# APK de producción (minificado con R8)
./gradlew :app:assembleRelease
# → app/build/outputs/apk/release/app-release.apk (sin firmar)

# APK de depuración (firmado con la clave de depuración, instalable)
./gradlew :app:assembleDebug
```

Scripts de conveniencia: `scripts/build-apk.sh`, `scripts/run-tests.sh`.

## Firmar el APK de producción

Nunca se guarda ninguna clave de firma en el repositorio. Procedimiento:

```bash
keytool -genkeypair -keystore refugio.jks -alias refugio \
  -keyalg RSA -keysize 4096 -validity 10000

BT=$ANDROID_HOME/build-tools/35.0.0
$BT/zipalign -f -p 4 app-release.apk aligned.apk
$BT/apksigner sign --ks refugio.jks --ks-key-alias refugio \
  --out Refugio-1.0.0-signed.apk aligned.apk
$BT/apksigner verify Refugio-1.0.0-signed.apk
sha256sum Refugio-1.0.0-signed.apk > SHA256SUMS.txt
```

La CI (`.github/workflows/ci.yml`) genera una clave **por ejecución** y
publica el APK firmado + `SHA256SUMS.txt` + el keystore como artefactos
(`refugio-apk`). Si quieres identidad de firma estable entre versiones,
conserva tu propio keystore y vuelve a firmar con él (el APK sin firmar
también se publica).

## Reproducibilidad

- Todas las dependencias están fijadas a versión exacta y se resuelven de
  Maven Central/Google con sus hashes publicados (`gradle/verification-metadata`
  puede generarse con `--write-verification-metadata`).
- Mismas versiones de JDK/SDK/Gradle ⇒ mismo DEX. Las diferencias conocidas
  provienen de los binarios precompilados de Tor/Lyrebird (documentado en
  `docs/04`).
- Para comparar: compilar dos veces con el mismo toolchain y comparar
  `sha256sum` (R8 es determinista con `--no-version-check` y caché limpia).

## Distribución

| Canal | Preparación |
| --- | --- |
| **APK directo** | Publicar el APK firmado + `SHA256SUMS.txt` |
| **GitHub Releases** | `gh release create v1.0.0 app/release/*.apk SHA256SUMS.txt` |
| **F-Droid** | Proyecto FOSS (AGPL-3.0) sin binarios propietarios; preparar `fastlane/metadata` y el `metadata/org.refugio.messenger.yml` estándar (pasos documentados; los binarios de Tor se aceptan en F-Droid vía `srclibs`/`prebuild`) |
| **Obtainium** | Apunta al enlace de la Release de GitHub y verifica el SHA-256 |

## Independencia de Google Play Services

El APK no incluye Play Services, Firebase ni analítica. Funciona en
GrapheneOS, LineageOS y cualquier Android compatible 8.0+ (API 26+).
