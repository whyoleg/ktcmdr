package ktcmdr

import java.util.Locale

/** A line of a sample's body; diff lines are colored. */
data class Line(val text: String, val kind: Kind = Kind.PLAIN) {
    enum class Kind { PLAIN, REMOVED, ADDED }
}

/**
 * What happened to one sample: [status] is the text after the name (failure reasons, `updated …`), [body] its output,
 * diff or errors (titled [bodyTitle] in the verbose view), [files] the files the verbose view shows.
 */
data class SampleReport(
    val name: String,
    val ok: Boolean,
    val status: String,
    val body: List<Line>,
    val bodyTitle: String,
    val files: Map<String, GenFile>,
    val seconds: Double,
    /** `doc:line` of the sample in the document. */
    val location: String = "",
)

/**
 * Prints the sample frame (`╭─` header, `├─` sections, `│` content, `╰─` footer), the `list` table and summaries.
 * Colors and timings are switched by flags.
 */
class Renderer(private val out: Appendable, private val color: Boolean, private val timings: Boolean) {
    /** The frame's first line: [title] and, when known, the [location] in the document it stands for. */
    fun header(title: String, location: String = "") = line(style("╭─ ", DIM) + title + if (location.isEmpty()) "" else " · $location")

    fun section(title: String) = line(style("├─ ", DIM) + title)

    fun content(line: Line) {
        val trimmed = line.copy(text = line.text.trimEnd())
        line(style("│", DIM) + if (trimmed.text.isEmpty()) "" else " " + styled(trimmed))
    }

    fun footer(text: String) = line(style("╰─", DIM) + if (text.isEmpty()) "" else " $text")

    /** The sample's status as its footer: mark, reasons, and the time when timings are on. */
    fun status(ok: Boolean, reasons: String, seconds: Double) {
        val time = if (timings) seconds(seconds) else null
        val text = when {
            reasons.isEmpty() -> listOfNotNull(time).joinToString("")
            time == null -> reasons
            else -> "$reasons · $time"
        }
        footer(mark(ok) + if (text.isEmpty()) "" else " $text")
    }

    /**
     * Files as sections, each line with its document line in a margin; [markGenerated] marks files without any. With
     * a [doc], a marker `┄ doc:line` precedes each run of lines that continues a different place in the document.
     */
    fun files(files: Map<String, GenFile>, markGenerated: Boolean, doc: String = "") {
        val width = marginWidth(files.values)
        files.forEach { (path, file) ->
            section(if (markGenerated && file.origins.all { it == null }) "$path (generated)" else path)
            var previous: Int? = null
            file.lines.zip(file.origins).forEach { (text, origin) ->
                if (origin != null) {
                    if (doc.isNotEmpty() && origin.line != previous?.plus(1)) line(style("│ ┄ $doc:${origin.line}", DIM))
                    previous = origin.line
                }
                val margin = ("│ " + (origin?.line?.toString() ?: "").padStart(width)).trimEnd()
                line(style(margin, DIM) + if (text.isBlank()) "" else " ".repeat(2 + ("│ ".length + width - margin.length)) + text.trimEnd())
            }
        }
    }

    /** A whole sample: header, (verbose) its Kotlin files, then [result]. */
    fun sample(report: SampleReport, verbose: Boolean) {
        header(report.name, report.location)
        if (verbose) files(report.files, markGenerated = false, doc = report.location.substringBeforeLast(':'))
        result(report, verbose)
    }

    /** The part of a sample's frame known only after it ran: output (or errors, or diff) and status. */
    fun result(report: SampleReport, verbose: Boolean) {
        if (verbose && report.body.isNotEmpty()) section(report.bodyTitle)
        report.body.forEach(::content)
        status(report.ok, report.status, report.seconds)
    }

    fun rule(text: String) = line(style("── $text ──", BOLD))

    fun blank() = line("")

    /** A failure that isn't about one sample (e.g. a document that couldn't be written). */
    fun failure(text: String) = line(mark(false) + " " + text)

    fun summary(text: String, seconds: Double) = line(text + if (timings) " · " + seconds(seconds) else "")

    /** Rows of columns, padded to line up; trailing padding removed. */
    fun table(rows: List<List<String>>) {
        val widths = rows.flatMap { it.withIndex() }.groupBy({ it.index }, { it.value.length }).mapValues { it.value.max() }
        rows.forEach { row -> line(row.mapIndexed { i, cell -> cell.padEnd(widths.getValue(i)) }.joinToString("  ").trimEnd()) }
    }

    private fun styled(line: Line) = when (line.kind) {
        Line.Kind.PLAIN -> line.text
        Line.Kind.REMOVED -> style(line.text, RED)
        Line.Kind.ADDED -> style(line.text, GREEN)
    }

    private fun mark(ok: Boolean) = if (ok) style("✓", GREEN) else style("✗", RED)

    private fun seconds(s: Double) = String.format(Locale.ROOT, "%.1fs", s)

    private fun line(text: String) {
        out.append(text).append('\n')
    }

    private fun style(s: String, code: String) = if (color) "\u001b[${code}m$s\u001b[0m" else s

    companion object {
        private const val BOLD = "1"
        private const val DIM = "2"
        private const val RED = "31"
        private const val GREEN = "32"

        fun marginWidth(files: Collection<GenFile>): Int =
            (files.flatMap { it.origins }.maxOfOrNull { it?.line ?: 0 } ?: 0).toString().length
    }
}
