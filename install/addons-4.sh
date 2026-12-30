#!/usr/bin/env bash
# Brings the add-ons in WANT up to date with one restart, whether or not addons-3.sh was run.
#   bash addons-4.sh         installs what is missing and replaces older versions
#   bash addons-4.sh without BeanMarket BeanMenu    the same, but leaves those plugins as they are
#   bash addons-4.sh with Geyser    also updates Geyser, for newer Bedrock apps
#   bash addons-4.sh undo Geyser    puts only the old Geyser back
#   bash addons-4.sh undo    puts back exactly what was there before
# BeanBrew's private settings come from the command and are never in this file:
#   BREW_NAME="..." BREW_UNTIL=2040-01-01 BREW_BLOCK="Name=uuid OtherName" bash addons-4.sh
# Without them the cooler stays closed until an op types: brew block <player> <day>
# BOSS_MULLET="..." gives that boss another name on this server.
# Never deletes saved data: everything in the plugins' own folders stays, also after an undo.
# Goes on only if nobody is online. Makes and checks a full backup before changing anything.
# Prints ADD-ONS INSTALLED, or NOT INSTALLED with the reason.
P=${PAPER_DIR:-/home/minecraft_server/minecraft/paper}
JAVA_START=${JAVA_START:-"java -Xms6G -Xmx12G -jar paper.jar --nogui"}
PIN=6665df6022906fabc959c89a858dd68f380972ea
U=${ADDONS_URL:-https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN}
# plugin-version, folder in the repository, SHA-256
WANT="
BeanBank-1.1.0        beanbank/dist        3180e63d95413b746b7a9f977cca60e95f7a8bfb9ae4cf37bf90b2944db4d2a3
CommunityQuests-1.1.0 communityquests/dist b3c0acf2c7b4773f25e741cb0da98a3e41d51cb5ae266fd65a2a2fab88bfe5a1
BossNights-1.2.0      bossnights/dist      f5eb856d581a2b0e74272cbc56b1275d04af4f45b2c0d62a7b2bc7c4fbf43433
ClanMap-1.0.0         clanmap/dist         ec8fcc6dc3dfcefd3d7ec700e4e3521708a203e2d72cc7da77d1b4fdbeab756c
BedrockModels-1.1.0   bedrockmodels/dist   bd1ab3a34fe6ec89246661efbd7c4fe45107049d48684659a1bd08d561c7cdec
BeanMenu-1.0.0        beanmenu/dist        951108b24dcefa1632f5c8090b4692ed521e435b4e03ed2b04d18333da8acd8c
NewYearParty-1.0.0    newyearparty/dist    3a329b827773d4c162c3322d6bca779fe526881a8c0eaee094de1191a26c5ccc
BeanBrew-1.0.0        beanbrew/dist        5f977fdec58169f036884958643d812b20dd1b2e147fa3c05f0ebe76e4ccdb8a
"
# the bank without the market, for "without BeanMarket"
PLAINBANK="BeanBank-1.0.1        beanbank/dist        265bdd168a91081dcd06c84c5bd31e20753be3053b86fea5df74d44e8c0d1e00"
# only for "with Geyser": the official file from Modrinth
GEYSERURL=https://cdn.modrinth.com/data/wKkoqHrH/versions/I0bsj3q0/Geyser-Spigot.jar
GEYSERSHA=8f680aa87cd4fb4e8f8369584e32709610b0351cda5d094d71ec9f05a0c77829
LIVE="DragonWings-1.4.0 BlueMap-5.31 RailwayStations-1.0.0 TrophyHall-1.0.0 DayCounter-1.1.0"
no() { echo "NOT INSTALLED: $1"; exit 1; }
running() { pgrep -x java >/dev/null; }
jars() { ls plugins | grep -E "^$1-[0-9].*\.jar$"; }  # every installed version of a plugin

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
  S=; for d in ../BEFORE-ADDONS4-*/; do [ -f "$d/added" ] && [ ! -e "$d/undone" ] && S=$d; done  # the last one not undone yet
  [ -n "$S" ] || no "nothing to undo"
  if [ "$2" = Geyser ]; then
    OLDG=$(ls "$S" | grep -iE '^geyser.*\.jar$'); [ -n "$OLDG" ] && [ -f plugins/Geyser-Spigot.jar ] || no "Geyser was not updated last time"
    cmp -s "$S/$OLDG" plugins/Geyser-Spigot.jar && no "the old Geyser is already back"
    stop_server
    R=../REMOVED-ADDONS4-$(date +%F_%H-%M-%S); mkdir "$R" && mv plugins/Geyser-Spigot.jar "$R/" && cp "$S/$OLDG" plugins/Geyser-Spigot.jar
    start_server && echo "OLD GEYSER PUT BACK. The add-ons are still in." || echo "CHECK NEEDED: send a screenshot"
    exit
  fi
  [ -z "$2" ] || no "'$2' can't be undone by itself"
  while read -r n; do [ -f "plugins/$n.jar" ] || no "$n is not in plugins/, so the undo does not fit"; done < "$S/added"
  stop_server
  R=../REMOVED-ADDONS4-$(date +%F_%H-%M-%S); mkdir "$R" || no "could not make a folder for the removed plugins"
  while read -r n; do mv "plugins/$n.jar" "$R/"; done < "$S/added"
  for j in "$S"*.jar; do [ -f "$j" ] && cp "$j" plugins/; done
  touch "$S/undone"
  start_server && echo "ADD-ONS PUT BACK as they were. Saved data is still in plugins/." || echo "CHECK NEEDED: send a screenshot"
  exit
