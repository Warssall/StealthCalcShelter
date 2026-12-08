"""RMP-MSG v1 — cuerpos de mensaje JSON canónicos (protocol/SPEC.md §6).

Cada tipo tiene un ORDEN DE CAMPOS fijo; los analizadores aceptan cualquier orden.
Los campos binarios (identificadores, claves, hashes) viajan en base64url sin
relleno; `dist` (distributionId de Sender Keys) es una cadena UUID.
"""

import json

from .b64u import b64u_decode, b64u_encode

# Orden de campos exacto por tipo (tras "v" y "t").
FIELD_ORDER = {
    "hello": ("v", "t", "queue", "alias", "avatar"),
    "text": ("v", "t", "mid", "ts", "body", "reply", "ttl", "once"),
    "edit": ("v", "t", "mid", "ts", "body"),
    "delete": ("v", "t", "mids"),
    "reaction": ("v", "t", "mid", "emoji", "on"),
    "receipt": ("v", "t", "mids", "kind"),
    "typing": ("v", "t", "on"),
    "attach": ("v", "t", "mid", "ts", "aid", "name", "mime", "size", "sha256",
               "srv", "bid", "btok", "fkey", "thumb", "dur", "once", "ttl"),
    "profile": ("v", "t", "alias", "avatar"),
    "group_create": ("v", "t", "gid", "name", "members"),
    "group_skdm": ("v", "t", "gid", "dist", "skdm"),
    "group_add": ("v", "t", "gid", "member"),
    "group_remove": ("v", "t", "gid", "member"),
    "group_update": ("v", "t", "gid", "name"),
}
QUEUE_FIELDS = ("srv", "qid", "wtok")

# Campos con un único valor binario (bytes <-> b64u).
BYTE_FIELDS = {"mid", "reply", "avatar", "aid", "sha256", "bid", "btok", "fkey",
               "thumb", "gid", "member", "skdm"}
# Campos con lista de valores binarios.
BYTE_LIST_FIELDS = {"mids", "members"}
# Campos binarios dentro del objeto anidado "queue".
QUEUE_BYTE_FIELDS = {"qid", "wtok"}


def _encode_field(name, value):
    if name in BYTE_FIELDS:
        return b64u_encode(value)
    if name in BYTE_LIST_FIELDS:
        return [b64u_encode(v) for v in value]
    return value


def _decode_field(name, value):
    if name in BYTE_FIELDS:
        return b64u_decode(value)
    if name in BYTE_LIST_FIELDS:
        return [b64u_decode(v) for v in value]
    return value


def dumps_message(msg: dict) -> bytes:
    kind = msg.get("t")
    if kind not in FIELD_ORDER:
        raise ValueError("tipo de mensaje desconocido: %r" % kind)
    ordered = {"v": 1, "t": kind}
    for field in FIELD_ORDER[kind]:
        if field in ("v", "t") or field not in msg or msg[field] is None:
            continue
        value = msg[field]
        if field == "queue":
            ordered[field] = {
                k: (b64u_encode(value[k]) if k in QUEUE_BYTE_FIELDS else value[k])
                for k in QUEUE_FIELDS
            }
        else:
            ordered[field] = _encode_field(field, value)
    return json.dumps(ordered, separators=(",", ":"), ensure_ascii=False).encode("utf-8")


def loads_message(payload: bytes) -> dict:
    obj = json.loads(payload.decode("utf-8"))
    kind = obj.get("t")
    if kind not in FIELD_ORDER:
        raise ValueError("tipo de mensaje desconocido: %r" % kind)
    if obj.get("v") != 1:
        raise ValueError("versión no soportada")
    out = {"v": 1, "t": kind}
    for field in FIELD_ORDER[kind]:
        if field in ("v", "t") or field not in obj or obj[field] is None:
            continue
        value = obj[field]
        if field == "queue":
            out[field] = {
                k: (b64u_decode(value[k]) if k in QUEUE_BYTE_FIELDS else value[k])
                for k in QUEUE_FIELDS
            }
        else:
            out[field] = _decode_field(field, value)
    return out
