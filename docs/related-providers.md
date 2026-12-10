# Related-titles providers (verified 2026-12-10)

Which web services fill the order ("Watch order" / "Reading order"), the adaptations and the recommendations
of an entry, in which order they are asked, and what each one can really do. Design of the engine:
`docs/related-and-recommendations-design.md`. Status of the decisions: `docs/feature-decisions.md`.

Chain order (owner decision): **AniList -> Jikan (MyAnimeList) -> Kitsu -> MangaUpdates**, then the source's
keyword search as the very last resort. Comick, Anime News Network and Anime-Planet are out (see the end).

All checks were read-only requests with a normal browser User-Agent, a handful per service, spaced out.

## What held up

| | AniList | Jikan v4 (MAL) | Kitsu | MangaUpdates v1 |
|---|---|---|---|---|
| Anime order | yes | yes (`/anime/{id}/relations`) | yes (`media-relationships`) | no |
| Manga order | yes | yes (`/manga/{id}/relations`) | yes | partial (see below) |
| Novel order | yes (format NOVEL) | not used (see below) | yes (subtype `novel`) | partial |
| Adaptation / source | `ADAPTATION`, `SOURCE` edges | relation `Adaptation` | role `adaptation` (both ways) | `Adapted From` (source) |
| Recommendations | yes | yes (`/recommendations`, with votes) | **no such endpoint** | yes (`recommendations`, weighted) |
| Covers in relations | yes | **no** (name + MAL url only) | yes (`posterImage`, with `include`) | no |
| Search | GraphQL `search` | `/anime?q=`, `/manga?q=` | `filter[text]=` | `POST /series/search` |
| Rate limit | 90/min (we use 80) | 3/s and 60/min | not documented | not documented |
| Tracker in the app | AniList (2) | MyAnimeList (1) | Kitsu (3) | MangaUpdates (7) |

### Jikan v4, `https://api.jikan.moe/v4`

- **Not verified live from this machine**: `api.jikan.moe` only publishes an AAAA record (IPv6, Hetzner) and this
  server has no IPv6 route, so every request timed out (also an example of why the chain needs timeouts). Everything
  below comes from the official OpenAPI file (`jikan-me/jikan-rest`, `storage/api-docs/api-docs.json`), which is the
  source of the docs site. **Check on a device.**
- Rate limiting policy (official docs): daily unlimited, **60 requests per minute, 3 per second**; 429 when exceeded,
  500/503 when MyAnimeList is down (Jikan scrapes MAL). `ETag` and `If-None-Match` are supported.
- `GET /anime/{id}/relations` and `/manga/{id}/relations` -> `data: [{ relation: "Sequel", entry: [{ mal_id, type, name, url }] }]`.
  `type` is only `anime` or `manga`: **a light novel is a `manga` there**, so novels cannot be told from manga in
  relations. For that reason Jikan is skipped for NOVEL entries (no request at all).
