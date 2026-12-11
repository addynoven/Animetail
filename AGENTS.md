# AGENTS.md

Read `docs/RULES.md` before doing anything. It covers the fork/branch model and the hard
rules (never push to `master`; fork-only work goes straight to `custom`; only upstream
contributions use a PR, branched from `origin/master`). Build commands and architecture
are in `CLAUDE.md`.

**Builds:** never run `./gradlew` directly. This PC is a live production server. Use `scripts/safe-build.sh <tasks>` (one build at a time, no daemon, memory-capped). See rule 13 in `docs/RULES.md`.

**Emulator install:** to build and install the debug APK on the Mac emulator, run `scripts/dev-install.sh` (uses safe-build; `--help` for options).

**Releases:** the only thing that builds a release is the `Release` workflow (`.github/workflows/release.yml`), and it only does so when `versionName` in `app/build.gradle.kts` changes on `custom`. To ship, bump `versionName` and `versionCode` together and push to `custom`; the release is tagged `v<versionName>-custom` with every APK attached, and an existing tag is never rebuilt. Do not bump the version unless the owner asks for a release. The weekly `sync-upstream.yml` only merges and compile-checks, it never publishes. Never run a local release build to publish, and never put keystore or password values in the repo or in logs (CI reads `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` from repository secrets). Details: `docs/releasing.md`.

**README:** keep `README.md` written for ordinary manga and anime readers, not programmers: download steps, what the app does, how to report a problem. Developer and maintainer notes go in `docs/`.

**Branding:** nothing user-visible may say Animetail (strings in every locale, icons, links, User-Agents, file names). The app is Neon Manga and the repo is `addynoven/NeonManga`. The application id is `com.neonmanga.app` (changed from the old id on 2026-12-11 at the owner's request; installs under the old id do not update to it and need a backup restore). Only these may keep the old name, because changing them breaks compatibility: the `animetail://` link scheme and tracker redirect URIs, the signing-key constant `ANIMETAIL_SIGNATURE`, the `Animetail: ` prefix stripping for extension names, the original Discord status app, and credits to the upstream project in `README.md`, `NOTICE` and `LICENSE`. The Support page, donation popup and upstream Discord/Patreon links are removed on purpose; do not add them back.
