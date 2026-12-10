package eu.kanade.tachiyomi.source.novel

import eu.kanade.tachiyomi.source.model.SChapter

/**
 * Marker interface for text/novel sources living under the Manga tab.
 * Chapters from a [NovelSource] open in [eu.kanade.tachiyomi.ui.reader.NovelReaderActivity].
 */
interface NovelSource {
    suspend fun getChapterText(chapter: SChapter): String
}
