"""Builds the DragonWings resource pack. The back wings' texture is the game's own dragon
texture, referenced by name, so no Mojang artwork is copied into the pack."""
import hashlib, json, os, random, shutil, subprocess, sys, zipfile
from PIL import Image
out, zip_path = sys.argv[1], sys.argv[2]
shutil.rmtree(out, ignore_errors=True)
def put(path, data):
    p = os.path.join(out, path); os.makedirs(os.path.dirname(p) or '.', exist_ok=True)
    json.dump(data, open(p, 'w'), indent=1)
TEX = "minecraft:entity/enderdragon/dragon"
def uv(u1, v1, u2, v2): return [round(c / 16, 4) for c in (u1, v1, u2, v2)]
put('pack.mcmeta', {"pack": {"description": "Dragon wings and backpacks", "min_format": [97, 0], "max_format": [97, 1]}})
put('assets/minecraft/atlases/items.json', {"sources": [{"type": "minecraft:single", "resource": TEX}]})
# name: (skin rows top->bottom, bone texture u, v, thickness px, model thickness)
PIECES = {"inner": (144, 88, 120, 96, 8, 3.4), "tip": (200, 144, 116, 140, 4, 1.8)}
for name, (vtop, vbot, bu, bv, bh, t) in PIECES.items():
    for side in ("right", "left"):
        r = side == "right"
        x0, x1 = (8, 32) if r else (-16, 8)
        front, back = uv(0, vtop, 56, vbot), uv(56, vtop, 0, vbot)
        skin = {"from": [x0, -16, 8], "to": [x1, 8, 8], "faces": {
            "north": {"uv": front if r else back, "texture": "#0"},
            "south": {"uv": back if r else front, "texture": "#0"}}}
        b = {"uv": uv(bu, bv, bu + 56, bv + bh), "texture": "#0"}
        cap = {"uv": uv(bu, bv, bu + bh, bv + bh), "texture": "#0"}
        h = t / 2
        bone = {"from": [x0, 8 - h, 8 - h], "to": [x1, 8 + h, 8 + h], "faces": {
            "north": b, "south": b, "up": b, "down": b, "east": cap, "west": cap}}
        put(f'assets/dragonwings/models/item/wing_{name}_{side}.json',
            {"textures": {"0": TEX, "particle": TEX}, "elements": [skin, bone]})
        put(f'assets/dragonwings/items/wing_{name}_{side}.json',
            {"model": {"type": "minecraft:model", "model": f"dragonwings:item/wing_{name}_{side}"}})
# Teddy bear backpack. The model centre is the middle of the wearer's neck; +z is behind them.
CELL = {"fur": (0, 0), "cream": (1, 0), "dark": (2, 0), "pink": (3, 0), "strap": (0, 1)}
def box(a, b, cell):
    cx, cy = CELL[cell]; w, h, d = (min(b[i] - a[i], 16) for i in range(3))
    f = lambda u, v: {"uv": [cx * 4, cy * 4, cx * 4 + u / 4, cy * 4 + v / 4], "texture": "#0"}
    return {"from": list(a), "to": list(b), "faces": {"north": f(w, h), "south": f(w, h), "east": f(d, h), "west": f(d, h), "up": f(w, d), "down": f(w, d)}}
both = lambda a, b, c: [box(a, b, c), box((16 - b[0], a[1], a[2]), (16 - a[0], b[1], b[2]), c)]
teddy = [box((4.5, -5.5, 10.6), (11.5, 1.6, 15), "fur"), box((6, -4.5, 15), (10, 0.4, 15.3), "cream"),
         box((4, 1.5, 10.6), (12, 7.8, 16), "fur"), box((6.2, 2.2, 16), (9.8, 4.8, 17.2), "cream"),
         box((7.3, 3.8, 17.2), (8.7, 4.8, 17.6), "dark")]
