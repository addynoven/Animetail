#!/usr/bin/env bash
# Guarded local Gradle build for this PC (a live production server that must not overheat).
# Build mode lives in ~/.config/neonmanga-build-mode: "pc" = build here (this script), "mac" = refuse
# and build on the Mac (a missing file means "mac"). docs/RULES.md rule 13 has the full rule.
#   pc mode:  scripts/safe-build.sh :app:assembleDebug     (one build at a time machine-wide, heat guard)
#   mac mode: scripts/mac-dev-install.sh --build-only --task :app:assembleDebug
# Humans only: ALLOW_PC_BUILD=1 scripts/safe-build.sh <tasks> builds here even in mac mode.
# Same limits as ~/.local/bin/safe-gradle: lock, >= 4.5 GB RAM, cores 0-5, 2 workers, no daemon,
# not started above 75C (waits up to 2 min to cool, then exit 78). No watchdog kills a running build.
# NEONMANGA_BUILD_MODE_FILE overrides the mode file path (used to test the guards without building).
set -euo pipefail

MODE_FILE="${NEONMANGA_BUILD_MODE_FILE:-$HOME/.config/neonmanga-build-mode}"
MODE="$(tr -d '[:space:]' <"$MODE_FILE" 2>/dev/null || true)"
[ "$MODE" = "pc" ] || MODE=mac

if [ "$MODE" != "pc" ] && [ "${ALLOW_PC_BUILD:-}" != "1" ]; then
  cat >&2 <<'MSG'
[safe-build] REFUSED: build mode is "mac" (~/.config/neonmanga-build-mode): build on the Mac, not this PC.
From your worktree root:
  scripts/mac-dev-install.sh --build-only --task :app:assembleDebug
  scripts/mac-dev-install.sh --build-only --task ":app:testDebugUnitTest :domain:test"
It syncs to the Mac, builds there, and copies the APK / test reports back (no emulator, no adb).
Never install on the Mac emulator unless the owner says it is free. See docs/RULES.md rule 13.
MSG
  exit 77
fi

export JAVA_HOME="${SAFE_JAVA_HOME:-/opt/android-studio/jbr}"
LOCK=/tmp/safe-gradle.lock
MIN_AVAIL_MB=4500
START_MAX_C=75     # do not start a build above this CPU temperature
CORES="0-5"        # cores the build may use
avail_mb() { awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo; }
cpu_c() {
  local h
  for h in /sys/class/hwmon/hwmon*; do
    if [ "$(cat "$h/name" 2>/dev/null)" = "k10temp" ] && [ -r "$h/temp1_input" ]; then
      echo $(( $(cat "$h/temp1_input") / 1000 )); return
    fi
  done
  echo 0
}

[ "$#" -gt 0 ] || { echo "Usage: scripts/safe-build.sh <gradle tasks>" >&2; exit 2; }
exec 9>"$LOCK"
if ! flock -n 9; then
  echo "[safe-build] another build holds the lock; waiting (max 45 min)..."
  flock -w 2700 9 || { echo "[safe-build] gave up waiting for the build lock" >&2; exit 75; }
fi
[ "$(avail_mb)" -ge "$MIN_AVAIL_MB" ] || { echo "[safe-build] under ${MIN_AVAIL_MB} MB RAM available; refusing" >&2; exit 76; }
waited=0
while [ "$(cpu_c)" -gt "$START_MAX_C" ]; do
  [ "$waited" -ge 120 ] && { echo "[safe-build] CPU still above ${START_MAX_C}C after 2 min; not building." >&2; exit 78; }
  echo "[safe-build] CPU is $(cpu_c)C (> ${START_MAX_C}C); cooling down before the build..."; sleep 10; waited=$((waited+10))
done

cd "$(dirname "$0")/.."
export SAFE_GRADLE=1
exec nice -n 19 ionice -c3 taskset -c "$CORES" ./gradlew "$@" \
  -Dsafe.gradle=1 --no-daemon --max-workers=2 \
  -Dorg.gradle.jvmargs="-Xmx3g -XX:+UseSerialGC" \
  -Dkotlin.compiler.execution.strategy=in-process -Dorg.gradle.parallel=false
