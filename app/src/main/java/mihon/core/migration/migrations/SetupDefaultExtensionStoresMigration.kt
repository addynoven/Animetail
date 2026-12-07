package mihon.core.migration.migrations

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoSet
import dev.zacsweers.metro.Inject
import logcat.LogPriority
import mihon.core.migration.Migration
import mihon.core.migration.MigrationContext
import mihon.domain.extension.anime.repository.AnimeExtensionStoreRepository
import mihon.domain.extension.manga.repository.MangaExtensionStoreRepository
import mihon.domain.extension.model.ExtensionStore
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat

/**
 * Seeds the manga and anime extension stores that ship with this build.
 *
 * Runs on every launch (and on a fresh install) but only inserts stores that are missing, so
 * refreshing a store keeps its metadata and stores that are already present are left untouched.
 */
@Inject
@ContributesIntoSet(AppScope::class)
class SetupDefaultExtensionStoresMigration(
    private val mangaRepository: MangaExtensionStoreRepository,
    private val animeRepository: AnimeExtensionStoreRepository,
) : Migration {
    override val version: Float = Migration.ALWAYS

    override suspend fun invoke(migrationContext: MigrationContext): Boolean = withIOContext {
        seedMissing(
            stores = DEFAULT_MANGA_EXTENSION_STORES,
            getAll = mangaRepository::getAll,
            upsert = mangaRepository::upsert,
        )
        val addedAnime = seedMissing(
            stores = DEFAULT_ANIME_EXTENSION_STORES,
            getAll = animeRepository::getAll,
            upsert = animeRepository::upsert,
        )
        if (addedAnime) {
            runCatching { animeRepository.refreshAll() }
        }
        true
    }

    private suspend fun seedMissing(
        stores: List<ExtensionStore>,
        getAll: suspend () -> List<ExtensionStore>,
        upsert: suspend (ExtensionStore) -> Unit,
    ): Boolean {
        val knownUrls = getAll().map { it.indexUrl }.toSet()
        var added = false
        stores
            .filterNot { it.indexUrl in knownUrls }
            .forEach { store ->
                try {
                    upsert(store)
                    added = true
                    logcat { "Added default extension store '${store.name}'" }
                } catch (e: Exception) {
                    logcat(LogPriority.ERROR, e) { "Failed to add default extension store '${store.indexUrl}'" }
                }
            }
        return added
    }
}

private const val NO_SIGNING_KEY = "NO_SIGNING_KEY"

private fun store(
    indexUrl: String,
    name: String,
    website: String,
    legacy: Boolean,
) = ExtensionStore(
    indexUrl = indexUrl,
    name = name,
    badgeLabel = name,
    signingKey = NO_SIGNING_KEY,
    contact = ExtensionStore.Contact(website = website, discord = null),
    isLegacy = legacy,
)

private val DEFAULT_MANGA_EXTENSION_STORES = listOf(
    store(
        indexUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb",
        name = "Keiyoushi",
        website = "https://github.com/keiyoushi/extensions",
        legacy = false,
    ),
    store(
        indexUrl = "https://raw.githubusercontent.com/mojuru/cursed-manga-repo/repo/index.pb",
        name = "Cursed Manga Repo",
        website = "https://github.com/mojuru/cursed-manga-repo",
        legacy = false,
    ),
    store(
        indexUrl = "https://raw.githubusercontent.com/FelipeGFA/extensoes/refs/heads/repo/index.pb",
        name = "Extensoes (FelipeGFA)",
        website = "https://github.com/FelipeGFA/extensoes",
        legacy = false,
    ),
    store(
        indexUrl = "https://raw.githubusercontent.com/LittleSurvival/copymanga-copy20/repo/index.min.json",
        name = "CopyManga (LittleSurvival)",
        website = "https://github.com/LittleSurvival/copymanga-copy20",
        legacy = true,
    ),
    store(
        indexUrl = "https://raw.githubusercontent.com/Kareadita/tach-extension/repo/index.min.json",
        name = "Kavita",
        website = "https://github.com/Kareadita/tach-extension",
        legacy = true,
    ),
)

private val DEFAULT_ANIME_EXTENSION_STORES = listOf(
    store(
        indexUrl = "https://raw.githubusercontent.com/yuzono/anime-repo/repo/repo.json",
        name = "Yūzōnō",
        website = "https://github.com/yuzono/anime-repo",
        legacy = false,
    ),
    store(
        indexUrl = "https://raw.githubusercontent.com/salmanbappi/extensions-repo/repo/repo.json",
        name = "SalmanBappi",
        website = "https://github.com/salmanbappi/extensions-repo",
        legacy = false,
    ),
    store(
        indexUrl = "https://raw.githubusercontent.com/Secozzi/aniyomi-extensions/repo/repo.json",
        name = "Secozzi",
        website = "https://github.com/Secozzi/aniyomi-extensions",
        legacy = false,
    ),
)
