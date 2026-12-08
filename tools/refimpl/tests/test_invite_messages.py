import time

import pytest

from refimpl.invite import (
    encode_link, is_expired, loads_invite, parse_link,
)
from refimpl.messages import dumps_message, loads_message


def _invite(**over):
    base = {
        "v": 1, "lid": b"L" * 8, "srv": "relay.example:443", "qid": b"Q" * 32,
        "wtok": b"W" * 32, "ik": b"I" * 32, "reg": 1234, "dev": 1,
        "spk_id": 7, "spk": b"S" * 32, "spk_sig": b"Z" * 64,
        "ky_id": 9, "ky": b"K" * 1568, "ky_sig": b"Y" * 64,
        "opk_id": 3, "opk": b"O" * 32, "alias": "Ana", "exp": 2000000000,
    }
    base.update(over)
    return base


def test_invite_roundtrip():
    inv = _invite()
    link = encode_link(inv)
    assert link.startswith("refugio://invite#")
    out = parse_link(link)
    for key, value in inv.items():
        assert out[key] == value, key


def test_invite_deterministic_order():
    inv = _invite()
    assert encode_link(inv) == encode_link(dict(reversed(list(inv.items()))))


def test_invite_validation():
    with pytest.raises(ValueError):
        loads_invite(b"{}")
    with pytest.raises(ValueError):
        parse_link("https://mal.example/#xx")
    with pytest.raises(ValueError):
        parse_link(encode_link(_invite(dev=0)))
    with pytest.raises(ValueError):
        parse_link(encode_link(_invite(reg=99999)))


def test_invite_expiry():
    inv = _invite(exp=int(time.time()) - 10)
    assert is_expired(inv)
    assert not is_expired(_invite(exp=int(time.time()) + 3600))


def test_text_message_canonical():
    msg = {"v": 1, "t": "text", "mid": b"\x01" * 16, "ts": 1700000000000,
           "body": "hola", "reply": None, "ttl": 60, "once": False}
    payload = dumps_message(msg)
    # Orden exacto: v, t, mid, ts, body, ttl, once (reply ausente se omite)
    assert payload == (
        b'{"v":1,"t":"text","mid":"AQEBAQEBAQEBAQEBAQEBAQ",'
        b'"ts":1700000000000,"body":"hola","ttl":60,"once":false}'
    )
    assert loads_message(payload)["body"] == "hola"


def test_hello_message_canonical():
    msg = {"v": 1, "t": "hello",
           "queue": {"srv": "r.example:443", "qid": b"\x02" * 32, "wtok": b"\x03" * 32},
           "alias": "Ana"}
    payload = dumps_message(msg)
    out = loads_message(payload)
    assert out["queue"]["srv"] == "r.example:443"
    assert payload.startswith(b'{"v":1,"t":"hello","queue":{"srv":')


def test_unknown_type_rejected():
    with pytest.raises(ValueError):
        dumps_message({"v": 1, "t": "nope"})
    with pytest.raises(ValueError):
        loads_message(b'{"v":2,"t":"text"}')
