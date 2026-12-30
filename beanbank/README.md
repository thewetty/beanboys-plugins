# BeanBank 1.0.0

Money ("beans"), clans with a shared vault, and safe trading, for Paper 26.3. No resource pack, no other plugin needed.

## Players
| Command | What |
|---|---|
| `/bank` (also `/beans`, `/bal`), `/bank top` | Your money and its history, the richest players |
| `/pay <player> <amount>` | Send money, also to someone who is offline |
| `/trade <player>` | Ask to trade. The other one types it back or clicks the message |
| `/clan create <name>`, `invite`, `join`, `leave`, `list` | Teams. Invitations wait for offline players |
| `/clan deposit <amount>`, `withdraw`, `vault` | The shared vault and who moved what |
| `/cc <message>` | Clan chat |
| Leaders: `/clan kick`, `leader`, `vault leader`, `vault everyone`, `disband` | A disbanded clan's vault is split evenly |

## Ops and console
`bank give <player> <amount> [reason]`, `bank take ...`, `bank log <player>`, `bank log clan <name>`,
`bank check` (every balance against its history), `bank clanleader <player>`, `bank clanend <clan>`, `bank reload`.

## Other plugins
`bank payout <player or uuid> <amount> <unique id> <reason>` from the console pays each player once per id.

## How money and items stay safe
- Everything is in `plugins/BeanBank/bank.db` (SQLite). Each change is one transaction, on the disk before anyone is told.
  A copy is made each day in `backups/`, 14 are kept. To go back to one: stop Minecraft, replace `bank.db` with it.
- Playing-time and mob money is written once a minute and on leaving, so a crash can lose the last minute of that.
- Items in the trade window never leave the inventory until both accept. The swap saves both players' files, books the trade
  and the money in one transaction, then changes and saves each inventory with a mark in it. After a crash the mark shows
  who still has to get their half, and they get it on joining.
- As in the normal game, a crash can put the world a few minutes behind the players' inventories. Trades don't change that.
- If `bank.db` can't be read, the plugin switches itself off and leaves the file alone.

Build with `mvn package` on Java 25. The built plugin is in `dist/`.
