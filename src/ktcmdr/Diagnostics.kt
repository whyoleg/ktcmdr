package ktcmdr

/** A toolchain diagnostic; [path] (relative to the sample project) is null when the toolchain gave no location. */
data class Diagnostic(val severity: String, val message: String, val path: String?, val line: Int, val col: Int)

private val HEADER = Regex("""^\s*╭─ (ERROR|WARNING): (.*)$""")
private val ARROW = Regex("""→ (\S+):(\d+):(\d+)( \([^)]*\))?""")

/** The toolchain's boxed diagnostics: `╭─ ERROR: <message>`, usually followed by `│ → <path>:<line>:<col>`. */
fun diagnostics(log: List<String>): List<Diagnostic> = log.indices.mapNotNull { i ->
    val header = HEADER.matchEntire(log[i]) ?: return@mapNotNull null
    val (severity, message) = header.destructured
    val arrow = log.getOrNull(i + 1)?.let { ARROW.find(it) }
    if (arrow == null) Diagnostic(severity, message, null, 0, 0)
    else Diagnostic(severity, message, arrow.groupValues[1], arrow.groupValues[2].toInt(), arrow.groupValues[3].toInt())
}

/**
 * Maps locations in a sample project ([projectPath] as shown, holding [files]) back to document [docName]. The
 * toolchain sometimes names files by absolute path; [absoluteDirs] are the project's absolute directory as ktcmdr and
 * as the toolchain may spell it (symbolic links resolved).
 */
class Locator(val docName: String, val projectPath: String, val files: Map<String, GenFile>, absoluteDirs: List<String> = emptyList()) {
    // longest first, and never starting inside a longer path: /x/p must not match within /private/x/p
    private val absolute = absoluteDirs.distinct().sortedByDescending { it.length }
        .map { Regex("""(?<![\w./-])""" + Regex.escape("$it/") + """(\S+?):(\d+):(\d+)""") }

    fun locate(path: String, line: Int, col: Int): String {
        val origin = files[path]?.origins?.getOrNull(line - 1) ?: return "$projectPath/$path:$line:$col"
        return "$docName:${origin.line}:${col + origin.indent}"
    }

    /** [line] with every `<absolute project dir>/<path>:<line>:<col>` located. */
    fun locateAbsolute(line: String): String = absolute.fold(line) { text, regex ->
        regex.replace(text) { m -> locate(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt()) }
    }
}

/** A failed build for the default view: one line per error, located in the document when possible. */
fun buildErrors(log: List<String>, locator: Locator): List<String> {
    val errors = diagnostics(log).filter { it.severity == "ERROR" }
    if (errors.isNotEmpty()) {
        return errors.map { d -> if (d.path == null) d.message else "${locator.locate(d.path, d.line, d.col)}  ${d.message}" }
    }
    val errorLines = log.filter { it.startsWith("ERROR:") }
    // the toolchain's own errors, unboxed, above a summary that points at them
    if (errorLines.any { "refer to the errors above" in it }) return withoutSummary(mappedLog(log, locator)).filterNot { it.isBlank() }
    if (errorLines.isNotEmpty()) return errorLines
    return log.filterNot { it.isBlank() || isWrapperWarning(it) }
}

private val SUMMARY = Regex("""^ERROR: (Task '[^']+' failed: .*\(see above\)|failed to read Kotlin project model, refer to the errors above)$""")

/**
 * [log] without the toolchain's closing summary lines ("… (see above)", "refer to the errors above") and the blank
 * lines before them, when anything else is left: once the errors are shown, they add nothing.
 */
fun withoutSummary(log: List<String>): List<String> {
    val rest = log.filterNot { SUMMARY.matches(it) }.dropLastWhile { it.isBlank() }
    return if (rest.any { it.isNotBlank() }) rest else log
}

private val EXCERPT = Regex("""^( *)(\d+)( │.*)$""")

/**
 * A failed build for the verbose view: the whole log, every `→ path:line:col` pointing into the document, and the
 * line numbers of the code excerpt under it (`  3 │ code`) replaced by document lines where known.
 */
fun mappedLog(log: List<String>, locator: Locator): List<String> {
    var path: String? = null
    return log.filterNot(::isWrapperWarning).map { line ->
        val excerpt = EXCERPT.matchEntire(line)
        val origin = excerpt?.let { m -> path?.let { locator.files[it] }?.origins?.getOrNull(m.groupValues[2].toInt() - 1) }
        when {
            excerpt != null && origin != null -> {
                val (spaces, number, rest) = excerpt.destructured
                origin.line.toString().padStart(spaces.length + number.length) + rest
            }
            else -> locator.locateAbsolute(ARROW.replace(line) { m ->
                path = m.groupValues[1]
                "→ " + locator.locate(m.groupValues[1], m.groupValues[2].toInt(), m.groupValues[3].toInt())
            })
        }
    }
}

private val FRAME = Regex("""\(([^():/\\]+\.kt):(\d+)\)\s*$""")

/**
 * A line of app output for display: a stack frame ending in `(File.kt:N)` gets ` → doc:line` when exactly one
 * generated `.kt` file of the sample has that name (or, when several do, exactly one in [module], the app that printed
 * it) and its line N came from the document. Other lines are unchanged.
 */
fun frameReference(line: String, locator: Locator, module: String? = null): String {
    val match = FRAME.find(line) ?: return line
    val (name, number) = match.destructured
    val named = locator.files.filterKeys { it.substringAfterLast('/') == name }
    val file = (named.takeIf { it.size == 1 } ?: named.filterKeys { module != null && it.startsWith("$module/") }).values.singleOrNull()
        ?: return line
    val origin = file.origins.getOrNull(number.toInt() - 1) ?: return line
    return "$line → ${locator.docName}:${origin.line}"
}
