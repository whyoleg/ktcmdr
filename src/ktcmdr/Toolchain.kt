package ktcmdr

import java.nio.file.Path

/** The `kotlin` command couldn't be started. */
class ToolchainMissing(message: String?) : Exception(message)

/** Runs the `kotlin` CLI with [args] in [projectDir]; stderr is merged into the returned lines. Returns the exit code. */
fun runKotlin(projectDir: Path, args: List<String>): Pair<Int, List<String>> {
    val process = try {
        ProcessBuilder(listOf("kotlin") + args).directory(projectDir.toFile()).redirectErrorStream(true).start()
    } catch (e: java.io.IOException) {
        throw ToolchainMissing(e.message)
    }
    process.outputStream.close()
    val lines = process.inputStream.bufferedReader().readLines()
    return process.waitFor() to lines
}

private const val WRAPPER_WARNING = "WARNING: Found a project.yaml"
private val TASK_FAILED = Regex("""^ERROR: Task ':[^']*' failed""")
private val PROCESS_FAILED = Regex("""^ERROR: Task ':[^']*' failed: Process failed with exit code \d+$""")
/** The app's process failed; above 128 the toolchain adds why, e.g. ` (terminated by SIGKILL)`. */
private val APP_FAILED = Regex("""^ERROR: Task ':[^']*' failed: Process failed with exit code \d+( \(.*\))?$""")

/**
 * An app's output from `kotlin --log-level=off run` after a successful build. The toolchain adds a leading
 * "wrapper script is missing" warning and, on failure, a blank line plus "ERROR: Task '…' failed: <reason>".
 * The warning and a bare "Process failed with exit code N" go; any other reason stays, it explains the failure.
 */
fun appOutput(lines: List<String>): List<String> {
    val result = withoutToolchainLines(lines).toMutableList()
    val failed = result.indexOfLast { TASK_FAILED.containsMatchIn(it) }
    if (failed < 0) return result
    val reason = result[failed]
    val before = result.take(failed).dropLastWhile { it.isBlank() }
    return if (PROCESS_FAILED.matches(reason)) before + result.drop(failed + 1) else before + result.drop(failed)
}

private val BOX_START = Regex("""^\s*╭─ (ERROR|WARNING|INFO): .*""")
private val BOX_END = Regex("""^\s*╰─\s*$""")
private val BOX_ARROW = Regex("""│ → \S+:\d+:\d+""")
private val COMPILED = Regex("""^✓ Compilation successful for '[^']+' \[[^\]]+]$""")

/** Whether a `kotlin run` log reached the app: it exited 0, or its last failed task is the app's process. */
fun appRan(lines: List<String>): Boolean = lines.lastOrNull { TASK_FAILED.containsMatchIn(it) }?.let { APP_FAILED.matches(it) } ?: false

/**
 * `kotlin run` prints, before the app starts: its wrapper warning, compiler diagnostics as boxes `╭─ WARNING: …` …
 * `╰─`, and `✓ Compilation successful for 'm' [jvm]` per compiled module. Only these leading lines go, and only
 * complete boxes pointing at a source location (`│ → path:line:col`): whatever the app prints, even if it looks like
 * them, stays.
 */
private fun withoutToolchainLines(lines: List<String>): List<String> {
    var start = 0
    while (start < lines.size) {
        val line = lines[start]
        when {
            isWrapperWarning(line) || COMPILED.matches(line) -> start++
            BOX_START.matches(line) -> {
                val end = (start + 1 until lines.size).firstOrNull { BOX_END.matches(lines[it]) } ?: break
                if ((start + 1 until end).none { BOX_ARROW.containsMatchIn(lines[it]) }) break
                start = end + 1
            }
            else -> break
        }
    }
    return lines.drop(start)
}

fun isWrapperWarning(line: String) = line.startsWith(WRAPPER_WARNING)
