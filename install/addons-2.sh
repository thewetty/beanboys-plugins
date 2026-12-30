#!/usr/bin/env bash
# Installs DragonWings 1.4.0 (beer cooler and join messages) and BlueMap 5.31 with one restart.
#   bash addons-2.sh NAME    NAME is the player who gets the beer cooler
#   bash addons-2.sh undo    puts the plugins and the DragonWings config back as they were
# Goes on only if nobody is online. Makes and checks a full backup before changing anything.
# BlueMap downloads block textures from Mojang, which accepts the Mojang EULA.
# Prints ADD-ONS INSTALLED, or NOT INSTALLED with the reason.
P=${PAPER_DIR:-/home/minecraft_server/minecraft/paper}
JAVA_START=${JAVA_START:-"java -Xms6G -Xmx12G -jar paper.jar --nogui"}
PIN=1b32b12abc96db9119e146438a0fe199b01b1d65
WHO=$1
NEW="DragonWings-1.4.0 bluemap-5.31-paper"
no() { echo "NOT INSTALLED: $1"; exit 1; }
running() { pgrep -x java >/dev/null; }

stop_server() {
  running || return 0
  L=$(wc -l < logs/latest.log); N=$(stat -c %i logs/latest.log)
  tmux send-keys -t minecraft 'list' Enter; sleep 3
  { [ "$(stat -c %i logs/latest.log)" != "$N" ] || [ "$(wc -l < logs/latest.log)" -lt "$L" ]; } && L=0  # the log starts afresh at midnight UTC
  tail -n +"$((L+1))" logs/latest.log | grep 'There are .* players online' | tail -1 | grep -q 'There are 0 of' || no "someone is online, or the server did not answer"
  echo "Nobody is online. Stopping Minecraft..."
  tmux send-keys -t minecraft 'stop' Enter
  for i in $(seq 120); do running || return 0; sleep 1; done
  no "Minecraft is still stopping; do not force it"
}
start_server() {
  echo "Starting Minecraft..."
  touch "$W/start"; sleep 1
  tmux send-keys -t minecraft "cd $P && $JAVA_START" Enter
  for i in $(seq 120); do [ logs/latest.log -nt "$W/start" ] && grep -q '\]: Done (' logs/latest.log && return 0; sleep 2; done
  return 1
}

[[ $WHO =~ ^[A-Za-z0-9_.]{2,17}$ ]] || no "add a player name, or undo, at the end of the command"
cd "$P" 2>/dev/null || no "folder $P not found"
tmux has-session -t minecraft 2>/dev/null || no "tmux session 'minecraft' not found"
W=$(mktemp -d)

if [ "$WHO" = undo ]; then
  S=$(ls -d ../BEFORE-ADDONS2-* 2>/dev/null | grep -v tar.gz | tail -1)
  [ -f "$S/config.yml" ] && ls "$S"/DragonWings-*.jar >/dev/null 2>&1 || no "nothing to undo"
  stop_server
  mkdir -p "$S/removed"
  for n in $NEW; do [ -e "plugins/$n.jar" ] && mv "plugins/$n.jar" "$S/removed/"; done
  cp "$S"/DragonWings-*.jar plugins/ && cp "$S/config.yml" plugins/DragonWings/config.yml
  [ -d plugins/BlueMap ] && mv plugins/BlueMap "$S/removed/"
  [ -d bluemap ] && mv bluemap "$S/removed/"
  start_server && echo "ADD-ONS REMOVED. " || echo "CHECK NEEDED: send a screenshot"
  exit
fi

