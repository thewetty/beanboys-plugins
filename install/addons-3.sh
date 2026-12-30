#!/usr/bin/env bash
# Installs BossNights, BeanBank and a CommunityQuests update with one restart.
#   bash addons-3.sh         installs them
#   bash addons-3.sh undo    takes them out again and puts the old CommunityQuests back
# Never deletes saved data: money stays in plugins/BeanBank, also after an undo.
# Goes on only if nobody is online. Makes and checks a full backup before changing anything.
# Prints ADD-ONS INSTALLED, or NOT INSTALLED with the reason.
P=${PAPER_DIR:-/home/minecraft_server/minecraft/paper}
JAVA_START=${JAVA_START:-"java -Xms6G -Xmx12G -jar paper.jar --nogui"}
[ "$1" = undo ] || { echo "NOT INSTALLED: this version is withdrawn, use addons-4.sh"; exit 1; }
PIN=6bd71359a735e2af1948406203c038d30e46a45e
NEW="BossNights-1.0.1 BeanBank-1.0.0 CommunityQuests-1.1.0"
OLD=CommunityQuests-1.0.0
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

cd "$P" 2>/dev/null || no "folder $P not found"
tmux has-session -t minecraft 2>/dev/null || no "tmux session 'minecraft' not found"
W=$(mktemp -d)

if [ "$1" = undo ]; then
  ls $(printf 'plugins/%s.jar ' $NEW) >/dev/null 2>&1 || no "nothing to undo"
  O=$(dirname "$(ls ../BEFORE-ADDONS3-*/$OLD.jar 2>/dev/null | tail -1)")
  [ -f "$O/$OLD.jar" ] || no "the old CommunityQuests was not found"
  stop_server
  S=../REMOVED-ADDONS3-$(date +%F_%H-%M-%S); mkdir "$S"
  for n in $NEW; do mv "plugins/$n.jar" "$S/"; done
  cp "$O/$OLD.jar" plugins/
  start_server && echo "ADD-ONS REMOVED. Their saved data is still in plugins/." || echo "CHECK NEEDED: send a screenshot"
  exit
fi

# Everything that can go wrong is checked before Minecraft stops.
for n in $NEW; do [ -e "plugins/$n.jar" ] && no "$n is already in plugins/"; done
ls plugins | grep -qE "^(BossNights|BeanBank)-.*jar$" && no "BossNights or BeanBank is already in plugins/"
[ -f "plugins/$OLD.jar" ] || no "$OLD was not found in plugins/"
[ "$(df --output=avail -BG . | tail -1 | tr -dc 0-9)" -ge 10 ] || no "less than 10 GB free"
U=https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN
echo "Downloading..."
get() { curl -fsSL -o "$W/$1" "$U/$2/$1" && echo "$3  $W/$1" | sha256sum -c --quiet || no "$1 did not download correctly"; }
get BossNights-1.0.1.jar bossnights/dist eed2e02880aed98ca4d21cd8ea7c4339a13af8b53d155af64139b421af67b089
get BeanBank-1.0.0.jar beanbank/dist 71439faeb1988df5de260348e0cf6bafcf59ccf8978cf3429b68edbc90231fbf
get CommunityQuests-1.1.0.jar communityquests/dist b3c0acf2c7b4773f25e741cb0da98a3e41d51cb5ae266fd65a2a2fab88bfe5a1

stop_server
T=$(date +%F_%H-%M)
B=../BEFORE-ADDONS3-$T.tar.gz
echo "Making a full backup and checking it. This takes a few minutes..."
# Backuper keeps its own backups, and BlueMap can draw its map again.
X=(--exclude="$(basename "$P")/plugins/Backuper/Backups" --exclude="$(basename "$P")/bluemap")
if ! { tar -C .. "${X[@]}" -czf "$B" "$(basename "$P")" && tar -C .. -dzf "$B"; }; then
  start_server; no "the backup failed, so nothing was changed"
fi
ls -lh "$B" | awk '{print "Backup checked: " $5 " " $NF}'

S=../BEFORE-ADDONS3-$T; mkdir "$S" && mv "plugins/$OLD.jar" "$S/"
for n in $NEW; do cp "$W/$n.jar" plugins/; done
OK=yes
start_server || OK=no
for n in $NEW DragonWings-1.4.0 BlueMap-5.31 RailwayStations-1.0.0 TrophyHall-1.0.0 DayCounter-1.1.0; do
  if grep -q "Enabling ${n%-*} v${n#*-}" logs/latest.log; then echo "  on: $n"; else echo "  MISSING: $n"; OK=no; fi
done
L=$(wc -l < logs/latest.log); tmux send-keys -t minecraft 'bank check' Enter; sleep 3
if tail -n +"$((L+1))" logs/latest.log | grep -q 'Every balance matches'; then echo "  on: the bank, balances checked"; else echo "  MISSING: the bank did not answer"; OK=no; fi
MAP=no
for i in $(seq 45); do curl -fs --noproxy 127.0.0.1 -o /dev/null http://127.0.0.1:8100/ && MAP=yes && break; sleep 2; done
[ $MAP = yes ] && echo "  on: map website, port 8100" || { echo "  MISSING: map website"; OK=no; }
grep -E '\]: Done \(|/ERROR\]' logs/latest.log | tail -8 | cut -c1-160
df -h . | tail -1
[ $OK = yes ] && echo "ADD-ONS INSTALLED" || echo "CHECK NEEDED: send a screenshot"
