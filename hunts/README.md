# Hunts 1.0.0

What to do after the elytra, for Paper 26.3. Crews follow a compass to a structure in land nobody has generated, choose a danger level and win shards. Shards take gear past the normal enchantment limit, and higher danger needs that gear. No resource pack, and nothing it does places or breaks a block.

## A hunt
1. Hunter's Compasses turn up while opening old loot chests or fighting monsters (points add up, so nobody is unlucky forever). Each points to an unseen structure in the Overworld, the Nether or the End.
2. Go inside, hold the compass and use it. Choose danger I to V. Beat one level to open the next. III and up need two players.
3. Three waves, then the leader. A red ring announces his heavy hit: leave it or raise a shield. He calls guards twice, and is hard to hurt while they stand.
4. Fallen players keep items and levels and come back, but only as many times as there are players in the crew. One more ends the hunt, and the compass can be used again.
5. Everyone who landed a hit gets shards (as many as the danger level), experience, and beans if BeanBank is installed.

## Gear
`/hunts upgrade` with an item in hand. The first level above normal costs 4 shards, the second 8, the third 16. Weapons go up to three above normal (Sharpness VIII), armor two (Protection VI), others in config.yml.
Only inside hunts, each extra weapon level adds 15% damage and each extra Protection level on a piece takes 4% off. Elsewhere the normal rules apply.
BossNights 1.3.0 or later: everyone who hit a beaten boss gets 2 shards. Anvils keep the extra levels while this plugin is installed.

## Commands
| Command | Who | What |
|---|---|---|
| `/hunts` | everyone | Your shards, highest danger and where your compasses point |
| `/hunts upgrade` | everyone | Upgrade the item in your hand |
| `/hunts compass` | everyone | A lost compass again |
| `/hunts top` | everyone | Fastest crew for each danger |
| `/hunts give <player>` | ops | Give a compass |
| `/hunts shards <player> <number>` | ops | Add shards, or take them with a minus |
| `/hunts danger <player> <highest beaten>` | ops | Open danger levels for someone |
| `/hunts status`, `stop`, `find`, `reload` | ops | What is going on, end all hunts, look for new places now (can freeze the server for seconds), read config.yml again |

## Another dimension or danger level
Add an entry under `places` in config.yml with the dimension's key, its structures and monsters, or a line under `dangers`. Names the server doesn't know are skipped and logged. Tested with a made-up fourth dimension on Paper 26.4.1 build 94 (beta).

## Care
- Looking for structures can hold the server up for seconds, so it happens while nobody is online. With players online, only when a dimension has no place left, and only for kinds that were quick before.
- Shards and danger are saved with the player (`hunts:shards`, `hunts:danger`). Places and best times are in `data.yml`.
- Other plugins: `net.thewetty.hunts.HuntWonEvent` has `getDanger()` and `getCrew()`. Hunt monsters have the tags `hunts_monster` and `beanbank_fair_hunts`.
- To undo, remove the jar with the server stopped. Gear keeps its levels.

Tests: `tests/` has simulated players (mineflayer, bedrock-protocol). Build: `mvn package` with Java 25.
