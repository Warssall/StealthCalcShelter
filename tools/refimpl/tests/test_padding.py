import pytest

from refimpl.b64u import b64u_decode, b64u_encode
from refimpl.padding import BUCKETS, pad, unpad


def test_b64u_roundtrip():
    for data in (b"", b"f", b"fo", b"foo", b"\x00\xff\xfe", bytes(range(32))):
        assert b64u_decode(b64u_encode(data)) == data


def test_b64u_accepts_padding_and_standard_alphabet():
    assert b64u_decode("Zm9vYmFy") == b"foobar"
    assert b64u_decode("Zm9vYmFy==") == b"foobar"  # con relleno
    assert b64u_decode("-_8") == b"\xfb\xff"  # alfabeto url-safe
    assert b64u_decode("-_--") == b"\xfb\xff\xbe"


def test_pad_sizes():
    for n in (0, 1, 255, 256, 1023, 1024, 4194303):
        out = pad(b"a" * n)
        assert len(out) in BUCKETS
        assert unpad(out) == b"a" * n


def test_pad_bucket_boundaries():
    assert len(pad(b"x" * 255)) == 256
    assert len(pad(b"x" * 256)) == 1024  # 256+1 no cabe en 256 → siguiente cubo
    assert len(pad(b"x" * 1023)) == 1024


def test_pad_preserves_trailing_zeros_and_0x80():
    for data in (b"\x00\x00", b"abc\x80", b"\x80", b"\x00" * 40):
        assert unpad(pad(data)) == data


def test_pad_too_large():
    with pytest.raises(ValueError):
        pad(b"x" * 4194304)


def test_unpad_rejects_garbage():
    with pytest.raises(ValueError):
        unpad(b"")
    with pytest.raises(ValueError):
        unpad(b"abc")  # sin 0x80 final
    with pytest.raises(ValueError):
        unpad(b"\x00" * 256)  # solo ceros
