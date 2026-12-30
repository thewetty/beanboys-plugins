"""Rupert the robot as a backpack. Units are player pixels around the wearer's neck (body x4..12 y-4..8 z6..10); +z is behind them."""
import random
from PIL import Image
PX = 128
COL = {"marble": (242, 239, 234), "gray": (122, 125, 130), "dgray": (78, 81, 88), "black": (18, 19, 24), "band": (255, 233, 168), "hole": (96, 96, 98), "tyre": (44, 45, 50), "strap": (62, 66, 78)}
NAMES = list(COL); FACE = (0, 64, 24, 16)
EYE, SHINE = (88, 200, 220), (240, 250, 255)
def texture():
    r = random.Random(7); im = Image.new('RGBA', (PX, PX))
    for i, n in enumerate(NAMES):
        for y in range(16):
            for x in range(16):
                k = r.choice((-3, 0, 0, 3))
                if n == "marble" and (x + 2 * y + (y // 5) * 3) % 17 == 0: k = -30
                if n in ("black", "band"): k = 0
                im.putpixel((i % 8 * 16 + x, i // 8 * 16 + y), tuple(max(0, min(255, c + k)) for c in COL[n]) + (255,))
    # His face as he draws it on his screen: tall cyan eyes, a shine up and to one side, a small smile.
    fx, fy, w, h = FACE
    for y in range(h):
        for x in range(w):
            c = (0, 0, 0)
            for ex in (7, 17):
                if ((x + .5 - ex) / 3.7) ** 2 + ((y + .5 - 6.5) / 4.6) ** 2 <= 1: c = EYE
                if ex + 0 <= x <= ex + 1 and 3 <= y <= 4: c = SHINE
            if (y == 13 and x in (10, 13)) or (y == 14 and x in (11, 12)): c = EYE
            im.putpixel((fx + x, fy + y), c + (255,))
    return im
def box(a, b, c, glow=0):
    i = NAMES.index(c); u, v = i % 8 * 2, i // 8 * 2; w, h, d = (min(b[k] - a[k], 16) / 8 for k in range(3))
    f = lambda p, q: {"uv": [round(t, 4) for t in (u, v, u + p, v + q)], "texture": "#0"}
    e = {"from": list(a), "to": list(b), "faces": {"north": f(w, h), "south": f(w, h), "east": f(d, h), "west": f(d, h), "up": f(w, d), "down": f(w, d)}}
    if glow: e["light_emission"] = glow
    return e
def both(a, b, c): return [box(a, b, c), box((16 - b[0], a[1], a[2]), (16 - a[0], b[1], b[2]), c)]
def model():
    e = both((3.2, -7.2, 11.6), (4.4, -4.4, 14.4), "tyre") + both((3, -6.4, 12.4), (3.2, -5.2, 13.6), "gray")       # wheels
    e += [box((4.4, -6.4, 10.6), (11.6, -4.2, 16), "gray"), box((4.7, -4.2, 10.8), (11.3, -3.4, 15.7), "black"),         # base, lidar slot
          box((4.4, -3.4, 10.6), (11.6, -.6, 16), "marble"), box((4.3, -.6, 10.5), (11.7, -.2, 16.1), "gray"),            # lower torso, ring
          box((4.5, -.2, 10.7), (11.5, .7, 15.9), "band", 15), box((4.3, .7, 10.5), (11.7, 1.1, 16.1), "gray"),           # glow band, ring
          box((4.4, 1.1, 10.6), (11.6, 4.2, 16), "marble")]                                                              # shoulders
    for x in range(5): e += [box((6.05 + x * .85, y, 16), (6.4 + x * .85, y + .35, 16.03), "hole") for y in (1.9, 2.7, 3.4)]   # speaker holes
    e += both((2.6, 2, 12.1), (4.4, 4, 14.5), "gray") + both((2.3, 2.4, 12.5), (2.6, 3.6, 14.1), "dgray")                  # shoulder pods
    e += both((2.5, -1.4, 12.5), (3.9, 2, 14.1), "marble") + both((2.4, -1.8, 12.4), (4, -1.4, 14.2), "gray")              # arms, wrists
    e += both((2.3, -3.8, 12.3), (4.1, -1.8, 14.3), "marble")                                                              # hands
    e += [box((6.8, 4.2, 12.8), (9.2, 5, 15.2), "dgray"),                                                                   # neck
          box((3.9, 4.8, 12.7), (12.1, 11.4, 16.95), "marble"), box((3.4, 5.3, 12.75), (12.6, 10.9, 17), "marble"),          # rounded head
          box((4.2, 5.3, 17), (11.8, 10.9, 17.3), "gray"), box((7.7, 10.45, 17.3), (8.3, 10.85, 17.5), "black")]            # bezel, camera
    e += both((4.7, 11.4, 14.5), (5.4, 13.4, 15.2), "gray") + both((4.55, 13.4, 14.35), (5.55, 14, 15.35), "dgray")             # antennas
    s = box((4.65, 5.75, 17.3), (11.35, 10.25, 17.4), "black", 12); fx, fy, w, h = FACE
    s["faces"]["south"]["uv"] = [fx / 8, fy / 8, (fx + w) / 8, (fy + h) / 8]; e.append(s)
    return e + both((4.6, 8, 5.2), (6, 8.5, 10.9), "strap") + both((4.6, 1.5, 5.2), (6, 8, 5.7), "strap")
