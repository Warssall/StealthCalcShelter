# StealthCalcShelter

Calculadora Android exacta con **entorno privado cifrado** y **integración con Shelter / perfil de trabajo**.
Todo el código es Kotlin, funciona **sin conexión**, **sin permisos de red** y **sin bibliotecas de terceros**.

- Nombre visible de la app: **Calculadora** (no revela la existencia de la bóveda).
- `applicationId`: `es.arena.stealthcalc` · `versionCode` 100 · `versionName` 1.0.0
- `minSdk` 26 (Android 8.0) · `targetSdk` 35 · Java/Kotlin 17

---

## 1. Qué hace

### Calculadora

| Área | Detalle |
| :--- | :--- |
| Aritmética | Enteros y decimales **exactos** (BigDecimal + aritmética constructiva `CR` del motor AOSP), `0.1 + 0.2 = 0.3` |
| Científica | `sin cos tan asin acos atan sinh cosh tanh ln log exp 10^x e^x ^ x² √ x! abs floor ceil round gcd lcm` |
| Constantes | `π` y `e` con **50 dígitos exactos**, `φ √2 √3 ln2 γ G` y 20 constantes físicas |
| Complejos | `i`, operaciones complejas, `ln`/`√` de negativos con valor principal (`i`), `re/im/arg` |
| Porcentajes | `50%` = 0.5, `3×50%` = 1.5 y semántica telefónica `200+10%` = 220 |
| Ángulos | `DEG` / `RAD` / `GRAD` |
| Formato | Precisión 2–30 dígitos, notación científica automática, separador decimal local |
| Memoria | `MS MR M+ M− MC` persistente |
| Historial | SQLite privado, búsqueda, fijado, copia, reutilización, espejo del formato antiguo |
| Herramientas | Gráficas interactivas (zoom/pan/asíntotas), conversor de unidades exacto (11 magnitudes), matrices (det, inversa, transpuesta, producto, traza, potencia), ecuaciones (lineales, cuadráticas, complejas, trascendentes), biblioteca de constantes |

### Entorno privado ("bóveda")

- **Puerta discreta**: no hay iconos ni menús que delaten la bóveda. Se abre escribiendo la **secuencia secreta en la calculadora** y pulsando `=`.
- **Primera configuración** con `0.0000` + `=`: pantalla de creación de la secuencia secreta (6–32 caracteres, ≥ 6 dígitos). La secuencia de arranque queda deshabilitada para siempre al fijar la propia.
- **Cifrado**: `AES-256-GCM` por registro con `AAD` ligado al UUID, `PBKDF2-HMAC-SHA256` (120 000 iteraciones, sal de 128 bits) para derivar la clave del usuario y **clave maestra no exportable del AndroidKeyStore** envolviendo la DEK. La clave de sesión vive solo en RAM y se borra a los **120 s** de inactividad, al pasar a segundo plano o al pulsar «Bloquear».
- **Notas** cifradas (título, categoría, cuerpo) y **archivos** cifrados con nombre en disco opaco (`<uuid>.blob` + `<uuid>.meta`); la importación se hace con SAF, sin permisos de almacenamiento.
- **Apps virtuales aisladas**: importación de APK por SAF con verificación **SHA-256** y validación del manifiesto binario (paquete, versión, `minSdk`/`targetSdk`, ABIs, permisos), instancia por APK con copia privada, congelado/lanzamiento, borrado de datos y diagnóstico. El aislamiento real de ejecución se delega en el **perfil de trabajo oficial** (Shelter o el equivalente del fabricante) mediante intents públicos; no hay hooks, ni root, ni parcheo de otras apps.
- **Protecciones**: `FLAG_SECURE` mientras la bóveda está abierta, `allowBackup=false`, reglas de `dataExtractionRules` que excluyen bóveda/seguridad/instancias, marcado de portapapeles como sensible y bloqueo de la app con **PIN (PBKDF2 + Keystore)** opcional, biometría (`BiometricPrompt`) y modos de auto-bloqueo.

---

## 2. Estado real de esta entrega (medido, no prometido)

