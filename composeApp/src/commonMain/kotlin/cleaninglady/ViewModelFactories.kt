package cleaninglady

import cleaninglady.feature.classification.ClassificationViewModel
import cleaninglady.feature.cleaning.CleaningViewModel
import cleaninglady.feature.dashboard.DashboardViewModel
import cleaninglady.feature.extraction.ExtractionViewModel
import cleaninglady.feature.scanner.RotationViewModel
import cleaninglady.feature.scanner.ScannerViewModel
import cleaninglady.feature.settings.SettingsViewModel
import cleaninglady.feature.settings.exampleDocuments

// Each screen's view model from the app-wide objects, by name: a long positional list let a
// swapped or a forgotten argument (left at its default) slip through.

fun AppDependencies.dashboardViewModel() = DashboardViewModel(
    folders = folders, scans = scans, files = files, scanner = scanService, selection = selection,
    ioDispatcher = ioDispatcher, clock = clock, displayPath = displayPath,
)

fun AppDependencies.scannerViewModel() = ScannerViewModel(
    folders = folders, scans = scans, files = files, scanner = scanService, trash = duplicateTrash, previewer = filePreviewer,
    selection = selection, known = knownContent, ioDispatcher = ioDispatcher, clock = clock, displayPath = displayPath,
)

fun AppDependencies.rotationViewModel() = RotationViewModel(
    folders = folders, files = files, rotations = rotations, service = rotationService, scanner = scanService,
    thumbnails = pageThumbnails, selection = selection, ioDispatcher = ioDispatcher,
)

fun AppDependencies.extractionViewModel() = ExtractionViewModel(
    folders = folders, files = files, extractions = extractions, extraction = extractionService, previewer = filePreviewer,
    pdfPages = pdfPages, opener = fileOpener, selection = selection, ioDispatcher = ioDispatcher, displayPath = displayPath,
    checks = checks, leftOutStore = leftOut,
)

fun AppDependencies.classificationViewModel() = ClassificationViewModel(
    folders = folders, files = files, extractions = extractions, classifications = classifications, service = classificationService,
    previewer = filePreviewer, pdfPages = pdfPages, selection = selection, ioDispatcher = ioDispatcher, displayPath = displayPath,
    settings = settings.classification, checks = checks, leftOutStore = leftOut, couldRead = extractionService::couldRead,
    clock = clock, locator = textLocator,
)

fun AppDependencies.cleaningViewModel() = CleaningViewModel(
    files = files, classifications = classifications, service = sortService, choices = sortChoices, selection = selection,
    settings = settings.classification, ioDispatcher = ioDispatcher, clock = clock, displayPath = displayPath,
    previewer = filePreviewer, pdfPages = pdfPages, opener = fileOpener,
)

fun AppDependencies.settingsViewModel() = SettingsViewModel(
    store = settings, ollamaAt = ollamaAt, exampleDocuments = { exampleDocuments(classifications, selection, ioDispatcher) },
    homeDir = homeDir, ioDispatcher = ioDispatcher,
)
