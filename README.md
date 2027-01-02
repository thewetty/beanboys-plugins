# Beanboys Plugins

Small custom Paper 26.3 plugins for the Beanboys Minecraft server. Each one works on its own.

- [DragonWings](#dragonwings): cosmetics worn on the back (this folder)
- [DayCounter](daycounter/): new day popup and corner day counter
- [RailwayStations](railwaystations/): station names that pop up when a minecart pulls in
- [TrophyHall](trophyhall/): statues of the record holders
- [CommunityQuests](communityquests/): a weekly goal for the whole server
- [BossNights](bossnights/): group boss fights that never damage the world
- [BeanBank](beanbank/): in-game money, clans with a shared vault, safe trading, a market, land plots, homes, clan wars and noble ranks
- [ClanMap](clanmap/): the boss and your clanmates on Xaero's maps, and `/find` for everyone
- [BedrockModels](bedrockmodels/): shows the custom models to Bedrock players who join through Geyser
- [BeanBrew](beanbrew/): a cooler with a cold drink for beans, and juice for whoever is on its block list
- [BeanMenu](beanmenu/): one menu and guidebook for all of it, on Java and Bedrock
- [NewYearParty](newyearparty/): countdown, harmless fireworks and a gift at midnight on New Year's Eve
- [RareWings](rarewings/): glowing wings that take every boss and a lot of quests to earn
- [Hunts](hunts/): crews take on unseen structures at five danger levels, and win shards for gear beyond the normal limit; meteors, dragonballs and squamas
- [LostExplorers](lostexplorers/): torn maps, ruins and a story to solve together. The story is left out of the source so nobody is spoiled

## DragonWings

A small Paper 26.3 plugin that shows cosmetics on the players named in its config. Nobody can equip them in game, they don't use the chest slot and they don't give flight.

- **Ender Dragon wings** that flap. When a wearer puts on an elytra, the back wings give way and the elytra itself takes on a dragon look.
- **Teddy bear backpack**, which stays on with an elytra: it rests on the folded wings, and lies on the wearer's back in flight. While you glide or swim, your own backpack or wings are hidden from your own screen because they would cover the view; `hide-own-while-gliding: false` in the config changes that.
- **Rupert the robot backpack** and **beer cooler backpack**, which do the same. Any other backpack model in the pack can be given to players under `backpacks` in the config.
- **Join gags**: a random chat line and sounds when a chosen player joins.

Files:

- `dist/DragonWings-1.6.1.jar`: the plugin
- `dist/DragonWings-pack.zip`: the resource pack (the back wings use the game's own dragon texture by name; it contains no Mojang artwork)
- `own_view.py`: makes `<name>_own`, the version of each backpack and wing that only its wearer is sent. A turn shows on your screen before they can follow, so that version has no face you could see from your own eyes. In F5 it looks the same from behind; from the front your own wings don't show. Used by RareWings too.
- `make_pack.py`: rebuilds the pack, for example `python3 make_pack.py pack-src DragonWings-pack.zip` (needs Pillow)

Another plugin can put the metadata key `rarewings_on` on a player to make the dragon wings (not a backpack) step aside for wings of its own.

Put the player names, the pack's download URL and its SHA-1 in `plugins/DragonWings/config.yml`.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
