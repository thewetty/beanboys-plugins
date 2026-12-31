# BeanMenu 1.1.0

One menu and guidebook for everything on the server, for Java and Bedrock (Paper 26.3). No resource pack. Every other plugin is optional:
parts that belong to a missing plugin, or buttons whose command does not exist, are left out.

| How | Who | What |
|---|---|---|
| G, or the button on the pause screen | Java 26.3 | The menu |
| `/menu`, `/guide`, `/menu <part>` | everyone | The menu, or one page of it |
| `/menu book` | everyone | A book that opens the menu, handy on phones and consoles |
| `/menu tools` | ops | Server tools: the op commands as buttons |
| `menu reload`, `menu for <player> [part]` | ops, console | Reads the settings again, opens it for somebody |

- Java players get the game's own dialog screens. Bedrock players get Bedrock forms with pictures, through Geyser. Older Java versions get
  a chest screen, made by ViaBackwards.
- A button never does more than the player could do by typing the command. The other plugin still checks everything.
- `config.yml`: `title`, `news` (lines on top), `guide-reminder` (minutes between reminders for players who never opened the guidebook, 10, 0 is off), `hide` (parts to leave out).
- The G menu is made when the server starts, so a new title or part shows there after the next restart. `/menu` shows it at once.

## New in 1.1.0
Players are pointed to the guidebook when they join and every 10 minutes, until they open it (its contents, any page, or a "How it works").
Pressing G alone does not count, because the game does not tell the server. 1.0.0 stopped after three joins. Players from before 1.1.0
are reminded too, until they open it once. Settings from 1.0.0 are kept, `join-tips` becomes `guide-reminder`.

## Adding a page from another plugin
Put a file named `beanmenu.yml` in that plugin's jar (`src/main/resources`). BeanMenu finds it by itself, no code needed.
Every word is explained at the top of `src/main/resources/menu.yml`, which has plenty of examples.

```yaml
sections:
  auction:                      # the page's id: /menu auction. An id from our own menu.yml replaces that page.
    order: 47                   # Bean Market is 45, Clan is 50
    name: Auction
    icon: bundle                # item texture in Java, then in Bedrock if it has another name there
    tip: Buy and sell for beans
    live: auction list          # optional: the answer of this command is shown on the page
    guide:                      # optional: the page in the guidebook
      - "Put something up for sale and get the beans even while you are away."
    buttons:
      - {label: "Open the auction", icon: "emerald", run: "auction"}
      - {label: "Sell what I hold", icon: "gold_ingot", tip: "Hold it in your hand", show: "auction sell {number:For how many beans?}"}
    tools-permission: beanauction.admin
    tools:
      - {label: "Reload settings", icon: "comparator", show: "auction reload"}
```
`show` keeps the menu open and shows the command's answer. Use it for commands that only answer in chat, and that are declared in `plugin.yml`.
Use `run` when the command opens a window, starts something with the player, or must keep the player for later.

## Undo
With Minecraft stopped, remove `plugins/BeanMenu-*.jar`. Nothing is left in the world. A menu book left in an inventory does nothing then.

## Build and test
Save Geyser-Spigot.jar (modrinth.com/plugin/geyser) as `lib/geyser.jar`, then `mvn package` with Java 25. `tests/` drives simulated players
on a private test server.
