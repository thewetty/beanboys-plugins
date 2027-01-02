# BedrockModels 1.4.1

Shows the server's custom models to Bedrock players who join through Geyser. Java players are never sent anything by it.

| Bedrock players now get | Made by |
|---|---|
| Wings and backpacks, on the wearer's back while standing, sneaking, running and swimming | DragonWings |
| Earned wings with their glow, alone or beside a backpack | RareWings |
| Sir Suckalot, THE BEANIS BOY and his car, The Mullet, Giga Blue, Jasper's chest and his loaf, the Hollow King's crown, the hats, every boss's shield, what bosses throw, The BeanBoy, all twelve companions | BossNights 1.2.0 |
| Pedestals and badges | TrophyHall |
| The day in the top left corner, under the coordinates | DayCounter |
| Any other block or item display, one by one, up to 200 | any plugin or datapack, new bosses included |

## Install
Needs Paper 26.3, Java 25 and Geyser-Spigot 2.12.1 build 1280 or newer (tested on 1280 and 1352). Put `BedrockModels-1.4.1.jar` in `plugins/` and restart. Nothing in Geyser's settings changes. The plugin writes its Bedrock pack to `plugins/BedrockModels/` and Geyser offers it to Bedrock players when they join.

Console check after the start: `bedrockmodels status` says `Ready with 60 models.`

Undo: with Minecraft stopped, remove `plugins/BedrockModels-*.jar`. Nothing of it is saved in the world.

## Commands (op or console)
- `/bedrockmodels test all` lines the models up in front of you, for Bedrock players only. `/bedrockmodels test wings` shows one. `/bedrockmodels clear` takes them away.
- `/bedrockmodels status`

`plugins/BedrockModels/config.yml` turns each group off. It needs a restart.

## How it works
Bedrock has no block or item displays, and Geyser leaves them out. The plugin watches the displays that the other plugins make and puts an invisible, unsaved stand-in entity in the same place, which only Bedrock players are sent. Geyser turns that into a custom Bedrock entity (Geyser's custom entity API), and the pack holds its model.

Bosses built from blocks (up to 104 of them) are one entity each on Bedrock, which phones can handle. The ones that move, such as The Mullet, get a few numbers per limb, and the game smooths the movement. They shine as they do on Java, with the block shading drawn on.

Models made for one thing move smoothly by themselves. Everything else uses three general models, "block", "glass" and "item", which take the place, turn, size and picture of a display as numbers.

A few parts use Geyser's inside rather than its promised API: turning, visibility and the day text. If a Geyser update changes those, the log says so once and the rest keeps working.

## Known limits
- Never seen in a real Bedrock game yet. See `bedrock-check-list.md`.
- Backpacks follow DragonWings 1.5.0: they stay on with an elytra.
- A Bedrock player doesn't see the wings or backpack on their own back, in any view: it would swing into first person, and the server can't tell which view they use. Everyone else sees it.
- An elytra with the dragon look or the colours of earned wings is a plain elytra on Bedrock.
- Text displays are Geyser's own work. Items with a Java resource pack look, player heads and blocks that aren't whole cubes are simplified or left out.
- Block colours for the bosses are look-alikes drawn for this plugin. Everything else names the game's own textures. No Mojang artwork is in the jar.

## When BossNights changes a look
Nothing breaks: a look this plugin doesn't know is shown block by block. To give it a proper model again, run `tests/dumplook` (a small plugin) beside the new BossNights on a test server, put its `looks.json` in `data/`, and build. A new moving boss also needs a line in `RIGS` in `build_pack.py`.

## Building
`tools/build_pack.py` makes the pack, `build.sh` the jar. `tests/` holds the simulated players and the measurements against Java.
