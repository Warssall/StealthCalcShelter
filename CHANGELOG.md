# Changelog

Formato basado en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/); versionado
[SemVer](https://semver.org/lang/es/).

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
