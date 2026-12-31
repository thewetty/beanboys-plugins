# BeanBank 1.3.0

Money ("beans"), clans with a shared vault, safe trading, the Bean Market, land plots, homes, clan wars and noble ranks, for Paper 26.3. No resource pack, no other plugin needed.

## Players
| Command | What |
|---|---|
| `/bank` (also `/beans`, `/bal`), `/bank top` | Your money and its history, the richest players |
| `/pay <player> <amount>` | Send money, also to someone who is offline |
| `/trade <player>` | Ask to trade. The other one types it back or clicks the message |
| `/market` (also `/shop`) | The shop. Click something to buy it, click your own items to sell them |
| `/market sell <price>` | Sell the stack in your hand; without a price it opens the price screen |
| `/market mine`, `/market search <word>` | What you are selling (click to take it back), and finding things |
| `/clan create <name>`, `invite`, `join`, `leave`, `list` | Teams. Invitations wait for offline players |
| `/clan deposit <amount>`, `withdraw`, `vault` | The shared vault and who moved what |
| `/cc <message>` | Clan chat |
| Leaders: `/clan kick`, `leader`, `vault leader`, `vault everyone`, `disband` | A disbanded clan's vault is split evenly |

| `/land size <blocks>`, `/land spend <beans>`, `/land corner` (twice), then `/land buy` | Choose land, see its border, buy it |
| `/land show`, `list`, `expand`, `trust`, `untrust`, `clan on\|off`, `giveup` | Look after it |
| `/home set`, `/home`, `/home info` | A paid home on land where you may build, and paid trips back |
| `/exchange <how many>` | Diamonds for beans, one way, with a daily limit |
| `/war challenge`, `accept`, `decline`, `join` | Two clans fight for one plot, if its owner says yes |
| `/donate <amount>`, then `/donate <amount> confirm` | Give beans to the pot for good: your noble rank, and your clan's power |
| `/noble`, `/noble ranks`, `top`, `clans` | Your rank and what is next, all ranks, the biggest donors, the strongest clans |
| `/noble title king` or `queen`, `/noble sparkle on` or `off` | Which titles you want, and the sparks of the two highest ranks |

## Ops and console
`/vault` (the diamonds), `vault info` (the economy), `vault log`, `/vault take <n>`, `/land all`, `/land server <size> <name>` (protect a public place),
`/land allow <player>` (may buy land with things on it), `/land remove` (full refund), `/land bypass`, `/war stop`.
`noble undo <player>` (their last donation goes back to them),
`bank give <player> <amount> [reason]`, `bank take ...`, `bank log <player>`, `bank log clan <name>`,
`/market remove <number>` (ops, in game: the item goes back to its seller), `bank check` (every balance against its history), `bank clanleader <player>`, `bank clanend <clan>`, `bank reload`.

## Other plugins
`bank payout <player or uuid> <amount> <unique id> <reason>` from the console pays each player once per id.

## How money and items stay safe
- Everything is in `plugins/BeanBank/bank.db` (SQLite). Each change is one transaction, on the disk before anyone is told.
  A copy is made each day in `backups/`, 14 are kept. To go back to one: stop Minecraft, replace `bank.db` with it.
- Playing-time and mob money is written once a minute and on leaving, so a crash can lose the last minute of that.
- Items in the trade window never leave the inventory until both accept. The swap saves both players' files, books the trade
  and the money in one transaction, then changes and saves each inventory with a mark in it. After a crash the mark shows
  who still has to get their half, and they get it on joining.
- A stack for sale is in the bank file, not in anyone's inventory. Selling, buying and taking back use the same steps as a trade.
- As in the normal game, a crash can put the world a few minutes behind the players' inventories. Trades don't change that.
- If `bank.db` can't be read, the plugin switches itself off and leaves the file alone.

## The market
Players only sell to each other: there are no fixed prices and no items from nowhere. A price is for the whole stack, there is no fee, and
nothing expires. `market.enabled: false` in config.yml and `bank reload` closes it; `/market mine` still gives items back.
Updating from 1.0.x keeps all money, clans and history: replace the jar and leave the folder. An older config.yml works, with the market on.
To go back to 1.0.1, close the market first and let sellers take their items back; anything left stays in bank.db until 1.1.0 returns.

## Land, homes, diamonds and wars
Settings are in `plugins/BeanBank/land.yml` (`bank reload`). Land reaches from bedrock to the sky, only in the worlds listed there.
- The price per block goes up with all the land a player has: 1 bean for the first 256 blocks, 2 up to 1,024, 3 after that.
- Others can't break, place, open, or hurt animals there. Explosions, pistons, water, fire, sand, dispensers and endermen can't reach in either.
  TNT lit on a plot works on that plot. Visitors may walk, use doors, trade with villagers and ride minecarts.
- Nobody knows who built what before this came. So another player's bed on the land stops a purchase, and so do chests, unless the buyer's own
  bed is there or an op allowed it.
- Going back to 1.1.0 keeps all money and leaves the land in `bank.db`, but nothing is protected until 1.2.0 returns. End a war first (`/war stop`).

## Noble ranks and clan power
Inspired by the nobility and guild donations of Conquer Online. Only beans count, never real money. Settings are in `plugins/BeanBank/noble.yml` (`bank reload`).

| Rank | From | Places | Bonus |
|---|---|---|---|
| King / Queen | 50,000 | 1 | +40% experience from orbs, +2 hearts, +5% speed, safe falls 6 blocks deeper, luck 2, ring of sparks |
| Prince / Princess | 30,000 | 2 | +30%, +2 hearts, +3% speed, 5 blocks, luck 1, ring of sparks |
| Duke / Duchess | 20,000 | 3 | +25%, +1 heart, 4 blocks, luck 1 |
| Earl / Countess | 12,000 | all | +20%, +1 heart, 3 blocks |
| Baron / Baroness | 4,000 | all | +15%, 2 blocks |
| Knight / Lady | 1,000 | all | +10% |

- Everything a player ever gave counts. The top three ranks go to the biggest donors, so somebody can take a place by giving more.
- Donations of clan members also count for the clan: power 1 to 5 at 5,000, 15,000, 35,000, 70,000 and 120,000. Each step is +2% damage
  to monsters and 1,000 more blocks of land for each member. The beans stay with the clan when somebody leaves, and end with the clan.
- Clan power does nothing to players, to the bosses of BossNights, or to mobs with a scoreboard tag that starts with `beanbank_fair`.
  While their clan is in a war, nobles have no extra hearts, speed, luck or safe falls.
- The bonuses are never saved with a player, so nothing stays behind without the plugin.
- Going back to 1.2.1 keeps every donation in `bank.db` for when 1.3.0 returns.

## Build and test
`mvn package` with Java 25. `tests/` needs Node with mineflayer (and bedrock-protocol for `bedrock.js`) and a private test
server. `tests/crash` is a test-only plugin that stops the server in the middle of a trade: never install it.
