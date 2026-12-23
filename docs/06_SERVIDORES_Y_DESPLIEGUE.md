# 06 — Servidores de retransmisión: despliegue

El servidor (`server/`) es un único proceso Python 3.11 **sin dependencias de
terceros** (solo biblioteca estándar): ~700 líneas auditables, sin registros
de contenido y con caducidad de datos.

## Qué ve el servidor (metadatos residuales — transparencia total)

| Visible para el servidor | No visible |
| --- | --- |
| Dirección IP de los clientes (salvo Tor/onion) | Contenido de mensajes (cifrado E2E) |
| `qid`/`bid` aleatorios (sin relación con identidades) | Quiénes son los interlocutores |
| Tamaño y momento de cada `SEND` (tamaños rellenados a bloques) | Claves, alias, perfiles |
| Volumen y ritmo de colas | Nombres de ficheros, tipos, texto |

Con Tor/onion, la IP de origen desaparece. El análisis de patrones de
tráfico sigue siendo posible para el operador (mitigado con relleno y TTL).

## Arranque rápido

```bash
cd server
python3 -m refugio_relay --listen 0.0.0.0:5222 --data ./data
# con TLS:
python3 -m refugio_relay --listen 0.0.0.0:5222 --data ./data \
    --tls-cert fullchain.pem --tls-key privkey.pem
```

## Docker / Docker Compose

```bash
cd server
docker compose up -d          # relay en el puerto 5222
docker compose --profile tor up -d   # + servicio onion (tor) que publica el relay
```

`docker-compose.yml` incluye:
- `relay`: el servidor (datos en un volumen, sin registros).
- `tor` (perfil `tor`): contenedor Tor que publica un **servicio onion v3**
  apuntando a `relay:5222`, generando la dirección `.onion` en
  `./data/onion/hostname` (solo lectura para el operador).

## Instalación en Linux / VPS / Raspberry Pi

1. Python 3.11+ (`apt install python3` en Debian/RPi OS).
2. `git clone` este repositorio; `cd server`.
3. (Recomendado) servicio systemd:

```ini
# /etc/systemd/system/refugio-relay.service
[Unit]
Description=Refugio Relay
After=network.target
[Service]
WorkingDirectory=/opt/refugio/server
ExecStart=/usr/bin/python3 -m refugio_relay --listen 0.0.0.0:5222 --data /var/lib/refugio
User=refugio
Restart=always
NoNewPrivileges=true
ProtectSystem=strict
ProtectHome=true
PrivateTmp=true
ReadWritePaths=/var/lib/refugio
[Install]
WantedBy=multi-user.target
```

4. TLS con Let's Encrypt (o directamente solo-onion).
5. Firewall: abrir solo el puerto del relay (o nada, si es solo-onion).

## Servicio onion (Tor)

Con el perfil `tor` del compose, o manualmente con torrc:

```
HiddenServiceDir /var/lib/tor/refugio/
HiddenServicePort 5222 relay:5222
```

Los clientes se conectan con endpoint `direccion.onion:5222` (en la app:
`xxx.onion:5222`; el modo Tor integrado o un proxy Tor son obligatorios).
La app resuelve el `.onion` a través del proxy: sin DNS ni IP expuesta.

## Autoalojado doméstico

- Raspberry Pi 3+ sirve sin problema (el almacenamiento es SQLite + ficheros).
- Publicar el servicio onion elimina la necesidad de IP pública o puertos.
- Vigilar el tamaño de `data/relay.sqlite3` (los mensajes caducan a los 14-30
  días; `DEL` borra al confirmar).

## Políticas del servidor (normativas)

1. Nunca registre tokens, `qid` ni cuerpos (SPEC §7.4).
2. Retención: 14 días por defecto (configurable por cola, máx. 30).
3. Límites: mensajes 256 KiB; blobs 64 MiB; 1000 mensajes por cola.
4. `ROTOK`/`DELQ` permiten revocar invitaciones y borrar colas.
