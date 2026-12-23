"""Refugio — implementación de referencia de los formatos RMP v1 (AGPL-3.0-only).

Únicamente formatos y codecs definidos en protocol/SPEC.md. El cifrado de sesión
(PQXDH + Double Ratchet) lo proporciona libsignal en la app Android; aquí no se
implementa criptografía de sesión propia.
"""

from .b64u import b64u_decode, b64u_encode
from .padding import pad, unpad

__all__ = ["b64u_encode", "b64u_decode", "pad", "unpad"]
