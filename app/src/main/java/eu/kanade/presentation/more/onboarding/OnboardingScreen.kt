package eu.kanade.presentation.more.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import eu.kanade.domain.ui.model.AppMode
import eu.kanade.domain.ui.model.ContentVisibility
import eu.kanade.domain.ui.model.OnboardingStepKind
import eu.kanade.domain.ui.model.onboardingPlan
import mihon.app.di.appGraph
import mihon.icons.materialsymbols.MaterialSymbols
import mihon.icons.materialsymbols.rounded.RocketLaunch
import soup.compose.material.motion.animation.materialSharedAxisX
import soup.compose.material.motion.animation.rememberSlideDistance
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.components.material.padding
import tachiyomi.presentation.core.i18n.stringResource
import tachiyomi.presentation.core.screens.InfoScreen

/**
 * The first-run wizard. The first step asks which mode to use, and the rest of the steps follow from the
 * answer ([onboardingPlan]). [onComplete] gets the chosen mode and, for Simple, the content types to show.
 */
@Composable
fun OnboardingScreen(
    onComplete: (mode: AppMode, visibility: ContentVisibility) -> Unit,
    onRestoreBackup: () -> Unit,
) {
    val slideDistance = rememberSlideDistance()
    val context = LocalContext.current
    val modePreferences = remember { context.appGraph.modePreferences }
    // Opened again from Settings: start from what is set now instead of the first-run defaults
    val alreadyOnboarded = remember { context.appGraph.basePreferences.shownOnboardingFlow.get() }

    var currentStep by rememberSaveable { mutableIntStateOf(0) }
    var modeName by rememberSaveable {
        mutableStateOf(if (alreadyOnboarded) modePreferences.appMode.get().name else null)
    }
    val initial = remember {
        if (alreadyOnboarded) modePreferences.storedVisibility() else ContentVisibility()
    }
    var manga by rememberSaveable { mutableStateOf(initial.manga) }
    var novels by rememberSaveable { mutableStateOf(initial.novels) }
    var anime by rememberSaveable { mutableStateOf(initial.anime) }
    var live by rememberSaveable { mutableStateOf(initial.live) }

    val mode = modeName?.let { AppMode.valueOf(it) }
    val visibility = ContentVisibility(manga = manga, novels = novels, anime = anime, live = live)

    val stepsByKind = remember {
        mapOf(
            OnboardingStepKind.MODE to ModeStep(
                selected = { modeName?.let { AppMode.valueOf(it) } },
                onSelect = { modeName = it.name },
                onRestoreBackup = onRestoreBackup,
            ),
            OnboardingStepKind.CONTENT_TYPES to ContentTypesStep(
                mode = { modeName?.let { AppMode.valueOf(it) } },
                visibility = { ContentVisibility(manga = manga, novels = novels, anime = anime, live = live) },
                onChange = {
                    manga = it.manga
                    novels = it.novels
                    anime = it.anime
                    live = it.live
                },
            ),
            OnboardingStepKind.THEME to ThemeStep(),
            OnboardingStepKind.STORAGE to StorageStep(),
            OnboardingStepKind.PERMISSION to PermissionStep(),
            OnboardingStepKind.GUIDES to GuidesStep(onRestoreBackup = onRestoreBackup),
        )
    }
    val plan = onboardingPlan(mode)
    val steps = plan.map { stepsByKind.getValue(it) }
    val step = steps[currentStep.coerceIn(0, steps.lastIndex)]
    val isLastStep = currentStep >= steps.lastIndex

    BackHandler(enabled = currentStep != 0, onBack = { currentStep-- })

    InfoScreen(
        icon = MaterialSymbols.Rounded.RocketLaunch,
        headingText = stringResource(MR.strings.onboarding_heading),
        subtitleText = stringResource(MR.strings.onboarding_description),
        acceptText = stringResource(
            if (isLastStep && mode != null) {
                MR.strings.onboarding_action_finish
            } else {
                MR.strings.onboarding_action_next
            },
        ),
        canAccept = step.isComplete,
        onAcceptClick = {
            if (isLastStep && mode != null) {
                if (mode == AppMode.SIMPLE) ensureDefaultStorageFolder(context)
                onComplete(mode, visibility)
            } else {
                currentStep++
            }
        },
    ) {
        Box(
            modifier = Modifier
                .padding(vertical = MaterialTheme.padding.small)
                .clip(MaterialTheme.shapes.small)
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            AnimatedContent(
                targetState = currentStep,
                transitionSpec = {
                    materialSharedAxisX(
                        forward = targetState > initialState,
                        slideDistance = slideDistance,
                    )
                },
                label = "stepContent",
            ) {
                steps[it.coerceIn(0, steps.lastIndex)].Content()
            }
        }
    }
}
