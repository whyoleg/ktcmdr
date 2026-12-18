package ktcmdr

import java.nio.file.Path
import kotlin.io.path.*

/** All generated files of a document: `<leaf dir>/<path>` → text, one toolchain project per leaf. Throws [DocumentError]. */
fun documentFiles(doc: Document): Map<String, String> {
    val leaves = leaves(doc)
    val files = leaves.associateWith(::leafFiles)
    recordedOutputs(doc, leaves, leaves.associateWith(::appModules)) // output blocks must be valid too
    return projectFiles(files)
}

/** Each leaf's files under its own directory: `<leaf dir>/<path>` → text. */
fun projectFiles(leafFiles: Map<Leaf, Map<String, GenFile>>): Map<String, String> =
    leafFiles.flatMap { (leaf, files) -> files.map { (path, file) -> "${leaf.dirName}/$path" to file.text } }.toMap()

/**
 * Makes [dir] hold exactly [files] (relative path → text): writes only files whose content changed and deletes the rest,
 * so the toolchain's caches stay valid. `build/` and `.kotlin/` directories are left alone, unless their parent goes.
 */
@OptIn(ExperimentalPathApi::class)
fun writeProject(dir: Path, files: Map<String, String>) {
    for ((relative, text) in files) {
        val path = dir / relative
        if (path.exists() && path.readText() == text) continue
        path.createParentDirectories()
        path.writeText(text)
    }
    if (!dir.exists()) return
    val keepDirs = files.keys.flatMap { rel -> rel.split('/').dropLast(1).runningReduce { a, b -> "$a/$b" } }.toSet()
    fun clean(current: Path, prefix: String) {
        for (entry in current.listDirectoryEntries()) {
            val rel = prefix + entry.name
            when {
                entry.isDirectory() && entry.name in setOf("build", ".kotlin") && prefix.isNotEmpty() -> Unit
                entry.isDirectory() && rel in keepDirs -> clean(entry, "$rel/")
                entry.isDirectory() -> entry.deleteRecursively()
                rel !in files -> entry.deleteExisting()
            }
        }
    }
    clean(dir, "")
}

/**
 * Writes [updated] over the document at [path] only if it still holds [original] (read when ktcmdr started), so edits
 * made while samples ran are never lost. Returns the problem, or null when written.
 */
fun writeDocument(path: Path, original: String, updated: String): String? = try {
    if (path.readText() != original) "changed while update was running: rerun update"
    else null.also { path.writeText(updated) }
} catch (e: java.io.IOException) {
    "${e::class.simpleName}: ${e.message}"
}

/**
 * The directory (under `.ktcmdr/`) of a document's projects: its file name, with every character other than
 * letters, digits, `.` and `-` written as `_` and its hex code, so different names never share a directory.
 */
fun projectDirName(fileName: String): String = buildString {
    for (c in fileName) if (c.isLetterOrDigit() && c.code < 128 || c == '.' || c == '-') append(c) else append("_").append(c.code.toString(16))
}
