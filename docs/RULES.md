# Project rules (read this first)

Single source of truth for any new session, human or agent. `CLAUDE.md` and `AGENTS.md`
point here. Details of the sync automation: `docs/fork-sync-and-pr-workflow.md`.
Shipped features: `docs/feature-decisions.md`. Backlog: `todo.md`.

## 1. What this project is

"Neon Manga": a personal, solo-maintained fork `addynoven/NeonManga` of
`Animetailapp/Animetail` (an Aniyomi/Mihon derivative). Reads manga, watches anime, reads
novels (LNReader JS plugins), with TachiyomiSY / Komikku / J2K features ported in.
Package `com.dark.animetailv2`. Architecture and build commands are in `CLAUDE.md`.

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
6. Work is not done until it builds (via `scripts/safe-build.sh`, rule 13) and has been checked on a device (see `todo.md`).
   Batch features, build once.
7. Commits: conventional commits with scope (`feat(novel): ...`, `fix(browse): ...`).
8. Don't commit secrets. `keystore.properties` and keystores are gitignored.
9. Features that exist twice (manga and anime) usually need both sides.
10. New default-on behaviour stays lean; power-user features go behind opt-in toggles
    under Settings → Power-user.
11. When porting from SY/Komikku/J2K, read their source, not their README.
12. Update `docs/feature-decisions.md` and `todo.md` when shipping a feature.
13. **This PC is a live production server and must never go down, sleep or thrash.**
    Never run `./gradlew` directly, and never run more than one build at a time.
    Use `scripts/safe-build.sh <tasks>` (or the system-wide `safe-gradle <tasks>`, same lock) for every build, test or lint run. It takes a
    machine-wide lock (a second build waits), runs with no daemon, a 3 GB heap cap, low CPU
    and IO priority, and refuses to start when less than ~4.5 GB RAM is available.
    Enforcement is automatic: plain `./gradlew` in this repo routes itself through
    `safe-build.sh`, and a system-wide Gradle init script
    (`~/.gradle/init.d/10-safe-gradle-guard.init.gradle`) stops any other unguarded Gradle
    run with a clear "BUILD BLOCKED" message (IDE and CI are allowed). Humans can bypass
    with `ALLOW_UNSAFE_GRADLE=1`; agents must never. Keep the 5-minute idle-daemon timeout
    in `~/.gradle/gradle.properties`.
    To build and install the debug APK on the Mac emulator, run `scripts/dev-install.sh` (it goes through `safe-build.sh`).
    Batch work and build once. Do not start parallel workers that each build. If a build is
    refused or waits, wait; do not bypass the script. Check `syshealth --json` before a big
    build. History: on 2026-12-10 two workers built at once and spawned up to four 4 GB
    Gradle daemons (CPU ~95°C, 84% RAM, swap used) and almost took the server down.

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
