# 03 — Modelo de amenazas

## Activos

- Contenido de mensajes, adjuntos y copias de seguridad.
- Claves: identidad, preclaves, sesiones, DEK local, credenciales de cola.
- Metadatos: quién habla con quién, cuándo, cuánto, tamaños.

## Adversarios considerados

| Adversario | Capacidad | Protecciones | Resultado esperado |
| --- | --- | --- | --- |
| Servidor de retransmisión | Ve tráfico entrante/saliente, ids/tokens, tamaños y tiempos | E2E obligatorio; colas anónimas; relleno por bloques; TTL; sin cuentas | **No puede leer contenido** ni relacionar identidades; puede analizar patrones de tráfico (ver limitaciones) |
| Red local / ISP | Observa conexiones | TLS o Tor; SOCKS5 con resolución DNS remota | Sin contenido; con Tor, sin IP de origen |
| Robo del dispositivo (apagado) | Acceso a ficheros | SQLCipher + ficheros cifrados; DEK no almacenada en claro | Resiste análisis offline |
| Robo del dispositivo (desbloqueado/root) | Ejecución en el dispositivo | Fuera de alcance de cualquier app (incluida esta) | **No protegido** (documentado) |
| Malware con permisos de accesibilidad | Lectura en pantalla | Fuera de alcance | **No protegido** |
| Reemplazo de contacto (MITM en el enlace) | Sustituye el enlace de invitación | Verificación por números de seguridad; TOFU con bloqueo ante cambios de identidad | Detectable si el usuario verifica |
| Repetición de mensajes | Reenvía ciphertexts | Estado de ratchet (DuplicateMessageException) | Rechazado |
| Análisis global de tráfico | Correlación extremo a extremo | Padding; Tor; colas independientes | **Mitigado, no eliminado** (no se promete anonimato absoluto) |
| Compromiso de claves a futuro | Cosecha ahora, descifra después | PFS (Double Ratchet) + PQXDH (Kyber) | Mensajes pasados protegidos |
| Compromiso temporal de un extremo | Accede a claves actuales | PCS del Double Ratchet (recuperación tras rotación) | Limitado en grupos (ver `docs/04`) |

## Superficies de ataque relevantes y mitigaciones

1. **Fugas DNS**: el cliente SOCKS5 envía el destino como DOMAINNAME
   (resolución remota). En modo Tor no hay ninguna resolución local.
2. **Kill switch**: en modo Tor/Proxy, si el transporte no está disponible se
   bloquea el tráfico (error explícito), nunca se degrada a conexión directa.
3. **Notificaciones**: sin FCM; la app bloqueada solo avisa de "tráfico
   pendiente" (no descifra para notificar).
4. **Copias del sistema**: `allowBackup=false` y `dataExtractionRules` excluyen
   todos los dominios.
5. **Pantalla/recents**: FLAG_SECURE configurable + `excludeFromRecents`.
6. **Registros**: la app no registra contenido; el servidor no registra nada
   por defecto y la especificación prohíbe registrar tokens/cuerpos.
7. **Dependencias**: lista cerrada y fijada (`app/build.gradle.kts`) sin
   analítica ni SDKs de terceros; SBOM en `docs/08`.

## Fuera de alcance (declarado)

- Atacante con control del dispositivo desbloqueado.
- Análisis global de tráfico de un adversario con visión de ambos extremos
  de la red.
- Capturas de pantalla desde otras apps con permisos de sistema.
- Garantías de "anonimato" tipo Tor Browser para el uso sin Tor.
