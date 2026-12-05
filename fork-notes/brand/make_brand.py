"""Draws Interval's launcher icons, TV banners and wordmarks into app/src/main/res.

The mark is two stage curtains parted at the hem: an interval is the break between acts.
Run from the repo root: python fork-notes/brand/make_brand.py [--preview out.png]
"""
import sys
from PIL import Image, ImageDraw, ImageFilter, ImageFont

RES = 'app/src/main/res'
FONT = f'{RES}/font/hanken_grotesk_variable.ttf'
INK = (20, 17, 16)  # warm near-black page
ACCENTS = {  # file suffix -> curtain colour
    '': (241, 233, 220), '_arctic_blue': (127, 182, 230), '_copper': (217, 138, 78),
    '_emerald': (79, 192, 141), '_graphite': (184, 188, 196), '_rose_gold': (231, 162, 160),
    '_gold': (232, 193, 90), '_jade': (93, 191, 169),
}


def bez(p0, p1, p2, p3, n=48):
    return [tuple((1 - t) ** 3 * a + 3 * (1 - t) ** 2 * t * b + 3 * (1 - t) * t ** 2 * c + t ** 3 * d
                  for a, b, c, d in zip(p0, p1, p2, p3)) for t in (i / n for i in range(n + 1))]


def _canvas(size):
    s = size * 4
    im = Image.new('RGBA', (s, s), (0, 0, 0, 0))
    return s, im, ImageDraw.Draw(im)


def mark_brackets(size, colour):
    """[ ]: how mathematics writes an interval, and the frame of a screen."""
    s, im, d = _canvas(size)
    c = colour + (255,)
    t = 0.085 * s                      # stroke
    top, bot = 0.24 * s, 0.76 * s      # 16:9-ish opening between the brackets
    for x0, sign in ((0.13 * s, 1), (0.87 * s, -1)):
        xs = sorted((x0, x0 + sign * t))
        d.rounded_rectangle((xs[0], top, xs[1], bot), radius=t * 0.3, fill=c)
        arm = sorted((x0, x0 + sign * 0.15 * s))
        d.rounded_rectangle((arm[0], top, arm[1], top + t), radius=t * 0.3, fill=c)
        d.rounded_rectangle((arm[0], bot - t, arm[1], bot), radius=t * 0.3, fill=c)
    return im.resize((size, size), Image.LANCZOS)


def mark_timeline(size, colour):
    """A playback bar with a break in it: watched, the interval, what is left."""
    s, im, d = _canvas(size)
    h = 0.13 * s
    y = (s - h) / 2
    d.rounded_rectangle((0.12 * s, y, 0.56 * s, y + h), radius=h / 2, fill=colour + (255,))
    d.rounded_rectangle((0.66 * s, y, 0.88 * s, y + h), radius=h / 2, fill=colour + (110,))
    return im.resize((size, size), Image.LANCZOS)


def mark_split_i(size, colour):
    """A capital I with a break across its stem."""
    s, im, d = _canvas(size)
    c = colour + (255,)
    cx, stem, bar, r = 0.5 * s, 0.19 * s, 0.11 * s, 0.03 * s
    top, bot, gap = 0.15 * s, 0.85 * s, 0.075 * s
    mid = 0.5 * s
    d.rounded_rectangle((cx - 0.23 * s, top, cx + 0.23 * s, top + bar), radius=r, fill=c)
    d.rounded_rectangle((cx - 0.23 * s, bot - bar, cx + 0.23 * s, bot), radius=r, fill=c)
    d.rounded_rectangle((cx - stem / 2, top, cx + stem / 2, mid - gap / 2), radius=r, fill=c)
    d.rounded_rectangle((cx - stem / 2, mid + gap / 2, cx + stem / 2, bot), radius=r, fill=c)
    return im.resize((size, size), Image.LANCZOS)


MARKS = {'brackets': mark_brackets, 'timeline': mark_timeline, 'split-i': mark_split_i}
mark = mark_timeline  # chosen 2026-12-06; see --options for the others


def font(px, weight='ExtraBold'):
    f = ImageFont.truetype(FONT, px)
    f.set_variation_by_name(weight)
    return f


def word(px, colour=(255, 255, 255)):
    f = font(px)
    l, t, r, b = f.getbbox('Interval')
    im = Image.new('RGBA', (r - l + 4, b - t + 4), (0, 0, 0, 0))
    ImageDraw.Draw(im).text((2 - l, 2 - t), 'Interval', font=f, fill=colour + (255,))
    return im