# Everything that can go wrong is checked before Minecraft stops.
C=plugins/DragonWings/config.yml
for n in $NEW; do [ -e "plugins/$n.jar" ] && no "$n is already in plugins/"; done
ls plugins/DragonWings-*.jar >/dev/null 2>&1 && [ -f $C ] || no "DragonWings was not found"
[ "$(df --output=avail -BG . | tail -1 | tr -dc 0-9)" -ge 20 ] || no "less than 20 GB free"
ls plugins/ | grep -qi '^bluemap' && no "BlueMap files are already in plugins/"
[ -e bluemap ] && no "a bluemap folder already exists"
ss -ltn | grep -q ':8100 ' && no "port 8100 is already in use"
REPO=dragonwings
curl -fsIL -o /dev/null "https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN/README.md" 2>/dev/null && REPO=beanboys-plugins
U=https://raw.githubusercontent.com/thewetty/$REPO/$PIN
echo "Downloading from $REPO..."
get() { curl -fsSL -o "$W/$1" "$U/$2/$1" && echo "$3  $W/$1" | "$4" -c --quiet || no "$1 did not download correctly"; }
get DragonWings-1.4.0.jar dist 24489789e139a6064e9a2987c146baddca57b853908a73f5322939173c9bd7d6 sha256sum
get DragonWings-pack.zip dist ff59929674e06fed7f12ca161ad302e955b54f9e sha1sum
BM=https://github.com/BlueMap-Minecraft/BlueMap/releases/download/v5.31/bluemap-5.31-paper.jar
curl -fsSL -o "$W/bluemap-5.31-paper.jar" $BM && echo "161b6001aa746a047bc42f4938c7f54d55bec43f380114002a6ce46522e8cc9a  $W/bluemap-5.31-paper.jar" | sha256sum -c --quiet || no "BlueMap did not download correctly"
[ "$(grep -c . $C)" -gt 5 ] && tail -3 $C | tr -d '\r' | head -2 | paste -sd'|' | grep -qx 'backpacks:|  rupert_backpack:' || no "the DragonWings config looks different than expected"
sed -e "s|^\( *\)url:.*|\1url: \"$U/dist/DragonWings-pack.zip\"|" -e 's|^\( *\)sha1:.*|\1sha1: "ff59929674e06fed7f12ca161ad302e955b54f9e"|' $C > "$W/config.yml"
printf '  beer_cooler:\n    - "%s"\n' "$WHO" >> "$W/config.yml"
cat >> "$W/config.yml" <<GAG
join-gags:
  beer:
    players:
      - "$WHO"
    messages:
      - "<gold><bold><player></bold> stumbles in carrying <number> Coors Lights. <gray>None of them are for you."
      - "<gold><bold><player></bold> has joined. <gray>So have <number> Coors Lights."
      - "<gold>The Coors Light supply just dropped by <number>. <gray>Welcome back, <player>."
      - "<gold><bold><player></bold> is on Coors Light number <number>. <gray>Please do not let him near the railway."
    sounds: [entity.generic.drink, entity.generic.drink, entity.generic.drink, entity.player.burp]
GAG
[ "$(grep -cE "$PIN/dist/DragonWings-pack.zip|ff59929674e06fed7f12ca161ad302e955b54f9e" "$W/config.yml")" = 2 ] || no "the DragonWings config looks different than expected"

stop_server
T=$(date +%F_%H-%M)
B=../BEFORE-ADDONS2-$T.tar.gz
echo "Making a full backup and checking it. This takes a few minutes..."
X=(--exclude="$(basename "$P")/plugins/Backuper/Backups")
if ! { tar -C .. "${X[@]}" -czf "$B" "$(basename "$P")" && tar -C .. -dzf "$B"; }; then
  start_server; no "the backup failed, so nothing was changed"
fi
ls -lh "$B" | awk '{print "Backup checked: " $5 " " $NF}'

S=../BEFORE-ADDONS2-$T; mkdir "$S"
mv plugins/DragonWings-*.jar "$S"/ && mv $C "$S/config.yml" && cp "$W/config.yml" $C
for n in $NEW; do cp "$W/$n.jar" plugins/; done
mkdir -p plugins/BlueMap
printf '%s\n' 'accept-download: true' '# One drawing thread, because this PC is shared' 'render-thread-count: 1' > plugins/BlueMap/core.conf
printf '%s\n' '# Stop drawing while this many players are online' 'player-render-limit: 1' > plugins/BlueMap/plugin.conf
OK=yes
start_server || OK=no
for n in DragonWings-1.4.0 BlueMap-5.31 RailwayStations-1.0.0 TrophyHall-1.0.0 CommunityQuests-1.0.0 DayCounter-1.1.0; do
  if grep -q "Enabling ${n%-*} v${n#*-}" logs/latest.log; then echo "  on: $n"; else echo "  MISSING: $n"; OK=no; fi
done
MAP=no
for i in $(seq 45); do curl -fs --noproxy 127.0.0.1 -o /dev/null http://127.0.0.1:8100/ && MAP=yes && break; sleep 2; done
[ $MAP = yes ] && echo "  on: map website, port 8100" || { echo "  MISSING: map website"; OK=no; }
grep -E '\]: Done \(|/ERROR\]' logs/latest.log | tail -8 | cut -c1-160
df -h . | tail -1
[ $OK = yes ] && echo "ADD-ONS INSTALLED" || echo "CHECK NEEDED: send a screenshot"
