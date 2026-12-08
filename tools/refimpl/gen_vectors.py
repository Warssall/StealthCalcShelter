#!/usr/bin/env python3
"""Genera protocol/test-vectors.json a partir de esta implementación de
referencia. Los vectores son deterministas y se verifican también desde las
pruebas unitarias Kotlin de la app (app/src/test)."""

import hashlib
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from refimpl.backup import derive_kek  # noqa: E402
from refimpl.b64u import b64u_encode  # noqa: E402
from refimpl.chunked_aead import CHUNK, encrypt  # noqa: E402
from refimpl.invite import dumps_invite, encode_link  # noqa: E402
from refimpl.messages import dumps_message  # noqa: E402
from refimpl.padding import pad  # noqa: E402

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)),
                   "..", "..", "protocol", "test-vectors.json")


def hexs(b: bytes) -> str:
    return b.hex()


def main() -> None:
    key = hashlib.sha256(b"refugio test file key 1").digest()

    padding = []
    for data in (b"", b"hola", b"x" * 255, b"x" * 256, b"\x00\x80\x00", b"y" * 1000):
        padding.append({"in": hexs(data), "out": hexs(pad(data))})

    caead = []
    for n, aad in ((0, b""), (1, b""), (15, b""), (1000, b"ctx"), (CHUNK - 1, b""),
                   (CHUNK, b""), (CHUNK + 1, b"ctx")):
        pt = bytes((i * 7 + 3) % 256 for i in range(n))
        blob = encrypt(key, pt, aad)
        caead.append({
            "plaintext_len": n,
            "plaintext_sha256": hexs(hashlib.sha256(pt).digest()),
            "aad": hexs(aad),
            "ciphertext_len": len(blob),
            "ciphertext_sha256": hexs(hashlib.sha256(blob).digest()),
            "head16": hexs(blob[:16]),
        })

    invite = {
        "v": 1, "lid": b"L" * 8, "srv": "relay.example:443", "qid": b"Q" * 32,
        "wtok": b"W" * 32, "ik": b"I" * 32, "reg": 1234, "dev": 1,
        "spk_id": 7, "spk": b"S" * 32, "spk_sig": b"Z" * 64,
        "ky_id": 9, "ky": b"K" * 1568, "ky_sig": b"Y" * 64,
        "opk_id": 3, "opk": b"O" * 32, "alias": "Ana", "exp": 2000000000,
    }
    invite_bytes = dumps_invite(invite)

    text_msg = {"v": 1, "t": "text", "mid": b"\x01" * 16, "ts": 1700000000000,
                "body": "hola", "reply": None, "ttl": 60, "once": False}
    hello_msg = {"v": 1, "t": "hello",
                 "queue": {"srv": "r.example:443", "qid": b"\x02" * 32,
                           "wtok": b"\x03" * 32},
                 "alias": "Ana"}

    argon = derive_kek(b"password", b"somesalt", m=64, t=2, p=1)

    vectors = {
        "version": 1,
        "generated_by": "tools/refimpl/gen_vectors.py",
        "b64u": [
            {"in": hexs(b""), "out": ""},
            {"in": hexs(b"f"), "out": "Zg"},
            {"in": hexs(b"fo"), "out": "Zm8"},
            {"in": hexs(b"foo"), "out": "Zm9v"},
            {"in": hexs(b"\xfb\xff\xbe"), "out": "-_--"},
        ],
        "padding": padding,
        "chunked_aead": {
            "key": hexs(key),
            "chunk": CHUNK,
            "cases": caead,
        },
        "invite": {
            "fields": {k: (hexs(v) if isinstance(v, bytes) else v)
                       for k, v in invite.items()},
            "json_hex": hexs(invite_bytes),
            "link": encode_link(invite),
        },
        "messages": {
            "text_hex": hexs(dumps_message(text_msg)),
            "hello_hex": hexs(dumps_message(hello_msg)),
        },
        "argon2id": {
            "password": hexs(b"password"),
            "salt": hexs(b"somesalt"),
            "m": 64, "t": 2, "p": 1,
            "derived_hex": hexs(argon),
        },
    }

    with open(OUT, "w", encoding="utf-8") as fh:
        json.dump(vectors, fh, indent=2, sort_keys=True)
        fh.write("\n")
    print("vectores escritos en", os.path.normpath(OUT))


if __name__ == "__main__":
    main()
