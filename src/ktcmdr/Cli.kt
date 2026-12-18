package ktcmdr

import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

import java.nio.file.Path
import kotlin.io.path.*

/** Wrong arguments: printed with the usage, exit code 2. */
class UsageError(message: String) : Exception(message)

private class DocumentErrors(val messages: List<String>) : Exception()

const val USAGE = """usage:
  ktcmdr list   [path…] [sample…]      list samples
  ktcmdr run    [-q] [path…] [sample…] build and run samples
  ktcmdr check  [-q] [path…] [sample…] run samples and compare recorded outputs
  ktcmdr update [-q] [path…] [sample…] rewrite recorded outputs from real runs
  ktcmdr show   [path…] [sample…]      print samples' files
  ktcmdr export [path…] [sample…] <dir> write one sample as a standalone project
options of run, check and update:
  -q          quiet: leave out each sample's code and the full build log
  --jobs=N    run N samples at once (default: CPU cores / 2)"""

/**
 * The command line: runs [args] with paths resolved against [cwd], results on [out], errors on [err].
 * Returns the exit code: 0 passed, 1 a sample failed, 2 usage or document error.
 */
fun cli(
    args: List<String>,
    out: Appendable,
    err: Appendable,
    cwd: Path,
    color: Boolean,
    timings: Boolean,
    progress: (String) -> Unit = {},
    addWrapper: (Path) -> String? = ::addToolchainWrapper,
): Int {
    val renderer = Renderer(out, color, timings)
    return try {
        val command = args.firstOrNull() ?: throw UsageError("missing command")
        val rest = args.drop(1)
        when (command) {
            "list" -> list(parseArgs(rest, cwd, runOptions = false), renderer)
            "run", "check", "update" -> execute(command, parseArgs(rest, cwd, runOptions = true), renderer, progress)
            "show" -> show(parseArgs(rest, cwd, runOptions = false), renderer)
            "export" -> export(rest, cwd, out, err, addWrapper)
            "help", "-h", "--help" -> 0.also { out.append(USAGE).append('\n') }
            else -> throw UsageError("unknown command '$command'")
        }
    } catch (e: UsageError) {
        err.append("error: ${e.message}\n$USAGE\n")
        2
    } catch (e: DocumentErrors) {
        e.messages.forEach { err.append("error: $it\n") }
        2
    } catch (e: ToolchainMissing) {
        err.append("error: ${e.message} (is the Kotlin toolchain's `kotlin` command on PATH?)\n")
        2
    } catch (e: java.io.IOException) {
        err.append("error: ${e::class.simpleName}: ${e.message}\n")
        2
    }
}

// ---- arguments and documents

private class Args(val verbose: Boolean, val jobs: Int, val docs: List<Path>, val selectors: List<String>, val cwd: Path)

private fun parseArgs(rest: List<String>, cwd: Path, runOptions: Boolean): Args {
    var verbose = true
    var jobs = maxOf(1, Runtime.getRuntime().availableProcessors() / 2)
    val paths = mutableListOf<Path>()
    val selectors = mutableListOf<String>()
    for (arg in rest) {
        val path = cwd.resolve(arg)
        when {
            arg == "-q" || arg == "--quiet" -> if (runOptions) verbose = false else throw UsageError("unknown option '$arg'")
            arg.startsWith("--jobs=") -> {
                if (!runOptions) throw UsageError("unknown option '$arg'")
                val value = arg.removePrefix("--jobs=")
                jobs = value.toIntOrNull()?.takeIf { it > 0 } ?: throw UsageError("--jobs needs a number above 0, not '$value'")
            }
            arg.startsWith("-") -> throw UsageError("unknown option '$arg'")
            arg.endsWith(".kt.md") -> if (path.isRegularFile()) paths.add(path) else throw UsageError("$arg: no such file")
            path.isDirectory() -> paths.add(path)
            else -> selectors += arg
        }
    }
    val roots = paths.ifEmpty { listOf(cwd) }
    val docs = findDocuments(roots)
    if (docs.isEmpty()) throw UsageError("no .kt.md documents found in ${roots.joinToString { display(it, cwd).ifEmpty { "." } }}")
    return Args(verbose, jobs, docs, selectors, cwd)
}

