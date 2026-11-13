#!/usr/bin/env bash
echo 'Disabled: this legacy harness targets the production application and can modify user data.' >&2
exit 1
# Measures Stack scroll and single-card drag frames on a connected debug build.
# Prerequisites: PJF110 connected, com.shettydev.cardfolio installed, and 20 cards
# seeded by tools/performance/PerfFixture.kt. Each sample starts from a fresh
# process and the top of the Stack, so the scroll and drag inputs repeat.
set -euo pipefail

SERIAL=${1:?usage: measure-pjf110.sh <serial> <output-dir> [runs]}
OUT=${2:?usage: measure-pjf110.sh <serial> <output-dir> [runs]}
RUNS=${3:-3}
ADB="adb -s $SERIAL"

mkdir -p "$OUT"
$ADB get-state >/dev/null

ui_dump() {
  $ADB shell uiautomator dump /sdcard/cardfolio-measure.xml >/dev/null 2>&1
  $ADB exec-out cat /sdcard/cardfolio-measure.xml
}

bounds_for() {
  local kind=$1 value=$2
  local xml
  xml=$(mktemp)
  ui_dump >"$xml"
  python3 -I -c '
import re, sys
kind, value, path = sys.argv[1], sys.argv[2], sys.argv[3]
text = open(path).read()
pattern = (
    r"<node[^>]*text=\"" + re.escape(value) + r"\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\""
    if kind == "text"
    else r"<node[^>]*content-desc=\"" + re.escape(value) + r"\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\""
)
m = re.search(pattern, text)
if not m:
    sys.exit(f"missing {kind} {value!r}")
print(*m.groups())
' "$kind" "$value" "$xml"
  rm -f "$xml"
}

tap_center() {
  local x1 y1 x2 y2
  read -r x1 y1 x2 y2 <<<"$(bounds_for "$1" "$2")"
  $ADB shell input tap $(( (x1 + x2) / 2 )) $(( (y1 + y2) / 2 ))
}

record_device() {
  {
    echo "# Cardfolio PJF110 measurement"
    $ADB shell getprop ro.product.model
    $ADB shell getprop ro.build.version.release
    $ADB shell getprop ro.build.version.sdk
    $ADB shell wm size
    $ADB shell wm density
    $ADB shell dumpsys display | grep -m1 DisplayDeviceInfo
    $ADB shell dumpsys package com.shettydev.cardfolio | grep -E 'versionName|lastUpdateTime' | head -2
  } | tr -d '\r' >"$OUT/device.txt"
}

reset_app() {
  $ADB shell am force-stop com.shettydev.cardfolio
  $ADB shell am start -n com.shettydev.cardfolio/.MainActivity >/dev/null
  sleep 3
  tap_center text Stack
  sleep 2
  local xml count
  xml=$(ui_dump)
  count=$(grep -o '20 张卡片' <<<"$xml" | head -1)
  if [[ -z $count ]]; then
    echo "expected 20 cards; seed the fixture first" >&2
    exit 1
  fi
}

