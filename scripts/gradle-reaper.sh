#!/usr/bin/env bash
# Mac only (run by launchd every 5 minutes): when no mac-build is running, kill any stray Gradle/Kotlin daemon.
LOCK="/tmp/mac-gradle.lock.d"
if [ -d "$LOCK" ]; then
  owner="$(cat "$LOCK/pid" 2>/dev/null || true)"
  if [ -n "$owner" ] && kill -0 "$owner" 2>/dev/null; then exit 0; fi
  /bin/rm -r "$LOCK" 2>/dev/null
fi
pkill -f 'org.gradle.launcher.daemon.bootstrap.GradleDaemon' 2>/dev/null
pkill -f 'KotlinCompileDaemon' 2>/dev/null
pkill -f 'org.gradle.wrapper.GradleWrapperMain' 2>/dev/null
exit 0
