package eu.kanade.presentation.more.onboarding

import android.provider.Settings
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import eu.kanade.domain.ui.model.AppMode
import tachiyomi.i18n.tail.TLMR
import tachiyomi.presentation.core.i18n.stringResource

/** First question: Simple or Full (today's app). Also offers restoring a backup straight away. */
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
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = stringResource(TLMR.strings.onboarding_mode_heading),
                style = MaterialTheme.typography.titleLarge,
            )
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                // Side by side only when there is room: narrow screens and big fonts stack the cards instead
                val sideBySide = maxWidth >= 340.dp && LocalDensity.current.fontScale <= 1.3f
                val simple: @Composable (Modifier) -> Unit = { m ->
                    ModeCard(
                        selected = selected() == AppMode.SIMPLE,
                        onClick = { onSelect(AppMode.SIMPLE) },
                        icon = Icons.Outlined.AutoStories,
                        title = stringResource(TLMR.strings.onboarding_mode_simple_title),
                        description = stringResource(TLMR.strings.onboarding_mode_simple_description),
                        badge = stringResource(TLMR.strings.onboarding_mode_recommended),
                        useTertiary = false,
                        modifier = m,
                    )
                }
                val full: @Composable (Modifier) -> Unit = { m ->
                    ModeCard(
                        selected = selected() == AppMode.ADVANCED,
                        onClick = { onSelect(AppMode.ADVANCED) },
                        icon = Icons.Outlined.Tune,
                        title = stringResource(TLMR.strings.onboarding_mode_advanced_title),
                        description = stringResource(TLMR.strings.onboarding_mode_advanced_description),
                        badge = null,
                        useTertiary = true,
                        modifier = m,
                    )
                }
                if (sideBySide) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        simple(Modifier.weight(1f).fillMaxHeight().heightIn(min = 260.dp))
                        full(Modifier.weight(1f).fillMaxHeight().heightIn(min = 260.dp))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        simple(Modifier.fillMaxWidth().heightIn(min = 200.dp))
                        full(Modifier.fillMaxWidth().heightIn(min = 200.dp))
                    }
                }
            }
            TextButton(onClick = onRestoreBackup) {
                Text(stringResource(TLMR.strings.onboarding_mode_restore))
            }
        }
    }
}

@Composable
private fun ModeCard(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    title: String,
    description: String,
    badge: String?,
    useTertiary: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }
    val scale by animateFloatAsState(
        targetValue = if (selected) 1.03f else 1f,
        animationSpec = if (reduceMotion) snap() else spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "modeCardScale",
    )
    val top = if (useTertiary) colors.tertiaryContainer else colors.primaryContainer
    val onTop = if (useTertiary) colors.onTertiaryContainer else colors.onPrimaryContainer
    val shape = RoundedCornerShape(28.dp)

    Card(
        modifier = modifier
            .scale(scale)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = {
                    if (!selected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = colors.surface, contentColor = onTop),
        border = BorderStroke(
            width = if (selected) 3.dp else 1.dp,
            color = if (selected) colors.primary else colors.outlineVariant,
        ),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight()
                .background(Brush.verticalGradient(listOf(top, colors.surface))),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(64.dp).padding(top = 8.dp))
                Spacer(Modifier.weight(1f, fill = true).heightIn(min = 16.dp))
                if (badge != null) {
                    Surface(shape = RoundedCornerShape(50), color = colors.primary, contentColor = colors.onPrimary) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                )
            }
        }
    }
}
