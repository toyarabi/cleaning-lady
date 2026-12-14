package cleaninglady.core.ollama

import kotlin.concurrent.Volatile

/**
 * The installed tag of the model a setting names ([model], read on every use), looked up once per name: the name
 * itself, "name:latest", or else any "name:tag", so a setting "glm-ocr" with only "glm-ocr:q8_0" pulled works.
 * Ollama itself only resolves the first two, so requests go to [tag], not to the name.
 */
class InstalledModel(private val client: OllamaClient, private val model: () -> String) {
    @Volatile
    private var found: Pair<String, String>? = null

    /** @throws OllamaException when the model isn't installed (or the errors of [OllamaClient.models]). */
    suspend fun tag(): String {
        val name = model()
        found?.takeIf { it.first == name }?.let { return it.second }
        val tag = find(client.models(), name)
            ?: throw OllamaException("The $name model isn’t installed in Ollama (install it with: ollama pull $name)")
        found = name to tag
        return tag
    }

    /** Looked up again on the next use, e.g. after Ollama said the model is gone. */
    fun forget() {
        found = null
    }

    companion object {
        /** The tag of [installed] that [model] means, null when none. */
        fun find(installed: List<String>, model: String): String? =
            installed.firstOrNull { it == model || it == "$model:latest" } ?: installed.firstOrNull { it.startsWith("$model:") }
    }
}
