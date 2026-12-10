# Neon Manga — TODO / Batch Work Queue

> **How we work here:** items pile up in this file first, then we implement them **as one batch**,
> build **once**, install on the test device **once**, and test everything in a single session.
> Nothing in this file is "done" until it has been verified on a real device.
>
> **Product philosophy:** **Lean & simple by default** (Mihon + TachiyomiSY feel). All **Komikku / J2K power-user features** live behind **opt-in Settings toggles** (off by default) so casual users keep a clean UI and power users can enable what they want.

---

## Queue

| ID | Title | Area | Source | Default | Status |
|---|---|---|---|---|---|
| T-01 | Trust all / batch-trust extensions in one tap | Extensions · Trust | Custom | Always on | ✅ In use (6 h daily use, 2026-12-08) |
| T-02 | Extension store health audit (remove dead Suwayomi, etc.) | Extensions · Stores | Audit | Always on | ✅ In use (6 h daily use, 2026-12-08) |
| T-03 | Seed anime extension stores by default (anime tab is empty) | Extensions · Anime | Audit | Always on | ✅ In use (6 h daily use, 2026-12-08) |
| T-04 | Saved-search chips on Manga + SY menu on Anime (`G1`) | Browse · Search | SY | On | ✅ In use (6 h daily use, 2026-12-08) |
| T-05 | Manga Feed tab & `SourceFeedScreen` (`G6`) | Browse · Feed | SY | On | ✅ In use (6 h daily use, 2026-12-08) |
| T-06 | Bulk favourite in Browse via top-bar toggle (`G5`) | Browse · Multi-select | Komikku | On | ✅ In use (6 h daily use, 2026-12-08) |
| T-07 | Clean titles — strip `[...]` / `(...)` tags in entry edit (`G3`) | Entry · Metadata | SY | On (action) | ✅ In use (6 h daily use, 2026-12-08) |
| T-08 | Merge multiple entries into one unified entry (`G7`) | Library · Merge | SY | On (action) | ✅ In use (6 h daily use, 2026-12-08) |
| T-09 | External Recommendations (`exh/recs/` AniList/MAL + search) (`G8-B`) | Entry · Discovery | SY | On (button) | ✅ In use (6 h daily use, 2026-12-08) |
| T-10 | Library update-error screen with 1-tap migrate (`G12`) | More · Updates | Komikku | More | ✅ In use (6 h daily use, 2026-12-08) |
| T-11 | Drag & drop manual library sorting (`G13`) | Library · Sort | J2K | Sort mode | ✅ In use (6 h daily use, 2026-12-08) |
| T-12 | Collapsible categories in vertical library (`G17`) | Library · Power-user | J2K | Off (Settings toggle) | ✅ In use (6 h daily use, 2026-12-08) |
| T-13 | Dynamic launcher shortcuts — resume last read/watched (`G20`) | System · Shortcuts | J2K | Off (Settings toggle) | ✅ In use (6 h daily use, 2026-12-08) |
| T-14 | Combined Recents feed/tab option (`G14`) | Navigation · Power-user | J2K | Off (Settings toggle) | ✅ In use (6 h daily use, 2026-12-08) |
| T-15 | Fast-scroll thumb on Browse lists/grids (`G21`) | Browse · Power-user | Komikku | Off (Settings toggle) | ✅ In use (6 h daily use, 2026-12-08) |
| T-16 | Novel plugin stores screen (add/remove LNReader repos, browse + install per store) | Browse · Novels | Custom | Always on | 🚧 Built 2026-12-10, compiles; needs device test (add/remove store, install/update/uninstall, migration of old repo URL) |
| T-17 | Related titles: provider chain + AniList watch order & recommendations (anime, manga, novels) | Entry · Discovery | Custom | On (Settings > Browse toggles + "Use AniList for related titles") | 🚧 Built and reshaped 2026-12-10 (tiered orchestrator, two always-visible sections, call budget, migration 150, one "Related titles" settings group); unit tests written, **needs device test**: High School DxD, a standalone movie, an anime AniList cannot match, upgrade over an existing install. Manga and novels built the same day (Reading order + Recommendations, manga DB migration 48, section 13 of the design doc), unit tested, **needs device test**: a manga with sequels, a one shot, a Royal Road novel, a manga AniList cannot match, upgrade over an existing install for migration 48. New-spin-off badge not built, see `docs/related-and-recommendations-design.md` sections 12 and 13. **Adaptations row (Adaptations / Based on) and hardened chain (AniList, Jikan, Kitsu, MangaUpdates, circuit breaker, per-provider switches) built 2026-12-10, unit tested, needs device test**: a light novel with an anime, an anime based on a manga, a work with only adaptations, AniList unreachable so Jikan or Kitsu answer, each provider switch off, no migration this time; Jikan could not be checked live from the dev machine, see `docs/related-providers.md` |

