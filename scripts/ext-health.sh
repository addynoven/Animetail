#!/usr/bin/env bash
# Install every extension on the Mac emulator and test them, then write the Obsidian board.
#
#   scripts/ext-health.sh [--mode install|test|all] [--kinds manga,anime,movies,novels] [--limit N]
#                         [--only pkg1,pkg2] [--concurrency N] [--reset] [--build] [--pull-only] [--out FILE]
#
# install: installs every listed extension (kept installed, nothing is ever uninstalled), resumable.
# test:    runs the checks against what is installed, no installs, resumable.
# all:     install, then test (default).
# --limit N   only the first N extensions per kind (shortlist run).   --reset  forget earlier results.
# --build     build and install the debug APK first (scripts/dev-install.sh, safe-build).
# --pull-only skip the run, just pull the JSON and rewrite the board.
# Never uses adb root. Package com.neonmanga.app.dev on 127.0.0.1:5556.
set -uo pipefail

SERIAL="127.0.0.1:5556"
PKG="com.neonmanga.app.dev"
REPO="$(cd "$(dirname "$0")/.." && pwd)"
MODE=all CONC=8 KINDS="manga,anime,movies,novels" LIMIT=0 ONLY="" RESET=0 BUILD=0 PULL_ONLY=0
OUT="/home/neon/vault/Extension Health.md"
WORK="$REPO/build/ext-health"
IDLE_LIMIT=900   # seconds without status change before giving up

while [ $# -gt 0 ]; do
  case "$1" in
    --mode) MODE="$2"; shift 2 ;;
    --kinds) KINDS="$2"; shift 2 ;;
    --limit) LIMIT="$2"; shift 2 ;;
    --only) ONLY="$2"; shift 2 ;;
    --reset) RESET=1; shift ;;
    --concurrency) CONC="$2"; shift 2 ;;
    --build) BUILD=1; shift ;;
    --pull-only) PULL_ONLY=1; shift ;;
    --out) OUT="$2"; shift 2 ;;
    -h|--help) sed -n 2,14p "$0"; exit 0 ;;
    *) echo "unknown argument $1" >&2; exit 2 ;;
  esac
done
case "$MODE" in install|test|all) ;; *) echo "bad --mode" >&2; exit 2 ;; esac

adb_() { adb -s "$SERIAL" "$@"; }
REMOTE="/sdcard/Android/data/$PKG/files/ext-health"
say() { printf '[ext-health] %s\n' "$*" >&2; }

adb connect "$SERIAL" >/dev/null 2>&1
[ "$(adb_ get-state 2>/dev/null)" = device ] || { say "emulator $SERIAL not reachable (start it with mac-emu)"; exit 1; }

pull() {
  mkdir -p "$WORK"
  adb_ pull "$REMOTE/results.json" "$WORK/results.json" >/dev/null 2>&1 || echo '[]' > "$WORK/results.json"
  adb_ pull "$REMOTE/installs.json" "$WORK/installs.json" >/dev/null 2>&1 || echo '[]' > "$WORK/installs.json"
  python3 "$REPO/scripts/ext-health-to-kanban.py" "$WORK/results.json" --installs "$WORK/installs.json" --out "$OUT"
}

if [ "$PULL_ONLY" -eq 0 ]; then
  if [ "$BUILD" -eq 1 ]; then
    "$REPO/scripts/dev-install.sh" >&2 || exit 1
  fi
  adb_ shell pm path "$PKG" >/dev/null 2>&1 || { say "$PKG is not installed; run with --build"; exit 1; }
  # A foreground app is needed so Android lets the harness start its foreground service
  adb_ shell am start -n "$PKG/eu.kanade.tachiyomi.ui.main.MainActivity" >/dev/null
  sleep 6
  adb_ shell "rm -f $REMOTE/status.json" 2>/dev/null
  args=(--es kinds "$KINDS" --es mode "$MODE" --ei limit "$LIMIT" --ei concurrency "$CONC")
  [ -n "$ONLY" ] && args+=(--es only "$ONLY")
  [ "$RESET" -eq 1 ] && args+=(--ez reset true)
  adb_ logcat -c
  say "starting: mode=$MODE kinds=$KINDS limit=$LIMIT only=${ONLY:-all} reset=$RESET"
  adb_ shell am broadcast -n "$PKG/neonmanga.debug.exthealth.ExtensionHealthReceiver" "${args[@]}" >/dev/null

  last=""; idle=0
  while :; do
    sleep 10
    status="$(adb_ shell cat "$REMOTE/status.json" 2>/dev/null | tr -d '\r')"
    if [ -z "$status" ]; then
      idle=$((idle + 10))
    elif [ "$status" = "$last" ]; then
      idle=$((idle + 10))
    else
      idle=0; last="$status"
      say "$(printf '%s' "$status" | sed -e 's/[{}"]//g')"
    fi
    case "$status" in *'"state":"done"'*) break ;; esac
    if [ "$idle" -ge "$IDLE_LIMIT" ]; then say "no progress for ${IDLE_LIMIT}s, giving up (resume by running again)"; break; fi
    if ! adb_ shell pidof "$PKG" >/dev/null 2>&1; then say "app process died; rerun to resume"; break; fi
  done
fi

pull
adb_ logcat -d -s ExtensionHealthRunner:I 2>/dev/null | tail -n 5 >&2
