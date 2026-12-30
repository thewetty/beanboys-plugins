# RailwayStations

A small Paper 26.3 plugin. When your minecart pulls in to a station, its name pops up on screen with a two-note chime. No resource pack.

Everyone can use `/station` to list the stations. Ops can also use:

- `/station add <name>`: a station where you stand
- `/station addat <x> <y> <z> <name>`: a station at coordinates in the world you are in. In the console, put `nether`, `overworld` or `end` before the numbers.
- `/station rename <new name>`: renames the station you are standing at
- `/station remove <name>`
- `/station color <color> <name>`
- `/station radius <blocks> <name>`: how far away the name appears (normally 20)
- `/station test <name>`: shows the popup now
- `/station reload`: rereads config.yml and stations.yml

While DayCounter plays its new-day popup, station names appear above the hotbar instead.

Build with `mvn package` on Java 25. The built plugin is in `dist/`.
