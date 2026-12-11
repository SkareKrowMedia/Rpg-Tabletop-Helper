#!/usr/bin/env bash
# Smoke test against a running host.
# Usage: bash tools/smoke-test.sh [base-url] [console-link]
# The console link is single-use, so mint a fresh one first (type g in the host window)
# and pass it here unopened; only its ticket is used, against the base url.
set -uo pipefail

BASE="${1:-https://127.0.0.1:8443}"
CONSOLE="${2:-}"
if [ -z "$CONSOLE" ]; then
  echo "A fresh GM console link is needed, and it is single-use:"
  echo "  1. type g in the host window and press Enter"
  echo "  2. bash tools/smoke-test.sh \"$BASE\" 'https://<the link it printed>'"
  exit 2
fi
TICKET="${CONSOLE##*t=}"
TMP="$(mktemp -d)"
GMJAR="$TMP/gm.jar"
PJAR="$TMP/player.jar"
pass=0
fail=0

check() {
  local name="$1" expected="$2" actual="$3"
  if [ "$expected" = "$actual" ]; then
    echo "PASS  $name"
    pass=$((pass + 1))
  else
    echo "FAIL  $name (expected '$expected', got '$actual')"
    fail=$((fail + 1))
  fi
}

pick() {
  python -c "import json,sys;d=json.load(sys.stdin);print(eval(sys.argv[1],{'d':d}))" "$1"
}

code() {
  curl -sk -o /dev/null -w "%{http_code}" "$@"
}

echo "== host =="
for _ in $(seq 1 40); do
  [ "$(code "$BASE/api/public")" = "200" ] && break
  sleep 1
done

check "public info is served" "200" "$(code "$BASE/api/public")"
check "web UI is served" "200" "$(code "$BASE/")"
check "stylesheet is served" "200" "$(code "$BASE/css/app.css")"
check "anonymous /api/me is rejected" "401" "$(code "$BASE/api/me")"

echo "== gm login =="
check "gm login redirects" "302" "$(code -c "$GMJAR" "$BASE/api/gm/login?t=$TICKET")"
check "a used ticket is rejected" "403" "$(code "$BASE/api/gm/login?t=$TICKET")"
check "a made-up ticket is rejected" "403" "$(code "$BASE/api/gm/login?t=nope")"
check "gm state is reachable" "200" "$(code -b "$GMJAR" "$BASE/api/gm/state")"
check "qr code renders for the gm" "200" "$(code -b "$GMJAR" "$BASE/api/qr.png")"
check "qr code is a png" "image/png" "$(curl -sk -b "$GMJAR" -o /dev/null -w '%{content_type}' "$BASE/api/qr.png")"
check "qr code is not public" "403" "$(code "$BASE/api/qr.png")"

echo "== imports =="
SCRIPTORA="$(curl -sk -b "$GMJAR" -H 'Content-Type: application/octet-stream' \
  --data-binary @data/sample/scriptora.csv "$BASE/api/gm/import/commit?kind=scriptora")"
check "scriptora rows imported" "34" "$(echo "$SCRIPTORA" | pick "d['imported']")"

SHOPS="$(curl -sk -b "$GMJAR" -H 'Content-Type: application/octet-stream' \
  --data-binary @data/sample/shops.csv "$BASE/api/gm/import/commit?kind=shops")"
check "shop items imported" "27" "$(echo "$SHOPS" | pick "d['imported']")"
check "price warnings reported" "0" "$(echo "$SHOPS" | pick "len(d['warnings'])")"

PREVIEW="$(curl -sk -b "$GMJAR" -H 'Content-Type: application/octet-stream' \
  --data-binary @data/sample/bestiary.csv "$BASE/api/gm/import/preview?kind=bestiary")"
check "preview shows ten rows" "10" "$(echo "$PREVIEW" | pick "len(d['rows'])")"
check "preview detects encoding" "UTF-8" "$(echo "$PREVIEW" | pick "d['encoding']")"

BESTIARY="$(curl -sk -b "$GMJAR" -H 'Content-Type: application/octet-stream' \
  --data-binary @data/sample/bestiary.csv "$BASE/api/gm/import/commit?kind=bestiary")"
