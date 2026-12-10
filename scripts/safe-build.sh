#!/usr/bin/env bash
# The ONLY way agents and scripts may run Gradle on this machine.
# This PC is a live production server that must never go down, so builds are:
#   - serialized machine-wide (one build at a time, others wait on the lock)
#   - single-process (no Gradle daemon, no separate Kotlin daemon), memory-capped
#   - low priority (nice/ionice), and refused when RAM is already tight
# Usage: scripts/safe-build.sh :app:assembleDebug [more gradle args]
# To build and install the debug APK on the emulator use scripts/dev-install.sh
set -euo pipefail

if [ "$#" -eq 0 ]; then
  echo "Usage: scripts/safe-build.sh <gradle tasks> [args], e.g. scripts/safe-build.sh :app:assembleDebug" >&2
  echo "To build and install on the emulator use scripts/dev-install.sh" >&2
  exit 2
fi
export JAVA_HOME="${SAFE_JAVA_HOME:-/opt/android-studio/jbr}"   # Android Studio JDK: the only one that can compile this project
LOCK=/tmp/safe-gradle.lock   # shared with ~/.local/bin/safe-gradle so every build on this PC is serialized
MIN_AVAIL_MB=4500

avail_mb() { awk '/MemAvailable/ {print int($2/1024)}' /proc/meminfo; }

exec 9>"$LOCK"
if ! flock -n 9; then
  echo "[safe-build] another build holds the lock; waiting (max 45 min)..."
  flock -w 2700 9 || { echo "[safe-build] gave up waiting for the build lock" >&2; exit 75; }
fi

if [ "$(avail_mb)" -lt "$MIN_AVAIL_MB" ]; then
  echo "[safe-build] only $(avail_mb) MB RAM available (< ${MIN_AVAIL_MB}). Refusing to build; free memory first. To build and install on the emulator use scripts/dev-install.sh" >&2
  exit 76
fi

cd "$(dirname "$0")/.."
export SAFE_GRADLE=1
exec nice -n 19 ionice -c3 ./gradlew "$@" \
  -Dsafe.gradle=1 \
  --no-daemon --max-workers=3 \
  -Dorg.gradle.jvmargs="-Xmx3g -XX:+UseSerialGC" \
  -Dkotlin.compiler.execution.strategy=in-process \
  -Dorg.gradle.parallel=false
