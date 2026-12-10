package eu.kanade.domain.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.entries.anime.interactor.SyncRelatedAnimeWithSource
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.anime.model.toSAnime
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.AnimeCatalogueSource
import eu.kanade.tachiyomi.animesource.AnimeSource
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.data.related.AnilistRelatedProvider
import eu.kanade.tachiyomi.data.related.JikanRelatedProvider
import eu.kanade.tachiyomi.data.related.KitsuRelatedProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.anime.interactor.GetRelatedAnime
import tachiyomi.domain.entries.anime.model.Anime
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.repository.AnimeRelatedTitlesRepository
import tachiyomi.domain.related.service.RelatedProvider
import tachiyomi.domain.related.service.RelatedTitlesOrchestrator
import tachiyomi.domain.source.anime.model.StubAnimeSource
import tachiyomi.domain.track.anime.interactor.GetAnimeTracks
import java.time.Instant

/**
 * Fills the "Watch order" and "Recommendations" of an anime, tier by tier (see
 * [RelatedTitlesOrchestrator]): the extension first, then the providers (AniList, Jikan, Kitsu), and the keyword search in the source
 * only when nothing above gave recommendations. What AniList said is cached, the rest is cheap or
 * re-run on demand.
 */
@Inject
class SyncAnimeRelatedTitles(
    private val repository: AnimeRelatedTitlesRepository,
    private val getAnimeTracks: GetAnimeTracks,
    private val getRelatedAnime: GetRelatedAnime,
    private val syncRelatedAnimeWithSource: SyncRelatedAnimeWithSource,
    private val sourcePreferences: SourcePreferences,
    private val anilist: AnilistRelatedProvider,
    private val jikan: JikanRelatedProvider,
    private val kitsu: KitsuRelatedProvider,
) {

    /**
     * Source entries the tiers above AniList or the keyword search found, as (keyword, entries). The keyword
     * is empty for the source website's own suggestions.
     */
    class Outcome(val sourceSuggestions: List<Pair<String, List<Anime>>>)

    /** The providers in the order they are asked, the ones the user turned off left out. MangaUpdates has no anime. */
    private fun providers(): List<RelatedProvider> = buildList {
        if (sourcePreferences.relatedUseAnilist.get()) add(anilist)
        if (sourcePreferences.relatedUseJikan.get()) add(jikan)
        if (sourcePreferences.relatedUseKitsu.get()) add(kitsu)
    }

    suspend fun await(anime: Anime, source: AnimeSource, forceRefresh: Boolean = false): Outcome {
        val sections = RelatedWant(
            order = sourcePreferences.sourceRelations.get(),
            recommendations = sourcePreferences.sourceRecommendations.get(),
        )
        if (!sections.any) return Outcome(emptyList())

        // Tier 1, the extension's typed relations. Cached by their own sync (a week).
        try {
            syncRelatedAnimeWithSource.await(anime, forceRefresh)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to fetch related anime from the source" }
        }
        val groups = getRelatedAnime.subscribe(anime.id).first()
        val typedRecommendations = groups.filter { it.isRecommendation }.flatMap { it.anime }

        val catalogue = source.takeIf { it !is StubAnimeSource } as? AnimeCatalogueSource
        val sourceSuggestions = mutableListOf<Pair<String, List<Anime>>>()

        val query = RelatedQuery(
            entryId = anime.id,
            type = RelatedEntryType.ANIME,
            title = anime.title,
            trackerIds = RelatedProviderSetup.trackerIds(
                getAnimeTracks.await(anime.id).map { it.trackerId to it.remoteId },
            ),
            coverUrl = anime.thumbnailUrl,
        )

        val request = RelatedTitlesOrchestrator.Request<Anime>(
            query = query,
            now = Instant.now().toEpochMilli(),
            forceRefresh = forceRefresh,
            sections = sections,
            extensionHasOrder = groups.any { !it.isRecommendation },
            extensionRecommendations = {
                // The source website's own suggestions, not the keyword job: that one is the last tier.
                if (catalogue?.supportsRelatedAnimes == true && !catalogue.disableRelatedAnimes) {
                    val found = collect(catalogue, anime) { source, sAnime, push ->
                        source.getRelatedAnimeListByExtension(sAnime, push)
                    }
                    sourceSuggestions += found
                }
                typedRecommendations + sourceSuggestions.flatMap { it.second }
            },
            keywordSearch = keywordSearch(catalogue, anime) { sourceSuggestions += it },
        )

        try {
            RelatedTitlesOrchestrator<Anime>(providers(), repository, RelatedProviderSetup.breaker).run(request)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to fetch related titles" }
        }
        return Outcome(sourceSuggestions)
    }

    private fun keywordSearch(
        catalogue: AnimeCatalogueSource?,
        anime: Anime,
        onFound: (List<Pair<String, List<Anime>>>) -> Unit,
    ): (suspend () -> List<Anime>)? {
        if (catalogue == null || !sourcePreferences.relatedAnimes.get()) return null
        if (catalogue.disableRelatedAnimes || catalogue.disableRelatedAnimesBySearch) return null
        return {
            val found = collect(catalogue, anime) { source, sAnime, push ->
                source.getRelatedAnimeListBySearch(sAnime, pushResults = push, maxKeywords = KEYWORD_LIMIT)
            }
            onFound(found)
            found.flatMap { it.second }
        }
    }

    private suspend fun collect(
        catalogue: AnimeCatalogueSource,
        anime: Anime,
        run: suspend (
            AnimeCatalogueSource,
            SAnime,
            suspend (Pair<String, List<SAnime>>, Boolean) -> Unit,
        ) -> Unit,
    ): List<Pair<String, List<Anime>>> {
        val found = mutableListOf<Pair<String, List<SAnime>>>()
        run(catalogue, anime.toSAnime()) { pair, _ -> synchronized(found) { found += pair } }
        return found.map { (keyword, list) -> keyword to list.map { it.toDomainAnime(catalogue.id) } }
    }

    private companion object {
        /** Besides the full title: the two longest words. */
        const val KEYWORD_LIMIT = 2
    }
}
