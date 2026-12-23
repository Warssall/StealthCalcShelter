# Changelog

Formato basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/); versionado
[SemVer](https://semver.org/lang/es/).

## [1.0.1] — 2026-12-23

Corrección integral (auditoría independiente sobre la rama v1.0.0) e integración de la app como
módulo `:stealthcalc` del repositorio (junto a la mensajería `:app`, sin cambiar su comportamiento).

### Corregido — motor

- **Notación científica mal evaluada por el motor exacto** (crítico): `1e5` devolvía `15`,
  `1.5e-3` devolvía `1.5·e − 3` y `2E10` devolvía `210`, porque el parser AOSP reconstruido
  descartaba `e`/`E` adyacentes a dígitos. Ahora se reescriben a potencias exactas `×10^(exp)`;
  un `e` suelto tras dígitos se interpreta como constante (`5e` → `5·e`) y `exp(`/`ceil(` no se
  tocan. Diez pruebas nuevas fijan el comportamiento, incluida la verificación cruzada entre el
  motor exacto y el motor de texto.

### Corregido — seguridad

- **El modo de bloqueo «Inmediato» no se aplicaba**: una ventana de gracia de 5 minutos tras cada
  desbloqueo (`unlockedUntil`) permitía ciclos fondo/frente sin re-bloqueo durante hasta cinco
  minutos, sea cual fuese el ajuste elegido. Nueva política `AppLockPolicy` (sin dependencia de
  Android, con pruebas): «Inmediato» bloquea en cada vuelta del fondo; los umbrales 15 s / 30 s /
  1 min / 5 min se respetan; «Bloquear ahora» fuerza la pantalla de PIN en el siguiente acceso.
- **Cierre inesperado en Android 10 (API 29)**: `canUseBiometrics()` referenciaba
  `BiometricManager.Authenticators` y `canAuthenticate(int)` (API 30) sin guarda de versión, así
  que abrir Ajustes o la pantalla de bloqueo en un Android 10 lanzaba `NoSuchFieldError`. Ahora
  API 29 usa `canAuthenticate()` (deprecado pero correcto), API 30+ usa `BIOMETRIC_WEAK` y
  cualquier pila biométrica rota degrada a PIN (`false`) en lugar de cerrar la app.
- **El verificador del PIN quedaba en claro** en `app_lock.bin` aunque también se escribía el
  sello Keystore (formato V2): el código guardaba sal+verificador dos veces, anulando el propósito
  del sello. V2 almacena ahora SOLO el marcador; la sal y el verificador viven exclusivamente
  dentro del blob cifrado por el Keystore (fail-closed ante pérdida del Keystore, igual que la
  bóveda). Los registros V2 antiguos siguen leyéndose (se ignora la copia en claro).
- **El bloqueo por intentos fallidos se eludía adelantando el reloj del sistema**: el cooldown era
  solo wall-clock persistido. Se añade un componente monótono (`elapsedRealtime`, en memoria) al
  bloqueo de app y a la puerta discreta; ambos componentes deben transcurrir.

### Corregido — interfaz y ciclo de vida

- **Importar APK/archivos a la bóveda nunca funcionaba**: abrir el selector SAF disparaba
  `onStop` → cierre de bóveda + borrado de sesión, de modo que `onActivityResult` encontraba la
  bóveda cerrada y el resultado se descartaba («Abre la bóveda de nuevo»). Ahora el selector
  mantiene sesión y bóveda (con FLAG_SECURE activo), el resultado importa de verdad y, si el
  usuario abandona el selector, la bóveda se re-bloquea por defecto.
- **Retroceso roto en Android 13+**: con `enableOnBackInvokedCallback=true` y sin callback
  registrado, el sistema ignoraba `onBackPressed`: «atrás» cerraba la actividad con la bóveda o un
  panel abiertos. Se registra `OnBackInvokedCallback` (API 33+) con la misma lógica que
  `onBackPressed` (≤ API 32).
- Eliminar notas, archivos o datos de instancia era destructivo con un solo toque; ahora pide
  confirmación. La pantalla de PIN muestra puntos acordes a la longitud real del PIN.

### Corregido — build

- La configuración Gradle de v1.0.0 era incompleta (sin `app/build.gradle.kts`, plugins sin
  versión fijar, wrapper sin jar): reconstruida como módulo `:stealthcalc` del proyecto raíz
  (AGP 8.9.1 / Kotlin 2.2.10 fijados, wrapper 8.13). El camino offline `tools/build.sh` sigue
  siendo canónico sin red. `tools/run-tests.sh` actualizado a las fuentes y clases nuevas.
- `versionCode`/`versionName` ahora coherentes (101 / 1.0.1) en manifiesto, Gradle y `build.sh`.

### Añadido

- 20 pruebas nuevas (75 en total, todas PASS): notación científica, política de bloqueo y curva
  de bloqueo por intentos fallidos.
- CI verificada en verde: `:stealthcalc:testDebugUnitTest` (JUnit 4 real), `assembleDebug`,
  `assembleRelease` con R8 y verificación estructural del APK; reveló y corrigió un test de
  v1.0.0 con el orden de argumentos invertido de JUnitLite (`assertTrue(cond, msg)`), inválido
  para el JUnit 4 real.
- `docs/08_SBOM_Y_LICENCIAS.md` (inventario de dependencias y licencias) y
  `docs/09_INFORME_AUDITORIA_v1.0.1.md` (hallazgos clasificados verificado / corregido-pendiente /
  pendiente / no reproducible).

## [1.0.0] — 2026-12-04

Primera versión reconstruida y funcional. La versión anterior del repositorio no compilaba (no tenía
manifiesto, recursos ni UI) y su documentación describía artefactos inexistentes.

### Añadido — calculadora

- Motor de expresiones textual con **aritmética exacta** (BigDecimal + complejos) sobre el núcleo
  AOSP `ExactCalculator`: `0.1+0.2=0.3`, `√2` con 20 dígitos, `π`/`e` con 50 dígitos.
- Funciones: trigonométricas (DEG/RAD/GRAD), inversas, hiperbólicas, `ln log exp 10^x e^x ^ x² √ x!
  abs floor ceil round gcd lcm`, constantes matemáticas y 20 físicas.
- Complejos (`i`, valor principal de `ln`/`√` de negativos, `re/im/arg`).
- Porcentajes con semántica telefónica (`200+10% = 220`).
- Precisión configurable (2–30 dígitos), notación científica, multiplicación implícita.
- Memoria persistente (`MS MR M+ M− MC`).
- Historial SQLite con búsqueda, fijado, copia y reutilización.
- Gráficas interactivas por Canvas: zoom con pellizco, arrastre, doble toque, asíntotas, regiones no
  definidas.
- Conversor de **unidades exacto** en 11 magnitudes.
- Matrices con BigDecimal: suma, resta, producto, transpuesta, potencia, determinante, inversa, traza.
- Solver de ecuaciones: lineales, cuadráticas (reales, irracionales, complejas, raíz doble),
  inversión analítica de `ln`/`sin`/`√`/potencias y búsqueda numérica para el resto.
- Teoría de números: `gcd`, `lcm`, primos, factorización prima, fracciones reducidas, grados-minutos-segundos.

### Añadido — entorno privado

- Puerta discreta sin señales visuales; aprovisionamiento con `0.0000` + `=` y secuencia secreta
  propia (≥ 6 dígitos).
- Cifrado AES-256-GCM por registro con AAD por UUID, PBKDF2-HMAC-SHA256 (120 000 iteraciones) y
  clave maestra del AndroidKeyStore.
- Sesión de 120 s con borrado de la DEK en RAM al caducar, al pasar a segundo plano y ante un crash.
- Notas cifradas y archivos cifrados con nombre en disco opaco (SAF).
- Instancias de apps: importación de APK con validación de manifiesto binario (AXML) y verificación
  SHA-256, congelado, lanzamiento y borrado de datos.
- Integración con Shelter mediante intents públicos y diagnóstico real del perfil de trabajo.
- Bloqueo de la app con PIN (PBKDF2 + Keystore opcional), biometría y auto-bloqueo configurable.

### Añadido — UI

- Sistema de diseño propio: 8 acentos × claro/oscuro/AMOLED, superficies de cristal, tipografía,
  espaciado, radios, movimiento y háptica.
- Teclado numérico y panel científico, animación del resultado, copia con pulsación larga.
- Paneles de historial, herramientas, bóveda, ajustes, creación de la puerta y bloqueo.
- Iconos vectoriales dibujados con `Path` (sin recursos externos).
- Icono de lanzador adaptativo **y** PNG por densidad (`tools/gen_icons.py`, rasterizador en Python
  puro) para que los launchers que no soportan iconos adaptativos no se queden sin icono.

### Cambiado

- `build.gradle.kts` sin AndroidX, sin Compose y sin corrutinas: solo `kotlin-stdlib`.
- El motor ya no depende de `AsyncTask` (obsoleto) ni de recursos XML/`BuildContext`.
- `tools/build.sh` corregido: compilación de recursos por directorio, atributos de versión en el
  manifiesto, verificación real con `apksigner` (antes usaba `$variant_name`, inexistente).
- `proguard-rules.pro` reescrito para la nueva estructura (antes referenciaba clases eliminadas).

### Corregido

- `π` y `e` se devolvían como `Double` (16 dígitos) → constantes exactas de 50 dígitos.
- `√2` solo tenía precisión `double` → iteración de Newton en `BigDecimal`.
- `NumberTheory.factors` devolvía divisores, no factores primos.
- `Fraction.toString()` no reducía (`6/8` se mostraba sin simplificar).
- Las gráficas no detectaban polos entre muestras (`1/x` en x=0).
- `normalizeSequence` aceptaba más de un separador decimal.
- La documentación afirmaba APKs, tests y scripts que no existían.
- **La app se cerraba al abrir sin ningún mensaje.** `tools/build.sh` compilaba con `-no-stdlib`
  pero solo metía en el dex las clases del proyecto: el APK no contenía `kotlin-stdlib` y toda
  llamada Kotlin empezaba con un `Intrinsics` inexistente. Ahora la stdlib se empaqueta y tanto
  `build.sh` como `verify_apk.sh` **fallan** si falta.
- `GlassCard` usaba `outlineAmbientShadowColor` (API 28) sin guarda con `minSdk 26`.
- La biometría exigía API 29 aunque `BiometricPrompt` existe desde 28 y combinaba
  `setNegativeButton` con `DEVICE_CREDENTIAL` (ilegal: lanza al construir el prompt).
- `ToolsSheet`, `SettingsScreen` y `VaultScreen` pasaban `FrameLayout.LayoutParams` del contenedor
  externo a un `addView` interno (excepción en runtime).
- Tras «=» se borraba la expresión y no se veía la operación resuelta.
- Al volver de segundo plano con la bóveda abierta, la pantalla privada quedaba detrás del bloqueo y
  `FLAG_SECURE` seguía activo tras desbloquear.
- Al salir a Inicio con la bóveda abierta, la pantalla privada quedaba en la miniatura de Recientes
  (solo se cerraba si la actividad se estaba destruyendo).

### Limitaciones conocidas

- **La app no se ha ejecutado en un emulador/dispositivo** (el entorno no lo permite): compila, se
  empaqueta y firma, pero la UI no está verificada en ejecución.
- El release compilado sin Gradle no aplica R8 (sin tree-shaking).
- La UI no se ha ejecutado en un emulador: los fallos anteriores se han localizado por auditoría
  estática, no por ejecución.
- Sin splits de APK, sin exportación cifrada de la bóveda y sin migración automática desde la app
  anterior (clave de firma distinta).
- Solo español.

### Seguridad

- Sin permiso de `INTERNET`, sin analítica ni anuncios.
- `allowBackup=false` + `dataExtractionRules` que excluyen bóveda, seguridad e historial.
- `FLAG_SECURE` con la bóveda abierta; portapapeles marcado como sensible.
