package dev.limebeck.revealkt.scripts

import dev.limebeck.revealkt.dsl.RevealKtBuilder
import dev.limebeck.revealkt.dsl.AssetLoader
import java.io.File
import java.util.concurrent.CancellationException
import kotlin.script.experimental.api.*
import kotlin.script.experimental.host.toScriptSource
import kotlin.script.experimental.jvmhost.BasicJvmScriptingHost
import kotlin.script.experimental.jvmhost.createJvmCompilationConfigurationFromTemplate
import kotlin.script.experimental.jvmhost.createJvmEvaluationConfigurationFromTemplate

class RevealKtScriptLoader {
    private val scriptingHost = BasicJvmScriptingHost()

    /**
     * @param assetsDir directory that `loadAsset` reads from; it must match the directory served as `assets/`
     */
    fun loadScript(
        scriptFile: File,
        assetsDir: File = scriptFile.absoluteFile.normalize().parentFile.resolve("assets"),
    ): LoadResult {
        val normalizedScript = scriptFile.absoluteFile.normalize()
        val assetLoader = AssetLoader(assetsDir.absoluteFile.normalize().path, normalizedScript.parentFile.path)
        fun dependencies() = assetLoader.loadedFiles.map { it.toFile() }.toSet()
        val result = try {
            scriptingHost.evalFile(normalizedScript, assetLoader)
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            return failure(normalizedScript, error).copy(dependencies = dependencies())
        }
        val evaluationError = result.valueOrNull()?.returnValue as? ResultValue.Error
        if (evaluationError != null) {
            return failure(normalizedScript, evaluationError.error, result.reports).copy(dependencies = dependencies())
        }

        val implicitReceivers = result.valueOrNull()
            ?.configuration
            ?.get(ScriptEvaluationConfiguration.implicitReceivers)

        val builder = implicitReceivers?.filterIsInstance<RevealKtBuilder>()?.firstOrNull()

        return if (builder == null) {
            LoadResult.Error(result.reports, dependencies())
        } else {
            LoadResult.Success(builder, dependencies())
        }
    }

    private fun failure(script: File, error: Throwable, reports: List<ScriptDiagnostic> = emptyList()): LoadResult.Error {
        val causes = generateSequence(error) { it.cause }.take(20).toList()
        val cause = causes.last()
        val frame = causes.asReversed().asSequence().flatMap { it.stackTrace.asSequence() }
            .firstOrNull { it.fileName == script.name && it.lineNumber > 0 }
        return LoadResult.Error(reports + ScriptDiagnostic(
            code = ScriptDiagnostic.unspecifiedError,
            message = cause.toString(),
            severity = ScriptDiagnostic.Severity.ERROR,
            sourcePath = script.path,
            location = frame?.let { SourceCode.Location(SourceCode.Position(it.lineNumber, 1)) },
            exception = cause
        ))
    }

    sealed interface LoadResult {
        /** Includes failed reads so that creating a missing file can recover the preview. */
        val dependencies: Set<File>

        data class Success @JvmOverloads constructor(
            val value: RevealKtBuilder,
            override val dependencies: Set<File> = emptySet(),
        ) : LoadResult {
            @Deprecated("Binary compatibility with 1.2", level = DeprecationLevel.HIDDEN)
            fun copy(value: RevealKtBuilder = this.value) = Success(value, dependencies)
        }

        data class Error @JvmOverloads constructor(
            val diagnostic: List<ScriptDiagnostic>,
            override val dependencies: Set<File> = emptySet(),
        ) : LoadResult {
            @Deprecated("Binary compatibility with 1.3", level = DeprecationLevel.HIDDEN)
            fun copy(diagnostic: List<ScriptDiagnostic> = this.diagnostic) = Error(diagnostic, dependencies)
        }
    }

    private fun BasicJvmScriptingHost.evalFile(scriptFile: File, assetLoader: AssetLoader): ResultWithDiagnostics<EvaluationResult> {
        val compilationConfiguration = createJvmCompilationConfigurationFromTemplate<RevealKtScript> { }
        val evaluationConfiguration = createJvmEvaluationConfigurationFromTemplate<RevealKtScript> {
            implicitReceivers(RevealKtBuilder(), assetLoader)
        }
        return eval(
            script = scriptFile.toScriptSource(),
            compilationConfiguration = compilationConfiguration,
            evaluationConfiguration = evaluationConfiguration
        )
    }
}
