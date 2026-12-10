# AGENTS.md

Read `docs/RULES.md` before doing anything. It covers the fork/branch model and the hard
rules (never push to `master`; fork-only work goes straight to `custom`; only upstream
contributions use a PR, branched from `origin/master`). Build commands and architecture
are in `CLAUDE.md`.

**Builds:** never run `./gradlew` directly. This PC is a live production server. Use `scripts/safe-build.sh <tasks>` (one build at a time, no daemon, memory-capped). See rule 13 in `docs/RULES.md`.

**Emulator install:** to build and install the debug APK on the Mac emulator, run `scripts/dev-install.sh` (uses safe-build; `--help` for options).
