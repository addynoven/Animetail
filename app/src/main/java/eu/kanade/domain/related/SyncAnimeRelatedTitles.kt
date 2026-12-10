package eu.kanade.domain.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.related.AnilistRelatedProvider
import eu.kanade.tachiyomi.data.track.TrackerManager
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.repository.AnimeRelatedTitlesRepository
import tachiyomi.domain.related.service.RelatedProvider
import tachiyomi.domain.related.service.RelatedProviderChain
import tachiyomi.domain.track.anime.interactor.GetAnimeTracks
import java.time.Instant
import kotlin.time.Duration.Companion.days

/**
 * Fills the related-titles cache of an anime from the provider chain. Fetched lazily (when the
 * user expands the description) and at most once a week per entry.
 */
@Inject
class SyncAnimeRelatedTitles(
    private val repository: AnimeRelatedTitlesRepository,
    private val getAnimeTracks: GetAnimeTracks,
    private val sourcePreferences: SourcePreferences,
    private val anilist: AnilistRelatedProvider,
) {

    /** The providers in the order they are asked. New providers (Jikan, Kitsu, MangaUpdates...) are added here. */
    private fun providers(): List<RelatedProvider> = buildList {
        if (sourcePreferences.relatedUseAnilist.get()) add(anilist)
    }

    suspend fun await(anime: Anime, forceRefresh: Boolean = false) {
        // Nothing to ask (AniList turned off): do not cache an empty answer for a week.
        val providers = providers().ifEmpty { return }
        val now = Instant.now().toEpochMilli()
        if (!forceRefresh) {
            val fetchedAt = repository.getFetchedAt(anime.id)
            if (fetchedAt != null && now - fetchedAt < TTL) return
        }

        val trackerIds = getAnimeTracks.await(anime.id)
            .filter { it.trackerId == TrackerManager.ANILIST && it.remoteId > 0 }
            .associate { AnilistRelatedProvider.ID to it.remoteId.toString() }

        val query = RelatedQuery(
            entryId = anime.id,
            type = RelatedEntryType.ANIME,
            title = anime.title,
            trackerIds = trackerIds,
        )

        val titles = try {
            RelatedProviderChain(providers, repository).fetch(query, now)
        } catch (e: Exception) {
            logcat(LogPriority.ERROR, e) { "Failed to fetch related titles" }
            null
        } ?: return

        repository.replace(anime.id, titles, now)
    }

    private companion object {
        val TTL = 7.days.inWholeMilliseconds
    }
}
