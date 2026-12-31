"""Builds the Bedrock resource pack. Usage: build_pack.py <DragonWings java pack folder> <out folder> <out zip> <RareWings java pack folder>

No Mojang artwork is copied: the wings and the item pictures name the game's own textures, and the block
textures are drawn here."""
import copy, hashlib, json, math, os, random, shutil, sys, zipfile
from PIL import Image
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from bedrock import *
import numpy as np
java, out, zip_path, rare = sys.argv[1:5]
shutil.rmtree(out, ignore_errors=True)
VERSION = [1, 0, 0]
def put(path, data):
    p = os.path.join(out, path); os.makedirs(os.path.dirname(p), exist_ok=True)
    json.dump(data, open(p, 'w', encoding='utf-8'), indent=1, ensure_ascii=False)
def image(path, im):
    p = os.path.join(out, path); os.makedirs(os.path.dirname(p), exist_ok=True); im.save(p)

# ---- block look-alikes, one 16 pixel square each -------------------------
BLOCKS = {  # base colour, speckle strength, pattern
    "black_wool": ((24, 25, 30), 5, "wool"), "white_wool": ((234, 236, 236), 7, "wool"), "light_gray_wool": ((142, 142, 134), 7, "wool"),
    "gray_wool": ((63, 68, 71), 6, "wool"), "brown_wool": ((114, 71, 40), 6, "wool"), "lime_wool": ((112, 185, 25), 7, "wool"),
    "black_concrete": ((10, 11, 16), 1, None), "gray_concrete": ((55, 58, 62), 1, None), "light_gray_concrete": ((126, 126, 116), 1, None),
    "black_terracotta": ((37, 23, 16), 2, None), "gold_block": ((248, 208, 62), 8, "metal"), "amethyst_block": ((134, 98, 191), 14, None),
    "crying_obsidian": ((32, 10, 60), 10, "tears"), "redstone_block": ((176, 25, 5), 12, None), "shroomlight": ((241, 147, 70), 14, None),
    "smooth_quartz": ((236, 230, 223), 2, None), "polished_blackstone": ((53, 49, 57), 4, None),
    "smooth_sandstone": ((223, 214, 170), 3, None), "birch_planks": ((193, 176, 121), 5, "planks"), "oak_planks": ((162, 130, 78), 6, "planks"), "terracotta": ((152, 94, 68), 2, None),
    "brown_terracotta": ((77, 51, 36), 2, None), "red_terracotta": ((143, 61, 47), 2, None), "white_terracotta": ((210, 178, 161), 2, None), "pink_terracotta": ((162, 78, 79), 2, None),
    "purple_concrete": ((100, 32, 156), 1, None), "pink_concrete": ((214, 101, 143), 1, None), "magenta_concrete": ((169, 48, 159), 1, None), "lime_concrete": ((94, 169, 24), 1, None),
    "yellow_concrete": ((241, 175, 21), 1, None), "light_blue_concrete": ((36, 137, 199), 1, None), "blue_concrete": ((45, 47, 143), 1, None), "brown_concrete": ((96, 60, 32), 1, None),
    "red_concrete": ((142, 33, 33), 1, None), "white_concrete": ((207, 213, 214), 1, None), "cyan_concrete": ((21, 119, 136), 1, None), "red_wool": ((161, 39, 35), 6, "wool"), "light_blue_wool": ((58, 175, 217), 7, "wool"),
    "lapis_block": ((31, 67, 140), 9, None), "sea_lantern": ((172, 200, 190), 16, None), "diamond_block": ((98, 237, 228), 8, "metal"), "iron_block": ((220, 220, 220), 4, "metal"),
    "sculk": ((13, 30, 36), 7, None), "warped_wart_block": ((23, 119, 121), 12, None)}