check "bestiary rows imported" "1" "$(echo "$BESTIARY" | pick "1 if d['imported'] > 40 else 0")"
check "bestiary skips spacer rows" "1" "$(echo "$BESTIARY" | pick "1 if d['skipped'] > 0 else 0")"

STATE="$(curl -sk -b "$GMJAR" "$BASE/api/gm/state")"
JOIN_CODE="$(echo "$STATE" | pick "d['host']['joinCode']")"
check "join code length" "6" "${#JOIN_CODE}"

echo "== join flow =="
check "wrong join code rejected" "403" "$(code -X POST -H 'Content-Type: application/json' \
  -d '{"joinCode":"ZZZZZZ","realName":"Sam","characterName":"Thorin","race":"Dwarf"}' "$BASE/api/join/request")"

JOIN="$(curl -sk -X POST -H 'Content-Type: application/json' \
  -d "{\"joinCode\":\"$JOIN_CODE\",\"realName\":\"Sam\",\"characterName\":\"Thorin\",\"race\":\"Dwarf\"}" \
  "$BASE/api/join/request")"
POLL="$(echo "$JOIN" | pick "d['pollToken']")"
RID="$(echo "$JOIN" | pick "d['requestId']")"
check "join request created" "1" "$([ -n "$POLL" ] && echo 1 || echo 0)"

PENDING="$(curl -sk -b "$GMJAR" "$BASE/api/gm/state" | pick "len(d['pending'])")"
check "gm sees the request" "1" "$PENDING"
check "player waits without a token" "200" "$(code -H "X-Join-Token: $POLL" "$BASE/api/join/status")"
check "waiting status" "pending" "$(curl -sk -H "X-Join-Token: $POLL" "$BASE/api/join/status" | pick "d['status']")"

check "gm approves" "200" "$(code -b "$GMJAR" -X POST "$BASE/api/gm/requests/$RID/approve")"
STATUS="$(curl -sk -c "$PJAR" -H "X-Join-Token: $POLL" "$BASE/api/join/status")"
check "join approved" "approved" "$(echo "$STATUS" | pick "d['status']")"
check "player identity issued" "Thorin" "$(echo "$STATUS" | pick "d['me']['character']['name']")"
check "player cookie works" "200" "$(code -b "$PJAR" "$BASE/api/me")"
check "player cannot reach gm endpoints" "403" "$(code -b "$PJAR" "$BASE/api/gm/state")"

echo "== visibility =="
check "locked scriptora is empty" "0" "$(curl -sk -b "$PJAR" "$BASE/api/scriptora" | pick "len(d)")"
check "unvisited towns are hidden" "0" "$(curl -sk -b "$PJAR" "$BASE/api/shops" | pick "len(d)")"
check "bestiary hidden by default" "0" "$(curl -sk -b "$PJAR" "$BASE/api/bestiary" | pick "len(d)")"

GM_SCRIPTORA="$(curl -sk -b "$GMJAR" "$BASE/api/gm/scriptora")"
ITEM_ID="$(echo "$GM_SCRIPTORA" | pick "d[0]['id']")"
check "gm unlock succeeds" "200" "$(code -b "$GMJAR" -X POST -H 'Content-Type: application/json' \
  -d "{\"itemIds\":[$ITEM_ID],\"all\":true}" "$BASE/api/gm/scriptora/unlock")"
check "unlocked entry visible to player" "1" "$(curl -sk -b "$PJAR" "$BASE/api/scriptora" | pick "len(d)")"

echo "== messages =="
check "player posts to the party" "200" "$(code -b "$PJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"audience":"player_to_party","body":"Ready to move out."}' "$BASE/api/messages")"
check "gm posts to everyone" "200" "$(code -b "$GMJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"audience":"gm_to_all","body":"You hear footsteps.","kind":"Sensory"}' "$BASE/api/gm/messages")"
check "player sees both messages" "2" "$(curl -sk -b "$PJAR" "$BASE/api/messages" | pick "len(d)")"
check "gm sees both messages" "2" "$(curl -sk -b "$GMJAR" "$BASE/api/gm/messages" | pick "len(d)")"

