# IPTV / Live TV — design (todo P-01, P-04)

Status: **design only, nothing implemented.** Written 2026-12-10. Implementation starts after the owner confirms the open questions in §12.

## 1. Goal

A **Live** tab with channels from M3U playlists (primarily `iptv-org/iptv`, plus other public lists), where the user can add their own M3U URL, local M3U file or Xtream Codes login. A **Live sources** screen manages those playlists the way anime/manga/novel stores manage extensions: add, remove, enable/disable, refresh, with seeded defaults.

The app ships only playlist URLs, never streams.

## 2. What exists today

| Piece | Where | State |
|---|---|---|
| Watch sub-tabs `Videos \| Live` | `ui/library/anime/AnimeLibraryTab.kt:238` (`watchTabs`), commit `7a17d8e3d` | Live is a hard-coded placeholder `Text("Live TV & Streams (IPTV) coming next")` at ~line 300. This is the single hook the Live UI replaces. |
| Direct-URL playback | `ui/player/network/NetworkStreamRequest.kt`, `PlayerActivity.newStreamIntent()`, `PlayerViewModel.prepareNetworkStream()`, `ui/more/NetworkStreamScreen.kt` | **Reusable as-is.** Takes `url`, `title`, headers (`NetworkHeader` list → user-agent/referrer fit here). Sets `isNetworkStreamSession`, so no episode/history/seen writes (`PlayerActivity.kt:2545`). Backed by mpv (`aniyomi-mpv`), which plays HLS/TS natively. |
| Cleartext HTTP | `res/xml/network_security_config.xml` | Allowed (needed: ~2.1k of the 11.4k iptv-org streams are `http://`). |
| Store-screen pattern | `source/novel/LnReaderPluginStore.kt` (prefs-JSON list of installed items, `StateFlow`, repo URL editor) + `ui/browse/novel/NovelPluginsTab.kt` (320 lines, a `TabContent` in Browse) | Closest template. A parallel worker is currently reworking the novel stores screen, so **this design does not touch those files**. |
| Browse tabs | `ui/browse/BrowseTab.kt` assembles `TabbedScreen` content (anime/manga/novel sources, extensions, plugins, migrate). | Adding a Live-sources tab here is a 3-line change but conflicts with the novel worker's edits; sequence it later (see §8). |
| Anime source API | `eu.kanade.tachiyomi.animesource.*` (`AnimeSource`, `SAnime`, `SEpisode`, `Video`), extension APKs, `anime` DB, library, history, tracking | **Not suited**, see §3. |
| Existing IPTV code | none (`grep` for `m3u`/`tvg`/`iptv` finds only HLS-download helpers) | Greenfield. |

## 3. Decision: new Live subsystem, not an `AnimeSource`

Rejected: expose an IPTV playlist as an anime extension source (a `CatalogueSource` returning `SAnime`/`SEpisode`).

- The anime model is *series → episodes → persisted progress*. Channels are an endless stream: no episodes, no "seen", no library membership, no updates. We would fake each channel as an anime with one episode and fight library, history, tracker, download, and "continue watching" side effects.
- 10k+ channels per list would be written into the anime DB as rows and churn on every refresh.
- Extension APKs are the wrong delivery for data: a playlist is a URL, not code. Users add M3U links in seconds; they will not build an extension.
- The player side needs the *opposite* of episode logic (no seek bar, no next-episode, no resume).

Chosen: **a small standalone `live` package** (model + parser + store + repository + UI) that plays through the existing `NetworkStreamRequest` path. It reuses the player, the network stack (`NetworkHelper`), and the prefs-JSON store pattern, and nothing else from the anime stack.

Package: `eu.kanade.tachiyomi.live` (data/parsing/repository) and `eu.kanade.tachiyomi.ui.live` (screens), strings in `i18n-tail`. Presentation composables in `eu.kanade.presentation.live`, as the rest of the app does.

## 4. The data (verified 2026-12-10)

