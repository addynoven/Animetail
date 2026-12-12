# Feature decisions — from device testing (2026-12-07)

Tested on realme RMX3461 (Android 13) with Komikku 1.14.2, TachiyomiJ2K 1.8.1,
Yōkai 1.10.2, TachiyomiSY 1.13.2, Mihon 0.21.3, TachiyomiAZ 8.9.1.
Verdicts below are the user's, not inferred.

---

## KEEP — build these

| # | Feature | Source fork | Note |
|---|---|---|---|
| **G1** | Saved-search chips in source browse | Komikku | Loved. Data layer already exists; only the chip row is missing. |
| G5 | Bulk favourite / multi-select in browse | Komikku | ✅ accepted |
| G6 | Manga Feed / multi-source latest | Komikku | ✅ accepted (anime Feed already exists) |
| G8 | Source-website suggestions strip | Komikku | ✅ accepted |
| G9 | Docked Read/Resume button | Komikku | ✅ accepted |
| N1 | Novel plugin stores screen (2026-12-10) | Custom | Settings → Browse → *Novel plugin stores*, Settings → Novel plugins, and Browse → Novels ⋮ menu. Add/remove/disable LNReader `plugins.min.json` repos (an added URL is fetched and must list plugins), tap a store to browse and install/update/uninstall its plugins. Seeded with the default LNReader v3.0.0 repo once (a custom URL from the old single-repo setting is migrated as a second store). The Novels tab lists plugins of all enabled stores and has *Update all*. Removing a store keeps the plugins installed from it. Not wired into backups or deep links. **Not yet device-tested.** |

---

## NOT DOING — reject, do not build

| # | Feature | Why (user's reasoning) |
|---|---|---|
| **G2** | Lewd/NSFW library filter | Duplicates what extensions already provide; filters stacked on top of extension filters cause conflicts — precisely why Mihon stays clean and users stick with it. |
| **G11** | NSFW quick-filter chips in Extensions/Browse | Same root problem, worse: the API does not mark entries as NSFW, so it depends entirely on extension metadata. In practice it lets NSFW through — a failed feature, not worth building. |
| G15 | Staggered library grid | "Worst looking thing ever." |
| G16 | Floating search bar | Worse than Mihon's normal search; Mihon's approach is the best of the group. |
| — | TachiyomiJ2K as a design reference | Overall disliked. Fine as a *feature* source, not a UI one. |

---

## REVISIT LATER — not now, needs another look or a user decision

| # | Feature | Status / where it actually is |
|---|---|---|
| G10 | Global progress banner | **Could not find it** — but it exists. `AppStateBanners` renders in the app-bar area while a library update, tracker sync, or backup restore runs. It is debounced 1s, so a small library finishes before the banner appears. Retest on a large library. |
| G12 | Update-error screen | **Needs a failed update to have data.** It is a real persisted screen (own DB tables) at **More → Library update errors** (`MainActivity.kt:717`, `toLibraryUpdateErrors = true`), and each row can jump to migration. |
| G13 | Drag & drop library sorting | **Not a long-press.** In J2K it is a sort mode: Library → Sort → **"Drag and drop"** (`LibrarySort.DragAndDrop`), then drag items. Retest with the sort mode selected. |
| G14 | Recents page | **It is a bottom-nav tab**, not a menu item: `R.id.nav_recents`, with sub-tabs Summary / Ungrouped / History / Updates. If the bottom nav is hidden in Settings → Appearance, reach it from More. |
| G17 | Collapsible category list | Found, works, but adds complexity. In J2K it defaults **off**. User wants to ask others before deciding; keep Mihon behaviour for now. |
| G19 | Refresh interval for downloaded-storage entries | **Unverified.** No matching preference in Komikku 1.14.2 `LibraryPreferences`, `StoragePreferences` or `UpdatesPreferences`. Treat the README claim as unconfirmed. |
| G20 | Dynamic shortcuts (resume last chapter) | Maybe — but only as an **opt-in setting**: choose default icon action vs shortcut, never forced. |
| G21 | Fast browsing for large libraries | It is **a draggable fast-scroll thumb** (`FastScrollAnimateItem.kt`, `VerticalFastScroller.kt`), not a different data path. Real fix for huge libraries is query/index work, so this is a profiling task, not a feature to copy. |
| G3 | Quick clean titles | Not tested yet (SY pass incomplete). |
| G4 | Smart background | Not tested yet (SY pass incomplete). |
| G7 | Merge multiple entries | Not tested yet (SY pass incomplete). |
| G18 | Bulk import custom sources | Not tested yet (SY pass incomplete). |

---

## Shipped: Live TV / IPTV (P-01), 2026-12-10