/**
 * The `.kt.md` documents in [paths]: files as given, directories searched below, skipping `build/`, dot-directories
 * and whatever the `.ktcmdrignore` files met on the way exclude. Paths given here are never ignored themselves.
 */
fun findDocuments(paths: List<Path>): List<Path> {
    val found = mutableListOf<Path>()
    fun walk(dir: Path, inherited: List<IgnoreRule>) {
        val rules = inherited + ignoreRules(dir)
        for (entry in dir.listDirectoryEntries().sortedBy { it.name }) {
            if (rules.any { it.matches(entry) }) continue
            when {
                entry.isDirectory() -> if (entry.name != "build" && !entry.name.startsWith(".")) walk(entry, rules)
                entry.name.endsWith(".kt.md") -> found.add(entry)
            }
        }
    }
    for (path in paths) if (path.isDirectory()) walk(path, emptyList()) else found.add(path)
    return found.map { it.normalize() }.distinct().sortedBy { it.invariantSeparatorsPathString }
}

/**
 * A `.ktcmdrignore` line, a subset of `.gitignore`: with a `/` inside, a path relative to the file's [base] directory;
 * without, a name at any depth below it. `*` matches within one path segment; a trailing `/` matches directories only.
 */
private class IgnoreRule(private val base: Path, pattern: String) {
    private val segments = pattern.trimEnd('/').trimStart('/').split('/').map { segment ->
        Regex(segment.split('*').joinToString("[^/]*") { Regex.escape(it) })
    }
    private val anywhere = segments.size == 1 && !pattern.trimEnd('/').contains('/')
    private val directoriesOnly = pattern.endsWith("/")

    fun matches(entry: Path): Boolean {
        if (directoriesOnly && !entry.isDirectory()) return false
        val relative = base.relativize(entry).invariantSeparatorsPathString.split('/')
        return if (anywhere) segments.single().matches(relative.last())
        else relative.size == segments.size && relative.zip(segments).all { (part, regex) -> regex.matches(part) }
    }
}

private fun ignoreRules(dir: Path): List<IgnoreRule> {
    val file = dir / ".ktcmdrignore"
    if (!file.isRegularFile()) return emptyList()
    return file.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.map { IgnoreRule(dir, it) }
}

private fun display(path: Path, cwd: Path): String {
    val abs = path.toAbsolutePath().normalize()
    val base = cwd.toAbsolutePath().normalize()
    return if (abs.startsWith(base)) base.relativize(abs).invariantSeparatorsPathString else abs.invariantSeparatorsPathString
}

/** A validated document: its samples with their files and app modules, and its recorded outputs. */
private class Loaded(val path: Path, val display: String) {
    val text = path.readText()
    val doc = parseDocument(text)
    val leaves = leaves(doc)
    val files = leaves.associateWith(::leafFiles)
    val apps = leaves.associateWith(::appModules)
    val recorded = recordedOutputs(doc, leaves, apps)
    val projectDir: Path = path.toAbsolutePath().parent / ".ktcmdr" / projectDirName(path.name)

    /** The sample's project directory as shown, for locations that aren't in the document. */
    fun projectPath(leaf: Leaf): String {
        val parent = display.substringBeforeLast('/', "")
        return (if (parent.isEmpty()) "" else "$parent/") + ".ktcmdr/${projectDir.name}/${leaf.dirName}"
    }
}

/**
 * How a sample is shown: its files and every `doc:line`, with document lines passed through [shift]. `update` shifts
 * them to where they'll be once the document is rewritten; [at] shifts at call time, so it sees later replacements.
 */
private class View(val d: Loaded, val leaf: Leaf, private val shift: (Int) -> Int) {
    val files = d.files.getValue(leaf).mapValues { (_, file) -> GenFile(file.text, file.origins.map { it?.copy(line = shift(it.line)) }) }
    val location = at(leaf.line)
    val locator = (d.projectDir / leaf.dirName).let { dir ->
        Locator(d.display, d.projectPath(leaf), files, listOfNotNull(dir.toString(), runCatching { dir.toRealPath().toString() }.getOrNull()))
    }

