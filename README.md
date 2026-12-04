# StealthCalcShelter — Calculadora Android Funcional con Entorno Privado Cifrado e Integración con Shelter

Aplicación Android **100 % Open Source, offline y libre de permisos de red o rastreadores**, construida en **Kotlin** sobre la base matemática exacta de **AOSP `ExactCalculator`** (`Apache-2.0`) e integrada con el ecosistema **Android Work Profile / Shelter** (`net.typeblog.shelter`).

---

## Características Principales

- **Calculadora Android completamente funcional y exacta**:
  - Basada en aritmética real constructiva (`CR.kt`) y racionales acotados (`BoundedRational.kt`, `UnifiedReal.kt`): sin errores de coma flotante IEEE-754 (`0.1 + 0.2 = 0.3` exacto).
  - Operaciones básicas (`+`, `−`, `×`, `÷`, `%`) y científicas avanzadas (`sin`, `cos`, `tan`, inversas `arcsin`/`arccos`/`arctan`, `ln`, `log`, `10^x`, `e^x`, `^`, `x²`, `√`, `!`, `π`, `e`, modos `DEG`/`RAD`).
  - Historial local de operaciones matemáticas en SQLite privado (`ExpressionDB`).
- **Mecanismo de acceso discreto sin rastros**:
  - Ningún elemento visual, etiqueta o menú delata la existencia del entorno privado.
  - Secuencia inicial de aprovisionamiento de un solo uso (`0.0000` seguida de `=`), que **queda permanentemente deshabilitada** en cuanto el usuario configura su propia secuencia numérica secreta (mínimo 6 dígitos).
  - Limpieza síncrona de pantalla y memoria antes de `onSaveInstanceState`, sin escritura alguna en `ExpressionDB`.
  - Enfriamiento silencioso (*backoff* exponencial) frente a intentos de fuerza bruta.
- **Entorno privado cifrado (`AES-256-GCM` + `PBKDF2-HMAC-SHA256` + `AndroidKeyStore`)**:
  - Notas y credenciales cifradas individualmente con datos autenticados asociados (`AAD`) vinculados a cada UUID.
  - Almacén cifrado de archivos privados mediante el selector nativo de Android (*Storage Access Framework*, **0 permisos de almacenamiento global**) con nombres en disco opacos.
  - Protección `FLAG_SECURE` contra capturas y grabaciones de pantalla, ocultación en Recents (`excludeFromRecents="true"`), portapapeles marcado como sensible (`EXTRA_IS_SENSITIVE`) con autolimpieza a los 30 s, y bloqueo inmediato al apagar la pantalla o salir de la app (`onStop`).
- **Integración limpia con Shelter y Android Work Profile**:
  - Inspector en vivo del aislamiento real del sistema operativo (`UserManager.isManagedProfile()`, UID Linux `>= 100000`, ruta `/data/user/<id>`, estado FBE, `CrossProfileApps`).
  - Botón de pánico y congelación inmediata (`net.typeblog.shelter.action.PUBLIC_FREEZE_ALL`).
  - Lanzador cifrado bajo demanda de aplicaciones aisladas en el Work Profile (`net.typeblog.shelter.action.PUBLIC_UNFREEZE_AND_LAUNCH` con recongelación automática `shouldFreeze = true`).
  - Salto cruzado entre perfiles mediante la API oficial `CrossProfileApps` (Android 9+).

---

## Estructura de Entregables del Proyecto

| Ruta | Descripción |
| :--- | :--- |
| `releases/StealthCalcShelter-v1.0.0-release-signed.apk` | **APK instalable de producción (~812 KB)**, minificado con R8, alineado a 16 KB y firmado con esquema v2 + v3 (RSA-4096) |
| `releases/StealthCalcShelter-v1.0.0-debug.apk` | APK de depuración para pruebas de desarrollo |
| `releases/SHA256SUMS.txt` | Sumas criptográficas SHA-256 de los artefactos generados |
| `app/src/main/java/es/arena/stealthcalc/` | Código fuente completo en Kotlin (calculadora base endurecida + paquetes `security`, `vault` y `shelter`) |
| `app/src/test/java/es/arena/stealthcalc/` | Suite de 19 pruebas funcionales, criptográficas y de seguridad con JUnit 4 + Robolectric |
| `docs/01_INVESTIGACION_OPEN_SOURCE_Y_LICENCIAS.md` | Investigación de repositorios originales, comparativa técnica y licencias de cada dependencia (SBOM) |
| `docs/02_ARQUITECTURA_Y_SEGURIDAD.md` | Diseño arquitectónico, jerarquía criptográfica y endurecimiento aplicado al código base |
| `docs/03_AISLAMIENTO_WORK_PROFILE_Y_SHELTER.md` | Análisis de garantías de Shelter vs. Android OS, guía de configuración de Work Profile y limitaciones conocidas |
| `docs/04_AUDITORIA_PERMISOS_RED_Y_PRUEBAS.md` | Lista de permisos (0 permisos de sistema/red), auditoría binaria DEX/manifiesto y resultados de pruebas |
| `docs/test-reports/` | Informes XML reales generados por la ejecución de las pruebas automatizadas |
| `scripts/verify_work_profile_isolation.sh` | Script ADB para comprobar empíricamente en un dispositivo/emulador Android compatible el aislamiento real del Work Profile |
| `LICENSE` / `NOTICE` | Textos íntegros de licencia `Apache-2.0` y avisos originales AOSP + SGI/HP `CRCalc` |

---

## Compilación y Ejecución de Pruebas desde Código Fuente

Requisitos: **JDK 17 o 21** y **Android SDK Platform 35 (`build-tools;35.0.0`)**.

```bash
# Ejecutar la batería completa de pruebas funcionales y de seguridad (Robolectric + JUnit)
./gradlew testDebugUnitTest testReleaseUnitTest

# Generar APK Release minificado y reducido
./gradlew assembleRelease

# En un equipo con dispositivo físico Android o emulador KVM conectado por ADB y Shelter configurado:
chmod +x scripts/verify_work_profile_isolation.sh
./scripts/verify_work_profile_isolation.sh releases/StealthCalcShelter-v1.0.0-release-signed.apk
```

---

## Licencia

Distribuido bajo **Apache License, Version 2.0** (véanse `LICENSE`, `NOTICE` y `app/src/main/assets/licenses.txt`). La integración con **Shelter** (`GPL-3.0-only`) se realiza estrictamente mediante contratos públicos de `Intent` del sistema Android, sin copiar ni enlazar código fuente de Shelter.
