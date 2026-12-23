# Informe de auditoría técnica — StealthCalcShelter v1.0.1 (2026-12-23)

Auditoría independiente realizada sobre la rama de PR #1 (`arena/f17f2c0c-stealthcalcshelter`,
la reconstrucción v1.0.0) **sin dar por corregido nada solo porque estuviera descrito en la PR**.
El resultado se integró como módulo `:stealthcalc` del árbol actual (rama
`arena/91ad79d8-stealthcalcshelter`), preservando la app de mensajería `:app`.

Clasificación usada: **Verificado** (comprobado ejecutando), **Corregido, pendiente de validación**
(implementado + pruebas JVM, sin dispositivo real), **Pendiente**, **No reproducible**.

## 1. Contexto examinado

| Elemento | Estado encontrado |
| :--- | :--- |
| Rama `main` | Contiene la app de mensajería (v1.1.0 en ramas de sesión) y el proyecto calculadora original sin modificar en `legacy/stealthcalc/` |
| PR #1 (abierta) | Reconstrucción de la calculadora en la raíz del árbol antiguo; **su configuración Gradle era incompleta** (falta `app/build.gradle.kts`, plugins sin versión fijar, `gradlew` sin jar) — el build real era solo `tools/build.sh` |
| Suite v1.0.0 | 55/55 PASS — **re-ejecutado y confirmado** en este entorno (JDK 25 + kotlinc 2.5.0 + build-tools 37) |
| APKs de v1.0.0 en `releases/` | Firmados v2+v3 y verificables; debug y release eran builds equivalentes (sin `debuggable` diferencial) |
| Tests de PR #1 sobre los fixes descritos | `outlineAmbientShadowColor` con guarda API 28 ✔; `setNegativeButton` no combinado con `DEVICE_CREDENTIAL` ✔; `LayoutParams` correctos en todos los `addView` auditados ✔; historial/persistencia compatibles con el formato antiguo ✔ |

## 2. Hallazgos nuevos de esta auditoría (no estaban en la PR #1)

### 2.1 Motor — notación científica mal evaluada (CRÍTICO — Corregido, pendiente de validación en dispositivo)

`ExactEngine.evaluate` descartaba `e`/`E` adyacentes a dígitos con la intención de soportar la
notación científica, pero el motor AOSP reconstruido **no tiene token de exponente**, así que los
dígitos se concatenaban o se mezclaban con la constante `e`:

| Expresión | Resultado antes | Resultado correcto |
| :--- | :--- | :--- |
| `1e5` | `5e` / `15` | `100000` |
| `1.5e-3` | `1.0774227427` (= 1.5·e − 3) | `0.0015` |
| `2E10` | `210` | `20000000000` |

Como el presenter da prioridad al motor exacto, **el usuario veía el valor erróneo**. Corrección:
reescritura previa a potencias exactas `×10^(exp)` (el motor maneja 10^n exacto vía racionales),
`e` suelto tras dígitos → constante, `exp(`/`ceil(` intactos. 10 pruebas nuevas + verificación
cruzada exacto↔texto.

### 2.2 Seguridad — el modo «Inmediato» de bloqueo no se aplicaba (ALTO — Corregido, pendiente de validación)

`shouldLockOnForeground` tenía una «ventana de gracia» de 5 minutos (`unlockedUntil =
now + MAX_UNLOCK_WINDOW_MS` en `markUnlocked`) cuyo guardado cortocircuitaba el umbral del modo:
con **cualquier** modo configurado, tras un desbloqueo la app permanecía desbloqueada ante ciclos
fondo/frente hasta ~5 minutos. En el modo «Inmediato» (el que promete bloquear al salir de la app)
el lock nunca se activaba dentro de esa ventana. Corrección: máquina de estados sin gracia
(`AppLockPolicy`, sin dependencia de Android y con 9 pruebas): «Inmediato» bloquea en cada vuelta;
los umbrales se respetan; `markUnlocked` solo limpia eventos pendientes del mismo primer plano;
«Bloquear ahora» fuerza la pantalla de PIN en el siguiente acceso.

### 2.3 Compatibilidad — cierre inesperado en Android 10 (ALTO — Corregido, pendiente de validación)

