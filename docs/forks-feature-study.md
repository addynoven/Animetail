# Fork feature study — gap list vs. Tachiyomi families

**Date:** 2026-12-07
**Sources:** feature bullets from each fork's `README.md` (authoritative lists), `mihon.app/forks/*`
descriptions, then every bullet checked against this repo with `grep` (exclude `*/build/*`).
`wotaku.wiki/ext` was checked and is an **extension-store directory**, not a fork list — it has no
feature data, but it confirmed the store URLs used in T-02/T-03.
**Scope:** technical capabilities only. No editorial judgement about NSFW.

---

## 1. Forks compared

| Fork | Base | Tracker count | Feature character |
|---|---|---|---|
| Mihon | — | 6 | baseline |
| TachiyomiSY | AZ | 9 | feeds, filters, merge, smart bg, clean titles |
| TachiyomiJ2K | Tachiyomi | 5 | UI redesign, recents, drag-drop, shortcuts |
| Yōkai | J2K | 5 | J2K + NSFW filter + ComicInfo |
| Komikku | SY | 6 | chips, suggestions, bulk actions, progress UI |
| Aniyomi | Mihon | 7 | anime player, related content |
| **Animetail (us)** | Aniyomi | **16** | Aniyomi + Mihon + SY + J2K + Komikku merged |

Our tracker set already exceeds every fork: AniList, Bangumi, Comick, Hikka, Jellyfin, Kavita,
Kitsu, Komga, MangaBaka, MangaUpdates, MyAnimeList, Shikimori, Simkl, Suwayomi, TMDB, Trakt
(`app/src/main/java/eu/kanade/tachiyomi/data/track/`).

---

## 2. Already present (verified — do not re-implement)

### Browse / entries
| Feature | Origin | Evidence |
|---|---|---|
| Saved-search storage + Feed + reorder | SY | 43 files, `FeedSavedSearch`, `ReorderFeed` |
| Feed tab (anime), sort, backup | SY/Komikku | `ui/browse/feed/FeedScreenModel.kt` |
| Global search | SY | `GlobalAnimeSearchScreen`, `GlobalMangaSearchScreen` |
| Source filter page (search + enable/disable all) | SY | 25 files, `SourceFilter` |
| Pinned sources / custom source categories | SY | 32 files |
| Source migration + range selection | SY/Komikku | 158 files, `MigrateAnimeScreen` |
| Long-click add/remove from library everywhere | Komikku | 28 `onLongClickItem` |
| Related entries | Aniyomi | `RelatedAnimesScreen`, `RelatedMangasScreen` |
| Cover-based theme colour | J2K/Komikku | `presentation/theme/CoverBasedTheme.kt` |
| Entry info edit | SY | `EntryEdit` |
| Cover view / share / save | SY | `CoverView` |
| Tag click → local search, long press → global | SY | `onTagClick` |
| Extension repo enable/disable + delete | Komikku | `disabledRepos`, `ExtensionStoresContent` |

### Library
| Feature | Origin | Evidence |
|---|---|---|
| **Dynamic categories (group by source/status/track/tag)** | SY/J2K | `MangaLibraryGroup`, `AnimeLibraryGroup` (BY_SOURCE, BY_STATUS, BY_TRACK_STATUS, BY_TAG, UNGROUPED) |
| Advanced library search (`QueryNode`: exclude, quotes) | SY | `MangaLibraryViewModel:187` |
| Tracking filter + tracked search | SY | `getTrackingFilterFlow()`, `filterTrackedManga` |
| Display modes | J2K/Komikku | Compact, Comfortable, List, CoverOnly, ComfortablePanorama |
| Continue-reading button | SY | `showContinueReadingButton` |
| Hidden/secret categories + auth lock | Komikku | `secretCategoriesRequireAuth`, `SecretCategoryLock` |
| Stats page (manga + anime) | J2K | 9 files |
| Snackbar with undo | J2K | 41 / 13 files |
| Category reorder | SY | `MangaCategoryScreenModel` |

### Reader / player
| Feature | Origin | Evidence |
|---|---|---|
| Auto webtoon detection | SY | `detectWebtoons` pref (default true) |
| Force disable webtoon zoom | SY | `webtoonDisableZoomOut` |
| Double-page / dual page (incl. tablet) | J2K | 12 files, pager + webtoon variants |
| Autoscroll | SY | 10 files |
| Double-tap zoom, volume-key nav, orientation lock | J2K/SY | per-entry `readerOrientation`, `OrientationSelectDialog` |
| Chapter transitions + chapter navigator | J2K | 23 files, `ChapterNavigator.kt` |
| Page preload + image cache size | SY | 19 / 4 files |
| Colour filter, reader themes, keep-screen-on | SY | `ColorFilterPage`, `ReaderTheme` |
| Save/share page image (incl. 2-page combine) | SY | `ReaderViewModel.saveImage/shareImage/shareImages` |
| ComicInfo.xml in local source | Yōkai | 4 files |
| CBZ | SY | 7 files |

### App / infra
| Feature | Origin | Evidence |
|---|---|---|
| AMOLED/pure-black, custom palettes, Monet | Komikku | `themeDarkAmoled`, `ColorPalette` |
| Auto app + extension update | J2K | 21 files |
| 2-way tracker sync | Komikku | 11 files |
| Incognito, data saver | Mihon | 21 / 15 |
| Upcoming / to-be-updated screen | Komikku | 29 files |
| Smart update | SY | `SmartUpdate` |
| Download queue, speed limit, parallel pages/sources | SY | `DownloadPreferences:88-92` |
| Custom chapter swipe actions | SY | `SwipeAction` |
| Update notification with cover | Komikku | `setLargeIcon(notificationBitmap)` |
| Settings search | AZ | `SettingsSearchScreen` |
| Share chapter link | SY | `ReaderActivity:979` |

