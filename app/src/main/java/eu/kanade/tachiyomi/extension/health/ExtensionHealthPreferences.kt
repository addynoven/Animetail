package eu.kanade.tachiyomi.extension.health

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore

@Inject
@SingleIn(AppScope::class)
class ExtensionHealthPreferences(preferenceStore: PreferenceStore) {
    /** Run only on Wi-Fi: the test calls every source of every extension and uses real data. */
    val wifiOnly: Preference<Boolean> = preferenceStore.getBoolean("ext_health_wifi_only", true)

    /** 0 picks a number from the device (see [ExtensionHealthRunner.defaultConcurrency]). */
    val concurrency: Preference<Int> = preferenceStore.getInt("ext_health_concurrency", 0)
}
