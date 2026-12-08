# Refugio Messaging Protocol (RMP) — Especificación normativa v1

Este documento define los formatos de datos que implementan de forma **idéntica**:

- la aplicación Android (`app/`, Kotlin),
- el servidor de retransmisión (`server/`, Python),
- la implementación de referencia y los vectores de prueba (`tools/refimpl/`, Python).

Cualquier cambio incompatible incrementa la versión (`v`).

---

## 1. Primitivas criptográficas (capa de sesión — NO definidas aquí)

El cifrado de sesión lo proporciona **libsignal** (implementación auditada del protocolo
Signal: PQXDH + Double Ratchet + Sender Keys). RMP **no** define ni modifica primitivas
criptográficas. El intercambio de paquetes preclave de libsignal (PreKeyBundle /
PreKeySignalMessage / SignalMessage) se transporta dentro de los formatos de este documento
en campos `base64url` de bytes opacos.

Algoritmos usados por capas propias de RMP (formatos de fichero/copia de seguridad):

| Uso | Algoritmo |
| --- | --- |
| Cifrado de ficheros/copias (por bloques) | AES-256-GCM (RFC 5116) por bloque |
| Derivación de subclaves por bloque | HKDF-SHA256 (RFC 5869) |
| Derivación de clave desde contraseña | Argon2id (RFC 9106), m=65536 KiB, t=3, p=1, saída 32 B |
| Aleatoriedad | `SecureRandom` / `secrets` (CSPRNG del sistema) |

## 2. Codificación binaria

- `u32be` = entero sin signo de 32 bits, big-endian.
- `b64u` = Base64 URL-safe **sin relleno `=`** (RFC 4648 §5). Los decodificadores ACEPTAN
  también relleno y el alfabeto estándar. En la escritura siempre se emite sin relleno.
- JSON: UTF-8; los objetos se **serializan con el orden de campos fijado por este documento**
  (los analizadores deben aceptar cualquier orden).

## 3. RMP-PAD v1 — Relleno de mensajes

Los mensajes de la aplicación se rellenan antes de cifrarlos para ocultar su longitud real.

- Tamaños de bloque (bytes): `256, 1024, 4096, 16384, 65536, 262144, 1048576, 4194304`.
- `pad(datos)`: emite `datos || 0x80 || 0x00···` hasta el primer tamaño de bloque `B` tal que
  `len(datos)+1 ≤ B`. Error si `len(datos)+1 > 4194304`.
- `unpad(bloque)`: elimina todos los `0x00` finales; el último byte debe ser `0x80`; se
  elimina; el resto son los datos.

## 4. RMP-CA v1 — Cifrado autenticado por bloques (ficheros y copias de seguridad)

```
formato := "RCA1" u32be(TAM_BLOQUE)  ( u32be(len(ct_i)) ct_i )*
ct_i    := AES-256-GCM(clave_i, iv_i, pt_i, aad = u32be(i) || u8(último) || aad_usuario)
clave_i || iv_i := HKDF-SHA256(ikm = FK, salt = "", info = "refugio-ca-v1|" || u32be(i), L = 44)
   → clave_i = primeros 32 bytes, iv_i = siguientes 12 bytes
```

- `FK` = clave de fichero aleatoria de 32 bytes.
- `TAM_BLOQUE` = 1048576 (1 MiB) en v1.
- `último` = 1 si el bloque es el final del flujo, 0 en caso contrario. Todo flujo tiene
  al menos un bloque (el vacío produce un único bloque con `pt` vacío).
- El orden de los bloques y el bit `último` están autenticados: cualquier manipulación
  (reordenado, truncado, sustitución) falla la verificación del tag GCM.
- Los vectores de prueba en `protocol/test-vectors.json` son deterministas (misma FK ⇒
  mismos bytes), lo que permite verificar implementaciones independientes byte a byte.

## 5. RMP-INV v1 — Enlaces de invitación de un solo uso