Design: `docs/iptv-live-design.md`. Phases 1 and 2 are in `custom`; **not yet device-tested**.

| What | Decision |
|---|---|
| Where | Watch → **Live** sub-tab (`ui/live/LiveTab.kt`); sources screen from its toolbar (`LiveSourcesRoute`). Own `live` package, not an anime source. |
| Seeds | iptv-org *All channels* **enabled**; Free-TV/IPTV seeded **disabled**. Seeds can be disabled and restored, not deleted. Nothing is fetched until Live is opened. |
| User sources | Add M3U URL (optional user agent) or local M3U file; enable, refresh, remove. |
| List | Search, category and country filters, favorites, recently watched (last 20), long-press for alternate streams / copy URL. |
| Playback | Existing `NetworkStreamRequest` path (mpv), with referer / user-agent headers from `#EXTVLCOPT`. |
| Not yet | Xtream Codes (phase 3), EPG, cast, channel zapping, auto-failover, `isLive` player controls, backup of sources. |

## Answers to the open questions

**"Other ways of doing fast browsing?"**
Yes. Mihon/SY simply use lazy grids — adequate for most libraries. Komikku's answer is a
draggable scrollbar. The actual cost in a 10k-entry library is the library query + per-item
recomposition, so real wins come from: indexed queries, fewer state recompositions per tile,
and paging. That is engineering, not a toggle — which is why it should not be copied blindly.

**"What should I see for the downloaded-storage refresh interval?"**
Nothing reliable in 1.14.2. Do not chase it.

**"NSFW chips fail — is that the extension's fault?"**
Yes. Content warnings come from extension metadata (`ContentWarning.NSFW`). If an extension does
not set it, no client-side filter can know. Any library-level NSFW filter would silently miss
entries — the same reason G2 is rejected.

## UI-01 — Browse / Settings / Live / Library cleanup (2026-12-10)

Browse is `[Feed] | Sources | Extensions | Migrate` with a Watch / Read / Novels chip row (shared by
Sources and Extensions). Stores and Live playlists are managed in Settings → Browse (new
"Live TV playlists" row reuses `LiveSourcesScreen`). Live tab: `All | Favorites | Recent` views, "more"
menu instead of the gear. Library sub-tab labels moved to `i18n-tail`. Plan and before/after map:
`docs/ui-cleanup-plan.md`. No feature removed.

## T-17 — Related titles: provider chain, AniList watch order (anime, 2026-12-10)

Phases 1 and 2 of `docs/related-and-recommendations-design.md`, with the owner decisions of its
section 11. Built, compiles, unit tests pass, **not yet tested on a device**.

