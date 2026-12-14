package cleaninglady.feature.settings

import cleaninglady.core.model.ClassificationRepository
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FolderSelection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * For each type, a classified document of the selected folder (one with a date when there is one),
 * shown in the Settings → Classification examples. Empty without a folder. Main-safe.
 */
suspend fun exampleDocuments(
    classifications: ClassificationRepository,
    selection: FolderSelection,
    ioDispatcher: CoroutineDispatcher,
): Map<DocumentType, ExampleDocument> {
    val folderId = selection.selectedId.value ?: return emptyMap()
    return withContext(ioDispatcher) {
        val paths = classifications.targets(folderId).associate { it.fileHash.value to it.relPath }
        val classified = classifications.observe(folderId).first().filter { it.fileHash.value in paths }
        DocumentType.entries.mapNotNull { type ->
            val ofType = classified.filter { it.finalType == type }
            val pick = ofType.firstOrNull { it.finalDate != null } ?: ofType.firstOrNull() ?: return@mapNotNull null
            type to ExampleDocument(paths.getValue(pick.fileHash.value).substringAfterLast('/').substringAfterLast('\\'), pick.finalDate, pick.fileHash)
        }.toMap()
    }
}
