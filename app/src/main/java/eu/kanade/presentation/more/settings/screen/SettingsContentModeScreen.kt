package eu.kanade.presentation.more.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import eu.kanade.domain.ui.model.AppMode
import eu.kanade.domain.ui.model.ContentKind
import eu.kanade.presentation.more.settings.Preference
import tachiyomi.presentation.core.util.collectAsState
import kotlinx.serialization.Serializable
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.OnboardingRoute
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Simple or Advanced, and which content types are shown. Everything here only changes what is visible:
 * the library, history, downloads and sources are never touched.
 */
@Serializable
data object SettingsContentModeScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = TLMR.strings.pref_category_content_and_mode

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val navigator = LocalNavigator.current
        val modePreferences = remember { context.appGraph.modePreferences }
        val visibility by remember { modePreferences.visibilityFlow() }
            .collectAsState(initial = remember { modePreferences.visibility() })
        val mode by modePreferences.appMode.collectAsState()

        // The last visible content type can't be switched off, otherwise the app would be empty
        fun switch(kind: ContentKind, pref: tachiyomi.core.common.preference.Preference<Boolean>, title: String) =
            Preference.PreferenceItem.SwitchPreference(
                preference = pref,
                title = title,
                enabled = visibility.canHide(kind),
                onValueChanged = { checked -> checked || modePreferences.visibility().canHide(kind) },
            )

        return listOf(
            Preference.PreferenceItem.ListPreference(
                preference = modePreferences.appMode,
                entries = mapOf(
                    AppMode.SIMPLE to stringResource(TLMR.strings.pref_app_mode_simple),
                    AppMode.ADVANCED to stringResource(TLMR.strings.pref_app_mode_advanced),
                ),
                title = stringResource(TLMR.strings.pref_app_mode),
                // setMode keeps the app from ending up with nothing to show
                onValueChanged = {
                    modePreferences.setMode(it)
                    false
                },
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(TLMR.strings.pref_app_mode_summary),
            ),
            Preference.PreferenceGroup(
                title = stringResource(TLMR.strings.pref_content_types),
                preferenceItems = buildList<Preference.PreferenceItem<out Any>> {
                    add(switch(ContentKind.MANGA, modePreferences.showManga, stringResource(TLMR.strings.content_type_manga)))
                    add(switch(ContentKind.NOVELS, modePreferences.showNovels, stringResource(TLMR.strings.content_type_novels)))
                    add(switch(ContentKind.ANIME, modePreferences.showAnime, stringResource(TLMR.strings.content_type_anime)))
                    // Live TV is Advanced only
                    if (mode == AppMode.ADVANCED) {
                        add(switch(ContentKind.LIVE, modePreferences.showLive, stringResource(TLMR.strings.content_type_live)))
                    }
                    add(
                        Preference.PreferenceItem.TextPreference(
                            title = stringResource(TLMR.strings.pref_content_types_summary),
                        ),
                    )
                },
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(TLMR.strings.pref_rerun_setup),
                onClick = { navigator.push(OnboardingRoute) },
            ),
        )
    }
}