| Elemento | Estado |
| :--- | :--- |
| Código fuente completo | ✅ compila íntegro con `kotlinc` contra `android-37` (sin errores, 483 clases) |
| APK debug | ✅ `releases/StealthCalcShelter-debug-signed.apk` (992 KB) firmado v2+v3, verificado con `apksigner` |
| APK release | ✅ `releases/StealthCalcShelter-release-signed.apk` (992 KB) firmado v2+v3, verificado con `apksigner` |
| Tests unitarios JVM | ✅ **55/55** PASS ejecutados (ver §5) |
| Ejecución en dispositivo/emulador | ❌ **no realizada**: el entorno de desarrollo no tiene emulador ni KVM, y la UI no se ha podido arrancar. Ver «Limitaciones». |
| Instrumentación (Espresso/UIAutomator) | ❌ no incluida por la misma razón |
| Minificación R8 en release offline | ⚠️ el `d8` del sandbox no expande R8; el APK release se genera sin tree-shaking. Con `./gradlew assembleRelease` sí se aplica R8. |

> **No se declara ninguna prueba como superada si no se ha ejecutado.** Las 55 pruebas de §5 se ejecutaron realmente y su salida está transcrita.

---

## 3. Compilar

### 3.1 Camino canónico (Android Studio / CI con Gradle)

```bash
./gradlew assembleDebug          # APK debug
./gradlew assembleRelease        # APK release con R8
./gradlew test                   # tests unitarios JVM (JUnit 4)
```

Requisitos: JDK 17, Android SDK con `compileSdk 35` y `build-tools 35.0.0`, Kotlin 2.x.
**No hay dependencias externas**: ni AndroidX, ni Compose, ni corrutinas; solo la `kotlin-stdlib`.

### 3.2 Camino offline (sin Gradle, el usado aquí)

Necesita JDK 17, `kotlinc`, `aapt2`, `d8`, `zipalign` y `apksigner`:

```bash
export JAVA_HOME=/ruta/al/jdk17
export KOTLINC_HOME=/ruta/a/kotlinc
export ANDROID_SDK_ROOT=/ruta/al/android-sdk

./tools/build.sh debug      # o: ./tools/build.sh release
./tools/verify_apk.sh build/manual/debug/StealthCalcShelter-debug-signed.apk
```

En el sandbox de desarrollo los tres requisitos viven en `~/jdk/jre17`, `~/kc2/package` y
`~/toolchain/android`; `./tools/build-local.sh [debug|release]` es simplemente un envoltorio que
exporta esas rutas antes de llamar a `tools/build.sh`.

Las fuentes que produce cada camino son las mismas; `tools/build.sh` no reimplementa la lógica de
Gradle, solo ejecuta los pasos equivalentes (`aapt2 compile/link` → `kotlinc` → `d8` → `zipalign` →
`apksigner`).

---

## 4. Instalar

```bash
adb install -r releases/StealthCalcShelter-debug-signed.apk
# o
adb install -r releases/StealthCalcShelter-release-signed.apk
```

- **Firma**: los dos APK están firmados con la misma keystore de desarrollo
  (`keystore/stealthcalc-release.jks`, alias `stealthcalc`, contraseña `stealthcalc`).
  El certificado es `CN=StealthCalcShelter, O=StealthCalcShelter, C=ES`, RSA-4096,
  SHA-256 `35:25:7F:4C:9C:AC:83:88:75:50:DB:AE:35:CA:63:62:59:3F:DE:46:26:0C:4E:AA:D8:91:3F:BB:3C:C8:C8:F4`.
- **No se dispone de la clave de firma original del proyecto**, así que este APK **no actualiza**
  una instalación previa firmada con otra clave: hay que desinstalar la versión anterior
  (`adb uninstall es.arena.stealthcalc`) e instalar esta. Consecuencia: los datos de la app anterior
  se pierden salvo que se exporten antes. Ver §9 sobre migración.
- `release` y `debug` usan **el mismo** `applicationId` y la misma clave, por lo que se sustituyen
  entre sí; el `debug` está marcado como depurable.

---

## 5. Pruebas

### 5.1 Tests unitarios (ejecutados de verdad)

```bash
./tools/run-tests.sh          # camino offline
./gradlew test                # camino canónico
```

Resultado de la última ejecución (salida real, resumida):

