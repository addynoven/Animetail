# First-run wizard with Simple and Advanced modes: design

Status: **design only, nothing implemented.** Written 2026-12-10 against `custom` @ `8ead181c6`. Facts below were read from the code or fetched live that day; anything not verified says so.

## 0. Phases (small, safe steps)

Each phase ships on its own, leaves Advanced users unchanged, and is batched into one build per `docs/RULES.md` rule 13.

| # | Phase | What | Risk |
|---|---|---|---|
| 1 | Mode + content-type prefs | `appMode` (SIMPLE/ADVANCED) and four content-type booleans in a new `ModePreferences`. Default = today's behaviour (ADVANCED, all on). Nothing reads them yet. | none |
| 2 | Visibility plumbing | One `ContentVisibility` helper that existing screens read (nav tabs, Browse chips, Library sub-tabs, Home sections, Settings). Pure show/hide. | low |
| 3 | Wizard step 1 and 2 | Extend `OnboardingScreen` with "Where are you coming from" and the content-type cards. Simple path skips Storage/Permission/Guides steps (see §3). | low |
| 4 | Settings section | "Content and mode" in Settings, same toggles, switch mode any time. | low |
| 5 | Plain errors | Friendly error mapping for Simple (§9). Independent of 1-4. | low |
| 6 | Defaults config + installer | `DefaultSourcesConfig` (built-in JSON + remote JSON + cache), install after wizard via the PRIVATE installer, background update job (§6, §7). | **highest**: network, install, legal |
| 7 | Dead-source fallback | Health detection + automatic switch + Retry (§8). | medium |
| 8 | Simple home | Search-first home (reuse existing Home feed, §5). | medium, mostly UI |

Order matters: 1-5 are safe without any default-source work. If §10's legal risks make phase 6 unacceptable, phases 1-5 and 8 still deliver "less complex" without us choosing sources for anyone.

### 0.1 Build status (2026-12-10)

Phases 1 to 5 are built on `custom`. Phases 6, 7 and 8 are on hold by the owner and **not built**. It compiles (`:app:compileDebugKotlin` and `:app:compileDebugUnitTestKotlin` through `scripts/safe-build.sh`, one build). The unit tests were compiled, **not run**, and nothing was tested on a device or emulator.

What exists:

- **Prefs (phase 1):** `ModePreferences` (`eu.kanade.domain.ui`): `app_mode` (default ADVANCED) and `show_content_manga|novels|anime|live` (all default true). Plain backed-up prefs, so a missing key (old install, old backup) gives today's app. Exposed as `appGraph.modePreferences`.
- **Logic (phases 1 and 2), pure and unit-tested:** `ContentVisibility` (sub-tab lists, tab visibility, "last type can't be hidden"), `AppMode`, `onboardingPlan(mode)`. Tests: `ContentVisibilityTest`, `HomeFilterRestrictionTest`, `PlainErrorTest`.
- **Visibility plumbing (phase 2):** Watch library tab shown while Anime or Live is on, Read library tab while Manga or Novels is on (`TopLevelRoute.isEnabled`), start tab falls back when its tab is hidden; Videos/Live and All/Manga/Novels switches drop hidden entries and disappear when one is left; Browse's Watch/Read/Novels chips follow the same; the Home feed filter is narrowed (`HomeMediaFilter.restrictedTo`). All reactive, no data touched.
- **Wizard (phase 3):** `ModeStep` (two Material 3 cards plus a "Restore from a backup" link), `ContentTypesStep` (four selectable cards, Live off, at least one needed), `SelectableCard`, and a dynamic step list in `OnboardingScreen`. The wrapper writes the prefs on Finish: mode always, content types only for Simple.
- **Settings (phase 4):** Settings → "Content and mode" (`SettingsContentModeScreen`): mode list, four switches (the last one on is disabled), "Run the setup again". Also in settings search.
- **Plain errors (phase 5):** `PlainErrorKind` + `Throwable.toPlainErrorKind(isOnline)`. `formattedMessage` (6 call sites: browse lists, entry screens, and others) returns one plain sentence in Simple mode; the novel reader does the same. Advanced is unchanged.

Changes from the design above:

1. **Simple does not hide the extension, repo, source or migrate screens yet.** With phase 6 held, hiding them would leave a Simple user no way to get a source. Simple mode currently changes only what the wizard and content types change. The "Simple shell" (bottom bar, search-first home, hidden Advanced screens) is phase 8.
2. **Simple wizard steps are Mode, Content types, Theme, Permission.** The design said to skip Permission too; it stays until default sources install by themselves, because installing one by hand still needs the install permission. Storage is skipped and the default folder is created on Finish (`ensureDefaultStorageFolder`). Guides is skipped; restore is the link on step 1.
3. **Advanced path = existing four steps behind the new first question** (not literally "no new step").
4. **Re-running the wizard** (Settings, or Advanced → Onboarding guide) starts from the current mode and flags. Choosing Advanced there changes only the mode, never the content flags, so nothing is reset.
5. **Plain errors have no collapsed "Details" action** in this batch; the raw error is still logged. Plain text is one sentence per kind (offline, timeout, busy, not found, source missing, generic). The player's own mpv error text and the "Retry" wiring on every screen are untouched.
6. **No Simple-only hiding of Updates/History tabs**, and **no change to library auto-update for hidden types** (open question in §10 stays open: hidden content keeps updating).
7. Content types hidden in Live-only configurations: if only Live is on, Browse keeps its full chip row (nothing to filter) and the Watch tab shows only Live.

Not verified: any on-device behaviour (wizard flow, tab switching, restore, theme of the new cards, TalkBack roles). The owner's checklist in §13 still applies, minus the source-dependent items.

### 0.2 Simple shell vs Neko (2026-12-10, batch 3 pass 1)

Studied Neko at commit 83d445a (Apache-2.0). Its shell: a Material3 `NavigationBar` (`BottomBar.kt`) over a short `NavigationItem` list (Library, Recents/Feed, Browse, More), a search-first Browse home (rows of covers, one search field), a library grid, and a flat More list. Search results are titles, not sources.

What Simple does the same: three tabs (Home, Library, More) on a plain Material3 bar; Home leads with a search field; results are title cards with a small "from <source>" caption; no Browse/extension/source screens; Library holds updates and history; More starts with the mode switch.

Deviations (honest): Neko's screens are built on its own MVVM/MangaDex data layer (`DisplayManga`, `BrowseHomePage`, its theme and cover components), so they could not be copied and rewired within this pass. Only `BottomBar.kt` was adapted (as `SimpleBottomBar.kt`, header and `NOTICE` entry added). Home, search and library reuse this app's own screens (`HomeFeedScreen`, `AnimeLibraryTab`/`MangaLibraryTab`/`RecentsTab`) with Simple-only wrappers in `ui/simple/`. No Neko name, logo, icons or strings are used. Advanced code only gained mode checks.

### 0.3 Managed default sources (2026-12-10, batch 3 pass 2)