- Relation names (MAL's fixed list): Adaptation, Alternative setting, Alternative version, Character, Full story,
  Other, Parent story, Prequel, Sequel, Side story, Spin-off, Summary.
- `GET /anime/{id}/recommendations` and `/manga/{id}/recommendations` -> `data: [{ entry: { mal_id, url, images, title }, votes }]`.
- `GET /anime?q=&limit=` and `GET /manga?q=&limit=` search; manga results carry `type` (Manga, Novel, Light Novel,
  One-shot, Manhwa, ...) and `titles[]`.
- Id mapping: the MAL tracker's `remote_id` is the MAL id, used as is. Otherwise title search with the strict
  `TitleMatcher`, id cached per entry (also "no match").

### Kitsu, `https://kitsu.io/api/edge` (JSON:API, `Accept: application/vnd.api+json`)

- `GET /anime/{id}/media-relationships?include=destination&page[limit]=20&fields[anime]=...&fields[manga]=...` returns
  one row per relation, `attributes.role`, and the destination (anime or manga) in `included` with its title,
  subtype, start date and poster. Verified for anime 7442 (Attack on Titan), manga 14916 and novel 26852 (Overlord).
- Roles seen: `sequel`, `prequel`, `side_story`, `spinoff`, `alternative_version`, `alternative_setting`,
  `adaptation`, `summary`, `full_story`, `parent_story`, `character`, `other`.
  `adaptation` is used in both directions (anime -> its source manga, novel -> its anime), so the direction comes
  from the media types, not from the role.
- Subtypes: anime `TV, movie, OVA, ONA, special, music`; manga `manga, novel, manhua, manhwa, oneshot, doujin, oel`.
  Novel and manga are told apart by `subtype == "novel"`.
- **No `franchise` route** (404) and **no recommendations**: Kitsu fills the order and adaptations only.
- Search: `GET /anime?filter[text]=...&page[limit]=10`, `GET /manga?filter[text]=...` (add `filter[subtype]=novel`
  for novels). Titles in `attributes.titles` and `canonicalTitle`.
- Id mapping: the Kitsu tracker's `remote_id` is the Kitsu media id (it is sent as `media_id` by the tracker).
  There is also `/mappings?filter[externalSite]=myanimelist/anime&filter[externalId]=...&include=item` (verified)
  but it is not needed: the app already holds the Kitsu id or searches by title.
- Rate limit: none documented, no rate-limit headers. We use a conservative 30 requests per minute.

### MangaUpdates, `https://api.mangaupdates.com/v1`

- `POST /series/search` with `{"search": "...", "stype": "title"}` -> `results[].record` with `series_id`, `title`,
  `type` (Manga, Novel, Manhwa, Manhua, Doujinshi...), `year`. Verified.
- `GET /series/{id}` really returns `related_series`, `recommendations` and `category_recommendations` (verified on
  Overlord manga and novel, Konosuba, SAO: 3-8 related, 5 recommendations each).
  - `related_series[]`: `{ relation_type, related_series_id, related_series_name }`. Types seen: `Spin-Off`,
    `Side Story`, `Adapted From`, `Alternate Version`. No prequel/sequel in the samples: MangaUpdates models series
    as separate works, so the **order is mostly side stories**; no cover, no year, no format for related entries.
  - `recommendations[]`: `{ series_id, series_name, series_image.url.original, weight }` (user recommendations,
    weighted). `category_recommendations` is a genre-similarity list and is **not used** (noisy).
  - Novels carry the suffix ` (Novel)` in their name; that is the only way to tell a related novel from a manga, and
    it is what the provider uses.
- Id mapping: the MangaUpdates tracker's `remote_id` is the v1 `series_id` (it is used as `/v1/series/{id}`).
  Not asked for anime entries at all.
- Rate limit: none documented; the API asks for sensible use. We use 30 requests per minute.

## What was dropped

- **Comick**: `api.comick.fun` does not resolve any more and `comick.io` has no documented public API. There is a
  Comick tracker in the app but nothing usable for relations. Dropped.
- **Anime News Network**: XML encyclopedia API with a hard 1 request/second/IP limit and no recommendations;
  skipped by decision.
- **Anime-Planet**: no public API; skipped by decision.

## How the app uses them

- `AnilistRelatedProvider`, `JikanRelatedProvider`, `KitsuRelatedProvider`, `MangaUpdatesRelatedProvider` in
  `eu.kanade.tachiyomi.data.related`, all behind `RelatedProvider`. The three that expose a relation graph use the
  shared `GraphRelatedProvider` (search -> root -> at most two more hops, see `FranchiseOrder`).
- Per provider: its own OkHttp client with a rate limiter (`rateLimit`), a 10 s call timeout, and a 5 s connect
  timeout.
- `RelatedProviderChain` additionally wraps each provider in a timeout (`PROVIDER_TIMEOUT`, 30 s for a whole
  entry) and a **circuit breaker** (`ProviderCircuitBreaker`): after 3 consecutive failures a provider is skipped
  for 10 minutes (in memory, shared across entries, a success resets the count). When every provider fails or is
  skipped the chain returns `null`, the orchestrator keeps showing the old cached answer, and only if there is
  still nothing for the recommendations the keyword search runs.
- A provider that returns nothing is not a failure. The chain moves on to the next provider only for a section that
  is still empty (order, adaptations and recommendations are filled independently, first non-empty wins).
- Tracker ids: when the entry is linked to MyAnimeList, Kitsu or MangaUpdates (or AniList) that id is used and no
  search is made. Otherwise a title search with the strict `TitleMatcher`; the id, including "no match", is cached
  per entry and provider in `*_related_ids` (a no match is retried after 30 days).
- Settings > Browse > Related titles: one switch each for AniList, Jikan, Kitsu and MangaUpdates, all on by default.

## Adaptations (AniList ADAPTATION and SOURCE, Jikan Adaptation, Kitsu adaptation, MangaUpdates Adapted From)

Stored in `RelatedTitles.adaptations` and shown as its own visible row in the order section, never folded into the
side-stories chip. Classification by the media types of the entry and the other work
(`RelatedFamily.adaptationKind`):

| entry | other work | kind | label |
|---|---|---|---|
| anime | manga or novel | `SOURCE` | "Based on" |
| manga | anime | `ADAPTATION` | "Adaptation" |
| manga | novel | `SOURCE` | "Based on" |
| novel | anime or manga | `ADAPTATION` | "Adaptation" |
| same type | | stays an ordinary side story (`ADAPTATION`) | |

The row heading is "Adaptations" when it holds any adaptation, "Based on" when it only holds sources. A work with
only adaptations (the typical light novel) has no prequel/sequel chain, so `hasOrder` stays false and the chain stays
empty, but the section is shown (`showsOrderSection`) with the adaptations row. The side-story chip is unchanged.
Tapping opens a global search of the right media type (anime search for anime formats, manga search otherwise).
No schema change: the cache uses a new `section = 'adaptation'` value in the existing text column.
