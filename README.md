# Allwars Tries Chat

*(Antes «Refugio»: la identidad visible cambia en v1.1.0; el código interno,
las bases de datos y la compatibilidad con instalaciones previas se conservan.)*

**Mensajería cifrada de extremo a extremo para Android, sin cuentas y sin
identificadores globales.** Cada conversación vive en colas anónimas de un
servidor de retransmisión que solo ve bytes cifrados. Con Tor integrado,
cifrado local completo y claves de identidad generadas en el dispositivo.

> Proyecto en estado **alfa de ingeniería**: funcional y probado, pero **sin
> auditoría de seguridad independiente** (ver `docs/04` y `docs/08`).

## Características

- **E2E obligatorio** con el protocolo Signal real (PQXDH + Double Ratchet +
  Sender Keys) vía `libsignal` — **incluye intercambio hírbido
  post-cuántico (Kyber-1024)**.
- **Sin cuentas**: no se pide teléfono, correo, nombre real ni permisos de
  agenda. Contacto por enlace/QR de un solo uso (`refugio://invite#…`).
- **Tor integrado** (onionwrapper + bridges obfs4/meek_lite/snowflake) con
  kill switch anti-fugas y soporte de direcciones `.onion`; también modo
  proxy externo (Orbot) o TLS directo.
- **Cifrado local completo**: SQLCipher (AES-256) con clave maestra derivada
  por Argon2id + Android Keystore con **biometría fuerte**. Sin backups del
  sistema.
- **Grupos E2E**, mensajes temporales, mensajes de vista única, borrado
  remoto, notas de voz cifradas, adjuntos cifrados por bloques (RMP-CA).
- **Verificación de contactos** con números de seguridad (protección MITM).
- **Sin Google Play Services, sin analítica, sin telemetría.**
- **Servidor autoalojable**: un único proceso Python sin dependencias
  (`server/`), publicable como servicio onion (Docker/systemd incluidos).

## Contenido del repositorio

| Ruta | Contenido |
| --- | --- |
| `app/` | Aplicación Android (Kotlin, minSdk 26) |
| `protocol/` | Especificación RMP v1 + vectores de prueba cruzados |
| `tools/refimpl/` | Implementación de referencia Python + pruebas (26) |
| `server/` | Servidor de retransmisión RMP-RELAY v1 + pruebas (9) |
| `docs/` | Documentación (investigación, arquitectura, amenazas, garantías, Tor, servidores, compilación, auditoría, SBOM) |
| `scripts/` | Compilación, pruebas, servidor, SBOM, guía de fugas Tor |
| `legacy/stealthcalc/` | Proyecto previo (calculadora/bóveda, Apache-2.0), sin modificar |
| `stealthcalc/` | **Calculadora StealthCalcShelter v1.0.1** (Apache-2.0): app Android independiente (módulo `:stealthcalc`) con motor exacto, bóveda cifrada e integración con Shelter; compilable con `./gradlew :stealthcalc:assembleDebug` o sin red con `stealthcalc/tools/build.sh` |

## Compilar y probar

```bash
# pruebas de protocolo y servidor (Python 3.11)
pip install -r tools/refimpl/requirements.txt
./scripts/run-tests.sh

# APK (JDK 17 + Android SDK 35)
./scripts/build-apk.sh
```

La CI de GitHub ejecuta todo lo anterior en cada push. **Descarga del APK**:

- **Release v1.1.0** (rediseño UI/UX «Allwars Tries Chat», ver `docs/09_REDESIGN_UI.md`):
  <https://github.com/Warssall/StealthCalcShelter/releases/tag/v1.1.0>
  (`AllwarsTriesChat-v1.1.0-signed.apk` + `SHA256SUMS.txt`; verificar con
  `sha256sum -c SHA256SUMS.txt`).
- **Release v1.0.0** (versión previa «Refugio»):
  <https://github.com/Warssall/StealthCalcShelter/releases/tag/v1.0.0>.
- Artefactos de cada ejecución de CI (APK firmado + keystore + sumas).

La compilación, firma y distribución (F-Droid/Obtainium/GitHub Releases)
están documentadas en `docs/07_COMPILACION_DISTRIBUCION_Y_FIRMA.md`. La
workflow `Release` publica nuevas versiones con un commit `release: vX.Y.Z`
o desde la pestaña Actions.

## Servidor propio

```bash
./scripts/run-server.sh            # local
cd server && docker compose up -d  # contenedor (+ perfil "tor" para .onion)
```

Detalles (systemd, TLS, Tor, políticas): `docs/06_SERVIDORES_Y_DESPLIEGUE.md`.

## Privacidad y limitaciones

- El servidor **no puede leer** tus mensajes (E2E) pero ve IPs (salvo Tor),
  ritmo y tamaños (rellenados a bloques). Modelo completo en `docs/03`.
- **No se promete anonimato** frente a un adversario global de red: Tor
  reduce la exposición; el análisis de tráfico extremo-a-extremo es posible.
- **Llamadas de voz/vídeo no están disponibles** en v1 (fugas IP por
  ICE/STUN; inviable con calidad sobre Tor) — hay notas de voz cifradas.
- Declaración completa de garantías y limitaciones honestas: `docs/04`.

## Licencia

La aplicación está bajo **AGPL-3.0-only** (ver `LICENSE`).
Este repositorio también contiene un proyecto previo sin modificar en
`legacy/stealthcalc/` bajo **Apache-2.0** (AOSP ExactCalculator + bóveda),
con sus propios `LICENSE` y `NOTICE`. Avisos de terceros en `NOTICE`.
