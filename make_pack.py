"""Builds the DragonWings resource pack. The texture is the game's own dragon
texture, referenced by name, so no Mojang artwork is copied into the pack."""
import hashlib, json, os, shutil, sys, zipfile
out, zip_path = sys.argv[1], sys.argv[2]
shutil.rmtree(out, ignore_errors=True)
def put(path, data):
    p = os.path.join(out, path); os.makedirs(os.path.dirname(p) or '.', exist_ok=True)
    json.dump(data, open(p, 'w'), indent=1)
TEX = "minecraft:entity/enderdragon/dragon"
def uv(u1, v1, u2, v2): return [round(c / 16, 4) for c in (u1, v1, u2, v2)]
put('pack.mcmeta', {"pack": {"description": "Ender Dragon wings", "min_format": [97, 0], "max_format": [97, 1]}})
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
with zipfile.ZipFile(zip_path, 'w', zipfile.ZIP_DEFLATED) as z:
    for d, _, fs in sorted(os.walk(out)):
        for f in sorted(fs):
            p = os.path.join(d, f); i = zipfile.ZipInfo(os.path.relpath(p, out), (2026, 1, 1, 0, 0, 0)); i.compress_type = 8
            z.writestr(i, open(p, 'rb').read())
print(hashlib.sha1(open(zip_path, 'rb').read()).hexdigest())
