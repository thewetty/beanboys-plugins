"""Draws the dragon elytra texture (original pixel art, laid out for the game's 64x32 elytra model at 4x)."""
import random, sys
from PIL import Image, ImageDraw
S = 4
random.seed(7)
img = Image.new('RGBA', (64 * S, 32 * S))
def quad(a, c, b, n=16):
    return [((1-t)**2*a[0]+2*t*(1-t)*c[0]+t*t*b[0], (1-t)**2*a[1]+2*t*(1-t)*c[1]+t*t*b[1]) for t in (i/n for i in range(n+1))]
# Back face is x 36..46, y 2..22. x=0 is the leading edge, y=0 is the shoulder.
root, p1, p2, tip, joint = (7.5, 0), (9.9, 8.2), (8.6, 15.8), (1.6, 19.9), (0.6, 7.2)
edge = [(0, 0), root] + quad(root, (7.4, 4.6), p1) + quad(p1, (6.6, 11.4), p2) + quad(p2, (4.4, 15.6), tip) + [(0, 15), (0, 0)]
face = Image.new('RGBA', (10 * S, 20 * S)); d = ImageDraw.Draw(face)
px = lambda pts: [(x * S, y * S) for x, y in pts]
d.polygon(px(edge), fill=(20, 19, 23, 255))
mask = face.getchannel('A').copy()
for a, c, b in ((joint, (5, 5.6), p1), (joint, (5.6, 9.5), p2)):
    d.line(px(quad(a, c, b)), fill=(104, 104, 104, 255), width=4)
    d.line(px(quad(a, c, b)), fill=(134, 134, 134, 255), width=2)
d.line(px(quad(joint, (0.6, 14), tip)), fill=(118, 118, 118, 255), width=5)
d.rectangle((0, 0, 6, int(7.6 * S)), fill=(122, 122, 122, 255))
d.ellipse((0, int(6.2 * S), 9, int(8.6 * S)), fill=(142, 142, 142, 255))
w, h = face.size; p = face.load(); m = mask.load()
for y in range(h):
    for x in range(w):
        if not m[x, y] or p[x, y][3] == 0: p[x, y] = (0, 0, 0, 0); continue
        n = random.choice((-5, -2, 0, 0, 3, 6)) if p[x, y][0] > 60 else random.choice((-3, 0, 0, 0, 3))
        p[x, y] = tuple(max(0, c + n) for c in p[x, y][:3]) + (255,)
img.paste(face, (36 * S, 2 * S))
for y in range(2 * S, 17 * S):                       # thickness of the leading bone
    for x in range((34 if y < 10 * S else 35) * S, 36 * S):
        v = 112 + random.choice((-6, -2, 0, 4)); img.putpixel((x, y), (v, v, v, 255))
img.save(sys.argv[1])
