package cleaninglady

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import cleaninglady.core.designsystem.ClAppearance
import cleaninglady.core.designsystem.ClColors
import cleaninglady.core.designsystem.CleaningLadyTheme
import cleaninglady.core.designsystem.component.ClAppBar
import cleaninglady.core.designsystem.component.ClTabCount
import cleaninglady.core.designsystem.component.clScanlines
import cleaninglady.core.model.JobState
import cleaninglady.feature.classification.ClassificationAction
import cleaninglady.feature.classification.ClassificationEffect
import cleaninglady.feature.classification.ClassificationScreen
import cleaninglady.feature.classification.ClassificationViewModel
import cleaninglady.feature.classification.DocumentFilter
import cleaninglady.feature.cleaning.CleaningEffect
import cleaninglady.feature.cleaning.CleaningScreen
import cleaninglady.feature.cleaning.CleaningViewModel
import cleaninglady.feature.dashboard.DashboardAction
import cleaninglady.feature.dashboard.DashboardEffect
import cleaninglady.feature.dashboard.DashboardScreen
import cleaninglady.feature.dashboard.DashboardViewModel
import cleaninglady.feature.extraction.ExtractionAction
import cleaninglady.feature.extraction.ExtractionScreen
import cleaninglady.feature.extraction.ExtractionViewModel
import cleaninglady.feature.extraction.FileFilter
import cleaninglady.feature.scanner.RotationViewModel
import cleaninglady.feature.scanner.ScannerAction
import cleaninglady.feature.scanner.ScannerEffect
import cleaninglady.feature.scanner.ScannerScreen
import cleaninglady.feature.scanner.ScannerTab
import cleaninglady.feature.scanner.ScannerViewModel
import cleaninglady.feature.settings.SettingsAction
import cleaninglady.feature.settings.SettingsEffect
import cleaninglady.feature.settings.SettingsScreen
import cleaninglady.feature.settings.SettingsTab
import cleaninglady.feature.settings.SettingsViewModel
import cleaninglady.feature.settings.UnsavedChangesDialog
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.map

private val log = KotlinLogging.logger {}

/**
 * [pickFolder] shows the platform's folder picker and returns the chosen path, null if cancelled.
 * [appearance] picks the look; [onNextAppearance] is the top bar's appearance button (light, dark, terminal),
 * which is left out when it is null.
 */
