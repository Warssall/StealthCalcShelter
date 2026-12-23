# 02 — Arquitectura y protocolo

## Vista general

```
┌────────────────────────── App Android (Kotlin) ──────────────────────────┐
│ UI (Material 3)                                                          │
│   onboarding · chats · contactos · grupos · QR · ajustes · panel priv.   │
│ AppRepository (lógica)                                                   │
│   identidad · invitaciones · mensajes · grupos · adjuntos · copias       │
│ Crypto                                                                   │
│   libsignal (PQXDH + Double Ratchet + Sender Keys)                       │
│   ChunkedAead (AES-256-GCM/HKDF) · Argon2id · RMP-PAD                   │
│ Vault (DEK + Android Keystore + BiometricPrompt)                         │
│ Storage: SQLCipher (AES-256) + ficheros cifrados                         │
│ Net: RelayClient (RMP-RELAY v1) · SOCKS5 · TorManager (onionwrapper)    │
└──────────────────────────────────┬───────────────────────────────────────┘
                                   │ TLS / Tor / SOCKS5 (todo cifrado E2E)
                    ┌──────────────▼───────────────┐
                    │  Servidor de retransmisión   │  server/ (Python 3.11,
                    │  RMP-RELAY v1 (colas + blobs)│  solo stdlib, Docker)
                    └──────────────────────────────┘
```

## Flujo de conexión de contactos (RMP-INV v1)

1. Bob crea una **cola de recepción** en un servidor (id y tokens aleatorios)
   y genera un **enlace de un solo uso**: `refugio://invite#…` con su
   PreKeyBundle PQXDH (identity + signed prekey + Kyber prekey + one-time
   prekey), el alias y la caducidad.
2. Alice acepta el enlace (QR o texto): establece sesión con
   `SessionBuilder.process()` (X3DH/PQXDH de libsignal), crea SU cola de
   recepción y envía un `hello` cifrado (PreKeySignalMessage) a la cola de
   Bob incluyendo su propia cola de respuesta.
3. A partir de ahí, cada extremo escribe en la cola del otro. El servidor
   solo ve: ids/tokens aleatorios y bytes cifrados. **No hay cuentas ni
   identificadores globales.**
4. Revocación: Bob puede `DELQ` su cola (invalida el enlace) y los enlaces
   caducan por tiempo; la preclave de un solo uso se consume a la primera.

## Capas criptográficas

| Capa | Mecanismo | Garantías |
| --- | --- | --- |
| Sesión 1:1 | PQXDH + Double Ratchet (libsignal) | Confidencialidad, autenticación, integridad, PFS, PCS, anti-repetición, **intercambio híbrido post-cuántico (Kyber-1024)** |
| Grupos | Sender Keys (libsignal), distribución pairwise | Cifrado E2E por grupo; rotación al cambiar miembros (ver limitaciones en `docs/04`) |
| Mensajes de aplicación | JSON canónico + RMP-PAD (relleno por bloques) | Ocultación de longitudes |
| Ficheros/copias | RMP-CA (AES-256-GCM por bloque 1 MiB, subclaves HKDF) | Confidencialidad + autenticación + orden de bloques |
| Contraseñas | Argon2id (m=65536 KiB, t=3, p=1) | Derivación resistente a GPU/ASIC |
| Local | SQLCipher (AES-256) con DEK aleatoria envuelta | Cifrado en reposo completo |

## Identidad

- Se genera **localmente** (libsignal `IdentityKeyPair.generate()`).
- No se pide teléfono, correo, nombre real ni permisos de agenda.
- Direcciones = clave pública (base64url). Un contacto no puede correlacionar
  tus conversaciones con otros contactos (no existe un identificador tuyo
  global).
- Verificación: números de seguridad (Numeric Fingerprint de libsignal)
  calculados sobre las claves de identidad de ambos extremos.

## Almacenamiento local

- Todo en SQLCipher: identidades, preclaves, sesiones, contactos, mensajes,
  adjuntos (metadatos), grupos, invitaciones.
- La clave (DEK) es aleatoria y se envuelve con:
  (a) clave de Android Keystore que exige **biometría fuerte por uso**
  (TEE/StrongBox, invalidable al cambiar las huellas) y
  (b) clave Argon2id de la contraseña maestra.
- Al bloquear: la base se cierra y la DEK se sobrescribe.
- `allowBackup=false` + reglas de extracción de datos: el sistema no copia
  nada; la única copia es la exportación cifrada manual (RMP-BAK v1).

## Protocolo de retransmisión (RMP-RELAY v1)

Especificación normativa en `protocol/SPEC.md` §7. Resumen:

- TCP (TLS opcional; sobre .onion la red Tor ya cifra).
- Operaciones: `NEWQ/SEND/PULL/DEL/SUB/STAT/ROTOK/DELQ` + blobs
  `BNEW/BPUT/BGET/BDEL`.
- Los cuerpos son opacos (ciphertext de libsignal o RMP-CA).
- Retención por defecto 14 días, máximo 30; borrado confirmado con `DEL`.
- Sin registros de contenido (obligatorio, ver SPEC §7.4).

## Pruebas cruzadas

`protocol/test-vectors.json` (generado por `tools/refimpl/gen_vectors.py`)
se verifica tanto con pytest (Python) como con JUnit (Kotlin) en cada
compilación de CI, garantizando que ambas implementaciones producen bytes
idénticos para los formatos propios. La capa de sesión se verifica con una
prueba de ida y vuelta real de libsignal en JVM (`SignalRoundTripTest`).
