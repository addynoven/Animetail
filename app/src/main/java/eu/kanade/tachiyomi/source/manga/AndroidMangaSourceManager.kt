package eu.kanade.tachiyomi.source.manga

import android.content.Context
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.data.download.manga.MangaDownloadManager
import eu.kanade.tachiyomi.extension.manga.MangaExtensionManager
import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.MangaSource
import eu.kanade.tachiyomi.source.novel.InstalledLnReaderPlugin
import eu.kanade.tachiyomi.source.novel.LnReaderNovelSource
import eu.kanade.tachiyomi.source.novel.LnReaderPluginStore
import eu.kanade.tachiyomi.source.online.HttpSource
import exh.source.EHentaiSource
import exh.source.ExhPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.domain.source.manga.model.StubMangaSource
import tachiyomi.domain.source.manga.repository.MangaStubSourceRepository
import tachiyomi.domain.source.manga.service.MangaSourceManager
import tachiyomi.source.local.entries.manga.LocalMangaSource
import java.util.concurrent.ConcurrentHashMap

@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class AndroidMangaSourceManager(
    private val context: Context,
    private val extensionManager: MangaExtensionManager,
    private val sourceRepository: MangaStubSourceRepository,
    private val localSource: LocalMangaSource,
    private val downloadManager: Lazy<MangaDownloadManager>,
    private val exhPreferences: ExhPreferences,
    private val lnReaderPluginStore: LnReaderPluginStore,
) : MangaSourceManager {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val eHentaiSource by lazy { EHentaiSource(exhentai = false, exhPreferences = exhPreferences) }
    private val exHentaiSource by lazy { EHentaiSource(exhentai = true, exhPreferences = exhPreferences) }

    /**
     * Null until the extensions have loaded, so that nothing observes the empty seed value.
     */
    private val sourcesMapFlow = MutableStateFlow<Map<Long, MangaSource>?>(null)

    private val stubSourcesMap = ConcurrentHashMap<Long, StubMangaSource>()

    override val catalogueSources: Flow<List<CatalogueSource>> = sourcesMapFlow
        .filterNotNull()
        .map { it.values.filterIsInstance<CatalogueSource>() }

    init {
        scope.launchIO {
            combine(
                extensionManager.loadedExtensionsFlow,
                exhPreferences.enableEHentai().changes(),
                exhPreferences.enableExhentai().changes(),
                lnReaderPluginStore.pluginsFlow,
            ) { extensions, ehEnabled, exEnabled, novelPlugins ->
                LoadedSourcesInput(extensions, ehEnabled, exEnabled, novelPlugins)
            }.collectLatest { (extensions, ehEnabled, exEnabled, novelPlugins) ->
                val mutableMap = ConcurrentHashMap<Long, MangaSource>(
                    mapOf(LocalMangaSource.ID to localSource),
                )
                if (ehEnabled) {
                    mutableMap[eHentaiSource.id] = eHentaiSource
                    registerStubSource(StubMangaSource.from(eHentaiSource))
                }
                if (exEnabled && exhPreferences.isLoggedIn()) {
                    mutableMap[exHentaiSource.id] = exHentaiSource
                    registerStubSource(StubMangaSource.from(exHentaiSource))
                }
                novelPlugins
                    .filter { it.enabled }
                    .forEach { plugin ->
                        val novelSource = LnReaderNovelSource(plugin, context)
                        mutableMap[novelSource.id] = novelSource
                        registerStubSource(StubMangaSource.from(novelSource))
                    }
                extensions.forEach { extension ->
                    extension.sources.forEach {
                        mutableMap[it.id] = it
                        registerStubSource(StubMangaSource.from(it))
                    }
                }
                sourcesMapFlow.value = mutableMap
            }
        }

        scope.launchIO {
            sourceRepository.subscribeAllManga()
                .collectLatest { sources ->
                    sources.forEach {
                        stubSourcesMap[it.id] = it
                    }
                }
        }
    }

    /**
     * Awaits the extensions to have loaded before returning the sources.
     */
    private suspend fun sourcesMap(): Map<Long, MangaSource> = sourcesMapFlow.filterNotNull().first()

    override suspend fun get(sourceKey: Long): MangaSource? {
        return sourcesMap()[sourceKey]
    }

    override suspend fun getOrStub(sourceKey: Long): MangaSource {
        return sourcesMap()[sourceKey] ?: stubSourcesMap.getOrPut(sourceKey) {
            createStubSource(sourceKey)
        }
    }

    override suspend fun getOnlineSources(): List<HttpSource> {
        return sourcesMap().values.filterIsInstance<HttpSource>()
    }

    override suspend fun getCatalogueSources(): List<CatalogueSource> {
        return sourcesMap().values.filterIsInstance<CatalogueSource>()
    }

    override suspend fun getStubSources(): List<StubMangaSource> {
        val onlineSourceIds = getOnlineSources().map { it.id }
        return stubSourcesMap.values.filterNot { it.id in onlineSourceIds }
    }

    private fun registerStubSource(source: StubMangaSource) {
        scope.launchIO {
            val dbSource = sourceRepository.getStubMangaSource(source.id)
            if (dbSource == source) return@launchIO
            sourceRepository.upsertStubMangaSource(source.id, source.lang, source.name)
            if (dbSource != null) {
                downloadManager.value.renameSource(dbSource, source)
            }
        }
    }

    private suspend fun createStubSource(id: Long): StubMangaSource {
        sourceRepository.getStubMangaSource(id)?.let {
            return it
        }
        extensionManager.getSourceData(id)?.let {
            registerStubSource(it)
            return it
        }
        return StubMangaSource(id = id, lang = "", name = "")
    }

    private data class LoadedSourcesInput(
        val extensions: List<eu.kanade.tachiyomi.extension.manga.model.MangaExtension.Loaded>,
        val ehEnabled: Boolean,
        val exEnabled: Boolean,
        val novelPlugins: List<InstalledLnReaderPlugin>,
    )
}
