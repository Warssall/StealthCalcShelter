# 01 — Investigación de repositorios, arquitectura elegida y licencias

## Análisis de los repositorios de referencia

| Repositorio | Qué aporta | Licencia | Decisión |
| --- | --- | --- | --- |
| [simplex-chat/simplex-chat](https://github.com/simplex-chat/simplex-chat) | Arquitectura de doble cola sin identificadores globales (SMP) | AGPL-3.0 | **Inspiración arquitectónica** (colas anónimas, enlaces de un solo uso). Su núcleo Haskell no es reutilizable desde Kotlin sin duplicar toda la cadena de compilación. |
| [simplex-chat/simplexmq](https://github.com/simplex-chat/simplexmq) | Protocolo SMP (servidor + cliente) | AGPL-3.0 | Especificación estudiada; el formato de cola de RMP-RELAY se inspira en él pero es más simple y está especificado en `protocol/SPEC.md`. |
| [session-foundation/session-android](https://github.com/session-foundation/session-android) | Fork de Signal con routing cebolla propio (Oxen) | GPL-3.0 | No reutilizado: mezcla su red (Lokinet/Oxen) con protocolos incompatibles con lo solicitado. El **concepto** de minimización de metadatos se traslada a `docs/05`. |
| [signalapp/Signal-Android](https://github.com/signalapp/Signal-Android) | App de mensajería de referencia | AGPL-3.0 | No reutilizado directamente (depende de servicios Signal), pero su pila criptográfica sí. |
| [signalapp/libsignal](https://github.com/signalapp/libsignal) | **Implementación auditada del protocolo Signal: PQXDH + Double Ratchet + Sender Keys** (Rust + bindings Java/Kotlin para Android y JVM) | AGPL-3.0-only | **REUTILIZADO** como núcleo criptográfico (`org.signal:libsignal-client:0.76.1`). Es la pieza clave: evita implementar criptografía propia. |
| [briarproject](https://code.briarproject.org/briar/briar) / [briar/onionwrapper](https://github.com/briar/onionwrapper) | Cliente Tor embebido multiplataforma + bridges | GPL-3.0 | **REUTILIZADO** (`org.briarproject:onionwrapper-android:0.1.3` + binarios `tor-android:0.4.8.14`, `lyrebird-android:0.6.2`). Es el mismo componente que usan Molly y Briar. |
| [guardianproject/tor-android](https://github.com/guardianproject/tor-android) / [orbot-android](https://github.com/guardianproject/orbot-android) | Tor para Android / proxy externo | BSD-3-Clause | Binarios Tor vía Maven (Briar los redistribuye); Orbot se soporta como **proxy SOCKS5 externo** (modo PROXY). |
| [sqlcipher/sqlcipher-android](https://github.com/sqlcipher/sqlcipher-android) | Cifrado completo de la base de datos local | BSD-3-Clause | **REUTILIZADO** (`net.zetetic:sqlcipher-android:4.21.0`). |
| [jedisct1/libsodium](https://github.com/jedisct1/libsodium) | Primitivas NaCl | ISC | No necesario: las primitivas las aporta libsignal (X25519/Ed25519/Kyber) y JCA (AES-GCM, HKDF, SHA-256). |
| [androidx/androidx](https://github.com/androidx/androidx) | Componentes Android | Apache-2.0 | **REUTILIZADO** (core, appcompat, fragment, recyclerview, biometric, constraintlayout). |
| [BouncyCastle](https://www.bouncycastle.org/) | Argon2id (`bcprov-jdk18on`) | MIT-style | **REUTILIZADO** solo para Argon2id (RFC 9106). |
| [zxing/zxing](https://github.com/zxing/zxing) + [journeyapps](https://github.com/journeyapps/zxing-android-embedded) | Códigos QR | Apache-2.0 | **REUTILIZADO** para generar/escanear invitaciones QR. |

## Por qué libsignal como base estructural

1. **No se implementa criptografía nueva**: PQXDH (incluye intercambio híbrido
   post-cuántico con Kyber-1024), Double Ratchet con PFS/PCS y Sender Keys para
   grupos son el protocolo Signal real, mantenido y auditado.
2. Sus garantías están documentadas públicamente (especificaciones Signal,
   auditorías de libsignal).
3. Funciona igual en Android (JNI sobre `.so`) que en JVM (pruebas de
   ida y vuelta en CI), lo que permite verificar el flujo completo de
   sesión en cada compilación.

Las **capas propias** de Refugio (formatos de invitación, relleno, ficheros,
copias de seguridad, protocolo de retransmisión) son deliberadamente
simples, están especificadas en `protocol/SPEC.md`, tienen vectores de
prueba cruzados (Python ⇄ Kotlin) y NO tocan primitivas criptográficas:
usan AES-256-GCM, HKDF-SHA256 y Argon2id tal cual los define la norma.

## Licencias y compatibilidad

| Componente | Licencia | Compatibilidad con AGPL-3.0 |
| --- | --- | --- |
| Refugio (app + servidor + herramientas) | AGPL-3.0-only | — |
| libsignal-client | AGPL-3.0-only | idéntica |
| onionwrapper / tor-android / lyrebird | GPL-3.0 | compatible (GPLv3 §13) |
| SQLCipher for Android | BSD-3-Clause | compatible |
| BouncyCastle bcprov | MIT-like | compatible |
| AndroidX / Material / zxing | Apache-2.0 | compatible |
| JUnit / org.json | EPL-1.0 / JSON | solo pruebas |
| Proyecto previo `legacy/stealthcalc` (AOSP ExactCalculator + bóveda) | Apache-2.0 | se conserva sin modificar con su `LICENSE` y `NOTICE` |

El conjunto se distribuye bajo AGPL-3.0-only. Los avisos de terceros se
conservan en `NOTICE`.

## Vulnerabilidades conocidas

- libsignal 0.76.1: sin advisories públicos relevantes en el momento de la
  integración; se fija la versión y el informe SBOM permite re-verificar.
- Tor 0.4.8.14: versión mantenida por Briar/Guardian Project; las
  actualizaciones de seguridad de Tor deben seguirse en las notas del
  proyecto Tor.
- SQLCipher 4.21.0: se fija versión; verificar anuncios de Zetetic.
- La auditoría de dependencias automatizada (pip-audit / osv-scanner) se
  describe en `docs/08`.
