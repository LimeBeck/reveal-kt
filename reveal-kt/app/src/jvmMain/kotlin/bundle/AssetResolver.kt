package dev.limebeck.application.bundle

import com.github.ajalt.clikt.core.CliktError
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import kotlin.io.path.*

/** Only export files belonging to this asset tree, including when following links. */
internal class AssetResolver(assets: Path) {
    val root = assets.toAbsolutePath().normalize()
    private val realRoot by lazy { root.toRealPath() }

    fun resolve(path: Path): Path? {
        val normalized = path.normalize()
        if (!normalized.startsWith(root)) outsideRoot(path)
        if (!normalized.exists()) return null
        val real = normalized.toRealPath()
        if (!real.startsWith(realRoot)) outsideRoot(path)
        return real
    }

    private fun outsideRoot(path: Path): Nothing =
        throw CliktError("Cannot export $path outside the assets directory $root")

    @OptIn(ExperimentalPathApi::class)
    fun copyTo(destination: Path) {
        if (!root.exists()) return
        if (!root.isDirectory()) throw CliktError("Expected an assets directory: $root")
        root.copyToRecursively(destination, followLinks = true) { source, target ->
            val file = resolve(source) ?: throw CliktError("Missing asset: $source")
            if (target.isSymbolicLink()) throw CliktError("Cannot export to a symbolic link: $target")
            if (file.isDirectory()) {
                target.createDirectories()
            } else {
                Files.copy(file, target, REPLACE_EXISTING)
            }
            CopyActionResult.CONTINUE
        }
    }
}