### Fork Audit Notes (G1–G21)
- **Already in Animetail (no work needed):** `G4` Smart background (`ReaderTheme.AUTOMATIC`), `G8-A` Source-scraped Related strip (`RelatedMangasRow` / `RelatedAnimesScreen`), `G9` Docked Read/Resume FAB (`SmallExtendedFloatingActionButton`).
- **Dropped / Rejected:** `G2`, `G10` (keep current `Banners.kt`), `G11`, `G15`, `G16`, `G18` (EH gallery URL batch-add only), `G19` (non-existent pref).

Status legend: 📋 Planned · 🚧 In progress · ✅ Verified on device · ❌ Blocked · 💭 Idea only

---

## Platform & New Media Queue (`Neon Manga`)

> **Goal:** Turn Neon Manga into a modular platform where users control every media mode (Manga / Anime / Live TV / Audio) from Settings, and third-party devs can build extensions for any of them. Each item below gets its own sub-branch off `custom`.

| ID | Title | Area | Branch | Default | Status |
|---|---|---|---|---|---|
| P-01 | Legal Live TV (`iptv-org/iptv`) M3U source/extension via `mpv` | Extensions · Live TV | `feat/iptv-extension` | Off (opt-in) | 🚧 Phase 1+2 in `custom` (Live tab + sources screen), needs device test; Xtream/EPG/zapping pending, see `docs/iptv-live-design.md` |
| P-02 | Audio Extension API + `NeonPlayer` background service integration | Extensions · Audio | `feat/audio-extensions` | Off (opt-in) | 📋 Planned |
| P-03 | Cherry-pick best `NeonPlayer` UX/gesture upgrades into `mpv` player | Player · UX | `feat/neonplayer-ux` | Opt-in / Core | 📋 Planned |
| P-04 | Modular mode toggles in Settings (Manga / Anime / Live TV / Audio) | Core · Settings | `feat/mode-toggles` | Manga + Anime on; Live TV + Audio off | 📋 Planned |
| UI-01 | Browse/Settings/Live/Library cleanup (Sources \| Extensions \| Migrate + media switch, Live playlists in Settings, library-like Live tab) | UI | `custom` | On | 🚧 Implemented, device check in progress, see `docs/ui-cleanup-plan.md` |
| P-05 | Extension SDK template & docs for third-party devs (Manga/Anime/IPTV/Audio) | Docs · SDK | `docs/extension-sdk` | — | 📋 Planned |

---

## T-01 — Trust many/all extensions at once (one tap)

**Priority:** High · **Type:** Feature/UX · **Estimate:** ~½ day + 1 build cycle

### The problem (user story)

> *"I already have a lot of extensions installed. Every single one shows **Untrusted** and I have to
> tap the shield on each one, read the dialog and confirm. With 30+ extensions that's 30 dialogs.
> I want to trust them all in one click."*