```
refugio://invite#<b64u(json_bytes)>
```

JSON (orden de campos exacto; todos los bytes en `b64u`):

```json
{"v":1,"lid":"..","srv":"..","qid":"..","wtok":"..","ik":"..","reg":123,"dev":1,
 "spk_id":1,"spk":"..","spk_sig":"..","ky_id":1,"ky":"..","ky_sig":"..",
 "opk_id":1,"opk":"..","alias":"..","exp":1700000000}
```

| Campo | Contenido |
| --- | --- |
| `v` | versión del formato (1) |
| `lid` | id de enlace, 8 bytes aleatorios (control de revocación local) |
| `srv` | servidor de recepción: `host:puerto` (TLS), `onion:puerto` o `host:puerto:plain` |
| `qid` | id de cola de recepción, 32 bytes aleatorios |
| `wtok` | token de escritura de esa cola (permite enviar; NO permite leer) |
| `ik` | clave de identidad pública X25519/Ed25519 (serializada, formato libsignal) |
| `reg`,`dev` | registrationId (1..16380) y deviceId (1..127) de libsignal |
| `spk_id`,`spk`,`spk_sig` | preclave firmada: id, clave pública y firma de `spk` con `ik` |
| `ky_id`,`ky`,`ky_sig` | preclave Kyber-1024 (PQXDH): id, clave pública y firma con `ik` |
| `opk_id`,`opk` | preclave de un solo uso X25519: id y clave pública (opcional, puede omitirse) |
| `alias` | alias visible que el emisor del enlace quiere mostrar |
| `exp` | caducidad (epoch seconds, UTC); los destinatarios deben rechazar enlaces caducados |

Propiedades: el enlace es de **un solo uso** (preclave `opk` efímera), **revocable**
(el creador puede `DELQ`/`ROTOK` la cola con su token de lectura) y **expirable**.
No contiene credenciales de lectura ni claves privadas.

## 6. RMP-MSG v1 — Cuerpo de mensaje (JSON rellenado con RMP-PAD)

Todo mensaje de aplicación es `pad(json_utf8)` y viaja cifrado dentro de un mensaje de
libsignal. Orden de campos exacto por tipo. Comunes: `{"v":1,"t":"<tipo>", ...}`.
Los identificadores de mensaje (`mid`) son 16 bytes aleatorios en `b64u`.

Tipos v1 (campos tras los comunes):

- `hello` — primer mensaje de un contacto: `queue:{"srv","qid","wtok"}` (cola de respuesta),
  `alias`, `avatar` (opcional, bytes `b64u`).
- `text`: `mid`, `ts` (epoch ms), `body`, `reply` (mid opcional), `ttl` (segundos, opcional),
  `once` (bool, vista única).
- `edit`: `mid`, `ts`, `body`.
- `delete`: `mids` (lista de mid).
- `reaction`: `mid`, `emoji`, `on` (bool).
- `receipt`: `mids`, `kind` (`"delivered"`|`"read"`).
- `typing`: `on` (bool).
- `attach`: `mid`, `ts`, `aid`, `name`, `mime`, `size`, `sha256`, `srv`, `bid`, `btok`,
  `fkey` (FK en `b64u`), `thumb` (opcional), `dur` (ms, para audio/vídeo), `once`, `ttl`.
- `profile`: `alias`, `avatar` (opcional).
- `group_create`: `gid`, `name`, `members` (lista de `ik` b64u).
- `group_skdm`: `gid`, `dist`, `skdm` (SenderKeyDistributionMessage serializado, `b64u`).
- `group_add` / `group_remove`: `gid`, `member` (ik b64u).
- `group_update`: `gid`, `name`.

Los grupos usan **Sender Keys de libsignal** (un canal de difusión por emisor y grupo);
la distribución de `group_skdm` se hace individualmente por cada canal pairwise (Double
Ratchet) de cada miembro.