fi

MODE=; GEYSER=no
for x in "$@"; do
  case "$MODE:$x" in
    *:with|*:without) MODE=$x;;
    with:Geyser) GEYSER=yes; echo "Also updating Geyser to 2.12.2 build 1352.";;
    without:BeanMarket) WANT=$(sed "s#^BeanBank-.*#$PLAINBANK#" <<< "$WANT"); echo "Leaving out BeanMarket.";;
    without:?*) grep -q "^$x-" <<< "$WANT" || no "there is no $x in this install"
      WANT=$(grep -v "^$x-" <<< "$WANT"); echo "Leaving out $x.";;
    *) no "'$x' is not something this script knows";;
  esac
done
[ -z "$MODE" ] || [ $# -gt 1 ] || no "name what to add or leave out"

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
if [ $GEYSER = yes ]; then
  G=$(ls plugins | grep -iE '^geyser.*\.jar$'); [ -n "$G" ] && [ "$(wc -l <<< "$G")" = 1 ] || no "expected one Geyser jar in plugins/, found: ${G:-none}"
  if echo "$GEYSERSHA  plugins/$G" | sha256sum -c --status; then echo "  already there: Geyser 2.12.2"; else
    curl -fsSL -o "$W/Geyser-Spigot.jar" "$GEYSERURL" && echo "$GEYSERSHA  $W/Geyser-Spigot.jar" | sha256sum -c --quiet || no "Geyser did not download correctly"
    echo Geyser-Spigot >> "$W/added"; echo "$G" >> "$W/old"
  fi
fi
BREW=no
if grep -q '^BeanBrew-' "$W/added"; then
  BREW=yes
  curl -fsSL -o "$W/brew.yml" "$U/beanbrew/src/main/resources/config.yml" && echo "bc5cd09109f61d23b6bc686b9e7b0908dfe48b7975142f0b1d8be3f370c12cc0  $W/brew.yml" | sha256sum -c --quiet || no "BeanBrew's settings did not download correctly"
  [[ "${BREW_NAME:-ok}" =~ ^[A-Za-z0-9\ ]+$ ]] || no "BREW_NAME may only have letters, digits and spaces"
  if [ -n "$BREW_BLOCK" ]; then
    [[ "$BREW_UNTIL" =~ ^20[0-9]{2}-[0-9]{2}-[0-9]{2}$ ]] || no "BREW_UNTIL must look like 2040-01-01"
    echo "blocked:" > "$W/blocked.yml"
    for x in $BREW_BLOCK; do
      [[ "$x" =~ ^[.A-Za-z0-9_]+(=[0-9a-f-]{36})?$ ]] || no "BREW_BLOCK has something that is not a player: $x"
      m=${x%%=*}; id=; [ "$m" = "$x" ] || id=${x#*=}
      # no id given: the server's own whitelist knows it
      [ -n "$id" ] || id=$(tr -d ' \n\r\t' < whitelist.json | grep -oE '\{[^}]*\}' | grep -iF "\"name\":\"$m\"" | grep -oE '[0-9a-f-]{36}' | head -1)
      echo "- {name: '$m',${id:+ uuid: $id,} until: '$BREW_UNTIL'}" >> "$W/blocked.yml"
    done
  fi
fi
if [ -n "$BOSS_MULLET" ]; then
  [[ "$BOSS_MULLET" =~ ^[A-Za-z0-9\ ]+$ ]] || no "BOSS_MULLET may only have letters, digits and spaces"
  curl -fsSL -o "$W/boss.yml" "$U/bossnights/src/main/resources/config.yml" && echo "6971ada82480b7fe73716c174854f68ee277ceffd55fcc47e7d830391c7d6a07  $W/boss.yml" | sha256sum -c --quiet || no "BossNights' settings did not download correctly"
fi
[ -s "$W/added" ] || no "everything is already up to date"

stop_server
T=$(date +%F_%H-%M-%S)
B=../BEFORE-ADDONS4-$T.tar.gz
echo "Making a full backup and checking it. This takes a few minutes..."
# Backuper keeps its own backups, and BlueMap can draw its map again.
X=(--exclude="$(basename "$P")/plugins/Backuper/Backups" --exclude="$(basename "$P")/bluemap")
if ! { tar -C .. "${X[@]}" -czf "$B" "$(basename "$P")" && tar -C .. -dzf "$B"; }; then
  start_server; no "the backup failed, so nothing was changed"
fi
ls -lh "$B" | awk '{print "Backup checked: " $5 " " $NF}'

S=../BEFORE-ADDONS4-$T
mkdir "$S" && cp "$W/added" "$S/" || { start_server; no "could not make a folder for the old plugins"; }
while read -r j; do mv "plugins/$j" "$S/"; done < "$W/old"
while read -r n; do cp "$W/$n.jar" plugins/; done < "$W/added"
if [ -n "$BOSS_MULLET" ] && jars BossNights >/dev/null; then
  mkdir -p plugins/BossNights; F=plugins/BossNights/config.yml; [ -f $F ] || cp "$W/boss.yml" $F
  if grep -q '^names:' $F; then sed -i "s#^  mullet: .*#  mullet: \"$BOSS_MULLET\"#" $F; else printf '\nnames:\n  mullet: "%s"\n' "$BOSS_MULLET" >> $F; fi
fi
if [ $BREW = yes ]; then
  mkdir -p plugins/BeanBrew; F=plugins/BeanBrew/config.yml; [ -f $F ] || cp "$W/brew.yml" $F
  sed -i "s#^  url: .*#  url: \"https://raw.githubusercontent.com/thewetty/beanboys-plugins/$PIN/beanbrew/dist/BeanBrew-pack.zip\"#; s#^  sha1: .*#  sha1: \"1354501f5b27f06bed77d50c054035e898b0ffae\"#" $F
  [ -z "$BREW_NAME" ] || sed -i "s#^drink-name: .*#drink-name: \"$BREW_NAME\"#" $F
  # a list that is already there was made by an op, so it stays
  [ ! -f "$W/blocked.yml" ] || [ -f plugins/BeanBrew/blocked.yml ] || cp "$W/blocked.yml" plugins/BeanBrew/
fi
OK=yes
start_server || OK=no
for n in $(awk 'NF {print $1}' <<< "$WANT") $LIVE; do
  if grep -q "Enabling ${n%-*} v${n#*-}" logs/latest.log; then echo "  on: $n"; else echo "  MISSING: $n"; OK=no; fi
done
if jars BeanBank >/dev/null; then
L=$(wc -l < logs/latest.log); tmux send-keys -t minecraft 'bank check' Enter; sleep 3
if tail -n +"$((L+1))" logs/latest.log | grep -q 'Every balance matches'; then echo "  on: the bank, balances checked"; else echo "  MISSING: the bank did not answer"; OK=no; fi
fi
if [ $BREW = yes ]; then
  V=$(grep -oE 'The cooler is open\. [0-9]+ on the block list|The cooler is CLOSED' logs/latest.log | tail -1); N=$(grep -c 'name:' "$W/blocked.yml" 2>/dev/null)
  if [ -z "$BREW_BLOCK" ] || [ "$V" = "The cooler is open. $N on the block list" ]; then echo "  on: ${V:-BeanBrew}"; else echo "  MISSING: the cooler's block list (${V:-no answer})"; OK=no; fi
fi
for i in $(seq 30); do grep -q 'Geyser-Spigot\] Done (' logs/latest.log && break; sleep 1; done
V=$(grep -o 'Loading Geyser version [^ ]*' logs/latest.log | tail -1 | cut -d' ' -f4)
if grep -q 'Geyser-Spigot\] Done (' logs/latest.log && { [ $GEYSER = no ] || [[ $V = 2.12.2* ]]; }; then echo "  on: Geyser $V, for Bedrock players"; else echo "  MISSING: Geyser${V:+ (found $V)}"; OK=no; fi
MAP=no
for i in $(seq 45); do curl -fs --noproxy 127.0.0.1 -o /dev/null http://127.0.0.1:8100/ && MAP=yes && break; sleep 2; done
[ $MAP = yes ] && echo "  on: map website, port 8100" || { echo "  MISSING: map website"; OK=no; }
grep -E '\]: Done \(|/ERROR\]' logs/latest.log | tail -8 | cut -c1-160
df -h . | tail -1
[ $OK = yes ] && echo "ADD-ONS INSTALLED" || echo "CHECK NEEDED: send a screenshot"
