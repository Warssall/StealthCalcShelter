"""RMP-INV v1 — enlaces de invitación de un solo uso (protocol/SPEC.md §5).

El JSON se serializa SIEMPRE con el orden de campos exacto de la especificación
para que el enlace sea byte-exacto entre implementaciones.
"""

import json
import time

from .b64u import b64u_decode, b64u_encode

INVITE_FIELDS = (
    "v", "lid", "srv", "qid", "wtok", "ik", "reg", "dev",
    "spk_id", "spk", "spk_sig", "ky_id", "ky", "ky_sig",
    "opk_id", "opk", "alias", "exp",
)
BYTE_FIELDS = {"lid", "qid", "wtok", "ik", "spk", "spk_sig", "ky", "ky_sig", "opk"}
INT_FIELDS = {"v", "reg", "dev", "spk_id", "ky_id", "opk_id", "exp"}
LINK_PREFIX = "refugio://invite#"


def dumps_invite(invite: dict) -> bytes:
    missing = [f for f in INVITE_FIELDS if f not in invite]
    if missing:
        raise ValueError("campos ausentes: %s" % missing)
    obj = {}
    for field in INVITE_FIELDS:
        value = invite[field]
        if field in BYTE_FIELDS:
            obj[field] = b64u_encode(value)
        elif field in INT_FIELDS:
            obj[field] = int(value)
        else:
            obj[field] = str(value)
    return json.dumps(obj, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def loads_invite(payload: bytes) -> dict:
    obj = json.loads(payload.decode("utf-8"))
    if not isinstance(obj, dict):
        raise ValueError("payload inválido")
    out = {}
    for field in INVITE_FIELDS:
        if field not in obj:
            raise ValueError("campo ausente: %s" % field)
        value = obj[field]
        if field in BYTE_FIELDS:
            out[field] = b64u_decode(value)
        elif field in INT_FIELDS:
            out[field] = int(value)
        else:
            out[field] = str(value)
    if out["v"] != 1:
        raise ValueError("versión no soportada")
    if not (1 <= out["reg"] <= 16380):
        raise ValueError("reg fuera de rango")
    if not (1 <= out["dev"] <= 127):
        raise ValueError("dev fuera de rango")
    return out


def encode_link(invite: dict) -> str:
    return LINK_PREFIX + b64u_encode(dumps_invite(invite))


def parse_link(link: str) -> dict:
    link = link.strip()
    if not link.startswith(LINK_PREFIX):
        raise ValueError("esquema de enlace inválido")
    return loads_invite(b64u_decode(link[len(LINK_PREFIX):]))


def is_expired(invite: dict, now: float | None = None) -> bool:
    return (now if now is not None else time.time()) > invite["exp"]
