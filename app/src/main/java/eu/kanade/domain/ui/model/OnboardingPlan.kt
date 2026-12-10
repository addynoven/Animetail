package eu.kanade.domain.ui.model

enum class OnboardingStepKind { MODE, CONTENT_TYPES, THEME, STORAGE, PERMISSION, GUIDES }

/**
 * The wizard's steps for the answer given so far.
 *
 * Before an answer only the mode question is shown. Advanced is the existing wizard behind that question and
 * the content types (everything on by default). Simple skips Storage (a default folder is created when it finishes) and Guides (restoring
 * is offered on the first step), and keeps Permission until default sources are installed for the user,
 * because installing a source by hand still needs the install permission.
 */
fun onboardingPlan(mode: AppMode?): List<OnboardingStepKind> = when (mode) {
    null -> listOf(OnboardingStepKind.MODE)
    AppMode.ADVANCED -> listOf(
        OnboardingStepKind.MODE,
        OnboardingStepKind.CONTENT_TYPES,
        OnboardingStepKind.THEME,
        OnboardingStepKind.STORAGE,
        OnboardingStepKind.PERMISSION,
        OnboardingStepKind.GUIDES,
    )
    AppMode.SIMPLE -> listOf(
        OnboardingStepKind.MODE,
        OnboardingStepKind.CONTENT_TYPES,
        OnboardingStepKind.THEME,
        OnboardingStepKind.PERMISSION,
    )
}
