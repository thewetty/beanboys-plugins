# BossNights 1.1.0

Group boss fights for Paper 26.3 that never damage the world. No resource pack and no other plugin needed.

| Command | Who | What |
|---|---|---|
| `/bossnight start <shadow, jasper, jimmy, suckalot or hollow>` | ops | Starts a fight where you stand, after a 30 second countdown |
| `/bossnight stop` / `status` / `reload` | ops | Ends a fight or calls off a planned one / shows it / reads config.yml again |
| `/bossnight schedule` | ops | Shows the next planned boss night |
| `/bossnight event [boss or next] [minutes]` | ops | Plans one at a random place in the wild and warns everyone (default 15 minutes ahead) |
| `/bossnight companion <boss> <player>` | ops | Gives a companion to someone who missed out |
| `/bosspet [name or off]` | everyone | Chooses the companion that follows you |

From the console, add a player to `start`: `bossnight start shadow <player>`.

## Planned boss nights

Fridays and Saturdays at 8 PM Eastern by default, a different boss each time. Everyone is told where 15, 5 and 1 minutes before.
The place is a random open spot 400 to 2500 blocks from the spawn of the world, only in land that already exists, away from
anything players built or lived near, and away from water. The boss waits for 2 players to arrive (1 after 3 minutes) and goes
home if nobody comes within 15 minutes. With fewer than 2 players online it is skipped, and that boss keeps its turn.
Everything is under `schedule` in config.yml. An older config.yml gets these settings added by itself, and Shadow turns black.

Other plugins can read where the boss is with `BossNightsPlugin.bossOnMap()`.

If the BeanBank plugin is installed, every fighter is also paid (amounts in config.yml).

Every fighter who lands a hit gets a trophy, 500 experience, one of two books, 2 potions, and the boss's companion for good.

| Boss | Books | Potion | Companion |
|---|---|---|---|
| Giant Shadow | Sharpness VI or Unbreaking IV | Bottled Zoomies: Speed III, Jump Boost II, 8 min | Mini Shadow |
| Giant Jasper | Feather Falling V or Protection V | Nine Lives: Regeneration III 1 min, Absorption IV and Resistance I 5 min | Mini Jasper |
| Giant Jimmy | Looting IV or Swift Sneak IV | Jimmy's Secret Stash: Strength III 5 min, Night Vision 15 min | Mini Jimmy |
| Sir Suckalot | Efficiency VI or Fortune IV | Turbo Mode: Haste III, Speed II, 10 min | Mini Suckalot |
| The Hollow King | Power VI or Smite VI | King's Last Breath: Strength III, Resistance II, Fire Resistance, 8 min | Hollow Shards |

Anvils normally cut enchantments back to the usual limit. The plugin puts the one extra level back, so if it is removed,
gear keeps its level but the next anvil use lowers it.

Build: `mvn package` with Java 25.
