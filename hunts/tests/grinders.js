// Needs: a small test plugin whose command "stubspawn <player> <spawn reason>" makes a zombie, monsters meteor one-in 1, most 1000. Run on a server with no known grinders.
const L=require('./lib'),{wait,check}=L;(async()=>{const r=await new L.Rcon().open();const q=async c=>(await r.send(c)).replace(/§./g,'').trim();await q('whitelist off');await q('hunts reload');await q('treasure grinders forget');await q('gamerule spawn_mobs false');
const N='R'+Date.now()%100000,a=await L.java(N);await q('gamemode survival '+N);await q(`effect give ${N} resistance infinite 4 true`);const snd=[];a._client.on('packet',(d,m)=>{if(/sound/.test(m.name))snd.push(JSON.stringify(d))});
const at=async(x,z)=>{await q(`execute in overworld run forceload add ${x-16} ${z-16} ${x+16} ${z+16}`);await q(`fill ${x-4} 200 ${z-4} ${x+4} 200 ${z+4} stone`);await q(`tp ${N} ${x} 201 ${z}`);await wait(1500)};
const cnt=async()=>{const i=await q(`execute as ${N} run clear @s fire_charge 0`);const g=await q(`execute at ${N} as @e[type=item,distance=..12] run data get entity @s Item.id`);return(+(i.match(/Found (\d+)/)||[0,0])[1])+(g.match(/fire_charge/g)||[]).length};
const mob=async(nbt='',pre)=>{if(/^[A-Z]/.test(nbt))console.log(await q(`stubspawn ${N} ${nbt}`));else await q(`execute at ${N} run summon zombie ~1 ~ ~ {Tags:["zz"],NoAI:1b,IsBaby:0b${nbt}}`);if(pre){await q(pre);await wait(600)}await q(`damage @e[tag=zz,limit=1] 100 player_attack by ${N}`);await wait(150)};
await at(600,600);await q('kill @e[type=!player]');snd.length=0;await mob();await wait(300);check('hunting pays',await cnt()==1);console.log(snd.slice(0,6).map(s=>s.slice(0,160)));check('sound with the drop',snd.length>=2,snd.length);await wait(5100);
await mob('','damage @e[tag=zz,limit=1] 17 fall');check('fall trap: nothing',await cnt()==1);
await wait(5100);await mob('RAID');check('raid: nothing',await cnt()==1);await wait(5100);await mob('TRIAL_SPAWNER');check('trial spawner: nothing',await cnt()==1);
await wait(5100);await mob('NATURAL');check('still hunting: pays',await cnt()==2);await wait(5100);
for(let i=0;i<6;i++)await mob();const k=await cnt();await wait(5100);await mob();check('too many here: nothing more',await cnt()==k,[k,await cnt()]);
check('not yet a grinder',/^0 mob/.test(await q('treasure grinders')));await at(700,600);await wait(3600);await mob();check('100 blocks on: pays again',await cnt()>=1);
await at(600,600);for(let i=0;i<50;i++){await q(`execute at ${N} run summon zombie ~1 ~ ~ {Tags:["zz"],NoAI:1b}`);await q(`damage @e[tag=zz,limit=1] 100 player_attack by ${N}`);await wait(40)}
console.log(await q('treasure grinders'));check('remembered as a grinder',/^1 mob grinder is/.test(await q('treasure grinders')));
console.log(L.fails?L.fails+' FAILED':'ALL PASSED');process.exit()})().catch(e=>{console.log('ERR',e);process.exit(1)})
