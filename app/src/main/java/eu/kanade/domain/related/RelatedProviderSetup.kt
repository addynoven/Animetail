package eu.kanade.domain.related

import eu.kanade.tachiyomi.data.related.AnilistRelatedProvider
import eu.kanade.tachiyomi.data.related.JikanRelatedProvider
import eu.kanade.tachiyomi.data.related.KitsuRelatedProvider
import eu.kanade.tachiyomi.data.related.MangaUpdatesRelatedProvider
import eu.kanade.tachiyomi.data.track.TrackerManager
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.network.interceptor.CloudflareBypassException
import tachiyomi.domain.related.service.ProviderCircuitBreaker
import tachiyomi.domain.related.service.SourceGate
import tachiyomi.domain.related.service.SourceSuggestionsCache

/** What the anime and manga sync share: the tracker to provider id mapping and the one circuit breaker. */
internal object RelatedProviderSetup {

    /**
     * One breaker for the whole app: a provider that is down is skipped for every entry that opens, not only
     * for the one that noticed. In memory, a restart forgets it.
     */
    val breaker = ProviderCircuitBreaker()

    /**
     * One gate for every request the source searches send to a website: 2 at once per source, 300 ms apart, and a
     * source that answers 429, 403, 503 or a Cloudflare challenge is left alone for 5 minutes.
     */
    val sourceGate = SourceGate(isRateLimit = ::isRateLimited)

    /** What the source searches found for an entry, kept as long as the providers' answer so a reopen sends nothing. */
    val mangaSuggestions = SourceSuggestionsCache<SyncMangaRelatedTitles.Outcome>()
    val animeSuggestions = SourceSuggestionsCache<SyncAnimeRelatedTitles.Outcome>()

    private val SLOW_DOWN_CODES = setOf(429, 403, 503)

    /** The website asked to slow down or put a challenge in the way: stop sending it requests for a while. */
    fun isRateLimited(e: Throwable): Boolean {
        return generateSequence(e) { it.cause }.take(5).any {
            (it is HttpException && it.code in SLOW_DOWN_CODES) || it is CloudflareBypassException
        }
    }

    /**
     * The ids the user's trackers already hold, by provider id: exact, so no title search is needed.
     * @param tracks (tracker id, remote id) pairs of the entry.
     */
    fun trackerIds(tracks: List<Pair<Long, Long>>): Map<String, String> = buildMap {
        tracks.filter { (_, remoteId) -> remoteId > 0 }.forEach { (trackerId, remoteId) ->
            val provider = when (trackerId) {
                TrackerManager.ANILIST -> AnilistRelatedProvider.ID
                TrackerManager.MYANIMELIST -> JikanRelatedProvider.ID
                TrackerManager.KITSU -> KitsuRelatedProvider.ID
                TrackerManager.MANGAUPDATES -> MangaUpdatesRelatedProvider.ID
                else -> null
            }
            if (provider != null) putIfAbsent(provider, remoteId.toString())
        }
    }
}
