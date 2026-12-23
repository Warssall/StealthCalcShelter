# 04 — Garantías criptográficas y limitaciones (declaración honesta)

## Lo que SÍ garantiza la aplicación

| Garantía | Mecanismo | Estado |
| --- | --- | --- |
| Confidencialidad de mensajes | PQXDH + Double Ratchet (libsignal) | ✅ Implementado y probado (ida y vuelta en CI) |
| Autenticación de interlocutores | Firmas Ed25519 sobre preclaves + números de seguridad | ✅ |
| Integridad | AEAD (ChaCha20-Poly1305/AES-GCM del ratchet) | ✅ |
| Protección MITM | Verificación fuera de banda (números de seguridad) | ✅ (requiere verificación del usuario) |
| Perfect Forward Secrecy | Double Ratchet | ✅ |
| Post-Compromise Security | Ratchet DH + rotación de claves | ✅ en 1:1; ⚠️ parcial en grupos (abajo) |
| Renovación periódica de claves | Rotación del ratchet + preclaves de un solo uso | ✅ |
| Protección frente a repetición | Estado de sesión de libsignal | ✅ verificado en pruebas |
| Intercambio híbrido post-cuántico | PQXDH (Kyber-1024) incluido en los bundles | ✅ |
| Cifrado de ficheros/voz/imágenes | RMP-CA (AES-256-GCM + HKDF) con claves aleatorias por fichero | ✅ |
| Cifrado local completo | SQLCipher + DEK envuelta (Keystore/Argon2id) | ✅ |
| Cifrado grupal E2E | Sender Keys (libsignal) | ✅ |

## Limitaciones conocidas (no ocultas)

1. **Grupos (Sender Keys)**: la PCS en grupos es más débil que en 1:1: si un
   emisor es comprometido, el atacante puede leer mensajes del grupo cifrados
   con la cadena de ese emisor hasta la siguiente rotación (al añadir/quitar
   miembros). Es el mismo modelo que usa Signal para grupos grandes.
2. **Cifrado de cabeceras**: los mensajes del ratchet no incluyen
   *header encryption*; el servidor ve el orden/tamaño de los mensajes (los
   tamaños van rellenados a bloques de 256 B…4 MiB). Con Tor el remitente
   queda oculto al servidor.
3. **Anonimato**: Refugio **no** promete anonimato frente a un adversario
   global. Tor reduce la exposición de IP; el análisis de tráfico
   extremo-a-extremo sigue siendo posible para un adversario muy capaz.
4. **Llamadas de voz/vídeo**: NO implementadas en v1 por razones técnicas
   documentadas en la pantalla de Llamadas y en `docs/03` (fugas IP vía
   ICE/STUN/TURN; inviable con calidad sobre Tor). Alternativa real:
   notas de voz E2E.
5. **UnifiedPush**: no implementado. Las notificaciones funcionan mediante
   conexión persistente en primer plano (sin Google), con el consumo de
   batería correspondiente. Se documenta en `docs/06`.
6. **Varios perfiles**: la app gestiona UNA identidad activa por instalación
   (alias editable). Cambiar de identidad = crear una nueva (borrado de la
   bóveda actual). La arquitectura de almacén lo permite ampliar.
7. **Mensajes de vista única**: se eliminan localmente tras mostrarlos, pero
   **no se puede garantizar** que el destinatario no haya hecho una copia
   (se advierte en la UI).
8. **Mensajes temporales**: se eliminan local y remotamente (TTL), con la
   misma advertencia: el destinatario pudo conservarlos.
9. **Recuperación de contraseña**: sin la contraseña maestra los datos son
   irrecuperables (no hay recuperación en servidor — es una característica,
   no un defecto).
10. **Compilación reproducible**: el APK puede hacerse reproducible con la
    misma cadena de herramientas (documentado en `docs/07`), pero los
    binarios de Tor/Lyrebird son artefactos precompilados de terceros.

## Qué NO se ha hecho (y por qué)

- **No se ha realizado una auditoría de seguridad independiente** por
  terceros. Las pruebas son automatizadas (CI) y revisión manual propia.
  Ver `docs/08`.
- **No se reimplementó criptografía**: todo lo crítico usa libsignal
  auditado; las capas propias solo usan AES-GCM/HKDF/Argon2id estándar con
  vectores de prueba cruzados.
