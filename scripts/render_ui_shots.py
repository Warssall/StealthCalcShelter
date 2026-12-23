#!/usr/bin/env python3
"""Genera renders de referencia de la interfaz de Allwars Tries Chat.

Estos PNG NO son capturas de un dispositivo: son renders programáticos con la
paleta oficial (values/colors.xml) y los textos reales de values/strings.xml,
para documentar el diseño sin necesidad de emulador. Requiere Pillow.
"""
import math
import pathlib

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = pathlib.Path(__file__).resolve().parent.parent / "docs" / "screenshots"
OUT.mkdir(parents=True, exist_ok=True)

FONT_DIR = "/usr/share/fonts/truetype/dejavu"

# Paleta oficial (values/colors.xml)
AMOLED = (0, 0, 0)
BG = (9, 7, 15)
SURFACE = (20, 16, 30)
CARD = (29, 21, 43)
STROKE = (48, 36, 63)
PRIMARY = (124, 58, 237)
SECONDARY = (147, 51, 234)
ACCENT = (168, 85, 247)
HIGHLIGHT = (196, 181, 253)
TEXT = (245, 243, 255)
TEXT2 = (163, 154, 181)
WHITE = (255, 255, 255)
WARNING = (251, 191, 36)

W, H = 540, 1200


def font(size, bold=False, mono=False):
    name = "DejaVuSansMono.ttf" if mono else ("DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf")
    return ImageFont.truetype(f"{FONT_DIR}/{name}", size)


def vgrad(draw, box, c1, c2):
    x0, y0, x1, y1 = box
    for y in range(y0, y1):
        t = (y - y0) / max(1, y1 - y0 - 1)
        c = tuple(int(a + (b - a) * t) for a, b in zip(c1, c2))
        draw.line([(x0, y), (x1, y)], fill=c)


