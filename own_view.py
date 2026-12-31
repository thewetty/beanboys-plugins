"""The version of a backpack that only its wearer is sent.

A turn of the head shows on the wearer's screen at once, but the backpack only follows when the server says so, so in a fast
turn it would swing into their first-person view. The game draws only the outside of each face. So this version leaves out
every face that can be seen from the wearer's own eyes, however far the backpack is behind, and nothing of it shows in first
person. From outside (F5) it still looks the same from behind. A flat top that has to go is replaced by a slightly sloped
one where that is enough to turn it away from the eyes."""
import copy, math
MAX_SLOPE, MAX_RISE = 30, 3   # degrees, model units
# The eyes seen from the model (16 units a block, scaled by 0.9375, around the neck at 8 8 8), for each pose in WingPose.java.
def eyes():
    px = 0.9375 / 16; out = []
    for sneak in (False, True):
        up = ((1.27 - 1.094) if sneak else (1.62 - 1.406)) / px
        for elytra in (False, True):
            tilt = math.radians((40 if sneak else 15) if elytra else (28.6 if sneak else 0))
            y, z = up, (-2 if elytra else 0)
            y, z = y * math.cos(tilt) - z * math.sin(tilt), y * math.sin(tilt) + z * math.cos(tilt)   # undo the tilt
            out.append((8, 8 + y, 8 + z - (1 if elytra else 0)))
    return out
EYES = eyes()
AXES = {"x": (1, 2), "y": (2, 0), "z": (0, 1)}
def turn(v, axis, deg):
    v = list(v); i, j = AXES[axis]; c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    v[i], v[j] = v[i] * c - v[j] * s, v[i] * s + v[j] * c; return v
def seen(e, face):
    i, far = {"west": (0, 0), "east": (0, 1), "down": (1, 0), "up": (1, 1), "north": (2, 0), "south": (2, 1)}[face]
    p = [(a + b) / 2 for a, b in zip(e["from"], e["to"])]; p[i] = e["to" if far else "from"][i]; n = [0, 0, 0]; n[i] = 1 if far else -1
    r = e.get("rotation")
    if r:
        o = r["origin"]; p = [a + b for a, b in zip(turn([a - b for a, b in zip(p, o)], r["axis"], r["angle"]), o)]; n = turn(n, r["axis"], r["angle"])
    return any(sum((a - b) * c for a, b, c in zip(eye, p, n)) > -0.02 for eye in EYES)
def own(model):
    m = copy.deepcopy(model); extra = []
    for e in m["elements"]:
        gone = [f for f in e["faces"] if seen(e, f)]
        for f in gone:
            face = e["faces"].pop(f)
            if f == "up" and "rotation" not in e:
                a, b = e["from"], e["to"]
                for deg in range(1, MAX_SLOPE + 1):
                    if math.sin(math.radians(deg)) * (b[2] - a[2]) > MAX_RISE: break
                    t = {"from": [a[0], b[1], a[2]], "to": list(b), "rotation": {"axis": "x", "angle": deg, "origin": [8, b[1], b[2]]}, "faces": {"up": face}}
                    if not seen(t, "up"): extra.append(t); break
    m["elements"] = [e for e in m["elements"] if e["faces"]] + extra
    return m
