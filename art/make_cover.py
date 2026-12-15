"""Draws the release cover (docs/promo/cover.png) in Material 3 style.

    python art/make_cover.py [version]
"""
import os, sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.dirname(HERE)
VERSION = sys.argv[1] if len(sys.argv) > 1 else open(os.path.join(ROOT, "VERSION")).read().strip()
S = 2                                   # drawn twice as large, then reduced
W, H = 1280 * S, 720 * S
FONTS = "C:/Windows/Fonts/"

# Material 3 baseline (light) tones
SURFACE = (254, 247, 255)
PRIMARY = (103, 80, 164)
ON_PRIMARY = (255, 255, 255)
PRIMARY_CONT = (234, 221, 255)
ON_PRIMARY_CONT = (33, 0, 93)
TERTIARY_CONT = (255, 216, 228)
SECONDARY_CONT = (232, 222, 248)
INK = (29, 27, 32)
INK_DIM = (73, 69, 79)
OUTLINE = (121, 116, 126)


def font(name, size):
    return ImageFont.truetype(FONTS + name, int(size * S))


def cookie():
    """The scalloped shape of the app icon, as a mask."""
    art = Image.open(os.path.join(ROOT, "art", "foreground.png")).convert("RGBA")
    solid = art.getchannel("A").point(lambda a: 255 if a > 128 else 0)
    solid = solid.crop(solid.getbbox())
    outside = Image.new("L", (solid.width + 2, solid.height + 2), 0)
    outside.paste(solid, (1, 1))
    ImageDraw.floodfill(outside, (0, 0), 128)
    outside = outside.crop((1, 1, solid.width + 1, solid.height + 1))
    return outside.point(lambda v: 0 if v == 128 else 255)


