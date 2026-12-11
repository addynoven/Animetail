#!/usr/bin/env bash
# Build (and test) ON THE MAC. This PC is a live production server and must NEVER build this repo.
#
# Run from any worktree root of this repo:
#   scripts/mac-dev-install.sh --build-only [--task "<gradle tasks>"]  build/test on the Mac, copy results back, NO adb/emulator
#   scripts/mac-dev-install.sh [--task <gradle-task>] [--no-build]     build on the Mac, then adb install on the Mac emulator
#                                                                      (only when the owner says the emulator is free)
# How: rsync this worktree to the Mac staging dir, run scripts/mac-build.sh there (one build at a time, RAM-guarded,
# no daemon, 5-minute reaper). With --build-only the APK(s) are rsynced back to the same relative path in this worktree
# (arm64: app/build/outputs/apk/debug/app-arm64-v8a-debug.apk; the 450 MB universal APK is skipped). --task takes one or more Gradle tasks in one quoted string;
# if they run tests (e.g. --task ":app:testDebugUnitTest :domain:test") the reports are copied back to
# <module>/build/reports/tests and <module>/build/test-results and a summary is printed.
#
# Output contract: progress to stderr; stdout ends with exactly one line:
#   DONE <apk path> <short sha>             (exit 0; a --build-only test run prints DONE <N tests, N failed, N skipped> <sha>)
#   ERROR <CODE> <reason>                   (exit 1)  codes: NOT_IN_REPO, BAD_ARGS, MAC_UNREACHABLE, BUILD_FAILED,
#                                                      TESTS_FAILED (--build-only: tests ran and failed; reports copied back),
#                                                      NO_APK (--build-only: task produced no APK),
#                                                      NO_DEVICE, SIGNATURE_MISMATCH, INSTALL_FAILED (install mode only)
# Never uninstalls the app (that would wipe its data) and never prints keystore contents.
set -uo pipefail

MAC="${MAC_HOST:-neon@macbook-air}"
MAC_ADB="/opt/homebrew/share/android-commandlinetools/platform-tools/adb"
MAC_APKSIGNER="/opt/homebrew/share/android-commandlinetools/build-tools/37.0.0/apksigner"
PKG="com.neonmanga.app.dev"
APK_REL="app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
TASK=":app:assembleDebug"
NO_BUILD=0
BUILD_ONLY=0

say() { printf '[mac-dev-install] %s\n' "$*" >&2; }
fail() { local c="$1"; shift; printf 'ERROR %s %s\n' "$c" "$(printf '%s' "$*" | tr '\r\n' '  ')"; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) sed -n '2,21p' "$0"; exit 0 ;;
    --no-build) NO_BUILD=1; shift ;;
    --build-only) BUILD_ONLY=1; shift ;;
    --task) [ $# -ge 2 ] || fail BAD_ARGS "--task needs a Gradle task"; TASK="$2"; shift 2 ;;
    *) fail BAD_ARGS "unknown argument '$1'; run with --help" ;;
  esac
done

REPO="$(git rev-parse --show-toplevel 2>/dev/null)" || fail NOT_IN_REPO "run from a worktree of this repo"
SHA="$(git -C "$REPO" rev-parse --short HEAD 2>/dev/null || echo unknown)"
NAME="$(basename "$REPO")"
STAGE="dev/stage/$NAME"
LOG="$REPO/build/mac-dev-install.log"
mkdir -p "$REPO/build"

[ "$BUILD_ONLY" -eq 1 ] && [ "$NO_BUILD" -eq 1 ] && fail BAD_ARGS "--build-only and --no-build contradict each other"
TREE="dev/NeonManga"   # where mac-build.sh builds on the Mac (relative to the Mac home)
IS_TEST=0; case "$TASK" in *[Tt]est*) IS_TEST=1 ;; esac
TEST_FAILED=0; TEST_SUMMARY=""

# copy_test_reports: pull every module's test reports/results back, set TEST_SUMMARY and TEST_FAILED.
copy_test_reports() {
  rsync -a --prune-empty-dirs --include='*/' --include='*/build/reports/tests/***' --include='*/build/test-results/***' --exclude='*' \
    "$MAC:$TREE/" "$REPO/" >>"$LOG" 2>&1 || true
  local t=0 f=0 k=0 xml n
  while IFS= read -r xml; do
    n="$(grep -o -m1 'tests="[0-9]*"' "$xml" | head -1 | tr -dc 0-9)"; t=$((t + ${n:-0}))
    n="$(grep -o -m1 'failures="[0-9]*"' "$xml" | head -1 | tr -dc 0-9)"; f=$((f + ${n:-0}))
    n="$(grep -o -m1 'errors="[0-9]*"' "$xml" | head -1 | tr -dc 0-9)"; f=$((f + ${n:-0}))
    n="$(grep -o -m1 'skipped="[0-9]*"' "$xml" | head -1 | tr -dc 0-9)"; k=$((k + ${n:-0}))
  done < <(find "$REPO" -path '*/build/test-results/*' -name 'TEST-*.xml' 2>/dev/null)
  TEST_FAILED=$f; TEST_SUMMARY="$t tests, $f failed, $k skipped"
  say "test summary: $TEST_SUMMARY"
}

