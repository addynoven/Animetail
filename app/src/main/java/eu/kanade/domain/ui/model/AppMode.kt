package eu.kanade.domain.ui.model

/**
 * How much of the app is shown. A mode only changes what is visible, it never touches the library,
 * history, downloads or sources. [ADVANCED] is today's app and is the default for any install or
 * backup that has no value for it.
 */
enum class AppMode {
    SIMPLE,
    ADVANCED,
}
