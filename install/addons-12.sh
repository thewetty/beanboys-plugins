#!/usr/bin/env bash
# Everything that was still waiting, with one restart. Takes the place of addons-8.sh to addons-11.sh,
# and also works if any of those was already run:
#   BossNights 1.3.0 (loot shared between the fighters), BeanBank 1.3.0 (noble ranks and clan power),
#   Hunts 1.0.0 (hunts in unseen places), RareWings 1.0.0 (wings that players earn), DragonWings 1.5.0,
#   BedrockModels 1.4.0 and TrophyHall 1.2.0 (ready for a trophy hall; installing it builds nothing).
#   bash addons-12.sh         installs it
#   bash addons-12.sh undo    puts back exactly the plugins that were there before
# Never deletes saved data: everything in the plugins' own folders stays, also after an undo.
# Goes on only if nobody is online. Makes and checks a full backup before changing anything.
# Prints ADD-ONS INSTALLED, or NOT INSTALLED with the reason.
P=${PAPER_DIR:-/home/minecraft_server/minecraft/paper}
JAVA_START=${JAVA_START:-"java -Xms6G -Xmx12G -jar paper.jar --nogui"}
PIN=fa257c5447809fad770436cee136080346743b0d
U=${ADDONS_URL:-https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN}
# plugin-version, folder in the repository, SHA-256
WANT="
DragonWings-1.5.0     dist                 263def051c3d5fe770b7ed89357851b638b6afbe6dd36605e1cb3b9c697ae98a
BedrockModels-1.4.0   bedrockmodels/dist   e5a61a137b3e7ff2e977559fcc04dfb6a47a8ddc9ae9e4b4b8bfdd3909e271b5
RareWings-1.0.0       rarewings/dist       06ead784140a67588796136e83cf4bd0ea8d5491ba1df1ab71d87462ba8da580
BeanBank-1.3.0        beanbank/dist        4653e1642081b2466fd07df0631da97dfad4b1ad6770d8122fc1eeb346024676
BossNights-1.3.0      bossnights/dist      83b684d3c69bad11b40e08827ea0029adb42497878377d8c37e03c99f6d09710
Hunts-1.0.0           hunts/dist           1b22ca1bee08422e62e327c38f358e0258bb86039920d83cc4949fc62c97949f
TrophyHall-1.2.0      trophyhall/dist      a29941b88b0a26ce14b2ff66541e48a25d8ac3d6b1199d70c4d26476d6d3cd65
"
LIVE="BeanMenu LostExplorers CommunityQuests ClanMap NewYearParty BeanBrew BlueMap RailwayStations DayCounter"
no() { echo "NOT INSTALLED: $1"; exit 1; }
running() { pgrep -x java >/dev/null; }
jars() { ls plugins | grep -E "^$1-[0-9].*\.jar$"; }  # every installed version of a plugin

