#!/usr/bin/env bash
# Run ON the Mac (build + emulator host, 16 GB). The ONLY way to run Gradle there.
# Same safety as safe-build.sh on the Linux PC, adapted to macOS:
#   - one build at a time (mkdir lock, waits, takes over a lock whose owner died)
#   - no Gradle daemon, in-process Kotlin compiler, 3 GB heap cap, background QoS + nice 19
#   - refuses to start when free+inactive RAM is under 3.5 GB
#   - watchdog: kills the build if free RAM stays under 1.2 GB (protects the emulator and Chrome)
#   - afterwards kills any leftover Gradle/Kotlin daemon; scripts/gradle-reaper.sh (launchd, every 5 min)
#     kills stray daemons when no build is running
# Usage (on the Mac):  scripts/mac-build.sh [--from <dir>] <gradle tasks> [args]
#   --from <dir>  first rsync <dir> over the build tree (keeps keystore.properties, build/, .gradle/)
# From the Linux PC use scripts/mac-dev-install.sh instead.
set -uo pipefail

TREE="${MAC_BUILD_TREE:-$HOME/dev/NeonManga}"
LOCK="/tmp/mac-gradle.lock.d"
MIN_AVAIL_MB=3500
KILL_AVAIL_MB=1200
export JAVA_HOME="${SAFE_JAVA_HOME:-$HOME/dev/jbrsdk/Contents/Home}"   # JetBrains JBR SDK 25 (has jlink; the vanilla JBR does not): the JDK this project compiles with
[ -x "$JAVA_HOME/bin/jlink" ] || export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"   # fallback when the JBR SDK is missing (project toolchain is Java 21)
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"

avail_mb() {
  vm_stat | awk '/page size of/ {ps=$8} /Pages free/ {f=$3} /Pages inactive/ {i=$3} /Pages speculative/ {s=$3} END {gsub(/\./,"",f); gsub(/\./,"",i); gsub(/\./,"",s); printf "%d", (f+i+s)*ps/1048576}'
}

FROM=""
if [ "${1:-}" = "--from" ]; then FROM="${2:-}"; shift 2; fi
[ "$#" -gt 0 ] || { echo "Usage: scripts/mac-build.sh [--from <dir>] <gradle tasks> [args]" >&2; exit 2; }

# --- lock (waits up to 45 min; takes over a lock whose owner is gone) ---
waited=0
until mkdir "$LOCK" 2>/dev/null; do
  owner="$(cat "$LOCK/pid" 2>/dev/null || true)"
  if [ -n "$owner" ] && ! kill -0 "$owner" 2>/dev/null; then /bin/rm -r "$LOCK" 2>/dev/null; continue; fi
  [ "$waited" -eq 0 ] && echo "[mac-build] another build holds the lock (pid ${owner:-?}); waiting (max 45 min)..." >&2
  sleep 5; waited=$((waited + 5))
  [ "$waited" -ge 2700 ] && { echo "[mac-build] gave up waiting for the build lock" >&2; exit 75; }
done
echo $$ > "$LOCK/pid"
GPID=""; WPID=""
cleanup() {
  [ -n "$WPID" ] && kill "$WPID" 2>/dev/null
  if [ -n "$GPID" ] && kill -0 "$GPID" 2>/dev/null; then
    pkill -TERM -P "$GPID" 2>/dev/null; kill -TERM "$GPID" 2>/dev/null
  fi
  pkill -f 'org.gradle.launcher.daemon.bootstrap.GradleDaemon' 2>/dev/null
  pkill -f 'KotlinCompileDaemon' 2>/dev/null
  /bin/rm -r "$LOCK" 2>/dev/null
}
trap cleanup EXIT INT TERM

if [ "$(avail_mb)" -lt "$MIN_AVAIL_MB" ]; then
  echo "[mac-build] only $(avail_mb) MB RAM available (< $MIN_AVAIL_MB). Refusing to build; stop the emulator or close apps first." >&2
  exit 76
fi

if [ -n "$FROM" ]; then
  rsync -a --delete --exclude .git --exclude build --exclude .gradle --exclude .kotlin --exclude keystore.properties --exclude local.properties "$FROM"/ "$TREE"/ || exit 3
fi
cd "$TREE" || exit 2
[ -x ./gradlew ] || { echo "[mac-build] no ./gradlew in $TREE" >&2; exit 2; }
export SAFE_GRADLE=1

nice -n 19 taskpolicy -b ./gradlew "$@" \
  -Dsafe.gradle=1 --no-daemon --max-workers=3 \
  -Dorg.gradle.jvmargs="-Xmx3g -XX:+UseSerialGC" \
  -Dkotlin.compiler.execution.strategy=in-process \
  -Dorg.gradle.parallel=false &
GPID=$!

# watchdog: low RAM for 20 s in a row -> kill the build
( low=0
  while kill -0 "$GPID" 2>/dev/null; do
    if [ "$(avail_mb)" -lt "$KILL_AVAIL_MB" ]; then low=$((low + 1)); else low=0; fi
    if [ "$low" -ge 2 ]; then
      echo "[mac-build] RAM under $KILL_AVAIL_MB MB for 20 s: killing the build to protect the Mac" >&2
      pkill -TERM -P "$GPID" 2>/dev/null; kill -TERM "$GPID" 2>/dev/null; exit 0
    fi
    sleep 10
  done ) &
WPID=$!

wait "$GPID"; rc=$?
exit "$rc"
