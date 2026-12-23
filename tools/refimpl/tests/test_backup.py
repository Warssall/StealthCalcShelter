import os

import pytest

from refimpl.backup import create_backup, derive_kek, restore_backup

# Parámetros pequeños para pruebas rápidas (los de producción: m=65536,t=3,p=1)
M, T, P = 8192, 2, 1


def test_backup_roundtrip():
    fk, salt, iv = os.urandom(32), os.urandom(16), os.urandom(12)
    data = os.urandom(10000)
    blob = create_backup("contraseña de prueba".encode("utf-8"), data, fk=fk, salt=salt, iv=iv,
                         m=M, t=T, p=P)
    assert blob.startswith(b"RBAK1\n")
    assert restore_backup("contraseña de prueba".encode("utf-8"), blob) == data


def test_backup_wrong_password():
    fk, salt, iv = os.urandom(32), os.urandom(16), os.urandom(12)
    blob = create_backup("secreta".encode("utf-8"), b"datos", fk=fk, salt=salt, iv=iv, m=M, t=T, p=P)
    with pytest.raises(ValueError):
        restore_backup("equivocada".encode("utf-8"), blob)


def test_backup_tamper_header():
    fk, salt, iv = os.urandom(32), os.urandom(16), os.urandom(12)
    blob = bytearray(create_backup("secreta".encode("utf-8"), b"datos", fk=fk, salt=salt, iv=iv,
                                   m=M, t=T, p=P))
    blob[len(blob) - 1] ^= 0x40
    with pytest.raises(ValueError):
        restore_backup("secreta".encode("utf-8"), bytes(blob))


def test_argon2id_deterministic():
    # Argon2id (RFC 9106, v=0x13) tal como lo implementa libargon2 de referencia
    # (argon2-cffi). El vector exacto resultante se publica en
    # protocol/test-vectors.json y debe coincidir con la implementación Kotlin
    # (BouncyCastle) en las pruebas unitarias de la app.
    a = derive_kek(b"password", b"somesalt", m=64, t=2, p=1)
    b = derive_kek(b"password", b"somesalt", m=64, t=2, p=1)
    assert len(a) == 32
    assert a == b
    assert a != derive_kek(b"password", b"somesalt2", m=64, t=2, p=1)
