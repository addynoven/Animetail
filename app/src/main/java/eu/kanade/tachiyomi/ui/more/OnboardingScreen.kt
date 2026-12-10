package eu.kanade.tachiyomi.ui.more

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import eu.kanade.presentation.more.onboarding.OnboardingScreen
import eu.kanade.presentation.more.settings.screen.SearchableSettings
import eu.kanade.presentation.more.settings.screen.SettingsDataScreen
import eu.kanade.presentation.more.settings.screen.openSettings
import mihon.app.di.appGraph
import mihon.core.navigation.LocalNavigator
import mihon.presentation.core.util.isTabletUi
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.util.collectAsState

@Composable
fun OnboardingScreen() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val twoPane = isTabletUi()

    val basePreferences = remember { context.appGraph.basePreferences }
    val shownOnboardingFlow by basePreferences.shownOnboardingFlow.collectAsState()

    val modePreferences = remember { context.appGraph.modePreferences }

    // Restoring (or leaving the wizard any other way) keeps the defaults: Advanced, everything visible
    val finishOnboarding: () -> Unit = {
        basePreferences.shownOnboardingFlow.set(true)
        navigator.pop()
    }

    val restoreSettingKey = stringResource(SettingsDataScreen.restorePreferenceKeyString)

    BackHandler(
        enabled = !shownOnboardingFlow,
        onBack = {
            // Prevent exiting if onboarding hasn't been completed
        },
    )

    OnboardingScreen(
        onComplete = { mode, visibility ->
            // Both modes pick content types (Advanced starts with everything on); Live TV is only offered
            // in Advanced, so in Simple its stored choice is passed through untouched
            modePreferences.setVisibility(visibility)
            modePreferences.setMode(mode)
            // Install the managed default sources right away (Simple only; no-op in Advanced)
            context.appGraph.defaultSourcesManager.ensureAsync()
            finishOnboarding()
        },
        onRestoreBackup = {
            finishOnboarding()
            SearchableSettings.highlightKey = restoreSettingKey
            navigator.openSettings(SettingsDataScreen, twoPane = twoPane)
        },
    )
}
