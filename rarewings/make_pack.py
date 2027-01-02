"""Builds the RareWings resource pack: python3 make_pack.py <folder> <zip>. Needs Pillow.
Tier 1 names the game's own dragon texture, so no Mojang artwork is copied. The other tiers are drawn here."""
import hashlib, json, math, os, random, shutil, sys, zipfile
from PIL import Image
out, zip_path = sys.argv[1], sys.argv[2]
shutil.rmtree(out, ignore_errors=True)
NS = 'assets/rarewings'
def path(p):
    p = os.path.join(out, p); os.makedirs(os.path.dirname(p) or '.', exist_ok=True); return p
def put(p, data): json.dump(data, open(path(p), 'w'), indent=1)
put('pack.mcmeta', {"pack": {"description": "Wings you can earn", "min_format": [97, 0], "max_format": [97, 1]}})
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
import own_view                       # what the wearer is sent of their own wings
SCALE = {"dragon": .65, "amethyst": .67, "void": .71, "starfall": .75}        # as in Tier.java
def piece(name, side, model, own=False):
    if not own:
        tier, part = name.split('_')
        piece(name, side + '_own', own_view.own(model, own_view.wing_eyes(1 if side == "right" else -1, part == "tip", SCALE[tier], (.1, .36))), True)
    put(f'{NS}/models/item/{name}_{side}.json', model)
    put(f'{NS}/items/{name}_{side}.json', {"model": {"type": "minecraft:model", "model": f"rarewings:item/{name}_{side}"}})

# ---- tier 1: the Ender Dragon's own wings, the same as DragonWings draws them ----------------
DRAGON = "minecraft:entity/enderdragon/dragon"
put('assets/minecraft/atlases/items.json', {"sources": [{"type": "minecraft:single", "resource": DRAGON}]})
def uv256(*c): return [round(v / 16, 4) for v in c]
for name, (vtop, vbot, bu, bv, bh, t) in {"inner": (144, 88, 120, 96, 8, 3.4), "tip": (200, 144, 116, 140, 4, 1.8)}.items():
    for side in ("right", "left"):
        r = side == "right"; x0, x1 = (8, 32) if r else (-16, 8); h = t / 2
        a, b = uv256(0, vtop, 56, vbot), uv256(56, vtop, 0, vbot)
        bone = {"uv": uv256(bu, bv, bu + 56, bv + bh), "texture": "#0"}; cap = {"uv": uv256(bu, bv, bu + bh, bv + bh), "texture": "#0"}
        piece(f'dragon_{name}', side, {"textures": {"0": DRAGON, "particle": DRAGON}, "elements": [
            {"from": [x0, -16, 8], "to": [x1, 8, 8], "faces": {"north": {"uv": a if r else b, "texture": "#0"}, "south": {"uv": b if r else a, "texture": "#0"}}},
            {"from": [x0, 8 - h, 8 - h], "to": [x1, 8 + h, 8 + h], "faces": {"north": bone, "south": bone, "up": bone, "down": bone, "east": cap, "west": cap}}]})

# ---- the drawn tiers ----------------------------------------------------------------------
# One sheet of 96 x 64: inner skin, tip skin, then the two bones, then small swatches for claws and crystals.
W, H, N = 96, 64, 48
def mix(a, b, t): t = max(0, min(1, t)); return tuple(a[i] + (b[i] - a[i]) * t for i in range(3))
def smooth(seed, cell, period=None):
    """Soft noise in 0..1. With a period it repeats in x, so it can drift round for ever."""
    r = random.Random(seed); g = {}
    def at(i, j):
        if period: i %= period
        return g.setdefault((i, j), r.random())
    for i in range(80):          # fixed order, so the picture never depends on how it is read
        for j in range(80): at(i, j)
    def f(x, y):
        x /= cell; y /= cell; i, j = math.floor(x), math.floor(y); u, v = x - i, y - j
        u, v = u * u * (3 - 2 * u), v * v * (3 - 2 * v)
        return (at(i, j) * (1 - u) + at(i + 1, j) * u) * (1 - v) + (at(i, j + 1) * (1 - u) + at(i + 1, j + 1) * u) * v
    return f
