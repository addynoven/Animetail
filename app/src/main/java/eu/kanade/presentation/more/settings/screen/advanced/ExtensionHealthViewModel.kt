package eu.kanade.presentation.more.settings.screen.advanced

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import eu.kanade.tachiyomi.extension.health.ExtensionHealthDiscovery
import eu.kanade.tachiyomi.extension.health.ExtensionHealthPreferences
import eu.kanade.tachiyomi.extension.health.ExtensionHealthRunner
import eu.kanade.tachiyomi.extension.health.ExtensionHealthService
import eu.kanade.tachiyomi.extension.health.ExtensionHealthStore
import eu.kanade.tachiyomi.extension.health.ExtensionResult
import eu.kanade.tachiyomi.extension.health.HealthClassifier
import eu.kanade.tachiyomi.extension.health.HealthKind
import eu.kanade.tachiyomi.extension.health.HealthPlanner
import eu.kanade.tachiyomi.extension.health.HealthTarget
import eu.kanade.tachiyomi.extension.health.RunConfig
import eu.kanade.tachiyomi.extension.health.RunProgress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import mihon.app.di.appGraph

/** What the user chose to test. */
enum class HealthScope { ALL, MANGA, ANIME, NOVELS, PICK }

data class ExtensionHealthUiState(
    val installed: List<HealthTarget> = emptyList(),
    val results: List<ExtensionResult> = emptyList(),
    val progress: RunProgress = RunProgress(),
    val scope: HealthScope = HealthScope.ALL,
    val picked: Set<String> = emptySet(),
    val wifiOnly: Boolean = true,
    val concurrency: Int = 0,
    val autoConcurrency: Int = 4,
    val filter: HealthClassifier.Group? = null,
    val query: String = "",
    /** Installed extensions in the chosen scope with no saved result for their current version. */
    val pendingCount: Int = 0,
    /** Results saved for the chosen scope. */
    val savedCount: Int = 0,
) {
    val running get() = progress.running
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class ExtensionHealthViewModel(
    private val context: Context,
) : ViewModel() {

    private val store = ExtensionHealthStore.get(context)
    private val prefs: ExtensionHealthPreferences = context.appGraph.extensionHealthPreferences

    private val installed = MutableStateFlow<List<HealthTarget>>(emptyList())
    private val scope = MutableStateFlow(HealthScope.ALL)
    private val picked = MutableStateFlow<Set<String>>(emptySet())
    private val filter = MutableStateFlow<HealthClassifier.Group?>(null)
    private val query = MutableStateFlow("")

    private val choice = combine(installed, scope, picked, ::Triple)
    private val view = combine(filter, query, ::Pair)
    private val settings = combine(prefs.wifiOnly.changes(), prefs.concurrency.changes(), ::Pair)

    val state: StateFlow<ExtensionHealthUiState> = combine(
        choice, view, settings, store.results, store.progress,
    ) { (inst, sc, pick), (f, q), (wifi, conc), results, progress ->
        val config = configFor(sc, pick)
        val chosen = HealthPlanner.select(inst, config)
        ExtensionHealthUiState(
            installed = inst,
            results = results,
            progress = progress,
            scope = sc,
            picked = pick,
            wifiOnly = wifi,
            concurrency = conc,
            autoConcurrency = ExtensionHealthRunner.defaultConcurrency(context),
            filter = f,
            query = q,
            pendingCount = HealthPlanner.pending(chosen, results, retest = false).size,
            savedCount = chosen.size - HealthPlanner.pending(chosen, results, retest = false).size,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExtensionHealthUiState())

    init {
        refreshInstalled()
    }

    /** Re-reads what is installed, also when a run ends, since extensions can change meanwhile. */
    fun refreshInstalled() {
        viewModelScope.launch { installed.value = ExtensionHealthDiscovery.installed(context.appGraph).sortedBy { it.name.lowercase() } }
    }

    fun setScope(value: HealthScope) = scope.update { value }
    fun setPicked(value: Set<String>) = picked.update { value }
    fun setFilter(value: HealthClassifier.Group?) = filter.update { value }
    fun setQuery(value: String) = query.update { value }
    fun setWifiOnly(value: Boolean) = prefs.wifiOnly.set(value)
    fun setConcurrency(value: Int) = prefs.concurrency.set(value.coerceIn(0, ExtensionHealthRunner.MAX_CONCURRENCY))

    private fun configFor(scope: HealthScope, picked: Set<String>) = when (scope) {
        HealthScope.ALL -> RunConfig()
        HealthScope.MANGA -> RunConfig(kinds = HealthKind.kindsOf(HealthKind.MANGA))
        HealthScope.ANIME -> RunConfig(kinds = HealthKind.kindsOf(HealthKind.ANIME))
        HealthScope.NOVELS -> RunConfig(kinds = HealthKind.kindsOf(HealthKind.NOVELS))
        HealthScope.PICK -> RunConfig(only = picked.ifEmpty { setOf("") })
    }

    /** Starts the chosen scope. Without [retestAll] only what has no result yet is tested, which is what Resume means. */
    fun start(retestAll: Boolean) {
        val config = configFor(scope.value, picked.value)
        refreshInstalled()
        ExtensionHealthService.start(context, config.kinds, config.only, retest = retestAll)
    }

    fun cancel() = ExtensionHealthService.cancel(context)

    fun retest(result: ExtensionResult) {
        ExtensionHealthService.start(context, setOf(result.kind), setOf(result.pkg), retest = true)
    }
}
