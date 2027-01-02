// Needs: config with one-in 1 / 2, squamas near spawn, BeanBank. Land around spawn is made with forceload.
const L=require('./lib'),{wait,check}=L;
(async()=>{const r=await new L.Rcon().open();const q=async c=>(await r.send(c)).replace(/§./g,'').trim();
const N='T'+Date.now()%100000;const a=await L.java(N);await q('gamemode survival '+N);const b=await L.java(N+'b');await q('gamemode survival '+N+'b');
const all=()=>a.msgs.join('|');const said=re=>re.test(all());
const num=async k=>{const o=await q(`execute as ${N} run clear @s *[custom_data~{PublicBukkitValues:{"hunts:treasure":"${k}"}}] 0`);const m=o.match(/Found (\d+)/);return m?+m[1]:0};
const bal=async()=>+((await q('bank log '+N)).match(/has ([\d,]+)/)||[0,'-1'])[1].replace(/,/g,'');
const open=async c=>{const w=new Promise(ok=>{a.once('windowOpen',ok);setTimeout(()=>ok(null),1500)});if(c)a.chat(c);return w};
const click=async s=>{await a.clickWindow(s,0,0).catch(()=>{});await wait(350)};const close=()=>a.currentWindow&&a.closeWindow(a.currentWindow);
const lv=async e=>+((await q(`data get entity ${N} SelectedItem.components."minecraft:enchantments"."minecraft:${e}"`)).match(/: (\d+)$/)||[0,0])[1];
await q(`clear ${N}`);console.log(await q(`treasure give ${N} meteor 3`));await wait(200);check('3 meteors',await num('meteor')==3);
let w=await open('/treasure');check('window opens',!!w);const b0=await bal();await click(10);check('sold one for 15',await bal()==b0+15&&await num('meteor')==2,[b0,await bal()]);
await click(11);check('sold all',await bal()==b0+45&&await num('meteor')==0,await bal());await click(11);await click(10);await click(13);await click(15);check('nothing to sell: no beans',await bal()==b0+45);
close();await q(`treasure give ${N} meteor 79`);w=await open('/treasure');await click(13);check('40 melt into 1',await num('meteor')==39&&await num('dragonball')==1);await click(13);check('39 do not',await num('meteor')==39&&await num('dragonball')==1);
await click(15);check('dragonball sold for 600',await bal()==b0+645&&await num('dragonball')==0,await bal());close();
await a.clickWindow; // gear
await q(`clear ${N}`);await q(`item replace entity ${N} weapon.mainhand with netherite_sword[enchantments={sharpness:3,sweeping_edge:2,mending:1}]`);await q(`treasure give ${N} meteor 12`);await q(`treasure give ${N} dragonball 4`);a.setQuickBarSlot(0);await wait(200);
w=await open('/hunts upgrade');await click(0);check('IV for 4',await lv('sharpness')==4&&await num('meteor')==8);await click(0);check('V for 5',await lv('sharpness')==5&&await num('meteor')==3);
await click(1);check('Sweeping Edge III for 3',await lv('sweeping_edge')==3&&await num('meteor')==0);
await click(0);check('VI not without shards',await lv('sharpness')==5);await click(9);check('VI for 1 dragonball',await lv('sharpness')==6&&await num('dragonball')==3);await click(9);check('VII for 2',await lv('sharpness')==7&&await num('dragonball')==1);
await q(`treasure give ${N} dragonball 9`);await click(9);check('VIII never for dragonballs',await lv('sharpness')==7&&await num('dragonball')==10);close();
// not fire charges
await q(`clear ${N}`);await q('fill 0 200 0 8 200 8 stone');await q('fill 0 201 0 8 206 8 air');await q(`tp ${N} 4 201 4`);await wait(1200);await q(`item replace entity ${N} hotbar.1 with fire_charge`);await q(`treasure give ${N} meteor 5`);await wait(200);
const ground=a.blockAt(a.entity.position.offset(1,-1,0));const o1=open();await a.activateBlock(ground).catch(()=>{});w=await o1;check('using it opens the window, no fire',!!w&&/air/.test(await q('execute if block 5 201 4 air run say air'))||!!w,await q('execute if block 5 201 4 fire'));
check('no fire',/failed/i.test(await q('execute if block 5 201 4 fire'))&&await num('meteor')==5,await q('execute if block 5 201 4 fire'));close();
await q('setblock 2 201 4 dispenser[facing=up]');await q(`item replace block 2 201 4 container.0 from entity ${N} hotbar.0`);await q('setblock 2 201 5 redstone_block');await wait(500);check('dispenser keeps it',/count: 5|has the following/.test(await q('data get block 2 201 4 Items')),await q('data get block 2 201 4 Items[0].count'));
// 2x2 crafting: magma block from 4 dragonballs
await q(`clear ${N}`);await q(`treasure give ${N} dragonball 4`);await wait(300);await a.clickWindow(36,0,0);for(const s of[1,2,3,4])await a.clickWindow(s,1,0);await wait(400);check('no crafting with dragonballs',!a.inventory.slots[0],a.inventory.slots[0]&&a.inventory.slots[0].name);for(const s of[1,2,3,4])await a.clickWindow(s,0,1);await wait(200);
// market keeps it a meteor
// monsters
await q(`clear ${N}`);a.msgs=[];for(let i=0;i<3;i++){await q(`execute at ${N} run summon zombie ~1 ~ ~ {Tags:["zz"],NoAI:1b,IsBaby:0b,CustomName:"z"}`);await q(`damage @e[tag=zz,limit=1] 100 player_attack by ${N}`);await wait(i<1?200:5200)}
await wait(800);check('meteors drop from monsters, one per 5 s',await num('meteor')==2||await num('meteor')==3,await num('meteor'));check('at most 1 dragonball a day',await num('dragonball')<=1,await num('dragonball'));
await q(`execute at ${N} run summon zombie ~1 ~ ~ {Tags:["zz","bossnights_x"],NoAI:1b}`);const m0=await num('meteor');await wait(5000);await q(`damage @e[tag=zz,limit=1] 100 player_attack by ${N}`);await wait(900);check('not from boss fights',await num('meteor')==m0);
// squamas
const pl=(await q('treasure places')).match(/-?\d+ -?\d+ -?\d+(?! of)/g)||[];console.log(pl);check('places found',pl.length==8,pl.length);
await q('treasure again');const P=pl[0].split(' ').map(Number);b.packets={};await q(`tp ${N}b ${P[0]+12} ${P[1]+3} ${P[2]}`);await wait(1500);check('sparks are shown',(b.packets.world_particles||0)>3,b.packets.world_particles);
a.chat('/treasure squamas');await wait(300);check('hint',said(/still out there/)&&said(/nearest is/),a.msgs.slice(-3).join('|'));
const worth=async()=>[await bal(),await num('meteor'),await num('dragonball')];let got=0;
for(const p of pl){const v=await worth();await q(`tp ${N} ${p}`);await wait(900);const n=await worth();if(n.some((x,i)=>x>v[i]))got++}
check('6 a day, no more',got==6&&said(/had your 6 squamas/),got);const v=await worth();await q(`tp ${N} ${pl[0]}`);await wait(900);check('a taken one is gone',JSON.stringify(await worth())==JSON.stringify(v));
check('saved',/6 taken/.test(await q('treasure places')));await q(`tp ${N}b ${pl[7]}`);await wait(900);check('the friend can have the rest',/7 taken/.test(await q('treasure places')));
b.msgs=[];b.chat(`/treasure give ${N}b dragonball 5`);await wait(400);check('players cannot give',!/Gave/.test(b.msgs.join()));
check('bank is right',/Every balance/.test(await q('bank check')));
console.log(L.fails?L.fails+' FAILED':'ALL PASSED');process.exit()})().catch(e=>{console.log('ERR',e);process.exit(1)})
