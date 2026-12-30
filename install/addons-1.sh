#!/usr/bin/env bash
# Installs DragonWings 1.3.0, RailwayStations, TrophyHall and CommunityQuests with one restart.
#   bash addons-1.sh NAME    NAME is the player who gets the Rupert backpack
#   bash addons-1.sh undo    puts the plugins and the DragonWings config back as they were
# Goes on only if nobody is online. Makes and checks a full backup before changing anything.
# Prints ADD-ONS INSTALLED, or NOT INSTALLED with the reason.
P=${PAPER_DIR:-/home/minecraft_server/minecraft/paper}
JAVA_START=${JAVA_START:-"java -Xms6G -Xmx12G -jar paper.jar --nogui"}
PIN=dcea35dc8d60fdb13b75ceaf2646519efef4ec84
WHO=$1
NEW="DragonWings-1.3.0 RailwayStations-1.0.0 TrophyHall-1.0.0 CommunityQuests-1.0.0"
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
  for i in $(seq 120); do [ logs/latest.log -nt "$W/start" ] && grep -q 'Done (' logs/latest.log && return 0; sleep 2; done
  return 1
}

[[ $WHO =~ ^[A-Za-z0-9_.]{2,17}$ ]] || no "add a player name, or undo, at the end of the command"
cd "$P" 2>/dev/null || no "folder $P not found"
tmux has-session -t minecraft 2>/dev/null || no "tmux session 'minecraft' not found"
W=$(mktemp -d)

if [ "$WHO" = undo ]; then
  S=$(ls -d ../BEFORE-ADDONS-* 2>/dev/null | grep -v tar.gz | tail -1)
  [ -f "$S/config.yml" ] && ls "$S"/DragonWings-*.jar >/dev/null 2>&1 || no "nothing to undo"
  stop_server
  mkdir -p "$S/removed"
  for n in $NEW; do [ -e "plugins/$n.jar" ] && mv "plugins/$n.jar" "$S/removed/"; done
  cp "$S"/DragonWings-*.jar plugins/ && cp "$S/config.yml" plugins/DragonWings/config.yml
  start_server && echo "ADD-ONS REMOVED. Stations, trophies and quest progress are still in plugins/." || echo "CHECK NEEDED: send a screenshot"
  exit
fi

# Everything that can go wrong is checked before Minecraft stops.
C=plugins/DragonWings/config.yml
for n in $NEW; do [ -e "plugins/$n.jar" ] && no "$n is already in plugins/"; done
ls plugins/DragonWings-*.jar >/dev/null 2>&1 && [ -f $C ] || no "DragonWings was not found"
[ "$(df --output=avail -BG . | tail -1 | tr -dc 0-9)" -ge 10 ] || no "less than 10 GB free"
REPO=dragonwings
curl -fsIL -o /dev/null "https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN/README.md" 2>/dev/null && REPO=beanboys-plugins
U=https://raw.githubusercontent.com/thewetty/$REPO/$PIN
echo "Downloading from $REPO..."
get() { curl -fsSL -o "$W/$1" "$U/$2/$1" && echo "$3  $W/$1" | "$4" -c --quiet || no "$1 did not download correctly"; }
get DragonWings-1.3.0.jar dist 5cb7d8cf08ec1499b28fa96f640f71fe4a1e0df6802cdfde089491f83bb26ca3 sha256sum
get DragonWings-pack.zip dist 7d29e3d2232329199ab1fe13fb9a0cadda091862 sha1sum
get RailwayStations-1.0.0.jar railwaystations/dist 19fd51f552c87e84906850bc2e7823d0b2e5075ebd9ed45dea00d57ce85ac304 sha256sum
get TrophyHall-1.0.0.jar trophyhall/dist a1b9b1e4779a1ef2d45f4788d4662f8e0ee2d1fa379381d8d92810030f4a2f76 sha256sum
get CommunityQuests-1.0.0.jar communityquests/dist 268581c26e2e4c561a88eaa841f072cb914326183061e5769500aae8a8c3992e sha256sum
grep -q '^backpacks:' $C && no "the DragonWings config already lists backpacks"
sed -e "s|^\( *\)url:.*|\1url: \"$U/dist/DragonWings-pack.zip\"|" -e 's|^\( *\)sha1:.*|\1sha1: "7d29e3d2232329199ab1fe13fb9a0cadda091862"|' $C > "$W/config.yml"
printf '\nbackpacks:\n  rupert_backpack:\n    - "%s"\n' "$WHO" >> "$W/config.yml"
[ "$(grep -cE "$PIN/dist/DragonWings-pack.zip|7d29e3d2232329199ab1fe13fb9a0cadda091862" "$W/config.yml")" = 2 ] || no "the DragonWings config looks different than expected"

stop_server
T=$(date +%F_%H-%M)
B=../BEFORE-ADDONS-$T.tar.gz
echo "Making a full backup and checking it. This takes a few minutes..."
X=(--exclude="$(basename "$P")/plugins/Backuper/Backups")
if ! { tar -C .. "${X[@]}" -czf "$B" "$(basename "$P")" && tar -C .. -dzf "$B"; }; then
  start_server; no "the backup failed, so nothing was changed"
fi
ls -lh "$B" | awk '{print "Backup checked: " $5 " " $NF}'

S=../BEFORE-ADDONS-$T; mkdir "$S"
mv plugins/DragonWings-*.jar "$S"/ && mv $C "$S/config.yml" && cp "$W/config.yml" $C
for n in $NEW; do cp "$W/$n.jar" plugins/; done
OK=yes
start_server || OK=no
for n in $NEW DayCounter-1.1.0; do
  if grep -q "Enabling ${n%-*} v${n#*-}" logs/latest.log; then echo "  on: $n"; else echo "  MISSING: $n"; OK=no; fi
done
grep -E 'Done \(|/ERROR\]' logs/latest.log | tail -8 | cut -c1-160
df -h . | tail -1
[ $OK = yes ] && echo "ADD-ONS INSTALLED" || echo "CHECK NEEDED: send a screenshot"
