"""Punto de entrada: python -m refugio_relay --listen 0.0.0.0:5222 --data ./data"""

import argparse
import asyncio
import logging
import os
import ssl

from .relay import run_server
from .storage import Storage


def main():
    ap = argparse.ArgumentParser(prog="refugio-relay",
                                 description="Servidor de retransmisión RMP-RELAY v1")
    ap.add_argument("--listen", default="0.0.0.0:5222", help="host:puerto")
    ap.add_argument("--data", default="./data", help="directorio de datos")
    ap.add_argument("--tls-cert", default=None, help="certificado TLS (PEM)")
    ap.add_argument("--tls-key", default=None, help="clave privada TLS (PEM)")
    ap.add_argument("--verbose", action="store_true",
                    help="registros de depuración (nunca incluyen tokens ni cuerpos)")
    args = ap.parse_args()

    logging.basicConfig(level=logging.DEBUG if args.verbose else logging.WARNING,
                        format="%(asctime)s %(levelname)s %(message)s")

    host, _, port = args.listen.rpartition(":")
    host = host or "0.0.0.0"
    os.makedirs(args.data, exist_ok=True)
    storage = Storage(os.path.join(args.data, "relay.sqlite3"))

    ssl_context = None
    if args.tls_cert and args.tls_key:
        ssl_context = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
        ssl_context.minimum_version = ssl.TLSVersion.TLSv1_2
        ssl_context.load_cert_chain(args.tls_cert, args.tls_key)

    logging.getLogger("refugio.relay").warning(
        "escuchando en %s:%d (tls=%s)", host, int(port), bool(ssl_context))
    try:
        asyncio.run(run_server(host, int(port), storage, ssl_context))
    except KeyboardInterrupt:
        pass
    finally:
        storage.close()


if __name__ == "__main__":
    main()
