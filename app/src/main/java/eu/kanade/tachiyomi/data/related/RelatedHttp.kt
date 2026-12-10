package eu.kanade.tachiyomi.data.related

import eu.kanade.tachiyomi.network.await
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Short timeouts for the related-titles providers: this is a nice-to-have section, a dead service must fail fast
 * (the chain's circuit breaker then skips it) instead of keeping the entry screen waiting on the app-wide timeouts.
 */
internal fun OkHttpClient.Builder.withRelatedTimeouts(): OkHttpClient.Builder = this
    .connectTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
    .callTimeout(CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)

private const val CONNECT_TIMEOUT_SECONDS = 5L
private const val CALL_TIMEOUT_SECONDS = 10L

/** The body of a GET, or `null` when the service answers 404 (it does not know the id). Other errors throw. */
internal suspend fun OkHttpClient.getBodyOrNull(request: okhttp3.Request): String? {
    return newCall(request).await().use { response ->
        when {
            response.code == 404 -> null
            response.isSuccessful -> response.body.string()
            else -> error("HTTP ${response.code} from ${request.url.host}")
        }
    }
}