def seg(px, py, a, b):
    dx, dy = b[0] - a[0], b[1] - a[1]; t = max(0, min(1, ((px - a[0]) * dx + (py - a[1]) * dy) / (dx * dx + dy * dy)))
    return math.hypot(px - a[0] - t * dx, py - a[1] - t * dy)
FAN = [(0, 47), (24, 46), (50, 45), (78, 44)]       # the tip's fingers: angle below the bone, length
def shape(tip, x, y, dip, tears):
    """(inside, distance to the nearest finger, distance to the trailing edge) for one pixel."""
    if tip:
        a, r = math.degrees(math.atan2(y, max(x, 0.01))), math.hypot(x, y)
        if a > FAN[-1][0]: return False, 9, 9
        k = next(i for i in range(3) if a <= FAN[i + 1][0]); (a0, l0), (a1, l1) = FAN[k], FAN[k + 1]
        t = (a - a0) / (a1 - a0); edge = (l0 + (l1 - l0) * t) * (1 - dip * math.sin(math.pi * t) ** 0.8)
        near = min(abs(math.radians(a - f)) * r for f, _ in FAN[1:])
        return r < edge - tears(a * .6, 3), near, edge - r
    t = x / 47; k = 0 if x < 24 else 1; s = (x - 24 * k) / 24
    edge = 25 + 21 * t ** 0.8 - dip * 26 * math.sin(math.pi * min(1, s)) ** 0.8
    near = min(seg(x, y, (48, 0), p) for p in ((47, 46), (24, 37), (0, 25)))
    return y < edge - tears(x, 1), near, edge - y