`canUseBiometrics()` comprobaba `SDK_INT < Q` pero luego usaba `BiometricManager.Authenticators`
y `canAuthenticate(int)`, ambos **API 30**: en un dispositivo Android 10 (API 29, dentro de
minSdk 26) cada evaluación de esa propiedad (Ajustes, pantalla de bloqueo) lanzaba
`NoSuchFieldError` y cerraba la app. Corrección: rama API 29 con `canAuthenticate()` sin
argumentos, API 30+ con `BIOMETRIC_WEAK`, y `try/catch` de degradación a PIN. Es el mismo tipo de
regresión que la PR #1 decía haber corregido para `BiometricPrompt` (28) — la capa 29 se quedó sin
revisar.

### 2.4 Seguridad — el verificador del PIN de la app quedaba en claro (MEDIO — Corregido, pendiente de validación)

`setPin` escribía el formato V2 «sellado por Keystore» **y también** la sal+verificador en claro en
`app_lock.bin` (código muerto `out[pos] = 0` y reescritura de `pos`): el sello resultaba inútil
porque `verifyPin` podía operar con la copia sin cifrar. Corrección: V2 guarda solo el marcador;
sal+verificador viven únicamente dentro del blob cifrado por el Keystore (fail-closed ante pérdida
de Keystore, consistente con la bóveda); lectura compatible con registros V2 antiguos; escritura
atómica también para el fichero sellado (antes `writeBytes` directo).

### 2.5 Seguridad — cooldown de intentos eludible adelantando el reloj (MEDIO — Corregido, pendiente de validación)

El bloqueo por intentos fallidos (app-lock y puerta discreta) usaba solo `currentTimeMillis`
persistido: adelantar el reloj del sistema lo esquivaba. Corrección: componente monótono
(`elapsedRealtime`, en memoria) además del persistente; ambos deben transcurrir. Limitación
declarada: tras un reinicio del proceso solo queda el componente wall-clock (el monótono no
sobrevive al reinicio); se documenta en `AppLockManager.remainingCooldownMs`.

### 2.6 Funcional — importar a la bóveda nunca funcionaba (ALTO — Corregido, pendiente de validación)

Flujo real antes de la corrección: tap «Importar» → `startActivityForResult(SAF)` → `onStop`
(porque el selector es otra actividad) → `closeVault()` + `onEnterBackground()` (borra el DEK) →
al volver, `onActivityResult` encontraba `vaultScreen == null` y la sesión borrada →
«Abre la bóveda de nuevo». **La importación de APK y de archivos era imposible.** Corrección:
bandera `pendingImportRequest` que mantiene sesión+bóveda (FLAG_SECURE activo) mientras el
selector está en pantalla; el resultado importa; si el usuario abandona el selector (sin
resultado), `onResume` re-bloquea por defecto (seguuro ante abandono).

### 2.7 Compatibilidad — retroceso roto en Android 13+ (MEDIO — Corregido, pendiente de validación)

El manifiesto declara `android:enableOnBackInvokedCallback="true"`, con lo que en API 33+ el
sistema **ignora `onBackPressed`** si no hay `OnBackInvokedCallback` registrado: «atrás» cerraba la
actividad con la bóveda o un panel abiertos (y con la bóveda detrás). Corrección: callback
registrado en `onBackInvokedDispatcher` (API 33+) con la misma lógica compartida `handleBack()`;
`onBackPressed` se conserva para ≤ API 32.

### 2.8 UI — borrados destructivos sin confirmación (BAJO — Corregido)

Eliminar nota, archivo o datos de instancia ejecutaba el borrado (con shredder) a un solo toque.
Ahora hay diálogo de confirmación.

### 2.9 Build — variante debug indistinguible (BAJO — Corregido)

El pipeline offline generaba debug y release equivalentes (mismo manifiesto, ambos sin
`debuggable`). Ahora `build.sh` pasa `--debug-mode` a `aapt2 link` en debug (verificado con
`aapt2 dump badging`: `application-debuggable` presente solo en debug). La ruta Gradle usa
buildTypes reales (`.debug` + R8 en release).