ssh -o BatchMode=yes -o ConnectTimeout=8 "$MAC" true 2>/dev/null || fail MAC_UNREACHABLE "cannot ssh to $MAC (check tailscale and that the Mac is awake)"

if [ "$NO_BUILD" -eq 0 ]; then
  [ "$BUILD_ONLY" -eq 1 ] && [ "$IS_TEST" -eq 1 ] && { ssh -o BatchMode=yes "$MAC" "rm -rf ~/$TREE/*/build/reports/tests ~/$TREE/*/build/test-results" 2>/dev/null; find "$REPO" -path '*/build/test-results' -prune -exec rm -rf {} + 2>/dev/null; }
  say "syncing $NAME to $MAC:$STAGE"
  ssh -o BatchMode=yes "$MAC" "mkdir -p ~/$STAGE" || fail MAC_UNREACHABLE "could not create the staging dir on the Mac"
  rsync -a --delete --exclude .git --exclude build --exclude .gradle --exclude .kotlin \
    --exclude keystore.properties --exclude local.properties "$REPO"/ "$MAC:$STAGE"/ >>"$LOG" 2>&1 \
    || fail BUILD_FAILED "rsync to the Mac failed (see $LOG)"
  say "building $TASK on the Mac (queues behind another build; refuses if RAM is low)"
  ssh -o BatchMode=yes "$MAC" "chmod +x ~/$STAGE/gradlew ~/$STAGE/scripts/*.sh; ~/$STAGE/scripts/mac-build.sh --from ~/$STAGE $TASK" >"$LOG" 2>&1
  rc=$?
  [ "$BUILD_ONLY" -eq 1 ] && [ "$IS_TEST" -eq 1 ] && copy_test_reports
  case "$rc" in
    0) ;;
    75) fail BUILD_FAILED "gave up waiting for the Mac build lock (exit 75); retry later (log: $LOG)" ;;
    76) fail BUILD_FAILED "Mac refused: under 3.5 GB RAM available (exit 76); close apps or stop the emulator, then retry (log: $LOG)" ;;
    *) [ "$BUILD_ONLY" -eq 1 ] && [ "$IS_TEST" -eq 1 ] && [ "$TEST_FAILED" -gt 0 ] && fail TESTS_FAILED "$TEST_SUMMARY; see <module>/build/reports/tests (log: $LOG)"
       err="$(grep -m1 '^e: ' "$LOG" || grep -m1 -A1 'What went wrong' "$LOG" | tail -n1)"; fail BUILD_FAILED "${err:-build failed} (exit $rc, log: $LOG)" ;;
  esac
fi

if [ "$BUILD_ONLY" -eq 1 ]; then
  if [ "$IS_TEST" -eq 1 ]; then printf 'DONE %s %s\n' "$TEST_SUMMARY" "$SHA"; exit 0; fi
  mkdir -p "$REPO/app/build/outputs/apk"
  rsync -a --prune-empty-dirs --include='*/' --exclude='*universal*' --include='*.apk' --exclude='*' "$MAC:$TREE/app/build/outputs/apk/" "$REPO/app/build/outputs/apk/" >>"$LOG" 2>&1 \
    || fail NO_APK "task produced no APK to copy back (log: $LOG)"
  if [ -f "$REPO/$APK_REL" ]; then printf 'DONE %s %s\n' "$APK_REL" "$SHA"; exit 0; fi
  first="$(cd "$REPO" && find app/build/outputs/apk -name '*.apk' 2>/dev/null | head -1)"
  [ -n "$first" ] && { printf 'DONE %s %s\n' "$first" "$SHA"; exit 0; }
  fail NO_APK "the task finished but produced no APK under app/build/outputs/apk (log: $LOG)"
fi

SERIAL="$(ssh -o BatchMode=yes "$MAC" "$MAC_ADB devices | awk '/emulator-[0-9]+[[:space:]]+device/ {print \$1; exit}'" 2>/dev/null)"
[ -n "$SERIAL" ] || fail NO_DEVICE "no running emulator on the Mac; start it with 'mac-emu' in fish"
APK="$TREE/$APK_REL"
say "installing on $SERIAL"
out="$(ssh -o BatchMode=yes "$MAC" "$MAC_ADB -s $SERIAL install -r ~/$APK" 2>&1)"
printf '%s\n' "$out" >>"$LOG"
if ! grep -q '^Success' <<<"$out"; then
  if grep -q 'UPDATE_INCOMPATIBLE' <<<"$out"; then
    say "signature differs; re-signing a temp copy with the Mac debug key and retrying (no uninstall)"
    out="$(ssh -o BatchMode=yes "$MAC" "T=\$(mktemp -d); cp ~/$APK \$T/a.apk && $MAC_APKSIGNER sign --ks ~/.android/debug.keystore --ks-pass pass:android --key-pass pass:android \$T/a.apk && $MAC_ADB -s $SERIAL install -r \$T/a.apk; rm -r \$T" 2>&1)"
    printf '%s\n' "$out" >>"$LOG"
    grep -q '^Success' <<<"$out" || fail SIGNATURE_MISMATCH "installed app is signed with another key; restore the original keystore, do not uninstall (log: $LOG)"
  else
    fail INSTALL_FAILED "$(grep -m1 -E 'Failure|error' <<<"$out") (log: $LOG)"
  fi
fi
printf 'DONE %s %s\n' "$APK" "$SHA"
