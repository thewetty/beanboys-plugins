# TrophyHall

A small Paper 26.3 plugin. Statues of the record holders for most deaths, most diamonds mined and farthest flown, each with a top 3 above it. They update themselves from the game's own statistics. No resource pack.

- `/trophies`: everyone can see the standings
- `/trophies place deaths|diamonds|flown`: ops, while looking at the top of a block
- `/trophies remove`, `/trophies list`, `/trophies reload`: ops
- `/trophies hall build confirm`: ops, puts up a trophy hall from a design file, `plugins/TrophyHall/hall.txt`, with the trophies inside, and protects it through BeanBank. The file is read each time, so a new design needs no restart; without it nothing can be built. It refuses if anything new stands there. `/trophies hall undo confirm` puts the land back exactly as it was, from `land-before-hall.txt` in the plugin's folder: never delete that file.

More trophies can be added in `config.yml`. Build with `mvn package` on Java 25. The built plugin is in `dist/`.