@Composable
fun App(
    deps: AppDependencies,
    pickFolder: () -> String?,
    appearance: ClAppearance = ClAppearance.DARK,
    onNextAppearance: (() -> Unit)? = null,
) {
    CleaningLadyTheme(appearance) {
        val dashboard = viewModel { deps.dashboardViewModel() }
        val scanner = viewModel { deps.scannerViewModel() }
        val rotation = viewModel { deps.rotationViewModel() }
        val extraction = viewModel { deps.extractionViewModel() }
        val classification = viewModel { deps.classificationViewModel() }
        val cleaning = viewModel { deps.cleaningViewModel() }
        val settings = viewModel { deps.settingsViewModel() }
        val nav = remember { AppNavigation() }

        LaunchedEffect(dashboard) {
            dashboard.effects.collect { effect ->
                when (effect) {
                    DashboardEffect.PickFolder -> pickFolder()?.let { dashboard.onAction(DashboardAction.FolderPicked(it)) }
                    is DashboardEffect.ShowScanner -> {
                        val tab = if (effect.duplicates) ScannerTab.DUPLICATES else ScannerTab.ALL_FILES
                        scanner.onAction(ScannerAction.Open(tab, showUnreadableFiles = effect.unreadable))
                        nav.go(Screen.DASHBOARD, Screen.SCANNER, settingsDirty = false)
                    }
                    DashboardEffect.ShowMismatches -> {
                        extraction.onAction(ExtractionAction.Open(FileFilter.Mismatches))
                        nav.go(Screen.DASHBOARD, Screen.EXTRACTION, settingsDirty = false)
                    }
                }
            }
        }
        LaunchedEffect(classification) {
            classification.effects.collect { effect ->
                when (effect) {
                    is ClassificationEffect.ShowText -> {
                        extraction.onAction(ExtractionAction.Open(FileFilter.All, effect.fileId))
                        nav.go(Screen.CLASSIFICATION, Screen.EXTRACTION, settingsDirty = false)
                    }
                }
            }
        }
        LaunchedEffect(cleaning) {
            cleaning.effects.collect { effect ->
                when (effect) {
                    is CleaningEffect.Review -> {
                        classification.onAction(ClassificationAction.Open(DocumentFilter.All, effect.fileHash))
                        nav.go(Screen.CLEANING, Screen.CLASSIFICATION, settingsDirty = false)
                    }
                    CleaningEffect.OpenSettings -> {
                        settings.onAction(SettingsAction.Open(SettingsTab.CLASSIFICATION))
                        nav.openSettings(Screen.CLEANING)
                    }
                }
            }
        }
        LaunchedEffect(settings) {
            settings.effects.collect { effect ->
                when (effect) {
                    SettingsEffect.PickDestination -> pickFolder()?.let { settings.onAction(SettingsAction.DestinationPicked(it)) }
                    // A failed save keeps the draft and shows why on Settings.
                    is SettingsEffect.SaveFinished -> nav.saveFinished(effect.ok)
                }
            }
        }
        LaunchedEffect(scanner) {
            scanner.effects.collect { effect ->
                when (effect) {
                    ScannerEffect.ShowDashboard -> nav.go(Screen.SCANNER, Screen.DASHBOARD, settingsDirty = false)
                    ScannerEffect.ShowResults -> {
                        extraction.onAction(ExtractionAction.Open(FileFilter.All))
                        nav.go(Screen.SCANNER, Screen.EXTRACTION, settingsDirty = false)
                    }
                }
            }
        }

        // Only what the top bar shows on every screen; each screen collects its own state below, so a hidden
        // one stops (WhileOnScreen) and a change on one doesn't recompose the others.
        val folderPath by dashboard.folderPath.collectAsStateWithLifecycle()
        val reviewCount by classification.reviewCount.collectAsStateWithLifecycle()
        val readyCount by cleaning.readyCount.collectAsStateWithLifecycle()
        val scanRunning by remember(deps) { deps.scanService.state.map { it is JobState.Running } }
            .collectAsStateWithLifecycle(initialValue = false)

        val current = nav.shown(folderSelected = folderPath != null)
        LaunchedEffect(current) { log.info { "Screen: $current" } }

        // The terminal look's scan lines lie over everything, dialogs included.
        Box(Modifier.fillMaxSize().then(if (appearance == ClAppearance.TERMINAL) Modifier.clScanlines() else Modifier)) {
            Column(Modifier.fillMaxSize().background(ClColors.Background)) {
                ClAppBar(
                    current = current.tab,
                    folderPath = folderPath,
                    scanRunning = scanRunning,
                    fileCount = { ExtractionFileCount(extraction) },
                    reviewCount = reviewCount,
                    readyCount = readyCount,
                    // Settings' state is read when clicked: it's always current (no WhileOnScreen).
                    onSelect = { tab ->
                        val to = tab.screen
                        if (folderPath != null || to == Screen.DASHBOARD) nav.go(current, to, settings.state.value.dirty)
                    },
                    appearance = appearance,
                    onNextAppearance = onNextAppearance,
                    onGear = {
                        if (current != Screen.SETTINGS) settings.onAction(SettingsAction.Open())
                        nav.gear(current, settings.state.value.dirty)
                    },
                )
                val screen = Modifier.weight(1f)
                when (current) {
                    Screen.DASHBOARD -> DashboardRoute(dashboard, screen)
                    Screen.SCANNER -> ScannerRoute(scanner, rotation, screen)
                    Screen.EXTRACTION -> ExtractionRoute(extraction, screen)
                    Screen.CLASSIFICATION -> ClassificationRoute(classification, screen)
                    Screen.CLEANING -> CleaningRoute(cleaning, screen)
                    Screen.SETTINGS -> SettingsRoute(settings, screen)
                }
            }
            if (nav.confirmLeaveTo != null) {
                UnsavedChangesDialog(
                    canSave = settings.state.collectAsStateWithLifecycle().value.canSave,
                    onSave = {
                        // Saved off the UI thread: leaves when SaveFinished says it worked.
                        nav.saveAndLeave()
                        settings.onAction(SettingsAction.Save)
                    },
                    onDiscard = {
                        settings.onAction(SettingsAction.DiscardChanges)
                        nav.discardAndLeave()
                    },
                    onStay = nav::stay,
                )
            }
        }
    }
}

// One per screen: each collects its own state, only while it is shown.

@Composable
private fun DashboardRoute(vm: DashboardViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    DashboardScreen(state, vm::onAction, modifier)
}

/** The Rotation tab is part of the Folder Scanner screen. */
@Composable
private fun ScannerRoute(vm: ScannerViewModel, rotation: RotationViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    val rotationState by rotation.state.collectAsStateWithLifecycle()
    ScannerScreen(state, vm::onAction, modifier, rotationState, rotation::onAction)
}

@Composable
private fun ExtractionRoute(vm: ExtractionViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    ExtractionScreen(state, vm::onAction, modifier)
}

@Composable
private fun ClassificationRoute(vm: ClassificationViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    ClassificationScreen(state, vm::onAction, modifier)
}

@Composable
private fun CleaningRoute(vm: CleaningViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    CleaningScreen(state, vm::onAction, modifier)
}

@Composable
private fun SettingsRoute(vm: SettingsViewModel, modifier: Modifier) {
    val state by vm.state.collectAsStateWithLifecycle()
    SettingsScreen(state, vm::onAction, modifier)
}

/** On the Content Extraction tab while it is shown: from that screen's state, which runs then. */
@Composable
private fun ExtractionFileCount(vm: ExtractionViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    ClTabCount(state.fileCount)
}