echo "== dice =="
ROLL="$(curl -sk -b "$PJAR" -X POST -H 'Content-Type: application/json' -d '{"count":2,"sides":6,"modifier":1}' "$BASE/api/dice/roll")"
check "roll recorded" "1" "$(echo "$ROLL" | pick "len(d)")"
check "roll has two dice" "2" "$(echo "$ROLL" | pick "len(d[0]['results'])")"
check "roll total in range" "1" "$(echo "$ROLL" | pick "1 if 3 <= d[0]['total'] <= 13 else 0")"
check "gm sees the roll" "1" "$(curl -sk -b "$GMJAR" "$BASE/api/gm/dice/rolls" | pick "len(d)")"

echo "== private gm dice =="
GM_ROLL="$(curl -sk -b "$GMJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"count":1,"sides":20,"modifier":0}' "$BASE/api/gm/dice/roll")"
check "gm roll is recorded" "1" "$(echo "$GM_ROLL" | pick "len([r for r in d if r['playerId'] is None])")"
check "gm log keeps the gm roll" "1" "$(curl -sk -b "$GMJAR" "$BASE/api/gm/dice/rolls" | pick "len([r for r in d if r['playerId'] is None])")"
check "player log hides the gm roll" "0" "$(curl -sk -b "$PJAR" "$BASE/api/dice/rolls" | pick "len([r for r in d if r['playerId'] is None])")"
check "player roll reply hides the gm roll" "0" "$(curl -sk -b "$PJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"count":1,"sides":4,"modifier":0}' "$BASE/api/dice/roll" | pick "len([r for r in d if r['playerId'] is None])")"
check "player still sees own rolls" "2" "$(curl -sk -b "$PJAR" "$BASE/api/dice/rolls" | pick "len([r for r in d if r['playerId'] is not None])")"

echo "== notes =="
check "gm creates a note" "200" "$(code -b "$GMJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"title":"Session goal","body":"Find the shard.","visibility":"all","pinned":true}' "$BASE/api/gm/notes")"
check "player reads shared note" "1" "$(curl -sk -b "$PJAR" "$BASE/api/notes" | pick "len(d)")"
check "player writes a private note" "200" "$(code -b "$PJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"title":"Journal","body":"Day one.","revision":1}' "$BASE/api/me/notes")"
check "gm cannot read the player journal" "401" "$(code -b "$GMJAR" "$BASE/api/me/journal")"

echo "== second player privacy =="
P2JAR="$TMP/player2.jar"
JOIN2="$(curl -sk -X POST -H 'Content-Type: application/json' \
  -d "{\"joinCode\":\"$JOIN_CODE\",\"realName\":\"Rae\",\"characterName\":\"Elara\",\"race\":\"Elf\"}" \
  "$BASE/api/join/request")"
POLL2="$(echo "$JOIN2" | pick "d['pollToken']")"
RID2="$(echo "$JOIN2" | pick "d['requestId']")"
code -b "$GMJAR" -X POST "$BASE/api/gm/requests/$RID2/approve" >/dev/null
STATUS2="$(curl -sk -c "$P2JAR" -H "X-Join-Token: $POLL2" "$BASE/api/join/status")"
check "second player joins" "Elara" "$(echo "$STATUS2" | pick "d['me']['character']['name']")"
P1_ID="$(curl -sk -b "$PJAR" "$BASE/api/me" | pick "d['playerId']")"
P2_ID="$(curl -sk -b "$P2JAR" "$BASE/api/me" | pick "d['playerId']")"
check "players get separate identities" "1" "$([ "$P1_ID" != "$P2_ID" ] && echo 1 || echo 0)"
check "second player sees party and gm-to-all" "2" "$(curl -sk -b "$P2JAR" "$BASE/api/messages" | pick "len(d)")"

check "gm writes to one player" "200" "$(code -b "$GMJAR" -X POST -H 'Content-Type: application/json' \
  -d "{\"audience\":\"gm_to_player\",\"body\":\"Only you feel the cold.\",\"recipientIds\":[$P1_ID]}" "$BASE/api/gm/messages")"
check "recipient sees the direct message" "3" "$(curl -sk -b "$PJAR" "$BASE/api/messages" | pick "len(d)")"
check "other player does not see it" "2" "$(curl -sk -b "$P2JAR" "$BASE/api/messages" | pick "len(d)")"

