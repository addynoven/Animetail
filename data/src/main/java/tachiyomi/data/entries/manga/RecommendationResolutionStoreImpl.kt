package tachiyomi.data.entries.manga

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.data.handlers.manga.MangaDatabaseHandler
import tachiyomi.domain.related.resolve.RecommendationResolutionStore
import tachiyomi.domain.related.resolve.ResolveKind
import tachiyomi.domain.related.resolve.ResolvedTarget

/** Kept in the manga database for both kinds: the row holds a source id and url only, there is nothing to join. */
@Inject
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class RecommendationResolutionStoreImpl(
    private val handler: MangaDatabaseHandler,
) : RecommendationResolutionStore {

    override suspend fun get(kind: ResolveKind, titleKey: String, now: Long): ResolvedTarget? {
        return handler.awaitOneOrNull {
            recommendation_resolutionQueries.get(kind.name, titleKey, now) { sourceId, url, title, thumbnailUrl ->
                ResolvedTarget(sourceId, url, title, thumbnailUrl)
            }
        }
    }

    override suspend fun put(kind: ResolveKind, titleKey: String, target: ResolvedTarget, expiresAt: Long) {
        handler.await {
            recommendation_resolutionQueries.upsert(
                kind.name,
                titleKey,
                target.sourceId,
                target.url,
                target.title,
                target.thumbnailUrl,
                expiresAt,
            )
        }
    }

    override suspend fun delete(kind: ResolveKind, titleKey: String) {
        handler.await { recommendation_resolutionQueries.delete(kind.name, titleKey) }
    }
}
