const L=require('./lib'),{wait,check}=L;
(async()=>{const r=await new L.Rcon().open();const q=async c=>(await r.send(c)).replace(/§./g,'').trim();
const N='G'+Date.now()%100000;const a=await L.java(N);await q('gamemode survival '+N);const said=re=>a.msgs.some(m=>re.test(m));
const lv=async(e,slot='SelectedItem')=>+((await q(`data get entity ${N} ${slot}.components."minecraft:enchantments"."minecraft:${e}"`)).match(/: (\d+)$/)||[0,0])[1];
const open=async c=>{const w=new Promise(ok=>{a.once('windowOpen',ok);setTimeout(()=>ok(null),1500)});a.chat(c);return w};
const click=async s=>{await a.clickWindow(s,0,0).catch(()=>{});await wait(250)};
a.chat('/hunts upgrade');await wait(400);check('empty hand: explains',said(/Hold an enchanted/));
await q(`give ${N} netherite_sword[enchantments={sharpness:3,looting:3}]`);await wait(300);a.setQuickBarSlot(0);await wait(200);
await q(`hunts shards ${N} 30`);let w=await open('/hunts upgrade');check('window opens',!!w,w&&w.title);await click(0);check('Sharpness III is refused',await lv('sharpness')==3);a.closeWindow(a.currentWindow||w);
await q(`item replace entity ${N} weapon.mainhand with netherite_sword[enchantments={sharpness:5,mending:1}]`);await wait(300);w=await open('/hunts upgrade');
await click(0);check('VI for 4',await lv('sharpness')==6);await click(0);check('VII for 8',await lv('sharpness')==7);await click(0);check('VIII for 16',await lv('sharpness')==8);await click(0);check('never IX',await lv('sharpness')==8);
a.closeWindow(a.currentWindow);a.msgs=[];a.chat('/hunts');await wait(400);check('30-28=2 left',said(/You have 2 shards/),a.msgs.join('|'));
await q(`item replace entity ${N} weapon.mainhand with netherite_chestplate[enchantments={protection:4}]`);await wait(200);w=await open('/hunts upgrade');await click(0);check('too few shards: nothing',await lv('protection')==4);
// swap the item while the window is open
await q(`hunts shards ${N} 40`);a.closeWindow(a.currentWindow);await wait(200);w=await open('/hunts upgrade');await q(`item replace entity ${N} weapon.mainhand with netherite_sword[enchantments={sharpness:5}]`);await click(0);check('swapped item: nothing taken',await lv('sharpness')==5&&said(/just the one item/));
// stealing icons out of the window
await wait(200);w=await open('/hunts upgrade');await a.clickWindow(0,0,1).catch(()=>{});await wait(400);check('icons stay',!a.inventory.items().some(i=>i.name=='enchanted_book'));if(a.currentWindow)a.closeWindow(a.currentWindow);
// anvil: keep VIII through a merge, a book and a repair; no IX and no illegal levels
await q(`clear ${N}`);await q(`xp set ${N} 1000 levels`);await q(`gamemode survival ${N}`);await q(`execute in overworld run forceload add 0 0`);await wait(500);await q('fill -4 199 -4 4 206 4 air');await q('fill -4 199 -4 4 199 4 stone');await q(`tp ${N} 0 200 0`);await wait(1500);await q('setblock 2 200 0 anvil');await wait(600);
const anvil=async(l,rr,e)=>{await q(`clear ${N}`);await q(`item replace entity ${N} hotbar.0 with ${l}`);await q(`item replace entity ${N} hotbar.1 with ${rr}`);await wait(300);const b=a.findBlock({matching:k=>/anvil/.test(k.name),maxDistance:6});const win=await a.openBlock(b);const s=win.inventoryStart+27;await a.clickWindow(s,0,1);await wait(150);await a.clickWindow(s+1,0,1);await wait(500);await a.clickWindow(2,0,1).catch(()=>{});await wait(500);a.closeWindow(win);await wait(250);
 return (await q(`data get entity ${N} Inventory[0].components."minecraft:enchantments"`))+' items:'+(await q(`data get entity ${N} Inventory[].id`))};
let o=await anvil('netherite_sword[enchantments={sharpness:8}]','enchanted_book[stored_enchantments={looting:3}]');check('VIII survives a book',/"minecraft:sharpness": 8/.test(o)&&/looting": 3/.test(o),o.slice(0,300));
o=await anvil('netherite_sword[enchantments={sharpness:7}]','netherite_sword[enchantments={sharpness:7}]');check('VII + VII stays VII',/"minecraft:sharpness": 7/.test(o)&&!/": 8/.test(o),o.slice(0,300));
o=await anvil('netherite_chestplate[enchantments={protection:6},damage=300]','netherite_ingot');check('VI survives a repair',/protection": 6/.test(o)&&!/netherite_ingot/.test(o),o.slice(0,300));
o=await anvil('netherite_sword[enchantments={looting:1}]','enchanted_book[stored_enchantments={sharpness:9}]');check('a IX book gives no more than V',!/sharpness": [6-9]/.test(o),o.slice(0,300));
console.log(L.fails?L.fails+' FAILED':'ALL PASSED');process.exit()})().catch(e=>{console.log('ERR',e);process.exit(1)})
