package cleaninglady.tools.benchmark

import cleaninglady.core.ollama.InstalledModel
import cleaninglady.KeychainSecrets
import cleaninglady.AppDirs
import cleaninglady.DocumentTypesFile
import cleaninglady.PreferencesSettings
import cleaninglady.core.classification.DocumentClassifier
import cleaninglady.core.extraction.GlmOcr
import cleaninglady.core.extraction.GlmOcrExtractor
import cleaninglady.core.extraction.TextExtraction
import cleaninglady.core.model.DocumentType
import cleaninglady.core.model.ExtractionTarget
import cleaninglady.core.model.value.FileHash
import cleaninglady.core.model.defaultDescription
import cleaninglady.core.ollama.HttpOllamaClient
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.Duration
import kotlin.time.TimeSource

/**
 * Runs what the app runs for each image, against the Ollama at --url: GLM-OCR of every image
 * ([GlmOcrExtractor], as on the Content Extraction screen), then classification of every image
 * with text ([DocumentClassifier], image = true, as on the Classification screen). An image with
 * no text is a photo without the model, as in ClassificationService. OCR model, image quality and
 * type descriptions come from the app's saved settings ([PreferencesSettings]); only the URL is
 * given here.
 *
 * Both models are unloaded before their step (keep_alive 0) unless --warm, so the first request
 * of each step includes loading the model and is reported apart from the rest.
 *
 * An API key the app saved for --url (Settings → Ollama, in the Keychain) goes with every request.
 * A server that keeps models loaded whatever it's asked can't give a cold start: use --warm there.
 *
 * Reads at most [MAX_IMAGES] images: the first ones by file name.
 *
 * Arguments: --url URL --dir FOLDER [--out FILE.json] [--warm]
 */
fun main(args: Array<String>): Unit = runBlocking {
    val opts = parse(args)
    val url = opts["url"] ?: error("--url is missing")
    val dir = File(opts["dir"] ?: error("--dir is missing")).absoluteFile
    val warm = "warm" in opts

    // The same document types as the app.
    DocumentTypesFile.install(AppDirs.data)
    val secrets = KeychainSecrets.forThisSystem()
    val settings = PreferencesSettings(secrets)
    val apiKey = secrets.read(url.trim().trimEnd('/'))?.takeIf { it.isNotBlank() }
    val ocrModelSetting = settings.ollama.value.ocrModel
    val quality = settings.extraction.value.imageQuality
    val client = HttpOllamaClient({ url }, apiKey = { apiKey })
    val glmOcr = GlmOcr(client, model = { ocrModelSetting })
    val extractor = GlmOcrExtractor(glmOcr, maxSide = { quality.maxSide })
    val classifier = DocumentClassifier(client, descriptions = { settings.classification.value.descriptions })

    val allImages = dir.listFiles().orEmpty()
        .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
        .sortedBy { it.name }
    require(allImages.isNotEmpty()) { "No images in $dir" }
    // The first ones by name, so two runs on the same folder read the same files.
    val images = allImages.take(MAX_IMAGES)

    val ocrTag = InstalledModel.find(client.models(), ocrModelSetting) ?: error("$ocrModelSetting isn't installed at $url")
    val edited = DocumentType.entries.count { settings.classification.value.rule(it).description != it.defaultDescription }
    println("Ollama ${client.version()} at $url · OCR $ocrTag (setting \"$ocrModelSetting\"), ${quality.label} ${quality.maxSide} px · classifier ${DocumentClassifier.DEFAULT_MODEL} · descriptions edited: $edited · ${images.size}${if (allImages.size > images.size) " of ${allImages.size}" else ""} images · ${if (warm) "warm" else "cold start"} · API key ${if (apiKey == null) "none" else "from the Keychain"}")

    // Step 1: OCR of every image, as the extraction run does.
    if (!warm) unload(url, apiKey, ocrTag)
    val ocr = images.map { file ->
        val target = ExtractionTarget(fileHash = FileHash(""), relPath = file.name, size = file.length(), modifiedAt = Files.getLastModifiedTime(file.toPath()).toMillis())
        val started = TimeSource.Monotonic.markNow()
        val result = runCatching { extractor.extract(dir.path, target) }
        val ms = started.elapsedNow().inWholeMilliseconds
        val text = (result.getOrNull() as? TextExtraction.Text)
        val problem = result.exceptionOrNull()?.let { "${it::class.simpleName}: ${it.message}" } ?: (result.getOrNull() as? TextExtraction.Unreadable)?.reason
        println("OCR  %-40s %7d ms  %6d chars%s".format(file.name.take(40), ms, text?.text?.length ?: 0, problem?.let { "  ! $it" } ?: if (text?.truncated == true) "  (truncated)" else ""))
        OcrRow(file.name, ms, text?.text, text?.truncated == true, problem)
    }

    // Step 2: classification of every image with text, as the classification run does.
    if (!warm) unload(url, apiKey, DocumentClassifier.DEFAULT_MODEL)
    val classified = ocr.map { row ->
        when {
            row.text == null -> ClassRow(row.name, null, "not read", null, null, null, null)
            row.text.isBlank() -> ClassRow(row.name, null, "photo", null, null, "No text found in the image", "none (no text)")
            else -> {
                val started = TimeSource.Monotonic.markNow()
                val result = runCatching { classifier.classify(row.text, row.name, image = true) }
                val ms = started.elapsedNow().inWholeMilliseconds
                result.fold(
                    { r -> ClassRow(row.name, ms, r.type.name.lowercase(), r.confidence, r.date?.toString(), r.reason, r.model) },
                    { e -> ClassRow(row.name, ms, "error", null, null, "${e::class.simpleName}: ${e.message}", null) },
                )
            }
        }.also { c ->
            println("TYPE %-40s %7s ms  %-14s %4s  %s".format(c.name.take(40), c.ms?.toString() ?: "-", c.type, c.confidence?.let { "${(it * 100).toInt()}%" } ?: "", c.date ?: ""))
        }
    }

    fun summary(label: String, times: List<Long>) {
        if (times.isEmpty()) return
        val rest = times.drop(1)
        println(
            "%s: first (incl. model load) %d ms · rest %d × avg %d ms, median %d ms · total %d ms".format(
                label, times.first(), rest.size, if (rest.isEmpty()) 0 else rest.average().toLong(),
                if (rest.isEmpty()) 0 else rest.sorted()[rest.size / 2], times.sum(),
            ),
        )
    }
    summary("OCR", ocr.map { it.ms })
    summary("Classification", classified.mapNotNull { it.ms })
    println("All: ${ocr.sumOf { it.ms } + classified.sumOf { it.ms ?: 0 }} ms for ${images.size} images")

    opts["out"]?.let { out ->
        val json = buildJsonObject {
            put("url", url)
            put("ollama", client.version())
            put("ocrModel", ocrTag)
            put("imageQuality", quality.name)
            put("classifier", DocumentClassifier.DEFAULT_MODEL)
            put("cold", !warm)
            put(
                "files",
                buildJsonArray {
                    ocr.zip(classified).forEach { (o, c) ->
                        add(
                            buildJsonObject {
                                put("name", o.name)
                                put("ocrMs", o.ms)
                                put("text", o.text)
                                put("truncated", o.truncated)
                                put("ocrProblem", o.problem)
                                put("classifyMs", c.ms)
                                put("type", c.type)
                                put("confidence", c.confidence)
                                put("date", c.date)
                                put("reason", c.reason)
                            },
                        )
                    }
                },
            )
        }
        File(out).writeText(Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), json))
        println("Written $out")
    }
}