Built: `DefaultSourcesConfig` (parse/validate), `DefaultSourcesPlanner` and `SourceHealth` (pure, unit tested), `DefaultSourcesManager` and `DefaultSourcesJob` in `ui/simple/`. Config: built-in `app/src/main/assets/default-sources.json`, remote `config/default-sources.json` (raw GitHub, `custom` branch, cached, ttl `ttlHours`). Remote beats cached beats built-in; bad JSON, other schema or `minAppVersionCode` too new is ignored. Entries are validated: extension packages only, no APK URLs; they are looked up in the stores the app already has.

Order: manga MangaDex, MangaFire, Mangakakalot (2 kept active); anime Anikoto, Re:Anime, GogoAnime; movies StreamingCommunity, Movies2Watch; novels Royal Road, Scribble Hub plugins.

Kill switch: `content.anime.enabled` in `config/default-sources.json` (remote, no release needed) and `app/src/main/assets/default-sources.json` (built-in). `false` turns off anime and movies together. `blocked` lists entry ids to drop anywhere. `content.<key>.entries` order is the fallback order.

Behaviour: only in Simple, runs when the mode or ticks change and at app start. Extensions install through the private installer (no system prompt). Anything already installed, including by hand, counts as present and is never removed. 3 failures in a row mark a source dead and the next entry moves up and installs. Retry in the Simple search screen clears the dead marks. A 12 h WorkManager job refreshes config and updates only sources the app installed itself.

Deviations: Advanced does not install defaults. Novels "no install" was read as installing two LNReader plugins in-process from the default repo (no APK, no prompt); drop the novels entry to avoid that. Health only comes from Simple search results. Not run on a device. The private installer can fail while a store still has `NO_SIGNING_KEY`; that counts as a failure and falls to the next entry.

### 0.4 Simple manga screens in the Neko style (2026-12-11, batch 4)

Scope: only manga. When Simple is on and Manga is ticked, the bar is **Library / Feed / Browse** (no More tab). If Anime or Novels are ticked too, one extra tab "Anime & novels" shows the existing Simple library (Watch, Read, Recent). Without Manga ticked the old Simple shell (Home / Library / More) is unchanged. Advanced is untouched: only an optional, default-null parameter was added to the shared manga entry screen.

Where things are (all under `ui/simple/neko/` unless noted; each file carries a Neko attribution header and the `NOTICE` lists them):

- Shell: `TopLevelRoute.SimpleFeed`, `SimpleBrowse`, `SimpleOther` in `HomeScreen.kt`, all registered in the tab entry provider. The Library menu pushes `TopLevelRoute.More`, registered in `AppNavGraph.kt` (this is how a manga-only user reaches Settings, since there is no More tab).
- Library (`NekoLibraryTab`): search pill with tune and overflow actions, a filter button row (Group by, Not started, In progress, Unread, Read, Completed, Ongoing, Bookmarked), empty state, cover grid. Reads and shows our own manga library (`GetLibraryManga`, our cover grid, our download counts). Tap opens our `MangaRoute`.
- Browse (`NekoBrowseTab`, `NekoBrowseViewModel`, `dex/`): MangaDex home rows (Popular new titles, Latest uploads, Seasonal, Staff picks, Recently added), a Random row, and the floating "Home page | Search" pill with a paged search. **Decision:** a small OkHttp client (`MangaDexApi`) with Neko's DTOs, used for browse, search and the stats only. Reading and downloading stay on our pipeline: tapping a cover creates our own entry (`/manga/<uuid>`) through the installed MangaDex extension (`NetworkToLocalManga`) and opens the normal entry screen. Neko's Retrofit and result stack was not copied, it is much larger than the few queries needed.
- Title page (`NekoMangaHeader`): blurred cover banner, title, author and artist, status, a line with flag, rating, follows and comment count (MangaDex statistics, loaded on open), buttons (favorite, Artwork, Similar titles, Track, Open in WebView), description with More/Less, tag chips. The chapter list below is our existing one, so download, read marks and swipe actions are unchanged. Phone layout only (the tablet layout keeps the standard header).
- Feed (`NekoFeedTab`): search pill, floating "Summary | History | Updates" pill. Summary is two cover rows (continue reading, latest updates); History and Updates are our existing manga history and updates screens.

Deviations (honest):

1. **Not a file-for-file copy.** Neko's screens sit on its own view models, database and design system, so they were rewritten on our data using Neko's layout and, for the MangaDex queries and DTOs, its code. No Neko name, logo, icons or strings.
2. **Library:** no multi-select, no category pager, no display-options sheet; "Group by" offers None and Category only; filters are plain toggles (no tri-state). A long press does nothing yet.
3. **Browse:** no filter sheet (tags, demographics, status), no follows page, no "see all" screens when a row header is tapped, no MangaDex login. The content rating is fixed to safe and suggestive. The Neko Dev Picks row is replaced by MangaDex's own Staff picks list. The seasonal list comes from the same third-party static JSON Neko uses.
4. **Title page:** the "Similar titles" button opens our existing related-titles screen, not Neko's MangaDex-based one. Stats show only when the entry is a MangaDex one. No comments screen, no merge/artwork gallery (Artwork opens the cover dialog).
5. **Feed:** Summary has no "newly added" row; the search pill filters Summary and History only.
6. **Theme feel:** uses the app's Material 3 theme (rounded search pill, tonal and toggle buttons, large row headers in the primary colour); Neko's colour themes and cover outline settings are not ported.
7. Browse needs the MangaDex extension: until the default-sources job has installed it, tapping a cover shows a short message. Home rows and search work without it.
8. No scheduled work was added, so nothing new runs in the `:error_handler` process.

