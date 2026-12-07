package eu.kanade.tachiyomi.util.system

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import eu.kanade.domain.ui.UiPreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.common.Constants
import eu.kanade.tachiyomi.ui.main.MainActivity

/**
 * Manages the optional dynamic launcher shortcut ("Resume last entry") controlled by [UiPreferences.dynamicShortcuts].
 * When disabled, any previously pushed dynamic shortcut is removed so static launcher shortcuts remain unchanged.
 */
object LauncherShortcutHelper {
    private const val RESUME_SHORTCUT_ID = "animetail_resume_last_entry"

    fun updateMangaResumeShortcut(
        context: Context,
        uiPreferences: UiPreferences,
        mangaId: Long,
        chapterId: Long,
        title: String,
        chapterName: String,
    ) {
        if (!uiPreferences.dynamicShortcuts.get()) {
            clearResumeShortcut(context)
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Constants.SHORTCUT_MANGA
            putExtra(Constants.MANGA_EXTRA, mangaId)
            putExtra(Constants.CHAPTER_EXTRA, chapterId)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        pushShortcut(context, title, chapterName, intent)
    }

    fun updateAnimeResumeShortcut(
        context: Context,
        uiPreferences: UiPreferences,
        animeId: Long,
        episodeId: Long,
        title: String,
        episodeName: String,
    ) {
        if (!uiPreferences.dynamicShortcuts.get()) {
            clearResumeShortcut(context)
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Constants.SHORTCUT_ANIME
            putExtra(Constants.ANIME_EXTRA, animeId)
            putExtra(Constants.EPISODE_EXTRA, episodeId)
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        pushShortcut(context, title, episodeName, intent)
    }

    fun clearResumeShortcut(context: Context) {
        ShortcutManagerCompat.removeDynamicShortcuts(context, listOf(RESUME_SHORTCUT_ID))
    }

    private fun pushShortcut(
        context: Context,
        shortLabel: String,
        longLabel: String,
        intent: Intent,
    ) {
        val label = shortLabel.ifBlank { context.getString(R.string.app_name) }
        val longDesc = if (longLabel.isNotBlank()) "$label - $longLabel" else label
        val shortcut = ShortcutInfoCompat.Builder(context, RESUME_SHORTCUT_ID)
            .setShortLabel(label.take(25))
            .setLongLabel(longDesc.take(60))
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()
        ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
    }
}
