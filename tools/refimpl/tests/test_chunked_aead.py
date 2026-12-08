import os

import pytest

from refimpl.chunked_aead import CHUNK, decrypt, encrypt

KEY = bytes(range(32))


def test_roundtrip_small():
    for n in (0, 1, 15, 16, 1000, CHUNK - 1):
        pt = os.urandom(n) if n else b""
        blob = encrypt(KEY, pt)
        assert decrypt(KEY, blob) == pt


def test_roundtrip_multichunk():
    pt = os.urandom(CHUNK + 7)
    assert decrypt(KEY, encrypt(KEY, pt)) == pt
    pt2 = os.urandom(2 * CHUNK + 1)
    assert decrypt(KEY, encrypt(KEY, pt2)) == pt2


def test_roundtrip_with_aad():
    pt = b"hola mundo"
    aad = b"contexto"
    assert decrypt(KEY, encrypt(KEY, pt, aad), aad) == pt
    with pytest.raises(ValueError):
        decrypt(KEY, encrypt(KEY, pt, aad), b"otro")
    with pytest.raises(ValueError):
        decrypt(KEY, encrypt(KEY, pt, aad))


def test_deterministic():
    pt = b"vector determinista"
    assert encrypt(KEY, pt) == encrypt(KEY, pt)


def test_wrong_key_fails():
    blob = encrypt(KEY, b"secreto")
    with pytest.raises(ValueError):
        decrypt(bytes(32), blob)


def test_tamper_fails():
    blob = bytearray(encrypt(KEY, b"secreto largo" * 100))
    blob[-1] ^= 0x01
    with pytest.raises(ValueError):
        decrypt(KEY, bytes(blob))


def test_truncation_fails():
    blob = encrypt(KEY, os.urandom(CHUNK + 5))
    # quitar el último bloque enmarcado deja el primero marcado como "no final"
    with pytest.raises(ValueError):
        decrypt(KEY, blob[: len(blob) - 40])


def test_reorder_fails():
    # intercambiar dos bloques rompe la autenticación (aad incluye el índice)
    pt = os.urandom(CHUNK + 5)
    blob = bytearray(encrypt(KEY, pt))
    # trocear
    first_len = int.from_bytes(blob[8:12], "big") + 4
    body = bytes(blob[12:])
    a, b = body[:first_len - 4], body[first_len - 4:]
    rebuilt = bytes(blob[:12]) + len(b).to_bytes(4, "big") + b + len(a).to_bytes(4, "big") + a
    with pytest.raises(ValueError):
        decrypt(KEY, rebuilt)
