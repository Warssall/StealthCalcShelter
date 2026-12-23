# SBOM e inventario de licencias — StealthCalcShelter v1.0.1

*(CycloneDX para la app de mensajería raíz: `docs/sbom-cyclonedx.json` del árbol principal. Este
documento cubre el módulo calculadora `stealthcalc/`.)*

## 1. Resumen

La calculadora tiene **cero dependencias de ejecución** salvo la biblioteca estándar de Kotlin
(empaquetada en el APK). No hay AndroidX, Compose, corrutinas, red, anuncios, telemetría ni
componentes comerciales. La cadena de compilación es 100 % software libre y reproducible sin
servicios de pago.

## 2. Componentes incluidos en el APK

| Componente | Versión | Origen | Licencia | Finalidad | Compatibilidad legal | CVEs conocidas |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| kotlin-stdlib | 2.2.10 (compilado con kotlinc 2.5.0 en el camino offline) | Maven Central (`org.jetbrains.kotlin:kotlin-stdlib`) | Apache-2.0 | Biblioteca estándar de Kotlin (runtime) | ✅ Compatible con Apache-2.0 del proyecto; atribución en `NOTICE` | Ninguna aplicable a la parte usada (sin `kotlin.reflect`, sin serialización) |

Eso es todo. El APK no contiene ninguna otra biblioteca de terceros (verificable: `aapt2 dump
badging` + inspección del dex; el único paquete externo en el dex es `kotlin/…` y `es/arena/…`).

## 3. Código derivado de AOSP (Apache-2.0)

El motor matemático procede del proyecto **AOSP ExactCalculator** (paquete
`com.android.calculator2`), reconstruido y adaptado:

| Archivo (paquete `es.arena.stealthcalc.core.engine`) | Procedencia | Modificaciones v1.0.1 |
| :--- | :--- | :--- |
| `UnifiedReal.kt`, `CR.kt`, `BoundedRational.kt`, `CalculatorExpr.kt`, `Evaluator.kt`, `UnaryCRFunction.kt`, `StringFloatRep.kt`, `StringUtils.kt`, `KeyMaps.kt`, `ExpressionDB.kt`, `AsyncTaskCompat.kt` | AOSP ExactCalculator (Apache-2.0) | Reempaquetado, cabezas de licencia preservadas; v1.0.0 ya documentó la reconstrucción |
| `DisplayLimits.kt`, `EngineBuildConfig.kt`, `EngineResources.kt`, `EvaluationError.kt`, `EvaluationNotice.kt` | propios (v1.0.0) | — |

Las obligaciones Apache-2.0 (conservar avisos y licencia, marcar cambios) se cumplen con el
`NOTICE` del módulo y las cabezas SPDX en cada fichero. **No se incluye código GPL/LGPL** en el
APK: la integración con Shelter se hace por intenciones públicas documentadas (contratos
`PUBLIC_FREEZE_ALL` / `PUBLIC_UNFREEZE_AND_LAUNCH`), sin copiar código de Shelter (GPL-3.0).

## 4. Dependencias de TEST (no van al APK)

| Componente | Versión | Licencia | Finalidad |
| :--- | :--- | :--- | :--- |
| junit | 4.13.2 | EPL-1.0 (con alternativa LGPL 2.1) | Framework de tests JVM (camino Gradle) |
| kotlin-test-junit | (alineada con el plugin Kotlin) | Apache-2.0 | Puente Kotlin↔JUnit |
| JUnitLite (en `stealthcalc/tools/junitlite/`) | propio | Apache-2.0 | Subconjunto fuente de JUnit 4 para el camino offline sin Maven |

Notas de licencia: JUnit 4 es dual EPL-1.0/LGPL-2.1 y **solo** se usa en pruebas; ningún código de
JUnit llega al APK de producción.

## 5. Cadena de compilación (software libre, sin coste)

| Herramienta | Versión usada aquí | Fuente | Licencia |
| :--- | :--- | :--- | :--- |
| OpenJDK (Temurin) | 25.0.5.1 | Adoptium (releases de GitHub) | GPL-2.0-with-classpath-exception |
| kotlinc | 2.5.0 | JetBrains | Apache-2.0 |
| Android build-tools (aapt2, d8, zipalign, apksigner, dexdump) | 37.0.0 | SDK de Android | Apache-2.0 (componentes del SDK; d8/R8: Apache-2.0) |
| Plataforma android.jar | android-37.2-beta3 (enlace) | SDK de Android | Apache-2.0 / licencias SDK |
| Gradle (camino canónico) | wrapper 8.13 | gradle.org / wrapper versionado | Apache-2.0 |
| AGP | 8.9.1 | Google Maven | Apache-2.0 |
| Kotlin Android plugin | 2.2.10 | Google Maven / Maven Central | Apache-2.0 |

Reproducibilidad: `tools/build.sh` no requiere Gradle ni Maven y funciona sin red con las tres
variables de entorno (`JAVA_HOME`, `KOTLINC_HOME`, `ANDROID_SDK_ROOT`); la CI de GitHub ejecuta el
camino Gradle con el SDK preinstalado del runner.

## 6. Nota sobre el enlace offline

El sandbox de desarrollo enlaza contra `android-37.2-beta3` (única plataforma del bundle de
toolchain exportado). Todas las APIs usadas por el código son ≤ API 33 (guardadas por versión
cuando superan `minSdk 26`), por lo que el binario es correcto para `targetSdk 35`; el camino
Gradle/CI compila con `compileSdk 35` exacto, que es la referencia canónica.

## 7. Vulnerabilidades conocidas

- `kotlin-stdlib`: sin CVEs publicadas aplicables al uso aquí (sin reflección, sin serialización,
  sin IO de red).
- `junit 4.13.2`: sin CVEs abiertas relevantes (CVE-2020-15250 afecta a `TemporaryFolder`; no se
  usa esa regla).
- La cadena de compilación no se ejecuta en dispositivos de usuario: su superficie de CVEs es
  irrelevante para el binario.
