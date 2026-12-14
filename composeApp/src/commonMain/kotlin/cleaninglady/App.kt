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
import cleaninglady.core.designsystem.component.ClBarCount
import cleaninglady.core.designsystem.component.ClBarIconButton
import cleaninglady.core.designsystem.component.ClBarPath
import cleaninglady.core.designsystem.component.ClBarTab
import cleaninglady.core.designsystem.component.ClTooltip
import cleaninglady.core.designsystem.component.ClTopBar
import cleaninglady.core.designsystem.component.clScanlines
import cleaninglady.core.designsystem.component.ScanSpinner
import cleaninglady.core.designsystem.component.Tag
import cleaninglady.core.designsystem.component.TopBarDivider
import cleaninglady.core.designsystem.icon.ClIcons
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
                AppTopBar(
                    current = current,
                    folderPath = folderPath,
                    scanRunning = scanRunning,
                    fileCount = { ExtractionFileCount(extraction) },
                    reviewCount = reviewCount,
                    readyCount = readyCount,
                    // Settings' state is read when clicked: it's always current (no WhileOnScreen).
                    onSelect = { if (folderPath != null || it == Screen.DASHBOARD) nav.go(current, it, settings.state.value.dirty) },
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
    TabCount(state.fileCount, ClColors.NeutralPill, ClColors.TextMuted)
}

/** A tab's count: a [Tag], or in the terminal look a framed number. */
@Composable
private fun TabCount(n: Int, background: androidx.compose.ui.graphics.Color, color: androidx.compose.ui.graphics.Color) {
    if (ClColors.isTerminal) ClBarCount(n.toString())
    else Tag(n.toString(), background, color, padding = PaddingValues(horizontal = 7.dp, vertical = 1.dp))
}

/**
 * The folder path sits at the right on the dashboard and next to the tabs on the other screens (at
 * the right on every screen in the terminal look). The Settings gear is last; no tab is selected
 * while Settings is open.
 */
@Composable
private fun AppTopBar(
    current: Screen,
    folderPath: String?,
    scanRunning: Boolean,
    /** The Content Extraction tab's count, shown while that tab is. */
    fileCount: @Composable () -> Unit,
    /** Classified documents that need review: shown on the Classification tab when there are any. */
    reviewCount: Int,
    /** Files ready to file: shown on the Cleaning tab when there are any. */
    readyCount: Int,
    onSelect: (Screen) -> Unit,
    appearance: ClAppearance,
    onNextAppearance: (() -> Unit)?,
    onGear: () -> Unit,
) {
    val pathStyle = CleaningLadyTheme.typography.monoSmall
    val terminal = appearance == ClAppearance.TERMINAL
    ClTopBar(
        tabs = {
            ClBarTab("Dashboard", selected = current == Screen.DASHBOARD, onClick = { onSelect(Screen.DASHBOARD) })
            ClBarTab(
                "Folder Scanner",
                selected = current == Screen.SCANNER,
                onClick = { onSelect(Screen.SCANNER) },
                icon = ClIcons.FolderSearch,
                trailing = { if (scanRunning) ScanSpinner() },
            )
            ClBarTab(
                "Content Extraction",
                selected = current == Screen.EXTRACTION,
                onClick = { onSelect(Screen.EXTRACTION) },
                trailing = {
                    if (current == Screen.EXTRACTION) fileCount()
                },
            )
            ClBarTab(
                "Classification",
                selected = current == Screen.CLASSIFICATION,
                onClick = { onSelect(Screen.CLASSIFICATION) },
                trailing = {
                    if (reviewCount > 0) {
                        ClTooltip("Documents that need review") {
                            TabCount(reviewCount, ClColors.WarningTint, ClColors.Warning)
                        }
                    }
                },
            )
            ClBarTab(
                "Cleaning",
                selected = current == Screen.CLEANING,
                onClick = { onSelect(Screen.CLEANING) },
                trailing = {
                    if (readyCount > 0) {
                        ClTooltip("Files ready to file") {
                            TabCount(readyCount, ClColors.NeutralPill, ClColors.TextMuted)
                        }
                    }
                },
            )
            if (!terminal && current != Screen.DASHBOARD && folderPath != null) {
                Row(
                    Modifier.fillMaxHeight().padding(start = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TopBarDivider()
                    Text(folderPath, style = pathStyle, color = ClColors.TextSecondary, maxLines = 1)
                }
            }
        },
        trailing = {
            when {
                terminal -> ClBarPath(folderPath ?: "No folder selected", Modifier.padding(end = 14.dp))
                current == Screen.SETTINGS -> Unit
                folderPath == null -> Text("No folder selected", style = CleaningLadyTheme.typography.caption, color = ClColors.TextSecondary)
                current == Screen.DASHBOARD -> Text(folderPath, style = pathStyle, color = ClColors.TextSecondary)
            }
            // Shows the look it switches to: light → dark → terminal → light. Left out while the looks can't be switched.
            if (onNextAppearance != null) {
                val (nextIcon, nextName) = when (appearance.next()) {
                    ClAppearance.LIGHT -> ClIcons.Sun to "light"
                    ClAppearance.DARK -> ClIcons.Moon to "dark"
                    ClAppearance.TERMINAL -> ClIcons.Terminal to "terminal"
                }
                ClTooltip("${nextName.replaceFirstChar { it.uppercase() }} mode") {
                    ClBarIconButton(
                        nextIcon,
                        contentDescription = "Switch to $nextName mode",
                        onClick = onNextAppearance,
                        modifier = Modifier.padding(start = if (terminal) 0.dp else 14.dp),
                    )
                }
            }
            ClBarIconButton(
                ClIcons.Gear,
                contentDescription = "Settings",
                onClick = onGear,
                modifier = Modifier.padding(start = if (terminal) (if (onNextAppearance == null) 0.dp else 8.dp) else (if (onNextAppearance == null) 14.dp else 4.dp)),
                active = current == Screen.SETTINGS,
            )
        },
    )
}
