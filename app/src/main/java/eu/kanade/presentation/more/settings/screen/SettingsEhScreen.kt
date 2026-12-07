package eu.kanade.presentation.more.settings.screen

import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.more.settings.Preference
import exh.ui.login.EhLoginActivity
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.serialization.Serializable
import mihon.app.di.appGraph
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

@Serializable
data object SettingsEhScreen : SearchableSettings {

    @ReadOnlyComposable
    @Composable
    override fun getTitleRes() = TLMR.strings.pref_category_ehentai

    @Composable
    override fun getPreferences(): List<Preference> {
        val context = LocalContext.current
        val exhPreferences = remember { context.appGraph.exhPreferences }
        var loggedIn by remember { mutableStateOf(exhPreferences.isLoggedIn()) }

        return listOf(
            Preference.PreferenceItem.SwitchPreference(
                preference = exhPreferences.enableEHentai(),
                title = stringResource(TLMR.strings.pref_eh_enable_ehentai),
                subtitle = stringResource(TLMR.strings.pref_eh_enable_ehentai_summary),
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = exhPreferences.enableExhentai(),
                title = stringResource(TLMR.strings.pref_eh_enable_exhentai),
                subtitle = stringResource(TLMR.strings.pref_eh_enable_exhentai_summary),
                enabled = loggedIn,
            ),
            Preference.PreferenceItem.TextPreference(
                title = stringResource(
                    if (loggedIn) TLMR.strings.pref_eh_logout else TLMR.strings.pref_eh_login,
                ),
                subtitle = if (loggedIn) {
                    stringResource(TLMR.strings.pref_eh_logged_in_as, exhPreferences.ipbMemberId().get())
                } else {
                    stringResource(TLMR.strings.pref_eh_login_summary)
                },
                onClick = {
                    if (loggedIn) {
                        exhPreferences.clearCookies()
                        loggedIn = false
                    } else {
                        context.startActivity(Intent(context, EhLoginActivity::class.java))
                    }
                },
            ),
            Preference.PreferenceItem.ListPreference(
                preference = exhPreferences.imageQuality(),
                entries = persistentMapOf(
                    "auto" to "Auto",
                    "780" to "780px",
                    "980" to "980px",
                    "1280" to "1280px",
                    "1600" to "1600px",
                    "2400" to "2400px",
                ),
                title = stringResource(TLMR.strings.pref_eh_image_quality),
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = exhPreferences.useOriginalImages(),
                title = stringResource(TLMR.strings.pref_eh_use_original_images),
                subtitle = stringResource(TLMR.strings.pref_eh_use_original_images_summary),
            ),
            Preference.PreferenceItem.SwitchPreference(
                preference = exhPreferences.useHentaiAtHome(),
                title = stringResource(TLMR.strings.pref_eh_use_hah),
                subtitle = stringResource(TLMR.strings.pref_eh_use_hah_summary),
            ),
        )
    }
}
