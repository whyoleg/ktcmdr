package ktcmdr

/** A problem in how the document is written at [line] (reported before anything is built), shown `doc:line: reason`. */
class DocumentError(val line: Int, val reason: String) : Exception("line $line: $reason")

/**
 * A runnable sample: a leaf namespace with the blocks it sees (root's, its ancestors' and its own, in document order).
 * It runs right after [after], the last of those blocks.
 */
data class Leaf(val namespace: String, val blocks: List<Part.Code>, val after: Part.Code) {
    val dirName: String get() = namespace.ifEmpty { "_root" }
}

private val SEGMENT = Regex("[A-Za-z_][A-Za-z0-9_]*")
private val NAME = Regex("[A-Za-z0-9_-]+")
private val RESERVED_MODULES = setOf("build") // the toolchain's output folder in each generated project

/** The document's samples, in the order they run. With no `namespace=` anywhere, the whole document is one sample. */
fun leaves(doc: Document): List<Leaf> {
    val blocks = doc.blocks
    val declared = LinkedHashSet<String>()
    if (blocks.isEmpty()) return emptyList()
    for (block in blocks) {
        block.module?.let { m ->
            if (!NAME.matches(m) || m in RESERVED_MODULES) throw DocumentError(block.line, "invalid module '$m'")
        }
        block.attrs["platform"]?.let { p ->
            if (!NAME.matches(p)) throw DocumentError(block.line, "invalid platform '$p'")
        }
        val ns = block.namespace
        if (ns.isEmpty()) continue
        if (!ns.split('.').all { SEGMENT.matches(it) }) throw DocumentError(block.line, "invalid namespace '$ns'")
        declared += ns
    }
    val all = declared.flatMap { ns -> ns.split('.').let { s -> s.indices.map { s.take(it + 1).joinToString(".") } } }.toSet()
    val leafNames = if (all.isEmpty()) listOf("") else declared.filter { ns -> all.none { it.startsWith("$ns.") } }
    return leafNames
        .map { leaf ->
            val visible = blocks.filter { b -> b.namespace.isEmpty() || leaf == b.namespace || leaf.startsWith(b.namespace + ".") }
            Leaf(leaf, visible, visible.last())
        }
        .sortedBy { leaf -> blocks.indexOfFirst { it === leaf.after } } // stable: same end keeps declaration order
}

/** Where a generated line comes from: its 1-based document [line], and the [indent] its columns are shifted by. */
data class Origin(val line: Int, val indent: Int)

/** A generated file: its [text] (ending in a newline) and, per line of it, the document line it came from, if any. */
data class GenFile(val text: String, val origins: List<Origin?>) {
    init {
        require(text.endsWith("\n") && text.count { it == '\n' } == origins.size) { "one origin per line" }
    }

    val lines: List<String> get() = text.removeSuffix("\n").split("\n")

    companion object {
        fun generated(text: String) = GenFile(text, List(text.count { it == '\n' }) { null })
    }
}

/** A block's lines with their origins: content line k of a block whose fence is on line L is document line L + 1 + k. */
private fun Part.Code.originLines(): List<Pair<String, Origin>> {
    return code.split("\n").mapIndexed { k, text -> text to Origin(line + 1 + k, indent) }
}

private fun genFile(lines: List<Pair<String, Origin?>>) =
    GenFile(lines.joinToString("") { it.first + "\n" }, lines.map { it.second })

/**
 * Each module of the sample and its `module.yaml`: the yaml blocks the sample sees for it, joined in document order
 * with a blank line between. With none, one module [DEFAULT_MODULE] with a generated `product: jvm/app`.
 */
fun moduleYamls(leaf: Leaf): Map<String, GenFile> {
    val blocks = leaf.blocks.filter { it.lang == Lang.YAML }.groupBy { it.module!! }
    if (blocks.isEmpty()) return mapOf(DEFAULT_MODULE to GenFile.generated("product: jvm/app\n"))
    return blocks.mapValues { (_, yamls) ->
        val parts = yamls.map { it.originLines().dropLastWhile { line -> line.first.isBlank() } }.filter { it.isNotEmpty() }
        genFile(parts.flatMapIndexed { i, lines -> (if (i > 0) listOf("" to null) else emptyList()) + lines }.ifEmpty { listOf("" to null) })
    }
}

/** The sample's app modules, by their names in the document, in document order (the order of its file sections). */
fun appModules(leaf: Leaf): List<String> = moduleYamls(leaf).filterValues { isApp(it.text) }.keys.toList()