| | |
|---|---|
| What | The anime entry shows one **Watch order** row (prequels, "You are here", sequels), a chip for the side stories and one **Recommendations** row, at the end of the expanded description. |
| Merge | The extension's own relations come first and open in the source. AniList fills the gaps: when an AniList title matches a source entry by title, the source entry takes its place in the order. |
| Side stories | Collapsed, but the chip is always visible: "+3 side stories / spin-offs" (tap to expand). Prequel/sequel edges off the main line (a movie next to the next season) land there too. |
| Providers | `RelatedProvider` interface (`resolve` the entry to the provider's id, `fetch` order + recommendations) and `RelatedProviderChain`: providers are asked in order until both sections are filled. Only AniList exists. MAL (Jikan), Kitsu, MangaUpdates, Comick, ANN plug in by implementing the interface and adding it to `SyncAnimeRelatedTitles.providers()`. Keyword search stays the old rows, the last safety net (folded in phase 4). |
| AniList matching | The entry's AniList tracker id when it has one, else a title search with a strict match (`TitleMatcher`: normalized equality or very high similarity, season/part numbers must agree, threshold 0.92). The id, or "no match", is cached (no match retried after 30 days). Wrong match is worse than none. |
| Order walk | `FranchiseOrder`: follows PREQUEL back and SEQUEL forward (TV before movies/OVAs when there are several), at most 12 AniList requests, collects every other relation as a side story. Cached 7 days. |
| When | Fetched lazily the first time the description is expanded, then cached. Cached data shows immediately. Failures are silent and never cached. |
| Settings | Settings > Browse keeps Relations (= Watch order) and Recommendations. New: "Use AniList for related titles" (default on). Adult AniList titles follow the NSFW content-warning setting. |
| Storage | Anime DB migration 149: `anime_related_ids` (resolved ids), `anime_related_titles` (cached order + recommendations), `anime_related_fetch` (TTL). The manga DB has no tables yet (phase 3). |
| Tap | A source entry opens as before. An AniList-only title opens a global anime search for its title. |
| Code | `domain/.../related/` (models, `RelatedProvider`, chain, `TitleMatcher`, `FranchiseOrder`, `WatchOrder`), `app/.../data/related/AnilistRelatedProvider.kt`, `app/.../domain/related/SyncAnimeRelatedTitles.kt`, `RelatedTitlesSection.kt`. The old `RelatedAnimeRows` is no longer used by the entry screen. |
| Not yet | Manga/novels (phase 3), single keyword fallback + toolbar button (phase 4), new-spin-off badge (phase 5), other providers. |

**Reshaped 2026-12-10 (same day, see section 12 of the design doc).** Built and unit tested, not yet
tested on a device.

| | |
|---|---|
| What changed | Two always-visible sections, Watch order and Recommendations, in the old "Suggestions" slot (not behind "More"); hidden when empty, so a standalone title has no Watch order. The "Suggestions" row, its overflow/button variants and `RelatedAnimeRows.kt` are gone. |
| Tiers | Order: extension relations, then providers. Recommendations: extension (typed groups + website suggestions), then providers, then the keyword search as the last resort (full title + two longest words), only when everything above is empty. The keyword search no longer runs in parallel with the extension. |
| Call budget | Cached 0; tracker id and standalone 1; no id and standalone 2; any franchise at most 4 (search + root + 2 batched `id_in` hops). The walk reaches three seasons each way. |
| Cache | Migration 150 (`anime_related_fetch.expires_at`): finished standalone 30 days, airing 3 days, franchise 7 days. A tracker linked later invalidates it. Overflow action "Refresh related" refetches on demand. |
| Settings | Settings > Browse > "Related titles": Watch order, Recommendations, Use AniList, Search related titles as last resort. Appearance toggles expand/overflow/home for the old row removed (preferences kept for manga). |
| Tests | `RelatedTitlesOrchestratorTest` (fallback ordering, budgets, TTL), `GraphRelatedProviderTest` (budget with a fake AniList, standalone), `FranchiseOrderTest` (batched = sequential), `RelatedCachePolicyTest`, `WatchOrderTest`. |
| Not yet | New-spin-off badge, other providers. Keyword results are not cached. |

**Manga and novels (2026-12-10, same day).** Built and unit tested, **not yet tested on a device**.

| | |
|---|---|
| What | Manga and novel entry screens get the same two always-visible sections, **Reading order** (hidden when standalone, side stories behind a visible chip) and **Recommendations**, in the old "Suggestions" slot, in the compact and the large layout. Same tiered orchestrator, TitleMatcher, FranchiseOrder, WatchOrder and section composable as anime. |
| Novels | A novel is a manga entry with an LNReader source. AniList is asked for the NOVEL family (a MANGA with format NOVEL), so a manga and its light novel are never mixed (`RelatedFamily`). |
| Tiers | Order: providers only (manga extensions have no typed relations). Recommendations: the source website's suggestions (`getRelatedMangaListByExtension`), then AniList, then the keyword search as the last resort. `CatalogueSource.getRelatedMangaList` no longer runs the keyword search in parallel with the extension. |
| Call budget, cache | As anime: cached 0; tracker id and standalone 1; no id and standalone 2; any series at most 4. Status-aware time to live. Tracker id from the AniList `MangaTrack`. Overflow action "Refresh related". |
| Storage | Manga DB migration 48: `manga_related_ids`, `manga_related_titles`, `manga_related_fetch`. Additive. The anime DB (149/150) is separate. |
| Settings | The Settings > Browse > "Related titles" group applies to anime, manga and novels. Unused `expand_related_animes` / `related_animes_in_overflow` preferences removed. |
| Tests | `MangaRelatedTitlesTest` (fallback order, call budget, standalone, cache, time to live, NOVEL vs MANGA family). |
| Not yet | A device check (a manga with sequels, a one shot, a Royal Road novel, a title AniList cannot match, upgrade over an install for migration 48). |

**Adaptations and hardened chain (2026-12-10).** Built and unit tested, **not yet tested on a device**. Details:
section 14 of the design doc and `docs/related-providers.md`.

| | |
|---|---|
| Adaptations | A visible "Adaptations" row (anime and manga made from this work) on manga and novel entries, "Based on" (the manga or novel behind it) on anime entries, in the order section between the chain and the side-stories chip. A work with only adaptations shows the row without a chain. Tap = global search of the right media type. No migration (new `adaptation` section value). |
| Providers | AniList, then Jikan (MyAnimeList), Kitsu, MangaUpdates (manga/novels), then the keyword search as the very last resort. Tracker ids used when linked (MAL, Kitsu, MangaUpdates, AniList), else a strict title search with cached ids. Comick (no usable API), Anime News Network and Anime-Planet dropped. |
| Resilience | Per-provider rate limit and 10 s call timeout, 30 s per entry, circuit breaker (3 failures in a row = skipped for 10 minutes, in memory). All failed: the old cached answer stays. |
| Settings | Settings > Browse > Related titles: a switch each for AniList, Jikan, Kitsu, MangaUpdates, all on. |
| Not yet | A device check: a light novel with an anime, an anime with a manga source, AniList blocked (airplane mode for its host or the provider switch off) to see Jikan/Kitsu take over, upgrade over an install (no migration this time). |


## Extension health test (Advanced mode, 2026-12-11)

Built and unit tested, **not yet tested on a device**. Settings > Advanced > "Test extensions (beta)" (hidden in Simple mode).

| | |
|---|---|
| What it tests | Only **installed** extensions (manga, anime, novel plugins); never installs, updates or removes anything. Network calls only: popular, search, details, chapters/episodes, pages/videos, novel chapter text. The UI is not driven. |
| Scope | All installed, only manga, anime or novels, or a hand-picked set; "Test again" per extension from the detail dialog; Resume continues a cancelled or interrupted run (results are saved as they come, per extension version). |
| How it runs | Foreground service with a progress notification and Cancel, a partial wake lock (screen off is fine), 15 s probe pass then 20 s full chain (novels 60 s), stop at the first failing stage, max 2 per host. Wi-Fi only by default (pauses when Wi-Fi drops, with a data-use warning when turned off). 4 at once on phones (2 on low-RAM devices, 6 on big tablets), configurable up to 8, held back while the heap is over 80%. |
| NSFW | Extensions the content-warning setting hides are marked **Skipped**, not tested. Untrusted extensions are skipped too. |
| Results | Counts per class, list grouped Working / Slow / Cloudflare / Broken (includes not loadable) / Skipped with filter chips, search, detail dialog. |
| Report | "Share report" sends `ext-health-report.md` + `.json` (app version, Android API level, extension package/version/class/failing stage/error with URL queries and local paths removed; no library, history, device model or identifiers). "Report to developers" opens a prefilled GitHub new-issue page on `addynoven/NeonManga` (label `extension-health`, counts and the broken/slow list cut to 7000 URL characters); the user attaches the shared files and presses Submit. Nothing is uploaded automatically. **Issues must be enabled on the repository** for this to work. |
| Code | Core in `app/src/main/.../extension/health/` (ships in every build). The adb receiver, the installer and `scripts/ext-health.sh` support stay in `app/src/debug` (debug builds only). |

## Recommendations open like in Komikku

| | |
|---|---|
| Tiers | Four tiers, none stops another, shown in this order (duplicates dropped, the open entry never shown): 1) the extension's own related list (with Komikku's one-time "unsupported" flag in `HttpSource`); 2) keyword search in the same source (title, original title and words, Komikku ordering: extension, exact title, original title, longest keyword, fewest results); 3) genre search in the same source, with the extension's own genre filter (`GenreFilterMapper`: group or select named like genre/tag, names matched without regard to case, at most 2 genres, 20 results, 8 s; skipped quietly with no such filter); 4) AniList, Jikan, Kitsu, MangaUpdates (our cache, TTL and circuit breaker unchanged), titles only. A tier that fails gives nothing and the others still show. Each suggestion is saved as a local entry (`networkToLocalManga`) so a tap just opens it. |
| Rate limits (same source) | `SourceGate`: tier 1 first, then tiers 2 and 3; at most 2 requests at once per source, 300 ms between starts; keyword search is the title, the original title and the 4 longest words; a 429, 403, 503 or Cloudflare answer puts the source on a 5 minute cooldown, its remaining requests are dropped, never retried. The source tiers' answer is kept in memory per entry for the providers' cache time (3 days airing, a week, a month finished), so reopening sends nothing; Refresh related bypasses it. The providers run in parallel on their own hosts. The tiers start when the entry page is open, never while scrolling a list. |
| Tracker titles | A tap runs Komikku's smart search (cleaned title, then longest words, best similarity at 0.4 or more) in the source of the open entry (same media type only) and opens the match. No match, an error, or no usable source: a toast and "Find in another source". A long press opens that list at once. |
| Code | `domain/related/service/` (`RelatedTitlesOrchestrator`, `SourceGate`, `SourceSuggestionsCache`), `eu/kanade/domain/related/` (`Sync*RelatedTitles`, `GenreFilterMapper`, `RelatedProviderSetup`), `ui/browse/smartsearch/`. |
| Not copied | Komikku's per-provider recommendation rows and its expand/overflow preferences: the section toggles under Settings already do that job here. The standalone Recommendations screen is still the AniList list (tier 4). |
