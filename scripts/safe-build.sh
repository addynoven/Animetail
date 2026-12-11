#!/usr/bin/env bash
# REFUSED: this PC is a live production server and must NEVER build this repo (owner rule 2026-12-12; a build hit 101C).
# Build and test on the Mac instead, from your worktree root:
#   scripts/mac-dev-install.sh --build-only --task :app:assembleDebug
#   scripts/mac-dev-install.sh --build-only --task ":app:testDebugUnitTest :domain:test"
# Last stdout line is DONE <path> <sha> or ERROR <CODE> <reason>. The APK lands at
# app/build/outputs/apk/debug/app-arm64-v8a-debug.apk in your worktree. See docs/RULES.md rule 13.
# Humans only: ALLOW_PC_BUILD=1 scripts/safe-build.sh <tasks> runs the old guarded local build.
set -euo pipefail

if [ "${ALLOW_PC_BUILD:-}" != "1" ]; then
  cat >&2 <<'MSG'
[safe-build] REFUSED: do not build on this PC (live production server).
Build and test on the Mac, from your worktree root:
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
avail_mb() { awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo; }
[ "$#" -gt 0 ] || { echo "Usage: ALLOW_PC_BUILD=1 scripts/safe-build.sh <gradle tasks>" >&2; exit 2; }
exec 9>"$LOCK"
flock -w 2700 9 || { echo "[safe-build] gave up waiting for the build lock" >&2; exit 75; }
[ "$(avail_mb)" -ge "$MIN_AVAIL_MB" ] || { echo "[safe-build] under ${MIN_AVAIL_MB} MB RAM available; refusing" >&2; exit 76; }
cd "$(dirname "$0")/.."
export SAFE_GRADLE=1
exec nice -n 19 ionice -c3 ./gradlew "$@" \
  -Dsafe.gradle=1 --no-daemon --max-workers=3 \
  -Dorg.gradle.jvmargs="-Xmx3g -XX:+UseSerialGC" \
  -Dkotlin.compiler.execution.strategy=in-process -Dorg.gradle.parallel=false
