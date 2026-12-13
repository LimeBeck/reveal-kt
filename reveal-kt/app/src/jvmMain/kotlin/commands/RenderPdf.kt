package dev.limebeck.application.commands

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.output.MordantHelpFormatter
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.file
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.path
import com.microsoft.playwright.CLI
import dev.limebeck.application.pdf.PdfRenderer
import dev.limebeck.application.server.Config
import dev.limebeck.application.server.ServerConfig
import dev.limebeck.application.server.runServer
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.io.path.pathString

class RenderPdf : CliktCommand(name = "pdf") {
    override fun help(context: Context) = "Render pdf from presentation"

    val port: Int by option("-p", "--port", help = "Port; 0 selects a free port").int().default(0)
    val host: String by option("--host", help = "Host").default("localhost")
    val basePath: Path? by option("-b", "--base-path", help = "Resource directory containing assets; defaults to the script directory").path()
    val script: File by argument(help = "Script file").file(canBeDir = false, mustBeReadable = true)
    val output: File by option("-o", "--output", help = "Output file")
        .file(canBeDir = false)
        .default(File("./output.pdf"))

    init {
        context {
            helpFormatter = {
                MordantHelpFormatter(
                    showDefaultValues = true,
                    context = it
                )
            }
        }
    }

    val renderer = PdfRenderer()

    override fun run() {
        val target = output.toPath().toAbsolutePath()
        val source = script.toPath().toAbsolutePath()
        if (source.normalize() == target.normalize() ||
            (Files.exists(target) && Files.isSameFile(source, target))) {
            throw CliktError("PDF output must be different from the presentation script: $target")
        }
        runServer(
            Config(
                server = ServerConfig(host, port),
                basePath = basePath?.toAbsolutePath()?.normalize()?.pathString ?: script.absoluteFile.normalize().parent,
                script = script.absoluteFile.normalize()
            ),
            blocking = false,
            liveReload = false
        ).use { server ->
            runBlocking {
                val outputData = renderer.render("${server.url}/?print-pdf")
                try {
                    writePdf(target) { Files.write(it, outputData) }
                } catch (error: IOException) {
                    throw CliktError("Cannot write PDF to $target: ${error.message}")
                }
            }
        }
    }
}

internal fun writePdf(target: Path, write: (Path) -> Unit) {
    val temp = Files.createTempFile(target.toAbsolutePath().parent, ".revealkt-", ".pdf")
    try {
        write(temp)
        try {
            Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temp, target, REPLACE_EXISTING)
        }
    } finally {
        Files.deleteIfExists(temp)
    }
}

class Chrome: CliktCommand(name = "chrome") {
    override fun help(context: Context) = "Manage chrome installation"

    override fun run() {}
}

class InstallChrome : CliktCommand(name = "install") {
    override fun help(context: Context) = "Install chrome"

    private val withDeps by option("--with-deps", help = "Install Chromium system libraries (may require administrator privileges)").flag()

    override fun run() {
        CLI.main(buildList {
            add("install")
            if (withDeps) add("--with-deps")
            add("chromium")
        }.toTypedArray())
    }
}

class UninstallChrome : CliktCommand(name = "uninstall") {
    override fun help(context: Context) = "Uninstall chrome"

    override fun run() {
        CLI.main(arrayOf("uninstall"))
    }
}
