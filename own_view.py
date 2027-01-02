"""The version of a backpack or a wing that only its wearer is sent.

A turn of the head shows on the wearer's screen at once, but what is on their back only follows when the server says so, so in a fast
turn it would swing into their first-person view. The game draws only the outside of each face. So this version leaves out
every face that can be seen from the wearer's own eyes, however far it is behind, and nothing of it shows in first
person. From outside (F5) it still looks the same from behind. A box that loses its top gets a wall inside."""
import copy, math
NEAR = 0.5                     # model units. A face this close to being seen goes too, because the walking view sways a little
def turn(v, axis, deg):
    v = list(v); i, j = AXES[axis]; c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    v[i], v[j] = v[i] * c - v[j] * s, v[i] * s + v[j] * c; return v
# How far into a sneak the model is (0 to 1) and how high the eyes are above where the model takes the feet to be. At the start
# and end of a sneak the game moves the eyes and the top of the hitbox before the server hears of it, so the eyes can be too high or low.
STATES = [(0, 1.57), (0, 1.62), (0, 1.92), (1, .87), (1, 1.27), (1, 1.32)] + [(t, e + (1 - t) * .3) for t in (.25, .5, .75) for e in (.87, 1.32)]
# The eyes seen from a backpack (16 units a block, scaled by 0.9375, around the neck at 8 8 8), for each pose in WingPose.java.
def backpack_eyes():
    px = 0.9375 / 16; out = []
    for t, e in STATES:
        up = (e - 1.406 + .312 * t) / px
        for elytra in (False, True):
            y, z = turn([0, up, -2 if elytra else 0], "x", 15 + 25 * t if elytra else 28.6 * t)[1:]   # undo the tilt
            out.append((8, 8 + y, 8 + z - (1 if elytra else 0)))
    return out
# The eyes seen from a wing piece, for every moment of the flap. The same sums as matrix() and sweep() in WingPose.java.
OWN_BACK, OWN_CLEAR = .03, .05
def wing_eyes(side, tip, scale, aparts=(.1,), dragonwings=False):
    out = []
    for sneak in (0, 1):
        heights = [e for t, e in STATES if t == sneak]
        for apart in aparts:
            for strength in (.45, 1):
                for step in range(48):
                    phase = step * math.pi / 24; flap, tip_flap = math.sin(phase) * strength, math.sin(phase - .9) * strength
                    if dragonwings: eyes = [turn([-side * .1, e - (1 if sneak else 1.25), -(.32 if sneak else .17) - OWN_BACK], "x", -25 * sneak) for e in heights]
                    else:
                        eyes = [turn([0, e - (1.094 if sneak else 1.406), 0], "x", 28.6 * sneak) for e in heights]
                        eyes = [[x - side * apart, y - 1.25 + 1.406, z - .17 - OWN_BACK] for x, y, z in eyes]
                    def sweep(eyes, deg):
                        bent = lambda d: [turn(e, "y", side * d) for e in eyes]
                        clear = lambda d: all(e[2] < -OWN_CLEAR for e in bent(d))
                        if not clear(deg):
                            low = 0
                            for _ in range(8):
                                mid = (low + deg) / 2
                                if clear(mid): low = mid
                                else: deg = mid
                            deg = low
                        return bent(deg)
                    eyes = [turn(e, "z", -side * (32 + 6 * flap)) for e in sweep(eyes, 28 + 22 * flap)]
                    if tip:
                        eyes = sweep([[x - side * 1.5 * scale, y, z] for x, y, z in eyes], 10 + 18 * tip_flap)
                        eyes = [turn(e, "z", side * (48 - 6 * tip_flap)) for e in eyes]
                    out += [tuple(8 + v * 16 / scale for v in e) for e in eyes]
    return out
AXES = {"x": (1, 2), "y": (2, 0), "z": (0, 1)}
def seen(e, face, eyes):
    i, far = {"west": (0, 0), "east": (0, 1), "down": (1, 0), "up": (1, 1), "north": (2, 0), "south": (2, 1)}[face]
    p = [(a + b) / 2 for a, b in zip(e["from"], e["to"])]; p[i] = e["to" if far else "from"][i]; n = [0, 0, 0]; n[i] = 1 if far else -1
    r = e.get("rotation")
    if r:
        o = r["origin"]; p = [a + b for a, b in zip(turn([a - b for a, b in zip(p, o)], r["axis"], r["angle"]), o)]; n = turn(n, r["axis"], r["angle"])
    return any(sum((a - b) * c for a, b, c in zip(eye, p, n)) > -NEAR for eye in eyes)
def own(model, eyes=None):
    eyes = eyes or backpack_eyes()
    m = copy.deepcopy(model); extra = []
    for e in m["elements"]:
        gone = [f for f in e["faces"] if seen(e, f, eyes)]
        gone_north = e["faces"].get("north")
        for f in gone:
            face = e["faces"].pop(f)
            if f == "up" and "rotation" not in e:
                # Without its top you would look into the box from behind, so give it a far wall, facing away from the eyes.
                a, b = e["from"], e["to"]; wall = {"from": list(a), "to": [b[0], b[1], a[2]], "faces": {"south": gone_north or face}}
                if b[1] - a[1] > 0.3 and not seen(wall, "south", eyes): extra.append({**wall, **{k: e[k] for k in ("light_emission", "shade") if k in e}})
    m["elements"] = [e for e in m["elements"] if e["faces"]] + extra
    return m
