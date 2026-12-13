import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.testing.test
import dev.limebeck.application.bundle.AssetResolver
import dev.limebeck.application.bundle.bundleSingleFile
import dev.limebeck.application.commands.BundleToStatic
import dev.limebeck.application.commands.InitTemplate
import dev.limebeck.application.commands.RenderPdf
import dev.limebeck.application.commands.writePdf
import java.io.IOException
import java.nio.file.Files
import java.util.Base64
import kotlin.io.path.*
import kotlin.test.*

class ExportSafetyTest {
    private val root = Files.createTempDirectory("revealkt export ")
    private val assets = root.resolve("assets").createDirectory()

    private fun bundle(body: String) = bundleSingleFile(
        """<body>$body<script src="revealkt.js"></script></body>""",
        byteArrayOf(1), assets
    )

    @Test
    fun `css permits parent paths within assets and keeps SVG fragments`() {
        assets.resolve("css").createDirectory().resolve("main.css").writeText(
            """.test { fill: url('../logo.svg?rev=2#mark') }"""
        )
        assets.resolve("logo.svg").writeText("<svg/>")
        val html = bundle("""<link rel="stylesheet" href="assets/css/main.css">""").html
        val encoded = html.substringAfter("data:text/css;base64,").substringBefore('"')
        val css = Base64.getDecoder().decode(encoded).decodeToString()
        assertContains(css, "data:image/svg+xml;base64,PHN2Zy8+#mark")
    }

    @Test
    fun `CSS and symlinks cannot export files outside the asset tree`() {
        val outside = root.resolve("outside.txt").apply { writeText("private") }
        assets.resolve("theme.css").writeText(".test { background: url(../outside.txt) }")
        assertFailsWith<CliktError> { bundle("""<link href="assets/theme.css">""") }
        assertFailsWith<CliktError> { bundle("""<img src="assets/../outside.txt">""") }
        Files.createSymbolicLink(assets.resolve("linked.txt"), outside)
        assets.resolve("theme.css").writeText(".test { background: url(linked.txt) }")
        assertFailsWith<CliktError> { bundle("""<link href="assets/theme.css">""") }
        assertFailsWith<CliktError> { bundle("""<img src="assets/linked.txt">""") }
        val destination = root.resolve("out")
        assertFailsWith<CliktError> { AssetResolver(assets).copyTo(destination) }
        assertFalse(destination.resolve("linked.txt").exists())
    }

    @Test
    fun `single file keeps code samples and rewrites only real references`() {
        assets.resolve("a&b.svg").writeText("<svg/>")
        val snippet = """<img src="assets/a&b.svg"> {"cssLink":"assets/a&b.svg"}"""
        val html = bundle("""
            <pre><code><script type="text/template">$snippet</script></code></pre>
            <img src="assets/a&amp;b.svg#mark">
            <script>const configurationJson = {"parallaxBackgroundImage":"assets/a&b.svg#mark","additionalCssStyle":"\u003c/script>"}</script>
        """).html
        assertContains(html, snippet)
        assertContains(html, """src="data:image/svg+xml;base64,PHN2Zy8+#mark"""")
        assertContains(html, """"parallaxBackgroundImage":"data:image/svg+xml;base64,PHN2Zy8+#mark"""")
        assertContains(html, """\u003c/script>""")
    }

    @Test
    fun `pdf rejects the input script and aliases before evaluating it`() {
        val script = root.resolve("source.reveal.kts")
        script.writeText("this is not a script")
        val link = Files.createSymbolicLink(root.resolve("alias.pdf"), script)
        val hardLink = Files.createLink(root.resolve("hard-link.pdf"), script)
        for (target in listOf(script, link, hardLink)) {
            val result = RenderPdf().test(listOf(script.toString(), "-o", target.toString()))
            assertNotEquals(0, result.statusCode)
            assertContains(result.output, "PDF output must be different")
        }
        assertEquals("this is not a script", script.readText())
    }

    @Test
    fun `failed PDF write preserves previous output and removes staging file`() {
        val output = root.resolve("existing.pdf").apply { writeText("previous") }
        assertFailsWith<IOException> {
            writePdf(output) {
                it.writeText("partial")
                throw IOException("disk full")
            }
        }
        assertEquals("previous", output.readText())
        assertEquals(setOf(assets, output), root.listDirectoryEntries().toSet())
        writePdf(output) { it.writeText("complete") }
        assertEquals("complete", output.readText())
    }

    @Test
    fun `init escapes a display name in Kotlin and rejects path components before writing`() {
        val name = "Цена \"\$price\""
        val target = root.resolve("project")
        for (invalid in listOf("../outside", "sub/deck", "..", "dir\\deck")) {
            val result = InitTemplate().test(listOf(invalid, "--dirname", target.toString()))
            assertNotEquals(0, result.statusCode)
            assertFalse(target.exists())
        }
        val init = InitTemplate().test(listOf(name, "--dirname", target.toString()))
        assertEquals(0, init.statusCode, init.output)
        assertContains(target.resolve("settings.gradle.kts").readText(), "Цена \\\"\\\$price\\\"")
        val script = target.resolve("presentation/$name.reveal.kts")
        val out = root.resolve("out")
        val result = BundleToStatic().test(listOf(script.toString(), "--output-dir", out.toString()))
        assertEquals(0, result.statusCode, result.output)
        assertEquals(name, org.jsoup.Jsoup.parse(out.resolve("index.html").readText()).title())
    }
}