Context: after installing many extensions (or restoring a backup, or adding a private/unofficial
repo), everything under **Not loaded → Untrusted** must be trusted one-by-one before it can load and
provide sources. This is the exact state in the current screenshot: 7+ rows, each `Untrusted`,
each needing its own dialog.

### Current behaviour (verified in code)

- Trust state is **per package + version code + signature**, stored as a set of strings
  `"pkgName:versionCode:signatureHash"` in `SourcePreferences.trustedExtensions`
  (`app/src/main/java/eu/kanade/domain/source/service/SourcePreferences.kt:68`).
- A trust check is: signature is the built-in `ANIMETAIL_SIGNATURE`, **or** signature belongs to a
  known `ExtensionStore.signingKey`, **or** the exact `pkg:verCode:sig` key is in that set —
  `app/src/main/java/eu/kanade/domain/extension/anime/interactor/TrustAnimeExtension.kt:24-29`.
- Trusting one extension = `AnimeExtensionManager.trust()` →
  `TrustAnimeExtension.trust(pkgName, versionCode, signatureHash)`, which **rewrites the whole set**
  and drops older trusted versions of that same package
  (`AnimeExtensionManager.kt:316-322`, `TrustAnimeExtension.kt:31-38`).
- UI entry point is a single row action, one dialog per item:
  `AnimeExtensionsScreen.kt:281-286` → `ExtensionTrustDialog`
  (`MangaExtensionsScreen.kt:801-825`).
- After a trust change, `TrustAnimeExtension.changes()` emits and the manager reloads the
  extensions — **no manual reload needed** after trusting
  (`TrustAnimeExtension.kt:46-61`).
- Manga side is a mirror image: `MangaExtensionsViewModel.kt:225`, `MangaExtensionManager.trust()`.

### Root cause

There is **no bulk affordance**. The only API is single-item (`trust(extension)`), and the UI only
exposes it per row. The underlying storage is already a *set*, so bulk is a data-model-friendly
change — the gap is entirely in the manager API + UI.

### Proposed solution

**A. Overflow action "Trust all untrusted" (recommended primary)**
- Add an action to the extensions tab's `AppBar.OverflowAction` list in
  `app/src/main/java/eu/kanade/tachiyomi/ui/browse/anime/extension/AnimeExtensionsTab.kt:43-55`
  (and the manga twin) — visible only when at least one `NotLoaded` has
  `Reason.Untrusted`.
- Tapping opens **one** confirmation dialog: *"Trust N extensions? Malicious extensions can read
  your logins or run arbitrary code. Only trust signatures you recognise."* with `Trust N` / `Cancel`.
- On confirm: one batch call, then the automatic reload takes over.
- Label shows the count, e.g. `Trust all untrusted (12)`.

**B. Inline header action (nice-to-have)**
- A small text button at the right of the **Not loaded** header (`MR.strings.ext_not_loaded` group)
  duplicating A. Cheap once the ViewModel function exists; optional in the same batch.