check "player writes to one player" "200" "$(code -b "$PJAR" -X POST -H 'Content-Type: application/json' \
  -d "{\"audience\":\"player_to_players\",\"body\":\"Psst.\",\"recipientIds\":[$P2_ID]}" "$BASE/api/messages")"
check "private player message arrives" "3" "$(curl -sk -b "$P2JAR" "$BASE/api/messages" | pick "len(d)")"

check "gm mutes a player" "200" "$(code -b "$GMJAR" -X POST -H 'Content-Type: application/json' -d '{"muted":true}' "$BASE/api/gm/players/$P1_ID/mute")"
check "muted player cannot post to party" "403" "$(code -b "$PJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"audience":"player_to_party","body":"Anyone?"}' "$BASE/api/messages")"
check "muted player can still whisper the gm" "200" "$(code -b "$PJAR" -X POST -H 'Content-Type: application/json' \
  -d '{"audience":"player_to_gm","body":"I am muted but still here."}' "$BASE/api/messages")"
check "gm pauses the party chat" "200" "$(code -b "$GMJAR" -X POST -H 'Content-Type: application/json' -d '{"paused":true}' "$BASE/api/gm/party-chat")"
check "nobody can post while paused" "403" "$(code -b "$P2JAR" -X POST -H 'Content-Type: application/json' \
  -d '{"audience":"player_to_party","body":"Hello?"}' "$BASE/api/messages")"
code -b "$GMJAR" -X POST -H 'Content-Type: application/json' -d '{"muted":false}' "$BASE/api/gm/players/$P1_ID/mute" >/dev/null
code -b "$GMJAR" -X POST -H 'Content-Type: application/json' -d '{"paused":false}' "$BASE/api/gm/party-chat" >/dev/null

echo "== relinking a cleared device =="
JOIN3="$(curl -sk -X POST -H 'Content-Type: application/json' \
  -d "{\"joinCode\":\"$JOIN_CODE\",\"realName\":\"Sam\",\"characterName\":\"Thorin\",\"race\":\"Dwarf\"}" \
  "$BASE/api/join/request")"
POLL3="$(echo "$JOIN3" | pick "d['pollToken']")"
RID3="$(echo "$JOIN3" | pick "d['requestId']")"
P3JAR="$TMP/player3.jar"
P1_MSGS="$(curl -sk -b "$PJAR" "$BASE/api/messages" | pick "len(d)")"
check "gm relinks the new device" "200" "$(code -b "$GMJAR" -X POST "$BASE/api/gm/requests/$RID3/approve?linkPlayerId=$P1_ID")"
STATUS3="$(curl -sk -c "$P3JAR" -H "X-Join-Token: $POLL3" "$BASE/api/join/status")"
check "relinked as the same player" "$P1_ID" "$(echo "$STATUS3" | pick "d['me']['playerId']")"
check "private notes are restored" "1" "$(curl -sk -b "$P3JAR" "$BASE/api/me/journal" | pick "len(d)")"
check "message history is restored" "$P1_MSGS" "$(curl -sk -b "$P3JAR" "$BASE/api/messages" | pick "len(d)")"
check "relinking adds no player" "2" "$(curl -sk -b "$GMJAR" "$BASE/api/gm/state" | pick "len(d['players'])")"

JOIN4="$(curl -sk -X POST -H 'Content-Type: application/json' \
  -d "{\"joinCode\":\"$JOIN_CODE\",\"realName\":\"Ghost\",\"characterName\":\"Nobody\",\"race\":\"Human\"}" \
  "$BASE/api/join/request")"
RID4="$(echo "$JOIN4" | pick "d['requestId']")"
check "unknown player cannot be relinked" "400" "$(code -b "$GMJAR" -X POST "$BASE/api/gm/requests/$RID4/approve?linkPlayerId=9999")"
check "a refused relink changes nothing" "200" "$(code -b "$GMJAR" -X POST "$BASE/api/gm/requests/$RID4/deny")"
check "no player was created by the refusal" "2" "$(curl -sk -b "$GMJAR" "$BASE/api/gm/state" | pick "len(d['players'])")"

echo
echo "passed: $pass   failed: $fail"
rm -rf "$TMP"
[ "$fail" -eq 0 ]
