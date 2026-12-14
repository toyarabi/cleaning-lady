package cleaninglady

import cleaninglady.core.model.DocumentTypeCatalog
import cleaninglady.core.model.DocumentTypes
import io.github.oshai.kotlinlogging.KotlinLogging
import java.io.File

/**
 * The user's own document types: [NAME] in the app's data folder, in the format of the app's own file
 * (`core/model/src/jvmMain/resources/document-types.json`). Without it the app uses its own types.
 * Read once at start: a change takes effect at the next launch.
 */
object DocumentTypesFile {
    const val NAME = "document-types.json"

    private val log = KotlinLogging.logger {}

    /** Installs the types of [dir]'s [NAME], or the app's own when there is none or it can't be used. */
    fun install(dir: File) {
        DocumentTypes.install(load(dir.resolve(NAME)))
        val types = DocumentTypes.current.types.joinToString { it.name }
        log.info { "Document types: $types" }
    }

    /** The catalog in [file]; null (the app's own types) when there is no file or it can't be used. */
    internal fun load(file: File): DocumentTypeCatalog? {
        if (!file.isFile) {
            log.info { "Document types: the app's own (no ${file.path})" }
            return null
        }
        return try {
            DocumentTypeCatalog.parse(file.readText(), base = DocumentTypes.bundled).also {
                log.info { "Document types from ${file.path}" }
            }
        } catch (e: IllegalArgumentException) {
            log.error { "Document types: ${file.path} can't be used, so the app's own are used instead: ${e.message}" }
            null
        }
    }
}
