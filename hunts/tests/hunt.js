// hunt.js <mode> : solo | crew | numbers | falls
const L=require('./lib'),{wait,check}=L;const mode=process.argv[2];
(async()=>{const r=await new L.Rcon().open();const q=async c=>(await r.send(c)).replace(/§./g,'').trim();const T='tag=hunts_monster';
await q('gamerule natural_health_regeneration false');
const tag=mode[0].toUpperCase()+Date.now()%10000;const bots=[];const mk=async(s,prot,sharp)=>{const n=tag+s;const b=await L.java(n);b.n=n;bots.push(b);await q('gamemode survival '+n);b.arm=async()=>{for(const[k,i]of[['head','helmet'],['chest','chestplate'],['legs','leggings'],['feet','boots']])if(prot)await q(`item replace entity ${n} armor.${k} with netherite_${i}[enchantments={protection:${prot}}]`);await q(`item replace entity ${n} hotbar.0 with netherite_sword[enchantments={sharpness:${sharp}}]`)};await b.arm();b.setQuickBarSlot(0);b.said=re=>b.msgs.some(m=>re.test(m));b.bar=[];b._client.on('system_chat',p=>{if(p.isActionBar)b.bar.push(JSON.stringify(p.content))});return b};
const num=async c=>+((await q(c)).match(/: (-?[\d.]+)[fdb]?$/)||[0,NaN])[1];const hp=b=>num(`data get entity ${b.n} Health`);const count=async s=>+((await q(`execute if entity @e[${s}]`)).match(/Count: (\d+)/)||[0,0])[1];
const S=x=>JSON.stringify(x);
const a=mode=='numbers'?await mk('p4',4,5):mode=='falls'?await mk('a',0,5):await mk('a',4,5);
if(mode=='crew')await mk('b',4,8);if(mode=='numbers'){await mk('p5',5,6);await mk('p6',6,8)}
// find a place and go there
if(process.env.DIM){await q(`effect give ${a.n} resistance 10 4 true`);await q(`execute in ${process.env.DIM} run tp ${a.n} 0 120 0`);await wait(2000)}a.msgs=[];await q('hunts give '+a.n);await wait(400);check('compass given',a.said(/found a Hunter/));a.chat('/hunts');await wait(500);
const line=a.msgs.find(m=>/Your compass points/.test(m))||'';const m=line.match(/to ([\w ]+), around (-?\d+) (-?\d+)/);console.log(line);const dim={Overworld:'overworld','The Nether':'the_nether','The End':'the_end',Sift:'test:sift'}[m[1]],X=+m[2],Z=+m[3];
const useC=async b=>{const slot=b.inventory.slots.findIndex(i=>i&&i.name=='compass');await b.setQuickBarSlot(slot-36);await wait(150);const w=new Promise(ok=>{b.once('windowOpen',ok);setTimeout(()=>ok(null),1500)});b.activateItem();const x=await w;return x};
for(const b of bots){await q(`effect give ${b.n} resistance 30 4 true`);await q(`effect give ${b.n} slow_falling 30 0 true`);await q(`effect give ${b.n} fire_resistance infinite 0 true`)}
if(mode=='solo'){a.bar=[];await useC(a);await wait(200);check('far away: says how far',a.bar.some(x=>/blocks to go/.test(x))||a.said(/It points to/),a.bar.join())}
await q(`execute in ${dim} run forceload add ${X-16} ${Z-16} ${X+31} ${Z+31}`);for(const b of bots)await q(`execute in ${dim} run tp ${b.n} ${X} ${dim=='the_nether'?200:250} ${Z}`);await wait(5000);
a.msgs=[];let w=await useC(a);await wait(300);const c=(a.msgs.join('|').match(/around (-?\d+) (-?\d+) (-?\d+)/)||[]).slice(1).map(Number);console.log(c,a.msgs.join('|'));if(!w){check('close: says where inside',c.length==3,a.msgs.join('|'));
 for(const b of bots)await q(`execute in ${dim} run tp ${b.n} ${c[0]} ${c[1]} ${c[2]}`);await wait(1500);
 let o=await q(`execute in ${dim} run spreadplayers ${c[0]} ${c[2]} 0 6 under ${Math.max(c[1]+4,10)} false ${a.n}`);console.log(o);
 const feet=await q(`data get entity ${a.n} Pos`);console.log(feet);for(const b of bots.slice(1))await q(`tp ${b.n} ${a.n}`);await wait(1200);w=await useC(a)}
check('danger window',!!w,w&&JSON.stringify(w.title).slice(0,80));
const D={solo:1,crew:3,numbers:5,falls:1}[mode];
if(mode=='solo'){await a.clickWindow(3,0,0).catch(()=>{});await wait(500);check('danger II is locked',a.said(/Beat danger I first/));w=await useC(a)}
if(mode=='crew'){await q('hunts danger '+a.n+' 2');const b=bots[1];a.closeWindow(w);await q(`gamemode spectator ${b.n}`);w=await useC(a);await a.clickWindow(4,0,0).catch(()=>{});await wait(500);check('III alone is refused',a.said(/needs a crew of 2/),a.msgs.slice(-1)[0]);await q(`gamemode survival ${b.n}`);await wait(200);w=await useC(a)}
if(mode=='numbers'){await q('hunts danger '+a.n+' 4');a.closeWindow(w);w=await useC(a)}
const xp0=await num(`data get entity ${a.n} XpTotal`);
await a.clickWindow(1+D,0,0).catch(()=>{});await wait(700);check('hunt begins',a.said(/The hunt begins/),a.msgs.slice(-1)[0]);for(const b of bots){b.setQuickBarSlot(0);await q(`effect clear ${b.n} resistance`);if(process.env.TANK){await wait(50);await q(`effect give ${b.n} resistance infinite 4 true`)}}
const t0=Date.now(),budget=+(process.env.SEC||75)*1000;let deaths=0;for(const b of bots)b.on('death',()=>deaths++);
const near=async b=>{if(Date.now()-(b.sw||0)<680)return;const g=await q(`execute at ${b.n} as @e[${T},nbt={Glowing:1b},sort=nearest,limit=1] at @s run tp ${b.n} ~0.5 ~ ~0.5`);if(!/Teleported/.test(g))await q(`execute at ${b.n} as @e[${T},sort=nearest,limit=1] at @s run tp ${b.n} ~0.8 ~ ~0.8`);const es=Object.values(b.entities).filter(e=>e!==b.entity&&e.position&&e.position.distanceTo(b.entity.position)<4&&!/player|item|arrow|orb/.test(e.name));es.sort((x,y)=>x.position.distanceTo(b.entity.position)-y.position.distanceTo(b.entity.position));if(es.length){b.sw=Date.now();b.attack(es[0])}};
if(mode=='falls'){await q(`attribute ${a.n} armor base set 0`);const gate=await q(`data get entity ${a.n} Pos`);let lost=false;while(Date.now()-t0<budget&&!lost){lost=a.said(/fell too many/);await wait(500)}
 check('the crew runs out of falls',lost,deaths+' deaths');await wait(800);check('keeps the sword',/passed/.test(await q(`execute if items entity ${a.n} container.* netherite_sword`)));console.log(gate,await q(`data get entity ${a.n} Pos`));check('no monsters left',await count(T)==0);await wait(300);w=await useC(a);check('can try again',!!w)}
else if(mode=='numbers'){ // every drop in health, by armor
 const seen={};for(const b of bots){seen[b.n]=[];b.last=20;await q(`attribute ${b.n} max_health base set 400`);await q(`effect give ${b.n} instant_health 1 10 true`)}await wait(500);for(const b of bots){b.last=b.health;b._client.on('update_health',p=>{const d=b.last-p.health;if(d>.05)seen[b.n].push(+d.toFixed(1));b.last=p.health})}
 const lead='@e[tag=hunts_monster,nbt={CustomNameVisible:1b},limit=1]';let hit=[];
 while(Date.now()-t0<budget){const l=await q(`execute if entity ${lead}`);if(/passed/.test(l)&&!/Count: 0/.test(l)){for(const b of bots)await q(`execute at ${lead} run tp ${b.n} ~2 ~ ~1`);if(hit.length<9){const b=bots[hit.length%3];const h0=await num(`data get entity ${lead} Health`);await wait(700);await near(b);await wait(80);const h1=await num(`data get entity ${lead} Health`);if(h0-h1>1)hit.push([b.n.slice(-2),+(h0-h1).toFixed(1)])}await wait(400)}else{await q(`kill @e[${T}]`);await wait(300)}}
 console.log('hits taken',S(seen));console.log('hits dealt',S(hit));console.log(await q('hunts status'));await q('hunts stop')}
else{let won=false;while(Date.now()-t0<budget&&!won){for(const b of bots){await near(b);if(await hp(b)<9)await q(`effect give ${b.n} instant_health 1 1 true`)}won=a.said(/beat a danger/);await wait(60)}
 console.log((await q('hunts status')).split('\n')[0]);if(!won&&process.env.FINISH){await q(`kill @e[${T}]`)}
 check('hunt won',won,`${Math.round((Date.now()-t0)/1000)} s, deaths ${deaths}`);await wait(900);console.log(a.msgs.slice(-4).join('|'));for(const b of bots){b.msgs=[];b.chat('/hunts');await wait(400);check('shards and danger',b.said(new RegExp(`You have ${D} shard`))&&b.said(new RegExp('beaten: '+'I'.repeat(D)+'\\.')),b.msgs[0])}
 if(process.env.BEANS){for(const b of bots){b.msgs=[];b.chat('/bank');await wait(400);console.log('beans',b.msgs.join('|'))}}check('experience',await num(`data get entity ${a.n} XpTotal`)>=xp0+100*D-5);check('compass gone',!/passed/.test(await q(`execute if items entity ${a.n} container.* compass`)));check('no monsters or drops left',await count(T)==0,await count(T));a.msgs=[];a.chat('/hunts top');await wait(300);check('best crews',a.said(/Danger I/),a.msgs.join('|'))}
await q(`execute in ${dim} run forceload remove all`);console.log(L.fails?L.fails+' FAILED':'ALL PASSED');process.exit()})().catch(e=>{console.log('ERR',e);process.exit(1)})
