#!/usr/bin/env bash
# Arranca el servidor de retransmisión en local.
set -euo pipefail
cd "$(dirname "$0")/../server"
exec python3 -m refugio_relay --listen "${1:-0.0.0.0:5222}" --data ./data
