# Refugio Relay (RMP-RELAY v1)

Servidor de retransmisión de colas y blobs para Refugio.

- Python 3.11+ **sin dependencias** (solo biblioteca estándar).
- Sin registros de contenido (obligatorio, SPEC §7.4).
- Caducidad de mensajes (14 días por defecto, máx. 30) y borrado confirmado.
- TLS opcional; recomendado publicarlo como servicio onion (Tor).

```bash
python3 -m refugio_relay --listen 0.0.0.0:5222 --data ./data
```

Pruebas: `cd server && python -m pytest tests -q` (9 pruebas de integración).

Despliegue completo (systemd, Docker, Tor): `docs/06_SERVIDORES_Y_DESPLIEGUE.md`.
