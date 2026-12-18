import ktcmdr.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.io.path.*
import kotlin.test.*

/**
 * Golden tests: every `testData/<case>/main.kt.md` is a case.
 * - `main.kt.md.gen/` holds the expected generated projects (`<leaf>/<path>`), or `main.kt.md.err` the expected error.
 * - Every case without a document error: `.list`, `.show`; and, unless a `main.kt.md.skip-run` file says why it can't
 *   be built here, `.run`, `.check`, `.check-q` (each followed by `[exit N]`), `.updated` (the document after `update`,
 *   on a temp copy) and `.update-out`.
 * Run with `KTCMDR_UPDATE=1` (or `--jvm-args=-Dktcmdr.update=true`) to rewrite the expected files.
 */
class GoldenTest {
    private val update = System.getProperty("ktcmdr.update") == "true" || System.getenv("KTCMDR_UPDATE") == "1"
    private val cases = Path("testData").listDirectoryEntries().filter { (it / "main.kt.md").exists() }.sorted()

    @OptIn(ExperimentalPathApi::class)
    @Test
    fun generated() {
        assertTrue(cases.isNotEmpty())
        val failures = mutableListOf<String>()
        for (case in cases) {
            val doc = parseDocument((case / "main.kt.md").readText())
            val genDir = case / "main.kt.md.gen"
            val errFile = case / "main.kt.md.err"
            val actual: Map<String, String>? = try {
                documentFiles(doc)
            } catch (e: DocumentError) {
                null.also { checkText(errFile, "main.kt.md:${e.line}: ${e.reason}\n", failures) }
            }
            if (actual == null) {
                if (genDir.exists()) failures += "${case.name}: unexpected ${genDir.name}/ for a failing document"
                continue
            }
            if (errFile.exists()) failures += "${case.name}: expected an error, but generation succeeded"
            if (update) {
                genDir.deleteRecursively()
                actual.forEach { (path, text) -> (genDir / path).apply { createParentDirectories() }.writeText(text) }
                continue
            }
            val expected = if (genDir.exists()) {
                genDir.walk().filter { it.isRegularFile() }.associate { genDir.relativize(it).invariantSeparatorsPathString to it.readText() }
            } else emptyMap()
            (expected.keys + actual.keys).sorted().forEach { path ->
                when {
                    path !in actual -> failures += "${case.name}: missing $path"
                    path !in expected -> failures += "${case.name}: unexpected $path"
                    expected[path] != actual[path] -> failures += "${case.name}: $path differs:\n--- expected\n${expected[path]}--- actual\n${actual[path]}"
                }
            }
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    private fun cli(dir: Path, vararg args: String): Pair<Int, String> {
        val out = StringBuilder()
        val code = cli(args.toList(), out, out, dir, color = false, timings = false)
        return code to out.toString()
    }

    private val valid get() = cases.filterNot { (it / "main.kt.md.err").exists() }

    /** Cases that can be built and run here (a `main.kt.md.skip-run` file says why one can't). */
    private val runnable get() = valid.filterNot { (it / "main.kt.md.skip-run").exists() }

    @Test
    fun listed() {
        val failures = mutableListOf<String>()
        valid.forEach { case -> checkText(case / "main.kt.md.list", cli(case, "list", "main.kt.md").second, failures) }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    @Test
    fun shown() {
        val failures = mutableListOf<String>()
        for (case in valid) checkText(case / "main.kt.md.show", cli(case, "show", "main.kt.md").second, failures)
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    /** Every runnable case: `run`, `check` and `check -v`. */
    @Test
    fun executed() {
        val failures = mutableListOf<String>()
        for (case in runnable) {
            for ((suffix, args) in listOf("run" to listOf("run"), "check" to listOf("check"), "check-q" to listOf("check", "-q"))) {
                val (code, out) = cli(case, *(args + "main.kt.md").toTypedArray())
                checkText(case / "main.kt.md.$suffix", "$out[exit $code]\n", failures)
            }
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    /** Every runnable case: `update` on a temp copy (with the build cache); the rewritten document and the report. */
    @OptIn(ExperimentalPathApi::class)
    @Test
    fun updated() {
        val failures = mutableListOf<String>()
        for (case in runnable) {
            val dir = Files.createTempDirectory("ktcmdr-update")
            (case / "main.kt.md").copyTo(dir / "main.kt.md")
            (case / ".ktcmdr").takeIf { it.exists() }?.copyToRecursively(dir / ".ktcmdr", followLinks = false)
            val (code, out) = cli(dir, "update", "main.kt.md")
            Regex("""\.kt:\d+\) → .*""").find(out)?.let { failures += "${case.name}: update shows a stack-frame reference: ${it.value}" }
            checkText(case / "main.kt.md.updated", (dir / "main.kt.md").readText(), failures)
            checkText(case / "main.kt.md.update-out", "$out[exit $code]\n", failures)
            // frames update recorded: their output is now the document's; a failed one shows what the app printed instead
            val recordedFrames = out.split(Regex("""(?m)^(?=╭─)""")).filter { Regex("""(?m)^╰─ ✓""").containsMatchIn(it) }
            recordedFrames.flatMap { markersMisplaced(it, (dir / "main.kt.md").readLines()) }.forEach { failures += "${case.name}: update $it" }
            dir.deleteRecursively()
        }
        assertTrue(failures.isEmpty(), failures.joinToString("\n"))
    }

    /**
     * Every reference to `main.kt.md:N` in a section heading or `┄` marker of [out] whose next line shows document
     * content (code after its margin, or output) must point at that content in [doc], the document as `update` rewrote it.
     */
    private fun markersMisplaced(out: String, doc: List<String>): List<String> =
        Regex("""(?:│ ┄ |├─ .* · )(?:[\w.-]+ · )?main\.kt\.md:(\d+)(?: · [✓✗].*)?\n│ (?!┄)(.*)\n""").findAll(out).mapNotNull { m ->
            val line = m.groupValues[1].toInt()
            val shown = m.groupValues[2].replace(Regex("""^\s*\d+  """), "").trim()
            val actual = doc.getOrNull(line - 1)?.trim()
            "marker main.kt.md:$line shows '$shown', but that line is '$actual'".takeIf { actual != shown }
        }.toList()

    private fun checkText(file: Path, actual: String, failures: MutableList<String>) {
        if (!file.name.endsWith(".updated")) {
            actual.lines().withIndex().filter { (_, l) -> l.endsWith(" ") || l.endsWith("\t") }.forEach { (i, l) ->
                failures += "${file.parent.name}: ${file.name}:${i + 1} has trailing whitespace: '$l'"
            }
        }
        if (update) return file.writeText(actual)
        if (!file.exists()) return run { failures += "${file.parent.name}: missing ${file.name}, actual:\n$actual" }
        if (file.readText() != actual) failures += "${file.parent.name}: ${file.name} differs:\n--- expected\n${file.readText()}--- actual\n$actual"
    }

    @Test
    fun writeProjectOnlyWritesChangesAndRemovesStale() {
        val dir = Files.createTempDirectory("ktcmdr-project")
        writeProject(dir, mapOf("a/x.txt" to "1", "b/y.txt" to "2", "c/z.txt" to "3"))
        (dir / "a" / "build").createDirectories()
        (dir / "a" / "build" / "cache").writeText("keep")
        val stamp = FileTime.fromMillis(0)
        (dir / "a" / "x.txt").setLastModifiedTime(stamp)

        writeProject(dir, mapOf("a/x.txt" to "1", "b/y.txt" to "changed"))

        assertEquals(stamp, (dir / "a" / "x.txt").getLastModifiedTime())
        assertEquals("changed", (dir / "b" / "y.txt").readText())
        assertFalse((dir / "c").exists())
        assertEquals("keep", (dir / "a" / "build" / "cache").readText())
    }
}