first_two_cards() {
  local xml
  xml=$(mktemp)
  ui_dump >"$xml"
  python3 -I -c '
import re, sys
text = open(sys.argv[1]).read()
cards = re.findall(r"content-desc=\"Performance card (\d+)\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"", text)
if len(cards) < 2:
    sys.exit("need two visible cards")
print(cards[0][0], *cards[0][1:], cards[1][0], *cards[1][1:])
' "$xml"
  rm -f "$xml"
}

reset_order() {
  $ADB shell am force-stop com.shettydev.cardfolio
  local result
  result=$($ADB shell am instrument -w -e class com.shettydev.cardfolio.PerfFixture#prepare com.shettydev.cardfolio.test/androidx.test.runner.AndroidJUnitRunner)
  if [[ $result != *"OK (1 test)"* ]]; then
    echo "$result" >&2
    echo "fixture reset failed; install the androidTest APK with PerfFixture" >&2
    exit 1
  fi
}

db_order() {
  $ADB shell am force-stop com.shettydev.cardfolio
  local tmp
  tmp=$(mktemp -d)
  $ADB exec-out run-as com.shettydev.cardfolio cat databases/wallet.db >"$tmp/wallet.db"
  $ADB exec-out run-as com.shettydev.cardfolio cat databases/wallet.db-wal >"$tmp/wallet.db-wal" 2>/dev/null || true
  $ADB exec-out run-as com.shettydev.cardfolio cat databases/wallet.db-shm >"$tmp/wallet.db-shm" 2>/dev/null || true
  python3 -I -c '
import sqlite3, sys
db = sqlite3.connect(sys.argv[1])
rows = [row[0].replace("Performance card ", "") for row in db.execute(
    "select e.name from profile_entries p join entries e on e.id=p.entryId "
    "where p.profileId=\"default\" order by p.position, e.id")]
print(",".join(rows))
' "$tmp/wallet.db"
  rm -rf "$tmp"
}

record_device

size=$($ADB shell wm size | tr -d '\r' | awk -F': ' '{print $2}')
W=${size%x*}
H=${size#*x}
SX=$(( W / 2 ))
SY1=$(( H * 80 / 100 ))
SY2=$(( H * 33 / 100 ))

for run in $(seq 1 "$RUNS"); do
  reset_app
  $ADB shell dumpsys gfxinfo com.shettydev.cardfolio reset >/dev/null
  sleep 1
  for _ in 1 2 3; do
    $ADB shell input swipe "$SX" "$SY1" "$SX" "$SY2" 500
    sleep 0.7
  done
  for _ in 1 2 3; do
    $ADB shell input swipe "$SX" "$SY2" "$SX" "$SY1" 500
    sleep 0.7
  done
  sleep 1
  $ADB exec-out dumpsys gfxinfo com.shettydev.cardfolio >"$OUT/stack-scroll-$run.txt"
  $ADB exec-out dumpsys meminfo com.shettydev.cardfolio >"$OUT/meminfo-scroll-$run.txt"
done

for run in $(seq 1 "$RUNS"); do
  reset_order
  reset_app
  read -r n1 x1 y1 x2 y2 n2 u1 v1 u2 v2 <<<"$(first_two_cards)"
  if [[ $n1 != 1 || $n2 != 2 ]]; then
    echo "order reset failed: first two cards are $n1,$n2" >&2
    exit 1
  fi
  X=$(( (x1 + x2) / 2 ))
  CY1=$(( (y1 + y2) / 2 ))
  CY2=$(( (v1 + v2) / 2 ))
  $ADB shell dumpsys gfxinfo com.shettydev.cardfolio reset >/dev/null
  sleep 1
  $ADB shell "input motionevent DOWN $X $CY1; sleep 1; input motionevent MOVE $X $CY2; sleep 0.4; input motionevent UP $X $CY2"
  sleep 1.5
  $ADB exec-out dumpsys gfxinfo com.shettydev.cardfolio >"$OUT/stack-drag-$run.txt"
  $ADB exec-out dumpsys meminfo com.shettydev.cardfolio >"$OUT/meminfo-drag-$run.txt"
  order=$(db_order)
  printf '%s\n' "$order" >"$OUT/order-$run.txt"
  if [[ $order != "2,1,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20" ]]; then
    echo "drag $run order check failed: $order" >&2
    exit 1
  fi
  echo "drag $run order: $order"
done

python3 -I - "$OUT" <<'PY'
import glob, os, re, sys
out = sys.argv[1]
print("file\tframes\tjanky%\tp50\tp90\tp95\tp99\tslowUI\tslowDraw\tmissedVsync\tdeadlineMissed")
for path in sorted(glob.glob(os.path.join(out, "stack-*.txt"))):
    text = open(path).read()
    def num(pattern, default="-"):
        m = re.search(pattern, text)
        return m.group(1) if m else default
    print("\t".join([
        os.path.basename(path),
        num(r"Total frames rendered: (\d+)"),
        num(r"Janky frames: \d+ \(([\d.]+)%\)"),
        num(r"50th percentile: (\d+)ms"),
        num(r"90th percentile: (\d+)ms"),
        num(r"95th percentile: (\d+)ms"),
        num(r"99th percentile: (\d+)ms"),
        num(r"Number Slow UI thread: (\d+)"),
        num(r"Number Slow issue draw commands: (\d+)"),
        num(r"Number Missed Vsync: (\d+)"),
        num(r"Number Frame deadline missed: (\d+)"),
    ]))
print()
print("file\tTOTAL PSS\tJava Heap\tNative Heap\tGraphics")
for path in sorted(glob.glob(os.path.join(out, "meminfo-*.txt"))):
    text = open(path).read()
    def pss(label):
        m = re.search(r"^\s*" + label + r":\s+(\d+)", text, re.M)
        return m.group(1) if m else "-"
    print("\t".join([os.path.basename(path), pss("TOTAL PSS"), pss("Java Heap"), pss("Native Heap"), pss("Graphics")]))
PY
