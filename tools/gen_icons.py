#!/usr/bin/env python3
"""Rasterise the launcher icon for pre-adaptive-API densities.

The app icon is an <adaptive-icon> (API 26+), but `aapt2` drops the generic `anydpi` variant when a
`-v26` one exists, so pre-26 launchers must fall back to real raster mipmaps.  The drawing mirrors
res/drawable/ic_launcher_foreground.xml over the same gradient, so icon and splash stay consistent.

Pure Python (no Pillow, no rsvg): the shapes are simple enough to rasterise directly with
anti-aliasing by supersampling.  Run: python3 tools/gen_icons.py
"""
import os
import struct
import zlib

SIZES = {
    "mipmap-mdpi": 48,
    "mipmap-hdpi": 72,
    "mipmap-xhdpi": 96,
    "mipmap-xxhdpi": 144,
    "mipmap-xxxhdpi": 192,
}
ROOT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res")

# Gradient stops of the background (same as ic_launcher_background.xml).
STOPS = [(0.00, (0x6C, 0x4D, 0xFF)), (0.55, (0x3D, 0x6B, 0xFF)), (1.00, (0x22, 0xC1, 0xB0))]


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def gradient(t):
    t = min(max(t, 0.0), 1.0)
    for i in range(len(STOPS) - 1):
        p0, c0 = STOPS[i]
        p1, c1 = STOPS[i + 1]
        if p0 <= t <= p1:
            return lerp(c0, c1, (t - p0) / (p1 - p0) if p1 > p0 else 0.0)
    return STOPS[-1][1]


def over(dst, src, alpha):
    """Alpha-composite `src` over `dst` with coverage `alpha`."""
    return tuple(int(round(src[i] * alpha + dst[i] * (1 - alpha))) for i in range(3))


def render(size: int, rounded: bool):
    """Draw the icon in normalized [0,1] coordinates with 4x4 supersampling."""
    scale = 4
    px = [[(0, 0, 0, 0) for _ in range(size)] for _ in range(size)]
    corner = 0.22 if rounded else 0.0

    # geometry (normalized): a calculator body with a screen strip and a 3x3 dot grid
    bx0, by0, bw = 0.22, 0.22, 0.56
    bx1, by1 = bx0 + bw, by0 + bw
    brad = 0.09
    sx0, sy0, sw, sh = 0.28, 0.285, 0.44, 0.115
    srad = 0.028
    dot_r = 0.026
    dot_xs = [0.325, 0.5, 0.675]
    dot_ys = [0.49, 0.615, 0.70]
    stroke_half = 0.005

    def in_round_rect(x, y, x0, y0, x1, y1, r):
        cx = min(max(x, x0 + r), x1 - r)
        cy = min(max(y, y0 + r), y1 - r)
        return (x - cx) ** 2 + (y - cy) ** 2 <= r * r

    def sample(x, y):
        if corner > 0:
            # rounded square outer mask
            cx = min(max(x, corner), 1 - corner)
            cy = min(max(y, corner), 1 - corner)
            if (x - cx) ** 2 + (y - cy) ** 2 > corner * corner:
                return None
        color = gradient(0.5 * (x + y))
        # translucent body plate
        if in_round_rect(x, y, bx0, by0, bx1, by1, brad):
            color = over(color, (255, 255, 255), 0.14)
            # hairline border: inside the plate but within `stroke_half` of its edge
            if not in_round_rect(x, y, bx0 + stroke_half, by0 + stroke_half,
                                 bx1 - stroke_half, by1 - stroke_half, max(brad - stroke_half, 0.001)):
                color = over(color, (255, 255, 255), 0.92)
        # screen strip
        if in_round_rect(x, y, sx0, sy0, sx0 + sw, sy0 + sh, srad):
            color = over(color, (255, 255, 255), 0.88)
        # dot grid
        for cy in dot_ys:
            for cx in dot_xs:
                if (x - cx) ** 2 + (y - cy) ** 2 <= dot_r * dot_r:
                    color = over(color, (255, 255, 255), 0.80)
        return color

    total = scale * scale
    for py in range(size):
        for pxx in range(size):
            acc = [0, 0, 0]
            hits = 0
            for sy in range(scale):
                for sxi in range(scale):
                    x = (pxx + (sxi + 0.5) / scale) / size
                    y = (py + (sy + 0.5) / scale) / size
                    c = sample(x, y)
                    if c is not None:
                        acc[0] += c[0]
                        acc[1] += c[1]
                        acc[2] += c[2]
                        hits += 1
            if hits == 0:
                px[py][pxx] = (0, 0, 0, 0)
            else:
                px[py][pxx] = (acc[0] // hits, acc[1] // hits, acc[2] // hits,
                               int(round(255 * hits / total)))
    return px


def write_png(path, pixels):
    h = len(pixels)
    w = len(pixels[0])
    raw = b"".join(
        b"\x00" + b"".join(bytes(p) for p in row)
        for row in pixels
    )

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    png = b"\x89PNG\r\n\x1a\n"
    png += chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(raw, 9))
    png += chunk(b"IEND", b"")
    with open(path, "wb") as f:
        f.write(png)


def main():
    for folder, size in SIZES.items():
        target = os.path.join(ROOT, folder)
        os.makedirs(target, exist_ok=True)
        for name, rounded in (("ic_launcher", False), ("ic_launcher_round", True)):
            path = os.path.join(target, name + ".png")
            write_png(path, render(size, rounded))
            print(f"wrote {path} ({os.path.getsize(path)} bytes)")


if __name__ == "__main__":
    main()
