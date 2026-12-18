import ktcmdr.cli
import kotlin.io.path.Path
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val tty = System.console() != null
    val out = StdoutFlushing()
    val code = cli(args.toList(), out, System.err, Path("").toAbsolutePath(), color = tty, timings = true, progress = { status ->
        if (tty) System.err.print("\r\u001b[2K" + if (status.isEmpty()) "" else "\u001b[2m│ $status\u001b[0m")
    })
    System.out.flush()
    exitProcess(code)
}

/** Writes to stdout, flushing at each line so results stream as samples run. */
private class StdoutFlushing : Appendable {
    override fun append(csq: CharSequence?): Appendable = apply { print(csq); if (csq?.contains('\n') == true) System.out.flush() }
    override fun append(csq: CharSequence?, start: Int, end: Int): Appendable = append(csq?.subSequence(start, end))
    override fun append(c: Char): Appendable = apply { print(c); if (c == '\n') System.out.flush() }
}
