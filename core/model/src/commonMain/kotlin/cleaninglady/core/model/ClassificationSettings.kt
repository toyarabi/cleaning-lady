package cleaninglady.core.model

import cleaninglady.core.model.value.FileHash
import kotlinx.datetime.LocalDate

/**
 * Settings → Classification: how the model recognises each [DocumentType] and where its files go
 * when they are sorted. Nothing moves here; the Sorting screen reads these rules later. Only
 * confirmed documents are ever sorted (there is no "confirmed and confident" option).
 */
data class ClassificationSettings(
    /** The folder sorted files go into, as typed or picked ("~" is the home folder); empty until chosen. */
    val destination: String = "",
    val mode: SortMode = SortMode.MOVE,
    /** One rule per type, every type present. */
    val rules: Map<DocumentType, TypeRule> = DocumentType.entries.associateWith { it.defaultRule },
) {
    fun rule(type: DocumentType): TypeRule = rules[type] ?: type.defaultRule

    /** What the model reads about each type. */
    val descriptions: Map<DocumentType, String> get() = DocumentType.entries.associateWith { rule(it).description }
}

enum class SortMode(val label: String) { MOVE("Move"), COPY("Copy") }

data class TypeRule(
    /** Off: files of this type stay where they are. */
    val sort: Boolean,
    /** The line of the model's instructions about this type. */
    val description: String,
    /** Folder inside the destination, with [FolderTemplate.PLACEHOLDERS] for the document's date. */
    val folder: String,
)

/** What the model reads about [this] until it is edited in Settings: the document types file's description. */
val DocumentType.defaultDescription: String
    get() = DocumentTypes.current.definition(this)?.description ?: label

/** Sorted, with the document types file's folder ([label] for a type the file doesn't have). */
val DocumentType.defaultRule: TypeRule
    get() = TypeRule(
        sort = true,
        description = defaultDescription,
        folder = DocumentTypes.current.definition(this)?.folder ?: label,
    )

/** A folder template: a relative path with the document date's [PLACEHOLDERS]. */
object FolderTemplate {
    /** Each placeholder with what it stands for. */
    val PLACEHOLDERS: List<Pair<String, String>> = listOf(
        "{YYYY}" to "Year of the document date, e.g. 2026",
        "{MM}" to "Month of the document date, 01–12",
        "{DD}" to "Day of the document date, 01–31",
        "{YYYY-MM}" to "Year and month, e.g. 2026-03",
        "{date}" to "Document date as YYYY-MM-DD",
    )

    /** A path this long or longer (destination included) gets a warning: Windows' limit is 260. */
    const val LONG_PATH = 220

    private val placeholder = Regex("""\{[^{}]*}""")

    /** Why [template] can't be used, null when it can. */
    fun error(template: String): String? {
        if (template.isBlank()) return "Enter a folder"
        val bare = template.replace(placeholder, "")
        if (bare.any { it in "<>:\"|?*" }) return "Can't contain < > : \" | ? *"
        if (Regex("""^([/\\~]|[A-Za-z]:)""").containsMatchIn(template) || template.split('/', '\\').contains("..")) {
            return "Must be a path inside the destination folder"
        }
        val unknown = placeholder.findAll(template).map { it.value }.firstOrNull { p -> PLACEHOLDERS.none { it.first == p } }
        return unknown?.let { "Unknown placeholder $it" }
    }

    /** Whether [template] needs the document's date. */
    fun usesDate(template: String): Boolean = PLACEHOLDERS.any { template.contains(it.first) }

    /** [template] with [date]'s parts filled in, without a trailing slash. */
    fun render(template: String, date: LocalDate?): String {
        // ISO "YYYY-MM-DD".
        val parts = date?.toString()?.split('-')
        val (y, m, d) = parts ?: listOf(null, null, null)
        val values = mapOf(
            "{YYYY}" to y,
            "{MM}" to m,
            "{DD}" to d,
            "{YYYY-MM}" to if (y != null) "$y-$m" else null,
            "{date}" to date?.toString(),
        )
        return template.replace(placeholder) { values[it.value] ?: it.value }.trimEnd('/', '\\')
    }

    /**
     * The sorted file's name: the original name and the first 8 hex characters of its content's
     * hash, so a name clash between different files can't happen (as the Archivist app does).
     */
    fun fileName(originalName: String, fileHash: FileHash): String {
        val dot = originalName.lastIndexOf('.')
        val base = if (dot > 0) originalName.substring(0, dot) else originalName
        val ext = if (dot > 0) originalName.substring(dot) else ""
        return "${base}__${fileHash.value.take(8).lowercase()}$ext"
    }
}
