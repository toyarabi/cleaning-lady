package cleaninglady.core.database

import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FileType
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.getAndUpdate

private val log = KotlinLogging.logger {}

/** "column=value" pairs already logged: each is logged once, not on every read. */
private val reported = MutableStateFlow<Set<String>>(emptySet())

/**
 * The one rule for an enum stored by name that this version of the app doesn't know (a newer version wrote
 * it, or an entry was renamed): it reads as null, never as another value and never as an exception (one used
 * to stop a whole Flow). The caller then leaves the row out when it can't be read without the value (a
 * classification's type, a scan's status, a filing's outcome), or reads the field as none when it is optional
 * (the user's type, a filed type). A detected file type has its own unknown: [fileTypeOf].
 */
internal inline fun <reified T : Enum<T>> storedOrNull(name: String, column: String): T? =
    enumValues<T>().firstOrNull { it.name == name } ?: run {
        unknownStored(column, name)
        null
    }

/**
 * A document type the document types file doesn't have (any more) reads as [DocumentType.UNCLASSIFIED], so the
 * document is still listed, counted and sorted; the stored name stays, so putting the type back restores it.
 */
internal fun documentTypeOf(name: String, column: String): DocumentType =
    DocumentType(name).takeIf { it in DocumentType.entries } ?: run {
        unknownStored(column, name)
        DocumentType.UNCLASSIFIED
    }

/** A detected type this version doesn't know reads as [FileType.UNKNOWN], as for a file nothing recognised. */
internal fun fileTypeOf(name: String, column: String): FileType = storedOrNull<FileType>(name, column) ?: FileType.UNKNOWN

internal fun unknownStored(column: String, name: String) {
    val key = "$column=$name"
    if (key !in reported.getAndUpdate { it + key }) log.warn { "Unknown value in the database, $column: \"$name\" (written by a newer version, or no longer in the document types file?)" }
}
