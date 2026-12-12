package eu.kanade.presentation.entries

import android.content.Context
import eu.kanade.domain.related.RecommendationTarget
import eu.kanade.tachiyomi.util.system.toast
import kotlinx.coroutines.CancellationException
import mihon.app.di.appGraph
import mihon.core.navigation.AnimeRoute
import mihon.core.navigation.GlobalAnimeSearchRoute
import mihon.core.navigation.GlobalMangaSearchRoute
import mihon.core.navigation.MangaRoute
import mihon.core.navigation.Navigator
import tachiyomi.i18n.tail.TLMR

/**
 * One tap from a recommendation to its entry: resolves the title in the user's sources and opens the match. With no
 * confident match it says so and opens the global search for the title, so the user can pick.
 * Suspends while it looks, so the caller can show a loading state meanwhile.
 */
suspend fun Navigator.openRecommendation(
    context: Context,
    titles: List<String>,
    anime: Boolean,
    preferredSourceId: Long? = null,
) {
    val target = try {
        context.appGraph.recommendationOpener.open(titles, anime, preferredSourceId)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        RecommendationTarget.None
    }
    when (target) {
        is RecommendationTarget.Manga -> push(MangaRoute(target.id, target.fromSource))
        is RecommendationTarget.Anime -> push(AnimeRoute(target.id, fromSource = target.fromSource))
        RecommendationTarget.None -> {
            context.toast(TLMR.strings.recommendation_no_exact_match)
            val title = titles.first()
            push(if (anime) GlobalAnimeSearchRoute(title) else GlobalMangaSearchRoute(title))
        }
    }
}
