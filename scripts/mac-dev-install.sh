#!/usr/bin/env bash
# Build the debug APK ON THE MAC (fast, and off this production server) and install it on the Mac emulator.
#
# Run from any worktree root of this repo:  scripts/mac-dev-install.sh [--task <gradle-task>] [--no-build] [--help]
# How: rsync this worktree to the Mac staging dir, run scripts/mac-build.sh there (one build at a time, RAM-guarded,
# no daemon, 5-minute reaper), then adb install on the Mac itself. No SSH adb tunnel is needed.
#
# Output contract: progress to stderr; stdout ends with exactly one line:
#   DONE <apk> <short sha>        (exit 0)
#   ERROR <CODE> <reason>         (exit 1)    codes: NOT_IN_REPO, BAD_ARGS, MAC_UNREACHABLE, BUILD_FAILED, NO_DEVICE,
#                                                    SIGNATURE_MISMATCH, INSTALL_FAILED
# Never uninstalls the app (that would wipe its data) and never prints keystore contents.
set -uo pipefail

MAC="${MAC_HOST:-neon@macbook-air}"
MAC_ADB="/opt/homebrew/share/android-commandlinetools/platform-tools/adb"
MAC_APKSIGNER="/opt/homebrew/share/android-commandlinetools/build-tools/37.0.0/apksigner"
PKG="com.neonmanga.app.dev"
APK_REL="app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
TASK=":app:assembleDebug"
NO_BUILD=0

say() { printf '[mac-dev-install] %s\n' "$*" >&2; }
fail() { local c="$1"; shift; printf 'ERROR %s %s\n' "$c" "$(printf '%s' "$*" | tr '\r\n' '  ')"; exit 1; }

while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) sed -n '2,12p' "$0"; exit 0 ;;
    --no-build) NO_BUILD=1; shift ;;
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

ssh -o BatchMode=yes -o ConnectTimeout=8 "$MAC" true 2>/dev/null || fail MAC_UNREACHABLE "cannot ssh to $MAC (check tailscale and that the Mac is awake)"

if [ "$NO_BUILD" -eq 0 ]; then
  say "syncing $NAME to $MAC:$STAGE"
  ssh -o BatchMode=yes "$MAC" "mkdir -p ~/$STAGE" || fail MAC_UNREACHABLE "could not create the staging dir on the Mac"
  rsync -a --delete --exclude .git --exclude build --exclude .gradle --exclude .kotlin \
    --exclude keystore.properties --exclude local.properties "$REPO"/ "$MAC:$STAGE"/ >>"$LOG" 2>&1 \
    || fail BUILD_FAILED "rsync to the Mac failed (see $LOG)"
  say "building $TASK on the Mac (queues behind another build; refuses if RAM is low)"
  ssh -o BatchMode=yes "$MAC" "chmod +x ~/$STAGE/gradlew ~/$STAGE/scripts/*.sh; ~/$STAGE/scripts/mac-build.sh --from ~/$STAGE $TASK" >"$LOG" 2>&1
  rc=$?
  case "$rc" in
    0) ;;
    75) fail BUILD_FAILED "gave up waiting for the Mac build lock (exit 75); retry later (log: $LOG)" ;;
    76) fail BUILD_FAILED "Mac refused: under 3.5 GB RAM available (exit 76); close apps or stop the emulator, then retry (log: $LOG)" ;;
    *) err="$(grep -m1 '^e: ' "$LOG" || grep -m1 -A1 'What went wrong' "$LOG" | tail -n1)"; fail BUILD_FAILED "${err:-build failed} (exit $rc, log: $LOG)" ;;
  esac
fi

SERIAL="$(ssh -o BatchMode=yes "$MAC" "$MAC_ADB devices | awk '/emulator-[0-9]+[[:space:]]+device/ {print \$1; exit}'" 2>/dev/null)"
[ -n "$SERIAL" ] || fail NO_DEVICE "no running emulator on the Mac; start it with 'mac-emu' in fish"
APK="dev/NeonManga/$APK_REL"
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
