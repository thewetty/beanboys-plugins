"""A beer cooler backpack: far too many cans. The can design is our own. Same units as rupert.py; +z is behind the wearer."""
import random
from PIL import Image
PX = 128
COL = {"silver": (200, 205, 212), "dsilver": (150, 156, 166), "blue": (38, 84, 160), "cooler": (196, 48, 48), "white": (240, 240, 236), "ice": (190, 226, 244), "strap": (52, 52, 60), "straw": (240, 208, 80), "foam": (255, 250, 232), "dark": (70, 74, 84), "gold": (232, 176, 52)}
NAMES = list(COL)
def texture():
    r = random.Random(11); im = Image.new('RGBA', (PX, PX))
    for i, n in enumerate(NAMES):
        for y in range(16):
            for x in range(16):
                k = r.choice((-6, 0, 0, 6)) if n not in ("silver", "foam") else (12 if x % 5 == 1 else r.choice((-4, 0)))
                im.putpixel((i % 8 * 16 + x, i // 8 * 16 + y), tuple(max(0, min(255, c + k)) for c in COL[n]) + (255,))
    # Front of the cooler: a big foaming mug.
    art = ["................", "....FFFFFF......", "...FFFFFFFF.....", "...FFFFFFFFWW...", "...GFGGFGGGW.W..", "...GGGGFGGGW.W..", "...GLGGGGGGW.W..", "...GLGGGGGGW.W..", "...GLGGGGGGWW...", "...GGGGGGGG.....", "...WWWWWWWW.....", "................"]
    k = {"F": COL["foam"], "G": COL["gold"], "W": COL["white"], "L": (252, 214, 110), ".": COL["cooler"]}
    for y, row in enumerate(art):
        for x, c in enumerate(row): im.putpixel((x, 64 + y), k[c] + (255,))
    return im
def box(a, b, c, rot=None):
    i = NAMES.index(c); u, v = i % 8 * 2, i // 8 * 2; w, h, d = (min(b[k] - a[k], 16) / 8 for k in range(3))
    f = lambda p, q: {"uv": [round(t, 4) for t in (u, v, u + p, v + q)], "texture": "#0"}
    e = {"from": [round(t, 3) for t in a], "to": [round(t, 3) for t in b], "faces": {"north": f(w, h), "south": f(w, h), "east": f(d, h), "west": f(d, h), "up": f(w, d), "down": f(w, d)}}
    if rot: e["rotation"] = {"origin": [round(t, 3) for t in rot[0]], "axis": rot[1], "angle": rot[2]}
    return e
def both(a, b, c): return [box(a, b, c), box((16 - b[0], a[1], a[2]), (16 - a[0], b[1], b[2]), c)]
def can(x, y, z, axis=None, angle=0):
    """One can, standing on (x, y, z), leaning about its foot."""
    r = ((x, y, z), axis, angle) if axis else None
    return [box((x - .95, y + .2, z - .95), (x + .95, y + 3.1, z + .95), "silver", r), box((x - 1, y + 1, z - 1), (x + 1, y + 2.1, z + 1), "blue", r),
            box((x - .75, y, z - .75), (x + .75, y + 3.35, z + .75), "dsilver", r), box((x - .25, y + 3.35, z - .45), (x + .25, y + 3.45, z + .3), "dark", r)]
def model():
    e = [box((3.4, -5.4, 10.6), (12.6, 2.2, 16.4), "cooler"), box((3.1, 2.2, 10.4), (12.9, 3.2, 16.7), "white"), box((3.1, -5.9, 10.4), (12.9, -5.3, 16.7), "white"),
         box((3.7, 3.2, 10.9), (12.3, 3.7, 16.2), "ice")]
    for x, y, z in ((4.4, 3.5, 15), (6.7, 3.6, 12), (9.2, 3.5, 15.2), (11.2, 3.6, 13.3), (7.4, 3.5, 14.9), (4.6, 3.6, 12.2)): e.append(box((x - .5, y, z - .5), (x + .5, y + .8, z + .5), "ice"))
    for c in ((5, 2.9, 14.9, "z", 14), (8, 3.3, 15.1), (11, 2.9, 14.9, "z", -14), (6.5, 4, 13.2, "z", 8), (9.6, 4, 13.2, "x", 9), (8.1, 6.6, 14.3, "z", 20)): e += can(*c)
    face = box((4.6, -4.9, 16.4), (11.4, 1.7, 16.5), "cooler"); face["faces"]["south"]["uv"] = [0, 8, 2, 9.5]; e.append(face)
    for y in (-4.9, -1.4): e += can(2.2, y, 12.4) + can(13.8, y, 12.4) + can(2.2, y, 14.6) + can(13.8, y, 14.6)                    # side holsters
    e += both((1, -3.4, 11.2), (3.4, -2.9, 15.8), "strap") + both((1, .1, 11.2), (3.4, .6, 15.8), "strap")
    for x, y in ((5.2, -10.4), (8, -11.8), (10.9, -10.8)): e += [box((x - .1, y + 3.2, 14), (x + .1, -5.8, 14.2), "strap")] + can(x, y, 14.1, "z", 12 if x < 8 else -10)     # empties on strings
    # A drinking straw over the right shoulder.
    e += [box((12.6, 3, 11.6), (13.1, 9.6, 12.1), "straw"), box((12.6, 9.1, 3.2), (13.1, 9.6, 12.1), "straw"), box((9.4, 9.1, 2.8), (13.1, 9.6, 3.3), "straw")]
    return e + both((4.6, 8, 5.2), (6, 8.5, 10.9), "strap") + both((4.6, 1.5, 5.2), (6, 8, 5.7), "strap")