    /** `doc:line` of document [line] (shifted), [plus] lines further. */
    fun at(line: Int, plus: Int = 0) = "${d.display}:${shift(line) + plus}"
}

/** Loads every document; document errors are collected and reported together. */
private fun loadAll(docs: List<Path>, cwd: Path): List<Loaded> {
    val errors = mutableListOf<String>()
    val loaded = docs.mapNotNull { path ->
        val shown = display(path, cwd)
        try {
            Loaded(path, shown)
        } catch (e: DocumentError) {
            null.also { errors += "$shown:${e.line}: ${e.reason}" }
        }
    }
    if (errors.isNotEmpty()) throw DocumentErrors(errors)
    return loaded
}

private fun Args.selected(loaded: List<Loaded>): Map<Loaded, List<Leaf>> {
    fun matches(leaf: Leaf, s: String) = leaf.dirName == s || leaf.dirName.startsWith("$s.")
    selectors.firstOrNull { s -> loaded.none { d -> d.leaves.any { matches(it, s) } } }?.let {
        throw UsageError("no sample matches '$it'")
    }
    return loaded.associateWith { d -> d.leaves.filter { leaf -> selectors.isEmpty() || selectors.any { matches(leaf, it) } } }
}

// ---- commands

private fun list(args: Args, renderer: Renderer): Int {
    val loaded = loadAll(args.docs, args.cwd)
    val selected = args.selected(loaded).filterValues { it.isNotEmpty() }
    for ((i, entry) in selected.entries.withIndex()) {
        val (d, leaves) = entry
        renderer.document(d.display, first = i == 0, several = selected.size > 1)
        val rows = leaves.map { leaf ->
            val outputs = d.recorded.filter { it.leaf == leaf }.map { "${d.display}:${it.block.line + 1}" }
            listOf(leaf.dirName, "${d.display}:${leaf.line}", outputs.joinToString(", "))
        }
        renderer.table(listOf(listOf("SAMPLE", "LOCATION", "OUTPUT")) + rows)
    }
    return 0
}

private fun show(args: Args, renderer: Renderer): Int {
    val selected = args.selected(loadAll(args.docs, args.cwd)).filterValues { it.isNotEmpty() }
    for ((i, entry) in selected.entries.withIndex()) {
        val (d, leaves) = entry
        renderer.document(d.display, first = i == 0, several = selected.size > 1)
        for (leaf in leaves) {
            renderer.header(leaf.dirName, "${d.display}:${leaf.line}")
            renderer.files(d.files.getValue(leaf), d.display)
            renderer.footer(d.display)
        }
    }
    return 0
}

/** The one sample [rest] (paths and samples, then the target directory) selects, and that target. */
private fun oneSample(rest: List<String>, cwd: Path): Triple<Loaded, Leaf, String> {
    val target = rest.lastOrNull()?.takeUnless { it.startsWith("-") || it.endsWith(".kt.md") }
        ?: throw UsageError("export needs a target directory: ktcmdr export [path…] [sample…] <dir>")
    val args = parseArgs(rest.dropLast(1), cwd, runOptions = false)
    val selected = args.selected(loadAll(args.docs, args.cwd)).flatMap { (d, leaves) -> leaves.map { d to it } }
    val (d, leaf) = selected.singleOrNull() ?: throw UsageError(
        if (selected.isEmpty()) "no sample to export"
        else "${selected.size} samples match, export writes one: " +
            selected.joinToString { (d, leaf) -> "${leaf.dirName} (${d.display}:${leaf.line})" },
    )
    return Triple(d, leaf, target)
}

private fun export(rest: List<String>, cwd: Path, out: Appendable, err: Appendable, addWrapper: (Path) -> String?): Int {
    val (d, leaf, shown) = oneSample(rest, cwd)
    val target = cwd.resolve(shown)
    if (target.exists() && (!target.isDirectory() || target.listDirectoryEntries().isNotEmpty())) {
        throw UsageError("$shown: exists and is not an empty directory")
    }
    val files = d.files.getValue(leaf)
    writeProject(target, files.mapValues { it.value.text })
    out.append("wrote $shown: ${files.keys.joinToString()}\n")
    addWrapper(target)?.let { problem ->
        err.append("warning: couldn't add the toolchain's wrapper scripts ($problem); run `kotlin update --create` in $shown\n")
    }
    return 0
}

