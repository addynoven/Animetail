# CLAUDE.md

**Read `docs/RULES.md` first.** It holds the branch model and hard rules (never push to `master`; fork-only work is pushed straight to `custom`, no PR; PRs are only for upstream contributions branched from `origin/master`).

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

"Neon Manga": a personal fork (`addynoven/NeonManga`) of Animetail (`Animetailapp/Animetail`), which is itself an Aniyomi/Mihon derivative. It reads manga, watches anime, and (merged into `custom`) reads novels. It also carries TachiyomiSY, Komikku and J2K features. Package `com.dark.animetailv2` (debug adds `.dev`; the `nightly` build type adds `.debug`).

## Commands

**Builds follow the mode in `~/.config/neonmanga-build-mode` (`pc` or `mac`; missing = `mac`; the owner flips it, never edit it). Current mode: `pc`.** This PC is a live production server: build with `scripts/safe-build.sh "<gradle tasks>"` from your worktree root (e.g. `:app:assembleDebug`, or `":app:testDebugUnitTest :domain:test"`; `./gradlew` and `scripts/dev-install.sh` route through it). One build at a time, never in parallel; it uses cores 0-5, 2 workers, no daemon, and will not start above 75C (waits up to 2 min, then exit 78: wait and retry). In `mac` mode they refuse (exit 77) and you use `scripts/mac-dev-install.sh --build-only --task "<gradle tasks>"` instead. Never install on an emulator unless the owner says it is free. See rule 13 in `docs/RULES.md`. The `./gradlew` examples below are only task names to pass to it.

Gradle wrapper, multi-module Android build (AGP 9.x, Kotlin, Compose).

- Debug APK: `./gradlew :app:assembleDebug` (a product flavor may also be needed; check `./gradlew :app:tasks`)
- Release APK (what CI runs): `./gradlew :app:assembleRelease`. It signs with `keystore.properties` if present.
- Unit tests: `./gradlew :app:testDebugUnitTest`. A single test: `./gradlew :app:testDebugUnitTest --tests "eu.kanade.*.SomeTest"`. Other modules: `./gradlew :domain:test`, and so on.
- Format/lint: `./gradlew spotlessCheck` / `spotlessApply`. The root task also delegates to the `gradle/build-logic` included build.
- `todo.md` says features are batched. Implement several, build once, install once, and test on a real device. Nothing counts as done until it is verified on a device.

## Architecture

Mihon-style layering across modules (see `settings.gradle.kts`):

- `app`: Android app. Almost all UI and wiring lives here, mainly under `eu.kanade.tachiyomi` (`ui/`, `data/`, `source/`, `extension/`) and `eu.kanade.presentation` (Compose screens). Also `eu.kanade.domain` (app-level interactors) and `mihon/` (Mihon-origin features: `feature`, `core`, `data`, `domain`, `graphql`). Most of the app is a Voyager-style `Tab`/`Screen` + ScreenModel.
- `domain`: business logic, models and interactors. `data`: SQLDelight repositories. There are **two separate DB schemas**: `data/src/main/sqldelight` (manga) and `data/src/main/sqldelightanime` (anime), each with its own `migrations/`. Any schema change needs a migration in the right one.
- `source-api`, `source-local`: extension source interfaces and local-source implementations.
- `core/*` (`common`, `archive`, `metro`, `navigation`), `core-metadata`, `presentation-core`, `presentation-widget`, `telemetry`, `macrobenchmark`. DI uses Metro (`core:metro`).
- `i18n`, `i18n-aniyomi`, `i18n-tail`: string resources. Fork additions go in `i18n-tail`, the "TAIL" section in `settings.gradle.kts`.
- Version catalogs: `libs`, plus `aniyomilibs` (`gradle/aniyomi.versions.toml`) and `mihonx` (`gradle/mihon.versions.toml`). Build conventions are in `gradle/build-logic`.

Everything exists twice, **manga and anime** (e.g. `ui/browse/manga` vs `ui/browse/anime`, `MangaLibraryTab`, `Anime…`). A feature usually has to be implemented or checked on both sides.

### Novel support (in `custom`, mostly done)

Novels are not an extension-APK source. They use LNReader JS plugins.

- `eu/kanade/tachiyomi/source/novel/`: `NovelSource`, `LnReaderNovelSource`, `LnReaderPluginStore`. Plugins run in an embedded QuickJS runner (`LnReaderQuickJsRunner`) or a WebView runner (`LnReaderWebViewRunner`). Plugin HTML parsing goes through htmlparser2, and `onend()` has to be called for script-based chapters.
- `ui/browse/novel/NovelPluginsTab.kt` and `ui/reader/NovelReaderActivity.kt` (with a TTS service and an LNReader-style 3-tab settings sheet).
- Browse is split into Watch / Manga / Novel. Main navigation tabs are Watch/Read, with On Demand/Live and Manga/Novels sub-tabs.

## Fork conventions

- Product philosophy (`todo.md`): the default experience stays lean (Mihon/SY-like). Komikku/J2K power-user features go behind opt-in toggles under **Settings → Power-user**, off by default.
- `docs/feature-decisions.md` is the authoritative record of shipped features (T-xx IDs, source fork, commit, default). `docs/forks-feature-study.md` is the older gap scan and is partly superseded. Update `feature-decisions.md` and `todo.md` when shipping fork features.
- When porting from SY/Komikku/J2K, check the upstream fork's source rather than its README. The studies found wrong claims that way.
- Upstream sync is a weekly GitHub Action (`.github/workflows/sync-upstream.yml`). It fast-forwards `master` from `Animetailapp/Animetail` and merges it into `custom`. **Never commit to `master`.** Fork-only work is committed to `custom` and pushed with `git push fork custom` (solo project, no PR needed). Details: `docs/RULES.md`, `docs/fork-sync-and-pr-workflow.md`.
- Releases: only `.github/workflows/release.yml` builds one, and only when `versionName` in `app/build.gradle.kts` changes on `custom`. Bump `versionName` and `versionCode` together, push to `custom`, and it publishes tag `v<versionName>-custom` with all APKs (an existing tag is never rebuilt). Do not bump the version unless the owner asks for a release. `sync-upstream.yml` only merges and compile-checks; it publishes nothing. Signing comes from the repository secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`; never commit keystore values. Details: `docs/releasing.md`.
- `README.md` is for ordinary manga and anime readers, not programmers (download steps, what the app does, reporting problems). Keep developer and maintainer notes in `docs/`.
- Commit messages use conventional commits with a scope, e.g. `feat(novel): ...`, `fix(browse): ...`.

**Branding:** nothing user-visible may say Animetail (strings in every locale, icons, links, User-Agents, file names). The app is Neon Manga and the repo is `addynoven/NeonManga`. The application id is `com.neonmanga.app` (changed from the old id on 2026-12-11 at the owner's request; installs under the old id do not update to it and need a backup restore). Only these may keep the old name, because changing them breaks compatibility: the `animetail://` link scheme and tracker redirect URIs, the signing-key constant `ANIMETAIL_SIGNATURE`, the `Animetail: ` prefix stripping for extension names, the original Discord status app, and credits to the upstream project in `README.md`, `NOTICE` and `LICENSE`. The Support page, donation popup and upstream Discord/Patreon links are removed on purpose; do not add them back.