```
== ExpressionEngineTest (16 tests)    PASS x16
== EquationSolverTest (12 tests)      PASS x12
== MatrixUnitsGraphTest (9 tests)     PASS x9
== GateAndVaultSessionTest (8 tests)  PASS x8
== ExpressionEditorTest (11 tests)    PASS x11
RESULT: 55 passed, 0 failed
```

Cobertura funcional de la suite:

| Clase | Qué verifica |
| :--- | :--- |
| `ExpressionEngineTest` | exactitud decimal, precedencia, potencia asociativa a la derecha, factorial, DEG/RAD, π exacto, multiplicación implícita, √2 con 20 dígitos, gcd/lcm, complejos, porcentajes, errores (división por cero, paréntesis, dominio) |
| `EquationSolverTest` | lineal, cuadrática real/compleja/irracional, raíz doble, simplificación, trascendentes numéricas, inversión analítica de `ln`, `2^x` numérico, teoría de números, fracciones reducidas, DMS |
| `MatrixUnitsGraphTest` | determinante, inversa·original = I, producto rectangular, singularidad, conversión exacta de unidades, potencias de 2 en datos, constantes, muestreo de gráficas con asíntota y regiones indefinidas |
| `GateAndVaultSessionTest` | normalización de la secuencia secreta, validación de formato, borrado de sesión, caducidad por inactividad, copias defensivas, reloj monotónico, borrado de buffers |
| `ExpressionEditorTest` | inserción con cursor, multiplicación implícita (`2(`→`2×(`, `2π`, `2sin(`), borrado de nombres de función, paréntesis abiertos, cursor fuera de rango |

> **Nota sobre el runner**: el sandbox no puede alcanzar Maven Central, así que `tools/run-tests.sh`
> compila `tools/junitlite` — un subconjunto en código fuente de la API de JUnit 4 más un runner
> reflexivo — y ejecuta **exactamente los mismos ficheros de test** que ejecutaría Gradle. En un
> entorno con red, `./gradlew test` usa JUnit 4 real y no necesita `junitlite`.

### 5.2 Verificación estructural del APK (ejecutada)

```bash
./tools/verify_apk.sh releases/StealthCalcShelter-release-signed.apk
```

Comprueba: firma v2/v3, `applicationId`, actividad launcher, ausencia de `INTERNET` y `CAMERA`,
presencia de las 12 clases clave en el dex, icono adaptativo y reglas de exclusión de copias.
Salida real: `RESULT: OK`.

### 5.3 Pruebas no realizadas

- Arranque real de la app, navegación, renderizado y háptica: **no verificadas** (sin emulador).
- Cifrado/descifrado real con AndroidKeyStore: **no verificado en dispositivo**; la lógica PBKDF2 y
  el formato del envelope están cubiertos por inspección de código, no por ejecución.
- Importación real de APK de terceros, lanzamiento en perfil de trabajo y congelado con Shelter:
  **no verificadas** (requieren dispositivo con Shelter y dos perfiles).

---

## 6. Arquitectura

```
app/src/main/java/es/arena/stealthcalc/
├── StealthCalcApplication.kt     arranque, borrado de sesión ante crash
├── calculator/                   motor de expresiones, solver, unidades, matrices, gráficas,
│                                 historial (SQLite), ajustes, presenter
├── core/engine/                  núcleo exacto reconstruido del AOSP ExactCalculator (CR,
│                                 BoundedRational, UnifiedReal, Evaluator, ExpressionDB…)
├── core/security/                puerta discreta, cripto de la bóveda, sesión, bloqueo de app
├── core/vault/                   repositorio cifrado de notas/archivos/objetivos Shelter
├── core/shelter/                 intents públicos de Shelter, inspector de aislamiento
├── design/                       sistema de diseño (paletas, tipografía, cristal, movimiento)
├── ui/                           actividad única, calculadora, historial, herramientas, bóveda,
│                                 ajustes, gate, bloqueo, widgets dibujados a mano
└── virtual/                      parser AXML de manifiestos, validador de APK, almacén de instancias
app/src/test/java/               44 tests JVM
tools/                           build.sh, build-local.sh, run-tests.sh, verify_apk.sh, junitlite
docs/                            documentación técnica (ver §8)
```

Decisiones clave:

1. **Sin bibliotecas de terceros.** La UI está escrita contra widgets del framework y un sistema de
   diseño propio (`design/DesignSystem.kt`) con iconos dibujados por `Path`. Motivo: el entorno no
   puede descargar AndroidX/Compose y, además, reduce superficie de ataque y tamaño (308 KB).
2. **Actividad única.** Toda la navegación son vistas intercambiadas dentro de un `FrameLayout`;
   menos componentes exportados y menos fugas por `Intent`.
3. **La criptografía no se reimplementa.** Se usan `Cipher`, `SecretKeyFactory`, `Mac` y el
   AndroidKeyStore del sistema; el código propio solo orquesta y define formatos versionados.
4. **Aislamiento real, no simulado.** Donde el sandbox no puede ejecutar apps ajenas, la app delega
   en el perfil de trabajo oficial y lo declara en la UI; no se finge ejecutar nada.

---

## 7. Seguridad y privacidad

- **Cero red**: el manifiesto no declara `INTERNET`; no hay analítica, ni anuncios, ni servicios.
- `allowBackup="false"`, `fullBackupContent="false"` y `dataExtractionRules` excluyen bóveda,
  seguridad, historial e instancias de las copias en la nube.
- `FLAG_SECURE` mientras la bóveda está abierta (capturas, grabación y miniatura de Recents).
- Portapapeles marcado con `EXTRA_IS_SENSITIVE` en Android 13+.
- PIN: PBKDF2-HMAC-SHA256 (120 000 iteraciones, sal 128 bits, verificador 256 bits) con comparación
  en tiempo constante, intentos limitados con espera exponencial (máx. 30 min) y sellado opcional
  con clave del Keystore. El PIN **no** permite recuperar la bóveda: es bloqueo de acceso a la app.
- La secuencia secreta de la bóveda nunca se guarda en claro; deriva una clave PBKDF2 que envuelve
  la DEK junto con la clave del Keystore.
- Borrado criptográfico: destruye la clave maestra del Keystore y sobrescribe los ficheros.

---

## 8. Documentación

| Documento | Contenido |
| :--- | :--- |
| `docs/01_ARQUITECTURA.md` | módulos, flujos (cálculo, gate, bóveda, instancias), decisiones y alternativas descartadas |
| `docs/02_SEGURIDAD_Y_CRIPTOGRAFIA.md` | jerarquía de claves, formatos versionados, amenazas y límites |
| `docs/03_AISLAMIENTO_Y_SHELTER.md` | qué garantiza realmente el perfil de trabajo, intents usados, cómo configurarlo |
| `docs/04_COMPATIBILIDAD_Y_MIGRACION.md` | matriz de compatibilidad, instalación/actualización, migración de datos, formato antiguo |
| `docs/05_COMPONENTES_RECONSTRUIDOS.md` | inventario del código AOSP reconstruido, procedencia y licencias |
| `docs/06_PRUEBAS_Y_LIMITACIONES.md` | qué se probó, cómo, resultados crudos y qué queda sin probar |
| `docs/07_GUIA_DE_CONTINUACION.md` | cómo seguir desarrollando, dónde tocar, próximos pasos |
| `CHANGELOG.md` | historial de versiones |
| `LICENSE` / `NOTICE` | Apache-2.0 y atribuciones (AOSP `ExactCalculator`, `CRCalc` SGI/HP) |

---

## 9. Migración desde la versión anterior

La versión anterior guardaba el historial en la tabla `expressions` de `Expressions.db` con
expresiones serializadas. Al arrancar, `HistoryRepository.importLegacyIfNeeded()` detecta esa tabla y,
si el historial moderno está vacío, la importa y la deja intacta. La base de datos tiene
`VERSION = 2` y `onDowngrade` no destructivo.

La bóveda cifrada y las preferencias **no** se migran si se cambia de clave de firma (ver §4):
desinstalar borra `filesDir`. Para conservar datos hay que exportarlos antes desde la app anterior.
No existe formato de exportación de la versión previa documentado; esta reconstrucción no lo inventa.

---

## 10. Licencia

`Apache-2.0`. El motor matemático procede de AOSP `ExactCalculator` (Apache-2.0) y de `CRCalc`
(SGI/HP, con sus avisos en `NOTICE`). La integración con Shelter usa **solo** sus contratos públicos
de `Intent`; no se copia ni se enlaza código GPL-3.0 de Shelter.