TIERS = {
    "amethyst": dict(seed=11, dip=.20, frames=8, time=3, skin=((30, 18, 46), (58, 34, 84)), bone=((52, 40, 66), (92, 76, 112)),
                     glow=((116, 42, 196), (214, 128, 255)), crystal=((122, 72, 190), (232, 190, 255))),
    "void": dict(seed=23, dip=.27, frames=12, time=2, skin=((5, 4, 10), (17, 11, 28)), bone=((14, 11, 20), (40, 30, 56)),
                 glow=((120, 0, 190), (255, 92, 246)), crystal=((70, 10, 120), (255, 120, 250))),
    "starfall": dict(seed=37, dip=.24, frames=16, time=2, skin=((40, 16, 96), (90, 40, 170)), bone=((196, 180, 236), (250, 244, 255)),
                     glow=((124, 70, 255), (190, 250, 255)), crystal=((58, 150, 255), (196, 250, 255))),
}
def draw(name, c):
    rnd = random.Random(c['seed']); grain = {(x, y): rnd.random() for y in range(H) for x in range(W)}
    cloud = smooth(c['seed'] + 1, 9); veil = smooth(c['seed'] + 2, 12, 8); veil2 = smooth(c['seed'] + 3, 6, 8)
    ragged = smooth(c['seed'] + 4, 3); tears = lambda a, s: 5 * max(0, ragged(a, s * 9) - .55) if name == "void" else 0
    base = Image.new('RGBA', (W, H)); frames = [Image.new('RGBA', (W, H)) for _ in range(c['frames'])]
    stars = {(x, y): rnd.random() for y in range(N) for x in range(W) if rnd.random() < (.035 if name == "void" else .03)}
    solid = lambda col, a=255: tuple(int(max(0, min(255, v))) for v in col) + (a,)
    for tip in (0, 1):
        for y in range(N):
            for x in range(N):
                X = x + N * tip; inside, near, edge = shape(tip, x + .5, y + .5, c['dip'], tears)
                if not inside: continue
                g = grain[X, y]; far = (x + N * tip) / 96           # 0 at the shoulder, 1 at the wing tip
                finger, rim = near < (1.1 if near < 9 else 0), edge < 1.3
                vein = abs(cloud(x * 1.3, y * 1.3 + 40 * tip) - .5) < .022 and near > 2
                lit = finger or rim or vein
                for f, im in enumerate(frames):
                    p = f / c['frames']; wave = .5 + .5 * math.sin(2 * math.pi * (p - far * 1.2))
                    if name == "amethyst" and lit:
                        s = (.55 if vein else .8) * (.55 + .45 * wave) + .15 * g
                        im.putpixel((X, y), solid(mix(c['glow'][0], c['glow'][1], s)))
                    elif name == "void":
                        if finger or rim:
                            s = max(0, wave) ** 3 * .9 + .12 * g
                            im.putpixel((X, y), solid(mix(c['glow'][0], c['glow'][1], s)))
                        elif (X, y) in stars:
                            tw = .5 + .5 * math.sin(2 * math.pi * (p + stars[X, y])); col = ((255, 255, 255), (222, 130, 255), (140, 160, 255))[int(stars[X, y] * 3)]
                            im.putpixel((X, y), solid(mix((60, 30, 90), col, tw)))
                    elif name == "starfall":
                        drift = p * 8                                 # one whole turn of the repeating noise
                        n = .65 * veil(X * .8 + drift * 12, y) + .35 * veil2(X * .9 + drift * 6, y + 20)
                        col = mix((44, 12, 120), (170, 50, 235), n * 1.7 - .2); col = mix(col, (70, 190, 255), (n - .58) * 4.5)
                        if (X, y) in stars: col = mix(col, (255, 255, 255), .5 + .5 * math.sin(2 * math.pi * (p + stars[X, y])))
                        if finger or rim: col = mix(mix(c['glow'][0], c['glow'][1], wave), (255, 255, 255), .25)
                        im.putpixel((X, y), solid(col, 255 if lit else 232))
                if name != "starfall" and frames[0].getpixel((X, y))[3] == 0:
                    col = mix(c['skin'][0], c['skin'][1], .75 * cloud(x, y + 60 * tip) + .25 * g)
                    if near < 2.4 or edge < 2.4: col = mix(col, c['glow'][0], .38)     # light falling on the skin
                    base.putpixel((X, y), solid(col))
    for x in range(W):                                               # bones
        for y in range(N, N + 8):
            t = 1 - abs((y - N) - 2.5) / 6; base.putpixel((x, y), solid(mix(c['bone'][0], c['bone'][1], t * .7 + .3 * grain[x, y])))
            if name != "amethyst" and abs(cloud(x * 1.6, y * 2.2) - .5) < .05:
                for f, im in enumerate(frames):
                    wave = .5 + .5 * math.sin(2 * math.pi * (f / c['frames'] - x / 96 * 1.2)); im.putpixel((x, y), solid(mix(c['glow'][0], c['glow'][1], wave)))
                base.putpixel((x, y), (0, 0, 0, 0))
    for x in range(W):                                               # claws (left half) and crystals (right half)
        for y in range(56, 64):
            k = (y - 56) / 7
            if x < 48: base.putpixel((x, y), solid(mix(c['bone'][1], c['bone'][0], k * .8 + .2 * grain[x, y])))
            else:
                for f, im in enumerate(frames):
                    wave = .5 + .5 * math.sin(2 * math.pi * (f / c['frames'] - k * .5))
                    im.putpixel((x, y), solid(mix(c['crystal'][1], c['crystal'][0], k * .75 + .25 * grain[x, y] - .25 * wave)))
    strip = Image.new('RGBA', (W, H * len(frames)))
    for i, im in enumerate(frames): strip.paste(im, (0, H * i))
    base.save(path(f'{NS}/textures/item/{name}.png')); strip.save(path(f'{NS}/textures/item/{name}_glow.png'))
    put(f'{NS}/textures/item/{name}_glow.png.mcmeta', {"animation": {"width": W, "height": H, "frametime": c['time'], "interpolate": True}})

