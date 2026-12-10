package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.model.AppMode
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/** First question: Advanced (today's app) or Simple. Also offers restoring a backup straight away. */
internal class ModeStep(
    private val selected: () -> AppMode?,
    private val onSelect: (AppMode) -> Unit,
    private val onRestoreBackup: () -> Unit,
) : OnboardingStep {

    override val isComplete: Boolean
        get() = selected() != null

    @Composable
    override fun Content() {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(TLMR.strings.onboarding_mode_heading),
                style = MaterialTheme.typography.titleLarge,
            )
            SelectableCard(
                selected = selected() == AppMode.ADVANCED,
                onClick = { onSelect(AppMode.ADVANCED) },
                icon = Icons.Outlined.Tune,
                title = stringResource(TLMR.strings.onboarding_mode_advanced_title),
                description = stringResource(TLMR.strings.onboarding_mode_advanced_description),
                role = Role.RadioButton,
            )
            SelectableCard(
                selected = selected() == AppMode.SIMPLE,
                onClick = { onSelect(AppMode.SIMPLE) },
                icon = Icons.Outlined.AutoStories,
                title = stringResource(TLMR.strings.onboarding_mode_simple_title),
                description = stringResource(TLMR.strings.onboarding_mode_simple_description),
                role = Role.RadioButton,
            )
            TextButton(onClick = onRestoreBackup) {
                Text(stringResource(TLMR.strings.onboarding_mode_restore))
            }
        }
    }
}
