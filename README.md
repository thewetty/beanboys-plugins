# DragonWings

A small Paper 26.3 plugin that shows cosmetics on the players named in its config. Nobody can equip them in game, they don't use the chest slot and they don't give flight.

- **Ender Dragon wings** that flap and follow the body while walking, swimming and gliding. If a wearer puts on an elytra, it still works but is hidden, so only the dragon wings show.
- **Teddy bear backpack**, which hides while the wearer has an elytra on.

Files:

- `dist/DragonWings-1.2.0.jar`: the plugin
- `dist/DragonWings-pack.zip`: the resource pack (the back wings use the game's own dragon texture by name; it contains no Mojang artwork)
- `make_pack.py`: rebuilds the pack, for example `python3 make_pack.py pack-src DragonWings-pack.zip` (needs Pillow)

Put the player names, the pack's download URL and its SHA-1 in `plugins/DragonWings/config.yml`.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

Also here: [DayCounter](daycounter/), a new day popup and corner day counter.