def uv(x0, y0, x1, y1): return [round(x0 / W * 16, 4), round(y0 / H * 16, 4), round(x1 / W * 16, 4), round(y1 / H * 16, 4)]
def flat(uvs, tex): return {"uv": uvs, "texture": tex}
def model(name, tip, side):
    """The hinge is at 8, 8, 8. Everything is drawn for the right wing, then mirrored for the left."""
    r = side == "right"; el = []; sx = N * tip
    def add(a, b, faces, tex, rot=None, both=False):
        if not r: a, b = [16 - b[0], a[1], a[2]], [16 - a[0], b[1], b[2]]
        fs = {}
        for face, (u0, v0, u1, v1) in faces.items():
            # South reads outwards on the right wing, north the other way round.
            turned = (face == "north") == r
            if face in ("east", "west") and not r: face = "west" if face == "east" else "east"
            fs[face] = flat(uv(u1, v0, u0, v1) if turned else uv(u0, v0, u1, v1), tex)
        for t in (("#0", "#1") if both else (tex,)):
            e = {"from": a, "to": b, "faces": {k: {**v, "texture": t} for k, v in fs.items()}}
            if t == "#1": e["light_emission"] = 15; e["shade"] = False
            if rot:
                o, angle = rot; e["rotation"] = {"origin": o if r else [16 - o[0], o[1], o[2]], "axis": "z", "angle": angle if r else -angle}
            el.append(e)
    skin = (sx, 0, sx + N, N)
    add([8, -16, 8], [32, 8, 8], {"north": skin, "south": skin}, "", both=True)
    h = (1.5, .85)[tip]; b = (sx, N, sx + N, N + 8); cap = (sx, N, sx + 8, N + 8)
    add([8, 8 - h, 8 - h], [32, 8 + h, 8 + h], {"north": b, "south": b, "up": b, "down": b, "east": cap, "west": cap}, "#0", both=name != "amethyst")
    def spike(x, y, w, l, angle, tex, up=0):
        """A shard with its foot at x, y, pointing up and turned by the angle, or up along that line. Two boxes, the second thinner."""
        u = 0 if tex == "#0" else 48; o = [x, y, 8]; y += up
        for w2, y0, y1 in ((w, 0, l * .62), (w * .55, l * .62, l)):
            f = (u + 2, 56 + 8 * (1 - y1 / l), u + 8, 64 - 8 * y0 / l)
            add([x - w2 / 2, y + y0, 8 - w2 / 2], [x + w2 / 2, y + y1, 8 + w2 / 2], {k: f for k in ("north", "south", "east", "west")} | {"up": (u + 2, 56, u + 5, 58), "down": (u + 2, 61, u + 5, 64)}, tex, (o, angle))
    if name == "amethyst":
        if tip: spike(8.5, 8, 1.8, 6, 0, "#1"); spike(9.8, 8, 1.3, 4.2, -22.5, "#1"); spike(7.4, 8, 1.2, 3.6, 22.5, "#1"); spike(20, 8, 1.1, 2.6, -22.5, "#1")
        else: spike(15, 9, 1.4, 2.6, 0, "#1"); spike(23, 9, 1.6, 3.4, -22.5, "#1"); spike(24.4, 9, 1.1, 2.2, 22.5, "#1")
    elif name == "void":
        if tip: spike(8.6, 8, 2.2, 8, -22.5, "#0"); spike(8.6, 8, 1.1, 4.4, -22.5, "#1", 7.4); spike(17, 8, 1.2, 4, -45, "#0"); spike(25, 8, 1, 3.4, -45, "#0")
        else: spike(14, 9, 1.4, 3.2, -22.5, "#0"); spike(20, 9, 1.6, 4, -22.5, "#0"); spike(26, 9, 1.8, 5, -22.5, "#0")
    else:
        if tip: spike(8.5, 8, 2, 9.5, 0, "#1"); spike(10.4, 8, 1.6, 7, -22.5, "#1"); spike(6.6, 8, 1.6, 7, 22.5, "#1"); spike(16, 8.6, 1.1, 5, -22.5, "#1"); spike(22, 8.6, 1, 4, -22.5, "#1"); spike(28, 8.6, .9, 3, -22.5, "#1")
        else: spike(13, 9.2, 1.2, 3, 0, "#1"); spike(18, 9.2, 1.4, 4, 0, "#1"); spike(23, 9.2, 1.6, 5.4, 0, "#1")
    t = f"rarewings:item/{name}"
    piece(f'{name}_{"tip" if tip else "inner"}', side, {"textures": {"0": t, "1": t + "_glow", "particle": t}, "elements": el})
