package eu.kanade.domain.related

import eu.kanade.tachiyomi.data.related.AnilistRelatedProvider
import eu.kanade.tachiyomi.data.related.JikanRelatedProvider
import eu.kanade.tachiyomi.data.related.KitsuRelatedProvider
import eu.kanade.tachiyomi.data.related.MangaUpdatesRelatedProvider
import eu.kanade.tachiyomi.data.track.TrackerManager
import tachiyomi.domain.related.service.ProviderCircuitBreaker

/** What the anime and manga sync share: the tracker to provider id mapping and the one circuit breaker. */
internal object RelatedProviderSetup {

    /**
     * One breaker for the whole app: a provider that is down is skipped for every entry that opens, not only
     * for the one that noticed. In memory, a restart forgets it.
     */
    val breaker = ProviderCircuitBreaker()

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
