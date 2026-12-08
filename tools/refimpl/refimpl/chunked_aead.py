"""RMP-CA v1 — cifrado autenticado por bloques (protocol/SPEC.md §4).

Construcción estándar: AES-256-GCM por bloque de 1 MiB con subclaves e IV
derivados mediante HKDF-SHA256 (RFC 5869). Determinista dada FK, para permitir
vectores de prueba byte-exactos entre implementaciones.
"""

import struct

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

MAGIC = b"RCA1"
CHUNK = 1048576
KEY_LEN = 32
IV_LEN = 12


def _subkey(key: bytes, index: int) -> tuple[bytes, bytes]:
    if len(key) != KEY_LEN:
        raise ValueError("FK debe tener 32 bytes")
    okm = HKDF(
        algorithm=hashes.SHA256(),
        length=KEY_LEN + IV_LEN,
        salt=None,
        info=b"refugio-ca-v1|" + struct.pack(">I", index),
    ).derive(key)
    return okm[:KEY_LEN], okm[KEY_LEN:]


def encrypt(key: bytes, plaintext: bytes, aad: bytes = b"") -> bytes:
    out = bytearray(MAGIC + struct.pack(">I", CHUNK))
    total = max(1, (len(plaintext) + CHUNK - 1) // CHUNK)
    for i in range(total):
        pt = plaintext[i * CHUNK : (i + 1) * CHUNK]
        last = 1 if i == total - 1 else 0
        sub, iv = _subkey(key, i)
        header = struct.pack(">I", i) + bytes([last])
        ct = AESGCM(sub).encrypt(iv, pt, header + aad)
        out += struct.pack(">I", len(ct)) + ct
    return bytes(out)


def decrypt(key: bytes, blob: bytes, aad: bytes = b"") -> bytes:
    if len(blob) < 8 or blob[:4] != MAGIC:
        raise ValueError("formato RMP-CA inválido")
    (chunk_size,) = struct.unpack(">I", blob[4:8])
    if chunk_size != CHUNK:
        raise ValueError("tamaño de bloque no soportado")

    # Primera pasada: delimitar los bloques enmarcados.
    frames = []
    pos = 8
    while pos < len(blob):
        if pos + 4 > len(blob):
            raise ValueError("bloque truncado")
        (ct_len,) = struct.unpack(">I", blob[pos : pos + 4])
        pos += 4
        if ct_len < 16 or pos + ct_len > len(blob):
            raise ValueError("bloque truncado")
        frames.append(blob[pos : pos + ct_len])
        pos += ct_len
    if not frames:
        raise ValueError("flujo vacío")

    out = bytearray()
    for i, ct in enumerate(frames):
        last = 1 if i == len(frames) - 1 else 0
        sub, iv = _subkey(key, i)
        header = struct.pack(">I", i) + bytes([last])
        try:
            pt = AESGCM(sub).decrypt(iv, ct, header + aad)
        except Exception as exc:
            raise ValueError("autenticación fallida en el bloque %d" % i) from exc
        out += pt
    return bytes(out)
