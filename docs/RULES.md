# Project rules (read this first)

Single source of truth for any new session, human or agent. `CLAUDE.md` and `AGENTS.md`
point here. Details of the sync automation: `docs/fork-sync-and-pr-workflow.md`.
Shipped features: `docs/feature-decisions.md`. Backlog: `todo.md`.

## 1. What this project is

"Neon Manga": a personal, solo-maintained fork `addynoven/NeonManga` of
`Animetailapp/Animetail` (an Aniyomi/Mihon derivative). Reads manga, watches anime, reads
novels (LNReader JS plugins), with TachiyomiSY / Komikku / J2K features ported in.
Package `com.neonmanga.app`. Architecture and build commands are in `CLAUDE.md`.

## 2. Remotes and branches

| Name | Meaning |
|---|---|
| remote `origin` | `Animetailapp/Animetail` (upstream) |
| remote `fork` | `addynoven/NeonManga` (ours) |
| `master` | Mirror of upstream. **Never commit or push to it.** Only the sync workflow touches it (`--ff-only`). |
| `custom` | **Our product branch and the fork's default.** Upstream + fork-only work. Releases are built from it. |
| `feat/*` | Optional short-lived work branches. |

## 3. Hard rules

1. **Never push to `master`.** A single extra commit breaks the sync's fast-forward.
2. **Fork-only work goes to `custom`.** Solo project: no PR needed. Commit on `custom`
   (or merge a `feat/*` branch into it locally) and `git push fork custom`.
3. **Upstream contributions are the only case for a PR.** Branch from `origin/master`
   (never from `custom`), include only the feature's commits, push to `fork`, open the PR
   against `Animetailapp/Animetail` base `master`. Check with
   `git log --oneline origin/master..<branch>`: it must not contain rebrand, CI or release
   commits. Never open a PR from a `custom`-based branch to upstream.
4. **Never merge `custom` into an upstream-bound branch**, and never merge such a branch
   into `custom` by hand after upstream accepts it: it arrives via the sync.
5. **Don't force-push `custom` or `master`.** Force-push is fine only on your own
   upstream-PR feature branch after a rebase.
6. Work is not done until it builds (on the Mac via `scripts/mac-dev-install.sh --build-only`, rule 13) and has been checked on a device (see `todo.md`).
   Batch features, build once.
7. Commits: conventional commits with scope (`feat(novel): ...`, `fix(browse): ...`).
8. Don't commit secrets. `keystore.properties` and keystores are gitignored.
9. Features that exist twice (manga and anime) usually need both sides.
10. New default-on behaviour stays lean; power-user features go behind opt-in toggles
    under Settings → Power-user.
11. When porting from SY/Komikku/J2K, read their source, not their README.
12. Update `docs/feature-decisions.md` and `todo.md` when shipping a feature.
13. **Builds follow one switch: the file `~/.config/neonmanga-build-mode`, containing `pc` or
    `mac` (a missing file means `mac`).** This PC is a live production server (a build drove the
    CPU to 101C on 2026-12-12), so the owner flips the switch; agents never edit the file and never
    use `ALLOW_PC_BUILD=1` (human-only override). `scripts/safe-build.sh`, the `./gradlew`
    wrapper routing, `scripts/dev-install.sh`, `~/.local/bin/safe-gradle` and the system-wide init
    script all read it.
    **`pc` mode (current):** build from your worktree root with
    `scripts/safe-build.sh :app:assembleDebug` (or `":app:testDebugUnitTest :domain:test"`).
    One build at a time machine-wide (a lock; later builds queue), never in parallel workers.
    Heat protection: cores 0-5 only, `--max-workers=2`, no daemon, 3 GB heap, low priority, needs
    4.5 GB free RAM, and it will not start above 75C: it waits up to 2 minutes for the CPU to
    cool, then exits 78 (wait and retry, do not bypass). Nothing kills a running build.
    **`mac` mode:** all of those refuse (exit 77). Build and test on the Mac (neon@macbook-air)
    with `scripts/mac-dev-install.sh --build-only --task :app:assembleDebug` (or
    `--task ":app:testDebugUnitTest :domain:test"`). It rsyncs the worktree to the Mac, builds
    there through `scripts/mac-build.sh` (one at a time, RAM-guarded, no daemon), then copies the
    APK back to `app/build/outputs/apk/debug/app-arm64-v8a-debug.apk` (or the test reports to
    `<module>/build/reports/tests`). Last stdout line: `DONE <path> <sha>` or
    `ERROR <CODE> <reason>`. A cold Mac build takes ~20 minutes, a warm one a few.
    In either mode: never install on an emulator (plain `scripts/mac-dev-install.sh` without
    `--build-only`, adb to the Mac) unless the owner says it is free; it may be running a long
    UI check. Batch work and build once; never start parallel workers that each build.
    History: on 2026-12-10 two workers built at once and spawned four 4 GB Gradle daemons, and
    on 2026-12-12 a build hit 101C.

## 4. Weekly sync, in one paragraph

`.github/workflows/sync-upstream.yml` runs Sundays 00:00 UTC (or manually: Actions →
*Weekly Safe Upstream Sync & Release*). It fast-forwards `master` from upstream,
test-merges it into `custom`, builds the release APK, and only if that succeeds updates
`custom` and publishes a release `custom-YYYY.MM.DD-<sha>`. On conflict it leaves `custom`
untouched and the run fails (its "open issue" step also fails because Issues are disabled
on the fork: look at the failed run, not for an issue).

Manual conflict fix:

```bash
git fetch origin fork
git worktree add ../sync-tmp fork/custom && cd ../sync-tmp   # or use a clean checkout
git merge origin/master        # resolve; for strings.xml-style additions keep both sides
git commit && git push fork HEAD:custom
```

Seen so far: `i18n-tail/.../strings.xml` conflicts because both sides append strings at
the same spot; keep both blocks. Verify with `xmllint --noout`.

## 5. Health check

```bash
git fetch origin fork
git rev-list --left-right --count origin/master...fork/master   # expect 0 0
git rev-list --left-right --count origin/master...fork/custom   # left = behind upstream (aim 0), right = our commits
gh run list -R addynoven/NeonManga --limit 5
```

## 6. Current state (update when it changes)

- 2026-12-10: novel support merged into `custom` (PR #1). Upstream synced into `custom`
  by hand after the first workflow run hit a `strings.xml` conflict.
- Open upstream PR: #593 `feat/clean-entry-title` (base `master`).
- Novel support is mostly done, small updates remain.
- Not yet verified: a release build of `custom` after the merge, and device testing.
