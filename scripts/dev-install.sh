#!/usr/bin/env bash
# LEGACY: builds on THIS PC, which is no longer allowed (live production server). Use scripts/mac-dev-install.sh --build-only
# to build on the Mac, and install on the emulator only when the owner says it is free. Only --no-build/--dry-run still work here.
# (Old description:) Build the debug APK through scripts/safe-build.sh and install it on the Mac emulator.
#
# Run from any worktree of this repo:  scripts/dev-install.sh [options]
#   --task <gradle-task>  Gradle task to build (default :app:assembleDebug)
#   --no-build            skip the build, install the APK that is already there
#   --dry-run             print the steps without running anything (no build, no adb)
#   -h, --help            show this help
#
# Output contract: progress goes to stderr. stdout ends with exactly one line:
#   DONE <apk path> <short sha>          (exit 0)
#   ERROR <CODE> <reason and the fix>    (exit 1)
# Full build output goes to build/dev-install.log; on a build error the ERROR line names it.
#
# Never uninstalls the app (that wipes the owner's data) and never prints keystore.properties.
set -uo pipefail

SERIAL="127.0.0.1:5556"                  # Mac emulator, adb-forwarded (see mac-emu in ~/.config/fish/config.fish)
PKG="com.neonmanga.app.dev"           # debug package
APK_REL="app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"   # arm64 only; the armeabi-v7a APK fails with NO_MATCHING_ABIS
KEYSTORE_SRC="/storage/programs/android/kotlin/Animetail/keystore.properties"
DEFAULT_TASK=":app:assembleDebug"

usage() {
  cat <<EOF
Usage: scripts/dev-install.sh [--task <gradle-task>] [--no-build] [--dry-run] [--help]

Builds the debug APK through scripts/safe-build.sh and installs it on the Mac emulator
($SERIAL, package $PKG). Run it from any worktree root.

  --task <t>   Gradle task to build (default $DEFAULT_TASK)
  --no-build   install the existing $APK_REL without building
  --dry-run    print the steps only; nothing is built, connected or installed
  -h, --help   this help

Last stdout line: "DONE <apk> <sha>" (exit 0) or "ERROR <CODE> <reason>" (exit 1).
Codes: NOT_IN_REPO, BAD_ARGS, NO_DEVICE, NO_KEYSTORE, NO_APK, BUILD_FAILED,
       ABI_MISMATCH, SIGNATURE_MISMATCH, INSTALL_FAILED.
EOF
}

say() { printf '[dev-install] %s\n' "$*" >&2; }

# fail CODE reason... : one ERROR line on stdout, exit 1.
fail() {
  local code="$1"; shift
  local reason
  reason="$(printf '%s' "$*" | tr '\r\n' '  ' | sed -e 's/  */ /g' -e 's/ *$//')"
  printf 'ERROR %s %s\n' "$code" "$reason"
  exit 1
}

NO_BUILD=0
DRY=0
TASK="$DEFAULT_TASK"
while [ $# -gt 0 ]; do
  case "$1" in
    -h|--help) usage; exit 0 ;;
    --no-build) NO_BUILD=1; shift ;;
    --dry-run) DRY=1; shift ;;
    --task)
      [ $# -ge 2 ] && [ -n "$2" ] || fail BAD_ARGS "--task needs a Gradle task, e.g. --task :app:assembleDebug"
      TASK="$2"; shift 2 ;;
    --task=*)
      TASK="${1#--task=}"
      [ -n "$TASK" ] || fail BAD_ARGS "--task needs a Gradle task, e.g. --task=:app:assembleDebug"
      shift ;;
    *) fail BAD_ARGS "unknown argument '$1'; run scripts/dev-install.sh --help" ;;
  esac
done

