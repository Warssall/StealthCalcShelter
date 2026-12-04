# Seguridad y criptografía

## 1. Modelo de amenazas

Activos a proteger: notas, archivos, metadatos de instancias y la propia existencia de la bóveda.

| Adversario | Capacidad | Mitigación |
| :--- | :--- | :--- |
| Persona con acceso físico desbloqueado | abrir la app, ver pantalla, Recents, capturas | puerta sin señales visuales, `FLAG_SECURE`, bloqueo por PIN/biometría, auto-bloqueo |
| Persona con el dispositivo desbloqueado y acceso a datos | leer `filesDir`, copiar la app | AES-256-GCM con DEK envuelta por clave del Keystore (no exportable) |
| Copia de seguridad del sistema | cloud backup, device transfer | `allowBackup=false`, `dataExtractionRules` excluye bóveda/seguridad/historial/instancias |
| App maliciosa en el mismo perfil | leer portapapeles, lanzar activities | portapapeles marcado sensible, un único componente exportado, sin `ContentProvider` |
| Fuerza bruta sobre el PIN | intentos repetidos | PBKDF2 120 000 iteraciones + espera exponencial ≤ 30 min, contador persistente |
| Fuerza bruta sobre la secuencia secreta | probar secuencias con `=` | la puerta responde igual que una calculadora normal; backoff silencioso; sin oráculo de tiempo relevante |
| Análisis del APK | decompilar | sin secretos embebidos; toda la confianza está en el Keystore del dispositivo |

**Fuera de alcance**: root, depuración USB activa con el dispositivo desbloqueado, malware con
permisos de accesibilidad, atacante que controla el SO, capturas del propio sistema operativo
(Android permite capturar pantalla al SO aunque la app use `FLAG_SECURE` para apps de terceros).

## 2. Jerarquía de claves

```
                      AndroidKeyStore
                  clave AES-256-GCM no exportable
                    alias "stealthcalc_vault_master_v1"  (por perfil)
                              │
                              │ wrap()/unwrap()
                              ▼
   secuencia secreta ──PBKDF2-HMAC-SHA256──► KEK ──► envuelve la DEK
   (nunca en disco)      120 000 iter, sal 16 B            │
                                                           ▼
                                              DEK aleatoria de 256 bits
                                                           │
                                    ┌──────────────────────┴────────────────────┐
                                    ▼                                           ▼
                         AES-256-GCM por registro                    AES-256-GCM por blob
                    AAD = "VNOTE_V1:<uuid>"                     AAD = "VBLOB_V1:<uuid>"
                    AAD = "VMETA_V1:<uuid>"                     (archivos y metadatos)
```

- La **DEK** se genera con `SecureRandom`, se envuelve dos veces (KEK del usuario y clave maestra del
  Keystore) y solo existe en claro en RAM mientras la sesión está desbloqueada.
- La **KEK** se deriva de la secuencia con `PBKDF2WithHmacSHA256` y se borra de memoria tras usarla
  (`wipeBytes`/`wipeChars`).
- La rotación de la secuencia (`rotatePasscode`) reenvuelve la **misma DEK** con la nueva KEK: los
  datos no se recifran, lo que hace la operación instantánea y sin riesgo de corrupción parcial.
- El **borrado criptográfico** destruye la entrada del Keystore (`destroyMasterKey`) y sobrescribe los
  ficheros: sin la clave maestra el remanente es inútil incluso si el borrado físico no es perfecto.

## 3. Formatos versionados

| Formato | Estructura | Versión |
| :--- | :--- | :--- |
| Cabecera de bóveda | sobre cifrado con AAD `STEALTHCALC_VAULT_HEADER_V1`; dentro: versión (1 B), sal (16 B), IV y ciphertext de la DEK | 1 |
| Registro cifrado | `iv(12 B) + ciphertext + tag(16 B)` de AES-GCM | implícito |
| Nota | `id, título, categoría, contenido, creado, actualizado` serializado y cifrado | 1 |
| Blob | `<uuid>.blob` (cifrado) + `<uuid>.meta` (metadatos cifrados) | 1 |
| PIN | `FORMAT_V1`: byte de formato + sal(16) + verificador(32); `FORMAT_V2_SEALED`: además copia sellada por Keystore | 1/2 |

Los AAD impiden reutilizar un blob bajo otro UUID (ataque de sustitución) y detectan corrupción o
manipulación del fichero.

## 4. Bloqueo de la aplicación (PIN)

- 4–12 dígitos, validados antes de derivar.
- `PBKDF2-HMAC-SHA256`, 120 000 iteraciones, sal aleatoria de 128 bits, verificador de 256 bits.
- Comparación con `MessageDigest.isEqual` (tiempo constante).
- Intentos gratuitos limitados; después espera `30 s × 2^(n-5)` con techo de 30 minutos, persistida
  para que reiniciar la app no la reinicie.
- Sellado opcional del registro con una segunda clave del Keystore: si el Keystore se invalida
  (por ejemplo, cambio de credenciales del dispositivo), la app exige reconfigurar el PIN en lugar de
  desbloquear con datos no autenticados.
- Biometría: `BiometricPrompt` con `BIOMETRIC_WEAK | DEVICE_CREDENTIAL` cuando la API lo permite;
  nunca sustituye a la criptografía de la bóveda, solo al bloqueo de acceso.

## 5. Superficie expuesta

Manifiesto final:

- 1 actividad exportada (launcher), sin `intent-filter` adicionales.
- 2 permisos normales: `USE_BIOMETRIC`, `VIBRATE`. Sin `INTERNET`, sin almacenamiento, sin cámara.
- 0 servicios, 0 receptores, 0 proveedores.
- `<queries>` limitado al paquete de Shelter y al MIME de APK.

## 6. Gestión de memoria y ciclo de vida

- `onStop` → `AppLockManager.onEnterBackground()` → `VaultSessionManager.lockAndWipe()`.
- `Application.onCreate` → `lockAndWipe()`: un proceso nuevo nunca hereda sesión.
- Manejador de excepciones no capturadas → `lockAndWipe()` antes de delegar.
- Todas las copias de la DEK obtenidas con `acquireDekOrNull` se borran en `finally`.
- Los arrays de la secuencia se convierten a `char[]`, se usan y se borran con `wipeChars`.

## 6.b Pantalla y ciclo de vida

- `FLAG_SECURE` se activa al abrir la bóveda y solo se retira cuando ni el bloqueo ni la bóveda
  están visibles.
- La bóveda se cierra en `onStop()` (no solo al terminar la actividad), para que la miniatura de
  Recientes del lanzador nunca contenga la pantalla privada.
- Si `AppLockManager.shouldLockOnForeground()` pide bloqueo, `showLockScreen()` cierra primero la
  bóveda y cualquier overlay: el contenido privado no queda debajo del candado.

## 7. Lo que no hace (y por qué)

- **No** implementa un motor de virtualización propio con hooks: requeriría root o parchear el
  framework y podría evadir controles de otras apps.
- **No** cifra el historial de la calculadora: es deliberado, el historial debe parecer el de una
  calculadora normal. Las expresiones de acceso discreto nunca llegan a él.
- **No** incluye exportación cifrada de la bóveda en esta versión: el formato está definido y el
  repositorio permite leer los blobs, pero el flujo de exportación completo no está implementado ni
  probado, y no se declara como disponible.
