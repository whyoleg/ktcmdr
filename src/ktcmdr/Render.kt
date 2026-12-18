package ktcmdr

import java.util.Locale

/** A line of a sample's body; diff lines are colored; a part's [MARKER] may end with the part's [verdict]. */
data class Line(val text: String, val kind: Kind = Kind.PLAIN, val verdict: Verdict? = null) {
    /** [MARKER]: `┄ doc:line` or `┄ name · doc:line`, where the following lines are in the document (or whose they are). */
    enum class Kind { PLAIN, REMOVED, ADDED, MARKER }
}

/** Whether one part of a sample (an app's output) passed, and if not, why. */
data class Verdict(val ok: Boolean, val reasons: String = "")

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
        if (line.kind == Line.Kind.MARKER) {
            val verdict = line.verdict ?: return line(style("│ ┄ ${line.text}", DIM))
            return line(style("│ ┄ ${line.text} · ", DIM) + mark(verdict.ok) + if (verdict.reasons.isEmpty()) "" else " ${verdict.reasons}")
        }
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
     * Files as sections, each line with its document line in a margin. With a [doc], a file's places in the document
     * (runs of lines whose document lines go up by one) are referenced: one place in the section heading
     * (`├─ path · doc:line`), several by a marker `┄ doc:line` before each. Generated files get no reference.
     */
    fun files(files: Map<String, GenFile>, doc: String = "") {
        val width = marginWidth(files.values)
        files.forEach { (path, file) ->
            val places = runStarts(file.origins)
            val inHeading = doc.isNotEmpty() && places.size == 1
            section(if (inHeading) "$path · $doc:${file.origins[places.single()]!!.line}" else path)
            file.lines.zip(file.origins).forEachIndexed { i, (text, origin) ->
                if (doc.isNotEmpty() && !inHeading && i in places) line(style("│ ┄ $doc:${origin!!.line}", DIM))
                val margin = ("│ " + (origin?.line?.toString() ?: "").padStart(width)).trimEnd()
                line(style(margin, DIM) + if (text.isBlank()) "" else " ".repeat(2 + ("│ ".length + width - margin.length)) + text.trimEnd())
            }
        }
    }

    /** A whole sample: header, (verbose) its Kotlin files, then [result]. */
    fun sample(report: SampleReport, verbose: Boolean) {
        header(report.name, report.location)
        if (verbose) files(report.files, doc = report.location.substringBeforeLast(':'))
        result(report)
    }

    /**
     * The part of a sample's frame known only after it ran: its section (output, diff or build errors) and status. The
     * section is the same in both views; only what the caller put in it differs.
     */
    fun result(report: SampleReport) {
        if (report.body.isNotEmpty() || " · " in report.bodyTitle) section(report.bodyTitle)
        report.body.forEach(::content)
        status(report.ok, report.status, report.seconds)
    }

    fun rule(text: String) = line(style("── $text ──", BOLD))

    /** Where a document's samples begin: a [rule] naming it when the output covers [several], a blank line between. */
    fun document(display: String, first: Boolean, several: Boolean) {
        if (!several) return
        if (!first) blank()
        rule(display)
    }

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
        Line.Kind.MARKER -> style(line.text, DIM)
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

        /** Indices of the lines that start a run of document lines going up by one; lines without one are skipped. */
        fun runStarts(origins: List<Origin?>): Set<Int> {
            var previous: Int? = null
            return origins.indices.filterTo(mutableSetOf()) { i ->
                val line = origins[i]?.line ?: return@filterTo false
                (line != previous?.plus(1)).also { previous = line }
            }
        }

        fun marginWidth(files: Collection<GenFile>): Int =
            (files.flatMap { it.origins }.maxOfOrNull { it?.line ?: 0 } ?: 0).toString().length
    }
}
