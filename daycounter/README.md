# DayCounter

A small Paper 26.3 plugin. Each new day a popup types out the day number with key clicks, and a small `Day N` stays in the top left corner.

- `dist/DayCounter-1.1.0.jar`: the plugin
- `dist/DayCounter-pack.zip`: the resource pack for the corner counter. It includes the game's text shader with a few added lines that move the counter's text. The popup works without the pack.
- `make_pack.py`: rebuilds the pack, for example `python3 make_pack.py unpacked-client-folder DayCounter-pack.zip` (needs Pillow)

Put the pack's download URL and SHA-1 in `plugins/DayCounter/config.yml`. Players hide or show their own counter with `/daycounter`. In the console, `daycounter test` plays the popup and `daycounter reload` rereads the config.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.
