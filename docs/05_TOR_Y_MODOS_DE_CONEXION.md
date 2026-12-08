# 05 — Tor, modos de conexión y fugas de red

## Los tres modos (Ajustes → Red y Tor)

### 1. Modo estándar (directo)
- Conexión TLS directa al servidor de retransmisión.
- E2EE siempre activo (el transporte solo protege metadatos de tránsito).
- Compatible con VPN externa del sistema.

### 2. Modo Tor integrado
- Cliente Tor **embebido** (onionwrapper + binarios Tor 0.4.8.14 y Lyrebird
  para obfs4/meek_lite/snowflake). Sin instalar nada más.
- TODO el tráfico de la app sale por el SOCKS local de Tor (`127.0.0.1:39050`).
- Direcciones `.onion` soportadas de forma nativa (el destino viaja como
  DOMAINNAME: sin resolución DNS local).
- Bridges configurables (uno por línea, formato torrc `Bridge …`).
- Padding de conexión opcional (`enableConnectionPadding`).
- **Kill switch**: si Tor no está `CONNECTED`, el gestor de conexiones
  rechaza abrir cualquier socket (excepción explícita, sin degradación a
  conexión directa). No hay fugas DNS (resolución remota) ni conexiones
  directas accidentales: el único camino de red es `Socks5.connect(proxy)`.
- Estado visible en el panel de privacidad y en Ajustes (porcentaje de
  bootstrap real del proceso Tor).

### 3. Modo proxy externo (Orbot / SOCKS5)
- Host/puerto configurables (Orbot: `127.0.0.1:9050` o `9150`).
- Compatible con servicios onion (nuevamente con resolución remota).
- Misma política de fallo cerrado que Tor: si el proxy no responde, no hay
  tráfico.

## Diseño anti-fugas (verificable en el código)

- **Un único punto de salida**: `ConnectionManager.connect()` es la única
  fábrica de sockets. En modos Tor/Proxy construye SIEMPRE
  `Socks5.connect(proxy…)`; no existe un camino `Socket()` directo activable.
- **DNS**: `Socks5.kt` usa `ATYP=DOMAINNAME`; jamás resuelve nombres en el
  dispositivo (una IP literal solo se usa para el propio proxy loopback).
- **Bloqueo al perder Tor**: el modo Tor consulta `TorManager.state == READY`
  antes de conectar; el servicio en segundo plano no reintenta por otra vía.
- **Cierre de fugas por actualizaciones/telemetría**: no existen (ver
  `docs/08`: la lista de dependencias no incluye ningún SDK de red ajeno a
  los servidores del usuario).

## Pruebas de fugas

- `scripts/test-tor-leaks.sh`: guía automatizable para verificar con
  `adb` + captura de tráfico (tcpdump/mitmproxy) que con Tor activo:
  1) no hay paquetes TCP/UDP fuera de los circuitos Tor (salvo al loopback
  del SOCKS), 2) no hay consultas DNS salientes, 3) al detener Tor la app
  no genera tráfico.
- Las pruebas de desconexión del gestor de conexiones están automatizadas
  en el servidor y en la lógica de `ConnectionManager` (kill switch).

## Notificaciones sin Google

- Sin Firebase/FCM: servicio en primer plano con conexión persistente.
- Niveles de privacidad de notificación: por defecto "Nuevo mensaje" sin
  remitente ni contenido; con la app bloqueada NO se descifran mensajes para
  notificarlos.
- Restricciones de Android en segundo plano: el servicio usa
  `foregroundServiceType="dataSync"` y un wakelock de Tor gestionado por
  onionwrapper; en fabricantes agresivos la recepción puede retrasarse hasta
  abrir la app (limitación del SO documentada aquí).
