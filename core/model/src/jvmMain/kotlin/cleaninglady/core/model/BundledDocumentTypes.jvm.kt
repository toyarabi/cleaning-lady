package cleaninglady.core.model

internal actual fun bundledDocumentTypes(): String =
    DocumentTypes::class.java.getResourceAsStream("/document-types.json")?.use { it.readBytes().decodeToString() }
        ?: error("document-types.json is missing from the app")
