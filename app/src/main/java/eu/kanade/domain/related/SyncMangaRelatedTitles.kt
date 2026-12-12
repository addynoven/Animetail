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
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.withTimeoutOrNull
import logcat.LogPriority
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.entries.manga.model.Manga
import tachiyomi.domain.related.RelatedCachePolicy
import tachiyomi.domain.related.model.RelatedEntryType
import tachiyomi.domain.related.model.RelatedQuery
import tachiyomi.domain.related.model.RelatedWant
import tachiyomi.domain.related.repository.MangaRelatedTitlesRepository
import tachiyomi.domain.related.service.RelatedProvider
import tachiyomi.domain.related.service.RelatedTitlesOrchestrator
import tachiyomi.domain.track.manga.interactor.GetMangaTracks
import java.time.Instant

/**
 * Fills the "Reading order" and "Recommendations" of a manga or a novel (see [RelatedTitlesOrchestrator]): the
 * extension's own list first (manga extensions have no typed relations, only the source website's suggestions), then
 * the keyword and genre searches in the same source, throttled per source by [RelatedProviderSetup.sourceGate], and
 * the providers (AniList, Jikan, Kitsu, MangaUpdates) on their own hosts in parallel. What the providers said is
 * cached in the database, what the source found in memory, both re-run on demand.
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
     * Source entries the extension and the keyword search found, as (keyword, entries). The keyword
     * is empty for the source website's own suggestions.
     */
    class Outcome(
        val sourceSuggestions: List<Pair<String, List<Manga>>>,
        /** What the extension's genre filter found, in the order the source listed it. */
        val genreSuggestions: List<Manga> = emptyList(),
    )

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
        // What the source searches found a moment ago for this entry: sent again only on a refresh.
        val cached = RelatedProviderSetup.mangaSuggestions.get(manga.id).takeIf { !forceRefresh }
        // The tiers run side by side, so they add to these at the same time.
        val sourceSuggestions = java.util.Collections.synchronizedList(mutableListOf<Pair<String, List<Manga>>>())
        val genreSuggestions = java.util.Collections.synchronizedList(mutableListOf<Manga>())
        // The extension's own list goes first: the keyword and genre searches wait for it, so one source never gets
        // all of them at once.
        val extensionDone = CompletableDeferred<Unit>()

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
                try {
                    // The source website's own suggestions, not the keyword job.
                    if (cached == null && catalogue?.supportsRelatedMangas == true && !catalogue.disableRelatedMangas) {
                        val list = RelatedProviderSetup.sourceGate.run(catalogue.id) {
                            catalogue.fetchRelatedMangaList(manga.toSManga())
                        }
                        if (list.isNotEmpty()) sourceSuggestions += "" to list.map { it.toDomainManga(catalogue.id) }
                    }
                    sourceSuggestions.flatMap { it.second }
                } finally {
                    extensionDone.complete(Unit)
                }
            },
            keywordSearch = keywordSearch(catalogue, manga, extensionDone) { sourceSuggestions += it }.takeIf { cached == null },
            genreSearch = genreSearch(catalogue, manga, extensionDone) { genreSuggestions += it }.takeIf { cached == null },
        )

        try {
            val result = RelatedTitlesOrchestrator<Manga>(providers(), repository, RelatedProviderSetup.breaker)
                .run(request)
            if (cached != null) return cached
            val outcome = Outcome(sourceSuggestions.toList(), genreSuggestions.toList())
            if (outcome.sourceSuggestions.isNotEmpty() || outcome.genreSuggestions.isNotEmpty()) {
                RelatedProviderSetup.mangaSuggestions.put(manga.id, outcome, RelatedCachePolicy.ttlMillis(result.titles))
            }
            return outcome
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logcat(LogPriority.ERROR, e) { "Failed to fetch related titles" }
        }
        return cached ?: Outcome(sourceSuggestions.toList(), genreSuggestions.toList())
    }

    private fun keywordSearch(
        catalogue: CatalogueSource?,
        manga: Manga,
        extensionDone: Deferred<Unit>,
        onFound: (List<Pair<String, List<Manga>>>) -> Unit,
    ): (suspend () -> List<Manga>)? {
        if (catalogue == null || !sourcePreferences.relatedAnimes.get()) return null
        if (catalogue.disableRelatedMangas || catalogue.disableRelatedMangasBySearch) return null
        return {
            extensionDone.await()
            val found = collect(catalogue, manga) { source, sManga, push ->
                source.getRelatedMangaListBySearch(
                    sManga,
                    pushResults = push,
                    maxKeywords = KEYWORD_LIMIT,
                    originalTitle = manga.ogTitle,
                    throttle = { search -> RelatedProviderSetup.sourceGate.run(source.id, search) },
                )
            }
            onFound(found)
            found.flatMap { it.second }
        }
    }

    /**
     * Tier 3: a browse of the same source filtered by the entry's genres, with the extension's own genre filter.
     * `null` (the tier is skipped) when the entry has no genres, the extension is not searchable, or turned the
     * related search off. Finding no usable genre filter, a failure or a timeout just give nothing.
     */
    private fun genreSearch(
        catalogue: CatalogueSource?,
        manga: Manga,
        extensionDone: Deferred<Unit>,
        onFound: (List<Manga>) -> Unit,
    ): (suspend () -> List<Manga>)? {
        if (catalogue == null || !sourcePreferences.relatedAnimes.get()) return null
        if (catalogue.disableRelatedMangas || catalogue.disableRelatedMangasBySearch) return null
        val genres = manga.genre.orEmpty()
        if (genres.isEmpty()) return null
        return {
            extensionDone.await()
            val filters = try {
                catalogue.getFilterList()
            } catch (_: LinkageError) {
                FilterList()
            } catch (_: AbstractMethodError) {
                FilterList()
            }
            if (GenreFilterMapper.apply(filters, genres) == 0) {
                emptyList()
            } else {
                val found = withTimeoutOrNull(GENRE_TIMEOUT_MS) {
                    RelatedProviderSetup.sourceGate.run(catalogue.id) { catalogue.getSearchManga(1, "", filters).mangas }
                }.orEmpty()
                    .take(GENRE_RESULT_CAP)
                    .map { it.toDomainManga(catalogue.id) }
                onFound(found)
                found
            }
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
        /** Besides the title and the original title: the longest words, so a long title is not 10 requests. */
        const val KEYWORD_LIMIT = 4
        const val GENRE_TIMEOUT_MS = 8_000L
        const val GENRE_RESULT_CAP = 20
    }
}