/** Adds the toolchain's wrapper scripts to [dir], pinned to the running toolchain's version; returns a problem or null. */
fun addToolchainWrapper(dir: Path): String? {
    val (versionExit, versionLines) = runKotlin(dir, listOf("--version"))
    val version = versionLines.firstNotNullOfOrNull(::toolchainVersion)
        ?: return "can't tell the toolchain version (exit $versionExit)"
    val (code, lines) = runKotlin(dir, listOf("update", "--create", "--target-dir=$dir", "--target-version=$version"))
    return if (code == 0) null else lines.lastOrNull { it.isNotBlank() } ?: "exit code $code"
}

/** `Kotlin Toolchain version 0.15.0 (cfb9126, 2026-12-09)` → `0.15.0`. */
fun toolchainVersion(line: String): String? = Regex("""Kotlin Toolchain version (\S+)""").find(line)?.groupValues?.get(1)

private fun execute(command: String, args: Args, renderer: Renderer, show: (String) -> Unit): Int {
    val loaded = loadAll(args.docs, args.cwd)
    val started = System.nanoTime()
    val work = args.selected(loaded)
        .map { (d, leaves) -> d to if (command == "update") leaves.filter { leaf -> d.recorded.any { it.leaf == leaf } } else leaves }
        .filter { it.second.isNotEmpty() }
    work.forEach { (d, _) -> writeProject(d.projectDir, projectFiles(d.files)) } // every sample, so unselected ones keep their caches
    var passed = 0
    var failed = 0
    var updated = 0
    var upToDate = 0
    val progress = Progress(show)
    val pool = Executors.newFixedThreadPool(args.jobs)
    try {
        val runs = work.map { (d, leaves) ->
            leaves.map { leaf ->
                val key = d.display to leaf.dirName
                progress.queued(key)
                pool.submit(Callable {
                    val start = System.nanoTime()
                    try {
                        runSample(d.projectDir / leaf.dirName, d.apps.getValue(leaf), "project.yaml" in d.files.getValue(leaf)) { progress.update(key, leaf.dirName, it) } to
                            (System.nanoTime() - start) / 1e9
                    } finally {
                        progress.done(key)
                    }
                })
            }
        }
        for ((i, entry) in work.withIndex()) {
            val (d, leaves) = entry
            renderer.document(d.display, first = i == 0, several = work.size > 1)
            val replacements = mutableMapOf<Part.Output, List<String>>()
            for ((j, leaf) in leaves.withIndex()) {
                val view = View(d, leaf) { line -> if (command == "update") lineAfterRewrite(line, replacements) else line }
                renderer.header(leaf.dirName, view.location)
                if (args.verbose) renderer.files(view.files.filterKeys { it.endsWith(".kt") }, d.display)
                progress.follow(d.display to leaf.dirName)
                val (run, seconds) = try {
                    runs[i][j].get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                } finally {
                    progress.pause()
                }
                val report = if (command == "update") updateReport(view, run, args.verbose, replacements) else checkReport(view, run, args.verbose, command == "check")
                renderer.result(report.copy(seconds = seconds))
                when {
                    !report.ok -> failed++
                    command != "update" -> passed++
                    report.status == UP_TO_DATE -> upToDate++
                    else -> updated++
                }
            }
            if (replacements.isNotEmpty()) {
                writeDocument(d.path, d.text, rewriteOutputs(d.text, replacements))?.let { problem ->
                    renderer.failure("${d.display}  not written: $problem")
                    failed++
                }
            }
        }
    } finally {
        pool.shutdownNow()
        progress.pause()
    }
    val seconds = (System.nanoTime() - started) / 1e9
    if (work.size > 1) renderer.blank() // the summary covers all documents, so it stands apart like they do
    renderer.summary(
        when {
            command == "update" -> "$updated updated, $upToDate up to date, $failed failed"
            failed > 0 -> "$failed failed, $passed passed"
            else -> "$passed passed"
        },
        seconds,
    )
    return if (failed > 0) 1 else 0
}

