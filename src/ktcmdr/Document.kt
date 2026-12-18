package ktcmdr

/** The module of a sample that names none, and what a bare `module` marker means. */
const val DEFAULT_MODULE = "app"

/** Languages of executable blocks: Kotlin code and the toolchain's module definitions. */
enum class Lang(val id: String) { KOTLIN("kotlin"), YAML("yaml") }

sealed interface Part {
    /**
     * An executable block; [attrs] are the info string's `key=value` words, [line] its 1-based opening fence line,
     * [indent] the fence's indentation (removed from the content lines, as in CommonMark).
     */
    data class Code(val lang: Lang, val code: String, val attrs: Map<String, String>, val line: Int, val indent: Int = 0) : Part {
        val namespace: String get() = attrs["namespace"] ?: ""
        /** The block's module; a bare `module` marker means [DEFAULT_MODULE]. */
        val module: String? get() = attrs["module"]?.ifEmpty { DEFAULT_MODULE }
        val platform: String? get() = attrs["platform"]
    }

    /**
     * A recorded output block (any fence but kotlin/yaml whose info string has `output` or `output=<sample>`).
     * [contentStart]..[contentEnd] (end exclusive) are its content lines as 0-based indexes into the document's lines,
     * so `update` can replace them; [indent], [fenceChar] and [fenceLength] describe its fence.
     */
    data class Output(
        val code: String,
        val attrs: Map<String, String>,
        val line: Int,
        val contentStart: Int,
        val contentEnd: Int,
        val indent: Int,
        val fenceChar: Char,
        val fenceLength: Int,
    ) : Part {
        val sample: String? get() = attrs["output"]?.ifEmpty { null }
        val module: String? get() = attrs["module"]?.ifEmpty { DEFAULT_MODULE }
    }
}

data class Document(val parts: List<Part>) {
    val blocks: List<Part.Code> get() = parts.filterIsInstance<Part.Code>()
    val outputs: List<Part.Output> get() = parts.filterIsInstance<Part.Output>()
}

// CommonMark fence: up to 3 spaces of indent, 3+ backticks or tildes, then an info string (first word = language)
private val OPEN = Regex("^ {0,3}(`{3,}|~{3,})\\s*(\\S*)(.*)$")

private class Fence(val char: Char, val length: Int, val indent: Int, val lang: Lang?, val attrs: Map<String, String>) {
    /** As in CommonMark, content lines lose up to the opening fence's indentation. */
    fun content(line: String): String = line.drop(minOf(indent, line.length - line.trimStart(' ').length))

    fun closedBy(line: String): Boolean {
        val t = line.trimEnd()
        if (t.length - t.trimStart(' ').length > 3) return false
        val run = t.trimStart(' ')
        return run.length >= length && run.all { it == char }
    }
}

private fun openFence(line: String): Fence? {
    val match = OPEN.matchEntire(line) ?: return null
    val (marks, info, rest) = match.destructured
    if (marks[0] == '`' && '`' in line.substringAfter(marks)) return null // backtick info strings can't contain backticks
    // `key=value` words; a bare word is a flag (`key` → "")
    // a fence without a language word may start right away with the output marker: ```output / ``` output=a.b
    val marker = info == "output" || info.startsWith("output=")
    val words = (if (marker) "$info $rest" else rest).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val attrs = words.associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val indent = line.length - line.trimStart(' ').length
    return Fence(marks[0], marks.length, indent, Lang.entries.firstOrNull { it.id == info }, attrs)
}

/** Finds a `.kt.md` document's kotlin/yaml blocks and output blocks; prose, other fences and front matter are skipped. */
fun parseDocument(text: String): Document {
    val lines = text.removePrefix("\uFEFF").lines()
    // optional front matter: free metadata, ignored for now
    val frontMatterEnd = if (lines.firstOrNull()?.trimEnd() == "---") lines.drop(1).indexOfFirst { it.trimEnd() == "---" } + 1 else 0

    val parts = mutableListOf<Part>()

    var i = if (frontMatterEnd > 0) frontMatterEnd + 1 else 0
    while (i < lines.size) {
        val fence = openFence(lines[i])
        if (fence == null) {
            i++
            continue
        }
        // an unclosed fence runs to the end of the document, as in CommonMark
        val close = (i + 1 until lines.size).firstOrNull { fence.closedBy(lines[it]) } ?: lines.size
        val content = lines.subList(i + 1, close).joinToString("\n", transform = fence::content)
        when {
            // yaml is toolchain config only with a `module` marker; otherwise it's prose, like any other fence
            fence.lang == Lang.YAML && "module" !in fence.attrs -> Unit
            fence.lang != null -> parts += Part.Code(fence.lang, content, fence.attrs, i + 1, fence.indent)
            "output" in fence.attrs ->
                parts += Part.Output(content, fence.attrs, i + 1, i + 1, close, fence.indent, fence.char, fence.length)
        }
        i = close + 1
    }
    return Document(parts)
}
