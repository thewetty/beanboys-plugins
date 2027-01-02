#!/usr/bin/env bash
# Hunts 1.2.0 with meteors, dragonballs and squamas (nothing from mob grinders), and everything from addons-15, with one restart.
# Works whether or not addons-13 to 16 were run. What is already there is left alone:
#   Hunts 1.2.0 (/treasure), BossNights 1.4.0 (countdown to the next boss, "will spawn here", night during fights),
#   ClanMap 1.0.1 (the arrow says when the boss starts), DragonWings 1.7.0, RareWings 1.0.1 and BedrockModels 1.4.1
#   (your own wings and backpack stay out of your view).
# It also puts the new resource packs in the config.yml of DragonWings and RareWings. Nothing else in those files changes.
#   bash addons-17.sh         installs it
#   bash addons-17.sh undo    puts back exactly the plugins and the two config files that were there before
# Never deletes saved data: everything in the plugins' own folders stays, also after an undo.
# Goes on only if nobody is online. Makes and checks a full backup before changing anything.
# Prints ADD-ONS INSTALLED, or NOT INSTALLED with the reason.
P=${PAPER_DIR:-/home/minecraft_server/minecraft/paper}
JAVA_START=${JAVA_START:-"java -Xms6G -Xmx12G -jar paper.jar --nogui"}
PIN=90d64c98103d0bb5177440890eb16ac86cc47d9c
U=${ADDONS_URL:-https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN}
# plugin-version, folder in the repository, SHA-256
WANT="
Hunts-1.2.0           hunts/dist           f9719a6193e467698ba3e2e2c71d363303e8f3a67b9c5a272cc0260e51be03fd
BossNights-1.4.0      bossnights/dist      5fdb3ced5d7737401cb26fa30642c089ae2767a0cfecfd23aebbb77090226dd5
ClanMap-1.0.1         clanmap/dist         0df395b0059acea6b0b29dc52f4d07529c060b1e1194fdae871403c7c7c70cde
DragonWings-1.7.0     dist                 eeff0e5484b814d304c542661e00e8f1f7077bdb5a3a20d90be4ed6b809dc709
RareWings-1.0.1       rarewings/dist       c2a03477f9b089db3334e8a282d71da47d6b43dd862bab45b647e92d9a60723b
BedrockModels-1.4.1   bedrockmodels/dist   159ad2934d89c9893b79451d08b245e537a1f6d2d44fb7944a203f3ca8b5287c
"
PACKS=https://raw.githubusercontent.com/thewetty/beanboys-plugins/5c241b2f3e9ed247a75b4a7694c5e61e279b2964
# plugin, resource pack, SHA-1
PACK="
DragonWings  $PACKS/dist/DragonWings-pack.zip          8f27f364e209822325781d4ea211e07a22797cae
RareWings    $PACKS/rarewings/dist/RareWings-pack.zip  c0a77d3d4f0bfb7464dc14dfcc2ee0f39197cafe
"
LIVE="BeanBank TrophyHall BeanMenu LostExplorers CommunityQuests NewYearParty BeanBrew BlueMap RailwayStations DayCounter"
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
  S=; for d in ../BEFORE-ADDONS17-*/; do [ -f "$d/added" ] && [ ! -e "$d/undone" ] && S=$d; done  # the last one not undone yet
  [ -n "$S" ] || no "nothing to undo"
  [ -z "$2" ] || no "'$2' can't be undone by itself"
  while read -r n; do [ -f "plugins/$n.jar" ] || no "$n is not in plugins/, so the undo does not fit"; done < "$S/added"
  stop_server
  R=../REMOVED-ADDONS17-$(date +%F_%H-%M-%S); mkdir "$R" || no "could not make a folder for the removed plugins"
  while read -r n; do mv "plugins/$n.jar" "$R/"; done < "$S/added"
  for j in "$S"*.jar; do [ -f "$j" ] && cp "$j" plugins/; done
  for n in DragonWings RareWings; do cp "$S/$n-config.yml" "plugins/$n/config.yml"; done
  touch "$S/undone"
  start_server && echo "ADD-ONS PUT BACK as they were. Saved data is still in plugins/." || echo "CHECK NEEDED: send a screenshot"
  exit
