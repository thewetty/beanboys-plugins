# BossNights 1.4.0

Group boss fights for Paper 26.3 that never damage the world. No resource pack and no other plugin needed.

| Command | Who | What |
|---|---|---|
| `/bossnight start <boss>` | ops | Starts a fight where you stand, after a 30 second countdown |
| `/bossnight stop` / `status` / `reload` | ops | Ends a fight or calls off a planned one / shows it / reads config.yml again |
| `/bossnight schedule` | ops | Shows the next planned boss night |
| `/bossnight event [boss or next] [minutes]` | ops | Plans one at a random place in the wild and warns everyone (default 15 minutes ahead) |
| `/bossnight companion <boss> <player>` | ops | Gives a companion to someone who missed out |
| `/bosspet [name or off]` | everyone | Chooses the companion that follows you |
| `/bosslore [boss]` | everyone | Rupert's notes: who the boss is and how to beat him |
| `/beanboy [levels or beans]` | everyone | Calls The BeanBoy to help in a running boss fight |

From the console, add a player to `start`: `bossnight start shadow <player>`.

## The ten bosses

Until a boss's puzzle is solved, hits count for about a third (`guarded-damage`). Solving it opens him up for about 8 seconds,
and then hits count 1.5 times (`open-damage`). The line above the hotbar always says what to do.

| Boss | id | Puzzle |
|---|---|---|
| Giant Shadow | `shadow` | Hit the glowing ball far away from him |
| Giant Jasper | `jasper` | Catch the falling glasses, or pet him awake when he turns into a loaf |
| Giant Jimmy | `jimmy` | Find the real one: he drops crumbs |
| Sir Suckalot | `suckalot` | Lead the dust bunnies into his mouth |
| The Hollow King | `hollow` | Stand in the light before the dark falls |
| THE BEANIS BOY | `beanis` | Get a haystack between you and his car |
| The Mullet | `mullet` | Do the dance moves he calls |
| Giga Blue | `giga` | Hide behind a rock when he stares |
| The Midnight Conductor | `conductor` | Get to the platform he calls |
| Clank | `clank` | Get behind him and hit the key |

Two spares also work with `/bossnight start` and in the schedule: `hush` (sneak while he listens) and `weepington` (hit her fireballs back).

`names` in config.yml gives a boss another name on your server, for example `mullet: "The Party Guy"`. `/bossnight reload` applies it.

## The BeanBoy

He isn't a boss. During a fight a player calls him for 15 levels or 150 beans (BeanBank). He stays for 60 seconds, hits the boss a
little, distracts him and gives players near him Regeneration and Speed. Once per fight. He never lands the last blow, nothing can
hurt him, and nobody pays when he can't come. Everything is under `beanboy` in config.yml.

## Planned boss nights

Fridays and Saturdays at 8 PM Eastern by default, a different boss each time. Everyone is told where 15, 5 and 1 minutes before.
From then on a bar at the top of everyone's screen counts down and shows the way. At the place it says "<Boss> will spawn here in 4:32", or how many
players are still missing, and a purple ring marks the ground (`schedule.countdown`).
The place is a random open spot 400 to 2500 blocks from the spawn of the world, only in land that already exists, away from
anything players built or lived near, and away from water. The boss waits for 2 players to arrive (1 after 3 minutes) and goes
home if nobody comes within 15 minutes. With fewer than 2 players online it is skipped, and that boss keeps its turn.
Everything is under `schedule` in config.yml. An older config.yml gets these settings and the new bosses by itself. Settings missing from it use the values in this version.

## Night

Night falls when the boss appears and lasts until the fight is over, however it ends. Only players within 128 blocks see it (four times
`arena-radius`). The world's own time goes on, so days, beds, crops and players elsewhere are not affected. `night-sky: false` switches it off.

## For other plugins

- `BossNightsPlugin.bossOnMap()`: where the boss is.
- `net.thewetty.bossnights.BossBeatenEvent`: called after a win, with `getBoss()`, `getFighters()` and `getLastHitter()`.
- The text `bossnights:beaten` in a player's persistent data: the ids of every boss the player helped to beat, with commas between them.
  `bossnights:companions` holds only the companions they own.

If the BeanBank plugin is installed, every fighter is also paid (amounts in config.yml).

## Prizes

The prizes of a boss are shared out, and the chat says who won the big ones:

| Prize | Who gets it |
|---|---|
| The companion, for good | Whoever lands the last hit. If they own it already, it goes to a random fighter who doesn't |
| The book, one per boss | An even draw between the other fighters who did at least 5% of the damage |
| 1 potion | Everyone else who hit the boss |
| Trophy, 500 experience, BeanBank money | Everyone who hit the boss |

Nobody wins both the book and the companion unless no one else qualifies, for example in a fight alone. If the last hitter gave the
companion away, they are in the draw for the book. What a fighter who logged out wins is left where the boss fell.
`reward.split: false` in config.yml gives everyone a book, 2 potions and the companion, as before version 1.3.0.
`reward.book-needs-share` sets the 5%.

| Boss | Books | Potion | Companion |
|---|---|---|---|
| Giant Shadow | Sharpness VI or Unbreaking IV | Bottled Zoomies: Speed III, Jump Boost II, 8 min | Mini Shadow |
| Giant Jasper | Feather Falling V or Protection V | Nine Lives: Regeneration III 1 min, Absorption IV and Resistance I 5 min | Mini Jasper |
| Giant Jimmy | Looting IV or Swift Sneak IV | Jimmy's Secret Stash: Strength III 5 min, Night Vision 15 min | Mini Jimmy |
| Sir Suckalot | Efficiency VI or Fortune IV | Turbo Mode: Haste III, Speed II, 10 min | Mini Suckalot |
| The Hollow King | Power VI or Smite VI | King's Last Breath: Strength III, Resistance II, Fire Resistance, 8 min | Hollow Shards |
| THE BEANIS BOY | Fire Aspect III or Knockback III | Roadside Snack: Health Boost III, Jump Boost III 8 min, Regeneration II 1 min | Mini Bean |
| The Mullet | Sweeping Edge IV or Luck of the Sea IV | Neon Cola: Speed III, Haste III, Jump Boost II, 8 min | Mini Mullet |
| Giga Blue | Projectile Protection V or Impaling VI | Pure Blue: Health Boost IV, Resistance II 8 min, Water Breathing 15 min | Micro Blue |
| The Midnight Conductor | Soul Speed IV or Quick Charge IV | Express Ticket: Speed IV, Haste II, 5 min | Mini Conductor |
| Clank | Thorns IV or Blast Protection V | Machine Oil: Resistance II, Strength II 8 min, Absorption III 5 min | Mini Clank |

Anvils normally cut enchantments back to the usual limit. The plugin puts the one extra level back, so if it is removed,
gear keeps its level but the next anvil use lowers it.

Build: `mvn package` with Java 25.
