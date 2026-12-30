# ClanMap 1.0.0
Shows the boss and your online clanmates on Xaero's Minimap and World Map (Paper 26.3, no resource pack).
Clans come from BeanBank 1.0.0, the boss from BossNights 1.1.0 or newer (`bossOnMap()`). Either may be missing: that part is just left out.

| Command | Who | What |
|---|---|---|
| `/find` | everyone | Where the boss and your clanmates are |
| `/find boss`, `/find <clanmate>`, `/find off` | everyone, Bedrock too | An arrow and the distance above the hotbar |
| `/find hide`, `/find show` | everyone | Leaves your clan's map and the game's locator bar. Remembered |
| `find reload` | ops, console | Reads config.yml again |

- Only clanmates get each other's positions. Spectators and hidden players are never sent.
- Cave map, Nether cave map and entity radar are off (config.yml), so in the Nether the map is dark under the roof but the icons still show.
- `map-id` in config.yml is made on the first start. Changing it makes everyone's explored map start again.
- Players who already used Xaero's World Map here start a fresh map after the install. The old one is kept in the map's world menu.
- The boss's icon uses the server's own classes. If a later Minecraft version changes them, the log says so and the rest still works.

BeanBoys-Map.mrpack: Minecraft 26.3, Fabric 0.20.1, Fabric API 0.170.0, Xaero's Minimap 26.6.3, Xaero's World Map 1.47.3. It holds links to Modrinth, not the mods.

Undo: with Minecraft stopped, remove `plugins/ClanMap-*.jar`. Keep `plugins/ClanMap`: its `map-id` ties everyone's explored map to the server.
Build: `mvn package` with Java 25.