**C. Do NOT auto-trust on install.** Keep trust explicit — auto-trusting defeats the security
model. (Explicitly out of scope, noted so it isn't proposed again.)

### Implementation sketch

1. **Domain — add a bulk method** next to the existing one
   `app/src/main/java/eu/kanade/domain/extension/anime/interactor/TrustAnimeExtension.kt`
   ```kotlin
   fun trustAll(extensions: Collection<Pair<String, …>>) // or take List<NotLoaded>
   ```
   Requirements:
   - **One `getAndSet`** on `preferences.trustedExtensions` for the whole batch (avoid N rewrites
     and N flow emissions → avoids N reload cascades with 100+ extensions).
   - For each package, drop older `"$pkgName:"`-prefixed entries (same invariant as `trust()`).
   - Skip anything not `Reason.Untrusted` (filtered / unsigned / unsupported / failed / malformed are
     **not** trustable and must be ignored, not silently retried).
   - Keep `revokeAll()` behaviour untouched.
2. **Manager** — `AnimeExtensionManager.trustAllUntrusted()` collecting from its not-loaded map so
   the ViewModel doesn't have to reach into UI state.
3. **ViewModel** — `fun trustAllUntrusted()` in
   `app/src/main/java/eu/kanade/tachiyomi/ui/browse/anime/extension/AnimeExtensionsViewModel.kt`
   (~line 224, next to `trustExtension`). Derive the count for the label from `state.items`.
4. **UI** — overflow action + confirmation dialog (reuse the wording style of
   `untrusted_extension_message`, but plural and with a count). New strings in
   `i18n/src/commonMain/moko-resources/base/strings.xml`
   (`ext_trust_all`, `ext_trust_all_confirm_title`, `ext_trust_all_confirm_message`).
   Translations are optional — base + `values-*` fall back.
5. **Mirror for manga** — `MangaExtensionManager`, `MangaExtensionsViewModel`, `MangaExtensionsTab`,
   `MangaExtensionsScreen`. Same three strings.

### Edge cases to handle

| Case | Expected behaviour |
|---|---|
| 100+ untrusted extensions | Single prefs write, single reload, no jank; action stays responsive |
| Mixed reasons (untrusted + filtered + unsupported) | Only untrusted trusted; others stay as-is |
| `NotLoaded` whose package vanished mid-tap | Skip silently, no crash |
| Trust already granted (race) | Idempotent — set, not list |
| Background reload in flight | No duplicate reload; `changes()` already debounced by `drop(1)` semantics |
| Config change / dialog dismissed | No partial trust applied (apply only on confirm) |
| Extension updated later (new versionCode) | Existing behaviour: trust is version-pinned, so it must be re-trusted — document it, do not "fix" here |

### Acceptance criteria

- [ ] Extensions tab shows a **Trust all untrusted (N)** overflow action when N > 0, hidden when 0
- [ ] Tapping it asks **one** confirmation with the count and a security warning
- [ ] Confirm trusts **all** `Untrusted` rows; others are untouched
- [ ] All trusted extensions move from **Not loaded** to **Installed** without manual refresh
- [ ] Cancel leaves trust untouched
- [ ] Identical behaviour on the **Manga** tab
- [ ] With 50+ extensions the operation completes in < 1 s and the list doesn't flicker N times
- [ ] `revokeAll()` still revokes everything (regression check)
- [ ] `./gradlew spotlessCheck` and `:app:assembleDebug` pass

### Test plan (one device session)

1. Install the build over the existing `.dev` package (keeps data).
2. Have ≥ 10 untrusted extensions present (or force-untrust via Settings → Advanced → *Trust* reset
   if available, else reinstall a few APKs).
3. Run `Trust all untrusted (N)`; measure time, confirm single reload.
4. Verify every previously-untrusted extension is now installable/loaded and provides sources.
5. Repeat on Manga tab.
6. Confirm `revokeAll` path still works afterwards.
7. `adb logcat | grep -i -E "exception|trust"` during the run — expect no errors.

### Risks / notes

- **Security-sensitive.** The dialog must be explicit and mention the risk; never remember
  "trust everything from now on" silently.
- Trust remains **signature + version** scoped — bulk trusting now does **not** survive an extension
  version bump. If that becomes annoying, that is a **separate** item (see parking lot), because it
  changes the security model.
- The `ExtensionStore` signing-key path already auto-trusts store extensions; this feature is for
  unofficial/private ones, so no conflict.

---

## T-02 — Extension store health audit (findings + actions)

**Priority:** High · **Type:** Cleanup/bug · **Audit:** done 2026-12-07

Verified against live `index.pb` / `index.min.json`, the GitHub API and the device DB
(`extension_store` table pulled from `com.dark.animetailv2.dev`).

| Store | Index | Extensions | Repo | Verdict |
|---|---|---|---|---|
| Keiyoushi | 200 · 871 KB | 1,727 manga | pushed 2026-12-07 | ✅ keep |
| FelipeGFA | 200 · 696 KB | 1,383 (1,241 dupes, 142 unique) | last push 2026-09-28 | ⚠️ stale, optional |
| Cursed Yūzōnō | 200 · 5 KB | 6, all 18+ | pushed 2026-12-02 | ✅ keep if NSFW wanted |
| TheNano (CopyManga) | 200 (legacy) | 5 (zh, 3 NSFW) | pushed 2026-11-30 | ✅ works |
| Kavita | 200 (legacy) | 1 (server connector) | pushed 2026-12-02 | ✅ works |
| **Suwayomi** | **404** | **0** | repo is source code, no index | ❌ **dead — remove** |

Unique manga extensions across all stores: **1,877**. **No store here ships anime extensions** — the
`Aniyomi: …` entries on the Anime tab are Untrusted simply because no anime store is configured
(related to T-01).

Actions:
- [ ] Remove the Suwayomi default/seed entry (404; and it never gets a signing key, so it could never
      auto-trust even if it listed something)
- [ ] Decide whether to keep FelipeGFA as a default (stale ~10 weeks, 88% duplicates)
- [ ] Confirm legacy `repo.json` → `index.min.json` and `<base>/apk/<file>` resolution stays covered
      (`MangaExtensionStoreService.kt:121,184`) — both APK URLs verified 200 today
- [ ] Surface "store failed to refresh / returned 0 extensions" in the store list UI so a dead entry
      like Suwayomi is visible instead of silently empty

---

## T-03 — Seed anime extension stores by default (anime tab is empty)

**Priority:** High · **Type:** Feature/data · **Audit:** done 2026-12-07

`SetupDefaultExtensionStoresMigration` only writes **manga** stores, so a fresh install has an empty
Anime → Extension stores list → empty anime catalogue. Audit of the stores from the old Aniyomi app:

| Store | Add this URL | Format | Anime ext | Repo |
|---|---|---|---|---|
| Yūzōnō | `…/yuzono/anime-repo/repo/repo.json` | repo.json → `index.pb` | **248** (lib 14 + 16) | pushed 2026-12-04 |
| SalmanBappi | `…/salmanbappi/extensions-repo/repo/repo.json` | repo.json → `index.pb` | **100** (lib 16) | pushed 2026-12-06 |
| Secozzi | `…/Secozzi/aniyomi-extensions/repo/repo.json` | repo.json → `index.pb` | **3** (Jellyfin, Stremio, Torbox; lib 17) | pushed 2026-09-20 |
| Kohi-den | `https://kohiden.xyz/Kohi-den/extensions/raw/branch/main/repo.json` | — | **0** | ❌ **dead** — TCP/TLS fails, all variants |

Unique anime extensions: **333** (Salman adds 85 not in Yūzōnō; Secozzi is already covered).
All lib versions (14/16/17) are in `SUPPORTED_LIB_VERSIONS` (`AnimeExtensionLoader.kt:54`) and APK
downloads spot-check 200. No format conversion needed — `AnimeExtensionStoreService.fetch()` sniffs
`[` (legacy json), `{` (repo json / store json) and gzip-protobuf (`index.pb`), and follows
`index_v2` automatically (`:63-76`).

Actions:
- [ ] Add `DEFAULT_ANIME_EXTENSION_STORES` (Yūzōnō, SalmanBappi, Secozzi) next to the manga seeds;
      skip Kohi-den while it is down
- [ ] Seed into the **anime** store repository, keep the existing "insert only if missing" behaviour
- [ ] Verify on device: stores appear under Anime → Extension stores, catalogue fills, and the three
      signing keys auto-trust their installed extensions (large overlap with T-01)
- [ ] Re-check Kohi-den later; it may only be temporarily down

---

## T-04 — Saved-search chips on Manga + SY menu on Anime (`G1`)

**Priority:** High · **Type:** Feature · **Source:** TachiyomiSY

### Current behaviour
- **Anime** (`BrowseAnimeSourceScreen.kt`, `SavedSearchItem.kt`) already has saved-search `FilterChip`s ported from SY, but only supports tap-to-apply and long-press-to-delete.
- **Manga** (`ui/browse/manga/source/browse/`) has **no** saved-search chips at all.

### Proposed solution
- Port SY's `SavedSearchItem.kt` (`onSavedSearch`, `onRename`, `onUpdate`, `onAddToFeed`, `onDelete` dropdown menu) + `SavedSearchFilters.kt` + `GetExhSavedSearch.kt` to the **Manga** browse screen.
- Upgrade the **Anime** `SavedSearchItem.kt` to match SY's menu actions (`onRename`, `onUpdate`, `onAddToFeed`, `onDelete`).

### Acceptance criteria
- [ ] Manga source browse displays saved-search chips and supports create / apply / rename / update / add-to-feed / delete
- [ ] Anime source browse `SavedSearchItem` supports the same SY menu actions

---

## T-05 — Manga Feed tab & `SourceFeedScreen` (`G6`)

**Priority:** High · **Type:** Feature · **Source:** TachiyomiSY

### Current behaviour
- **Anime** already has `FeedScreen.kt` + `SourceFeedScreen.kt` + `FeedOrderScreen.kt` (`AnimeCatalogueSource` + `SavedSearch`).
- **Manga** has no Feed tab or `SourceFeedScreen`.

### Proposed solution
- Port SY's `FeedScreen.kt`, `SourceFeedScreen.kt`, `FeedTab.kt`, and `FeedSavedSearch` wiring for Manga, mirroring the existing Anime Feed architecture.

### Acceptance criteria
- [ ] Manga Browse has a working Feed tab showing latest / saved-search results across sources
- [ ] `onAddToFeed` from T-04 adds saved searches directly to the Manga Feed

---

## T-06 — Bulk favourite in Browse via top-bar toggle (`G5`)

**Priority:** High · **Type:** Feature · **Source:** Komikku

### Proposed solution
- Port Komikku's `BulkFavoriteScreenModel`, `BulkSelectionToolbar`, and `BulkFavoriteDialogs` to `BrowseMangaSourceScreen` and `BrowseAnimeSourceScreen`.
- Triggered via a **top-bar selection toggle button** (not long-press), opening `BulkSelectionToolbar` with selected count, **Select all**, **Reverse selection**, **Add to library / category**, and **Clear**.

### Acceptance criteria
- [ ] Top-bar button toggles selection mode on both Manga and Anime browse screens
- [ ] Select all, reverse selection, and bulk add-to-library/category work cleanly

---

## T-07 — Clean titles in entry edit (`G3`)

**Priority:** Medium · **Type:** Feature/UX · **Source:** TachiyomiSY (generalized)

### Proposed solution
- Add a **"Clean title"** action in the entry edit dialog (for both Anime and Manga) that strips bracketed release/scanlator tags (`[...]`, `(...)`, e.g. `[SubGroup] Anime Title [1080p]` → `Anime Title`) using regex, letting the user preview/save.

### Acceptance criteria
- [ ] Entry edit dialog has a 1-tap Clean title action for both Anime and Manga
- [ ] Regex strips `[...]` / `(...)` tags without mangling core titles

---

## T-08 — Merge multiple entries (`G7`)

**Priority:** Medium · **Type:** Feature · **Source:** TachiyomiSY

### Proposed solution
- Port SY's `MergedSource`, `SmartSearchMerge`, `MergedMangaMapper` / DB table, and merge UI so users can combine the same anime/manga from multiple extensions into one unified library entry with all chapters/episodes in one list.

### Acceptance criteria
- [ ] Can merge two or more entries of the same title across sources into one library entry
- [ ] Chapters/episodes from merged sources load, update, and mark read/watched in one list

---

## T-09 — External Recommendations (`exh/recs/`) (`G8-B`)

**Priority:** Medium · **Type:** Feature · **Source:** TachiyomiSY

### Proposed solution
- Keep Animetail's existing `RelatedMangasRow` / `RelatedAnimesScreen` (System A: source-scraped).
- Port SY's `exh/recs/` (`RecommendsScreen`, `BrowseRecommendsScreen`, `RecommendationSearchBottomSheetDialog`, `RecommendationPagingSource`) to pull recommendations from AniList / MAL / MangaUpdates and search installed extensions directly.

### Acceptance criteria
- [ ] Entry details screen has a **Recommendations** button opening external tracker/DB recommendations
- [ ] Tapping a recommended title searches installed extensions directly

---

## T-10 — Library update-error screen (`G12`)

**Priority:** Medium · **Type:** Feature · **Source:** Komikku

### Proposed solution
- Port Komikku's `LibraryUpdateErrorScreen` + `LibraryUpdateErrorMapper` DB table under **More → Library update errors**, listing entries that failed during background library updates with a **1-tap Migrate** button.

### Acceptance criteria
- [ ] Failed background library updates are logged and visible under **More → Library update errors**
- [ ] Each error row has a working 1-tap jump to Migrate

---

## T-11 — Drag & drop manual library sorting (`G13`)

**Priority:** Medium · **Type:** Feature · **Source:** TachiyomiJ2K

### Proposed solution
- Add **Drag and drop** as a Library sort mode (off unless selected in Sort) so users can manually reorder covers in their library grid/list.

### Acceptance criteria
- [ ] Library Sort includes **Drag and drop**
- [ ] Reordered positions persist across app restarts

---

## Power-User / Opt-In Settings Toggles (Off by Default)

> These features are **disabled by default** to keep Animetail lean like Mihon/SY, and can be enabled individually in **Settings → Library / Appearance / Browse / Advanced**.

### T-12 — Collapsible categories in vertical library (`G17`)
- **Source:** TachiyomiJ2K · **Default:** Off (Settings → Library toggle)
- Single vertical scrolling library list where each category header taps to expand/collapse instead of horizontal swipeable tabs.

### T-13 — Dynamic launcher shortcuts (`G20`)
- **Source:** TachiyomiJ2K · **Default:** Off (Settings toggle; static shortcuts remain when off)
- Uses Android `ShortcutManager` so long-pressing the Animetail icon shows a quick shortcut to resume the last-watched episode / last-read chapter. Toggling off restores the default static shortcuts.

### T-14 — Combined Recents feed/tab option (`G14`)
- **Source:** TachiyomiJ2K · **Default:** Off (Animetail keeps separate Updates & History tabs by default)
- Optional combined Recents view/tab merging newly added entries, updates, and continue watching/reading into one feed.

### T-15 — Fast-scroll thumb on Browse lists/grids (`G21`)
- **Source:** Komikku · **Default:** Off (Settings → Browse toggle)
- Adds a draggable `VerticalFastScroller` thumb with floating indicator on the right edge of Browse/Catalog grids and lists.

---

## Parking lot (not yet specified — do not implement)

- **Trust persistence across extension updates** — currently a version bump drops trust and the
  extension reappears as Untrusted. Possible direction: trust by *signature* for a repo the user
  marked trusted, or "trust this signer permanently". Needs a security review discussion first.
- **Install-permission banner** — the pink *"Permissions are needed to install extensions. Tap here
  to grant."* strip (`REQUEST_INSTALL_PACKAGES`) is shown every session until granted; consider
  wording/one-time dismissal. Not scoped yet.

---

## Template for new items

```markdown
## T-XX — <title>

**Priority:** · **Type:** · **Estimate:**

### The problem (user story)
### Current behaviour (code refs)
### Root cause
### Proposed solution (options + recommendation)
### Implementation sketch (files/functions)
### Edge cases
### Acceptance criteria
- [ ]
### Test plan
### Risks / notes
```