REPO="$(git rev-parse --show-toplevel 2>/dev/null)" || fail NOT_IN_REPO "run this from a worktree of the Animetail repo"
SHA="$(git -C "$REPO" rev-parse --short HEAD 2>/dev/null)" || SHA="unknown"
APK="$REPO/$APK_REL"
LOG="$REPO/build/dev-install.log"

device_state() { adb -s "$SERIAL" get-state 2>/dev/null | tr -d '\r'; }

# check_device: make sure the emulator answers on $SERIAL, connecting once if it does not.
check_device() {
  command -v adb >/dev/null 2>&1 || fail NO_DEVICE "adb is not installed (expected /usr/bin/adb)"
  local i
  for i in 1 2 3; do
    [ "$(device_state)" = device ] && return 0
    say "$SERIAL is not ready; adb connect (attempt $i)"
    if [ "$(device_state)" = offline ]; then adb disconnect "$SERIAL" >/dev/null 2>&1; fi
    adb connect "$SERIAL" >/dev/null 2>&1
    sleep 2
  done
  [ "$(device_state)" = device ] && return 0
  fail NO_DEVICE "emulator not reachable at $SERIAL; start it with 'mac-emu' in fish (boots the Mac emulator and the SSH tunnel), then rerun"
}

# ensure_keystore: copy keystore.properties into this worktree when it is missing (contents are never printed).
ensure_keystore() {
  [ -f "$REPO/keystore.properties" ] && return 0
  [ -f "$KEYSTORE_SRC" ] || fail NO_KEYSTORE "keystore.properties is missing in $REPO and there is no source at $KEYSTORE_SRC; do not create a new key, restore the original file"
  cp "$KEYSTORE_SRC" "$REPO/keystore.properties" && chmod 600 "$REPO/keystore.properties" \
    || fail NO_KEYSTORE "could not copy $KEYSTORE_SRC to $REPO/keystore.properties"
  say "copied keystore.properties into this worktree (contents not shown)"
}

# first_error: the most useful single line from the build log.
first_error() {
  local l
  l="$(grep -m1 '^e: ' "$LOG" 2>/dev/null || true)"
  [ -n "$l" ] || l="$(grep -m1 -A1 'What went wrong' "$LOG" 2>/dev/null | tail -n1 || true)"
  [ -n "$l" ] || l="$(grep -m1 -E 'error:|FAILURE:' "$LOG" 2>/dev/null || true)"
  printf '%s' "${l:-no error line found}"
}

run_build() {
  local mode
  mode="$(tr -d '[:space:]' <"${NEONMANGA_BUILD_MODE_FILE:-$HOME/.config/neonmanga-build-mode}" 2>/dev/null || true)"
  if [ "$mode" != "pc" ] && [ "${ALLOW_PC_BUILD:-}" != "1" ]; then
    fail BUILD_FAILED "build mode is mac (~/.config/neonmanga-build-mode): do not build on this PC. Run: scripts/mac-dev-install.sh --build-only --task $TASK (builds on the Mac, copies the APK back, no emulator). See docs/RULES.md rule 13"
  fi
  mkdir -p "$REPO/build"
  say "building $TASK through scripts/safe-build.sh (log: $LOG); this can queue behind another build"
  "$REPO/scripts/safe-build.sh" "$TASK" >"$LOG" 2>&1
  local rc=$?
  case "$rc" in
    0) ;;
    75) fail BUILD_FAILED "safe-build gave up waiting for the build lock (exit 75); retry later (full log: $LOG)" ;;
    76) fail BUILD_FAILED "safe-build refused: under 4.5 GB RAM free (exit 76); free memory, then retry (full log: $LOG)" ;;
    78) fail BUILD_FAILED "safe-build refused: CPU stayed above 75C for 2 minutes (exit 78); let it cool, then retry (full log: $LOG)" ;;
    *) fail BUILD_FAILED "$(first_error) (exit $rc, full log: $LOG); fix the first error and rerun" ;;
  esac
  [ -f "$APK" ] || fail NO_APK "build finished but $APK_REL is missing; check the task (full log: $LOG)"
}