## 7. RMP-RELAY v1 — Protocolo de retransmisión

Transporte: TCP (opcionalmente TLS). Líneas UTF-8 terminadas en `\n`. Los binarios viajan
en `b64` estándar (con relleno) tras una cabecera de longitud, para poder medirlos.

Saludo:

```
C: HELLO relay/1 <nombre_cliente>
S: OK relay/1 <id_servidor>
```

Colas de mensajes (opacidad total: el servidor solo ve ids/tokens aleatorios y bytes
cifrados):

| Operación | Forma | Respuesta |
| --- | --- | --- |
| Crear cola | `NEWQ <ttl_s>` | `OK <qid> <wtok> <rtok>` |
| Enviar | `SEND <qid> <wtok> <len>` `\n` `<b64>` | `OK <msgid>` |
| Extraer | `PULL <qid> <rtok> <max>` | `MSGS <n>` y n× `<msgid> <len>` `\n` `<b64>` |
| Confirmar | `DEL <qid> <rtok> <msgid>...` | `OK` |
| Suscripción | `SUB <qid> <rtok>` | `OK SUBSCRIBED` y luego `MSG <msgid> <len>` `\n` `<b64>` |
| Estado | `STAT <qid> <rtok>` | `OK <n_msgs> <ttl_rest_s>` |
| Rotar tokens | `ROTOK <qid> <rtok>` | `OK <nwtok> <nrtok>` |
| Borrar cola | `DELQ <qid> <rtok>` | `OK` |

Ficheros (blobs opacos con caducidad):

| Operación | Forma | Respuesta |
| --- | --- | --- |
| Crear blob | `BNEW <ttl_s>` | `OK <bid> <btok>` |
| Subir trozo | `BPUT <bid> <btok> <idx> <final 0\|1> <len>` `\n` `<b64>` | `OK` |
| Bajar trozo | `BGET <bid> <btok> <idx>` | `BCHUNK <idx> <final> <len>` `\n` `<b64>` |
| Borrar blob | `BDEL <bid> <btok>` | `OK` |

Errores: `ERR <codigo> <descripcion>` (códigos: `AUTH`, `NOTFOUND`, `FULL`, `TOOBIG`,
`EXPIRED`, `BADCMD`, `BADARG`).

Política de metadatos del servidor (normativa para implementaciones):

1. El contenido de `SEND`/`BPUT` es opaco y **nunca** se registra.
2. No existen cuentas de usuario ni identificadores globales; `qid`/`bid` son aleatorios.
3. La retención por defecto es de 14 días (`NEWQ 1209600`), máximo 30 días; los mensajes
   se eliminan al `DEL`, al caducar o al `DELQ`.
4. Los registros del proceso están **desactivados** por defecto; si se activan (solo
   depuración) no deben contener `qid`, tokens ni cuerpos.

## 8. Copias de seguridad (RMP-BAK v1)

```
"RBAK1\n" salt_b64u " " m " " t " " p " " iv_b64u " " wrapped_b64u "\n" <flujo RMP-CA>
```

- `KEK = Argon2id(contraseña, salt, m KiB, t, p, 32 bytes)`.
- `wrapped = AES-256-GCM(KEK, iv, FK)`.
- El flujo RMP-CA (clave `FK`) contiene el volcado de la base de datos (gzip, JSONL).
- Sin la contraseña **no es posible** restaurar la copia (no hay recuperación en servidor).

## 9. Campos de seguridad verificables

- Verificación de contactos: huellas de seguridad (Numeric Fingerprint de libsignal)
  calculadas sobre los pares de claves de identidad de ambos extremos.
- El servidor nunca recibe claves privadas, claves de sesión ni material que permita
  descifrar `SEND`/`BPUT`.
- Cada `SEND` es un mensaje de libsignal (AEAD con autenticación): la manipulación de
  bytes por parte del servidor hace fallar el descifrado en el cliente.
