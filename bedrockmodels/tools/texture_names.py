"""texture_names.py <folder with blocks.json, terrain_texture.json, item_texture.json, flipbook_textures.json from Mojang/bedrock-samples> <data folder>
Writes Java name -> path of the game's own Bedrock texture. Names only, no artwork is copied."""
import json,re,sys
D,out=sys.argv[1:3]
def load(f):
    s=open(f'{D}/{f}',encoding='utf-8-sig').read();s=re.sub(r'^\s*//.*$','',s,flags=re.M);return json.loads(s)
b=load('blocks.json');t=load('terrain_texture.json')['texture_data'];i=load('item_texture.json')['texture_data'];flip={x['flipbook_texture'] for x in load('flipbook_textures.json')}
def path(k):
    x=t[k]['textures']
    while isinstance(x,list):x=x[0]
    return x['path'] if isinstance(x,dict) else x
alias={'snow':'snow_block','magma':'magma_block','brick_block':'bricks','melon_block':'melon','end_bricks':'end_stone_bricks','quartz_ore':'nether_quartz_ore','seaLantern':'sea_lantern','slime':'slime_block','hardened_clay':'terracotta','lit_pumpkin':'jack_o_lantern'}
keep=re.compile(r'_(wool|concrete|terracotta|stained_glass|planks|log|wood|bricks|block|ore|froglight|copper|stem|hyphae)$|^(stone|granite|diorite|andesite|polished_\w+|deepslate|cobbled_deepslate|cobblestone|mossy_cobblestone|obsidian|crying_obsidian|glowstone|shroomlight|sculk|blackstone|basalt|netherrack|ice|blue_ice|packed_ice|dirt|coarse_dirt|sand|red_sand|gravel|clay|glass|tuff|calcite|bedrock|end_stone|pumpkin|carved_pumpkin|tnt|bookshelf|mud|sandstone|red_sandstone|prismarine|dark_prismarine|smooth_\w+|soul_sand|soul_soil|target|tinted_glass|chiseled_\w+|purpur_\w+|cauldron|barrel|loom|jukebox)$')
drop=re.compile(r'_(slab|stairs|wall|button|pressure_plate|grate)$|^(infested|waxed|lit_|dead_)|command_block|glazed|coral|structure|border|light_block|small_drip|stonecutter|chiseled_bookshelf')
strip=['magma_block','prismarine','sea_lantern','sculk'];B={}   # animated ones: the picture holds several frames, and the pack counts on this order
for k in b:
    if k not in alias and (not keep.search(k) or drop.search(k)):continue
    x=b[k].get('textures')
    if isinstance(x,dict):
        x=next((x[s] for s in ('side','south','north','east','up') if x.get(s) in t and not (s=='south' and k=='cauldron')),None)
    if not x or x not in t:continue
    p=path(x);k=alias.get(k,k)
    if p in flip and k not in strip:continue
    B[k]=p
B={**{k:B[k] for k in strip},**{k:B[k] for k in sorted(B) if k not in strip}}
json.dump(B,open(f'{out}/blocks.json','w'),indent=0)
o={}
for v in i.values():
    x=v['textures']
    for y in x if isinstance(x,list) else [x]:
        y=y['path'] if isinstance(y,dict) else y;o[y.split('/')[-1]]=y
json.dump(o,open(f'{out}/item_paths.json','w'),indent=0)
print(len(B),'blocks',len(o),'item pictures')
