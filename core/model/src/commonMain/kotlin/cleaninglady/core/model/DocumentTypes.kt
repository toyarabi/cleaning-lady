package cleaninglady.core.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import kotlin.concurrent.Volatile

/** One type of the document types file: how it is shown, what the model reads about it, where it is sorted. */
data class DocumentTypeDefinition(
    val type: DocumentType,
    val label: String,
    /** The line of the model's instructions about this type, until edited in Settings. */
    val description: String,
    /** The folder inside the destination, until edited in Settings; may use [FolderTemplate.PLACEHOLDERS]. */
    val folder: String,
    /** One of [TYPE_COLORS]; picked in order when the file names none. */
    val color: String,
    /** A file name Settings shows sorted by the folder template before any document of the type is classified. */
    val example: String,
)

/**
 * The document types in use, in order: the types file's own, then [DocumentType.BUILT_IN].
 * [intro] starts the model's instructions, before one line per type.
 */
class DocumentTypeCatalog(val intro: String, val definitions: List<DocumentTypeDefinition>) {
    val types: List<DocumentType> = definitions.map { it.type }
    private val byType = definitions.associateBy { it.type }

    fun definition(type: DocumentType): DocumentTypeDefinition? = byType[type]

    companion object {
        /**
         * The catalog in [json], the document types file's text. A built-in type the file leaves out,
         * and an intro it leaves out, are taken from [base] (the app's own file); [base] null: the file
         * must have them. Throws [IllegalArgumentException] saying what is wrong.
         */
        fun parse(json: String, base: DocumentTypeCatalog? = null): DocumentTypeCatalog {
            val element = try {
                Json.parseToJsonElement(json)
            } catch (e: Exception) {
                throw IllegalArgumentException("not valid JSON: ${e.message?.lineSequence()?.firstOrNull()}")
            }
            val root = element as? JsonObject ?: throw IllegalArgumentException("must be a JSON object with \"types\"")
            val intro = root.string("intro", "the file") ?: base?.intro ?: throw IllegalArgumentException("needs an \"intro\"")
            require(intro.isNotBlank()) { "\"intro\" is empty" }
            val list = root["types"] as? JsonArray ?: throw IllegalArgumentException("needs a \"types\" list")

            val read = list.mapIndexed { i, element -> readType(element, "type ${i + 1}") }
            read.groupBy { it.name }.filterValues { it.size > 1 }.keys.firstOrNull()?.let {
                throw IllegalArgumentException("type \"$it\" is listed twice")
            }
            // Colours named in the file, and the built-in types' own, first; the rest take the unused ones in order.
            fun baseColor(name: String) = base?.definition(DocumentType(name))?.color?.takeIf { DocumentType(name) in DocumentType.BUILT_IN }
            val fixed = read.map { it.color ?: baseColor(it.name) }
            val missingBuiltIns = DocumentType.BUILT_IN.filter { b -> read.none { it.name == b.name } }
            val named = fixed.filterNotNull().toSet() + missingBuiltIns.mapNotNull { baseColor(it.name) }
            val free = (TYPE_COLORS.filter { it !in named }.ifEmpty { TYPE_COLORS }).iterator()
            var spare = 0
            val own = read.mapIndexed { i, raw ->
                val color = fixed[i] ?: if (free.hasNext()) free.next() else TYPE_COLORS[spare++ % TYPE_COLORS.size]
                raw.definition(color)
            }
            val (builtIn, custom) = own.partition { it.type in DocumentType.BUILT_IN }
            val builtIns = DocumentType.BUILT_IN.map { type ->
                builtIn.firstOrNull { it.type == type } ?: base?.definition(type)
                    ?: throw IllegalArgumentException("needs the built-in type \"${type.name}\"")
            }
            return DocumentTypeCatalog(intro, custom + builtIns)
        }

        private class RawType(val name: String, val label: String, val description: String, val folder: String, val color: String?, val example: String?) {
            fun definition(color: String) = DocumentTypeDefinition(DocumentType(name), label, description, folder, color, example ?: "document.pdf")
        }

        private fun readType(element: kotlinx.serialization.json.JsonElement, where: String): RawType {
            val o = element as? JsonObject ?: throw IllegalArgumentException("$where must be an object")
            val name = o.string("id", where) ?: throw IllegalArgumentException("$where needs an \"id\"")
            val at = "$where (\"$name\")"
            require(ID.matches(name)) { "$at: \"id\" must be upper-case letters, digits and _, starting with a letter" }
            val label = o.string("label", at)?.trim().orEmpty()
            require(label.isNotEmpty()) { "$at needs a \"label\"" }
            val description = o.string("description", at)?.trim().orEmpty()
            require(description.isNotEmpty()) { "$at needs a \"description\"" }
            val folder = o.string("folder", at)?.trim() ?: label
            FolderTemplate.error(folder)?.let { throw IllegalArgumentException("$at: \"folder\": $it") }
            val color = o.string("color", at)?.trim()
            require(color == null || color in TYPE_COLORS) { "$at: \"color\" must be one of ${TYPE_COLORS.joinToString()}" }
            return RawType(name, label, description, folder, color, o.string("example", at)?.trim()?.ifEmpty { null })
        }

        private fun JsonObject.string(key: String, where: String): String? {
            val value = this[key] ?: return null
            require(value is JsonPrimitive && value.isString) { "$where: \"$key\" must be text" }
            return value.jsonPrimitive.content
        }

        private val ID = Regex("[A-Z][A-Z0-9_]*")
    }
}

/** The colours a type can have, by name; the design system draws them. */
val TYPE_COLORS: List<String> = listOf("red", "blue", "ochre", "green", "violet", "teal", "magenta", "brown", "slate", "coral", "indigo", "grey")

/**
 * The document types the app uses: the app's own file (`document-types.json` among core/model's
 * resources) until the app [install]s the user's, read once at start.
 */
object DocumentTypes {
    /** The app's own types, the defaults. */
    val bundled: DocumentTypeCatalog by lazy { DocumentTypeCatalog.parse(bundledDocumentTypes()) }

    @Volatile
    private var installed: DocumentTypeCatalog? = null

    val current: DocumentTypeCatalog get() = installed ?: bundled

    /** Uses [catalog] from now on; at start, before anything reads the types. Null: back to [bundled]. */
    fun install(catalog: DocumentTypeCatalog?) {
        installed = catalog
    }
}

/** The text of the app's own document types file. */
internal expect fun bundledDocumentTypes(): String
