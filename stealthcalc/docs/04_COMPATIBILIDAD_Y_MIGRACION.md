# Compatibilidad y migración

## 1. Matriz de compatibilidad

| Elemento | Mínimo | Objetivo | Notas |
| :--- | :--- | :--- | :--- |
| Android | 8.0 (API 26) | 15 (API 35) | `minSdk 26` fijado por `Keystore` + `FLAG_SECURE` + `BiometricPrompt.Builder` |
| Biometría | 10 (API 29) | 15 | `BiometricPrompt` con *device credential* en API ≥ 29; en API 26–28 el PIN sigue disponible |
| Perfil de trabajo | cualquiera | — | depende del fabricante/Shelter, no del `minSdk` |
| `CrossProfileApps` | 9 (API 28) | — | el salto entre perfiles se desactiva por debajo |
| `FLAG_SECURE` | 1 | — | siempre disponible |
| Portapapeles sensible | 13 (API 33) | — | por debajo se marca `ClipDescription` normal |
| ABI | arm64-v8a, armeabi-v7a, x86, x86_64 | — | el APK no contiene nativas: es 100 % Kotlin/Java |
| Pantallas | cualquier tamaño; `resizeableActivity=true` | — | UI con pesos y `ScrollView`; sin layouts alternativos por densidad |
| Plegables/tablet | sí | — | la columna central se estira; el `FrameLayout` raíz acepta cualquier ratio |
| Multi-ventana | sí | — | `resizeableActivity="true"` |
| Tema del sistema | claro/oscuro/AMOLED | — | `AppColors.resolve` responde también a `uiMode` |

## 2. Instalación y actualización

### Instalación limpia

```bash
adb install -r releases/StealthCalcShelter-release-signed.apk
```

### Actualización desde una versión anterior

El proyecto original **no publicó** la keystore de firma en el repositorio (comprobado: no hay
`*.jks`/`*.keystore` versionados, solo el `.gitignore` que los excluye). Por tanto esta compilación usa
una **clave nueva**:

| Consecuencia | Detalle |
| :--- | :--- |
| No se puede actualizar por encima | Android rechaza instalar un APK con distinta firma (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) |
| Hay que desinstalar | `adb uninstall es.arena.stealthcalc` y luego instalar |
| Los datos se pierden | desinstalar borra `filesDir`, `databases/` y prefs de la app |
| La bóveda anterior queda inaccesible | la cabecera está cifrada con una clave del Keystore que también se borra al desinstalar |

**Procedimiento recomendado si se conserva la app anterior**: antes de desinstalar, exportar de forma
manual aquello que se quiera conservar. Esta reconstrucción **no** puede leer la bóveda de la versión
previa porque el formato de la cabecera no está documentado en el repositorio y el código original de
ese flujo no existe en lo recuperado. Se documenta como pérdida inevitable en lugar de inventar un
importador que no podría verificarse.

### Misma clave para release y debug

Ambos APK se firman con `keystore/stealthcalc-release.jks` (alias `stealthcalc`, contraseña
`stealthcalc`). Esta clave **es de desarrollo** y está en el repositorio solo para que el artefacto
sea reproducible; **no debe usarse para publicar**. Para producción, genera una clave propia y
guárdala fuera del repositorio:

```bash
keytool -genkeypair -keystore mi-clave.jks -alias stealthcalc \
  -keyalg RSA -keysize 4096 -validity 10000 \
  -dname "CN=..., O=..., C=..."
# y ajusta KEYSTORE/KS_PASS/KEY_PASS en tools/build.sh (o los secretos de CI)
```

## 3. Migración de datos internos

| Dato | Versión anterior | Versión actual | Migración |
| :--- | :--- | :--- | :--- |
| Historial | tabla `expressions` (`CalculatorExpr` serializado) | tabla `history_entries` + espejo en `expressions` | `HistoryRepository.importLegacyIfNeeded()` al arrancar, solo si el historial moderno está vacío; la tabla antigua **no se borra** |
| Preferencias de cálculo | `calculator_preferences` | mismo nombre | añadidas claves nuevas con valores por defecto; las antiguas se respetan |
| Bóveda | `vault_store/vault_header.bin` | mismo nombre y formato de sobre | se conserva la ruta y el formato; `DiscreetAccessGate` sigue leyendo la misma cabecera |
| Notas/archivos | `vault_store/notes`, `vault_store/blobs` | mismos directorios, mismo esquema de nombres `<uuid>.vnote/.blob/.meta` | sin cambios de formato |
| Estado de la puerta | `calc_gate_state` (`failed_count`, `cooldown_until`) | igual | compatible |
| Historial de Shelter | `shelter_targets.vcfg` | igual | compatible |

La base `Expressions.db` sube a `VERSION = 2`; `onDowngrade` no borra datos (recrea tablas de forma
defensiva solo si faltan columnas), de modo que volver a una build anterior no pierde el historial
antiguo.

## 4. Pruebas comparativas antiguo vs nuevo

No se pudieron ejecutar ambas versiones en un dispositivo (no hay emulador en el entorno). Lo que sí
se hizo:

- Se conservó el **esquema exacto** de la base y de las preferencias, y se añadió un espejo de
  escritura hacia la tabla antigua (`mirrorToLegacyTable`), de modo que una build previa seguiría
  leyendo el historial nuevo.
- Se verificó por lectura de código que las rutas y AAD de la bóveda no cambiaron.
- Los `CalculatorExpr` se codifican/decodifican con `EngineExpressionCodec` para el espejo.

Lo que **no** está verificado: la importación real de una base antigua con datos (no hay una muestra
disponible). La lógica está cubierta por revisión, no por ejecución.
