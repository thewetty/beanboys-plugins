// Beats all ten bosses with simulated players, finishes two community quests, and checks who gets wings.
// Run from the test folder, which holds lib.js (rcon), jbot.js, bots.js (running) and srv/.
// BossNights: countdown 3, health base 60. CommunityQuests: deepslate 200, harvest 400.
const L = require(process.cwd() + '/lib'); const { wait, check } = L; const fs = require('fs');
const bot = async c => (await fetch('http://127.0.0.1:8097', { method: 'POST', body: c })).text();
let wins = 0;
const log = () => fs.readFileSync('srv/run.log', 'utf8').replace(/\x1b\[[0-9;]*m/g, '');
(async () => {
  wins = (log().match(/(was defeated|was tired out) by/g) || []).length;
  const r = await new L.Rcon().open(); const s = async c => (await r.send(c)).replace(/§./g, '');
  console.log(await bot(`for (const n of ['Eve', 'Finn']) if (!b[n]) b[n] = await join(n); return Object.keys(b)`));
  await s('difficulty easy');
  for (const n of ['Eve', 'Finn']) { await s(`gamemode survival ${n}`); await s(`effect give ${n} resistance infinite 5 true`); await s(`tp ${n} 200 -60 200`); }
  const hit = (n, by) => s(`damage @e[tag=bossnights_boss,limit=1] ${n} minecraft:player_attack by ${by}`);
  // A fight that is called off must not count.
  console.log((await s('bossnight start shadow Eve')).trim()); await wait(4500); console.log((await hit(5, 'Eve')).trim()); await wait(200); await s('bossnight stop'); await wait(300);
  // KINDS="" skips the bosses, for a server where they are already beaten.
  for (const k of (process.env.KINDS ?? 'shadow jasper jimmy suckalot hollow beanis mullet giga conductor clank').split(' ').filter(Boolean)) {
    await s('tp Eve 200 -60 200'); await s('tp Finn 201 -60 200'); await s('bossnight start ' + k + ' Eve'); await wait(3300); let won = false;
    if (k !== 'clank') { await hit(5, 'Finn'); await wait(600); }
    // The last bit of health, so the final blow goes the normal way. Pets are tired out, the others die.
    for (let i = 0; i < 40 && !won; i++) { await s('data merge entity @e[tag=bossnights_boss,limit=1] {Health:0.5f}'); await s('execute at @e[tag=bossnights_boss,limit=1] run tp Eve ^ ^ ^-4'); for (let j = 0; j < 5; j++) await s('damage @e[tag=bossnights_keeper,limit=1] 100 minecraft:player_attack by Eve'); await hit(60, 'Eve'); await wait(600);
      won = (log().match(/(was defeated|was tired out) by/g) || []).length > wins; }
    wins += won; for (let i = 0; i < 60 && !/No boss night/.test(await s('bossnight status')); i++) await wait(200);
    check('beat ' + k, won);
  }
  await wait(300);
  const [eve, finn] = JSON.parse(await bot(`b.Eve.msgs.length = 0; b.Finn.msgs.length = 0; b.Eve.chat('/wings'); b.Finn.chat('/wings'); await wait(500); return [b.Eve.msgs, b.Finn.msgs]`));
  console.log(eve.join('\n')); console.log(finn.join('\n'));
  check('Eve beat all ten', /every boss: 10 of 10/.test(eve.join('|'))); check('Finn is missing Clank', /9 of 10/.test(finn.join('|')) && /Left: Clank/.test(finn.join('|')));
  check('no wings without quests', !/Eve has earned/.test(log()));
  await s('fill 196 -60 206 206 -60 206 deepslate'); await s('clear Eve'); await s('clear Finn'); await s('give Eve netherite_pickaxe'); await s('give Finn netherite_pickaxe');
  await s('tp Eve 199 -60 204'); await s('tp Finn 204 -60 204'); await wait(1600);
  console.log(await bot(`const V = b.Eve.entity.position.constructor;
    for (const [n, xs] of [['Eve', [198, 199, 200]], ['Finn', [204]]]) { await b[n].equip(b[n].inventory.items().find(i => /pickaxe/.test(i.name)), 'hand'); for (const x of xs) await b[n].dig(b[n].blockAt(new V(x, -60, 206))); } return 'dug'`));
  console.log((await s('quest')).slice(0, 400)); await s('quest add 200'); await wait(1300); await s('quest skip'); await s('fill 196 -60 206 206 -60 206 air');
  await s('fill 196 -61 206 206 -61 206 farmland'); await s('fill 196 -60 206 206 -60 206 wheat[age=7]'); await wait(700);
  console.log(await bot(`const V = b.Eve.entity.position.constructor; for (const x of [198, 199, 200, 201, 197]) await b.Eve.dig(b.Eve.blockAt(new V(x, -60, 206))); return 'cut'`));
  console.log((await s('quest')).slice(0, 400)); await s('quest add 400'); await wait(15000);
  check('Eve earned the dragon wings', /Eve has earned the Dragon Wings/.test(log())); check('Finn did not', !/Finn has earned/.test(log()));
  await s('save-all'); console.log('fails', L.fails()); process.exit(0);
})();
