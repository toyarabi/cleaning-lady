package cleaninglady.core.classification

import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.FoundDate
import kotlinx.datetime.LocalDate

/** Sorts one document's text into a [DocumentType] and picks its date. */
interface Classifier {
    /**
     * Classifies a document whose extracted text is [text]; [label] names it in the log. Only an
     * [image]'s text may be answered with [DocumentType.PHOTO]: a PDF or a text file never is one.
     * @throws cleaninglady.core.ollama.OllamaException when the model can't be asked or its answer
     *   isn't usable.
     */
    suspend fun classify(text: String, label: String, image: Boolean): Result

    /** Fails early, before any work, when the model can't be asked (Ollama not running, model not installed). */
    suspend fun ensureAvailable()

    /** What [classify] gives. */
    data class Result(
        val type: DocumentType,
        /** 0..1, how sure the model was of [type]; null when Ollama sent no probabilities. */
        val confidence: Double?,
        /** The model's one-sentence reason. */
        val reason: String,
        /** Dates found in the text, in order; [date] is one of them. */
        val dates: List<FoundDate>,
        /** The document's own date as the model picked it, null when none fits or none was found. */
        val date: LocalDate?,
        /** Only the start and end of a long text were sent. */
        val trimmed: Boolean,
        /** The prompt filled the model's context: Ollama may have dropped the start of the text. */
        val overflow: Boolean,
        /** The model that answered. */
        val model: String,
    )
}
