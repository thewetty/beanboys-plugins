# LostExplorers 1.0.0

A mystery for a survival server, in chapters of about two weeks, for Paper 26.3. Works on Java and Bedrock, with ordinary blocks and items only: no resource pack.
This page has no spoilers. The story is not in this repository on purpose, so the person who runs the server can play it too.

## What happens
- Players find torn maps while they fish, brush suspicious sand or gravel, open old loot chests or fight monsters. Each map leads to a small ruin in the wild.
- A ruin has a note, one small thing to work out, and a vault that opens once for every player. Nobody can take it away from somebody else.
- A vault gives a page of a lost journal, a keepsake, 3 levels, and beans if BeanBank is installed.
- Three trails open at once and four more after a week. The last place opens for everybody on one evening, the first Saturday at least two weeks after the start.
- No daily tasks, nothing expires, and no gear. People who join late can still find everything.

## Commands
| Command | Who | What |
|---|---|---|
| `/explorers` | everyone | How far you are and what to do next |
| `/explorers journal` | everyone | Read your pages again |
| `/explorers map` | everyone | Get a lost map back |
| `/explorers start confirm` | ops | Looks for eight quiet places, builds the ruins and starts. No places are shown |
| `/explorers status` | ops | Progress, without spoilers |
| `/explorers finale <yyyy-MM-dd HH:mm>` | ops | Another last evening. `now` opens it at once |
| `/explorers pause`, `resume`, `reload` | ops | Stop for a while, go on, read config.yml again |
| `/explorers keepsakes <player>` | ops | Give back lost keepsakes |
| `/explorers undo confirm` | ops | Takes all ruins away and puts the land back. Everybody's pages are forgotten |
| `/explorers spoil confirm` | ops | SPOILER: where the ruins are |

## Care
- Ruins go only on land that exists already, that players spent under 5 minutes around, with nothing that looks built within about 70 blocks. The land is saved block by block first.
- The ruins can't be broken, blown up, flooded or bought.
- A public web map such as BlueMap shows them to anyone who looks closely enough.
- Before you remove the plugin, run `/explorers undo confirm`. Without the plugin the ruins stay, unprotected.
- Settings: `plugins/LostExplorers/config.yml`.
