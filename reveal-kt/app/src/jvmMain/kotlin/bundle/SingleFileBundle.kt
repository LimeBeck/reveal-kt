package dev.limebeck.application.bundle

import java.nio.file.Path
import java.util.Base64
import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import org.jsoup.nodes.DataNode
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.readBytes

private val mimeTypes = mapOf(
    "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
    "svg" to "image/svg+xml", "webp" to "image/webp", "avif" to "image/avif", "ico" to "image/x-icon",
    "mp4" to "video/mp4", "webm" to "video/webm", "ogv" to "video/ogg", "mp3" to "audio/mpeg",
    "ogg" to "audio/ogg", "wav" to "audio/wav", "css" to "text/css", "js" to "text/javascript",
    "json" to "application/json", "woff" to "font/woff", "woff2" to "font/woff2", "ttf" to "font/ttf",
    "otf" to "font/otf", "pdf" to "application/pdf", "txt" to "text/plain",
)

private val assetAttributes = setOf("src", "href", "poster", "data-src", "data-background-image", "data-background-video")
private val cssUrl = Regex("""url\(\s*(?:'([^']*)'|"([^"]*)"|([^'")]+))\s*\)""", RegexOption.IGNORE_CASE)
private val absoluteUrl = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*:|/|#)")

class SingleFileResult(val html: String, val missing: List<String>)

/** Replace actual resource references, leaving inline scripts, code samples and text alone. */
fun bundleSingleFile(html: String, runtimeJs: ByteArray, assetsDir: Path): SingleFileResult {
    val assets = EmbeddedAssets(AssetResolver(assetsDir))
    val document = Jsoup.parse(html)
    document.outputSettings().prettyPrint(false)
    val runtime = checkNotNull(document.select("script[src=revealkt.js]").last()) {
        "The page does not reference revealkt.js"
    }
    for (element in document.allElements) {
        for (attribute in element.attributes().asList()) {
            if (attribute.key in assetAttributes && attribute.value.startsWith("assets/")) {
                element.attr(attribute.key, assets.embed(attribute.value))
            }
        }
    }

    val prefix = "const configurationJson = "
    for (script in document.select("script:not([src]):not([type])")) {
        val text = script.data().trim()
        if (!text.startsWith(prefix)) continue
        val config = Json.parseToJsonElement(text.removePrefix(prefix)).jsonObject
        val embedded = assets.configuration(config).toString().replace("<", "\\u003c")
        script.empty().appendChild(DataNode(prefix + embedded))
    }
    runtime.removeAttr("type").attr("src", "data:text/javascript;base64," + Base64.getEncoder().encodeToString(runtimeJs))
    return SingleFileResult(document.outerHtml(), assets.missing.toList())
}

private class EmbeddedAssets(private val assets: AssetResolver) {
    val missing = linkedSetOf<String>()
    private val encoded = mutableMapOf<Path, String>()
    private val activeStylesheets = mutableSetOf<Path>()

    fun configuration(config: JsonObject): JsonObject {
        fun JsonObject.withAsset(key: String): JsonObject {
            val url = (get(key) as? JsonPrimitive)?.content ?: return this
            if (!url.startsWith("assets/")) return this
            return JsonObject(this + (key to JsonPrimitive(embed(url))))
        }

        val result = config.withAsset("parallaxBackgroundImage")
        val theme = result["theme"] as? JsonArray ?: return result
        val custom = theme.getOrNull(1) as? JsonObject ?: return result
        return JsonObject(result + ("theme" to JsonArray(listOf(theme.first(), custom.withAsset("cssLink")))))
    }

    fun embed(reference: String): String = dataUrl(reference.removePrefix("assets/"), assets.root)
        ?: reference.also { missing += it }

    private fun dataUrl(reference: String, directory: Path): String? {
        val relative = reference.substringBefore('#').substringBefore('?')
        val path = directory.resolve(relative)
        val file = assets.resolve(path)?.takeIf { it.isRegularFile() } ?: return null
        val fragment = reference.substringAfter('#', "").let { if (it.isEmpty()) "" else "#$it" }
        val url = encoded.getOrPut(path.normalize()) {
            val mime = mimeTypes[path.extension.lowercase()] ?: "application/octet-stream"
            val bytes = if (mime == "text/css") {
                if (!activeStylesheets.add(file)) return null
                try {
                    inlineCssUrls(file.readBytes().decodeToString(), path.parent).encodeToByteArray()
                } finally {
                    activeStylesheets.remove(file)
                }
            } else file.readBytes()
            "data:$mime;base64," + Base64.getEncoder().encodeToString(bytes)
        }
        return url + fragment
    }

    private fun inlineCssUrls(css: String, directory: Path): String = cssUrl.replace(css) { match ->
        val reference = match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.trim()
            ?: return@replace match.value
        if (absoluteUrl.containsMatchIn(reference)) return@replace match.value
        val url = dataUrl(reference, directory)
        if (url == null) {
            missing += reference
            match.value
        } else {
            "url(\"" + url.replace("\"", "%22") + "\")"
        }
    }
}