def paste_shape(canvas, mask, centre, width, colour, angle=0):
    height = round(width * mask.height / mask.width)
    m = mask.resize((width, height), Image.LANCZOS).rotate(angle, expand=True, resample=Image.BICUBIC)
    layer = Image.new("RGBA", m.size, colour + (255,))
    canvas.paste(layer, (centre[0] - m.width // 2, centre[1] - m.height // 2), m)


def rounded(canvas, box, radius, fill, shadow=False):
    if shadow:
        glow = Image.new("RGBA", canvas.size, (0, 0, 0, 0))
        d = ImageDraw.Draw(glow)
        x0, y0, x1, y1 = box
        d.rounded_rectangle((x0, y0 + 18 * S, x1, y1 + 18 * S), radius, fill=(60, 40, 100, 90))
        glow = glow.filter(ImageFilter.GaussianBlur(26 * S))
        canvas.alpha_composite(glow)
    ImageDraw.Draw(canvas).rounded_rectangle(box, radius, fill=fill)


def centred(draw, box, text, fnt, fill):
    x0, y0, x1, y1 = box
    w = draw.textlength(text, font=fnt)
    asc, desc = fnt.getmetrics()
    draw.text(((x0 + x1 - w) / 2, (y0 + y1) / 2 - (asc + desc) / 2), text, font=fnt, fill=fill)


def main():
    canvas = Image.new("RGBA", (W, H), SURFACE + (255,))
    mask = cookie()
    # big tonal shapes behind everything
    paste_shape(canvas, mask, (1180 * S, 90 * S), 760 * S, PRIMARY_CONT, 14)
    paste_shape(canvas, mask, (1260 * S, 640 * S), 520 * S, TERTIARY_CONT, -10)
    paste_shape(canvas, mask, (60 * S, 700 * S), 360 * S, SECONDARY_CONT, 20)

    # the phone: a screenshot in a rounded frame
    shot = Image.open(os.path.join(ROOT, "docs", "img", "ambient-watch.png")).convert("RGB")
    pw = 330 * S
    ph = round(pw * shot.height / shot.width)
    frame = (820 * S, 70 * S, 820 * S + pw + 24 * S, 70 * S + ph + 24 * S)
    rounded(canvas, frame, 56 * S, INK + (255,), shadow=True)
    inner = shot.resize((pw, ph), Image.LANCZOS)
    cut = Image.new("L", inner.size, 0)
    ImageDraw.Draw(cut).rounded_rectangle((0, 0, pw, ph), 44 * S, fill=255)
    canvas.paste(inner, (frame[0] + 12 * S, frame[1] + 12 * S), cut)

    # badges as floating cards beside the phone
    for i, kind in enumerate(("creator", "friend", "supporter")):
        badge = Image.open(os.path.join(ROOT, "art", "badge_%s.png" % kind)).convert("RGBA")
        size = 112 * S
        x, y = (1112 + (22 if i == 1 else 0)) * S, (120 + i * 160) * S
        rounded(canvas, (x, y, x + size + 28 * S, y + size + 28 * S), 36 * S, (255, 255, 255, 255), shadow=True)
        canvas.alpha_composite(badge.resize((size, size), Image.LANCZOS), (x + 14 * S, y + 14 * S))

    d = ImageDraw.Draw(canvas)
    # logo and name
    logo = Image.alpha_composite(
        Image.open(os.path.join(ROOT, "art", "background.png")).convert("RGBA"),
        Image.open(os.path.join(ROOT, "art", "foreground.png")).convert("RGBA")).resize((96 * S, 96 * S), Image.LANCZOS)
    lm = Image.new("L", logo.size, 0)
    ImageDraw.Draw(lm).rounded_rectangle((0, 0, 96 * S, 96 * S), 30 * S, fill=255)
    canvas.paste(logo, (70 * S, 70 * S), lm)
    d.text((186 * S, 86 * S), "KitsuTube", font=font("segoeuib.ttf", 52), fill=INK)

    # chip with the version
    chip = (70 * S, 196 * S, 70 * S + 280 * S, 196 * S + 62 * S)
    d.rounded_rectangle(chip, 31 * S, fill=PRIMARY_CONT)
    centred(d, chip, "Обновление " + VERSION, font("segoeuisb.ttf" if os.path.exists(FONTS + "segoeuisb.ttf") else "segoeuib.ttf", 30), ON_PRIMARY_CONT)

    # headline
    head = font("segoeuib.ttf", 92)
    d.text((66 * S, 274 * S), "Вышло", font=head, fill=INK)
    d.text((66 * S, 372 * S), "обновление!", font=head, fill=PRIMARY)
    d.text((70 * S, 502 * S), "Значки каналов и амбиент-свет,\nкоторый продолжает видео за края",
           font=font("segoeui.ttf", 30), fill=INK_DIM, spacing=8 * S)

    # buttons
    b1 = (70 * S, 616 * S, 70 * S + 270 * S, 616 * S + 72 * S)
    d.rounded_rectangle(b1, 36 * S, fill=PRIMARY)
    centred(d, (b1[0] + 56 * S, b1[1], b1[2], b1[3]), "Скачать", font("segoeuib.ttf", 32), ON_PRIMARY)
    ax, ay = b1[0] + 52 * S, (b1[1] + b1[3]) // 2          # a download arrow, drawn: the font has none
    d.rounded_rectangle((ax - 3 * S, ay - 18 * S, ax + 3 * S, ay + 4 * S), 3 * S, fill=ON_PRIMARY)
    d.polygon([(ax - 14 * S, ay - 6 * S), (ax + 14 * S, ay - 6 * S), (ax, ay + 12 * S)], fill=ON_PRIMARY)
    d.rounded_rectangle((ax - 16 * S, ay + 16 * S, ax + 16 * S, ay + 21 * S), 2 * S, fill=ON_PRIMARY)
    b2 = (360 * S, 616 * S, 360 * S + 270 * S, 616 * S + 72 * S)
    d.rounded_rectangle(b2, 36 * S, fill=SURFACE, outline=OUTLINE, width=2 * S)
    centred(d, b2, "Исходники", font("segoeuib.ttf", 32), PRIMARY)

    out = canvas.convert("RGB").resize((1280, 720), Image.LANCZOS)
    path = os.path.join(ROOT, "docs", "promo", "cover.png")
    out.save(path, optimize=True)
    print(path, os.path.getsize(path) // 1024, "KB")


main()