---

## 3. Confirmed gaps

Legend: ❌ absent · 🟡 partial
Effort: S ≤ ½ day · M ~1–2 days · L > 2 days (touches DB/architecture)

### P1 — cheap, high daily value

| # | Feature | Fork | Status | Effort | Evidence of absence |
|---|---|---|---|---|---|
| **G1** | **Saved-search chips in source browse** | Komikku | ❌ | **S** | No `FilterChip`/`AssistChip` in `BrowseAnimeSourceScreen.kt` or `BrowseMangaSourceScreen.kt`; data layer complete (`SavedSearch`, `GetSavedSearchBySourceId`) |
| G2 | Lewd/NSFW library filter | SY, Yōkai | ❌ | S | No `nsfw`/`lewd` pref; library filters are only downloaded / unread / started / bookmarked / completed / tracked |
| G3 | Quick clean titles | SY | ❌ | S | No title normaliser anywhere |
| G4 | Smart background (page-colour based) | SY | ❌ | S | No dominant/average-colour sampling in reader |
| G5 | Bulk favourite / multi-select in browse | Komikku | ❌ | M | Selection mode exists only in migration screens, not browse |
| G6 | Manga Feed / multi-source Latest | SY, Komikku | 🟡 anime only | M | `domain/.../source/anime/model/FeedSavedSearch.kt` only; no manga feed |

### P2 — medium

| # | Feature | Fork | Status | Effort | Evidence |
|---|---|---|---|---|---|
| G7 | Merge multiple entries | SY, Komikku | ❌ | **L** | `Merge` only in backup/sync; no library merge, no mapping table |
| G8 | Source-website suggestions on entry screen | Komikku | ❌ | M | `RelatedAnimes` is Aniyomi extension-provided, not site scraping |
| G9 | Docked Read/Resume button | Komikku | ❌ | S | Only the cast bubble is docked |
| G10 | In-app global progress banner | Komikku | ❌ | M | Progress is per-screen only |
| G11 | NSFW quick-filter chips (Extensions/Browse/Migration) | Komikku | 🟡 | S | `ContentWarningLabel` shows warnings, no filter |
| G12 | Update-error screen + migrate away | Komikku | 🟡 | M | Only a notification + `animetail_update_errors.txt` |
| G13 | Drag & drop library sorting | J2K, SY, Yōkai | ❌ | **L** | No draggable in `presentation/library`; only category reorder |
| G14 | Recents page | J2K | ❌ | M | No recents screen (History ≠ Recents) |
| G15 | Staggered library grid | J2K | ❌ | S | Display modes lack a staggered variant |
| G16 | Floating search bar | J2K | ❌ | S | No `SearchBar` in library |
| G17 | Collapsible category list view | J2K | ❌ | M | No `expandable`/`animateContentSize` in library |
| G18 | Bulk import custom sources / featured extensions | SY | ❌ | M | No batch import path |
| G19 | Refresh interval for downloaded entries | Komikku | ❌ | S | No such pref |
| G20 | Dynamic shortcuts (resume last chapter) | J2K | ❌ | M | No `ShortcutManager` |
| G21 | Fast browsing for large libraries | Komikku | ❌ | L | Perf work; needs profiling first |

### Not applicable
- E-Hentai / ExHentai native source + login — extension route covers it.
- MangaDex MDList / Neko similar-manga — MangaDex-specific.
- Material-1 hamburger UI — design regression.
- mpv player, related content — already inherited from Aniyomi.

---

## 4. Recommended batch order

1. **G1 chips** — smallest, most visible, all data exists. *(the feature you named)*
2. **G2 NSFW filter** — clone the tracking-filter pattern; ~1 pref + 1 clause.
3. **G3 clean titles** + **G4 smart background** — both self-contained reader/entry utilities.
4. **G5 bulk favourite** + **G11 NSFW chips** — both filter/selection UI.
5. **G6 manga Feed** — port the anime feed; bigger but symmetric.
6. **G7 merge** and **G13 drag-drop** last — the only schema changes.

---

## 5. G1 implementation notes (saved-search chips)

- Data: `SavedSearch` per source already persists (`SavedSearchRepositoryImpl`, `InsertSavedSearch`,
  `GetSavedSearchBySourceId`), and the Feed already consumes it (`FeedAddSearchDialog`).
- Add a `LazyRow` of `FilterChip`s above the list in
  `app/src/main/java/eu/kanade/presentation/browse/anime/BrowseAnimeSourceScreen.kt`
  and `…/manga/BrowseMangaSourceScreen.kt`.
- Expose `savedSearches` from the existing browse screen models (anime model lives under
  `ui/browse/anime/source/browse/`; manga at `ui/browse/manga/source/browse/BrowseMangaSourceViewModel.kt`).
- Chip tap → apply saved query + `AnimeFilterList`/`MangaFilterList` (same path as
  `FeedAddSearchDialog` → `createFeed`).
- Long-press chip → rename / delete. Only render the row when the source has ≥1 saved search, so
  sources without them look unchanged.
- Reuse existing string `saved_searches`; no new translation keys expected.