teddy += both((3.4, 6.6, 12.8), (6, 9.2, 14.4), "fur") + both((4, 7.1, 14.4), (5.4, 8.6, 14.6), "cream")      # ears
teddy += both((5.1, 4.9, 16), (6.2, 6.1, 16.3), "dark") + both((4.5, 3.4, 16), (5.7, 4.2, 16.15), "pink")      # eyes, cheeks
teddy += both((2.9, -3.4, 12), (4.5, 0.9, 14.8), "fur") + both((3.8, -6.2, 13.4), (6.6, -3.4, 17), "fur")     # arms, legs
teddy += both((4.3, -5.7, 17), (6.1, -3.9, 17.2), "cream")                                                       # paws
teddy += both((5.2, 0.3, 15), (7.4, 2.1, 16.4), "pink") + [box((7.4, 0.7, 15), (8.6, 1.7, 16.7), "pink")]       # bow
teddy += both((4.6, 8, 5.2), (6, 8.5, 11.4), "strap") + both((4.6, 1.5, 5.2), (6, 8, 5.7), "strap")             # straps
put('assets/dragonwings/models/item/teddy_backpack.json', {"textures": {"0": "dragonwings:item/teddy_backpack", "particle": "dragonwings:item/teddy_backpack"}, "elements": teddy})
put('assets/dragonwings/items/teddy_backpack.json', {"model": {"type": "minecraft:model", "model": "dragonwings:item/teddy_backpack"}})
rnd = random.Random(3); im = Image.new('RGBA', (64, 64))
for name, base in {"fur": (150, 98, 56), "cream": (226, 190, 146), "dark": (38, 26, 24), "pink": (236, 120, 156), "strap": (96, 58, 36)}.items():
    for y in range(16):
        for x in range(16):
            n = rnd.choice((-9, -4, 0, 0, 4, 8)) if name != "dark" else 0
            im.putpixel((CELL[name][0] * 16 + x, CELL[name][1] * 16 + y), tuple(c + n for c in base) + (255,))
p = os.path.join(out, 'assets/dragonwings/textures/item/teddy_backpack.png'); os.makedirs(os.path.dirname(p), exist_ok=True); im.save(p)
# Backpacks with their own file, drawn the same way around the neck.
import beer, rupert
for name, mod in {"rupert_backpack": rupert, "beer_cooler": beer}.items():
    put(f'assets/dragonwings/models/item/{name}.json', {"textures": {"0": f"dragonwings:item/{name}", "particle": f"dragonwings:item/{name}"}, "elements": mod.model()})
    put(f'assets/dragonwings/items/{name}.json', {"model": {"type": "minecraft:model", "model": f"dragonwings:item/{name}"}})
    mod.texture().save(os.path.join(out, f'assets/dragonwings/textures/item/{name}.png'))
# What the wearer is sent of their own backpack or wings.
import own_view
for name in ("teddy_backpack", "rupert_backpack", "beer_cooler"):
    m = json.load(open(os.path.join(out, f'assets/dragonwings/models/item/{name}.json')))
    put(f'assets/dragonwings/models/item/{name}_own.json', own_view.own(m))
    put(f'assets/dragonwings/items/{name}_own.json', {"model": {"type": "minecraft:model", "model": f"dragonwings:item/{name}_own"}})
for name in PIECES:
    for side in ("right", "left"):
        m = json.load(open(os.path.join(out, f'assets/dragonwings/models/item/wing_{name}_{side}.json')))
        put(f'assets/dragonwings/models/item/wing_{name}_{side}_own.json', own_view.own(m, own_view.wing_eyes(1 if side == "right" else -1, name == "tip", 0.65, dragonwings=True)))
        put(f'assets/dragonwings/items/wing_{name}_{side}_own.json', {"model": {"type": "minecraft:model", "model": f"dragonwings:item/wing_{name}_{side}_own"}})
# An elytra worn by a wing wearer uses this look instead of the normal one.
put('assets/dragonwings/equipment/dragon_elytra.json', {"layers": {"wings": [{"texture": "dragonwings:dragon_elytra"}]}})
tex = os.path.join(out, 'assets/dragonwings/textures/entity/equipment/wings/dragon_elytra.png')
os.makedirs(os.path.dirname(tex), exist_ok=True)
subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), 'make_elytra_texture.py'), tex], check=True)
with zipfile.ZipFile(zip_path, 'w', zipfile.ZIP_DEFLATED) as z:
    for d, _, fs in sorted(os.walk(out)):
        for f in sorted(fs):
            p = os.path.join(d, f); i = zipfile.ZipInfo(os.path.relpath(p, out), (2026, 1, 1, 0, 0, 0)); i.compress_type = 8
            z.writestr(i, open(p, 'rb').read())
print(hashlib.sha1(open(zip_path, 'rb').read()).hexdigest())