fi

[ $# = 0 ] || no "'$1' is not something this script knows"
for n in Hunts BossNights ClanMap DragonWings RareWings BedrockModels; do
  [ "$(jars $n | wc -l)" = 1 ] || no "expected one $n jar in plugins/, found: $(jars $n | tr '\n' ' ')"
done
for n in DragonWings RareWings; do
  for k in url sha1; do [ "$(grep -c "^  $k: " "plugins/$n/config.yml")" = 1 ] || no "plugins/$n/config.yml does not have exactly one $k line"; done
done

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
while read -r n u h; do
  [ -z "$n" ] || curl -fsSL "$u" | sha1sum | grep -q "^$h " || no "the resource pack of $n did not download correctly"
done <<< "$PACK"

stop_server
T=$(date +%F_%H-%M-%S)
B=../BEFORE-ADDONS17-$T.tar.gz
echo "Making a full backup and checking it. This takes a few minutes..."
# Backuper keeps its own backups, and BlueMap can draw its map again.
X=(--exclude="$(basename "$P")/plugins/Backuper/Backups" --exclude="$(basename "$P")/bluemap")
if ! { tar -C .. "${X[@]}" -czf "$B" "$(basename "$P")" && tar -C .. -dzf "$B"; }; then
  start_server; no "the backup failed, so nothing was changed"
fi
ls -lh "$B" | awk '{print "Backup checked: " $5 " " $NF}'

S=../BEFORE-ADDONS17-$T
mkdir "$S" && cp "$W/added" "$S/" && cp plugins/DragonWings/config.yml "$S/DragonWings-config.yml" && cp plugins/RareWings/config.yml "$S/RareWings-config.yml" || { start_server; no "could not make a folder for the old plugins"; }
while read -r j; do mv "plugins/$j" "$S/"; done < "$W/old"
while read -r n; do cp "$W/$n.jar" plugins/; done < "$W/added"
while read -r n u h; do
  [ -z "$n" ] || sed -i -e "s|^  url: .*|  url: \"$u\"|" -e "s|^  sha1: .*|  sha1: \"$h\"|" "plugins/$n/config.yml"
done <<< "$PACK"
OK=yes
start_server || OK=no
for n in $(awk 'NF {print $1}' <<< "$WANT"); do
  if grep -q "Enabling ${n%-*} v${n#*-}" logs/latest.log; then echo "  on: $n"; else echo "  MISSING: $n"; OK=no; fi
done
while read -r n u h; do
  [ -n "$n" ] || continue
  if grep -qF "$u" "plugins/$n/config.yml" && grep -qF "$h" "plugins/$n/config.yml"; then echo "  on: new resource pack of $n"; else echo "  MISSING: new resource pack of $n"; OK=no; fi
done <<< "$PACK"
for n in $LIVE; do
  if grep -q "Enabling $n v" logs/latest.log; then echo "  on: $n"; elif jars $n >/dev/null; then echo "  MISSING: $n"; OK=no; fi
done
# ask <console command> <words in the answer> <what it shows>. Hunts looks for places after the start, which can hold the server up for seconds.
ask() {
  L=$(wc -l < logs/latest.log); tmux send-keys -t minecraft "$1" Enter
  for i in $(seq 60); do sleep 1; tail -n +"$((L+1))" logs/latest.log | grep -q "$2" && { echo "  on: $3"; return; }; done
  echo "  MISSING: $3 did not answer"; OK=no
}
ask 'bossnight schedule' 'oss night' 'boss nights, next one planned'
ask 'treasure places' 'taken today' 'treasure and squamas'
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
