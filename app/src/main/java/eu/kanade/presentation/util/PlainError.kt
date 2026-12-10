package eu.kanade.presentation.util

import aniyomi.core.common.torrent.DisabledTorrServerException
import dev.icerock.moko.resources.StringResource
import eu.kanade.tachiyomi.network.HttpException
import tachiyomi.domain.items.chapter.model.NoChaptersException
import tachiyomi.domain.items.episode.model.NoEpisodesException
import tachiyomi.domain.source.anime.model.AnimeSourceNotInstalledException
import tachiyomi.domain.source.manga.model.SourceNotInstalledException
import tachiyomi.i18n.tail.TLMR
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** What went wrong, in terms a person who never opened a source screen understands. */
enum class PlainErrorKind(val message: StringResource) {
    OFFLINE(TLMR.strings.plain_error_offline),
    TIMEOUT(TLMR.strings.plain_error_timeout),
    BUSY(TLMR.strings.plain_error_busy),
    NOT_FOUND(TLMR.strings.plain_error_not_found),
    SOURCE_MISSING(TLMR.strings.plain_error_source_missing),
    GENERIC(TLMR.strings.plain_error_generic),
}

/**
 * Maps an error to a [PlainErrorKind] for Simple mode.
 *
 * [isOnline] is passed in so this stays pure: a failed host lookup while the device has no network is
 * "offline", while the same failure with a network is a site that is down.
 */
fun Throwable.toPlainErrorKind(isOnline: Boolean): PlainErrorKind {
    // The cause chain matters: sources often wrap the network error in their own exception.
    generateSequence(this) { it.cause?.takeIf { cause -> cause !== it } }.take(MAX_CAUSE_DEPTH).forEach { error ->
        when (error) {
            is NoChaptersException, is NoEpisodesException -> return PlainErrorKind.NOT_FOUND
            is SourceNotInstalledException, is AnimeSourceNotInstalledException -> return PlainErrorKind.SOURCE_MISSING
            is DisabledTorrServerException -> return PlainErrorKind.GENERIC
            is HttpException -> return if (error.code == 404) PlainErrorKind.NOT_FOUND else PlainErrorKind.BUSY
            is SocketTimeoutException -> return PlainErrorKind.TIMEOUT
            is UnknownHostException, is ConnectException ->
                return if (isOnline) PlainErrorKind.BUSY else PlainErrorKind.OFFLINE
        }
    }
    return if (!isOnline) PlainErrorKind.OFFLINE else PlainErrorKind.GENERIC
}

private const val MAX_CAUSE_DEPTH = 6