Wiring fixes (2026-12-11): MangaDex answers browser-like User-Agents (the app's default) with an anti-bot `/edge/challenge` redirect (reproduced with curl: browser UA gives a 302 to the challenge, a plain app UA gives JSON), so `MangaDexApi` now sends `Animetail/1.0 (Android)`, treats any non-JSON answer as a clear `DexBlockedException` and retries up to 3 times. Default install: the wizard finish now also calls `DefaultSourcesManager.ensureAsync()`; a store that does not list a default (offline, not loaded) is no longer counted as a dead source and is retried (20 s, 40 s, 60 s) with a plain error in `Status.error`; Browse shows "Setting up sources" and a Retry banner, and tapping a title waits for the MangaDex install instead of showing a toast.

Not verified: nothing was run on a device or emulator, only `:app:compileDebugKotlin`.

### 0.5 Discovery chain, cache and reading fallback (2026-12-11)

Discovery (`tachiyomi.domain.browse.BrowseChain`, providers in `ui/simple/neko/dex/BrowseProviders.kt`): MangaDex first, then AniList (GraphQL: trending, popular, recently updated, recently added, search; covers and status), all normalized to `BrowseTitle` (id, title, cover, subtitle, status, mangadexId, origin). AniList is skipped when the related-titles switch "use AniList" is off. Reused from the related-titles engine: `ProviderCircuitBreaker` (the app-wide instance, 3 failures then 10 min), the AniList rate limit (80/min) and timeouts. **Deviation:** `RelatedProviderChain` itself was not reused, it is built around "resolve an id, then fetch relations" and does not fit lists and search; only its breaker, limits and switches are shared. Kitsu and Jikan were left out (not cheap: different list models), the chain takes any `BrowseProvider`, so adding them is one class.

Cache: every non-empty answer is saved as a small file in the cache folder (home rows 6 h, search 15 min). A fresh saved answer is returned with no request, a stale one is returned first and refreshed (stale while revalidate), and when every provider fails the saved rows are shown with an "Offline, showing saved titles" note instead of an error. The error screen only appears when nothing is saved. Log tag `BrowseChain` says which provider answered. MangaDex-only extras (follows, comments) show only when MangaDex answered, as before (the title page asks MangaDex by id).

Reading (`TitleResolver`, used by `NekoBrowseViewModel.localMangaId`): a MangaDex title opens by exact id through the MangaDex extension. Any other title is searched by a strict `TitleMatcher` match in the installed default manga extensions in the `default-sources.json` order (MangaDex, MangaFire, Mangakakalot), skipping dead ones and moving on when one has no match, errors or times out; each answer is reported to the dead-source logic. The title to extension mapping is remembered (app state, newest 300) so the next tap skips the search. If nothing is installed yet the tap waits for the default install. Only when every extension fails does the user see "Could not open this title. Tap it again to retry."

Limits: a remembered or exact-id mapping is not checked at tap time (making the entry needs no network), so a source that fails later, on the entry screen, is not switched automatically; the next tap on a not-yet-opened title uses the next extension only when the earlier one was reported dead. Search results in the library are unchanged.

Tests (JVM, `:domain:testDebugUnitTest`): `BrowseChainTest` (order, fallback on failure and empty, fresh and stale cache, offline, breaker) and `TitleResolverTest` (order, skip on error, strict match, remembered mapping), 13 tests passing.

### 0.6 Titles without chapters (2026-12-11)

- Browse home rows, search and random send `hasAvailableChapters=true` and `availableTranslatedLanguage[]=<device language, en if unsure>`. Neko only does this for one row and an opt-in filter; Simple does it everywhere. `/manga/random` rejects those params (HTTP 400), so random draws up to 6 titles and keeps the first one that passes the same filter.
- Chapters can exist but be external-only on MangaDex, so the filter is not enough. `TitleResolver` now checks `hasChapters` for every candidate (chapter list with at least one chapter whose url is not an `http` link). Zero chapters, no match or an error means that source is dead for that title: the next one is tried (MangaDex, MangaFire, Mangakakalot) and the first with chapters is opened. The check runs before navigating, so Back never lands on an empty entry.
- Dead marks are stored per title and source with a 4 hour TTL (`simple_title_dead_sources`), so repeat taps do not re-query a source that had nothing. When every source fails the marks are cleared, so the next tap is a real retry. A remembered mapping is verified again at tap time.
- UI: "Looking for another source..." banner while falling through, a toast saying which source was used, and "No source has chapters for this title. Tap it again to retry." if all fail.
- Not done: an empty entry already in the library is left alone (no automatic migration).

## 1. Findings that contradict or complicate the owner's assumptions

1. **The anime defaults are third-party repos with a DMCA history, and one fallback is weak.** `yuzono/aniyomi-extensions` (the *source* repo of the Yūzōnō index that carries Anikoto and Re:ANIME) is blocked by GitHub for a Crunchyroll DMCA notice (blocked 2026-02-05; the API returns HTTP 451). The *index* repo `yuzono/anime-repo` is still live and updated today, and the APKs still download (HTTP 200), but nobody can audit or rebuild them from source. Gogoanime exists only in SalmanBappi's repo (a one-person repo), version 16.10, pointing at `gogoanime.or.at`, an unofficial clone. The original Aniyomi Gogoanime/Anitaku source was removed on 2025-08-04 ("RIP Big 3: FMovies, DramaCool, GogoAnime/Anitaku"). Treat Gogoanime as unverified-working.
2. **Same package name in two repos with different signing keys.** `eu.kanade.tachiyomi.animeextension.en.reanime` exists in both Yūzōnō (v16.21) and SalmanBappi (v16.63); Anikoto is `en.anikoto` in Yūzōnō but `all.anikoto` in SalmanBappi. The config must name *store + package*, not just a package, or an update can arrive from the wrong key (the installer already refuses a key mismatch, so it fails closed, but the user sees an error).
3. **"Keeps auto-updating in the background" does not exist today.** Migration 97 (`RemoveBackgroundJobsMigration`) cancelled the `ExtensionUpdate` worker and removed `automatic_ext_updates`. Today the app only checks on launch (`MainActivity.kt:593`) and shows a notification. A new WorkManager job is needed (phase 6).
4. **A silent update is not available for the very first install, ever.** Android always asks the user to confirm the first install of a package. Only updates can be silent, and only under conditions (§6). The one way to avoid *every* prompt, first install and updates, is the fork's existing **PRIVATE** installer (`ExtensionInstaller.PRIVATE`), which copies the APK into app-private storage and loads it. That is the recommended Simple-mode installer, with trade-offs in §6.
5. **The default stores are already seeded on a fresh install** (`SetupDefaultExtensionStoresMigration`: Keiyoushi, Yūzōnō, SalmanBappi, Secozzi, plus three more manga repos). The wizard does not need to add repos, only to install extensions from them. Also seeded stores carry a placeholder `NO_SIGNING_KEY` until the index is first refreshed; only anime stores are refreshed straight after seeding. The first install must therefore refresh stores first (§7).
6. **Novels are not extensions.** They are LNReader JS plugins stored as prefs JSON (`lnreader_plugins_v1`), run in a WebView. There is no APK, no install prompt, no signing, and the `LnReaderPluginStore.DEFAULT_REPO_URL` is already the default store. "Default novel source" means picking plugin ids from that index (Royal Road `royalroad` 2.3.5 and Scribble Hub `scribblehub` 1.1.0 are present; the index has 394 plugins, 238 English). Novel entries live in the **manga** DB (per the comment in `BrowseTab.kt`; not independently checked in the schema).
7. **Live TV is also not an extension.** It is M3U playlists in prefs (`live_sources_v1`), plain data, so Live TV defaults are the easy case and the rotation problem barely applies.
8. **"Hide extension/repo/source screens" is bigger than a toggle.** Today Browse is `Feed | Sources | Extensions | Migrate` with a Watch/Read/Novels chip row, and extension install goes through Browse. Simple has to hide these screens *and* keep an internal way to repair defaults. Several Advanced-only screens are also entered from elsewhere (library empty states, entry-screen "open in browser", source-not-installed notices). Phase 2 must audit every entry point, not only the nav bar.
9. **`onboarding_complete` is not in backups** (`Preference.appStateKey`, deliberately excluded). So "restore must not show the wizard" works only because `GuidesStep` calls `finishOnboarding()` before opening Restore. A restore started any other way (for example a Settings → Data restore after the wizard was skipped) is fine, but a *reinstall + restore of the same backup on a new device* will still show the wizard first. That is acceptable if the wizard has a visible "Restore a backup" button on step 1 (proposed in §3).
10. **Mode and content-type prefs will travel in backups** (normal keys). Restoring a backup from a phone in Simple mode onto a fresh install would apply Simple, which is wanted, but a backup from before this feature has no key and must resolve to Advanced with everything visible (default), i.e. today's behaviour. Do not use `appStateKey` for them.
11. **Neko is MangaDex-only.** Its simplicity comes from having no extension system at all (one first-party API). We cannot copy that property; we can only hide ours. That is why dead-source handling (§8) is the real work, not the UI.
12. **Anikoto and Re:ANIME are flagged `nsfw: 1` in the Yūzōnō index.** The fork has a content-warning filter (`enabledContentWarnings`, default SAFE+MIXED+NSFW, `applyContentWarningsToInstalled` true). With defaults all load, but if a Simple user (or a future Simple default) turns NSFW off, these extensions become `NotLoaded.Filtered` and the "fallback" silently disappears. The health logic must treat "Filtered" as "not usable", and the wizard should not preselect a content filter that hides its own defaults.
13. **Existing Keiyoushi index change under way.** On 2026-12-06 Keiyoushi merged "Vendor extensions-lib as a stub module and drop libVersion". Our manga loader accepts lib 1.4 to 1.6 (from `tachiyomi.extension.lib` metadata or `versionName`). If extensions stop publishing it, every Keiyoushi extension becomes `UnsupportedLibVersion`. Current releases still load (v1.6.x), but watch this. It is a good reason for the remote config to also carry a minimum-app-version field (§7).

## 2. What a clean install costs today (read from code, not run)

Fresh install, no library, goal "read one chapter":

| Step | Screen | Taps |
|---|---|---|
| Wizard 1 Theme (`ThemeStep`) | Next | 1 |
| Wizard 2 Storage (`StorageStep`): a default folder is auto-created and `isComplete` flips true by itself | Next | 1 |
| Wizard 3 Permissions (`PermissionStep`): Next is allowed with nothing granted. Granting "install apps" opens system settings, a toggle, back = 3 taps | Next (or 3 to grant) | 1 to 4 |
| Wizard 4 Guides | Finish | 1 |
| Start tab. `showHomeTab` defaults to **false**, so the start tab resolves to the Anime library, empty | 0 | 0 |
| Browse tab → Extensions → Read chip | Browse, then tab, then chip | 3 |
| Find an extension (search box, type, keyboard) → Install | 2 to 3 | 2 to 3 |
| System "install unknown apps" if not granted earlier, then system "Install" confirm | 3 to 5 | 3 to 5 |
| Possibly "Trust" prompt: not needed for Keiyoushi (hard-coded trusted signature) or for stores whose key is known; needed for other keys | 0 to 1 | 0 to 1 |
| Sources tab → open source → tap title → tap chapter | 4 | 4 |

**About 17 to 25 taps across ~10 screens, with two system dialogs and one typed search**, before the first page. For anime it is the same plus choosing a hoster/quality in the player. Plus the Getting Started guide link is a website the user must leave the app to read.

Target for Simple: wizard 3 taps (mode, content cards, Finish) then **search, tap result, tap chapter = 3 to 4 taps and one typed word** (~8 total), with zero system dialogs when the PRIVATE installer is used.

## 3. Wizard design

Extend `eu.kanade.presentation.more.onboarding.OnboardingScreen` (steps are a `listOf(ThemeStep(), StorageStep(), PermissionStep(), GuidesStep(...))` rendered in an `InfoScreen` with `AnimatedContent`; `OnboardingStep` has `isComplete` and `Content()`). The wrapper `eu.kanade.tachiyomi.ui.more.OnboardingScreen` sets `shownOnboardingFlow` and pops. Settings → Advanced → "Onboarding guide" re-opens it (`SettingsAdvancedScreen.kt:149`), which also becomes the entry to re-run the wizard.

Step list is now dynamic: the list is built from the answers.

1. **Who are you** (new `ModeStep`). Two large cards plus a text link:
   - "Coming from Tachiyomi / Mihon / SY / Aniyomi" → ADVANCED. Remaining steps: today's Theme, Storage, Permission, Guides (with Restore). **Today's app, unchanged.**
   - "I just want to read or watch" → SIMPLE.
   - Link "Restore from a backup" → `onRestoreBackup()` (existing path), skipping everything.
2. **What do you want** (new `ContentTypesStep`, Simple only). Material 3 selectable cards (`ElevatedCard`/`FilterChip`-style with `selected` state, icon, one-line description): Manga, Novels, Anime/Movies, Live TV. Selected cards use `secondaryContainer` and a check icon. Defaults: Manga on, Novels on, Anime/Movies on, **Live TV off** (per owner). "Next" requires at least one selected (`isComplete`). Open question: should the cards default to on, or should the user have to tick? Proposed: preticked as above, since an empty screen with a disabled Next is a dead-end.
3. **Theme** (existing `ThemeStep`, kept; one tap).
4. **Setting up** (new `SetupStep`, Simple only): progress while default sources install (§7). Not blocking: "Finish" is enabled immediately; install continues in background. If offline, plain message and "I'll finish setting up when I'm online".

Simple skips Storage (default folder is already auto-selected silently by `StorageStep` logic, which must move to a shared helper so the default folder is still created), Permission (notifications/battery asked lazily on first download), and Guides. Install-unknown-apps permission is not needed with the PRIVATE installer.

Finish writes: `shownOnboardingFlow = true`, `appMode`, content-type prefs, and starts `DefaultSourceInstaller`.

## 4. Mode and content-type model

```kotlin
enum class AppMode { SIMPLE, ADVANCED }          // default ADVANCED
class ModePreferences(store) {
  val appMode: Preference<AppMode>               // "app_mode", ADVANCED
  val showManga: Preference<Boolean>             // default true
  val showNovels: Preference<Boolean>            // default true
  val showAnime: Preference<Boolean>             // default true (Anime/Movies)
  val showLive: Preference<Boolean>              // default true when ADVANCED; wizard writes false for Simple unless ticked
}
```

Defaults equal today's app so a missing key (old backup, old install) behaves as now. Mode itself changes only **chrome** (which screens exist); content-type booleans change only **visibility** of content areas. They are independent so Advanced users can also hide Live, and a Simple user can show it.

### What the mode switches can reuse (all verified in code)

| Need | Existing mechanism | Where |
|---|---|---|
| Hide Updates / History tab | `showNavUpdates`, `showNavHistory`, `combinedRecentsTab` | `UiPreferences`, `TopLevelRoute.isEnabled()` |
| Hide Home / make it the start tab | `showHomeTab` (default false), `startScreen` | `HomeScreen.kt` `effectiveStartTab` |
| Hide manga or move a tab to More | `navStyle` (`MOVE_MANGA_TO_MORE`, `MOVE_BROWSE_TO_MORE`, …) | `NavStyle.kt` |
| Hide Browse Feed | `hideFeedTab` | `BrowseTab.kt` |
| Hide Live | none; Live is a fixed `Videos | Live` sub-tab (`AnimeLibraryTab.kt:221`) → add the `showLive` check | |
| Hide Watch/Read/Novels chip | `BrowseMedia` enum row in `BrowseTab.kt` → filter the enum by content-type prefs | |
| Home sections | `homeShowFeatured/Continue/Recommended/PopularAnime/PopularManga/PopularMovies/PopularSeries` | `UiPreferences` |
| Hide NSFW | `enabledContentWarnings` | `SourcePreferences` |
| Power-user features | already off by default under Settings → Power-user | `SettingsPowerUserScreen` |

New work is limited to: the `showManga/showNovels/showAnime/showLive` checks in the Library sub-tab rows, the Browse chips, the Home sections and the Settings page, plus a Simple "shell" (hidden Browse extension/repo/migrate tabs, §5).

## 5. Simple mode UI (Neko-inspired)

- **Bottom bar**: Home (search-first), Library, Settings/More. Updates and History fold into Library (`combinedRecentsTab` already merges them). Browse moves under More (`MOVE_BROWSE_TO_MORE` exists).
- **Home = search-first.** A search field at the top that runs the existing `GlobalAnimeSearchRoute` / `GlobalMangaSearchRoute`, then "continue" and popular rows. The existing Home feed already does exactly this: tapping a popular/recommended item opens the title or runs a **global search by title** (`HomeFeedScreenModel.kt:102-110`). So Simple Home is the existing Home with `showHomeTab=true`, a prominent search bar, and fewer sections; not a new screen.
- **Hidden under Advanced**: Extensions tab, repos/stores, source list, Migrate, per-source browse (Simple searches all active sources at once). A search result shows the title once, with a "from MangaDex" caption, not a source picker.
- No extension badges, no "untrusted" screens, no language picker (use device language, plus English).

### Neko licence: what we may reuse

- Neko is **Apache-2.0** (`LICENSE` in `nekomangaorg/Neko`, GitHub reports `Apache-2.0`; 2829 stars; pushed 2026-12-10). Animetail is also Apache-2.0 (`LICENSE`). Same licence, so code can be copied **with obligations**: keep copyright and licence headers on copied files, include the Apache licence text, carry any `NOTICE` content, and mark files we changed. Patents are granted along with the licence.
- **Not covered by the licence:** the name "Neko", its logo and icons, store/branding assets, and the translations (Crowdin, per its own terms; do not copy strings blind). Do not reuse "Neko" in our copy or look-alike branding.
- **Practical rule**: take the *idea* (search-first home, few tabs, no source concepts) and write our own Compose code on our existing Mihon-derived components. Neko itself descends from Tachiyomi J2K (also Apache-2.0), and our `custom` already ports J2K/SY features, so most layout code we would want already exists here in some form. If a specific Neko file is copied, it goes under a header comment naming the source file and commit, and an entry in `NOTICE`/credits. Check each file's own header before copying.
- Not verified: Neko's screenshots/visual design was not viewed in detail for this doc; treat "what Neko looks like" as the owner's description.

## 6. How extension install actually works on Android (and in this fork)

Read from `MangaExtensionInstaller`, `PackageInstallerInstallerManga`, `*ExtensionLoader`, `BasePreferences.ExtensionInstaller`, manifest.

**Manifest** already declares `REQUEST_INSTALL_PACKAGES`, `REQUEST_DELETE_PACKAGES` and `UPDATE_PACKAGES_WITHOUT_USER_ACTION`.

**Installers** (`BasePreferences.ExtensionInstaller`): `LEGACY` (system installer via intent), `PACKAGEINSTALLER` (default except MIUI), `SHIZUKU`, `PRIVATE` (`requiresSystemPermission = false`).

| Path | First install | Update | Notes |
|---|---|---|---|
| LEGACY | system prompt | system prompt | Installer of record becomes the system installer, so we never get silent updates for these. |
| PACKAGEINSTALLER (default) | **always a system confirm** (+ "install unknown apps" setting if not yet granted) | Our code sets `USER_ACTION_NOT_REQUIRED` only when SDK ≥ 31 and the package name is known. Android's silent-update rules apply; the documented ones include: Android 12+, the installer holds `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (we declare it), our app is the installer of record for that package, and the app being updated meets Android's target-SDK requirement (later Android versions tightened this; one AOSP commit mentions apps targeting API 31+ and an "update owner" concept on Android 14+). Android also documents that the flag does **not guarantee** no prompt. **I did not find or verify the exact condition list from primary docs; check `developer.android.com/reference/android/content/pm/PackageInstaller.SessionParams#setRequireUserAction` before relying on it.** Extension APKs are built by third parties; their target SDK is outside our control. | When the system needs input, the receiver gets `STATUS_PENDING_USER_ACTION` and launches the confirmation activity (our code handles it). If the app is in the background the activity start can be blocked; the code uses background-start mode on Android 14+. |
| SHIZUKU | silent | silent | Needs the Shizuku app: not for Simple users. |
| **PRIVATE** | **no prompt** | **no prompt** | `installPrivateExtensionFile` copies the APK to `filesDir/extensions` (manga) or `animeextensions` (anime), read-only, then `notifyAdded/Replaced` to load it. Needs no permission and works on any Android version. |

**Private/non-APK loading** *is* supported here as in upstream Mihon: both loaders scan `filesDir` for private extensions next to PackageManager ones (`isShared = false`); a shared install of the same package wins unless the private one has a higher `versionCode`. The anime loader also accepts a second dir `exts` and `.ext` files (Aniyomi lineage). It is still an **APK**; there is no "non-APK" (JAR/dex-only) path. Keiyoushi's index also lists `.jar` files, which this loader does not read.

**PRIVATE trade-offs**: (+) zero prompts, silent updates everywhere, no unknown-apps permission, the user never sees a "package installer". (−) removed when the user clears app data or uninstalls us (they do get re-installed from the config, fine), they do not appear in Android's app list, and sharing a package name with a user-installed shared copy needs the override rule above. The signing check is unchanged: `downloadAndInstall` verifies the APK is signed with the **store's** key and updates must match the installed key.

**Trust**: an extension is loaded only if its signature is the hard-coded Keiyoushi key, matches a known store's `signingKey`, or is in `trustedExtensions` (an `appStateKey`, not backed up). For a default install the store key is known after the index refresh, so no trust prompt appears; otherwise `NotLoaded.Untrusted` appears and the extension silently does not work. The installer must wait for the refreshed key (finding 5).

**What the app does when the installer needs a prompt** (PACKAGEINSTALLER fallback, for users who keep the old setting): show one plain sheet "Android will ask you to confirm. Tap Install." before launching it, a plain "Cancelled, try again" if `STATUS_FAILURE_ABORTED`. In Simple mode we do not fall back to a prompt: PRIVATE is the default; if it errors, show the repair message in §9.

**Recommended**: Simple uses PRIVATE for default extensions and sets `extension_installer` accordingly *for those installs only* (a per-call installer override instead of changing the global preference, so Advanced users who flip modes keep their setting). Advanced users are never forced to use it.

## 7. Defaults and remote config

### 7.1 Verified defaults (2026-12-10)

| Type | Pick | Where it lives | Package | Version in index | Check done |
|---|---|---|---|---|---|
| Manga 1 | MangaDex | Keiyoushi (`index.pb`; the legacy `index.min.json` is a stub that only says "Outdated App") | `eu.kanade.tachiyomi.extension.all.mangadex` | 1.6.7 | Exists. Source updated 2026-12-08. API host `api.mangadex.org` sits behind a browser challenge for plain `curl` (200 with a challenge redirect), so **not verified working from a phone**; the extension uses the API, not the web page. |
| Manga 2 | MangaFire | Keiyoushi | `eu.kanade.tachiyomi.extension.all.mangafire` | 1.6.41 | Exists. Source commit 2026-12-07. Site `mangafire.to` returns 200. Working state not tested. |
| Manga 3 | Mangakakalot | Keiyoushi | `eu.kanade.tachiyomi.extension.en.mangakakalot` (a separate `en.mangakakalotfun` also exists) | 1.6.32 | Exists, but **domain churn**: "move to mangagoku.com" on 2026-12-03, domain update 2026-10-23. `mangakakalot.gg` serves 200. Likely to break again; good rotation candidate. |
| Anime 1 | Anikoto | Yūzōnō `en.anikoto` v16.14 (source `anikototv.bz`, `nsfw:1`) **or** SalmanBappi `all.anikoto` v16.78 | see left | | Both exist, APKs download, site 200. Salman's is the newer build. Different keys: pick one store. Source repo for Yūzōnō is DMCA-blocked (finding 1). |
| Anime 2 | Re:ANIME | Yūzōnō `en.reanime` v16.21 or SalmanBappi `en.reanime` v16.63 (`reanime.cz`, `nsfw:1`) | | | Exists in both (same package, different keys), site 200. |
| Anime 3 | Gogoanime | SalmanBappi only, `en.gogoanime` v16.10 (`gogoanime.or.at`) | | | Exists, site 200, but old version and a lookalike domain. Original source removed upstream in 2025. **Do not rely on it.** |
| Movies | undecided | see below | | | |
| Novels | LNReader default repo | `LnReaderPluginStore.DEFAULT_REPO_URL` (v3.0.0 `plugins.min.json`, 200, 394 plugins) | n/a (plugin ids `royalroad`, `scribblehub`, …) | | Index reachable today. Plugin runtime has its own test coverage (`docs/lnreader-plugin-runtime.md`). Pick 2 ids; confirm both load on a device. |
| Live | iptv-org (`docs/iptv-live-design.md`) | seeded M3U in `live_sources_v1` | n/a | | Already designed; plain data. |

**Honest summary of the "99% coverage" claim**: the three manga and the first two anime *exist* in live repos with fresh builds. That is not the same as working: I only confirmed reachability of index, APK and site front pages, and none of search/read/play, which needs a device. Manga is in good shape; Gogoanime is weak; MangaDex depends on its API challenge behaviour and the user's region; every one of these sites can change domain within weeks (Mangakakalot moved twice in six weeks).

**Movie candidates** (all `all`/`en`, exist in the live indexes; none verified working): SalmanBappi `all.moviebox` v16.1160 (site `moviebox.ph` did not respond to curl); `en.movies2watch` v16.16 (site redirects to `movies2watchz.net`); `en.cinemacity` v16.20 (site 403 to curl); Yūzōnō `all.streamingcommunity` v14.26 (Movie and TV sources in en and it, `streamingunity.day` 200). Also present: `en.cinemaos`, `en.vegamovies`, `en.zinkmovies`, `en.moviesmod`, `en.uhdmovies`. Recommendation: **ship no movie default in the first release** and show movies through the Anime/Movies card by searching all anime/movie sources; decide after a device test of StreamingCommunity and Moviebox. Several of these ("Moviewala", "Vegamovies", "UHD Movies") are overt piracy-index sites; the legal risk in §11 is highest here.

### 7.2 What happens at first run after the wizard (phase 6)

1. Refresh stores (needed for signing keys; `animeRepository.refreshAll()` already exists, call the manga one too).
2. Load config (§7.3).
3. For each ticked content type, install the first entry of its `sources` list via the PRIVATE installer. Anime installs the first entry only; fallbacks install lazily on failure (so a fresh user does not carry three piracy-site extensions they never use).
4. Show per-type progress; failures go to the repair flow (§8).

Background updates: add one `PeriodicWorkRequest` (e.g. 12 h, network connected) `DefaultSourceMaintenanceJob` that (a) refreshes the stores and the config, (b) calls `updateExtension` on installed defaults (silent with PRIVATE, silent for shared only under §6 conditions), (c) runs the health check (§8). Advanced mode can keep today's launch-time notification behaviour.

### 7.3 Remote config

Fetched on start (and by the job), cached on disk, with a **built-in copy in `assets/`** as the final fallback. Hosted in our repo: `https://raw.githubusercontent.com/addynoven/Animetail/custom/config/default-sources.json` (GitHub raw has a ~5 minute cache; fine). The owner rotates it by committing a JSON edit, every ~3 months or sooner.

Rules for the client: parse leniently (`ignoreUnknownKeys`), validate every entry, and **ignore the whole file if it fails to parse or the schema is newer than we understand** (keep the cache, then the built-in). A remote config can only choose among **stores the user already has seeded**, or stores listed in `allowedStores` with a full signing fingerprint; it can never inject an arbitrary APK URL. This keeps a compromised JSON from installing code: the worst it can do is pick a different extension from a repo we already trust.

```json
{
  "schema": 1,
  "minAppVersionCode": 1,
  "updated": "2026-12-10",
  "ttlHours": 24,
  "stores": [
    { "id": "keiyoushi", "kind": "manga", "indexUrl": "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb",
      "signingKey": "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2" },
    { "id": "yuzono", "kind": "anime", "indexUrl": "https://raw.githubusercontent.com/yuzono/anime-repo/repo/index.pb",
      "signingKey": "cbec121aa82ebb02aaa73806992e0368a97d47b5451ed6524816d03084c45905" },
    { "id": "salman", "kind": "anime", "indexUrl": "https://raw.githubusercontent.com/salmanbappi/extensions-repo/repo/index.pb",
      "signingKey": "c7ebe223044970f2f9738f600dc25c180d3ed03994e088aaf5709338c57b93af" }
  ],
  "content": {
    "manga": { "sources": [
      { "name": "MangaDex",    "store": "keiyoushi", "pkg": "eu.kanade.tachiyomi.extension.all.mangadex",    "sourceId": null },
      { "name": "MangaFire",   "store": "keiyoushi", "pkg": "eu.kanade.tachiyomi.extension.all.mangafire",   "sourceId": null },
      { "name": "Mangakakalot","store": "keiyoushi", "pkg": "eu.kanade.tachiyomi.extension.en.mangakakalot", "sourceId": null }
    ], "installCount": 3 },
    "anime": { "sources": [
      { "name": "Anikoto",   "store": "yuzono", "pkg": "eu.kanade.tachiyomi.animeextension.en.anikoto",   "sourceId": "4697393375201558791" },
      { "name": "Re:ANIME",  "store": "yuzono", "pkg": "eu.kanade.tachiyomi.animeextension.en.reanime",   "sourceId": "7105156973687362431" },
      { "name": "Gogoanime", "store": "salman", "pkg": "eu.kanade.tachiyomi.animeextension.en.gogoanime", "sourceId": "7055547649318749672" }
    ], "installCount": 1 },
    "movies": { "sources": [], "installCount": 0 },
    "novels": { "plugins": [ { "id": "royalroad" }, { "id": "scribblehub" } ],
                "storeUrl": "https://raw.githubusercontent.com/LNReader/lnreader-plugins/plugins/v3.0.0/.dist/plugins.min.json" },
    "live":   { "playlists": [ { "name": "iptv-org", "url": "https://iptv-org.github.io/iptv/index.m3u" } ] }
  },
  "blocked": [ { "pkg": "eu.kanade.tachiyomi.animeextension.en.gogoanime", "reason": "dead" } ]
}
```

`installCount` = how many from the top are installed on first run; the rest are fallbacks installed on demand. `blocked` lets the owner kill a source remotely: if installed, it is uninstalled/hidden and replaced by the next in the list. Signing keys above are the current values from each store's `repo.json`; the Yūzōnō and SalmanBappi keys are read from `repo.json` and not otherwise verified. Source ids come from the indexes (`sourceId` makes health checks and "is it the same source" exact; Keiyoushi ids were not dumped, so `null` means "match by `pkg`").

## 8. Dead-source handling without an app update

**Detecting dead** (conservative, because false positives mean silent churn):

- *Hard signals* from the existing source calls: HTTP 4xx/5xx on `popular`/`latest`/`search`, DNS failure, TLS error, extension `NotLoaded` (Filtered, Untrusted, UnsupportedLibVersion), APK gone from the index (`isObsolete`, already computed in `refreshStatuses`).
- *Soft signal*: three consecutive empty or erroring popular fetches over at least a day in the maintenance job. A Cloudflare challenge page is **not** dead (the WebView solver exists); show "needs a quick check" instead.
- Network offline is never dead (check connectivity first; §12).

**What the Simple user sees**

1. A search or open on a source fails once → the plain error card in §9 with **Retry**.
2. Retry fails or the health check says dead → the app switches to the next entry in the config **automatically**, installs it if needed (PRIVATE), re-runs the user's search on it, and shows a one-line unobtrusive notice: "MangaDex isn't answering, so I used MangaFire." with an Undo/"Use MangaDex again".
3. All entries for a content type dead → one screen: "Manga sources aren't working right now. This is usually temporary. Try again later." with **Retry** and, only when the config itself is stale, "Check for updates". No source names beyond the notice above, no stack trace.

Library items from a dead source stay readable offline (downloads) and visible; they show "Source unavailable" with the same Retry. **A dead source never removes library rows**: mode and source health only affect fetching. Migration of entries to the fallback is *not* automatic in v1 (it changes the source of a library entry); offer "Move these to MangaFire" as a button (reuses the existing Migrate engine) rather than doing it silently.

**Rotation (every ~3 months)**: edit `default-sources.json`: add new first entry, demote the old. Existing users keep their installed defaults and only get a *new* default installed when the old one is `blocked` or dead. A users' library is unaffected either way.

## 9. Plain error screens for Simple

Today browse errors use `EmptyScreen` with `with(context) { error.formattedMessage }` (`BrowseMangaSourceScreen.kt:65-95`), which can include raw exception text; the novel reader shows `err.message` (`NovelReaderActivity.kt:485`); the player surfaces mpv text (`PlayerActivity.kt:919`); crash logs contain stack traces (`CrashLogUtil`).

Add one `PlainError` mapper and one `PlainErrorScreen(title, body, Retry, optional "Details")`:

| Cause | Title | Body | Action |
|---|---|---|---|
| Offline / UnknownHost | "You're offline" | "Check your connection and try again." | Retry |
| Timeout | "That took too long" | "The site is slow right now." | Retry |
| HTTP 403/429/5xx, Cloudflare | "This site is busy" | "Try again in a minute." | Retry |
| Source dead/NotLoaded | §8 | | Retry / auto switch |
| No results | "Nothing found" | "Try another spelling." | none |
| Anything else | "Something went wrong" | "It's not you." | Retry, **Details** |

"Details" is collapsed and opens the raw message plus a "Copy for bug report" action; Advanced mode keeps today's messages. Hook points: browse list error branches (manga and anime), entry-screen chapter/episode fetch errors, novel reader `errorMessage`, player playback error. Phase 5 is independent and testable with a fake `Throwable`.

## 10. Data safety: can a mode switch lose anything?

Storage facts (read from `data/src/main/sqldelight*`, `StorageManager`, `LiveSourceStore`, backup creators):

| Data | Where | Touched by mode? |
|---|---|---|
| Manga and novel library, chapters, history, categories, tracking | **manga DB** (`data/src/main/sqldelight`: `mangas`, `chapters`, `history`, `manga_sync`, …). Novels are rows in the same DB (`BrowseTab.kt` notes "Novels live in the manga database"). | No |
| Anime library, episodes, history, tracking | **anime DB** (`data/src/main/sqldelightanime`: `animes`, `episodes`, `animehistory`, …) | No |
| Downloads | Files under the base storage directory (`StorageManager`, separate manga/anime subfolders) | No |
| Extension stores | `extension_store` tables in each DB | Wizard only inserts stores, never deletes |
| LNReader installed plugins, stores | prefs JSON (`lnreader_plugins_v1`, `lnreader_stores_v1`) | No |
| Live playlists, favourites, recents | prefs JSON (`live_*_v1`) | **Hiding Live must not clear them.** Visibility only. |
| Mode and content flags | new prefs | Written by the mode switch (only these) |

**Conclusion: a mode switch is a preference write.** Nothing in the design deletes, migrates, or rewrites rows in either DB, files, or plugin/Live prefs. Safe if and only if these rules hold, and each is a test in §13:

1. Hiding a content type hides UI only. Library queries, library updates, downloads and trackers keep running for hidden content unless the user turns that content off in a separate, clearly worded action. (Decision needed: should hidden content stop library auto-update? Proposed: yes for *battery* but without touching data; keep the entries and resume on re-show.)
2. Hidden extensions are not uninstalled when the user switches to Simple, and Simple's default installer never removes an extension the user installed.
3. Library, history, "continue watching" read both DBs; with a type hidden, global/Updates screens must **filter at the UI/query layer**, not delete.
4. The mode switch is not tied to onboarding: re-running the wizard (`Settings → Advanced → Onboarding guide`) must not re-seed or reset anything but the mode prefs, and must not reset `shownOnboardingFlow` semantics beyond the existing behaviour.
5. Backups: mode/content prefs are part of the normal preferences backup, the DBs are backed up separately, so a restore replaces both consistently; a backup made before this feature restores into ADVANCED with everything visible.
6. Never put the new flags into DB tables. If a later phase needs per-entry "hidden" state, that is a schema migration in the *right* DB and out of scope here.

## 11. Open risks

1. **Legal / takedown.** Shipping a *named default list* of anime/movie streaming sites is a step beyond today's "empty app + user adds a repo": the app, not the user, picks the sites. Already seen: Crunchyroll's DMCA against `yuzono/aniyomi-extensions` (Feb 2026), and the Aniyomi removal of Gogoanime/FMovies/DramaCool in 2025. Consequences to expect: takedown of our fork or releases on GitHub, rejection by any store listing, and personal exposure for the owner. Mitigations: keep the list in the **remote JSON, not in the APK** (the built-in fallback ships only manga/novels/Live, anime built-in = none), do not name sources in the store listing/README, treat movies as "no default", keep the app's wording neutral ("sources"), have the owner decide if this is acceptable, and consider the Mihon-style position (the app ships no content sources, the user opts in) for anime. I am not a lawyer; this needs the owner's call and ideally actual legal advice.
2. **Third-party repo risk.** Yūzōnō's source repo is blocked, SalmanBappi is a single maintainer; a repo can disappear, change its signing key (then updates fail closed; recovery = rotate the config entry, key change must be an explicit config bump), or push a malicious update. We auto-install and auto-update their code. Pin to the signing fingerprint (already enforced) and consider an optional "hold this version" kill switch in the config (`blocked`, plus per-pkg `maxVersionCode`).
3. **Remote config is a new trust root.** Compromise of the `custom` branch of our repo could rotate installs. Mitigations in §7.3 (stores allow-list with fingerprints, never raw URLs), and GitHub branch protection plus 2FA on the owner's account.
4. **Source churn is faster than the 3-month rotation.** Mangakakalot moved domain twice in six weeks. The extension auto-update job fixes most of it, but a source can be dead between a break and the upstream fix: hence fallbacks.
5. **MangaDex**: the web/API challenge may block or throttle some regions or networks; the reviewer chose Neko for exactly this source, so MangaDex must be the *best-tested* default.
6. **Keiyoushi index/lib-version change** (finding 13).
7. **PRIVATE install is unusual**: Android 14+ requires dynamically loaded code to be read-only (the code does `copyAndSetReadOnlyTo`); verify on API 34/35/36 devices. Extensions installed privately are lost on "Clear data" (re-installed by the job).
8. **Two installers in one app**: a user who switches Simple to Advanced may now have both private and shared copies of the same package. The loader already resolves duplicates (higher `versionCode`, shared on tie), but the Extensions screen must show them clearly.
9. **MIUI and Samsung** install quirks (`hasMiuiPackageInstaller` already falls back to LEGACY) only matter if PRIVATE is disabled.
10. **Content-warning filter** can hide defaults (finding 12).
11. **Backup/restore**: restoring a Simple backup onto a device where the defaults are not yet installed shows an empty source list until the job runs; the job must run once after restore.
12. **Wizard state loss**: `currentStep` is `rememberSaveable`, but the answers are not; keep them in a ViewModel or write them immediately.
13. **Scope**: 4 hidden screens means many entry points (finding 8); easy to miss one and leak Advanced UI into Simple. Phase 2 needs a checklist of every `navigator.push` to an Advanced route.

## 12. Offline behaviour

- First run offline: wizard finishes; the setup step says "I'll finish setting up when you're online"; the job retries on `NetworkType.CONNECTED`. Search shows "You're offline" plus the user's downloaded/library content.
- Config cached; built-in fallback if there is no cache.
- Offline never counts as "source dead" (§8). Library, downloads, history keep working.

## 13. Test checklist (owner-runnable on a device)

Fresh install (wipe data or new install):
- [ ] Step 1 offers the two cards and a Restore link. "Coming from…" shows today's four steps and the app looks like before.
- [ ] "I just want to read or watch" → content cards: Manga, Novels, Anime/Movies on; Live TV **off**. Next disabled when none selected.
- [ ] After Finish: count taps and screens from launch to first readable page. Target ≤ 8 taps, 1 typed word, 0 system dialogs.
- [ ] Only ticked content types appear in nav, Library, Browse/Home. Live absent.
- [ ] No extension/repo/source/migrate screens reachable from Simple (walk every menu and long-press).
- [ ] Settings → "Content and mode" shows the same switches; flipping one updates the UI at once.

Restore:
- [ ] On a fresh install, "Restore from a backup" skips the wizard, restores, and the app shows no wizard on next launch.
- [ ] Restore a backup made **before** this feature → Advanced, everything visible.
- [ ] Restore a Simple-mode backup on a fresh install → Simple, defaults installed by the job, library visible.

Mode switch (the data-safety test):
- [ ] Before: note counts of manga, anime, novels in Library, history entries, downloads on disk, Live favourites.
- [ ] Switch Advanced → Simple → Advanced, then toggle each content type off and on. After: all counts identical, downloads still open offline, Live favourites intact.
- [ ] Hide Anime: anime library, history and downloads still present after re-showing.
- [ ] Back up in Simple, wipe, restore → identical.

Source dead:
- [ ] Airplane mode on the *source only* is hard; instead use a `blocked` entry in the remote config (or a dev override pointing the first manga entry to a dead pkg).
- [ ] Search with the dead source: plain error + Retry. Retry fails → automatic switch + one-line notice + Undo.
- [ ] All sources of a type dead: the "not working right now" screen, no stack trace, no source names.
- [ ] Remove the `blocked` entry: the original source works again and the Undo restores it.
- [ ] A library entry from a dead source still opens its downloaded chapters.

Offline:
- [ ] First launch offline: wizard completes, message shown, nothing crashes; on reconnect defaults install by themselves.
- [ ] Offline later: "You're offline" (not "source is dead"), no automatic switch happens.
- [ ] Cached config used with no network; built-in used with no cache.

Installer and update:
- [ ] Default extensions install with no system dialog (PRIVATE), on Android 12, 13, 14+ devices.
- [ ] Bump a default's version in the index, run the job: updated silently.
- [ ] A user-installed shared copy of the same package coexists without error.

Errors:
- [ ] Browse, entry screen, novel reader and player show plain errors in Simple; Advanced still shows today's text; "Details" copies the raw error.

## 14. Files to touch (when building)

`OnboardingScreen.kt` (presentation, dynamic steps), new `ModeStep.kt`, `ContentTypesStep.kt`, `SetupStep.kt`; `ui/more/OnboardingScreen.kt` (write prefs); new `ModePreferences` (next to `UiPreferences`); `HomeScreen.kt` / `NavStyle.kt` (visibility); `BrowseTab.kt` (`BrowseMedia` filter, hide tabs); `AnimeLibraryTab.kt` / `MangaLibraryTab.kt` (sub-tabs); `SettingsMainScreen.kt` (new section, reuse `SearchableSettings`); new `source/defaults/` (config model, store, installer, job); `i18n-tail` strings. Every new user-facing string goes in `i18n-tail`.