### 2.10 Limpieza — `RealApproximation.factorial` (TRIVIAL — Corregido)

Dos ramas idénticas (≤20 y >20) y sin cota: ahora una única rama con `MAX_FACTORIAL_INPUT=20000` y
`CalcException(OVERFLOW)` por encima.

### 2.11 Tests — incompatibilidad JUnitLite/JUnit 4 (revelada por la CI — Corregido)

Un test de v1.0.0 (`ExpressionEngineTest.logarithmOfNegativeReturnsComplexPrincipalValue`) usaba
`assertTrue(condición, «mensaje»)`: el runner offline JUnitLite define también esa sobrecarga con
el orden invertido, así que pasaba offline, pero el **JUnit 4 real** del camino Gradle la rechaza
(fallo de compilación detectado por la CI al abrir la PR). Corregido al orden estándar de JUnit 4,
válido en ambos runners. Con esto queda demostrado que el camino Gradle de v1.0.0 nunca llegó a
ejecutarse; ahora ambos caminos compilan y pasan la misma suite.

## 3. Clasificación final de los problemas del encargo (secciones 3.1–3.6 de la misión)

| Área | Estado |
| :--- | :--- |
| 3.1 Compatibilidad Android (`outlineAmbientShadowColor`, APIs > minSdk) | outlineAmbientShadowColor: **Verificado corregido** (guarda P, código y compile OK). API 29 biometría: **hallado nuevo y corregido** (2.3). Back-invoked 33+: **hallado nuevo y corregido** (2.7). Resto de llamadas auditadas una a una con guardas correctas (30/33/28/T). |
| 3.2 Autenticación biométrica | Combinación ilegal setNegativeButton+DEVICE_CREDENTIAL: **Verificado corregido** (dos ramas, R+ sin botón). Bypass por rotaciones/diálogos: la política nueva (2.2) mantiene el lock tras dialogs; la confirmación por credencial del sistema marca unlocked ANTES del resume, sin re-lock. Alternativa sin biometría: PIN (PBKDF2+Keystore) siempre disponible. |
| 3.3 Interfaz (LayoutParams, cierres) | Sin usos cruzados de LayoutParams (auditados todos los `addView`). Cierres por back en 13+: corregido (2.7). Estética oscura/negra/violeta conservada; sin cambios visuales de riesgo. |
| 3.4 Motor de la calculadora | Notación científica: **hallado crítico y corregido** (2.1). `=` conserva la expresión sobre el resultado: **Verificado** (flujo `showingResult`/`lastCommitted`). División entre cero → error de dominio: **Verificado** (vía fallback de texto). Historial: formato antiguo compatible (códec KeyMaps, probado en v1.0.0, sin cambios de formato). 75/75 pruebas. |
| 3.5 Seguridad del entorno privado | Recents/FLAG_SECURE: **Verificado** (onStop cierra bóveda; lock screen añade FLAG_SECURE; al desbloquear se limpia). Exposición en transiciones: corregido el caso SAF (2.6). DEK en RAM con wipe (sesión 2 min, copias defensivas, uncaught-handler borra sesión). Rotación: `onConfigurationChanged` no recrea y no expone; la bóveda sobrevive a la rotación porque el proceso no muere. |
| 3.6 Recursos gráficos | Icono adaptativo + fallbacks raster en todas las densidades: **Verificado** (mipmaps presentes, badging OK, `verify_apk` comprueba el icono). Reglas de backup/extracción: presentes y verificadas. |

## 4. Criptografía (sección 4 de la misión) — veredicto

- AES-256-GCM con IV de 96 bits aleatorio y tag de 128 bits en todos los blobs; sobre cifrado
  AAD ligado al propósito (`VNOTE_V1:<uuid>`, `VBLOB_V1:<uuid>`, cabecera de bóveda…): **Verificado** en código.
- Claves: DEK aleatoria de 256 bits; envuelta por (a) clave Keystore no exportable AES-256-GCM y
  (b) KEK derivada del secreto del usuario con PBKDF2-HmacSHA256 (210k iteraciones, sal 256 bits,
  dominios separados por HMAC para verificador y KEK): **Verificado**.
