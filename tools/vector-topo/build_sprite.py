"""Draws the vector topo map icons into a MapLibre sprite (1x and 2x).

Run: python3 tools/vector-topo/build_sprite.py   (needs Pillow)
Writes app/src/main/assets/sprites/topo{,@2x}.{png,json}. All icons are drawn here, so they are ours (no licence).
"""
import json
import os
from PIL import Image, ImageDraw

SS = 4  # supersampling for smooth edges

ORANGE = (224, 102, 27, 255)
GREEN = (61, 110, 46, 255)
BLUE = (58, 120, 176, 255)
BROWN = (107, 74, 43, 255)
WHITE = (255, 255, 255, 255)
SHIELD = (46, 120, 80, 255)


def badge(color, size=20):
    def draw(d, s):
        r = size * s
        d.ellipse([1 * s, 1 * s, r - 1 * s, r - 1 * s], fill=WHITE)
        d.ellipse([2.5 * s, 2.5 * s, r - 2.5 * s, r - 2.5 * s], fill=color)
    return draw


def fuel(d, s):
    badge(ORANGE, 24)(d, s)
    # Pump body, window, hose and nozzle.
    d.rounded_rectangle([7 * s, 6 * s, 14 * s, 18.5 * s], radius=1 * s, fill=WHITE)
    d.rectangle([8.5 * s, 7.5 * s, 12.5 * s, 10.5 * s], fill=ORANGE)
    d.line([14 * s, 9 * s, 16.5 * s, 11 * s, 16.5 * s, 16 * s, 17.5 * s, 16 * s, 17.5 * s, 8 * s],
           fill=WHITE, width=int(1.4 * s), joint="curve")


def camp(d, s):
    badge(GREEN)(d, s)
    d.polygon([(10 * s, 5.5 * s), (15.5 * s, 14.5 * s), (4.5 * s, 14.5 * s)], fill=WHITE)
    d.polygon([(10 * s, 10 * s), (12 * s, 14.5 * s), (8 * s, 14.5 * s)], fill=GREEN)


def hut(d, s):
    badge(GREEN)(d, s)
    d.polygon([(10 * s, 5 * s), (15.5 * s, 10 * s), (4.5 * s, 10 * s)], fill=WHITE)
    d.rectangle([6.5 * s, 10 * s, 13.5 * s, 15 * s], fill=WHITE)
    d.rectangle([9 * s, 11.5 * s, 11 * s, 15 * s], fill=GREEN)


def water(d, s):
    badge(BLUE)(d, s)
    d.polygon([(10 * s, 4.5 * s), (13.5 * s, 10.5 * s), (6.5 * s, 10.5 * s)], fill=WHITE)
    d.ellipse([6.5 * s, 8 * s, 13.5 * s, 15 * s], fill=WHITE)


def toilet(d, s):
    badge(BLUE)(d, s)
    d.ellipse([8.5 * s, 4.5 * s, 11.5 * s, 7.5 * s], fill=WHITE)
    d.polygon([(10 * s, 8 * s), (13.5 * s, 13 * s), (6.5 * s, 13 * s)], fill=WHITE)
    d.rectangle([8.5 * s, 13 * s, 11.5 * s, 15.5 * s], fill=WHITE)


def picnic(d, s):
    badge(GREEN)(d, s)
    d.rectangle([5 * s, 8 * s, 15 * s, 9.5 * s], fill=WHITE)
    d.line([7 * s, 9.5 * s, 5.5 * s, 15 * s], fill=WHITE, width=int(1.4 * s))
    d.line([13 * s, 9.5 * s, 14.5 * s, 15 * s], fill=WHITE, width=int(1.4 * s))
    d.rectangle([5 * s, 12 * s, 15 * s, 13 * s], fill=WHITE)


def viewpoint(d, s):
    badge(GREEN)(d, s)
    d.ellipse([5 * s, 7 * s, 15 * s, 13 * s], fill=WHITE)
    d.ellipse([8 * s, 8 * s, 12 * s, 12 * s], fill=GREEN)


def peak(d, s):
    d.polygon([(7 * s, 1.5 * s), (12.5 * s, 11 * s), (1.5 * s, 11 * s)], fill=WHITE)
    d.polygon([(7 * s, 3.5 * s), (10.8 * s, 10 * s), (3.2 * s, 10 * s)], fill=BROWN)


def dot(d, s):
    d.ellipse([1 * s, 1 * s, 9 * s, 9 * s], fill=WHITE)
    d.ellipse([2.5 * s, 2.5 * s, 7.5 * s, 7.5 * s], fill=GREEN)


def shield(d, s):
    d.rounded_rectangle([0.5 * s, 0.5 * s, 19.5 * s, 15.5 * s], radius=3 * s, fill=WHITE)
    d.rounded_rectangle([1.5 * s, 1.5 * s, 18.5 * s, 14.5 * s], radius=2.5 * s, fill=SHIELD)


ICONS = {
    "fuel": (fuel, 24, 24, None), "camp": (camp, 20, 20, None), "hut": (hut, 20, 20, None),
    "water": (water, 20, 20, None), "toilet": (toilet, 20, 20, None), "picnic": (picnic, 20, 20, None),
    "viewpoint": (viewpoint, 20, 20, None), "peak": (peak, 14, 12, None), "dot": (dot, 10, 10, None),
    # Stretches behind road numbers: content box inside the border.
    "shield": (shield, 20, 16, {"stretchX": [[4, 16]], "stretchY": [[4, 12]], "content": [3, 3, 17, 13]}),
}


def build(ratio, out):
    pad = 2
    width = sum(w for _, w, _, _ in ICONS.values()) * ratio + pad * ratio * len(ICONS)
    height = max(h for _, _, h, _ in ICONS.values()) * ratio
    sheet = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    index, x = {}, 0
    for name, (fn, w, h, extra) in ICONS.items():
        s = ratio * SS
        img = Image.new("RGBA", (w * s, h * s), (0, 0, 0, 0))
        fn(ImageDraw.Draw(img), s)
        img = img.resize((w * ratio, h * ratio), Image.LANCZOS)
        sheet.paste(img, (x, 0))
        entry = {"x": x, "y": 0, "width": w * ratio, "height": h * ratio, "pixelRatio": ratio}
        if extra:
            for k, v in extra.items():
                entry[k] = [[a * ratio for a in p] for p in v] if k.startswith("stretch") else [a * ratio for a in v]
        index[name] = entry
        x += (w + pad) * ratio
    suffix = "" if ratio == 1 else f"@{ratio}x"
    sheet.save(f"{out}/topo{suffix}.png", optimize=True)
    json.dump(index, open(f"{out}/topo{suffix}.json", "w"), indent=1)


here = os.path.dirname(os.path.abspath(__file__))
out = os.path.normpath(os.path.join(here, "..", "..", "app", "src", "main", "assets", "sprites"))
os.makedirs(out, exist_ok=True)
for r in (1, 2):
    build(r, out)
print("sprite ->", out)
