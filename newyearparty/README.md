# NewYearParty 1.0.0

A countdown, fireworks and a small gift at midnight on New Year's Eve, for Paper 26.3. No resource pack, no other plugin needed.
It finds the next January 1 by itself, so it also works next year.

## What happens
- Chat reminders at 60, 30, 10, 5 and 1 minutes before, and a note for anyone who joins in the last 24 hours.
- A yellow bar with the time for the last 10 minutes, then 10 to 1 in the middle of the screen.
- At midnight: "Happy New Year!", the year in lights, Auld Lang Syne on note blocks, and a minute of fireworks with a finale.
- Everyone sees a clear night sky during the show. The real time and weather stay as they are.
- Gift: a keepsake clock with the player's name, 16 rockets, a cake, and 250 beans if BeanBank is installed.

## Commands
| Command | Who | What |
|---|---|---|
| `/newyear` | everyone | Time left |
| `/newyear rehearse` | ops | The whole show, seen only by you, after 20 seconds. No gifts |
| `/newyear rehearse all` | ops | The same for everyone online. From the console, `newyear rehearse` does this |
| `/newyear stop` | ops | Ends a rehearsal, or the fireworks after midnight |
| `/newyear status`, `/newyear reload` | ops | The plan and the guest count, read config.yml again |

With the BeanMenu plugin, the party has its own page in `/menu`.

## Safety
- Rockets start 12 or more blocks above the highest block and burst in the air. Their damage is cancelled, they touch no blocks,
  sculk sensors don't hear them, and they are never saved with the world. In caves and under the Nether roof there are none.
- Someone in a boss fight gets the countdown in the bar only. DayCounter's new-day popup waits while the countdown is on.
- Gifts: the guest list is saved before anything is handed out, and "has the gift" is saved together with the player's inventory,
  so a crash or restart can't give it twice or lose it. A full inventory or a death only delays it, for up to 30 days.
- If the server is down or empty at midnight, the party starts for the first player within 10 minutes.

Undo: with Minecraft stopped, remove `plugins/NewYearParty-*.jar`.

Build: `mvn package` with Java 25.
