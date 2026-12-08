#!/usr/bin/env bash
# Genera el SBOM CycloneDX 1.5 de la aplicación y del servidor.
set -euo pipefail
cd "$(dirname "$0")/.."
python3 - <<'EOF'
import json, pathlib
deps = [
    ("org.signal", "libsignal-client", "0.76.1", "AGPL-3.0-only", "Protocolo Signal (PQXDH, Double Ratchet, Sender Keys)"),
    ("net.zetetic", "sqlcipher-android", "4.21.0", "BSD-3-Clause", "Cifrado de base de datos local"),
    ("org.bouncycastle", "bcprov-jdk18on", "1.78.1", "MIT-style", "Argon2id"),
    ("org.briarproject", "onionwrapper-android", "0.1.3", "GPL-3.0", "Cliente Tor embebido"),
    ("org.briarproject", "tor-android", "0.4.8.14", "BSD-3-Clause", "Binarios Tor"),
    ("org.briarproject", "lyrebird-android", "0.6.2", "GPL-3.0", "Transports obfs4/meek_lite/snowflake"),
    ("com.google.zxing", "core", "3.5.3", "Apache-2.0", "Códigos QR"),
    ("com.journeyapps", "zxing-android-embedded", "4.3.0", "Apache-2.0", "Escáner QR"),
    ("androidx.biometric", "biometric", "1.1.0", "Apache-2.0", "Biometría"),
    ("com.google.android.material", "material", "1.12.0", "Apache-2.0", "UI Material 3"),
    ("androidx.core", "core-ktx", "1.13.1", "Apache-2.0", "Utilidades Kotlin"),
    ("androidx.appcompat", "appcompat", "1.7.0", "Apache-2.0", "Compatibilidad"),
    ("androidx.constraintlayout", "constraintlayout", "2.1.4", "Apache-2.0", "Diseño"),
    ("androidx.fragment", "fragment-ktx", "1.8.2", "Apache-2.0", "Fragmentos"),
    ("androidx.recyclerview", "recyclerview", "1.3.2", "Apache-2.0", "Listas"),
    ("androidx.security", "security-crypto", "1.1.0-alpha06", "Apache-2.0", "Keystore/EncryptedFile"),
    ("org.jetbrains.kotlinx", "kotlinx-coroutines-android", "1.10.2", "Apache-2.0", "Corrutinas"),
]
sbom = {
    "bomFormat": "CycloneDX", "specVersion": "1.5", "version": 1,
    "metadata": {"component": {"type": "application", "name": "Refugio",
        "version": "1.0.0", "licenses": [{"license": {"id": "AGPL-3.0-only"}}]}},
    "components": [{"type": "library", "group": g, "name": n, "version": v,
        "licenses": [{"license": {"id": l}}], "description": d} for g, n, v, l, d in deps] +
        [{"type": "application", "name": "refugio_relay", "version": "1.0.0",
          "description": "Servidor RMP-RELAY v1 (Python 3.11, sin dependencias de terceros)"}],
}
path = pathlib.Path("docs/sbom-cyclonedx.json")
path.write_text(json.dumps(sbom, indent=2, ensure_ascii=False) + "\n")
print("Escrito", path)
EOF
