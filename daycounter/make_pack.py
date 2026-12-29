import json,os,re,sys,zipfile,io,hashlib
from PIL import Image
CL=sys.argv[1].rstrip('/')+'/assets/minecraft/'  # folder with the unpacked 26.3 client jar
F={}
def j(o): return json.dumps(o,ensure_ascii=False,indent=1).encode()
F['pack.mcmeta']=j({"pack":{"description":"Day counter in the top left corner","min_format":[97,0],"max_format":[97,1]},
 "overlays":{"entries":[{"directory":"corner","min_format":[97,0],"max_format":[97,1]}]}})
sun=["...#....",".#...#..","..###...","#.###.#.","..###...",".#...#..","...#....","........"]
moon=["..###...",".##.....","##......","##......","##...#..",".#####..","..###...","........"]
im=Image.new('RGBA',(16,8),(255,255,255,0))
for k,g in enumerate((sun,moon)):
    for y,r in enumerate(g):
        for x,c in enumerate(r):
            if c=='#': im.putpixel((k*8+x,y),(255,)*4)
def png(i): b=io.BytesIO(); i.save(b,'PNG'); return b.getvalue()
F['assets/daycounter/textures/font/icons.png']=png(im)
asc=[p for p in json.load(open(CL+'font/include/default.json'))['providers'] if p.get('file')=='minecraft:font/ascii.png'][0]
F['assets/daycounter/font/corner.json']=j({"providers":[
 {"type":"space","advances":{" ":4,**{chr(0xE010+i):-(1<<i) for i in range(8)}}},
 {"type":"bitmap","file":"daycounter:font/icons.png","ascent":7,"chars":["\ue001\ue002"]},asc]})
clear=png(Image.new('RGBA',(182,5),(0,0,0,0)))
for n in('background','progress'): F[f'corner/assets/minecraft/textures/gui/sprites/boss_bar/green_{n}.png']=clear
v=open(CL+'shaders/core/text.vsh').read()
old="    gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);\n"
assert old in v
new='''    vec3 pos = Position;
#ifdef IS_GUI
    // Day counter: only text in these exact colours moves from the top middle to the top left.
    ivec3 rgb = ivec3(round(Color.rgb * 255.0));
    if (rgb == ivec3(255, 243, 83) || rgb == ivec3(63, 61, 21) || rgb == ivec3(147, 229, 253) || rgb == ivec3(37, 57, 63)) {
        float guiWidth = ceil(2.0 / abs(ProjMat[0][0]) - 0.001);
        pos.x -= floor(guiWidth * 0.5) - 4.0;
        // Boss bars stack 19 pixels apart. Undo that so a boss fight never moves the counter.
        pos.y = mod(pos.y, 19.0) + 1.0;
    }
#endif
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
'''
F['corner/assets/minecraft/shaders/core/text.vsh']=v.replace(old,new).encode()
out=sys.argv[2]
with zipfile.ZipFile(out,'w',zipfile.ZIP_DEFLATED) as z:
    for n in sorted(F): z.writestr(zipfile.ZipInfo(n,(2026,1,1,0,0,0)),F[n],zipfile.ZIP_DEFLATED)
print(hashlib.sha1(open(out,'rb').read()).hexdigest())
