package eu.kanade.presentation.more.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.more.settings.Preference
import kotlinx.serialization.Serializable
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.core.navigation.NovelStoresRoute
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.pluralStringResource
import tachiyomi.presentation.core.i18n.stringResource

/**
 * Settings → Novel plugins. Plugins are installed from the Browse → Novels tab; this screen
 * manages the stores (LNReader plugin repositories) they come from.
 */
@Serializable
data object SettingsNovelsScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = TLMR.strings.pref_category_novels

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val navigator = LocalNavigator.current
        val pluginStore = remember { context.appGraph.lnReaderPluginStore }
        val stores by pluginStore.storesFlow.collectAsState()

        return listOf(
            Preference.PreferenceItem.InfoPreference(stringResource(TLMR.strings.pref_novels_summary)),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(TLMR.strings.label_novel_stores),
                subtitle = pluralStringResource(TLMR.plurals.novel_stores_count, stores.size, stores.size),
                onClick = { navigator.push(NovelStoresRoute) },
            ),
        )
    }
}