# resign_and_install: the installed app was signed with the standard Android debug key
# (built without keystore.properties). Re-sign a temp copy with ~/.android/debug.keystore and
# update in place (adb install -r, never an uninstall). Returns only if this did not work.
resign_and_install() {
  local ks="$HOME/.android/debug.keystore" signer tmp out
  signer="$(ls -d "${ANDROID_HOME:-/nonexistent}"/build-tools/*/apksigner /storage/android/Sdk/build-tools/*/apksigner "$HOME"/Android/Sdk/build-tools/*/apksigner 2>/dev/null | sort -V | tail -n1)"
  [ -f "$ks" ] && [ -n "$signer" ] || return 0
  tmp="$(mktemp -d)"
  cp "$APK" "$tmp/app.apk"
  if "$signer" sign --ks "$ks" --ks-pass pass:android --key-pass pass:android "$tmp/app.apk" >>"$LOG" 2>&1; then
    say "installed app uses the Android debug key; re-signed a temp copy with it and retrying (no uninstall)"
    out="$(adb -s "$SERIAL" install -r "$tmp/app.apk" 2>&1)"
    printf '%s\n' "$out" >>"$LOG"
    rm -rf "$tmp"
    if grep -q '^Success' <<<"$out"; then
      printf 'DONE %s %s (re-signed with the Android debug key)\n' "$APK" "$SHA"
      exit 0
    fi
    return 0
  fi
  rm -rf "$tmp"
  return 0
}

install_apk() {
  [ -f "$APK" ] || fail NO_APK "$APK_REL not found; run without --no-build first"
  check_device
  say "installing $PKG on $SERIAL"
  local out rc
  out="$(adb -s "$SERIAL" install -r "$APK" 2>&1)"
  rc=$?
  printf '%s\n' "$out" >>"$LOG"
  if [ "$rc" -eq 0 ] && grep -q '^Success' <<<"$out"; then
    return 0
  fi
  case "$out" in
    *INSTALL_FAILED_NO_MATCHING_ABIS*)
      fail ABI_MISMATCH "the APK has no arm64-v8a native libs; install $APK_REL, not the armeabi-v7a APK" ;;
    *INSTALL_FAILED_UPDATE_INCOMPATIBLE*)
      resign_and_install
      fail SIGNATURE_MISMATCH "the installed $PKG is signed with a different key; do NOT uninstall it (that wipes the owner's data). Automatic re-sign with the Android debug key did not work. If the installed app is signed with your release key instead, restore keystore.properties from $KEYSTORE_SRC into this worktree and rebuild" ;;
    *)
      local detail
      detail="$(printf '%s\n' "$out" | grep -m1 -E 'Failure|failed|error' || true)"
      fail INSTALL_FAILED "${detail:-adb install did not report Success} (full log: $LOG)" ;;
  esac
}

if [ "$DRY" -eq 1 ]; then
  say "dry-run: nothing will be executed"
  say "1. adb -s $SERIAL get-state; if not 'device', adb connect $SERIAL (up to 3 tries)"
  if [ "$NO_BUILD" -eq 0 ]; then
    say "2. ensure $REPO/keystore.properties (copy from $KEYSTORE_SRC if missing)"
    say "3. $REPO/scripts/safe-build.sh $TASK > $LOG 2>&1"
  else
    say "2-3. skipped (--no-build)"
  fi
  say "4. check the device again, then adb -s $SERIAL install -r $APK"
  printf 'DONE %s %s (dry-run)\n' "$APK" "$SHA"
  exit 0
fi

check_device
if [ "$NO_BUILD" -eq 0 ]; then
  ensure_keystore
  run_build
else
  say "--no-build: skipping the build"
fi
install_apk
say "installed $PKG"
printf 'DONE %s %s\n' "$APK" "$SHA"
exit 0
