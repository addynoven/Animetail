# Related titles, watch order and recommendations: design

Status: phases 1 and 2 built 2026-12-10 and reshaped the same day into the tiered orchestrator of section 12, and the same engine brought to manga and novels in section 13 (see `docs/feature-decisions.md` T-17), the rest is design only. Date: 2026-12-10. Read `docs/RULES.md` first.

## 1. Goal

Replace the noisy "related" rows with one clean, trustworthy "Related" experience that covers
anime, manga and novels:

- **Watch / read order:** prequels, sequels, side stories, so someone opening season 3 can see
  how to watch the franchise.
- **Recommendations:** real "if you liked this" titles.
- Keyword search only as a last resort, and quiet.

## 2. What exists today (verified in the code)

There are three separate mechanisms, from three different origins. The owner sees all of them,
which is why the screens feel crowded.

| # | Mechanism | Where it appears | Origin | Data comes from |
|---|---|---|---|---|
| A | **Keyword "related" rows** + "More like these..." | The Related screen / rows (`RelatedMangasScreen`, `RelatedAnimesScreen`, grids) | Komikku (`CatalogueSource.getRelatedMangaListBySearch`) | One source search per title word. Full title, then each word of 2+ letters. One row per keyword. |
| B | **Source relations and recommendations** | End of the expanded description on the anime entry screen (`RelatedAnimeRows.kt`, `AnimeInfoHeader.kt`) | Upstream Animetail (#2378, #598) | The **extension itself**: `source.getRelatedAnimeList(...)` returns named groups ("Sequel", "Prequel", "Recommendations"...). Cached 7 days (`SyncRelatedAnimeWithSource`), max 10 per group, only if `supportsRelatedAnime`. Toggles: Settings > Browse > Relations / Recommendations. |
| C | **Recommendations action** | Entry toolbar > Recommendations (`RecommendsScreen.kt`, commit `312ac7b1b`) | SY-style, built by us (T-09) | AniList GraphQL `recommendations(sort: RATING_DESC)`; tap opens global search in the app. |

How B's "watch order" works: the group **name is chosen by the source**.
`AnimeRelationGroup.isRecommendation` guesses recommendation groups by regex on the name
("recom", "similar", "you may", "might like"). Everything else is shown as a relation (sequel,
prequel, side story). So whether a show has a watch order depends entirely on whether its
extension scrapes it. Manga and novels have no equivalent of B.

## 3. Problems

1. **A is noisy and expensive.** "Dragon Ball Z" returns rows for "dragon" and "ball" that only
   share a word. Results arrive in random order. One request per word. Same for novels.
2. **Duplication.** A, B and C answer the same question three ways, in three places.
3. **Watch order is inconsistent.** Only some anime extensions provide it. Manga and novels
   never do.
4. **C is hidden** behind a toolbar button, and it only does recommendations (no order).
5. B is anime-only and trusts the extension's free-text group names.

## 4. How other forks do it (checked in source)

- **TachiyomiSY** (`exh/recs`): recommendation paging sources for AniList, MyAnimeList,
  MangaUpdates and Comick. No keyword search. Tapping a result searches the sources.
- **Komikku:** SY's recommendations plus the keyword-search related rows (A) we inherited.
- **Mihon:** none. **Aniyomi / Animetail upstream:** extension-provided relations only (B).

## 5. Proposal: one "Related" model with tiers

For every entry (anime, manga, novel), show at the end of the expanded description, and on a
"Related" screen, in this order:

1. **Order** (sequels, prequels, side stories, adaptations). Source of truth, in priority:
   1. the extension's own relations (B), when it has them;
   2. **AniList** `relations` edges (`relationType`: PREQUEL, SEQUEL, SIDE_STORY, PARENT,
      ADAPTATION, ALTERNATIVE, SPIN_OFF, SUMMARY), walked to produce a **franchise order**
      (chain of prequel/sequel). AniList covers anime, manga and light novels, so novels get
      the same feature.
2. **Recommendations**: AniList first. Optional later: MangaUpdates and Comick (manga), MyAnimeList
   via Jikan (anime). One section, merged and de-duplicated, ranked by AniList rating, capped
   (about 12).
3. **Keyword fallback**: only when 1 and 2 are empty. A single row, built from the full title
   and at most the two longest keywords, not one row per word.

Both the old rows (A) and the toolbar action (C) fold into this. The toolbar button can stay as
a shortcut to the full list.

### Matching an entry to AniList

- If the entry already has an AniList tracker link, use that id. Exact and free.
- Otherwise search AniList by title (`Media(search:, type:)`), take the best match only above a
  confidence threshold (normalized title equality or high similarity, same format family:
  ANIME vs MANGA vs NOVEL). Cache the resolved id per entry, including "no match", so we do not
  retry on every open.
- Never show a result we are not confident about. An empty section is better than a wrong one.

### Mapping a tapped result back to the user's source

SY approach: tapping opens a **search in the current source** for the title. If nothing is
found, offer a global search. Keep that behavior; it already exists in `RecommendsScreen`.

## 6. Data and storage

- Anime already has `AnimeRelationRepository` / `AnimeRelationRepositoryImpl` (relations table,
  7 day TTL). Reuse it for the anime side.
- Manga and novels need the same table in the manga DB (`data/src/main/sqldelight`), with a
  migration in the right schema (rule: two schemas, anime and manga).
- New small cache: `entry_anilist_id` (entry id, anilist id or null, resolved at) so matching is
  done once. Same migration rule.
- Network: AniList GraphQL, rate limit about 90 requests/min. Batch where possible, cache
  results 7 days, fetch lazily when the user expands the description, not on library update.

## 7. UI

- One section header "Order" (or "Watch order" for anime, "Reading order" for manga/novels)
  showing a compact horizontal row with a position marker ("1. Season 1", "2. Season 2",
  "You are here", ...), then "Recommendations" as one row.
- Remove the per-keyword rows from the default view.
- Settings > Browse keeps the existing toggles (Relations, Recommendations) and gains
  "Use AniList for related titles" (default on) and "Related by search (fallback)" (default on).
- Loading and empty states are quiet: no spinner rows for sections that have nothing.

## 8. Phases

1. **AniList client** (shared): relations + recommendations query, id matching, cache table.
   Unit tests for the franchise-order walk and title matching.
2. **Anime**: merge B + AniList order into one "Watch order" section; recommendations row.
3. **Manga and novels**: same model, "Reading order"; add the relations table to the manga DB.
4. **Fold in A and C**: single keyword row as fallback, toolbar button opens the full list.
5. Optional: MangaUpdates, Comick, MAL sources.

Each phase is one batched build via `scripts/safe-build.sh` (see rule 13), then a device check
by the owner. Update `docs/feature-decisions.md` and `todo.md` when shipped.

## 9. Risks

- Wrong matches (similar titles, different seasons named alike). Mitigation: tracker id first,
  confidence threshold, show nothing when unsure.
- AniList rate limits and downtime: cache hard, fail silent, fall back to B or A.
- Novel titles on LNReader sources are often fan-translated or alternate-titled, so matching is
  weaker. Mitigation: normalize, try alternate titles (AniList `synonyms`).
- Adult content: AniList `isAdult` entries should follow the app's existing NSFW setting.

## 10. Open questions for the owner

1. Should AniList relations override the extension's own relations when both exist, or merge?
   (Recommended: extension first, AniList fills gaps.)
2. Keep the old per-keyword rows reachable somewhere (an "Advanced: search related" action), or
   remove them fully? (Recommended: keep one fallback row only.)
3. Anime watch order shows only direct prequel/sequel chain, or also side stories, movies and
   specials? (Recommended: main chain by default, side stories collapsed under it.)
4. Add MangaUpdates / Comick / MAL as extra recommendation sources in phase 1, or AniList only
   first? (Recommended: AniList only first.)

## 11. Owner decisions (2026-12-10)

1. **Merge order:** extension relations first, AniList fills the gaps.
2. **Fallback is a provider chain, not one keyword row.** Providers are pluggable and tried in
   order until a section is filled: extension -> AniList -> other services (MyAnimeList via
   Jikan, Kitsu, MangaUpdates, Comick, Anime News Network, others the owner knows of) ->
   keyword search only as the last safety net. Phase 1 ships the provider interface and
   AniList only; the rest plug in later without UI changes. Verify each service's API terms,
   rate limits and stability before building it (Anime-Planet has no official API: scraping
   would be fragile, avoid unless nothing else works).
3. **Order list shows the main chain; side stories are collapsed but never hidden.** The
   collapsed row always shows a visible chip such as "+3 side stories / spin-offs", so the
   owner never misses a spin-off (the "12 episode spin-off I found out about years later" case).
4. **New-spin-off awareness (phase 5):** when a refresh finds a related entry that was not
   there before, mark the entry (badge on the entry and in the library, plus a quiet
   notification if enabled) so a new sequel or spin-off is noticed when it appears.
5. **AniList first, others kept as fallbacks** (see 2).

## 12. Tiered orchestrator, call budget and cache (anime, built 2026-12-10)

Phase 1+2 left three mechanisms on the anime screen (the old keyword "Suggestions" row, the new
sections hidden inside "More", dead `RelatedAnimeRows.kt`), and the keyword job fired in parallel
with the extension call whenever the source supported related entries. Section 12 replaces that.
It is built and unit tested, **not yet tested on a device**.

### Two sections, always visible

On the anime entry screen, in the slot where "Suggestions" used to be (between the description and
the episodes), not behind "More": **Watch order** and **Recommendations**. Each is hidden entirely
when empty. A standalone title (no prequel, sequel, side story, spin-off) shows no Watch order.
"More like these..." stays reachable only as a "More like these..." button on the Recommendations
title, and only when the keyword search produced the row.

### Tiers (`RelatedTitlesOrchestrator`, domain)

| Section | Tier 1 | Tier 2 | Tier 3 | Last |
|---|---|---|---|---|
| Watch order | extension typed relations (`supportsRelatedAnime`) | providers (AniList; later Jikan, Kitsu...) | | none: keyword search cannot give an order |
| Recommendations | extension: typed "Recommendations" groups + the source website's suggestions (`getRelatedAnimeListByExtension` only) | providers | | keyword search: full title + the two longest words, only when everything above is empty |

Each tier runs only if the one above gave nothing. If the extension filled both sections AniList is
not asked at all; if it only has the order, AniList is asked for recommendations only (no walk).
`AnimeCatalogueSource.getRelatedAnimeList` (3 arguments) no longer launches both jobs in parallel:
the keyword job runs only if the extension pushed nothing, and the duplicated dead block in
`getRelatedAnimeListBySearch` is gone (it takes `maxKeywords`). The app does not call the 3-argument
function any more. Keyword results are not cached (they are source entries, not provider data); they
are re-run on an entry open only when the tiers above are empty.

### One-step check and call budget (`GraphRelatedProvider` over `RelatedGraphApi`)

The root request returns format, **status**, relations and recommendations. No prequel/sequel/side
edge means standalone: the walk is skipped. Franchises are walked in batches: each hop is one
`Page { media(id_in: [...]) }` request holding the next prequel and the next sequel together.

| Case | Requests |
|---|---|
| Cached, inside its time | 0 |
| Tracker (or cached) id, standalone | 1 |
| No id, standalone | 2 (search + root) |
| Franchise of any length | at most 4 (search + root + 2 hops), 3 with a tracker id |

Trade-off: the walk reaches three seasons each way from the open entry (the root's edges plus two
hops). A franchise longer than that shows the seasons within reach; opening one of them shows the
rest. The old sequential walk made up to 13 requests and could go 12 deep. The batched walk
returns the same order as the sequential one (covered by `FranchiseOrderTest` against a reference
copy of the old walk) when the budget is not the limit.

### Cache (migration 150, anime DB)

`anime_related_fetch.expires_at`. The time depends on what the root says (`RelatedCachePolicy`):
finished and standalone 30 days; airing or not yet released 3 days (a sequel may be announced);
franchise or unknown status 7 days. Rows written by migration 149 keep their 7 days. A "no match"
stays 30 days in `anime_related_ids`. A tracker linked after an answer was cached makes the cache stale
(its AniList id differs from the id the answer was made for) so the next open refetches. A manual
**Refresh related** (entry overflow menu) refetches past the cache. Failures are never cached and
the old answer keeps showing.

### Settings

One group, Settings > Browse > **Related titles**: Watch order, Recommendations, Use AniList,
Search related titles as last resort (this one is the old `related_animes` preference, shared with
manga and novels since section 13). The three old-row toggles in Appearance
(expand, overflow, home) are removed from the UI; the preferences of expand and overflow were deleted in
the manga pass, the "home" one is still read by the entry toolbar.

## 13. Manga and novels (built 2026-12-10)

Same orchestrator, same two sections, same call budget and cache as section 12. Built and unit tested,
**not yet tested on a device**.

- **Entries.** A novel is a manga entry whose source is an LNReader plugin
  (`LnReaderNovelSource.isLnReaderId`). `SyncMangaRelatedTitles` asks AniList for `NOVEL` then, `MANGA`
  otherwise. AniList has no novel media type: a light novel is a `MANGA` with format `NOVEL`.
  `RelatedFamily` (domain) holds that rule, so a manga is never matched with the light novel of the same
  name and the other way round (`AnilistRelatedProvider` uses it for the search filter and for the relation
  edges).
- **Sections.** "Reading order" (hidden when standalone, side stories behind the visible chip) and
  "Recommendations", in the slot where "Suggestions" used to be, in both the compact layout and the
  large (two panel) layout. The old row, its expand/overflow/button variants and `RelatedMangasRow.kt` are
  gone. "More like these..." stays as the button on the Recommendations title, only when the keyword search
  produced the row. The composable is shared with anime (`RelatedTitlesSectionContent`).
- **Tiers.** Order: manga extensions have no typed relations API, so the extension tier is empty and the
  order always comes from the providers. Recommendations: (1) the source website's suggestions
  (`getRelatedMangaListByExtension`, only when `supportsRelatedMangas`), (2) providers (AniList), (3) keyword
  search, last resort, only when everything above is empty. `CatalogueSource.getRelatedMangaList` no longer
  launches the extension and the keyword search in parallel (the same bug as the anime one), and
  `getRelatedMangaListBySearch` takes `maxKeywords` (full title + the two longest words from the app).
  LNReader plugins do not support related entries, so for novels it is AniList, then the keyword search.
- **AniList id.** The `MangaTrack` of the AniList tracker (`remoteId`), else a strict title match cached
  per entry (including "no match", 30 days).
- **Cache (manga DB migration 48).** `manga_related_ids`, `manga_related_titles`, `manga_related_fetch`
  (with `expires_at`), the same shape as the anime tables from 149/150, additive only. The anime DB is
  separate and untouched. Status-aware time to live as for anime (finished standalone 30 days, airing 3
  days, franchise or unknown 7 days). A tracker linked later makes the cache stale. Overflow action
  **Refresh related** refetches past the cache.
- **Settings.** The same Settings > Browse > "Related titles" group now applies to anime, manga and
  novels (the labels say watch or reading order). The Appearance toggles for the old row were removed with
  the anime pass; their preferences (`expand_related_animes`, `related_animes_in_overflow`) are deleted now
  that nothing reads them.
- **Tests.** `MangaRelatedTitlesTest`: fallback ordering for MANGA and NOVEL queries (website suggestions
  first and AniList only for the order, AniList recommendations before the keyword search, keyword search
  last and once and never in the order), call budget (one shot 2, 1 with a tracker; series at most 4),
  cache and refresh, status-aware time to live, and the NOVEL vs MANGA vs ANIME family matching.
