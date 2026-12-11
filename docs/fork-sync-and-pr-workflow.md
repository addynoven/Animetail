# Fork sync & PR workflow

> Solo project update (2026-12-10): fork-only work no longer needs a PR. Commit to `custom` and `git push fork custom`. The PR steps below apply to upstream contributions only. See `docs/RULES.md`.

How `addynoven/NeonManga` (the fork) stays up to date with `Animetailapp/Animetail`
(upstream), why we never push to `master`, and how to finish a feature branch.

Source of truth for the automation: `.github/workflows/sync-upstream.yml`.

---

## 1. The branch model

| Branch | Lives on | Purpose | Who writes to it |
|---|---|---|---|
| `master` | fork + upstream | **Pure mirror of upstream `master`.** Never carries fork-only commits. | Only the sync workflow (fast-forward). Never by hand. |
| `custom` | fork (default branch) | **Our product branch.** Upstream + fork-only commits (Neon Manga branding, fork CI, release signing, docs, fork-only features like novel support). Release APKs are built from here. | Sync workflow (merge of `master`) and merged feature PRs. |
| `feat/*` | fork | Feature work. | Us. |

Git remotes in a local checkout:

- `origin` → `Animetailapp/Animetail` (upstream)
- `fork` → `addynoven/NeonManga` (our fork)

The GitHub default branch of the fork is `custom`, so a plain "new PR" on the fork
targets `custom`, not `master`.

**Why we don't push to `master`:** the workflow fast-forwards `master` with
`git merge --ff-only upstream/master`. If `master` ever gets a commit that upstream
doesn't have, the fast-forward fails and the sync stops. Keeping `master` identical to
upstream is what makes the sync safe and automatic.

## 2. What the weekly sync does

Workflow: **Weekly Safe Upstream Sync & Release**. Runs every Sunday 00:00 UTC
(`cron: 0 0 * * 0`) or on demand (Actions → *Run workflow*, with an optional
`publish_release` checkbox). It only runs on `addynoven/NeonManga`, never on upstream.

Steps, in order:

1. **Fast-forward `master`** from `Animetailapp/Animetail` and push it to the fork.
   Fails loudly if `master` has diverged.
2. **Test-merge `master` into `custom`** on a throwaway branch `sync/upstream-master`.
   - already contains upstream → status `uptodate`, nothing else happens
   - merges cleanly → status `clean`, branch pushed
   - conflicts → status `conflict`, merge aborted, **`custom` is left untouched**
3. **Build release APKs** (`./gradlew :app:assembleRelease`, JDK 21) when the merge was
   clean, or when `publish_release` was ticked. Signs with the keystore from secrets
   (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) if configured.
4. **Auto-update `custom`**: only if the build succeeded, push
   `sync/upstream-master` onto `custom` and delete the temp branch. A broken upstream
   change therefore never lands on `custom`.
5. **Publish a GitHub Release** tagged `custom-YYYY.MM.DD-<sha>` with the APKs.
6. **On conflict**: open an issue "Upstream sync conflict (date)" and fail the run.
   Note: the fork has Issues **disabled**, so that step itself errors; check the failed
   run instead of waiting for an issue.

Fixing a conflict by hand:

```bash
git fetch origin fork          # origin = upstream, fork = our fork
git checkout custom
git merge fork/master          # (after the workflow has fast-forwarded master)
# resolve conflicts, build, then:
git push fork custom
```

## 3. Two kinds of branch, two destinations

This is the part that causes confusion. A feature branch is **either** for the fork
only **or** meant for upstream, decided by what it was branched from.

| | Fork-only feature | Upstream contribution |
|---|---|---|
| Example | `feat/novel-support` | `feat/clean-entry-title` (upstream PR #593) |
| Branched from | `custom` | upstream `master` |
| Contains fork-only commits (rebrand, CI, release config)? | yes, inherited from `custom` | no, only the feature commits |
| Target repo / branch | `addynoven/NeonManga` ← `custom` | `Animetailapp/Animetail` ← `master` |

### Fork-only feature (e.g. novel support)

`feat/novel-support` sits 7 commits on top of `custom`. A compare against upstream
`master` (`Animetailapp/Animetail/compare/master...addynoven:feat/novel-support`) shows
29 commits because it drags along the Neon Manga rebrand, the removed upstream CI
workflows, release signing changes and the sync workflow itself. **Do not open that as an
upstream PR.** Upstream cannot and should not take those.

Instead, open the PR **inside the fork**, base `custom`:

```bash
gh pr create -R addynoven/NeonManga \
  --base custom --head feat/novel-support \
  --title 'feat(novel): LNReader plugin runtime, reader, Browse split' \
  --body-file <description.md>
```

Review, then merge into `custom` (squash or merge commit, our choice). The next weekly
sync carries it along automatically, since `custom` already contains it.

### Upstream contribution (e.g. clean entry title)

Branch from upstream `master`, keep the branch to feature commits only, push to the fork,
and open the PR against upstream:

```bash
git fetch origin
git checkout -b feat/my-thing origin/master
# ...commits...
git push fork feat/my-thing
gh pr create -R Animetailapp/Animetail --base master --head addynoven:feat/my-thing
```

Check before opening: `git log --oneline origin/master..feat/my-thing` should list only
the feature's own commits.

If upstream moves on and the PR needs updating, rebase onto `origin/master` and
force-push the feature branch. Never merge `custom` into it.

Once upstream merges it, the sync fast-forwards `master`, then merges `master` into
`custom`. Our feature arrives in `custom` through upstream, so delete the feature branch
and do **not** also merge it into `custom` by hand (that would double-apply it).

## 4. Closing out a PR, by case

| Situation | What to do |
|---|---|
| Fork-only PR (base `custom`) is reviewed | Merge into `custom`. Delete the branch. |
| Upstream PR merged | Do nothing to `custom`. Wait for the next sync (or run the workflow manually), then delete the feature branch locally and on the fork. |
| Upstream PR needs changes | Push fixes to the same branch (rebase on `origin/master` if it is stale). |
| Upstream PR rejected / abandoned | Close it. If we still want the feature in the app, re-target it as a fork-only PR into `custom`. |
| A PR was opened against the wrong base | Close it and open a fresh one with the right base. Example: #592 was closed and reopened as #593. |

Cleanup after merge:

```bash
git branch -d feat/my-thing
git push fork --delete feat/my-thing
```

## 5. Quick health checks

```bash
git fetch origin fork
git rev-list --left-right --count origin/master...fork/master   # should be "0 0"
git rev-list --left-right --count origin/master...fork/custom   # left = behind upstream, right = our fork-only commits
gh run list -R addynoven/NeonManga --limit 5                    # recent sync runs
```

- `fork/master` behind upstream (left number above 0) means the sync has not run yet. It
  can be triggered by hand from the Actions tab.
- `custom` should never be behind `master` for long after a successful run.

## 6. Current state (2026-12-10)

- `fork/master` and `fork/custom` are both 18 commits behind upstream `master` until the
  next sync run. `custom` is 22 commits ahead of upstream with fork-only work.
- `feat/novel-support`: 7 commits ahead of `custom`, none of them merged yet. Target the
  PR at `custom` (section 3).
- `feat/clean-entry-title`: open upstream PR #593 against `Animetailapp/Animetail`.
- Last workflow run: success (manual dispatch, 2026-12-08).
