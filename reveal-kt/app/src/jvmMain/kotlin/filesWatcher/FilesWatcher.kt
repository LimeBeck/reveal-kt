package dev.limebeck.application.filesWatcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.Closeable
import java.io.IOException
import java.nio.file.*
import java.nio.file.StandardWatchEventKinds.*
import java.nio.file.attribute.BasicFileAttributes
import java.time.Instant
import java.util.concurrent.TimeUnit.MILLISECONDS
import kotlin.io.path.isDirectory

val logger = LoggerFactory.getLogger("FilesWatcher")

data class UpdatedFile(
    val path: String,
    val type: WatchEvent.Kind<out Any>,
    val updateTime: Instant
)

/** One service per preview. Only assets are recursive, source files share parent registrations. */
internal class PreviewWatcher(private val assets: Path) : Closeable {
    private val service = assets.fileSystem.newWatchService()
    private val keys = mutableMapOf<Path, WatchKey>()
    private var files = emptySet<Path>()
    private var registrationsComplete = false

    internal val directories: Set<Path> get() = synchronized(this) { keys.keys.toSet() }

    @Synchronized
    fun update(files: Set<Path>) {
        // Most edits change file content only. Directory creation and invalidation are
        // handled by listen(), so these edits need no further walk of the asset tree.
        if (registrationsComplete && this.files == files) return
        this.files = files
        refresh()
    }

    @Synchronized
    private fun refresh() {
        registrationsComplete = true
        val wanted = mutableSetOf<Path>()
        fun watch(dir: Path) {
            if (!wanted.add(dir) || keys[dir]?.isValid == true) return
            try {
                keys[dir] = dir.register(service, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY)
            } catch (error: IOException) {
                registrationsComplete = false
                logger.warn("Cannot watch {}: {}", dir, error.message)
            }
        }

        // If a parent is missing, advance the watch as its ancestors appear.
        for (file in files + setOf(assets)) {
            generateSequence(file.parent) { it.parent }.firstOrNull { it.isDirectory() }?.let(::watch)
        }
        if (assets.isDirectory()) {
            Files.walkFileTree(assets, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    watch(dir)
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException): FileVisitResult {
                    registrationsComplete = false
                    if (exc !is NoSuchFileException) logger.warn("Cannot watch {}: {}", file, exc.message)
                    return FileVisitResult.CONTINUE
                }
            })
        }
        keys.entries.removeIf { (dir, key) ->
            if (dir in wanted && key.isValid) false else {
                key.cancel()
                true
            }
        }
    }

    suspend fun listen(block: suspend (List<UpdatedFile>) -> Unit) = withContext(Dispatchers.IO) {
        while (currentCoroutineContext().isActive) {
            val key = service.poll(100, MILLISECONDS) ?: continue
            val directory = key.watchable() as Path
            val events = key.pollEvents().map { event ->
                val changed = (event.context() as? Path)?.let { directory.resolve(it).normalize() } ?: directory
                UpdatedFile(changed.toString(), event.kind(), Instant.now())
            }
            if (!key.reset()) {
                refresh()
                block(events + UpdatedFile(directory.toString(), ENTRY_DELETE, Instant.now()))
                continue
            }
            if (events.any { it.type == OVERFLOW || (it.type == ENTRY_CREATE && Path.of(it.path).isDirectory()) }) {
                refresh()
            }
            block(events)
        }
    }

    override fun close() = service.close()
}

suspend fun watchFilesRecursive(path: Path, block: suspend (events: List<UpdatedFile>) -> Unit) {
    val root = path.toAbsolutePath().normalize()
    PreviewWatcher(root).use { watcher ->
        watcher.update(emptySet())
        watcher.listen { batch ->
            val changes = batch.filter { it.type == OVERFLOW || Path.of(it.path).startsWith(root) }
            if (changes.isNotEmpty()) block(changes)
        }
    }
}
