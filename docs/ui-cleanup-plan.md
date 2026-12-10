# UI / IA cleanup plan (Browse, Settings, Live, Library)

Written 2026-12-10. Goal: organise navigation the way Mihon does (a few clear tabs), without removing any function.

## 1. Before (verified on the emulator and in `BrowseTab.kt`)

Browse top tab row, one scrolling strip of 9 tabs:

`Watch Sources | Manga Sources | Novel Sources | Feed | Watch Extensions | Read Extensions | Novel Plugins | Migrate Anime | Migrate`

(Feed position depends on the Feed prefs: hidden, in front, or after the sources.)

- Extension stores: Settings -> Browse has three rows (anime repos, manga repos, novel stores) plus an overflow shortcut in each Extensions tab. Novel stores were only reachable from the overflow of the Novel Plugins tab.
- Live playlists (M3U sources): only a gear icon inside the Live tab body (`LiveTab`), nothing in Settings.
- Live tab: search + refresh + gear row, a Favorites chip, Category/Country chips, then a "Recently watched" block stacked above "All channels". Rows 48dp with a heart on every row.
- Library: Watch has `Videos | Live`, Read has `All | Manga | Novels`, all hard-coded English literals.

## 2. After

One scheme everywhere: **a content-type switch (Watch / Read / Novels) + Mihon's three tabs.**

Browse top tab row (4 fixed tabs, no scrolling):

`[Feed] | Sources | Extensions | Migrate`

Under the tab row, on Sources and Extensions, a chip row `Watch | Read | Novels` picks which catalogue the tab shows. The choice is shared by both tabs and survives rotation.

| Tab | Watch | Read | Novels |
|---|---|---|---|
| Sources | anime sources | manga sources | novel sources |
| Extensions | anime extensions | manga extensions | novel plugins (LNReader) |
| Migrate | migrate anime | migrate manga | (novels are migrated in Read; chip row shows Watch / Read) |

Everything that existed keeps its screen, actions (global search, filter, refresh, update all, trust all) and search box. Only the wrapping changes. The `BrowseShowExtensionsEvent` result still jumps to the right Extensions catalogue.

## 3. What moves where

- URLs and stores live in **Settings -> Browse**: anime extension repos, manga extension repos, novel plugin stores (already there) and the new **Live TV playlists** row (opens the existing `LiveSourcesScreen`, not rewritten). Each Extensions tab keeps the same one small "Extension stores" overflow shortcut so the three catalogues behave the same.
- The Live gear icon in the Live tab body is gone. A single "more" menu in the Live search row has `Refresh` and `Live playlists` (the small shortcut). The empty states still offer the playlists button.
- Live tab reads like a library: one chip row `All | Favorites | Recent` (single choice) + Category + Country. Favorites and Recent become their own filters instead of stacked blocks; "Clear recent" appears in the Recent view. Channel rows are compact (40dp logo, 1 line subtitle, small heart).
- Library: the `Videos | Live` and `All | Manga | Novels` literals move to `i18n-tail`; same look for both sub-tab rows.

## 4. Not done / out of scope

Playlist and store screens themselves are untouched. No data or prefs change.
