package eu.kanade.tachiyomi.ui.simple

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.domain.entries.anime.model.toDomainAnime
import eu.kanade.domain.entries.manga.model.toDomainManga
import eu.kanade.domain.source.service.SourcePreferences
import eu.kanade.domain.ui.ModePreferences
import eu.kanade.domain.ui.model.ContentKind
import eu.kanade.domain.ui.model.SimpleHit
import eu.kanade.domain.ui.model.kindOf
import eu.kanade.domain.ui.model.mergeSimpleHits
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import tachiyomi.domain.entries.anime.interactor.NetworkToLocalAnime
import tachiyomi.domain.entries.manga.interactor.NetworkToLocalManga
import tachiyomi.domain.source.anime.service.AnimeSourceManager
import tachiyomi.domain.source.manga.service.MangaSourceManager

/** A title found by Simple's search. Exactly one of [manga] and [anime] is set. */
sealed interface SimpleEntry {
    data class MangaEntry(val manga: tachiyomi.domain.entries.manga.model.Manga) : SimpleEntry
    data class AnimeEntry(val anime: tachiyomi.domain.entries.anime.model.Anime) : SimpleEntry
}

/**
 * One search box over every active source of the content types the user picked. There is no source list
 * here: results are merged into one list and each says which source it came from.
 */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
class SimpleSearchViewModel(
    private val mangaSourceManager: MangaSourceManager,
    private val animeSourceManager: AnimeSourceManager,
    private val networkToLocalManga: NetworkToLocalManga,
    private val networkToLocalAnime: NetworkToLocalAnime,
    private val sourcePreferences: SourcePreferences,
    private val modePreferences: ModePreferences,
    private val defaultSources: DefaultSourcesManager,
) : ViewModel() {

    data class State(
        val query: String = "",
        val isLoading: Boolean = false,
        val hits: List<SimpleHit<SimpleEntry>> = emptyList(),
        /** True when there was nothing to search in (no source for the picked content types yet). */
        val noSources: Boolean = false,
        val sourcesDown: Boolean = false,
        /** Set only when every source failed, so partial failures never replace good results. */
        val error: Throwable? = null,
    ) {
        val isEmpty: Boolean get() = !isLoading && error == null && !noSources && hits.isEmpty() && query.isNotBlank()
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Brings back sources that were marked dead and checks the defaults again, then searches again. */
    init {
        viewModelScope.launch {
            defaultSources.status.collect { st -> _state.update { it.copy(sourcesDown = st.exhausted.isNotEmpty()) } }
        }
    }

    fun retrySources() {
        defaultSources.retry()
        search(_state.value.query)
    }

    private var job: Job? = null
    private val dispatcher = Dispatchers.IO.limitedParallelism(5)

    fun search(query: String) {
        val trimmed = query.trim()
        _state.update { it.copy(query = query) }
        if (trimmed.isEmpty()) return
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(isLoading = true, hits = emptyList(), error = null, noSources = false) }
            val visibility = modePreferences.visibility()
            val enabledLanguages = sourcePreferences.enabledLanguages.get()
            val pinned = sourcePreferences.pinnedMangaSources.get() + sourcePreferences.pinnedAnimeSources.get()

            val mangaSources = if (visibility.manga || visibility.novels) {
                mangaSourceManager.getCatalogueSources().filter {
                    val novel = LnReaderNovelSource.isLnReaderId(it.id)
                    it.lang in enabledLanguages &&
                        "${it.id}" !in sourcePreferences.disabledMangaSources.get() &&
                        (if (novel) visibility.novels else visibility.manga)
                }
            } else {
                emptyList()
            }
            val animeSources = if (visibility.anime) {
                animeSourceManager.getCatalogueSources().filter {
                    it.lang in enabledLanguages && "${it.id}" !in sourcePreferences.disabledAnimeSources.get()
                }
            } else {
                emptyList()
            }
            val total = mangaSources.size + animeSources.size
            if (total == 0) {
                defaultSources.ensureAsync()
                _state.update { it.copy(isLoading = false, noSources = true) }
                return@launch
            }

            val failures = java.util.concurrent.atomic.AtomicInteger(0)
            var lastError: Throwable? = null

            // Pinned sources first, then the order the sources came in
            val mangaJobs = mangaSources.sortedBy { "${it.id}" !in pinned }.map { source ->
                async {
                    runCatching {
                        val filters = try {
                            source.getFilterList()
                        } catch (_: LinkageError) {
                            FilterList()
                        } catch (_: AbstractMethodError) {
                            FilterList()
                        }
                        val page = withContext(dispatcher) { source.getSearchManga(1, query, filters) }
                        val kind = kindOf(isVideo = false, isNovel = LnReaderNovelSource.isLnReaderId(source.id))
                        defaultSources.reportSource(source.id, anime = false, ok = true)
                        page.mangas.map {
                            val manga = networkToLocalManga.await(it.toDomainManga(source.id))
                            SimpleHit<SimpleEntry>(kind, source.name, manga.title, SimpleEntry.MangaEntry(manga))
                        }
                    }.onFailure {
                        if (it !is CancellationException) defaultSources.reportSource(source.id, anime = false, ok = false)
                    }
                }
            }
            val animeJobs = animeSources.sortedBy { "${it.id}" !in pinned }.map { source ->
                async {
                    runCatching {
                        val filters = try {
                            source.getFilterList()
                        } catch (_: LinkageError) {
                            AnimeFilterList()
                        } catch (_: AbstractMethodError) {
                            AnimeFilterList()
                        }
                        val page = withContext(dispatcher) { source.getSearchAnime(1, query, filters) }
                        defaultSources.reportSource(source.id, anime = true, ok = true)
                        page.animes.map {
                            val anime = networkToLocalAnime.await(it.toDomainAnime(source.id))
                            SimpleHit<SimpleEntry>(ContentKind.ANIME, source.name, anime.title, SimpleEntry.AnimeEntry(anime))
                        }
                    }.onFailure {
                        if (it !is CancellationException) defaultSources.reportSource(source.id, anime = true, ok = false)
                    }
                }
            }

            val results = (mangaJobs + animeJobs).awaitAll()
            val lists = results.mapNotNull { result ->
                result.onFailure {
                    if (it is CancellationException) throw it
                    failures.incrementAndGet()
                    lastError = it
                }.getOrNull()
            }
            _state.update {
                it.copy(
                    isLoading = false,
                    hits = mergeSimpleHits(lists),
                    error = if (failures.get() == total) lastError else null,
                )
            }
        }
    }
}
