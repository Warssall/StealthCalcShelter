"""Base64 URL-safe sin relleno (RMP §2). El decodificador acepta relleno y
alfabeto estándar para robustez."""


def b64u_encode(data: bytes) -> str:
    import base64

    return base64.urlsafe_b64encode(data).rstrip(b"=").decode("ascii")


def b64u_decode(text: str) -> bytes:
    import base64

    raw = text.strip().encode("ascii")
    raw = raw.replace(b"+", b"-").replace(b"/", b"_")
    raw = raw.rstrip(b"=")
    raw += b"=" * (-len(raw) % 4)
    return base64.urlsafe_b64decode(raw)
