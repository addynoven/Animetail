package eu.kanade.presentation.more.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.model.AppMode
import eu.kanade.domain.ui.model.ContentKind
import eu.kanade.domain.ui.model.ContentVisibility
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/** Which content types to show (Live TV only in Advanced). At least one has to stay ticked. */
internal class ContentTypesStep(
    private val mode: () -> AppMode?,
    private val visibility: () -> ContentVisibility,
    private val onChange: (ContentVisibility) -> Unit,
) : OnboardingStep {

    // Live TV is not offered in Simple, so it doesn't count there
    override val isComplete: Boolean
        get() = mode()?.let { visibility().forMode(it).anyVisible } ?: visibility().anyVisible

    @Composable
    override fun Content() {
        val current = visibility()
        Column(
            modifier = Modifier
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(TLMR.strings.onboarding_content_heading),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = stringResource(TLMR.strings.onboarding_content_description),
                style = MaterialTheme.typography.bodyMedium,
            )
            val offered = ContentVisibility.offeredIn(mode())
            if (ContentKind.MANGA in offered) ContentCard(ContentKind.MANGA, Icons.Outlined.MenuBook, current)
            if (ContentKind.NOVELS in offered) ContentCard(ContentKind.NOVELS, Icons.Outlined.AutoStories, current)
            if (ContentKind.ANIME in offered) ContentCard(ContentKind.ANIME, Icons.Outlined.Movie, current)
            if (ContentKind.LIVE in offered) ContentCard(ContentKind.LIVE, Icons.Outlined.LiveTv, current)
        }
    }

    @Composable
    private fun ContentCard(
        kind: ContentKind,
        icon: androidx.compose.ui.graphics.vector.ImageVector,
        current: ContentVisibility,
    ) {
        val (title, description) = when (kind) {
            ContentKind.MANGA ->
                TLMR.strings.content_type_manga to TLMR.strings.content_type_manga_description
            ContentKind.NOVELS ->
                TLMR.strings.content_type_novels to TLMR.strings.content_type_novels_description
            ContentKind.ANIME ->
                TLMR.strings.content_type_anime to TLMR.strings.content_type_anime_description
            ContentKind.LIVE ->
                TLMR.strings.content_type_live to TLMR.strings.content_type_live_description
        }
        SelectableCard(
            selected = current[kind],
            onClick = { onChange(current.with(kind, !current[kind])) },
            icon = icon,
            title = stringResource(title),
            description = stringResource(description),
            role = Role.Checkbox,
        )
    }
}
