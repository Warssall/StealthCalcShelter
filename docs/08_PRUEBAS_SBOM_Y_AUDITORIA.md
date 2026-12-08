# 08 — Pruebas, SBOM y estado de auditoría

## Batería de pruebas (automatizada en CI)

| Área | Prueba | Dónde |
| --- | --- | --- |
| Formatos RMP (pad, b64u, RMP-CA, invitaciones, mensajes) | 26 pruebas pytest + vectores cruzados | `tools/refimpl/tests` |
| Servidor RMP-RELAY | 9 pruebas de integración TCP (auth, colas, subs, blobs, TTL, límites) | `server/tests` |
| Vectores Python ⇄ Kotlin | 7 pruebas JUnit sobre `protocol/test-vectors.json` | `app/src/test/ProtocolVectorsTest` |
| Sesión Signal (X3DH/PQXDH + Double Ratchet) | ida y vuelta, fuera de orden, duplicados, Sender Keys, huellas | `app/src/test/SignalRoundTripTest` |
| Copias de seguridad (Argon2id + AES-GCM) | ida y vuelta + contraseña errónea + manipulación | `app/src/test/BackupFormatTest` |
| Manipulación de mensajes | duplicados rechazados; RMP-CA con tamper/truncado/reorden | tests anteriores |
| Fugas IP/DNS/Tor | guía `scripts/test-tor-leaks.sh` (manual, con red real) | docs/05 |
| Ausencia de telemetría | auditoría de dependencias + manifiesto (sin permisos innecesarios, sin SDKs) | este documento |

## Auditoría de dependencias y SBOM

- `scripts/gen-sbom.sh` genera `sbom-cyclonedx.json` (CycloneDX 1.5) con la
  lista exacta de dependencias de la app (fijadas en `app/build.gradle.kts`)
  y del servidor (sin dependencias de terceros).
- Verificación manual documentada: ninguna dependencia contiene analítica,
  publicidad ni telemetría; los binarios `.so` son los de libsignal (audited),
  SQLCipher y Tor/Lyrebird.
- Recomendación de actualización: `osv-scanner` o `pip-audit` periódico sobre
  el SBOM.

## Lo que NO se ha hecho (obligatorio declararlo)

- **No existe auditoría independiente por terceros** de este código. Las
  pruebas son automatizadas y revisión manual propia.
- La capa criptográfica crítica NO es código propio: es libsignal (auditado
  por terceros, usado por Signal/Molly). Las capas propias (formatos,
  servidor, envoltura de claves) tienen pruebas automatizadas pero **no**
  auditoría externa.
- Las pruebas de fugas de red requieren un dispositivo/emulador real y se
  documentan como procedimiento manual reproducible.

## Matriz OWASP MASVS (resumen)

| Control MASVS | Estado |
| --- | --- |
| Almacenamiento: cifrado en reposo (SQLCipher + ficheros) | ✅ |
| Criptografía: algoritmos estándar, sin custom crypto | ✅ |
| Autenticación: biometría fuerte vinculada a Keystore + contraseña | ✅ |
| Red: TLS/Tor, sin cleartext (salvo loopback dev) | ✅ |
| Plataforma: sin Play Services, sin backups del sistema | ✅ |
| Código: sin ofuscación de funcionalidad, sin backdoors | ✅ |
| Anti-tampering: verificación de integridad de mensajes (AEAD) | ✅ |
| Privacidad: sin telemetría, minimización de datos | ✅ |
