package eu.kanade.domain.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.entries.manga.model.toSManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.data.related.AnilistRelatedProvider
import eu.kanade.tachiyomi.data.related.JikanRelatedProvider
import eu.kanade.tachiyomi.data.related.KitsuRelatedProvider
import eu.kanade.tachiyomi.data.related.MangaUpdatesRelatedProvider
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.manga.isLocalOrStub
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.repository.MangaRelatedTitlesRepository
import tachiyomi.domain.related.service.RelatedProvider
import tachiyomi.domain.related.service.RelatedTitlesOrchestrator
import tachiyomi.domain.track.manga.interactor.GetMangaTracks
import java.time.Instant

/**
 * Fills the "Reading order" and "Recommendations" of a manga or a novel, tier by tier (see
 * [RelatedTitlesOrchestrator]): the extension first (manga extensions have no typed relations, only the
 * source website's own suggestions), then the providers (AniList, Jikan, Kitsu, MangaUpdates), and the keyword search in the source only when nothing
 * above gave recommendations. What AniList said is cached, the rest is cheap or re-run on demand.
 *
 * A novel is a manga entry whose source is an LNReader plugin; AniList keeps those apart (format NOVEL).
 */
@Inject
class SyncMangaRelatedTitles(
    private val repository: MangaRelatedTitlesRepository,
    private val getMangaTracks: GetMangaTracks,
    private val sourcePreferences: SourcePreferences,
    private val anilist: AnilistRelatedProvider,
    private val jikan: JikanRelatedProvider,
    private val kitsu: KitsuRelatedProvider,
    private val mangaUpdates: MangaUpdatesRelatedProvider,
) {

    /**
     * Source entries the tiers above AniList or the keyword search found, as (keyword, entries). The keyword
     * is empty for the source website's own suggestions.
     */
    class Outcome(val sourceSuggestions: List<Pair<String, List<Manga>>>)

    /** The providers in the order they are asked, the ones the user turned off left out. */
    private fun providers(): List<RelatedProvider> = buildList {
        if (sourcePreferences.relatedUseAnilist.get()) add(anilist)
        if (sourcePreferences.relatedUseJikan.get()) add(jikan)
        if (sourcePreferences.relatedUseKitsu.get()) add(kitsu)
        if (sourcePreferences.relatedUseMangaUpdates.get()) add(mangaUpdates)
    }

    suspend fun await(manga: Manga, source: MangaSource, forceRefresh: Boolean = false): Outcome {
        val sections = RelatedWant(
            order = sourcePreferences.sourceRelations.get(),
            recommendations = sourcePreferences.sourceRecommendations.get(),
        )
        if (!sections.any) return Outcome(emptyList())

        val catalogue = source.takeIf { !it.isLocalOrStub() } as? CatalogueSource
        val sourceSuggestions = mutableListOf<Pair<String, List<Manga>>>()

        val query = RelatedQuery(
            entryId = manga.id,
            type = if (LnReaderNovelSource.isLnReaderId(manga.source)) {
                RelatedEntryType.NOVEL
            } else {
                RelatedEntryType.MANGA
            },
            title = manga.title,
            trackerIds = RelatedProviderSetup.trackerIds(
                getMangaTracks.await(manga.id).map { it.trackerId to it.remoteId },
            ),
            coverUrl = manga.thumbnailUrl,
        )

        val request = RelatedTitlesOrchestrator.Request<Manga>(
            query = query,
            now = Instant.now().toEpochMilli(),
            forceRefresh = forceRefresh,
            sections = sections,
            // Manga extensions have no typed relations API: the order always comes from a provider.
            extensionHasOrder = false,
            extensionRecommendations = {
                // The source website's own suggestions, not the keyword job: that one is the last tier.
                if (catalogue?.supportsRelatedMangas == true && !catalogue.disableRelatedMangas) {
                    sourceSuggestions += collect(catalogue, manga) { source, sManga, push ->
                        source.getRelatedMangaListByExtension(sManga, push)
                    }
                }
                sourceSuggestions.flatMap { it.second }
            },
            keywordSearch = keywordSearch(catalogue, manga) { sourceSuggestions += it },
        )

        try {
            RelatedTitlesOrchestrator<Manga>(providers(), repository, RelatedProviderSetup.breaker).run(request)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to fetch related titles" }
        }
        return Outcome(sourceSuggestions)
    }

    private fun keywordSearch(
        catalogue: CatalogueSource?,
        manga: Manga,
        onFound: (List<Pair<String, List<Manga>>>) -> Unit,
    ): (suspend () -> List<Manga>)? {
        if (catalogue == null || !sourcePreferences.relatedAnimes.get()) return null
        if (catalogue.disableRelatedMangas || catalogue.disableRelatedMangasBySearch) return null
        return {
            val found = collect(catalogue, manga) { source, sManga, push ->
                source.getRelatedMangaListBySearch(sManga, pushResults = push, maxKeywords = KEYWORD_LIMIT)
            }
            onFound(found)
            found.flatMap { it.second }
        }
    }

    private suspend fun collect(
        catalogue: CatalogueSource,
        manga: Manga,
        run: suspend (
            CatalogueSource,
            SManga,
            suspend (Pair<String, List<SManga>>, Boolean) -> Unit,
        ) -> Unit,
    ): List<Pair<String, List<Manga>>> {
        val found = mutableListOf<Pair<String, List<SManga>>>()
        run(catalogue, manga.toSManga()) { pair, _ -> synchronized(found) { found += pair } }
        return found.map { (keyword, list) -> keyword to list.map { it.toDomainManga(catalogue.id) } }
    }

    private companion object {
        /** Besides the full title: the two longest words. */
        const val KEYWORD_LIMIT = 2
    }
}