- Comparación de verificador en tiempo constante (`MessageDigest.isEqual`) y PBKDF2 ejecutado
  siempre: **Verificado**.
- Nonces: aleatorios por cifrado (sin contador); aceptable para volúmenes de bóveda (~2³² cota de
  colisión); AAD limita reutilización cruzada: **Verificado** (límite documentado).
- Rotación de código: reenvuelve la DEK sin re-cifrar blobs: **Verificado** en código.
- Borrado: shredder con `fd.sync` + unlink; sesión borradada en lock/background/crash: **Verificado** en código.
- Falta de validación en dispositivo: **Pendiente** — el Keystore real, el `setUserAuthenticationRequired`
  (no usado: el diseño usa KEK de conocimiento, así que no depende de biometría para descifrar) y
  la resistencia del TEE solo se pueden validar con hardware. **No se afirma seguridad absoluta.**

## 5. Shelter / Work Profile (sección 5 de la misión) — veredicto

- Integración clean-room: solo intenciones públicas de Shelter (`PUBLIC_FREEZE_ALL`,
  `PUBLIC_UNFREEZE_AND_LAUNCH`) + `CrossProfileApps` (API 28+) + `DevicePolicyManager.isProfileOwnerApp`:
  **Verificado** en código; sin código GPL copiado.
- Detección de perfil: UID/per-user range + `isManagedProfile` (con guarda R) + profile-owner de
  Shelter: **Verificado** en código.
- Congelado: delega en Shelter; si no está instalado (`ActivityNotFoundException`) o falla
  (`SecurityException`) devuelve false y la UI lo comunica; el lanzamiento de respaldo usa
  `getLaunchIntentForPackage` del propio perfil: **Verificado** en código.
- **No se promete aislamiento absoluto**: la UI lo declara («la ejecución aislada utiliza el perfil
  de trabajo oficial del sistema… no se aplican hooks») y el informe de aislamiento expone lo que
  el SO garantiza realmente. Sin APIs privilegiadas ni simuladas.

## 6. Pruebas ejecutadas en esta auditoría (entorno sandbox, sin Android)

| Prueba | Resultado |
| :--- | :--- |
| Suite JVM offline (`tools/run-tests.sh`, JUnitLite + kotlinc 2.5.0 + JDK 25) | **75/75 PASS** |
| Compilación completa (todas las fuentes, `tools/build.sh`) | 0 errores |
| APK debug + release firmados (v2+v3, RSA-4096) | OK, `apksigner verify` OK |
| Verificación estructural (`verify_apk.sh`) en ambos | **RESULT: OK** (paquete, launcher, sin INTERNET/CAMERA, 12 clases clave, icono, backup rules, stdlib en dex) |
| Badging debug vs release | `application-debuggable` solo en debug |
| Sumas SHA-256 | `releases/SHA256SUMS.txt` |
| CI de GitHub: `:stealthcalc:testDebugUnitTest` (JUnit 4 real) | **PASS** |
| CI de GitHub: `:stealthcalc:assembleDebug` + `assembleRelease` (R8, compileSdk 35 canónico) | **PASS** |
| CI de GitHub: verificación estructural del APK Gradle (sin INTERNET, clases clave) | **PASS** |
| CI de GitHub: jobs existentes de la mensajería (`:app`) | **PASS** (sin cambios en su comportamiento) |

## 7. Pruebas NO ejecutadas (declaración explícita)

Sin emulador, sin KVM, sin ADB y sin dispositivo físico en este entorno, **no se han ejecutado**:
arranque real de la app, BiometricPrompt real, AndroidKeyStore real, flujos SAF reales,
instalación/lanzamiento con Shelter en dos perfiles, y la instrumentación asociada. Todo lo
anterior queda clasificado como «Corregido, pendiente de validación» y es la primera tarea
pendiente (ver `docs/06` §5 y `docs/07` §4).

## 8. Cambios de dependencias

Ninguna dependencia nueva de ejecución. En tests se mantienen JUnit 4.13.2 + kotlin-test-junit
(camino Gradle) y JUnitLite (offline). Detalle completo en `docs/08_SBOM_Y_LICENCIAS.md`.
