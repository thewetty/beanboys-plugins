# TrophyHall

A small Paper 26.3 plugin. Statues of the record holders for most deaths, most diamonds mined and farthest flown, each with a top 3 above it. They update themselves from the game's own statistics. No resource pack.

- `/trophies`: everyone can see the standings
- `/trophies place deaths|diamonds|flown`: ops, while looking at the top of a block
- `/trophies remove`, `/trophies list`, `/trophies reload`: ops
- `/trophies hall build confirm`: ops, puts up a small trophy hall on the hill north of the spawn bridge (`src/main/resources/hall.txt` holds every block), with the three trophies inside, and protects it through BeanBank. It refuses if anything new stands there. `/trophies hall undo confirm` puts the land back exactly as it was, from `land-before-hall.txt` in the plugin's folder: never delete that file.

More trophies can be added in `config.yml`. Build with `mvn package` on Java 25. The built plugin is in `dist/`.
