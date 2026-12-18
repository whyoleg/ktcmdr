package ktcmdr

/** A recorded output: the output block holding what [module] of sample [leaf] prints. */
data class Recorded(val leaf: Leaf, val module: String, val block: Part.Output)

/**
 * Attributes every output block of [doc] to a sample and an app module ([apps]: each leaf's app modules).
 * An unnamed block belongs to the sample whose last block is the nearest executable block before it.
 * Throws [DocumentError] for anything ambiguous or unknown.
 */
fun recordedOutputs(doc: Document, leaves: List<Leaf>, apps: Map<Leaf, List<String>>): List<Recorded> {
    val result = mutableListOf<Recorded>()
    var previous: Part.Code? = null
    for (part in doc.parts) {
        if (part is Part.Code) {
            previous = part
            continue
        }
        val block = part as Part.Output
        val leaf = when (val name = block.sample) {
            null -> {
                val ending = leaves.filter { previous != null && it.after === previous }
                when (ending.size) {
                    0 -> throw DocumentError(block.line, "output block doesn't follow a sample's last block: add output=<sample>")
                    1 -> ending.single()
                    else -> throw DocumentError(
                        block.line, "several samples end before this output block (${ending.joinToString { it.dirName }}): add output=<sample>",
                    )
                }
            }
            else -> leaves.firstOrNull { it.dirName == name } ?: throw DocumentError(block.line, "unknown sample '$name'")
        }
        val sampleApps = apps.getValue(leaf)
        val module = when (val m = block.module) {
            null -> when (sampleApps.size) {
                0 -> throw DocumentError(block.line, "sample '${leaf.dirName}' has no app module")
                1 -> sampleApps.single()
                else -> throw DocumentError(
                    block.line, "sample '${leaf.dirName}' has several app modules (${sampleApps.joinToString()}): add module=",
                )
            }
            !in sampleApps -> throw DocumentError(block.line, "'$m' is not an app module of sample '${leaf.dirName}'")
            else -> m
        }
        result.firstOrNull { it.leaf == leaf && it.module == module }?.let {
            throw DocumentError(block.line, "output of sample '${leaf.dirName}' [$module] is already recorded at line ${it.block.line}")
        }
        result += Recorded(leaf, module, block)
    }
    return result
}

/** The lines of a block's recorded output. */
val Part.Output.expected: List<String> get() = normalize(code.split("\n"))

/** Output as compared: trailing whitespace of each line and trailing blank lines don't count. */
fun normalize(lines: List<String>): List<String> = lines.map { it.trimEnd() }.dropLastWhile { it.isEmpty() }

/** A line diff of [expected] against [actual]: `- ` only expected, `+ ` only actual, `  ` both. */
fun lineDiff(expected: List<String>, actual: List<String>): List<String> {
    // longest common subsequence table, then walk it
    val lcs = Array(expected.size + 1) { IntArray(actual.size + 1) }
    for (i in expected.indices.reversed()) for (j in actual.indices.reversed()) {
        lcs[i][j] = if (expected[i] == actual[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
    }
    val out = mutableListOf<String>()
    var i = 0
    var j = 0
    while (i < expected.size || j < actual.size) {
        when {
            i < expected.size && j < actual.size && expected[i] == actual[j] -> out += "  " + expected[i++].also { j++ }
            i < expected.size && (j == actual.size || lcs[i + 1][j] >= lcs[i][j + 1]) -> out += "- " + expected[i++]
            else -> out += "+ " + actual[j++]
        }
    }
    return out
}

/** Whether one of [lines] would close [block]'s fence if written into it. */
fun closesFence(block: Part.Output, lines: List<String>): Boolean = lines.any { line ->
    val t = line.trim()
    t.length >= block.fenceLength && t.all { it == block.fenceChar }
}

/**
 * The document [text] with the content of each output block replaced by its lines. Fence lines, the blocks'
 * indentation and every line's own terminator are kept; new lines take the terminator of the block's opening fence.
 */
fun rewriteOutputs(text: String, replacements: Map<Part.Output, List<String>>): String {
    val bom = if (text.startsWith(BOM)) BOM else ""
    // lines with their terminators, indexed like the parser's lines()
    val lines = Regex("[^\r\n]*(?:\r\n|\n|\r)|[^\r\n]+$").findAll(text.removePrefix(bom)).map { it.value }.toMutableList()
    for ((block, content) in replacements.entries.sortedByDescending { it.key.contentStart }) {
        val fence = lines[block.contentStart - 1]
        val terminator = fence.substring(fence.trimEnd('\r', '\n').length).ifEmpty { "\n" }
        val indent = " ".repeat(block.indent)
        val range = lines.subList(minOf(block.contentStart, lines.size), minOf(block.contentEnd, lines.size))
        range.clear()
        range.addAll(content.map { (if (it.isEmpty()) it else indent + it) + terminator })
    }
    return bom + lines.joinToString("")
}

private const val BOM = "\uFEFF"

/** Where document [line] will be once [replacements] are written: moved by the blocks before it that grew or shrank. */
fun lineAfterRewrite(line: Int, replacements: Map<Part.Output, List<String>>): Int =
    line + replacements.entries.filter { it.key.line < line }.sumOf { (block, content) -> content.size - (block.contentEnd - block.contentStart) }
