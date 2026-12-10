package tachiyomi.domain.related.service

import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedTitles
import tachiyomi.domain.related.model.RelatedWant

/**
 * A service that knows how titles relate to each other (AniList today; MyAnimeList through Jikan,
 * Kitsu, MangaUpdates, Comick, Anime News Network later).
 *
 * Providers are tried in order by [RelatedProviderChain] until the order and the recommendations
 * are filled. A new provider only has to implement this interface and be added to the provider
 * list; the UI does not change.
 *
 * Both functions may throw (network errors, rate limits). A throw means "unknown, try again
 * later" and is never cached; returning `null` / empty means "the service has nothing".
 */
interface RelatedProvider {

    /** Stable key for the cache and for [RelatedQuery.trackerIds]. */
    val id: String

    /** Finds the provider's own id for the entry, or `null` when there is no confident match. */
    suspend fun resolve(query: RelatedQuery): String?

    /**
     * The order and recommendations of the entry [externalId] points to. Sections that are not in [want]
     * may be left empty, and their requests should be skipped.
     */
    suspend fun fetch(externalId: String, query: RelatedQuery, want: RelatedWant = RelatedWant.ALL): RelatedTitles
}

/** Remembers which provider id an entry resolved to, including "no match". */
interface RelatedIdStore {

    suspend fun get(entryId: Long, providerId: String): ResolvedId?

    suspend fun put(entryId: Long, providerId: String, externalId: String?, resolvedAt: Long)
}

/** @property externalId `null` when the provider has no match for the entry. */
data class ResolvedId(val externalId: String?, val resolvedAt: Long)