def lockup(h, colour):
    """Mark + wordmark side by side, `h` px tall, transparent."""
    mk = mark(int(h * 1.25), colour)
    wd = word(int(h * 0.78))
    gap = int(h * 0.08)
    im = Image.new('RGBA', (mk.width + gap + wd.width, mk.height), (0, 0, 0, 0))
    im.alpha_composite(mk, (0, 0))
    im.alpha_composite(wd, (mk.width + gap, (mk.height - wd.height) // 2 + int(h * 0.02)))
    return im


def stage(w, h, colour):
    """Dark ground with a low glow of the accent, like house lights coming up."""
    bg = Image.new('RGB', (w, h), INK)
    glow = Image.new('RGB', (w, h), INK)
    ImageDraw.Draw(glow).ellipse((w * 0.15, h * 0.55, w * 0.85, h * 1.45), fill=tuple(int(c * 0.28 + i * 0.72) for c, i in zip(colour, INK)))
    return Image.blend(bg, glow.filter(ImageFilter.GaussianBlur(min(w, h) * 0.22)), 1.0)


def fit_center(canvas, art, width_frac):
    scale = canvas.width * width_frac / art.width
    art = art.resize((int(art.width * scale), int(art.height * scale)), Image.LANCZOS)
    canvas = canvas.convert('RGBA')
    canvas.alpha_composite(art, ((canvas.width - art.width) // 2, (canvas.height - art.height) // 2))
    return canvas.convert('RGB')


def icon(px, colour):
    return fit_center(stage(px, px, colour), mark(px, colour), 0.92)


def banner(w, h, colour):
    return fit_center(stage(w, h, colour), lockup(400, colour), 0.62)


def build():
    dens = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}
    for suffix, colour in ACCENTS.items():
        if suffix not in ('_gold', '_jade'):  # launcher variants that exist in the manifest
            for dpi, px in dens.items():
                icon(px, colour).save(f'{RES}/mipmap-{dpi}/ic_launcher{suffix}.png')
            banner(320, 180, colour).save(f'{RES}/mipmap-xhdpi/banner{suffix}.png')
        if suffix not in ('_copper', '_emerald'):  # wordmark variants that exist
            wm = Image.new('RGBA', (1085, 344), (0, 0, 0, 0))
            lk = lockup(250, colour)
            wm.alpha_composite(lk, (0, (344 - lk.height) // 2))
            wm.save(f'{RES}/drawable-nodpi/app_logo_wordmark{suffix}.png')
    icon(1080, ACCENTS['']).save(f'{RES}/drawable/ic_launcher.png')
    icon(1080, ACCENTS['']).save(f'{RES}/drawable-nodpi/app_logo_mark.png')
    banner(1920, 1080, ACCENTS['']).save(f'{RES}/drawable-nodpi/tv_banner.png')
    banner(1280, 720, ACCENTS['']).save(f'{RES}/drawable/tv_banner.png')
    t = Image.new('RGBA', (1000, 230), (0, 0, 0, 0))
    wd = word(180)
    wd = wd.resize((min(wd.width, 1000), wd.height)) if wd.width > 1000 else wd
    t.alpha_composite(wd, ((1000 - wd.width) // 2, (230 - wd.height) // 2))
    t.save(f'{RES}/drawable/nuvio_text.png')


def preview(out):
    tiles = [banner(640, 360, c) for c in ACCENTS.values()] + [icon(360, ACCENTS['']), icon(360, ACCENTS['_copper'])]
    sheet = Image.new('RGB', (640 * 4 + 50, 360 * 3 + 40), (90, 90, 90))
    for i, t in enumerate(tiles):
        sheet.paste(t, ((i % 4) * 650, (i // 4) * 370))
    sheet.save(out)


def options(out):
    """One row per candidate mark: icon, then the banner, in the default and copper colours."""
    global mark
    rows = []
    for name, fn in MARKS.items():
        mark = fn
        row = Image.new('RGB', (360 + 10 + 640 + 10 + 640, 360), (90, 90, 90))
        row.paste(icon(360, ACCENTS['']), (0, 0))
        row.paste(banner(640, 360, ACCENTS['']), (370, 0))
        row.paste(banner(640, 360, ACCENTS['_copper']), (1020, 0))
        ImageDraw.Draw(row).text((12, 8), name, font=font(28, 'SemiBold'), fill=(170, 170, 170))
        rows.append(row)
    sheet = Image.new('RGB', (rows[0].width, len(rows) * 370 - 10), (90, 90, 90))
    for i, r in enumerate(rows):
        sheet.paste(r, (0, i * 370))
    sheet.save(out)


if __name__ == '__main__':
    if '--options' in sys.argv:
        options(sys.argv[sys.argv.index('--options') + 1])
    elif '--preview' in sys.argv:
        preview(sys.argv[sys.argv.index('--preview') + 1])
    else:
        build()
