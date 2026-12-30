# BeanBrew 1.0.0

A cooler that sells a cold drink for BeanBank money (Paper 26.3, needs BeanBank 1.0.1 or newer). Works for Java and, through Geyser, Bedrock.

- `/cooler` opens it. One 15, a six-pack 80, a 30 rack 375 beans.
- Each can lasts 2.5 minutes of play and they add up: speed, haste, jump boost, then extra hearts (at most every 5 minutes). All at the lowest level.
- From the 5th at once the good effects stop: slow legs, wobbly view, hiccups with little hops, "*hic*" in chat. At 7 the cooler cuts you off.
- It wears off one can at a time. Milk or dying ends it at once; leaving the server does not. Drinking next to a friend lasts a bit longer.
- Players on the block list are sold apple juice instead. Any can that reaches them, from anywhere, turns into the same number of juices, and
  whatever they drink counts as juice. Juice has the same good effects, never the bad ones, and stays juice for everyone.
- **The cooler is closed for everyone until `blocked.yml` names at least one player**, also when that file is lost or damaged.

## Setup
| Console or op | |
|---|---|
| `brew block <player> [day]` | Juice for them until that day, such as 2032-01-01 (New York time), or for good. The block ends by itself |
| `brew unblock <player>` | Off the list. Taking off the last one closes the cooler |
| `brew name <name>` | What the drink is called. Do this before the first sale: old cans keep their name and don't stack with new ones |
| `brew`, `brew give <player> [n]`, `brew sober <player>`, `brew reload` | Status and list, free drinks, sober up, read the files again |

Prices, time, limits and all the jokes are in `config.yml`. `resource-pack.url` and `sha1` point to `BeanBrew-pack.zip`, which shows the can and the
juice box in Java. Without it, and on Bedrock, both look like a potion bottle with the right name. The pack changes only `items/potion.json`,
and every other potion looks as before. BeanMenu shows a page for the cooler by itself.

## Good to know
- Money is taken with BeanBank's `bank take`, then the player is saved at once. A crash in the few milliseconds between can lose that one purchase. It can't copy beans or cans.
- Undo: with Minecraft stopped, remove `plugins/BeanBrew-*.jar`. Leftover cans become plain potions without effects.

## Build and test
`mvn package` with Java 25, `python3 pack/make_pack.py BeanBrew-pack.zip` (needs Pillow). The built plugin and pack are in `dist/`.
