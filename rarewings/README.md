# RareWings 1.0.1

A Paper 26.3 plugin with very rare wings that players earn. They are only for show: no flight, no armour, no chest slot.

| Wings | Look | What it takes |
|---|---|---|
| Dragon Wings | the Ender Dragon's own | every boss beaten once, 2 weekly quests |
| Amethyst Wings | glowing purple veins, crystals, sparkles | 15 boss wins, 4 quests |
| Void Wings | a starfield with a purple glow, and a trail from the tips when running or flying | 22 boss wins, 7 quests, 100 km with an elytra |
| Starfall Wings | a glowing nebula with ice crystals and the brightest trail | 35 boss wins, 12 quests, 250 km with an elytra |

Every number is in `config.yml`; `wings reload` applies changes. A weekly quest counts for whoever did at least 1% of it (`quest-share-percent`). Bosses beaten before this plugin was installed count too.

## Commands
- `/wings`: your progress. `/wings wear <wings>`, `/wings off`. `/wings effects` hides trails and sparkles on your own screen
- Ops: `wings try <wings> [player]` (worn for a minute, nothing earned), `wings give <wings> <player>`, `wings take <player>` (stays off until given again), `wings status`, `wings reload`

## Works with
Needs BossNights and CommunityQuests to earn anything. Without them, ops can still give wings.
- With an elytra on, the big wings give way and the elytra takes their colours. The trails stay.
- The wearer is sent a pair of their own (`_own`), which never shows in first person. They see it in F5 from behind, not from the front, and not while they swim. Everyone else sees the normal pair.
- DragonWings: a backpack sits between the wings. Somebody who has the dragon wings from DragonWings keeps them, and can choose a pair they earned with `/wings wear`.
- BedrockModels 1.4.0 shows the wings to Bedrock players. The colours on an elytra are for Java only.
- BeanMenu shows a page for it by itself.

## Install
Put `dist/RareWings-1.0.1.jar` in `plugins/` and restart. Players get a second small resource pack beside any other (240 KB) and see no wings if they refuse it. Undo: with Minecraft stopped, remove the jar. Progress is kept in `plugins/RareWings/data.yml`.

## Building
Java 25 and Maven. `python3 make_pack.py pack dist/RareWings-pack.zip` draws the models and textures. Then put the pack's address and SHA-1 in `src/main/resources/config.yml` and run `mvn package`. Built for the 26.3 pack format, so test it again before a game update.
