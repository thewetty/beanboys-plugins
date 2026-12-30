# BossNights 1.0.1

Group boss fights for Paper 26.3 that never damage the world. No resource pack and no other plugin needed.

| Command | Who | What |
|---|---|---|
| `/bossnight start <shadow, jasper, jimmy, suckalot or hollow>` | ops | Starts a fight where you stand, after a 30 second countdown |
| `/bossnight stop` / `status` / `reload` | ops | Ends it / shows it / reads config.yml again |
| `/bossnight companion <boss> <player>` | ops | Gives a companion to someone who missed out |
| `/bosspet [name or off]` | everyone | Chooses the companion that follows you |

From the console, add a player to `start`: `bossnight start shadow <player>`.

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

Build with `mvn package` on Java 25. The built plugin is in `dist/`.