/**
 * The sample's project: with one module, a single-module project (`module.yaml`, `src/…`); with several,
 * `project.yaml` and a directory per module. Kotlin blocks without a module go to the only one.
 */
fun leafFiles(leaf: Leaf): Map<String, GenFile> {
    val modules = moduleYamls(leaf)
    val sources = LinkedHashMap<Pair<String, String?>, MutableList<Part.Code>>()
    for (block in leaf.blocks.filter { it.lang == Lang.KOTLIN }) {
        val module = block.module
            ?: modules.keys.singleOrNull()
            ?: throw DocumentError(block.line, "sample has several modules (${modules.keys.sorted().joinToString()}): add module= to this block")
        if (module !in modules) throw DocumentError(block.line, "module '$module' is not defined for this sample")
        // every app product (jvm/app, macos/app, …) has one platform, and the toolchain doesn't compile src@<platform>
        // in such modules: code there would silently be left out
        if (block.platform != null && isApp(modules.getValue(module).text)) {
            throw DocumentError(block.line, "module '$module' is an app, and apps have a single platform: platform= is only for multiplatform library modules")
        }
        sources.getOrPut(module to block.platform) { mutableListOf() } += block
    }

    val single = modules.size == 1
    val prefix = { module: String -> if (single) "" else "$module/" }
    val files = LinkedHashMap<String, GenFile>()
    if (!single) files["project.yaml"] = GenFile.generated("modules:\n" + modules.keys.sorted().joinToString("") { "  - $it\n" })
    modules.forEach { (name, yaml) -> files["${prefix(name)}module.yaml"] = yaml }
    sources.forEach { (key, codes) ->
        val (module, platform) = key
        val dir = if (platform == null) "src" else "src@$platform"
        // app modules: `main.kt`, where the toolchain looks for `main`; other modules: names that don't clash on the JVM
        val name = when {
            isApp(modules.getValue(module).text) -> "main.kt"
            platform == null -> "$module.kt"
            else -> "$module.$platform.kt"
        }
        files["${prefix(module)}$dir/$name"] = kotlinFile(codes)
    }
    return files
}

/**
 * Concatenates blocks into one Kotlin file, one blank line between them; each block's leading `import` lines move to
 * the top, de-duplicated (first occurrence kept, with its origin).
 */
fun kotlinFile(blocks: List<Part.Code>): GenFile {
    val imports = LinkedHashMap<String, Origin>()
    val bodies = blocks.mapNotNull { block ->
        val lines = block.originLines()
        val head = lines.takeWhile { (text, _) -> text.isBlank() || text.trimStart().startsWith("import ") }
        head.filter { it.first.isNotBlank() }.forEach { (text, origin) -> imports.putIfAbsent(text.trim(), origin) }
        lines.drop(head.size).dropLastWhile { it.first.isBlank() }.ifEmpty { null }
    }
    val out = mutableListOf<Pair<String, Origin?>>()
    imports.forEach { (text, origin) -> out += text to origin }
    bodies.forEach { body ->
        if (out.isNotEmpty()) out += "" to null
        out += body
    }
    if (out.isEmpty()) out += "" to null
    return genFile(out)
}

// the toolchain's app types are `<platform>/app` (`jvm/app`, `macos/app`, …), possibly quoted
private val TYPE_APP = Regex("""\btype\s*:\s*["']?[A-Za-z0-9]+/app\b""")

/**
 * Whether a module definition is an application: a top-level `product: <platform>/app`, or a `product` mapping with
 * `type: <platform>/app` (inline or nested). A line-level check of the module definition, not a YAML parser.
 */
fun isApp(moduleYaml: String): Boolean {
    val lines = moduleYaml.lines()
    val at = lines.indexOfFirst { it.startsWith("product:") }
    if (at < 0) return false
    val value = lines[at].removePrefix("product:").substringBefore('#').trim()
    if (value.startsWith("{")) return TYPE_APP.containsMatchIn(value)
    if (value.isNotEmpty()) return value.trim('"', '\'').endsWith("/app")
    return lines.drop(at + 1)
        .takeWhile { it.isBlank() || it[0].isWhitespace() || it.startsWith("#") }
        .any { TYPE_APP.matches(it.substringBefore('#').trim()) }
}

/**
 * Where the sample is in the document: the first content line of its own first block (its namespace exactly or, for
 * the root sample, its first block). Locations point at content, not fences; document errors point at fences.
 */
val Leaf.line: Int get() = (blocks.firstOrNull { it.namespace == namespace } ?: blocks.first()).line + 1