for name, c in TIERS.items():
    draw(name, c)
    for tip in (0, 1):
        for side in ("right", "left"): model(name, tip, side)

# ---- an elytra worn by somebody with wings: the same colours on the game's 64 x 32 elytra shape, at 4x ------------
S = 4
def curve(a, c, b, n=16): return [((1-t)**2*a[0]+2*t*(1-t)*c[0]+t*t*b[0], (1-t)**2*a[1]+2*t*(1-t)*c[1]+t*t*b[1]) for t in (i/n for i in range(n+1))]
def elytra(name, skin, bone, glow, stars=0, nebula=False):
    from PIL import ImageDraw
    rnd = random.Random(name); root, p1, p2, tip, joint = (7.5, 0), (9.9, 8.2), (8.6, 15.8), (1.6, 19.9), (0.6, 7.2)
    img = Image.new('RGBA', (64 * S, 32 * S)); face = Image.new('RGBA', (10 * S, 20 * S)); d = ImageDraw.Draw(face); px = lambda pts: [(x * S, y * S) for x, y in pts]
    trail = curve(root, (7.4, 4.6), p1) + curve(p1, (6.6, 11.4), p2) + curve(p2, (4.4, 15.6), tip)
    d.polygon(px([(0, 0), root] + trail + [(0, 15), (0, 0)]), fill=(255, 255, 255, 255)); mask = face.getchannel('A').copy().load(); p = face.load(); cloud = smooth(len(name), 8)
    for y in range(80):
        for x in range(40):
            if not mask[x, y]: continue
            n = cloud(x, y); col = mix(skin[0], skin[1], .7 * n + .3 * rnd.random())
            if nebula: col = mix(mix((44, 12, 120), (170, 50, 235), n * 1.7 - .2), (70, 190, 255), (n - .62) * 4)
            if rnd.random() < stars: col = mix(col, (255, 240, 255), .9)
            p[x, y] = tuple(int(v) for v in col) + (255,)
    hot, warm = (tuple(glow[i]) + (255,) for i in (1, 0))
    for a, c, b in ((joint, (5, 5.6), p1), (joint, (5.6, 9.5), p2)):
        d.line(px(curve(a, c, b)), fill=warm, width=4); d.line(px(curve(a, c, b)), fill=hot, width=2)
    d.line(px(trail), fill=warm, width=3); d.line(px(curve(joint, (0.6, 14), tip)), fill=tuple(bone[1]) + (255,), width=5)
    d.rectangle((0, 0, 6, int(7.6 * S)), fill=tuple(bone[1]) + (255,)); d.ellipse((0, int(6.2 * S), 9, int(8.6 * S)), fill=hot)
    for y in range(80):
        for x in range(40):
            if not mask[x, y]: p[x, y] = (0, 0, 0, 0)
    img.paste(face, (36 * S, 2 * S))
    for y in range(2 * S, 17 * S):
        for x in range((34 if y < 10 * S else 35) * S, 36 * S): img.putpixel((x, y), tuple(bone[1 if (x + y) % 3 else 0]) + (255,))
    img.save(path(f'{NS}/textures/entity/equipment/wings/{name}.png'))
    put(f'{NS}/equipment/{name}.json', {"layers": {"wings": [{"texture": f"rarewings:{name}"}]}})
elytra('dragon', ((17, 16, 20), (27, 26, 31)), ((100, 100, 100), (126, 126, 126)), ((104, 104, 104), (134, 134, 134)))
for name, c in TIERS.items():
    elytra(name, c['skin'], c['bone'], c['glow'], {"void": .03, "starfall": .03}.get(name, 0), name == "starfall")

with zipfile.ZipFile(zip_path, 'w', zipfile.ZIP_DEFLATED) as z:
    for d, _, fs in sorted(os.walk(out)):
        for f in sorted(fs):
            p = os.path.join(d, f); i = zipfile.ZipInfo(os.path.relpath(p, out), (2026, 1, 1, 0, 0, 0)); i.compress_type = 8
            z.writestr(i, open(p, 'rb').read())
print(hashlib.sha1(open(zip_path, 'rb').read()).hexdigest(), os.path.getsize(zip_path))
