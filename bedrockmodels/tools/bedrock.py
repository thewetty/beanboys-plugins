"""Small helpers that write Bedrock geometry.

Everything here is worked out in "wearer space": pixels (16 to a block), +x is the model's right, +y is up,
+z is behind it, and 0,0,0 is on the ground between its feet. The files mirror x, so x (and the turns about x
and y) change sign when written, the same way Blockbench does it.
"""
import math
import numpy as np

def R(axis, deg):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    m = np.eye(4)
    i, j = {'x': (1, 2), 'y': (2, 0), 'z': (0, 1)}[axis]
    m[i, i] = m[j, j] = c; m[i, j] = -s; m[j, i] = s
    return m
def T(x, y, z):
    m = np.eye(4); m[:3, 3] = (x, y, z); return m
def S(x, y, z): return np.diag([x, y, z, 1.0])
def chain(*ms):
    out = np.eye(4)
    for m in ms: out = out @ m
    return out
# Block displays look along +z. Wearer space looks along -z.
FLIP = R('y', 180)

def euler(r):
    """Turn matrix as degrees for Rz*Ry*Rx, the order Bedrock applies."""
    y = math.asin(max(-1, min(1, -r[2, 0])))
    if abs(r[2, 0]) < 0.99999: x, z = math.atan2(r[2, 1], r[2, 2]), math.atan2(r[1, 0], r[0, 0])
    else: x, z = math.atan2(-r[1, 2], r[1, 1]), 0.0
    return [math.degrees(v) for v in (x, y, z)]
def n(v):
    v = round(float(v), 4)
    return 0 if v == 0 else int(v) if v == int(v) else v
def turn(e): return [n(-e[0]), n(-e[1]), n(e[2])]
def point(p): return [n(-p[0]), n(p[1]), n(p[2])]

def cube(lo, hi, faces, origin=None, rot=None):
    """faces: name -> (u1, v1, u2, v2) in texture pixels, as Java draws them."""
    size = [hi[i] - lo[i] for i in range(3)]
    c = {"origin": [n(-hi[0]), n(lo[1]), n(lo[2])], "size": [n(s) for s in size]}
    if rot is not None and any(abs(a) > 1e-6 for a in rot):
        c["pivot"] = point(origin); c["rotation"] = turn(rot)
    c["uv"] = {}
    for name, (u1, v1, u2, v2) in faces.items():
        if name in ("up", "down"): u1, v1, u2, v2 = u2, v2, u1, v1
        c["uv"][name] = {"uv": [n(u1), n(v1)], "uv_size": [n(u2 - u1), n(v2 - v1)]}
    return c

SIDES = ("north", "south", "east", "west", "up", "down")
def matrix_cube(m, uv):
    """The unit block 0..1 after matrix m (in blocks), all six sides drawn with the same texture square."""
    a = m[:3, :3]; s = np.linalg.norm(a, axis=0); r = a / s; t = m[:3, 3]
    if not np.allclose(r.T @ r, np.eye(3), atol=1e-4):   # slanted, which Bedrock can't do: the nearest straight box
        u, _, v = np.linalg.svd(r); r = u @ v; t = t + a @ np.full(3, .5) - r @ (s / 2)
    if np.allclose(np.abs(r).max(axis=0), 1, atol=1e-6):
        far = m[:3, :3] @ np.ones(3) + t
        lo, hi = np.minimum(t, far) * 16, np.maximum(t, far) * 16
        return cube(lo, hi, {f: uv for f in SIDES})
    return cube(t * 16, (t + s) * 16, {f: uv for f in SIDES}, t * 16, euler(r))

def java_elements(elements, px, scale=1.0, up=0.0):
    """Java model boxes drawn around 8,8,8. px: width and height of the texture, or one number for both. up: pixels to lift by, after scaling."""
    out = []; px = px if isinstance(px, tuple) else (px, px)
    def place(p): return [(p[i] - 8) * scale + (up if i == 1 else 0) for i in range(3)]
    for e in elements:
        faces = {f: tuple(v * px[i % 2] / 16 for i, v in enumerate(d["uv"])) for f, d in e["faces"].items()}
        origin = rot = None
        if "rotation" in e:
            r = e["rotation"]; origin = place(r["origin"])
            rot = [r["angle"] if r["axis"] == a else 0 for a in "xyz"]
        out.append((cube(place(e["from"]), place(e["to"]), faces, origin, rot), e.get("light_emission", 0) > 0))
    return out

def bone(name, parent=None, pivot=(0, 0, 0), cubes=(), rot=None):
    b = {"name": name, "pivot": point(pivot)}
    if parent: b["parent"] = parent
    if rot is not None and any(abs(a) > 1e-6 for a in rot): b["rotation"] = turn(rot)
    if cubes: b["cubes"] = list(cubes)
    return b
def geometry(name, bones, tex, bounds):
    return {"format_version": "1.12.0", "minecraft:geometry": [{"description": {
        "identifier": f"geometry.beanboys.{name}", "texture_width": tex[0], "texture_height": tex[1],
        "visible_bounds_width": bounds[0], "visible_bounds_height": bounds[1], "visible_bounds_offset": [0, bounds[1] / 2 - 1, 0]}, "bones": bones}]}
