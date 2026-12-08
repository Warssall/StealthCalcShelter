#!/usr/bin/env bash
# Guía automatizable de pruebas de fugas de red (Tor / DNS / kill switch).
# Requiere: adb, un dispositivo/emulador con la app instalada y (opcional) tcpdump.
set -euo pipefail

cat <<'EOF'
Pruebas de fugas de Refugio (ejecutar con adb conectado):

1) Fugas DNS con Tor activo:
   adb shell dumpsys connectivity | grep -i dns   # no debe haber DNS del sistema
   # En la app: Ajustes → Red y Tor → Modo "Tor integrado" → Conectar.
   # tcpdump en el router: no debe salir ninguna consulta DNS del dispositivo.

2) Fugas IP con Tor activo:
   # Dejar la app en uso 5 minutos (chats de prueba).
   # tcpdump/wireshark en la puerta de enlace: las conexiones TCP salientes
   # SOLO hacia el puerto OR del circuito Tor; ninguna conexión directa al
   # servidor de retransmisión.

3) Kill switch:
   # Ajustes → Red y Tor → Detener Tor (o activar modo de avión y volver):
   # la app NO debe generar tráfico ni reconectar "por otra vía".
   # Comprobar con: adb shell "cat /proc/net/tcp" antes/después.

4) Modo directo (control):
   # Con "Modo estándar" la conexión es TLS directa al servidor; verificar
   # con mitmproxy que el contenido viaja cifrado E2E (payload opaco).

Resultado esperado: en modos Tor/Proxy, cero paquetes a destinos distintos
del proxy; cero DNS locales; con Tor detenido, cero tráfico (fail-closed).
EOF