NAMES = list(BLOCKS)
ATLAS = (256, 192)
SHADES = (1, .8, .6, .5)   # how the game shades a block's top, front and back, sides, and bottom
def blocks_texture():
    r = random.Random(5); im = Image.new('RGBA', ATLAS)
    for i, name in enumerate(NAMES):
        base, amount, pattern = BLOCKS[name]
        for y in range(16):
            for x in range(16):
                k = r.randint(-amount, amount)
                if pattern == "wool" and (x + y * 3) % 5 == 0: k -= amount
                if pattern == "metal": k += 14 if x in (0,) or y == 0 else -34 if x == 15 or y == 15 else 0
                if pattern == "planks" and (y % 4 == 3 or x == (3 if y // 4 % 2 else 11)): k -= 28
                c = tuple(max(0, min(255, v + k)) for v in base)
                if pattern == "tears" and r.random() < 0.09: c = (150, 40, 235)
                for j, shade in enumerate(SHADES):
                    im.putpixel(((i % 4 * 4 + j) * 16 + x, i // 4 * 16 + y), tuple(round(v * shade) for v in c) + (255,))
    return im
def uv(block, shade=0):
    i = NAMES.index(block); u, v = (i % 4 * 4 + shade) * 16, i // 4 * 16
    return (u, v, u + 16, v + 16)
def shaded(block, m):
    """The box after matrix m, with the game's block shading drawn on, for models that ignore the light around them."""
    r = m[:3, :3] / np.linalg.norm(m[:3, :3], axis=0); straight = np.allclose(np.abs(r).max(axis=0), 1, atol=1e-6); c = matrix_cube(m, uv(block))
    for face, (axis, sign) in {"north": (2, -1), "south": (2, 1), "east": (0, 1), "west": (0, -1), "up": (1, 1), "down": (1, -1)}.items():
        w = (np.eye(3) if straight else r)[:, axis] * sign
        k = (0 if w[1] > 0 else 3) if abs(w[1]) > .7 else 1 if abs(w[2]) >= abs(w[0]) else 2
        c["uv"][face]["uv"][0] += k * 16
    return c
image('textures/beanboys/blocks.png', blocks_texture())
glass = Image.new('RGBA', (16, 16), (127, 63, 178, 95))
for i in range(16):
    for p in ((i, 0), (i, 15), (0, i), (15, i)): glass.putpixel(p, (150, 82, 205, 190))
image('textures/beanboys/shield.png', glass)

# ---- writing one entity ---------------------------------------------------
ENTITIES = []
DATA = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'data')
def controller(name, glow=False, geometry="default", texture="default"):
    c = {"geometry": f"Geometry.{geometry}", "materials": [{"*": "Material.default"}], "textures": [f"Texture.{texture}"]}
    if glow: c["ignore_lighting"] = True
    return {f"controller.render.beanboys.{name}": c}
CONTROLLERS = {**controller("lit"), **controller("glow", True, "glow"), **controller("bright", True)}
def entity(name, bones, texture, size, bounds, glow=None, animation=None, init=None, pre=None, material="entity_alphatest", render=None, glow_texture=None, glow_render="glow"):
    """glow: the same bones holding only the parts that shine in the dark."""
    ENTITIES.append(name)
    geo = {"default": f"geometry.beanboys.{name}"}
    put(f'models/entity/beanboys/{name}.geo.json', geometry(name, bones, size, bounds))
    controllers = [f"controller.render.beanboys.{render or 'lit'}"]
    if glow:
        put(f'models/entity/beanboys/{name}_glow.geo.json', geometry(name + "_glow", glow, size, bounds))
        geo["glow"] = f"geometry.beanboys.{name}_glow"; controllers.append(f"controller.render.beanboys.{glow_render}")
    d = {"identifier": f"beanboys:{name}", "materials": {"default": material}, "textures": {"default": texture, **({"glow": glow_texture} if glow_texture else {})}, "geometry": geo, "render_controllers": controllers}
    scripts = {}
    if init: scripts["initialize"] = init
    if pre: scripts["pre_animation"] = pre
    if animation:
        put(f'animations/beanboys/{name}.animation.json', {"format_version": "1.8.0", "animations": {f"animation.beanboys.{name}": {"loop": True, "bones": animation}}})
        d["animations"] = {"move": f"animation.beanboys.{name}"}; scripts["animate"] = ["move"]
    if scripts: d["scripts"] = scripts
    put(f'entity/beanboys/{name}.entity.json', {"format_version": "1.10.0", "minecraft:client_entity": {"description": d}})
def split(bones_with_glow):
    """[(bone kwargs, [(cube, glows)])] -> bones for the normal and the glowing half."""
    lit, glow, any_glow = [], [], False
    for args, cubes in bones_with_glow:
        lit.append(bone(cubes=[c for c, g in cubes if not g], **args)); glow.append(bone(cubes=[c for c, g in cubes if g], **args))
        any_glow |= any(g for _, g in cubes)
    return lit, glow if any_glow else None

# ---- worn on a player's back ----------------------------------------------
# Same numbers as WingPose.java. "lie" is how far the body is tipped over for swimming, in degrees.
def q(name): return f"q.property('beanboys:{name}')"
def worn(down, back, bend):
    return {"tip": {"rotation": [f"-{q('lie')}", 0, 0]},
            "swim": {"position": [0, f"{q('swim')} ? -16 : 0", f"{q('swim')} ? 4.8 : 0"]},
            "torso": {"position": [0, f"{q('sneak')} ? {-down} : 0", f"{q('sneak')} ? {back} : 0"], "rotation": [f"{q('sneak')} ? {-bend} : 0", 0, 0]}}
def carried():
    """A backpack: like worn(), and with an elytra on it rests on the outside of the folded wings. In flight they open
    sideways ("spread"), so it goes back against the wearer's back, and lower ("flight"), clear of the head.
    Bedrock's own sneaking pose is a little different from Java's, so the numbers for sneaking are too."""
    m = worn(3.296, 0, -28.6); px = 0.9375
    m["torso"]["position"][2] = f"{q('elytra')} ? {2 * px} : 0"
    m["torso"]["rotation"][0] = f"{q('elytra')} ? ({q('sneak')} ? 48 : 15 * (1 - {q('spread')})) : ({q('sneak')} ? 28.6 : 0)"
    m["pack"] = {"position": [0, f"{q('flight')} * {n(-4.2 * px)}", f"{q('elytra')} ? ({px} * (1 - 1.8 * {q('spread')})) : 0"]}
    return m
def frame(pivot): return [(dict(name="tip"), []), (dict(name="swim", parent="tip"), []), (dict(name="torso", parent="swim", pivot=pivot), [])]
def load(name): return json.load(open(os.path.join(java, f'assets/dragonwings/models/item/{name}.json')))
NECK = 1.406 * 16
BACKPACKS = sorted(f[:-5] for f in os.listdir(os.path.join(java, 'assets/dragonwings/models/item')) if not f.startswith('wing_'))
for name in BACKPACKS:
    im = Image.open(os.path.join(java, f'assets/dragonwings/textures/item/{name}.png')).convert('RGBA')
    image(f'textures/beanboys/{name}.png', im)
    cubes = java_elements(load(name)["elements"], im.width, 0.9375, NECK)
    lit, glow = split(frame((0, NECK, 0)) + [(dict(name="pack", parent="torso", pivot=(0, NECK, 0)), cubes)])
    entity(name, lit, f"textures/beanboys/{name}", im.size, (4, 4), glow, carried())

HINGE = (1.25 * 16, 0.17 * 16)
def wings(name, folder, model, scale, texture, size, apart=1.6, down=4, back=2.4, bend=25, **more):
    """A pair that flaps by itself, from the four Java pieces. apart: from the spine to each hinge, in pixels."""
    pivot = (0, *HINGE) if bend > 0 else (0, NECK, 0)
    bones = frame(pivot); flap = worn(down, back, bend)
    for side, word in ((1, "right"), (-1, "left")):
        at = (side * apart, *HINGE); end = (at[0] + side * 24 * scale, *HINGE)
        def piece(kind, pivot):
            cs = java_elements(json.load(open(os.path.join(folder, f'{model.format(kind=kind, side=word)}.json')))["elements"], size, scale)
            for c, _ in cs:
                for k in ("origin", "pivot"):
                    if k in c: c[k] = [n(c[k][0] - pivot[0]), n(c[k][1] + pivot[1]), n(c[k][2] + pivot[2])]
            return cs
        bones += [(dict(name=f"sweep_{word}", parent="torso", pivot=at), []), (dict(name=f"lift_{word}", parent=f"sweep_{word}", pivot=at), piece("inner", at)),
                  (dict(name=f"tip_sweep_{word}", parent=f"lift_{word}", pivot=end), []), (dict(name=f"tip_lift_{word}", parent=f"tip_sweep_{word}", pivot=end), piece("tip", end))]
        # Turns about y are written with the opposite sign.
        flap[f"sweep_{word}"] = {"rotation": [0, f"{side} * (28 + 22 * v.flap)", 0]}
        flap[f"lift_{word}"] = {"rotation": [0, 0, f"{side} * (32 + 6 * v.flap)"]}
        flap[f"tip_sweep_{word}"] = {"rotation": [0, f"{side} * (10 + 18 * v.tip_flap)", 0]}
        flap[f"tip_lift_{word}"] = {"rotation": [0, 0, f"{-side} * (48 - 6 * v.tip_flap)"]}
    lit, glow = split(bones)
    entity(name, lit, texture, size, (7, 6), glow, animation=flap, init=["v.beat = 0;", "v.flap = 0;", "v.tip_flap = 0;"],
           pre=[f"v.beat = math.mod(v.beat + q.delta_time * ({q('moving')} ? 300 : 120), 360);", f"v.strength = {q('moving')} ? 1 : 0.45;",
                "v.flap = math.sin(v.beat) * v.strength;", "v.tip_flap = math.sin(v.beat - 51.6) * v.strength;"], **more)
DRAGON = "textures/entity/dragon/dragon"
wings("wings", os.path.join(java, 'assets/dragonwings/models/item'), 'wing_{kind}_{side}', 0.65, DRAGON, (256, 256))
# The pairs from RareWings, once at the spine and once further apart ("_wide") for somebody with a backpack.
RARE = []; RARE_SNEAK = (3.296, 0, -28.6)          # they lean with the back, like a backpack
for tier, scale in (("dragon", .65), ("amethyst", .67), ("void", .71), ("starfall", .75)):
    size, texture, more = (256, 256), DRAGON, {}
    if tier != "dragon":
        art = os.path.join(rare, f'assets/rarewings/textures/item/{tier}'); base, shine = (Image.open(art + e).convert('RGBA') for e in (".png", "_glow.png"))
        size = base.size; frames = shine.height // base.height; seconds = json.load(open(art + "_glow.png.mcmeta"))["animation"]["frametime"] / 20
        texture = f"textures/beanboys/{tier}_wings"; image(texture + ".png", base); image(texture + "_glow.png", shine)
        CONTROLLERS.update({f"controller.render.beanboys.{tier}_glow": {"geometry": "Geometry.glow", "materials": [{"*": "Material.default"}], "textures": ["Texture.glow"], "ignore_lighting": True,
            "uv_anim": {"offset": [0.0, f"math.mod(math.floor(q.life_time / {n(seconds)}), {frames}) / {frames}"], "scale": [1.0, f"1 / {frames}"]}}})
        more = dict(glow_texture=texture + "_glow", glow_render=f"{tier}_glow")
    for wide in ("", "_wide"):
        RARE.append(f"rare_{tier}{wide}")
        wings(RARE[-1], os.path.join(rare, 'assets/rarewings/models/item'), tier + '_{kind}_{side}', scale, texture, size, 5.76 if wide else 1.6, *RARE_SNEAK, **more)

# ---- the bosses' block displays, as in BossLook.java ------------------------
def shape(block, m, glow=False): return (matrix_cube(FLIP @ m, uv(block)), glow)
def lamp(block, m): return shaded(block, FLIP @ m)   # as bright at night as by day
def boxed(x, y, z, w, h, d): return chain(T(x, y, z), S(w, h, d))
def deg(rad): return math.degrees(rad)
LIFE = "q.life_time"

r = 2.4; strip = r * 0.828; body = []
for i in range(4):
    a = R('y', i * 45)
    body += [lamp("black_concrete", a @ boxed(-strip / 2, .15, -r, strip, 1.9 + i * .004, 2 * r)),
             lamp("light_gray_concrete", a @ boxed(-strip * .42, 2.05, -r * .84, strip * .84, .2 + i * .004, 1.68 * r))]
body += [lamp("gray_concrete", boxed(-.6, 2.25, -.9, 1.2, .4, 1.2)), lamp("redstone_block", boxed(-.25, 2.25, .9, .5, .12, .5)),
         lamp("gray_concrete", boxed(-1.05, .1, r - .1, 2.1, .5, .25))]
for s in (-1, 1):
    body += [lamp("redstone_block", chain(T(s * .55, 1.3, r + .02), R('z', deg(s * .42)), boxed(-.36, -.14, 0, .72, .28, .08))),
             lamp("shroomlight", chain(T(s * .5, 1.27, r + .05), boxed(-.09, -.09, 0, .18, .18, .08)))]
bones = [(dict(name="body"), body)]; moves = {}
for i, x in enumerate((1.7, -1.7)):
    pivot = (-x * 16, .05 * 16, -1.7 * 16)
    bones.append((dict(name=f"brush_{i}", parent="body", pivot=pivot), [lamp("white_wool", chain(T(x, .05, 1.7), boxed(-.9, 0, -.06, 1.8, .08, .12)))]))
    moves[f"brush_{i}"] = {"rotation": [0, f"{LIFE} * {-286 if i == 0 else 286}", 0]}
entity("suckalot", [bone(cubes=c, **a) for a, c in bones], "textures/beanboys/blocks", ATLAS, (7, 5), animation=moves, render="bright")

HEAD = 5.85; r = .86; crown = []
for side in range(4): crown.append(lamp("gold_block", chain(T(0, HEAD, 0), R('y', side * 90), boxed(-r, 0, r - .14, 2 * r, .32, .14))))
for i in range(8):
    corner = i % 2 == 1; far = r * 1.414 if corner else r
    crown.append(lamp("gold_block" if corner else "amethyst_block", chain(T(0, HEAD, 0), R('y', i * 45), T(0, .25, far - .12), R('y', 45), boxed(-.12, 0, -.12, .24, .95 if corner else .6, .24))))
bones = [(dict(name="body"), crown)]; moves = {}
for i in range(5):
    at = (2.6 * 16, 3.6 * 16, 0); start = i * 72
    bones += [(dict(name=f"orbit_{i}", rot=(0, -start, 0)), []), (dict(name=f"bob_{i}", parent=f"orbit_{i}", pivot=at, rot=(0, 0, deg(.5))), []),
              (dict(name=f"shard_{i}", parent=f"bob_{i}", pivot=at), [(cube([at[0] - 2.4, at[1] - 7.6, -2.4], [at[0] + 2.4, at[1] + 7.6, 2.4], {f: uv("crying_obsidian" if i % 2 == 0 else "amethyst_block") for f in SIDES}))])]
    moves[f"orbit_{i}"] = {"rotation": [0, f"{LIFE} * 57.3", 0]}
    moves[f"bob_{i}"] = {"position": [0, f"math.sin({LIFE} * 74.5 + {n(deg(i * 2))}) * 12.8", 0]}
    moves[f"shard_{i}"] = {"rotation": [f"{LIFE} * -57.3", 0, 0]}
entity("hollow_king", [bone(cubes=c, **a) for a, c in bones], "textures/beanboys/blocks", ATLAS, (7, 9), animation=moves, render="bright")

# ---- everything written down by tests/dumplook, which asks the BossNights plugin itself -------------
# looks.txt tells the plugin how to recognise each model: which blocks, how many of each. For the ones that move it
# also has, for each limb, which display to look at and what to take off to get the limb's own movement.
LOOKS = json.load(open(os.path.join(DATA, 'looks.json'))); KNOWN = []
def matrix(a): return np.array(a, float).reshape(4, 4).T
def known(kind, name, blocks): KNOWN.append(f"{kind} {name} " + ",".join(f"{b}={blocks.count(b)}" for b in sorted(set(blocks))))
def bounds(ms, extra=0):
    p = np.concatenate([(m @ np.array([[x, y, z, 1] for x in (0, 1) for y in (0, 1) for z in (0, 1)]).T).T[:, :3] for m in ms])
    return (n(2 * float(np.hypot(p[:, 0], p[:, 2]).max()) + 1 + 2 * extra), n(float(p[:, 1].max()) * 1.2 + 2 + extra))
for name, parts, model in (("beanis", "boss beanis", "beanis"), ("jasper", "boss jasper", "jasper"), ("jasper_loaf", "boss jasper_loaf", "jasper_loaf"), ("weepington", "boss weepington", "weepington"), ("conductor", "boss conductor", "conductor")):
    ps = LOOKS[parts]; ms = [matrix(p["at"]) for p in ps]
    entity(model, [bone("body", cubes=[lamp(p["block"], m) for p, m in zip(ps, ms)])], "textures/beanboys/blocks", ATLAS, bounds(ms), render="bright")
    known("boss", model, [p["block"] for p in ps])
known("boss", "suckalot", [p["block"] for p in LOOKS["boss suckalot"]])
known("boss", "hollow_king", [p["block"] for p in LOOKS["boss hollow"]] + ["crying_obsidian"] * 3 + ["amethyst_block"] * 2)

# limb: (the limb it hangs on, pivot in blocks, whether the pivot is already in the dumped numbers, the numbers sent)
# x y z a b c: moved and turned. s: stretched along y. A limb that is stretched doesn't stretch what hangs on it, except "flat".
RIGS = {
    "mullet": ("boss mullet", "boss", {"ALL": (None, (0, 0, 0), True, "yb"), "HEAD": ("ALL", (0, 3.3, 0), True, "a"), "LEFT": ("ALL", (.64, 3.15, 0), False, "abc"), "RIGHT": ("ALL", (-.64, 3.15, 0), False, "abc"),
                                          "LEG_A": ("ALL", (-.32, 1.7, 0), False, "as"), "LEG_B": ("ALL", (.32, 1.7, 0), False, "as")}, 3),
    "giga": ("boss giga", "boss", {"ALL": (None, (0, 0, 0), True, ""), "NECK": (None, (0, .35, 0), False, "abcs"), "HEAD": ("NECK", (0, .35, 0), False, "ya")}, 16),
    "beanboy": ("beanboy", "helper", {"BODY": (None, (0, 0, 0), True, "yf"), "PICKAXE": ("BODY", None, False, "a"), "THUMB": ("BODY", None, False, "c"), "LEG_A": ("BODY", None, False, "a"), "LEG_B": ("BODY", None, False, "a")}, 1)}
for name, (parts, kind, limbs, reach) in RIGS.items():
    ps = LOOKS[parts]; bones = []; moves = {}; pre = ["v.step = q.life_time < 0.15 ? 1 : math.min(1, q.delta_time * 16);"]; init = []; count = 0; ms = []
    known(kind, name, [p["block"] for p in ps]); KNOWN.append(f"seat {name} {LOOKS['kind ' + name]['seat'] if kind == 'boss' else 0}")
    for limb, (parent, pivot, inside, numbers) in limbs.items():
        mine = [(i, p) for i, p in enumerate(ps) if p["limb"] == limb]
        pivot = pivot if pivot is not None else tuple(mine[0][1]["pivot"]); rest = np.eye(4) if inside else T(*pivot); at = (-pivot[0] * 16, pivot[1] * 16, -pivot[2] * 16)
        cubes = [lamp(p["block"], rest @ matrix(p["at"])) for _, p in mine]; ms += [rest @ matrix(p["at"]) for _, p in mine]
        v = {}
        for k in numbers:
            v[k] = f"v.n{count}"; how = "lerprotate" if k in "abc" else "lerp"; pre.append(f"v.n{count} = math.{how}(v.n{count} ?? {q(f'n{count}')}, {q(f'n{count}')}, v.step);"); count += 1
        move = {}
        if set("xyz") & set(v): move["position"] = [f"{v['x']} * 16" if "x" in v else 0, f"{v['y']} * 16" if "y" in v else 0, f"{v['z']} * -16" if "z" in v else 0]
        if set("abc") & set(v): move["rotation"] = [v.get("a", 0), f"-{v['b']}" if "b" in v else 0, f"-{v['c']}" if "c" in v else 0]
        if "f" in v: move["scale"] = [f"2 - {v['f']}", v["f"], f"2 - {v['f']}"]
        bones.append(bone(limb.lower(), parent and parent.lower(), at, cubes if "s" not in v else ()))
        if move: moves[limb.lower()] = move
        if "s" in v:
            bones.append(bone(limb.lower() + "_long", limb.lower(), at, cubes)); moves[limb.lower() + "_long"] = {"scale": [1, v["s"], 1]}
        # shown display = limb @ at, so limb = shown @ inverse(at)
        first = min(mine, key=lambda ip: np.linalg.cond(matrix(ip[1]["at"])))
        KNOWN.append(f"limb {name} {limb} {parent or '-'} {first[0]} {numbers or '-'} " + ",".join(f"{x:.7g}" for x in (*pivot, *np.linalg.inv(rest @ matrix(first[1]["at"])).T.flatten())))
    entity(name, bones, "textures/beanboys/blocks", ATLAS, bounds(ms, reach), animation=moves, pre=pre, render="bright")

for name in sorted(k[5:] for k in LOOKS if k.startswith("kind ")):
    h, half = LOOKS["kind " + name]["height"], LOOKS["kind " + name]["half"]
    w = 4.4 if name == "hollow" else max(5.6, half * 3.4); w8, tall, mid = w * 8, h * 10, h * .55 * 16
    entity(f"shield_{name}", [bone("shield", pivot=(0, mid, 0), cubes=[cube([-w8, mid - tall, -w8], [w8, mid + tall, w8], {f: (0, 0, 16, 16) for f in SIDES})])],
           "textures/beanboys/shield", (16, 16), (w * 1.5, h * 1.5 + 2), animation={"shield": {"rotation": [0, f"{LIFE} * -28.6", 0]}}, material="entity_alphablend", render="bright")
    KNOWN.append(f"shield shield_{name} {n(w)} {n(h * 1.25)}")

# ---- companions, as in Companions.java --------------------------------------
STRIDE = "math.sin(q.modified_distance_moved * 401) * math.min(1, q.modified_move_speed * 6) * 34.4"
class Pet:
    def __init__(s): s.still = []; s.bones = []; s.moves = {}
    def box(s, block, x, y, z, w, h, d): s.still.append(shape(block, boxed(x, y, z, w, h, d)))
    def part(s, name, block, at, px, py, pz, rotation):
        s.bones.append((dict(name=name, parent="body", pivot=(-px * 16, py * 16, -pz * 16)), [shape(block, T(px, py, pz) @ at)])); s.moves[name] = {"rotation": rotation}
    def animal(s, coat, paws, w, h, d, leg):
        s.box(coat, -w / 2, leg, -d / 2, w, h, d)
        for side in (-1, 1):
            for end in (-1, 1):
                s.part(f"leg_{side + 1}{end + 1}".replace("-", "m"), paws, boxed(-.04, -leg, -.04, .08, leg + .03, .08), side * (w / 2 - .045), leg, end * (d / 2 - .06), [STRIDE if side == end else "-" + STRIDE, 0, 0])
        s.part("tail", coat, R('x', deg(.7)) @ boxed(-.03, -.03, -.24, .06, .06, .26), 0, leg + h - .05, -d / 2 + .02, [0, f"math.sin({LIFE} * 200) * 25.8", 0])
    def face(s, z, y, far):
        for side in (-1, 1): s.box("black_concrete", side * far - .018, y, z - .005, .036, .036, .012)
    def ears(s, coat, y, z, far):
        for side in (-1, 1): s.box(coat, side * far - .035, y - .01, z, .07, .075, .045)
    def done(s, name):
        lit, glow = split([(dict(name="body"), s.still)] + s.bones)
        entity(name, lit, "textures/beanboys/blocks", ATLAS, (2, 2.5), glow, s.moves)
for coat in ("black", "white", "brown", "light_gray"):
    p = Pet(); c = coat + "_wool"; p.animal(c, c, .24, .2, .46, .17)
    p.box(c, -.12, .31, .17, .24, .22, .2); p.box("white_wool", -.06, .32, .37, .12, .1, .12); p.box("black_concrete", -.025, .395, .485, .05, .035, .02)
    p.box("lime_wool", -.05, .27, .44, .1, .1, .1); p.face(.37, .44, .05); p.ears(c, .53, .2, .075); p.done(f"mini_shadow_{coat}")
p = Pet(); p.animal("brown_wool", "brown_wool", .2, .17, .44, .17)
for i in range(3): p.box("black_terracotta", -.104, .2, -.17 + i * .13, .208, .145, .045)
p.box("brown_wool", -.105, .28, .17, .21, .18, .18); p.box("black_terracotta", -.03, .4, .172, .06, .064, .181); p.box("white_wool", -.05, .285, .34, .1, .07, .05)
p.face(.35, .385, .045); p.ears("brown_wool", .46, .21, .06); p.done("mini_jimmy")
p = Pet(); r = .34; strip = r * .828
for i in range(4):
    a = R('y', i * 45)
    p.still += [shape("black_concrete", a @ boxed(-strip / 2, .03, -r, strip, .24 + i * .001, 2 * r)), shape("light_gray_concrete", a @ boxed(-strip * .42, .27, -r * .84, strip * .84, .03 + i * .001, 1.68 * r))]
p.box("gray_concrete", -.09, .3, -.13, .18, .05, .18)
for s in (-1, 1):
    p.still.append(shape("redstone_block", chain(T(s * .08, .18, r + .003), R('z', deg(s * .42)), boxed(-.052, -.02, 0, .104, .04, .012)), True))
    p.part(f"brush_{s + 1}", "white_wool", boxed(-.13, 0, -.01, .26, .015, .02), s * .24, .01, .24, [0, f"{LIFE} * -286", 0])
p.done("mini_suckalot")
bones, moves = [], {}
for i in range(3):
    at = (.95 * 16, 1.1 * 16, 0)
    bones += [(dict(name=f"orbit_{i}", rot=(0, -i * 120, 0)), []), (dict(name=f"shard_{i}", parent=f"orbit_{i}", pivot=at, rot=(0, 0, deg(.6))),
              [(cube([at[0] - .8, at[1] - 2.24, -.8], [at[0] + .8, at[1] + 2.24, .8], {f: uv("gold_block" if i == 1 else "amethyst_block") for f in SIDES}), True)])]
    moves[f"orbit_{i}"] = {"rotation": [0, f"{LIFE} * 45.8", 0]}; moves[f"shard_{i}"] = {"position": [0, f"math.sin({LIFE} * 57.3 + {n(deg(i * 3))}) * 1.92", 0]}
lit, glow = split(bones); entity("mini_hollow", lit, "textures/beanboys/blocks", ATLAS, (3, 3.5), glow, moves)

WAYS = {"LEG_A": [STRIDE, 0, 0], "LEG_B": ["-" + STRIDE, 0, 0], "TAIL": [0, f"math.sin({LIFE} * 200) * 25.8", 0]}
for name in ("jasper", "beanis", "mullet", "giga", "hush", "weepington", "conductor", "clank"):
    p = Pet()
    for i, x in enumerate(LOOKS["mini " + name]):
        if x["limb"] == "STILL": p.still.append(shape(x["block"], matrix(x["at"])))
        else: p.part(f"part_{i}", x["block"], matrix(x["at"]), *x["pivot"], WAYS[x["limb"]])
    p.done("mini_" + name)
for name in ("jasper", "jimmy", "suckalot", "hollow", "beanis", "mullet", "giga", "hush", "weepington", "conductor", "clank"): known("mini", "mini_" + name, [x["block"] for x in LOOKS["mini " + name]])
for coat in ("black", "white", "brown", "light_gray"): known("mini", "mini_shadow_" + coat, [coat + "_wool" if x["block"] == "black_wool" else x["block"] for x in LOOKS["mini shadow"]])

# ---- trophy hall and things bosses throw --------------------------------------
entity("pedestal", [bone("pedestal", cubes=[matrix_cube(FLIP @ boxed(-w / 2, y, -w / 2, w, h, w), uv(b)) for b, w, y, h in
       (("polished_blackstone", 1.0, 0, .12), ("smooth_quartz", .76, .12, .71), ("gold_block", .9, .83, .12))])], "textures/beanboys/blocks", ATLAS, (2, 2))
PICTURES = {"diamond": "diamond", "elytra": "elytra", "recovery_compass": "recovery_compass_item"}
THROWN = {"slime_ball": "slimeball", "glass_bottle": "potion_bottle_empty", "cookie": "cookie", "gray_dye": "dye_powder_gray"}
flat = {"north": (0, 0, 16, 16)}; both = {"north": (0, 0, 16, 16), "south": (16, 0, 0, 16)}
for item, path in PICTURES.items():
    z = -.395 * 16
    entity(f"badge_{item}", [bone("badge", cubes=[cube([-4, .475 * 16 - 4, z], [4, .475 * 16 + 4, z], flat)])], f"textures/items/{path}", (16, 16), (2, 2))
for item, path in THROWN.items():
    h = 1.3 * 8
    entity(f"thrown_{item}", [bone("thing", cubes=[cube([-h, -h, 0], [h, h, 0], both), cube([-h, -h, 0], [h, h, 0], both, (0, 0, 0), (0, 90, 0))])],
           f"textures/items/{path}", (16, 16), (3, 3), animation={"thing": {"rotation": [0, f"{LIFE} * 180", 0]}}, render="bright")

# ---- any other display: one block or one item each, placed by numbers the plugin sends ---------------
# x y z: where its corner (item: its middle) goes, in blocks. a b c: turns about x, y and z. w h d: its size.
ALIAS = {"slime_ball": "slimeball", "glass_bottle": "potion_bottle_empty", "potion": "potion_bottle_drinkable", "splash_potion": "potion_bottle_splash", "cocoa_beans": "dye_powder_brown",
    "golden_apple": "apple_golden", "enchanted_golden_apple": "apple_golden", "golden_carrot": "carrot_golden", "enchanted_book": "book_enchanted", "book": "book_normal", "written_book": "book_written", "writable_book": "book_writable",
    "bucket": "bucket_empty", "water_bucket": "bucket_water", "lava_bucket": "bucket_lava", "milk_bucket": "bucket_milk", "bow": "bow_standby", "crossbow": "crossbow_standby", "fishing_rod": "fishing_rod_uncast",
    "clock": "clock_item", "compass": "compass_item", "recovery_compass": "recovery_compass_item", "totem_of_undying": "totem", "firework_rocket": "fireworks", "firework_star": "fireworks_charge", "fire_charge": "fireball", "heart_of_the_sea": "heartofthesea_closed",
    "beef": "beef_raw", "cooked_beef": "beef_cooked", "chicken": "chicken_raw", "cooked_chicken": "chicken_cooked", "porkchop": "porkchop_raw", "cooked_porkchop": "porkchop_cooked", "mutton": "mutton_raw", "cooked_mutton": "mutton_cooked", "rabbit": "rabbit_raw", "cooked_rabbit": "rabbit_cooked",
    "cod": "fish_raw", "cooked_cod": "fish_cooked", "salmon": "fish_salmon_raw", "cooked_salmon": "fish_salmon_cooked", "tropical_fish": "fish_clownfish_raw", "pufferfish": "fish_pufferfish_raw", "baked_potato": "potato_baked", "poisonous_potato": "potato_poisonous", "melon_slice": "melon",
    "glistering_melon_slice": "melon_speckled", "popped_chorus_fruit": "chorus_fruit_popped", "sugar_cane": "reeds", "redstone": "redstone_dust", "fermented_spider_eye": "spider_eye_fermented", "nether_brick": "netherbrick", "filled_map": "map_filled", "map": "map_empty", "minecart": "minecart_normal",
    "turtle_scute": "turtle_shell_piece", "wheat_seeds": "seeds_wheat", "pumpkin_seeds": "seeds_pumpkin", "melon_seeds": "seeds_melon", "beetroot_seeds": "seeds_beetroot", "iron_door": "door_iron", "oak_door": "door_wood", "oak_sign": "sign", "oak_boat": "boat_oak",
    "ink_sac": "dye_powder_black", "lapis_lazuli": "dye_powder_blue", "bone_meal": "dye_powder_white", "glow_ink_sac": "dye_powder_glow"}
for c in "white orange magenta light_blue yellow lime pink gray cyan purple blue brown green red black".split():
    ALIAS[c + "_dye"] = "dye_powder_" + c + ("_new" if c in ("white", "blue", "brown", "black") else ""); ALIAS[c + "_bed"] = "bed_" + c
ALIAS["light_gray_dye"] = "dye_powder_silver"; ALIAS["light_gray_bed"] = "bed_silver"
for part in "sword pickaxe axe shovel hoe spear helmet chestplate leggings boots horse_armor".split():
    ALIAS["golden_" + part] = "gold_" + part
    if part in "sword pickaxe axe shovel hoe spear": ALIAS["wooden_" + part] = "wood_" + part
paths = json.load(open(os.path.join(DATA, 'item_paths.json')))
HIDE = ("bundle_", "potion_bottle_", "spawn_egg_", "egg_", "tipped_arrow", "bow_", "crossbow_", "book_", "map_", "empty_", "dye_", "bed_", "boat_", "chalkboard", "harness", "fish_", "seeds_", "sign_", "door_", "lodestone", "potion_overlay", "wolf_armor_dyed")
ITEMS = {**{k: v for k, v in paths.items() if not k.startswith(HIDE) and k not in ALIAS.values() and not k.endswith(("_cushion", "_smithing_template"))}, **{k: paths[v] for k, v in ALIAS.items()}}
ITEMS["melon_slice"] = paths["melon"]; ITEMS.pop("melon", None); ITEMS = dict(sorted(ITEMS.items()))
BLOCKS_ALL = json.load(open(os.path.join(DATA, 'blocks.json')))
GLASS = {k: v for k, v in BLOCKS_ALL.items() if k.endswith("glass") or k in ("ice", "slime_block", "honey_block")}; SOLID = {k: v for k, v in BLOCKS_ALL.items() if k not in GLASS}
def generic(name, textures, cubes, material, frames=(), face=False):
    ENTITIES.append(name); files = sorted(set(textures.values()), key=list(textures.values()).index); number = "q.property('beanboys:picture')"
    p = lambda k: q(k); near = lambda k, how: f"v.{k} = math.{how}(v.{k} ?? {p(k)}, {p(k)}, v.step);"
    put(f'models/entity/beanboys/{name}.geo.json', geometry(name, [bone("body"), bone("part", parent="body", cubes=cubes)], (16, 16), (14, 16)))
    controllers = {}
    for kind, bright in (("lit", False), ("bright", True)):
        c = {"arrays": {"textures": {"Array.pictures": [f"Texture.t{i}" for i in range(len(files))]}}, "geometry": "Geometry.default", "materials": [{"*": "Material.default"}], "textures": [f"Array.pictures[{number}]"]}
        if frames: c["uv_anim"] = {"offset": [0.0, 0.0], "scale": [1.0, "v.frame"]}   # the first few pictures hold several frames, one below the other
        if bright: c["ignore_lighting"] = True
        controllers[f"controller.render.beanboys.{name}_{kind}"] = c
    CONTROLLERS.update(controllers)
    anim = {"part": {"position": ["v.x * 16", "v.y * 16", "v.z * -16"], "rotation": ["v.a", "-v.b", "-v.c"], "scale": ["v.w", "v.h", "v.d"]}}
    if face: anim["body"] = {"rotation": [f"{p('face')} ? q.camera_rotation(0) : 0", f"{p('face')} ? q.camera_rotation(1) : 0", 0]}
    put(f'animations/beanboys/{name}.animation.json', {"format_version": "1.8.0", "animations": {f"animation.beanboys.{name}": {"loop": True, "bones": anim}}})
    pre = ["v.step = q.life_time < 0.15 ? 1 : math.min(1, q.delta_time * 16);"] + [near(k, "lerp") for k in "xyzwhd"] + [near(k, "lerprotate") for k in "abc"]
    if frames: pre.append("v.frame = " + "".join(f"{number} == {i} ? {n(1 / f)} : (" for i, f in enumerate(frames)) + "1" + ")" * len(frames) + ";")
    put(f'entity/beanboys/{name}.entity.json', {"format_version": "1.10.0", "minecraft:client_entity": {"description": {"identifier": f"beanboys:{name}", "materials": {"default": material},
        "textures": {f"t{i}": f for i, f in enumerate(files)}, "geometry": {"default": f"geometry.beanboys.{name}"}, "animations": {"move": f"animation.beanboys.{name}"}, "scripts": {"pre_animation": pre, "animate": ["move"]},
        "render_controllers": [{f"controller.render.beanboys.{name}_lit": f"!{p('glow')}"}, {f"controller.render.beanboys.{name}_bright": p('glow')}]}}})
    return [f"{name} {k} {files.index(v)}" for k, v in textures.items()]
whole = {f: (0, 0, 16, 16) for f in SIDES}; block_cube = [cube([-16, 0, -16], [0, 16, 0], whole)]
PICTURES_OF = generic("block", SOLID, block_cube, "entity_alphatest", (3, 4, 5, 4)) + generic("glass", GLASS, block_cube, "entity_alphablend")
PICTURES_OF += generic("item", ITEMS, [cube([-8, -8, 0], [8, 8, 0], {"south": (0, 0, 16, 16), "north": (16, 0, 0, 16)})], "entity_alphatest", face=True)

# ---- day counter: takes the place of the game's own "Days played" line, top left under the coordinates
put('ui/hud_screen.json', {"namespace": "hud", "root_panel/hud_tip_text_factory": {"ignored": True}, "number_of_days_played": {
    "type": "panel", "size": ["100%c + 6px", "100%c + 2px"], "texture": "", "alpha": 1.0, "$update_string": "geyseropt:beanboysday:",
    "controls": [
        {"beanboys_day_data": {"type": "panel", "size": [0, 0], "bindings": [
            {"binding_name": "#tip_text", "binding_condition": "always"},
            {"binding_name": "#tip_text", "binding_name_override": "#preserved_text", "binding_condition": "visibility_changed"},
            {"binding_type": "view", "source_property_name": "(not (#tip_text = #preserved_text) and not ((#tip_text - $update_string) = #tip_text))", "target_property_name": "#visible"}]}},
        {"beanboys_day_text": {"type": "label", "anchor_from": "left_middle", "anchor_to": "left_middle", "offset": [3, 0], "layer": 1, "color": "$chat_text_color", "text": "#text", "shadow": True, "bindings": [
            {"binding_type": "view", "source_control_name": "beanboys_day_data", "resolve_sibling_scope": True, "source_property_name": "(#preserved_text - $update_string)", "target_property_name": "#text"}]}}],
    "bindings": []}})

put('render_controllers/beanboys.render_controllers.json', {"format_version": "1.10.0", "render_controllers": CONTROLLERS})
put('texts/languages.json', ["en_US"])
os.makedirs(os.path.join(out, 'texts'), exist_ok=True)
open(os.path.join(out, 'texts/en_US.lang'), 'w').write("pack.name=BeanBoys models\npack.description=Bosses, backpacks, companions and trophies\n")
def zipped(path):
    with zipfile.ZipFile(path, 'w', zipfile.ZIP_DEFLATED) as z:
        for d, ds, fs in os.walk(out):
            ds.sort()
            for f in sorted(fs):
                p = os.path.join(d, f); i = zipfile.ZipInfo(os.path.relpath(p, out), (2026, 1, 1, 0, 0, 0)); i.compress_type = 8
                z.writestr(i, open(p, 'rb').read())
# Bedrock keeps packs by id and version, so the version follows the content.
digest = hashlib.sha256()
for d, ds, fs in os.walk(out):
    ds.sort()
    for f in sorted(fs): digest.update(f.encode()); digest.update(open(os.path.join(d, f), 'rb').read())
h = int(digest.hexdigest()[:8], 16); VERSION[1:] = [h % 10000, h // 10000 % 10000]   # each part must stay small
put('manifest.json', {"format_version": 2, "header": {"name": "BeanBoys models", "description": "Bosses, backpacks, companions and trophies", "uuid": "5d0f0c2e-6f0b-4c55-9f0e-3b8a3f6c7a11", "version": VERSION, "min_engine_version": [1, 21, 0]},
    "modules": [{"type": "resources", "description": "BeanBoys models", "uuid": "c1b2b1f4-0a53-4d8e-8a53-6d0f5f6f2b9e", "version": VERSION}]})
image('pack_icon.png', Image.open(os.path.join(java, 'assets/dragonwings/textures/item/rupert_backpack.png')).convert('RGBA').crop((0, 64, 24, 80)).resize((96, 64), 0))
zipped(zip_path)
open(os.path.join(os.path.dirname(zip_path), 'models.txt'), 'w').write("\n".join(ENTITIES) + "\n")
open(os.path.join(os.path.dirname(zip_path), 'looks.txt'), 'w').write("\n".join(KNOWN + ["worn " + x for x in ["wings"] + RARE + BACKPACKS]) + "\n")
open(os.path.join(os.path.dirname(zip_path), 'pictures.txt'), 'w').write("\n".join(PICTURES_OF) + "\n")
print(len(ENTITIES), "models, version", VERSION, os.path.getsize(zip_path), "bytes")
