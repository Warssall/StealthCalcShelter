"""RMP-BAK v1 — copias de seguridad con contraseña (protocol/SPEC.md §8).

KEK = Argon2id(contraseña, salt, m, t, p, 32); wrapped = AES-256-GCM(KEK, iv, FK);
el volcado viaja como flujo RMP-CA con clave FK.
"""

import base64
import struct

from argon2.low_level import Type, hash_secret_raw
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

from .chunked_aead import CHUNK, decrypt, encrypt

MAGIC = b"RBAK1\n"
DEFAULT_M = 65536  # KiB
DEFAULT_T = 3
DEFAULT_P = 1


def _b64u(data: bytes) -> str:
    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def _unb64u(text: str) -> bytes:
    raw = text.encode("ascii") + b"=" * (-len(text) % 4)
    return base64.urlsafe_b64decode(raw)


def derive_kek(passphrase: bytes, salt: bytes, m: int, t: int, p: int) -> bytes:
    return hash_secret_raw(passphrase, salt, time_cost=t, memory_cost=m,
                           parallelism=p, hash_len=32, type=Type.ID, version=0x13)


def create_backup(passphrase: bytes, plaintext: bytes, *, fk: bytes,
                  salt: bytes, iv: bytes, m: int = DEFAULT_M, t: int = DEFAULT_T,
                  p: int = DEFAULT_P) -> bytes:
    if len(fk) != 32 or len(salt) != 16 or len(iv) != 12:
        raise ValueError("longitudes de clave/salt/iv inválidas")
    kek = derive_kek(passphrase, salt, m, t, p)
    wrapped = AESGCM(kek).encrypt(iv, fk, b"refugio-bak-v1")
    header = MAGIC + (" ".join((
        _b64u(salt), str(m), str(t), str(p), _b64u(iv), _b64u(wrapped),
    ))).encode("ascii") + b"\n"
    return header + encrypt(fk, plaintext)


def restore_backup(passphrase: bytes, blob: bytes) -> bytes:
    if not blob.startswith(MAGIC):
        raise ValueError("no es una copia RMP-BAK")
    nl = blob.index(b"\n", len(MAGIC))
    parts = blob[len(MAGIC):nl].decode("ascii").split(" ")
    if len(parts) != 6:
        raise ValueError("cabecera inválida")
    salt, m, t, p, iv, wrapped = (_unb64u(parts[0]), int(parts[1]), int(parts[2]),
                                  int(parts[3]), _unb64u(parts[4]), _unb64u(parts[5]))
    kek = derive_kek(passphrase, salt, m, t, p)
    try:
        fk = AESGCM(kek).decrypt(iv, wrapped, b"refugio-bak-v1")
    except Exception as exc:
        raise ValueError("contraseña incorrecta o copia manipulada") from exc
    return decrypt(fk, blob[nl + 1:])


__all__ = ["create_backup", "restore_backup", "derive_kek", "DEFAULT_M", "DEFAULT_T",
           "DEFAULT_P", "CHUNK", "struct"]
