"""RMP-PAD v1 — relleno de mensajes (protocol/SPEC.md §3)."""

BUCKETS = (256, 1024, 4096, 16384, 65536, 262144, 1048576, 4194304)


def pad(data: bytes) -> bytes:
    if len(data) + 1 > BUCKETS[-1]:
        raise ValueError("datos demasiado grandes para RMP-PAD")
    for bucket in BUCKETS:
        if len(data) + 1 <= bucket:
            return data + b"\x80" + b"\x00" * (bucket - len(data) - 1)
    raise AssertionError("inacabable")


def unpad(block: bytes) -> bytes:
    if not block:
        raise ValueError("bloque vacío")
    end = len(block)
    while end > 0 and block[end - 1] == 0:
        end -= 1
    if end == 0 or block[end - 1] != 0x80:
        raise ValueError("relleno inválido")
    return block[: end - 1]