private class OcrRow(val name: String, val ms: Long, val text: String?, val truncated: Boolean, val problem: String?)

private class ClassRow(val name: String, val ms: Long?, val type: String, val confidence: Double?, val date: String?, val reason: String?, val model: String?)

/** A short run is enough to compare servers. */
private const val MAX_IMAGES = 10

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "gif", "bmp", "tif", "tiff")

/** Asks Ollama to drop [model] from memory now, so the next request loads it (the cold start the app sees). */
private fun unload(url: String, apiKey: String?, model: String) {
    val http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).proxy(HttpClient.Builder.NO_PROXY).build()
    fun request(path: String) = HttpRequest.newBuilder(URI.create(url.trimEnd('/') + path))
        .apply { if (apiKey != null) header("Authorization", "Bearer $apiKey") }
    val body = """{"model":"$model","keep_alive":0}"""
    val request = request("/api/generate")
        .header("Content-Type", "application/json")
        .POST(HttpRequest.BodyPublishers.ofString(body)).build()
    http.send(request, HttpResponse.BodyHandlers.discarding())
    // Unloading finishes in the background: wait until /api/ps no longer lists it.
    repeat(50) {
        val ps = http.send(request("/api/ps").GET().build(), HttpResponse.BodyHandlers.ofString()).body()
        val loaded = (Json.parseToJsonElement(ps).jsonObject["models"] as? JsonArray).orEmpty()
            .mapNotNull { it.jsonObject["name"]?.jsonPrimitive?.contentOrNull }
        if (model !in loaded) return
        Thread.sleep(200)
    }
    println("! $model still loaded after 10 s: this server keeps it loaded, so its first request isn't a cold start (use --warm)")
}

private fun parse(args: Array<String>): Map<String, String> {
    val map = mutableMapOf<String, String>()
    var i = 0
    while (i < args.size) {
        val key = args[i].removePrefix("--")
        val value = args.getOrNull(i + 1)?.takeIf { !it.startsWith("--") }
        map[key] = value ?: ""
        i += if (value != null) 2 else 1
    }
    return map
}
