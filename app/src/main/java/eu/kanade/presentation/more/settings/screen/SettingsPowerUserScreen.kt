package eu.kanade.presentation.more.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.more.settings.Preference
import eu.kanade.tachiyomi.util.system.LauncherShortcutHelper
import kotlinx.serialization.Serializable
import mihon.app.di.appGraph
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
data object SettingsPowerUserScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = TLMR.strings.pref_category_power_user

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val uiPreferences = remember { context.appGraph.uiPreferences }

        return listOf(
            Preference.PreferenceItem.SwitchPreference(
                preference = uiPreferences.collapsibleCategories,
                title = stringResource(TLMR.strings.pref_power_collapsible_categories),
                subtitle = stringResource(TLMR.strings.pref_power_collapsible_categories_summary),
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = uiPreferences.dynamicShortcuts,
                title = stringResource(TLMR.strings.pref_power_dynamic_shortcuts),
                subtitle = stringResource(TLMR.strings.pref_power_dynamic_shortcuts_summary),
                onValueChanged = { enabled ->
                    if (!enabled) {
                        LauncherShortcutHelper.clearResumeShortcut(context)
                    }
                    true
                },
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = uiPreferences.combinedRecentsTab,
                title = stringResource(TLMR.strings.pref_power_combined_recents),
                subtitle = stringResource(TLMR.strings.pref_power_combined_recents_summary),
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = uiPreferences.browseFastScroller,
                title = stringResource(TLMR.strings.pref_power_browse_fast_scroller),
                subtitle = stringResource(TLMR.strings.pref_power_browse_fast_scroller_summary),
            ),
        )
    }
}
