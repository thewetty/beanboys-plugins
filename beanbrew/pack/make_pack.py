#!/usr/bin/env python3
"""Draws the can and the juice box and zips the resource pack (Minecraft 26.3, format 97). Usage: make_pack.py <out.zip>"""
import hashlib, io, json, sys, zipfile
from PIL import Image, ImageDraw

files = {}
def put(path, data):
    files[path] = data if isinstance(data, bytes) else json.dumps(data, indent=1).encode()
def png(im):
    b = io.BytesIO(); im.save(b, "PNG"); return b.getvalue()

# ---- can: 64x64, wide side at 0,0 (32x48), narrow side at 32,0 (32x48), lid at 0,48, bottom at 16,48
SILVER = [(176,182,190),(205,210,216),(232,235,239),(247,248,250),(238,240,243),(214,218,224),(192,197,205),(168,174,183)]
BLUE = [(16,52,120),(24,70,150),(33,88,178),(48,108,200),(38,94,184),(27,74,156),(19,58,130),(14,46,108)]
def shade(ramp, x, w): return ramp[min(7, x * 8 // w)]
can = Image.new("RGBA", (64, 64)); px = can.load()
for ox in (0, 32):
    for x in range(32):
        for y in range(48):
            c = shade(SILVER, x, 32)
            if 17 <= y < 33: c = shade(BLUE, x, 32)
            if y in (15, 34): c = shade(BLUE, x, 32)            # thin lines round the band
            if y < 2 or y >= 46: c = tuple(v - 40 for v in c)  # rims
            px[ox + x, y] = c + (255,)
    d = ImageDraw.Draw(can)
    # a plain ice crystal on the band, our own drawing
    cx, cy = ox + 16, 25; W = (240, 246, 252, 255)
    d.line((cx, cy - 5, cx, cy + 5), W); d.line((cx - 4, cy - 3, cx + 4, cy + 3), W); d.line((cx - 4, cy + 3, cx + 4, cy - 3), W)
    for x, y in ((5, 6), (24, 9), (9, 39), (27, 42), (19, 5), (3, 43), (13, 36)): # cold drops
        px[ox + x, y] = (255, 255, 255, 255); px[ox + x, y + 1] = (150, 190, 225, 255)
d.rectangle((0, 48, 15, 63), (150, 156, 165)); d.rectangle((1, 49, 14, 62), (196, 201, 208)); d.rectangle((3, 51, 12, 60), (178, 184, 192))
d.rectangle((6, 52, 9, 55), (52, 56, 64)); d.rectangle((6, 56, 9, 59), (226, 229, 233)); px[7, 57] = px[8, 57] = (150, 156, 165, 255)
d.rectangle((16, 48, 31, 63), (150, 156, 165)); d.rectangle((18, 50, 29, 61), (120, 126, 136))
put("assets/beanbrew/textures/item/can.png", png(can))

# ---- juice: 64x64, front at 0,0 (24x36), side at 24,0 (16x36), top at 0,40 (24x16), straw at 48,0
juice = Image.new("RGBA", (64, 64)); d = ImageDraw.Draw(juice)
G1, G2, G3, CREAM = (92, 178, 74), (72, 150, 58), (56, 124, 46), (250, 240, 208)
for x0, w, c in ((0, 24, G1), (24, 16, G2)):
    d.rectangle((x0, 0, x0 + w - 1, 35), c); d.rectangle((x0, 7, x0 + w - 1, 28), CREAM); d.rectangle((x0, 33, x0 + w - 1, 35), G3)
    for x in range(x0, x0 + w, 4): d.rectangle((x, 7, x + 1, 7), c); d.rectangle((x, 28, x + 1, 28), c)
def apple(cx, cy):
    R, D, H = (214, 48, 44), (168, 30, 34), (255, 158, 142)
    d.ellipse((cx - 6, cy - 5, cx + 1, cy + 5), R); d.ellipse((cx - 1, cy - 5, cx + 6, cy + 5), R)
    d.line((cx - 4, cy + 5, cx + 4, cy + 5), D); d.line((cx + 6, cy - 1, cx + 6, cy + 2), D); d.line((cx - 4, cy - 3, cx - 4, cy - 1), H)
    d.line((cx, cy - 7, cx, cy - 4), (104, 66, 34)); d.line((cx + 1, cy - 7, cx + 3, cy - 8), G2)
apple(11, 19); apple(31, 19)
d.rectangle((0, 40, 23, 55), G1); d.rectangle((1, 41, 22, 54), G2); d.rectangle((15, 45, 19, 49), G3)
d.rectangle((24, 40, 47, 55), G3)
for y in range(0, 24): d.line((48, y, 55, y), (235, 70, 66) if y // 3 % 2 else (250, 250, 250))
put("assets/beanbrew/textures/item/juice.png", png(juice))

def uv(x, y, w, h): return [x / 4, y / 4, (x + w) / 4, (y + h) / 4]
def box(a, b, sides, top, bottom, rot=None):
    f = {k: {"uv": sides[k], "texture": "#0"} for k in sides}
    f["up"] = {"uv": top, "texture": "#0"}; f["down"] = {"uv": bottom, "texture": "#0"}
    e = {"from": a, "to": b, "faces": f}
    if rot: e["rotation"] = rot
    return e
def ring(r1, r2, y0, y1, ty, th, top=(0, 48), inset=0):
    """An eight-sided slice: two boxes crossed. ty/th: which rows of the side texture it shows."""
    s = {k: uv(4, ty, 24, th) for k in ("north", "south", "east", "west")}
    n = {k: uv(0, ty, 32, th) for k in ("north", "south", "east", "west")}
    t = uv(top[0], top[1], 16, 16); u = uv(16, 48, 16, 16)
    mid = 8
    return [box([mid - r2, y0, mid - r1], [mid + r2, y1, mid + r1], {**{k: s[k] for k in ("north", "south")}, **{k: uv(0, ty, 32, th) for k in ("east", "west")}}, t, u),
            box([mid - r1, y0, mid - r2], [mid + r1, y1, mid + r2], {**{k: s[k] for k in ("east", "west")}, **{k: n[k] for k in ("north", "south")}}, t, u)]
can_el = ring(3.0, 1.9, 1.0, 1.7, 44, 4) + ring(3.6, 2.3, 1.7, 12.6, 3, 41) + ring(3.0, 1.9, 12.6, 13.4, 0, 3)
can_el.append(box([7.3, 13.4, 7.2], [8.7, 13.65, 9.6], {k: uv(6, 56, 4, 1) for k in ("north", "south", "east", "west")}, uv(6, 52, 4, 8), uv(6, 56, 4, 1)))
sides = {"north": uv(0, 0, 24, 36), "south": uv(0, 0, 24, 36), "east": uv(24, 0, 16, 36), "west": uv(24, 0, 16, 36)}
straw = {k: uv(48, 0, 4, 20) for k in ("north", "south", "east", "west")}
juice_el = [box([4.4, 1, 5.6], [11.6, 11.8, 10.4], sides, uv(0, 40, 24, 16), uv(24, 40, 24, 16)),
            box([9.3, 11.8, 7.6], [10.1, 15.4, 8.4], straw, uv(48, 3, 4, 3), uv(48, 3, 4, 3)),
            box([6.9, 14.6, 7.6], [9.3, 15.4, 8.4], {k: uv(48, 0, 6, 3) for k in straw}, uv(48, 3, 4, 3), uv(48, 3, 4, 3))]
display = {
 "gui": {"rotation": [18, -28, 0], "translation": [0, 0.6, 0], "scale": [1.12, 1.12, 1.12]},
 "ground": {"translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5]},
 "fixed": {"rotation": [0, 180, 0], "scale": [1, 1, 1]},
 "head": {"translation": [0, 13, 0]},
 "thirdperson_righthand": {"translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
 "thirdperson_lefthand": {"translation": [0, 3, 1], "scale": [0.55, 0.55, 0.55]},
 "firstperson_righthand": {"rotation": [0, 35, 0], "translation": [0, 3.2, 0], "scale": [0.42, 0.42, 0.42]},
 "firstperson_lefthand": {"rotation": [0, 35, 0], "translation": [0, 3.2, 0], "scale": [0.42, 0.42, 0.42]}}
for name, el in (("can", can_el), ("juice", juice_el)):
    put(f"assets/beanbrew/models/item/{name}.json", {"textures": {"0": f"beanbrew:item/{name}", "particle": f"beanbrew:item/{name}"}, "elements": el, "gui_light": "front", "display": display})
# Every potion keeps its own look unless it says it is one of ours.
put("assets/minecraft/items/potion.json", {"model": {"type": "minecraft:select", "property": "minecraft:custom_model_data", "index": 0,
    "cases": [{"when": f"beanbrew_{n}", "model": {"type": "minecraft:model", "model": f"beanbrew:item/{n}"}} for n in ("can", "juice")],
    "fallback": {"type": "minecraft:model", "model": "minecraft:item/potion", "tints": [{"type": "minecraft:potion", "default": -13083194}]}}})
put("pack.mcmeta", {"pack": {"description": "Cans for the cooler", "min_format": [97, 0], "max_format": [97, 1]}})
with zipfile.ZipFile(sys.argv[1], "w", zipfile.ZIP_DEFLATED) as z:
    for path in sorted(files):
        z.writestr(zipfile.ZipInfo(path, (2026, 1, 1, 0, 0, 0)), files[path], zipfile.ZIP_DEFLATED)
print(hashlib.sha1(open(sys.argv[1], "rb").read()).hexdigest())
