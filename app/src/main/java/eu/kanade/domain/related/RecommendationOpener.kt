package eu.kanade.domain.related

import dev.zacsweers.metro.Inject
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.SManga
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.related.resolve.RecommendationResolutionStore
import tachiyomi.domain.related.resolve.RecommendationResolver
import tachiyomi.domain.related.resolve.Resolution
import tachiyomi.domain.related.resolve.ResolveKind
import tachiyomi.domain.related.resolve.ResolveSource
import tachiyomi.domain.related.resolve.ResolvedTarget
import tachiyomi.domain.related.resolve.SourceHit
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager

/** What a tap on a recommendation opens. */
sealed interface RecommendationTarget {
    data class Manga(val id: Long, val fromSource: Boolean) : RecommendationTarget
    data class Anime(val id: Long, val fromSource: Boolean) : RecommendationTarget

    /** No confident match in the user's sources: the caller falls back to the global search. */
    data object None : RecommendationTarget
}

/**
 * Finds the entry a recommendation (which has only a title) stands for among the user's sources, so one tap opens it.
 * The search runs over the enabled sources of the enabled languages, the entry's own source and the pinned ones first.
 */
@Inject
class RecommendationOpener(
    private val mangaSourceManager: MangaSourceManager,
    private val animeSourceManager: AnimeSourceManager,
    private val sourcePreferences: SourcePreferences,
    private val networkToLocalManga: NetworkToLocalManga,
    private val networkToLocalAnime: NetworkToLocalAnime,
    store: RecommendationResolutionStore,
) {

    private val resolver = RecommendationResolver(store)

    /**
     * @param titles The main title first, then other names of it.
     * @param anime Whether to look in the anime sources (`false`: the manga and novel sources).
     * @param preferredSourceId The source to try first, usually the one the open entry comes from.
     */
    suspend fun open(titles: List<String>, anime: Boolean, preferredSourceId: Long?): RecommendationTarget {
        val kind = if (anime) ResolveKind.ANIME else ResolveKind.MANGA
        val resolution = resolver.resolve(
            kind = kind,
            titles = titles,
            sources = if (anime) animeSources(preferredSourceId) else mangaSources(preferredSourceId),
            isUsable = { target ->
                if (anime) animeSourceManager.get(target.sourceId) != null else true
            },
        )
        val target = (resolution as? Resolution.Found)?.target ?: return RecommendationTarget.None
        return if (anime) openAnime(target) else openManga(target)
    }

    private suspend fun openManga(target: ResolvedTarget): RecommendationTarget {
        val manga = SManga.create().apply {
            url = target.url
            title = target.title
            thumbnail_url = target.thumbnailUrl
        }.toDomainManga(target.sourceId)
        val local = networkToLocalManga.await(manga)
        return RecommendationTarget.Manga(local.id, fromSource = !local.favorite)
    }

    private suspend fun openAnime(target: ResolvedTarget): RecommendationTarget {
        val anime = SAnime.create().apply {
            url = target.url
            title = target.title
            thumbnail_url = target.thumbnailUrl
        }.toDomainAnime(target.sourceId)
        val local = networkToLocalAnime.await(anime)
        return RecommendationTarget.Anime(local.id, fromSource = !local.favorite)
    }

    private suspend fun mangaSources(preferredSourceId: Long?): List<ResolveSource> {
        val languages = sourcePreferences.enabledLanguages.get()
        val disabled = sourcePreferences.disabledMangaSources.get()
        val pinned = sourcePreferences.pinnedMangaSources.get()
        return mangaSourceManager.getCatalogueSources()
            .filter { it.lang in languages && "${it.id}" !in disabled }
            .sortedWith(order(preferredSourceId, pinned, { it.id }, { "${it.name.lowercase()} (${it.lang})" }))
            .map { source ->
                object : ResolveSource {
                    override val id = source.id
                    override suspend fun search(query: String): List<SourceHit> {
                        val filters = try {
                            source.getFilterList()
                        } catch (_: LinkageError) {
                            FilterList()
                        } catch (_: AbstractMethodError) {
                            FilterList()
                        }
                        return source.getSearchManga(1, query, filters).mangas
                            .map { SourceHit(it.title, it.url, it.thumbnail_url) }
                    }
                }
            }
    }

    private fun animeSources(preferredSourceId: Long?): List<ResolveSource> {
        val languages = sourcePreferences.enabledLanguages.get()
        val disabled = sourcePreferences.disabledAnimeSources.get()
        val pinned = sourcePreferences.pinnedAnimeSources.get()
        return animeSourceManager.getCatalogueSources()
            .filter { it.lang in languages && "${it.id}" !in disabled }
            .sortedWith(order(preferredSourceId, pinned, { it.id }, { "${it.name.lowercase()} (${it.lang})" }))
            .map { source ->
                object : ResolveSource {
                    override val id = source.id
                    override suspend fun search(query: String): List<SourceHit> {
                        val filters = try {
                            source.getFilterList()
                        } catch (_: LinkageError) {
                            AnimeFilterList()
                        } catch (_: AbstractMethodError) {
                            AnimeFilterList()
                        }
                        return source.getSearchAnime(1, query, filters).animes
                            .map { SourceHit(it.title, it.url, it.thumbnail_url) }
                    }
                }
            }
    }

    private fun <S> order(
        preferredSourceId: Long?,
        pinned: Set<String>,
        idOf: (S) -> Long,
        nameOf: (S) -> String,
    ): Comparator<S> = compareBy<S>(
        { idOf(it) != preferredSourceId },
        { "${idOf(it)}" !in pinned },
        nameOf,
    )
}