private const val UP_TO_DATE = "up to date"

/** Reports a sample's build failure, or null if it built. */
private fun buildFailure(v: View, run: SampleRun, verbose: Boolean): SampleReport? {
    if (run.buildExit == 0) return null
    val log = if (verbose) withoutSummary(mappedLog(run.buildLog, v.locator)).dropLastWhile { it.isBlank() } else buildErrors(run.buildLog, v.locator)
    return report(v, ok = false, status = "build failed", body = log.map { Line(it) }, title = "build")
}

private fun report(v: View, ok: Boolean, status: String, body: List<Line>, title: String = "output") =
    SampleReport(v.leaf.dirName, ok, status, body, title, v.files.filterKeys { it.endsWith(".kt") }, 0.0, v.location)

/** [references]: stack frames in the shown output get ` → doc:line` (not in `update`, which shows what it records). */
private fun checkReport(v: View, run: SampleRun, verbose: Boolean, compare: Boolean, references: Boolean = true): SampleReport {
    buildFailure(v, run, verbose)?.let { return it }
    val parts = run.apps.size > 1
    val shown = { line: String, module: String -> if (references) frameReference(line, v.locator, module) else line }
    val problems = mutableListOf<String>()
    var failedApps = 0
    val body = mutableListOf<Line>()
    var title = "output"
    for (app in run.apps) {
        val actual = normalize(app.output)
        val block = v.d.recorded.firstOrNull { it.leaf == v.leaf && it.module == app.module }?.block
        val recorded = block?.takeIf { compare }
        // where this app's output is recorded: the block's first content line (after `update`'s rewrite of earlier blocks)
        val place = block?.let { v.at(it.line, plus = 1) }
        val differs = recorded != null && recorded.expected != actual
        val own = listOfNotNull(
            "exit code ${app.exitCode}".takeIf { app.exitCode != 0 },
            "output differs".takeIf { differs },
        )
        if (own.isNotEmpty()) failedApps++
        if (parts) {
            body += Line(listOfNotNull(app.module, place).joinToString(" · "), Line.Kind.MARKER, Verdict(own.isEmpty(), own.joinToString(", ")))
        } else {
            if (place != null) title = "output · $place"
            problems += own
        }
        if (differs) {
            body += lineDiff(recorded.expected, actual).map { line ->
                val kind = when (line[0]) {
                    '-' -> Line.Kind.REMOVED
                    '+' -> Line.Kind.ADDED
                    else -> Line.Kind.PLAIN
                }
                Line(if (kind == Line.Kind.REMOVED) line else shown(line, app.module), kind)
            }
        } else {
            body += actual.map { Line(shown(it, app.module)) }
        }
    }
    if (parts && failedApps > 0) problems += "$failedApps of ${run.apps.size} apps failed"
    return report(v, problems.isEmpty(), problems.joinToString(", "), body, title)
}

private fun updateReport(v: View, run: SampleRun, verbose: Boolean, replacements: MutableMap<Part.Output, List<String>>): SampleReport {
    val failed = buildFailure(v, run, verbose) ?: checkReport(v, run, verbose, compare = false, references = false)
    if (!failed.ok) return failed
    val outputs = run.apps.associate { it.module to normalize(it.output) }
    val recorded = v.d.recorded.filter { it.leaf == v.leaf }
    recorded.firstOrNull { closesFence(it.block, outputs.getValue(it.module)) }?.let {
        val app = if (run.apps.size > 1) "${it.module}: " else ""
        return report(v, ok = false, status = "${app}output contains its fence: use a longer fence", body = failed.body, title = failed.bodyTitle)
    }
    val changed = recorded.filter { it.block.expected != outputs.getValue(it.module) }
    changed.forEach { replacements[it.block] = outputs.getValue(it.module) }
    // rebuilt now that this sample's replacements are recorded: markers of its later output blocks shift with them
    val shown = checkReport(v, run, verbose, compare = false, references = false)
    return report(v, ok = true, status = if (changed.isEmpty()) UP_TO_DATE else "updated", body = shown.body, title = shown.bodyTitle)
}