stop_server() {
  running || return 0
  L=$(wc -l < logs/latest.log); N=$(stat -c %i logs/latest.log)
  tmux send-keys -t minecraft 'list' Enter; A=
  for i in $(seq 30); do  # the server can be busy for some seconds
    sleep 1
    { [ "$(stat -c %i logs/latest.log)" != "$N" ] || [ "$(wc -l < logs/latest.log)" -lt "$L" ]; } && L=0  # the log starts afresh at midnight UTC
    A=$(tail -n +"$((L+1))" logs/latest.log | grep 'There are .* players online' | tail -1); [ -n "$A" ] && break
  done
  grep -q 'There are 0 of' <<< "$A" || no "someone is online, or the server did not answer"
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

cd "$P" 2>/dev/null || no "folder $P not found"
tmux has-session -t minecraft 2>/dev/null || no "tmux session 'minecraft' not found"

W=$(mktemp -d)

if [ "$1" = undo ]; then
  S=; for d in ../BEFORE-ADDONS12-*/; do [ -f "$d/added" ] && [ ! -e "$d/undone" ] && S=$d; done  # the last one not undone yet
  [ -n "$S" ] || no "nothing to undo"
  [ -z "$2" ] || no "'$2' can't be undone by itself"
  while read -r n; do [ -f "plugins/$n.jar" ] || no "$n is not in plugins/, so the undo does not fit"; done < "$S/added"
  if grep -q '^TrophyHall' "$S/added" && [ -e plugins/TrophyHall/land-before-hall.txt ]; then no "the trophy hall stands in the world. Type /trophies hall undo confirm in the game first, because the older version can't remove it"; fi
  stop_server
  R=../REMOVED-ADDONS12-$(date +%F_%H-%M-%S); mkdir "$R" || no "could not make a folder for the removed plugins"
  while read -r n; do mv "plugins/$n.jar" "$R/"; done < "$S/added"
  for j in "$S"*.jar; do [ -f "$j" ] && cp "$j" plugins/; done
  touch "$S/undone"
  start_server && echo "ADD-ONS PUT BACK as they were. Saved data is still in plugins/." || echo "CHECK NEEDED: send a screenshot"
  exit
fi

[ $# = 0 ] || no "'$1' is not something this script knows"
for n in DragonWings BedrockModels BeanBank BossNights TrophyHall; do [ "$(jars $n | wc -l)" = 1 ] || no "expected one $n jar in plugins/, found: $(jars $n | tr '\n' ' ')"; done
for n in RareWings Hunts; do [ "$(jars $n | wc -l)" -le 1 ] || no "more than one $n jar in plugins/"; done

# Everything that can go wrong is checked before Minecraft stops.
[ "$(df --output=avail -BG . | tail -1 | tr -dc 0-9)" -ge 10 ] || no "less than 10 GB free"
echo "Downloading..."
: > "$W/added"; : > "$W/old"
while read -r n d h; do
  [ -n "$n" ] || continue
  if [ "$(jars "${n%-*}")" = "$n.jar" ] && echo "$h  plugins/$n.jar" | sha256sum -c --status 2>/dev/null; then echo "  already there: $n"; continue; fi
  curl -fsSL -o "$W/$n.jar" "$U/$d/$n.jar" && echo "$h  $W/$n.jar" | sha256sum -c --quiet || no "$n did not download correctly"
  echo "$n" >> "$W/added"; jars "${n%-*}" >> "$W/old"
done <<< "$WANT"
[ -s "$W/added" ] || no "everything is already up to date"

stop_server
T=$(date +%F_%H-%M-%S)
B=../BEFORE-ADDONS12-$T.tar.gz
echo "Making a full backup and checking it. This takes a few minutes..."
# Backuper keeps its own backups, and BlueMap can draw its map again.
X=(--exclude="$(basename "$P")/plugins/Backuper/Backups" --exclude="$(basename "$P")/bluemap")
if ! { tar -C .. "${X[@]}" -czf "$B" "$(basename "$P")" && tar -C .. -dzf "$B"; }; then
  start_server; no "the backup failed, so nothing was changed"
fi
ls -lh "$B" | awk '{print "Backup checked: " $5 " " $NF}'

S=../BEFORE-ADDONS12-$T
mkdir "$S" && cp "$W/added" "$S/" || { start_server; no "could not make a folder for the old plugins"; }
while read -r j; do mv "plugins/$j" "$S/"; done < "$W/old"
while read -r n; do cp "$W/$n.jar" plugins/; done < "$W/added"
OK=yes
start_server || OK=no
for n in $(awk 'NF {print $1}' <<< "$WANT"); do
  if grep -q "Enabling ${n%-*} v${n#*-}" logs/latest.log; then echo "  on: $n"; else echo "  MISSING: $n"; OK=no; fi
done
for n in $LIVE; do
  if grep -q "Enabling $n v" logs/latest.log; then echo "  on: $n"; elif jars $n >/dev/null; then echo "  MISSING: $n"; OK=no; fi
done
# ask <console command> <words in the answer> <what it shows>. Hunts looks for places after the start, which can hold the server up for seconds.
ask() {
  L=$(wc -l < logs/latest.log); tmux send-keys -t minecraft "$1" Enter
  for i in $(seq 60); do sleep 1; tail -n +"$((L+1))" logs/latest.log | grep -q "$2" && { echo "  on: $3"; return; }; done
  echo "  MISSING: $3 did not answer"; OK=no
}
ask 'bank check' 'Every balance matches' 'the bank, balances checked'
ask 'noble ranks' 'King or Queen, from' 'noble ranks'
ask 'vault info' 'In the vault:' 'land and the diamond vault'
for i in $(seq 30); do grep -q 'Geyser-Spigot\] Done (' logs/latest.log && break; sleep 1; done
V=$(grep -o 'Loading Geyser version [^ ]*' logs/latest.log | tail -1 | cut -d' ' -f4)
if grep -q 'Geyser-Spigot\] Done (' logs/latest.log; then echo "  on: Geyser $V, for Bedrock players"; else echo "  MISSING: Geyser${V:+ (found $V)}"; OK=no; fi
MAP=no
for i in $(seq 45); do curl -fs --noproxy 127.0.0.1 -o /dev/null http://127.0.0.1:8100/ && MAP=yes && break; sleep 2; done
[ $MAP = yes ] && echo "  on: map website, port 8100" || { echo "  MISSING: map website"; OK=no; }
grep -E '\]: Done \(|/ERROR\]' logs/latest.log | tail -8 | cut -c1-160
df -h . | tail -1
[ $OK = yes ] && echo "ADD-ONS INSTALLED" || echo "CHECK NEEDED: send a screenshot"
