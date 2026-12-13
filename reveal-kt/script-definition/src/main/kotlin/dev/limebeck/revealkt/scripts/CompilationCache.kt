package dev.limebeck.revealkt.scripts

import dev.limebeck.revealkt.scripts.tools.Directories
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.security.MessageDigest
import kotlin.script.experimental.api.ScriptCompilationConfiguration
import kotlin.script.experimental.api.SourceCode
import kotlin.script.experimental.api.dependencies
import kotlin.script.experimental.jvm.JvmDependency


const val COMPILED_SCRIPTS_CACHE_DIR_ENV_VAR = "KOTLIN_REVEAL_KT_COMPILED_SCRIPTS_CACHE_DIR"
const val COMPILED_SCRIPTS_CACHE_DIR_PROPERTY = "kotlin.reveal.kt.compiled.scripts.cache.dir"
const val COMPILED_SCRIPTS_CACHE_VERSION = 3

internal fun findCacheBaseDir(): File? {
    val cacheExtSetting = System.getProperty(COMPILED_SCRIPTS_CACHE_DIR_PROPERTY)
        ?: System.getenv(COMPILED_SCRIPTS_CACHE_DIR_ENV_VAR)
    return when {
        cacheExtSetting == null -> Directories(System.getProperties(), System.getenv()).cache
            ?.takeIf { it.exists() && it.isDirectory }
            ?.let { File(it, "reveal.kt.compiled.cache").apply { mkdir() } }

        cacheExtSetting.isBlank() -> null
        else -> File(cacheExtSetting)
    }?.takeIf { it.exists() && it.isDirectory }
}

internal fun compiledScriptUniqueName(
    script: SourceCode,
    scriptCompilationConfiguration: ScriptCompilationConfiguration
): String {
    val digestWrapper = MessageDigest.getInstance("SHA-256")

    fun addToDigest(chunk: String) = with(digestWrapper) {
        val chunkBytes = chunk.toByteArray()
        update(chunkBytes.size.toByteArray())
        update(chunkBytes)
    }

    digestWrapper.update(COMPILED_SCRIPTS_CACHE_VERSION.toByteArray())
    // Kotlin embeds the source name in stack frames and derives the script class name from it.
    addToDigest(script.name.orEmpty())
    addToDigest(script.text)
    scriptCompilationConfiguration.notTransientData.entries
        .sortedBy { it.key.name }
        .forEach {
            addToDigest(it.key.name)
            addToDigest(it.value.toString())
        }
    scriptCompilationConfiguration[ScriptCompilationConfiguration.dependencies].orEmpty()
        .filterIsInstance<JvmDependency>()
        .flatMap { it.classpath }
        .flatMap { it.contentFiles() }
        .forEach { file ->
            addToDigest(file.path)
            addToDigest(if (file.isFile) file.contentHash() else "missing")
        }
    return digestWrapper.digest().toHexString() + ".jar"
}

// The standalone CLI contains the compiler and browser binaries. Avoid hashing that entire
// archive on every preview edit. A replacement changes the inode or the OS change time even
// when the size and modification time are preserved. Other dependencies are always hashed.
private val hostArchive by lazy {
    RevealKtScript::class.java.protectionDomain.codeSource?.location
        ?.takeIf { it.protocol == "file" }?.let { File(it.toURI()) }?.takeIf { it.isFile }
}
private var hostDigest: Pair<Map<String, Any>, String>? = null

private fun File.contentHash(): String {
    if (this != hostArchive) return sha256()
    val stamp = try {
        Files.readAttributes(toPath(), "unix:dev,ino,ctime,size,lastModifiedTime")
    } catch (_: UnsupportedOperationException) {
        return sha256()
    }
    return synchronized(RevealKtScript::class.java) {
        hostDigest?.takeIf { it.first == stamp }?.second ?: sha256().also { hostDigest = stamp to it }
    }
}

private fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    inputStream().use { stream ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().toHexString()
}

private fun File.contentFiles(): List<File> =
    if (isDirectory) walk().filter { it.isFile }.sortedBy { it.path }.toList() else listOf(this)

private fun ByteArray.toHexString(): String = joinToString("", transform = { "%02x".format(it) })

private fun Int.toByteArray() = ByteBuffer.allocate(Int.SIZE_BYTES).also { it.putInt(this) }.array()
