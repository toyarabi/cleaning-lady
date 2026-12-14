package cleaninglady.core.designsystem.state

import kotlinx.coroutines.flow.SharingStarted

/**
 * How a screen's state is shared: it runs while the screen is shown and for 5 s after, so a hidden screen
 * doesn't reload its files on every change (e.g. each batch a scan saves), and going back and forth quickly
 * doesn't start it again. Inner flows that only feed it use [WhileUsed]: they stop when it does.
 */
val WhileOnScreen: SharingStarted = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000)

/** For a flow that only feeds a [WhileOnScreen] state, or another such flow: it runs while they do. */
val WhileUsed: SharingStarted = SharingStarted.WhileSubscribed()