### 4.1 iptv-org playlists (the seed)

`https://iptv-org.github.io/iptv/…` (repo licence: Unlicense; 146k stars, active daily):

| URL | Size / channels |
|---|---|
| `index.m3u` (everything) | 2.6 MB, 11,403 channels |
| `index.category.m3u`, `index.country.m3u`, `index.language.m3u`, `index.region.m3u` | 2.7 MB each, same channels regrouped |
| `categories/<id>.m3u` (30 ids: news, sports, kids, movies, …) | tens to hundreds of KB |
| `countries/<cc>.m3u` (e.g. `in`), `languages/<iso3>.m3u` (e.g. `hin`), `regions/…`, `subdivisions/…`, `cities/…` | 10 KB–1 MB |

Playlist shape (sampled from `index.m3u`):

```
#EXTM3U x-tvg-url="https://epg.kanya.io/us/guide.xml.gz"
#EXTINF:-1 tvg-id="00sReplay.us@SD" tvg-logo="https://…png" group-title="Movies",00s Replay
#EXTVLCOPT:http-referrer=http://www.radio2m.ma/
#EXTVLCOPT:http-user-agent=Mozilla/5.0 …
https://jmp2.uk/plu-….m3u8
```

Facts that shape the parser:

- `group-title` is **`;`-separated multi-category** (`Entertainment;Family;General`) in iptv-org lists. Split on `;`.
- No `tvg-country` / `tvg-language` attribute. **Country = suffix of `tvg-id`** (`<ChannelId>.<cc>@<FeedId>`; here `us`). Language is not in `index.m3u`; it comes only from the per-language/per-country playlists (so a language filter needs either those playlists or the API).
- 830 channels carry `#EXTVLCOPT:http-referrer` / `http-user-agent` lines. They must be turned into request headers or those channels fail (403).
- Header `x-tvg-url` is a single XMLTV guide (US only in `index.m3u`), so EPG coverage by playlist is partial.
- 96% of streams are `.m3u8` (HLS); the rest are `.ts`/DASH/direct.
- Dead links are normal. iptv-org checks and prunes upstream, but a given stream can be down at any time.

### 4.2 iptv-org JSON API (`https://iptv-org.github.io/api/…`)

