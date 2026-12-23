# Componentes reconstruidos

## 1. Punto de partida

El repositorio original contenía **un** commit (`20df297`) con 99 ficheros: documentación y varios
módulos Kotlin parciales, pero **sin** `app/src/main/AndroidManifest.xml`, sin recursos, sin capa de
UI y sin proyecto Gradle funcional (`build.gradle.kts` declaraba AndroidX y corrutinas, y no había
código que las usara). No había APK ni keystore.

Todo lo que aparece aquí se ha escrito en esta reconstrucción, salvo el núcleo matemático, que se
portó desde el código AOSP presente en el repositorio.

## 2. Núcleo matemático (`core/engine`) — portado y adaptado

| Fichero | Origen | Cambios |
| :--- | :--- | :--- |
| `CR.kt` | AOSP `ExactCalculator` (`org.zeroxlab`/AOSP, Apache-2.0) | paquete y dependencias de recursos eliminadas |
| `BoundedRational.kt` | ídem | sin cambios de algoritmo |
| `UnifiedReal.kt` | ídem | sin cambios de algoritmo |
| `UnaryCRFunction.kt` | ídem | sin `android.util.Log` |
| `StringFloatRep.kt`, `StringUtils.kt` | ídem | sin `R.string` |
| `CalculatorExpr.kt` | ídem | `ExprResolver` sin `Context` |
| `Evaluator.kt` | ídem | eliminadas dependencias de `AsyncTask`/`Application`; límites de evaluación explícitos (2 s / 15 s) |
| `ExpressionDB.kt` | ídem | conservado como referencia de formato del historial |
| `KeyMaps.kt` | ídem | sin `R` |
| `AsyncTaskCompat.kt` | reescrito | `Thread` + `Handler` en lugar de `AsyncTask` (obsoleto y eliminado en API 30+) |
| `EngineResources.kt`, `EngineBuildConfig.kt`, `EvaluationError.kt`, `EvaluationNotice.kt`, `DisplayLimits.kt` | nuevos | sustituyen recursos XML y `BuildConfig` por constantes Kotlin, para que el motor no dependa de Android |

Procedencia y licencia: `NOTICE`. El código AOSP es Apache-2.0; los algoritmos `CR` derivan de
`CRCalc` (SGI/HP) cuyos avisos se conservan.

## 3. Fachada de cálculo (`calculator`) — nuevo

| Componente | Función | Verificación |
| :--- | :--- | :--- |
| `TextExpressionEngine` | parser y evaluador textual con BigDecimal, complejos, porcentajes, funciones, gcd/lcm, probabilidad | 16 tests |
| `ExactEngineBridge` | conexión con `CR`/`BoundedRational` para resultados exactos | usado por presenter y tests indirectamente |
| `EquationSolver` | lineal/cuadrática exacta, inversión analítica, búsqueda numérica por bracketing | 12 tests |
| `MatrixMath` | `Matrix` inmutable con BigDecimal: suma, resta, producto, transpuesta, potencia, determinante, inversa (Gauss-Jordan), traza | 4 tests |
| `UnitsAndConstants` | 11 magnitudes con factores exactos BigDecimal, 28 constantes | 3 tests |
| `GraphMath` | muestreo con ventana robusta, asíntotas, regiones indefinidas | 2 tests |
| `HistoryRepository` | SQLite v2 + espejo del formato antiguo + importación | revisión de código (necesita `Context`) |
| `CalculatorSettings` | preferencias del motor | revisión de código |
| `CalculatorPresenter` | edición, vista previa con debounce, memoria, portapapeles, commit y disparo de la puerta | revisión de código (necesita `Handler`) |

## 4. Seguridad (`core/security`, `core/vault`) — nuevo

| Componente | Función | Verificación |
| :--- | :--- | :--- |
| `DiscreetAccessGate` | secuencia secreta, aprovisionamiento, rotación, backoff, destrucción | 3 tests (normalización/formato) |
| `VaultCryptoEngine` | AES-256-GCM, PBKDF2, sobre de la DEK, rotación, borrado de buffers | 1 test (wipe) + revisión |
| `AndroidKeystoreMasterWrapper` | clave maestra no exportable | requiere dispositivo |
| `VaultSessionCore` / `VaultSessionManager` | vida de la DEK, caducidad, borrado | 4 tests |
| `AppLockManager` | PIN PBKDF2 + Keystore, modos de bloqueo, biometría, cooldown | revisión (necesita `Context`) |
| `EncryptedVaultRepository` | notas/archivos/objetivos cifrados | revisión (necesita `Context`) |

## 5. Aislamiento (`virtual`, `core/shelter`) — nuevo

| Componente | Función | Verificación |
| :--- | :--- | :--- |
| `ApkManifestParser` | decodificador AXML completo (string pool, resource map, start/end element, atributos) | revisión + ejecución indirecta vía validador |
| `ApkValidator` | SHA-256, tamaño, ZIP, manifiesto, `minSdk` vs dispositivo, ABIs | revisión |
| `VirtualAppStore` | instancias, copia verificada, índice TSV, borrado, almacenamiento | revisión |
| `ShelterIntegrationController` | intents públicos, validación de paquete, salto de perfil | revisión |
| `WorkProfileInspector` | diagnóstico del aislamiento real | revisión |

## 6. UI (`design`, `ui`) — nuevo

| Componente | Función |
| :--- | :--- |
| `DesignSystem` | 8 acentos × 3 modos, superficies de cristal, tipografía, espaciado, radios, movimiento, háptica |
| `CalculatorScreen` | display, teclado numérico y científico, memoria, animaciones, copia, disparo de la puerta |
| `HistoryPanel` | búsqueda, fijado, copia, borrado |
| `ToolsSheet` | gráficas, unidades, matrices, ecuaciones, constantes |
| `VaultScreen` | apps, notas, archivos, Shelter, diagnóstico |
| `SettingsScreen` | tema, acento, precisión, seguridad, bóveda, acerca de |
| `LockScreen`, `GateScreen` | PIN/biometría y creación de la secuencia secreta |
| `CalculatorActivity` | orquestación, SAF, ciclo de vida, `FLAG_SECURE` |
| `widgets/GlassCard` | tarjetas de cristal, chips, iconos vectoriales por `Path` |

## 7. Lo que no se pudo recuperar

- La UI XML y los recursos de la versión previa: se conservan como referencia en
  `legacy/exactcalculator-ui/` y `legacy/previous-ui-tooling/`, pero **no** se reutilizan porque
  dependen de AndroidX (`RecyclerView`, `GridLayout`, `ViewPager`) y de `Calculator2`, cuyo código ya
  no existe en el repositorio.
- El formato exacto de exportación de la bóveda anterior: nunca estuvo documentado en el repositorio.
- Las claves de firma originales: no están en el repositorio (ver `docs/04`).