def radial_glow(img, cx, cy, radius, color, max_alpha=160):
    glow = Image.new("RGBA", img.size, (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    steps = 42
    for i in range(steps, 0, -1):
        r = radius * i / steps
        a = int(max_alpha * (1 - i / steps) ** 1.6)
        gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=color + (a,))
    glow = glow.filter(ImageFilter.GaussianBlur(6))
    img.alpha_composite(glow)


def rounded(draw, box, radius, fill=None, outline=None, width=1):
    draw.rounded_rectangle(box, radius=radius, fill=fill, outline=outline, width=width)


def draw_logo_mark(img, d, cx, cy, s):
    """Logotipo: burbuja con escudo geométrico y candado (ic_logo)."""
    # Burbuja con cola + degradado violeta
    bx0, by0 = cx - s, cy - s * 0.92
    bx1, by1 = cx + s, cy + s * 0.68
    tx, ty = bx0 + s * 0.30, by1 - s * 0.05
    mask = Image.new("L", img.size, 0)
    md = ImageDraw.Draw(mask)
    md.rounded_rectangle([bx0, by0, bx1, by1], radius=int(s * 0.42), fill=255)
    md.polygon([(tx, ty - s * 0.06), (tx + s * 0.44, ty), (tx, ty + s * 0.36)], fill=255)
    grad = Image.new("RGBA", img.size, (0, 0, 0, 0))
    gd = ImageDraw.Draw(grad)
    for y in range(int(by0), int(by1 + s * 0.38)):
        t = (y - by0) / max(1, (by1 + s * 0.38) - by0)
        gd.line([(bx0, y), (bx1, y)], fill=(int(124 + 24 * t), int(58 - 6 * t), int(237 - 3 * t), 255))
    grad.putalpha(mask)
    img.alpha_composite(grad)

    # Escudo blanco (dentro de la burbuja)
    sw, sh = s * 0.50, s * 0.56
    pts = [
        (cx - sw, cy - sh * 0.72), (cx + sw, cy - sh * 0.72),
        (cx + sw, cy + sh * 0.10), (cx + sw * 0.45, cy + sh * 0.70),
        (cx, cy + sh), (cx - sw * 0.45, cy + sh * 0.70), (cx - sw, cy + sh * 0.10),
    ]
    d.polygon(pts, fill=WHITE)
    inner = [
        (cx - sw * 0.74, cy - sh * 0.50), (cx + sw * 0.74, cy - sh * 0.50),
        (cx + sw * 0.74, cy + sh * 0.08), (cx + sw * 0.33, cy + sh * 0.50),
        (cx, cy + sh * 0.68), (cx - sw * 0.33, cy + sh * 0.50), (cx - sw * 0.74, cy + sh * 0.08),
    ]
    d.polygon(inner, fill=SECONDARY)

    # Candado centrado en el escudo
    lw = max(3, int(s * 0.075))
    r = s * 0.135
    d.arc([cx - r, cy - sh * 0.30, cx + r, cy - sh * 0.30 + r * 2],
          start=180, end=360, fill=WHITE, width=lw)
    rounded(d, [cx - s * 0.155, cy - sh * 0.28, cx + s * 0.155, cy + sh * 0.18],
            radius=int(s * 0.055), fill=WHITE)
    d.ellipse([cx - s * 0.032, cy - sh * 0.07, cx + s * 0.032, cy + sh * 0.02], fill=SECONDARY)


def screen(bg_color=BG):
    img = Image.new("RGBA", (W, H), bg_color + (255,))
    return img, ImageDraw.Draw(img)


def navbar(d):
    rounded(d, [0, H - 96, W, H], radius=26, fill=SURFACE)
    labels = [("Chats", True), ("Contactos", False), ("Ajustes", False)]
    for i, (lab, active) in enumerate(labels):
        x = W * (i + 0.5) / 3
        if active:
            rounded(d, [x - 52, H - 82, x + 52, H - 40], radius=21, fill=(42, 22, 80))
        d.ellipse([x - 8, H - 74, x + 8, H - 58], fill=ACCENT if active else TEXT2)
        d.text((x, H - 34), lab, font=font(13), fill=ACCENT if active else TEXT2, anchor="mm")


def pill(d, box, text, color=ACCENT):
    rounded(d, box, radius=14, fill=CARD, outline=STROKE)
    d.text(((box[0] + box[2]) / 2, (box[1] + box[3]) / 2), text, font=font(12), fill=color, anchor="mm")


def render_splash():
    img, d = screen((5, 3, 8))
    radial_glow(img, W // 2, int(H * 0.40), 420, (61, 36, 112), max_alpha=150)
    draw_logo_mark(img, d, W // 2, int(H * 0.36), 110)
    d.text((W // 2, int(H * 0.52)), "Allwars Tries Chat", font=font(30, bold=True), fill=TEXT, anchor="mm")
    d.text((W // 2, int(H * 0.565)), "Mensajería cifrada de extremo a extremo", font=font(15), fill=TEXT2, anchor="mm")
    img.convert("RGB").save(OUT / "splash.png")


def render_lock():
    img, d = screen()
    radial_glow(img, W // 2, 320, 230, (76, 42, 158), max_alpha=150)
    draw_logo_mark(img, d, W // 2, 320, 86)
    d.text((W // 2, 500), "Allwars Tries Chat bloqueado", font=font(24, bold=True), fill=TEXT, anchor="mm")
    d.text((W // 2, 536), "Desbloquea para continuar", font=font(14), fill=TEXT2, anchor="mm")
    rounded(d, [50, 600, W - 50, 654], radius=26, fill=SURFACE)
    d.text((76, 627), "Contraseña de bóveda", font=font(15), fill=TEXT2, anchor="lm")
    rounded(d, [50, 676, W - 50, 732], radius=20, fill=PRIMARY)
    d.text((W // 2, 704), "Desbloquear", font=font(17, bold=True), fill=WHITE, anchor="mm")
    rounded(d, [50, 748, W - 50, 802], radius=20, fill=SURFACE, outline=ACCENT)
    d.text((W // 2, 775), "Usar huella dactilar", font=font(15), fill=ACCENT, anchor="mm")
    img.convert("RGB").save(OUT / "lock.png")


def render_chats():
    img, d = screen()
    d.text((24, 40), "Allwars Tries Chat", font=font(27, bold=True), fill=TEXT)
    d.text((24, 82), "Mensajería cifrada de extremo a extremo", font=font(13), fill=TEXT2)
    pill(d, [24, 112, 340, 148], "Conexión directa · sin fugas")
    rounded(d, [24, 168, W - 24, 216], radius=24, fill=CARD)
    d.text((48, 192), "Buscar conversaciones…", font=font(15), fill=TEXT2, anchor="lm")

    rows = [
        ("Ma", "Marta Ibáñez", "Cifrado de extremo a extremo", "12:42", "3", True),
        ("GD", "Grupo desarrollo", "Ana: listo para la revisión", "11:20", "12", False),
        ("SR", "Sergio R.", "", "ayer", "", False),
        ("PT", "Protocolo Tor", "Grupo · puente actualizado", "04/12", "", True),
    ]
    y = 236
    for ini, title, sub, time, unread, pin in rows:
        rounded(d, [16, y, W - 16, y + 92], radius=20, fill=CARD)
        # avatar circular con degradado
        tmp = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        td = ImageDraw.Draw(tmp)
        avx0, avy0, avx1, avy1 = 34, y + 16, 94, y + 76
        acx, acy, ar = (avx0 + avx1) / 2, (avy0 + avy1) / 2, (avx1 - avx0) / 2
        for i in range(int(avy1 - avy0)):
            yy = avy0 + i
            dx = (ar ** 2 - (yy - acy) ** 2) ** 0.5
            t = i / max(1, (avy1 - avy0 - 1))
            c = (int(109 + (168 - 109) * t), int(40 + (85 - 40) * t), int(217 + (247 - 217) * t), 255)
            td.line([(acx - dx, yy), (acx + dx, yy)], fill=c)
        img.alpha_composite(tmp)
        d.text((64, y + 46), ini, font=font(18, bold=True), fill=WHITE, anchor="mm")
        d.text((110, y + 32), title, font=font(17, bold=True), fill=TEXT, anchor="lm")
        if sub:
            d.text((110, y + 62), sub[:34], font=font(13), fill=TEXT2, anchor="lm")
        d.text((W - 30, y + 26), time, font=font(11), fill=TEXT2, anchor="rm")
        if pin:
            px, py = W - 36, y + 52
            d.ellipse([px - 5, py - 5, px + 5, py + 5], fill=HIGHLIGHT)
            d.line([(px, py + 4), (px - 3, py + 12)], fill=HIGHLIGHT, width=2)
        if unread:
            bx = W - 30
            rounded(d, [bx - 30, y + 42, bx, y + 68], radius=13, fill=PRIMARY)
            d.text((bx - 15, y + 55), unread, font=font(12, bold=True), fill=WHITE, anchor="mm")
        y += 102

    # FAB
    radial_glow(img, W - 74, H - 170, 120, (124, 58, 237), max_alpha=110)
    rounded(d, [W - 106, H - 202, W - 42, H - 138], radius=32, fill=PRIMARY)
    d.line([W - 84, H - 170, W - 58, H - 170], fill=WHITE, width=6)
    d.line([W - 71, H - 183, W - 71, H - 157], fill=WHITE, width=6)
    navbar(d)
    img.convert("RGB").save(OUT / "chats.png")


def render_chat():
    img, d = screen()
    d.text((24, 36), "Marta Ibáñez", font=font(22, bold=True), fill=TEXT)
    d.ellipse([26, 76, 38, 88], fill=ACCENT)
    d.text((46, 74), "Cifrado de extremo a extremo", font=font(12), fill=ACCENT, anchor="lm")
    d.line([(0, 104), (W, 104)], fill=STROKE)

    def bubble(x, y, w, h, mine, text, meta):
        tmp = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        td = ImageDraw.Draw(tmp)
        if mine:
            for i in range(h):
                t = i / max(1, h - 1)
                c = (int(124 + (147 - 124) * t), int(58 + (51 - 58) * t), int(237 + (234 - 237) * t), 255)
                td.line([(x + 14, y + i), (x + w - 14, y + i)], fill=c)
            td.rounded_rectangle([x + 14, y, x + w - 14, y + h], radius=22, fill=None)
            mask = Image.new("L", (W, H), 0)
            ImageDraw.Draw(mask).rounded_rectangle([x + 14, y, x + w - 14, y + h], radius=22, fill=255)
            grad = tmp.copy()
            tmp.paste(grad, (0, 0), mask)
        else:
            td.rounded_rectangle([x + 14, y, x + w - 14, y + h], radius=22, fill=CARD, outline=STROKE)
        img.alpha_composite(tmp)
        d.text((x + 32, y + 18), text, font=font(15), fill=TEXT if mine else TEXT)
        d.text((x + w - 32, y + h - 22), meta, font=font(10),
               fill=HIGHLIGHT if mine else TEXT2, anchor="rm")

    bubble(120, 140, 396, 92, True, "Hola, ¿todo listo para la revisión?", "✓ 12:38")
    bubble(24, 252, 400, 92, False, "Sí, la clave de seguridad coincide.", "Marta · 12:40")
    bubble(120, 364, 396, 92, True, "Perfecto. Envío el informe cifrado.", "✓ 12:42")

    # barra de entrada
    rounded(d, [16, H - 128, 76, H - 68], radius=16, fill=SURFACE)
    d.line([(46 - 9, H - 98), (46 + 9, H - 98)], fill=ACCENT, width=4)
    d.line([(46, H - 98 - 9), (46, H - 98 + 9)], fill=ACCENT, width=4)
    rounded(d, [86, H - 128, 146, H - 68], radius=16, fill=SURFACE)
    rounded(d, [116 - 6, H - 98 - 10, 116 + 6, H - 98 + 6], radius=6, fill=ACCENT)
    d.arc([116 - 10, H - 98 - 12, 116 + 10, H - 98 + 6], start=0, end=180, fill=ACCENT, width=3)
    rounded(d, [156, H - 132, 424, H - 64], radius=34, fill=SURFACE)
    d.text((184, H - 98), "Mensaje cifrado…", font=font(15), fill=TEXT2, anchor="lm")
    rounded(d, [436, H - 132, 512, H - 56], radius=38, fill=PRIMARY)
    d.polygon([(458, H - 94), (494, H - 106), (458, H - 118), (458, H - 102), (478, H - 102), (458, H - 98)], fill=WHITE)
    img.convert("RGB").save(OUT / "chat.png")


def render_settings():
    img, d = screen()
    d.text((24, 40), "Ajustes", font=font(27, bold=True), fill=TEXT)
    items = [
        "Apariencia", "Red y Tor", "Servidores", "Privacidad",
        "Almacenamiento y copias", "Perfiles", "Llamadas", "Información",
    ]
    y = 110
    for lab in items:
        rounded(d, [16, y, W - 16, y + 68], radius=20, fill=CARD)
        d.ellipse([32, y + 18, 64, y + 50], outline=ACCENT, width=3)
        d.text((84, y + 34), lab, font=font(16), fill=TEXT, anchor="lm")
        y += 80
    navbar(d)
    img.convert("RGB").save(OUT / "settings.png")


def render_logo():
    # Marca a 512×512 sobre fondo negro (incluye glow violeta)
    size = 512
    img = Image.new("RGBA", (size, size), (5, 3, 8, 255))
    d = ImageDraw.Draw(img)
    radial_glow(img, size // 2, int(size * 0.46), 300, (61, 36, 112), max_alpha=160)
    draw_logo_mark(img, d, size // 2, int(size * 0.46), 150)
    img.convert("RGB").save(OUT / "logo.png")

    # Icono de lanzador (fondo degradado + marca)
    icon = Image.new("RGBA", (size, size), (0, 0, 0, 255))
    idraw = ImageDraw.Draw(icon)
    for y in range(size):
        t = y / size
        idraw.line([(0, y), (size, y)], fill=(int(36 - 13 * t), int(21 - 14 * t), int(71 - 51 * t), 255))
    draw_logo_mark(icon, idraw, size // 2, size // 2, 118)
    mask = Image.new("L", (size, size), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, size, size], radius=96, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(icon, (0, 0), mask)
    out.save(OUT / "launcher_icon.png")


if __name__ == "__main__":
    render_splash()
    render_lock()
    render_chats()
    render_chat()
    render_settings()
    render_logo()
    print("renders generados en", OUT)