| File | Size | Use |
|---|---|---|
| `channels.json` | 8.0 MB | id, name, country, categories, `is_nsfw`, `closed`, `replaced_by`, website |
| `streams.json` | 4.0 MB | channel/feed, url, `quality` (e.g. 720p), labels (`Not 24/7`), `user_agent`, `referrer` |
| `feeds.json` | 8.2 MB | per-feed `languages`, `broadcast_area`, format |
| `categories.json` (3 KB), `countries.json` (19 KB, with flag + languages), `languages.json` (269 KB) | small | picker labels |
| `logos.json` 5.8 MB, `guides.json` 25.9 MB | | **not used** (logos are in the M3U; guides.json is site/site_id mapping for iptv-org's own EPG grabber, not guide data) |

Decision: **v1 uses the M3U playlists only.** Joining 20 MB of JSON on a phone is slow and wasteful when the M3U already contains name, logo, category, headers, URL. The small files (`categories`, `countries`, `languages`) are fetched to label the catalog picker (§8) and can be bundled as a fallback asset. The big JSON becomes an optional "enriched iptv-org" source type in phase 3 only if language/quality/closed filtering proves needed (it would add language, `quality`, `is_nsfw`, closed filtering).

NSFW: iptv-org stopped distributing NSFW channels in the playlists (Jan 2024), so no extra filter is built (consistent with the G2/G11 decisions in `feature-decisions.md`). User-added playlists are the user's responsibility.

### 4.3 Other playlist projects

Verified via GitHub API: `Free-TV/IPTV` (22.6k stars, active; `playlist.m3u8`, 2,190 channels, has `tvg-country`, `tvg-id`, `tvg-name`, `group-title` = country, large multi-file XMLTV list in `x-tvg-url`, no licence metadata). It is the second seed (disabled by default). Other repos from a GitHub star search are small (<200 stars) or are tools (proxies, checkers), so no further seeds; the user adds the rest by URL. I did not verify any third-party "mega list" repos and recommend not seeding unverified ones.

## 5. Data model

```kotlin
enum class LiveSourceType { M3U_URL, M3U_FILE, XTREAM }

@Serializable
data class LiveSource(
    val id: String,                 // uuid, or stable id for seeds ("iptv-org-all")
    val name: String,
    val type: LiveSourceType,
    val url: String,                // M3U url / content:// uri / Xtream host
    val username: String? = null,   // Xtream
    val password: String? = null,   // Xtream
    val epgUrl: String? = null,     // override; else playlist x-tvg-url / Xtream xmltv.php
    val userAgent: String? = null,  // per-source override
    val enabled: Boolean = true,
    val seeded: Boolean = false,    // seeds can be disabled / reset, not deleted
    val lastFetchedAt: Long = 0,
    val channelCount: Int = 0,
    val lastError: String? = null,
)

data class LiveChannel(
    val key: String,                // stable: sourceId + (tvgId ?: sha1(name+url))
    val sourceId: String,
    val tvgId: String?,
    val name: String,
    val logo: String?,
    val categories: List<String>,   // split group-title on ';'
    val country: String?,           // iptv-org: tvg-id suffix; Free-TV: tvg-country
    val language: String?,
    val url: String,
    val headers: Map<String, String>, // user-agent / referer from EXTVLCOPT or EXTINF attrs
    val quality: String?,           // parsed from "(720p)" in the name, if any
)

@Serializable
data class LiveFavorite(val sourceId: String, val channelKey: String, val name: String, val logo: String?, val url: String, val headers: Map<String, String>)
```

Favorites carry a snapshot so they still play when the source is disabled, offline or the channel dropped out of the list.

**Duplicates.** One logical channel often appears several times (feeds, mirrors, same `tvg-id` with different `@SD/@HD`). `LiveChannelIndex` groups by `tvgId` (fallback: normalized name) into `LiveChannelGroup(channel, alternates)`. The list shows one row per group; playback tries alternates in order when the first fails (§7).

## 6. Storage and loading

- **Sources, favorites, recents:** preferences JSON via `PreferenceStore`, exactly like `LnReaderPluginStore` (`live_sources_v1`, `live_favorites_v1`, `live_recents_v1`). Small, no migration, simple backup later. No SQLDelight schema change in phases 1–3, so none of the "two DB schemas" risk.
- **Channel cache:** raw playlist saved to `cacheDir/live/<sourceId>.m3u` with `ETag`/`Last-Modified` revalidation and a TTL (default 12 h, manual refresh available). Parsed on a background dispatcher into an in-memory index. 11k channels is roughly 5–10 MB of objects, acceptable; the full `index.m3u` parses in well under a second with a line-based reader.
- **Network:** `NetworkHelper.client`, reuse `awaitSuccess`. Gzip handled by OkHttp.
- **Lazy by design:** seeded defaults are registered at first run but **nothing is fetched until the user opens the Live tab** (no background network on install, no weekly job in v1).
- **Credentials:** Xtream username/password live in the sources pref. They must be redacted from logs, error messages shown in the UI, and excluded from any future shareable export. Treat as private data.
- SQLDelight (anime DB, with a migration) is only introduced if EPG programme storage needs it (phase 4).

## 7. Parsing

`M3uParser` (pure Kotlin, in `domain`-free `live` package so it is unit-testable on JVM):

- Line-oriented streaming parse over `BufferedReader`; tolerates `\r\n`, BOM, blank lines, `#EXTGRP`, unknown tags.
- `#EXTINF:<dur> key="value" …,<display name>`; attribute regex handles quoted values with commas/semicolons; display name is text after the first comma not inside quotes.
- `#EXTVLCOPT:http-user-agent=` / `http-referrer=` (and `#EXTHTTP:{json}` from some lists) attach to the next URL → `headers`.
- `x-tvg-url` / `url-tvg` on `#EXTM3U` → playlist EPG url(s) (comma-separated allowed).
- A `#KODIPROP`/DRM entry (Widevine etc.) is detected and the channel is **kept but flagged unsupported** (mpv cannot play DRM); shown greyed with a note, not silently dropped.
- Name cleanup: strip trailing `(720p)`/`Ⓢ`/`[Geo-blocked]` markers into `quality` / labels.
- Fixtures for unit tests: trimmed real `index.m3u`, Free-TV, and a hostile file (missing URL line, duplicated EXTINF, garbage). Tests live beside the parser.

**Xtream Codes** (phase 3): `GET {host}/player_api.php?username=&password=` (validates, returns account + expiry), `&action=get_live_categories`, `&action=get_live_streams` (→ `stream_id`, `name`, `stream_icon`, `category_id`, `epg_channel_id`). Playback URL `{host}/live/{user}/{pass}/{stream_id}.m3u8` (offer `.ts` fallback). Short EPG: `&action=get_short_epg&stream_id=&limit=`; full guide `{host}/xmltv.php?username=&password=`. Adapter maps these to `LiveChannel`.

## 8. UI

### 8.1 Live tab (replaces the placeholder in `AnimeLibraryTab.kt`)

`LiveTab(contentPadding)` composable hosted by a `LiveScreenModel` (Voyager `StateScreenModel`, `Injekt`/Metro like neighbours). Only the placeholder `Box` in `AnimeLibraryTab` changes (≈ 8 lines → one call), keeping the diff tiny.

- **Search:** text field at the top, 250 ms debounce, matches name/tvg-id/category, run off the main thread over the in-memory index.
- **Filters** (chips opening bottom sheets with multi-select + search): *Category* (from data, seeded labels from `categories.json`), *Country* (flag + name from `countries.json`, derived from tvg-id), *Language* (only when the source provides it), *Source*, and a **Favorites** toggle chip. Filter state survives rotation (`rememberSaveable`) and is remembered per session.
- **List:** `LazyColumn`, row = logo (Coil, placeholder), name, category/country subtitle, quality badge, heart toggle. Optional grid mode later. Sections when no filter/search is active: **Favorites** and **Recently watched** pinned above "All channels". 11k rows are fine because the list is lazy and the model is precomputed; avoid per-row recomposition by using stable keys (`channel.key`).
- **States:** first launch (sources seeded, not yet fetched) → loading; error → retry + "Manage sources"; no enabled sources → empty state with "Add a source".
- **Top actions:** refresh, "Manage sources" (opens §8.2).
- Long-press row: favorite, copy stream URL, open in external player (`ExternalIntents` already exists).

### 8.2 Live sources screen (the "extension store" analogue)

Separate Voyager `Screen` (`LiveSourcesScreen`) so it does not edit `NovelPluginsTab.kt` or `BrowseTab.kt` in v1.

- Rows: name, type chip (M3U / Xtream / File), channel count, "updated 2 h ago", error text; **enable switch**, overflow (refresh, edit, delete). Seeded rows can be disabled and "reset to default", not deleted.
- **Add:** FAB → dialog with segmented type selector: *M3U URL* (name + URL, "paste from clipboard"), *Xtream* (host, user, password, tests login before saving), *Local file* (SAF `OpenDocument`, persists the URI permission). Optional EPG URL, optional user-agent. URLs validated (http/https/content).
- **Catalog picker** ("Add from iptv-org"): lists countries / categories / languages from the small API JSON (bundled fallback) with a one-tap *Add* that creates an `M3U_URL` source at `…/countries/<cc>.m3u` etc. Adding a country pack is much lighter than enabling the 2.6 MB all-channels list; this is the lean path for slow connections.
- **Entry points:** (a) toolbar action in the Live tab (phase 2); (b) a "Live" tab inside Browse (`BrowseTab.kt`) mirroring extensions/plugins for consistency, added **after** the novel-stores worker has pushed, to avoid a merge conflict in `BrowseTab.kt` (it adds one `liveSourcesTab()` line in each of the `when` branches).

### 8.3 Seeded defaults

| Seed | URL | Default |
|---|---|---|
| iptv-org – All channels | `https://iptv-org.github.io/iptv/index.m3u` | enabled |
| Free-TV/IPTV | `https://raw.githubusercontent.com/Free-TV/IPTV/master/playlist.m3u8` | disabled |

Users can then add per-country/category/language iptv-org packs from the catalog. Open question §12 asks whether the "All" list should instead default to disabled with a first-run chooser.

## 9. Player integration

Reuse `PlayerActivity.newStreamIntent(context, NetworkStreamRequest(url, title, headers = …))`. The path already avoids watch history and episode state.

Gaps to close (small, all behind a default-false flag so existing network-stream behaviour is unchanged):

1. **`isLive` flag** on `NetworkStreamRequest` (default `false`, so existing JSON stays compatible). With it the player hides seek bar / ±10 s / next-episode / speed, and never persists progress. Needs a look at the control composables under `ui/player/controls`.
2. **Channel zapping.** A `LiveSession` singleton holds the current filtered list and index; the player's prev/next buttons (and swipe, optional) call it and push a new `NetworkStreamRequest` through the existing `onNewIntent` path (`handleNetworkStreamIntent`).
3. **Failover.** On mpv load failure (`end-file` error) retry the next alternate stream of the same group, with a toast "Trying backup stream (2/3)"; after the last, show an error with Retry. Also reconnect on stall for long-running streams.
4. **Cache proxy.** `VideoCacheProxy` / `retryWithoutVideoCache` exist for episode playback. Live must **bypass the cache proxy** (and demuxer read-ahead tuning should stay small) — needs a check in `PlayerViewModel.prepareNetworkStream`, not verified yet.
5. **Cast/PiP/background:** `CastManager` and PiP already exist for episode playback; behaviour with live HLS must be checked on a device. Cast is *not* in scope for v1 unless it works unchanged.
6. **Headers:** map `LiveChannel.headers` → `NetworkHeader` (user-agent, referer). Per-source user-agent override applied first.

DRM-flagged channels are not launched.

## 10. EPG (phase 4, optional)

XMLTV (`<channel>`, `<programme start stop channel>`), plain or `.gz`. Use `XmlPullParser` streaming, keep only channels present in the enabled lists and a window of about −2 h…+24 h, so a 25 MB feed does not become 25 MB in memory. Matching by `tvg-id` (iptv-org ids like `ABC.us`; the `@SD` feed suffix is stripped for EPG matching). Fetch on Wi-Fi only, once per day, and **off by default** under Settings → Power-user. UI: "now / next" line on each row and a small program sheet in the player. Xtream gives `get_short_epg` per channel and needs no bulk download.

Caveat: `index.m3u` points at a single US guide and `guides.json` is only a grabber mapping, so EPG for most iptv-org channels will be missing. EPG is a nice-to-have, not a v1 requirement.

## 11. Settings / gating

- `todo.md` P-04 says Live TV mode is **off by default**, behind a mode toggle. The Live sub-tab already ships on main nav, so: keep the sub-tab visible, show the "Add a source / enable defaults" state, and only start any network activity once the user opens it. A real `Settings → Power-user → Live TV` toggle (hide the sub-tab + free the cache) is a phase-4 follow-up with P-04.
- Strings in `i18n-tail` (no hard-coded literals like the current placeholder); sources and favorites included in **Backup** only in phase 4 (credentials excluded by default).

### 11.1 Future: Stremio-style add-ons

The owner noted Stremio add-ons (plain HTTP + JSON manifest/catalog/stream endpoints, see wotaku.wiki/ext/) are easy to consume. Not in scope for v1, but `LiveSourceType` is an enum precisely so an `ADDON` type (manifest URL → `tv` catalog → stream resolve) can be added later without touching the Live UI.

## 12. Risks

| Risk | Mitigation |
|---|---|
| **Legality / store policy.** Playlists point at third-party streams of unclear rights. | App ships no streams, only a public-list URL the user can remove; copy says so; fork is sideloaded (not Play). Matches the "legal Live TV" wording of P-01: iptv-org only lists publicly available streams. User-added content is theirs. |
| Dead/geo-blocked streams (common). | Failover to alternates, clear error, "Not 24/7"/quality hints; no promise of 100% availability. |
| 11k-row list performance and memory. | Lazy list, stable keys, in-memory precomputed lower-cased index, filtering off main thread. Lean country packs encouraged. |
| Parser edge cases (quotes, missing URLs, weird tags). | Streaming parser + fixture tests incl. hostile file. |
| Missing request headers → 403. | `EXTVLCOPT`/`EXTHTTP` → headers; verified present on 830 iptv-org channels. |
| Cleartext/redirect/TLS oddities. | Already allowed cleartext; OkHttp for playlist fetch, mpv for playback. |
| Credentials leak (Xtream). | Redact in logs/errors; exclude from export/backup by default. |
| DRM channels. | Detect and mark unsupported. |
| Player assumes episodes (seek bar, next episode, history). | `isLive` flag (§9.1); device test required. |
| Merge conflicts with the parallel novel-stores worker. | This phase adds only a new package + docs; `AnimeLibraryTab.kt` is a one-hunk change; `BrowseTab.kt` entry is deferred (§8.2). Upstream sync: new files are conflict-free. |
| Upstream (Aniyomi/Animetail) later adds its own live support. | Fork-only code in its own package; not PR'd upstream. |
| Cannot verify playback off-device. | Unit-test parser/index; **everything about mpv playback, zapping, PiP, cast, orientation must be device-tested** (RULES §3.6). |

## 13. Phased plan

**Phase 1 — Playable list (MVP).** `live` package: `LiveSource`/`LiveChannel`, `M3uParser` + tests, `LiveSourceStore` (prefs, seeds), `LiveRepository` (fetch + cache + index), `LiveScreenModel`, Live tab replacing the placeholder with search + category/country filters, tap-to-play via `newStreamIntent` with headers, `isLive` flag hiding episode controls. Strings in `i18n-tail`.

**Phase 2 — Manage and personalize.** `LiveSourcesScreen` (add M3U URL / local file, remove, enable, refresh, seeded reset), iptv-org catalog picker, favorites + recents sections, alternate-stream failover, channel zapping (`LiveSession`), toolbar entry.

**Phase 3 — Providers.** Xtream Codes login + adapter, Browse-tab "Live" entry (after novel worker lands), language filter (via per-language packs or enriched API source), grid mode.

**Phase 4 — Polish.** XMLTV EPG now/next (opt-in), Settings → Power-user Live toggle (with P-04), backup/restore of sources and favorites, background refresh worker (optional), cast/PiP polish.

Each phase is one batched build (`./gradlew :app:assembleDebug`, `spotlessCheck`, parser unit tests) followed by a device check; `feature-decisions.md` and `todo.md` updated when it ships.

## 14. Open questions for the owner

1. Seed `iptv-org – All channels` as **enabled** (my recommendation: it is the headline feature, one 2.6 MB fetch on first open of Live) or disabled with a first-run chooser?
2. Seed Free-TV/IPTV disabled (recommended) or enabled?
3. Xtream Codes and local-file M3U in phase 3 as planned, or pull Xtream into phase 2?
4. Cast for live streams: in scope or later?
5. Entry for the sources screen: toolbar of the Live tab first (recommended, no conflict), Browse tab later?
