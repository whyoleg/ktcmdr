import ktcmdr.*
import java.nio.file.Files
import kotlin.io.path.*
import kotlin.test.*

class CliTest {
    private val dir = Files.createTempDirectory("ktcmdr-cli")
    private fun write(path: String, text: String) = (dir / path).apply { createParentDirectories(); writeText(text) }

    private fun run(vararg args: String): Triple<Int, String, String> {
        val out = StringBuilder()
        val err = StringBuilder()
        val code = cli(args.toList(), out, err, dir, color = false, timings = false)
        return Triple(code, out.toString(), err.toString())
    }

    @Test
    fun discoverySkipsBuildAndDotDirs() {
        listOf("a.kt.md", "sub/b.kt.md", "build/c.kt.md", ".hidden/d.kt.md", "sub/.ktcmdr/e.kt.md", "notes.md").forEach { write(it, "x") }
        assertEquals(listOf("a.kt.md", "sub/b.kt.md"), findDocuments(listOf(dir)).map { dir.relativize(it).invariantSeparatorsPathString })
    }

    private fun found(vararg roots: String) = findDocuments(roots.map { dir / it }).map { dir.relativize(it).invariantSeparatorsPathString }

    @Test
    fun ignoreFileExcludesPaths() {
        listOf("a.kt.md", "testData/x/b.kt.md", "sub/gen/c.kt.md", "sub/keep.kt.md", "deep/drafts/d.kt.md", "sub/skip-me.kt.md", "sub/x/skip-me.kt.md")
            .forEach { write(it, "x") }
        write(".ktcmdrignore", "# fixtures\n\ntestData/\ndrafts\nsub/skip-*.kt.md\n")
        write("sub/.ktcmdrignore", "gen\n")
        assertEquals(listOf("a.kt.md", "sub/keep.kt.md", "sub/x/skip-me.kt.md"), found("."))
    }

    @Test
    fun trailingSlashMatchesDirectoriesOnly() {
        listOf("onlydir.kt.md", "drafts/a.kt.md", "keep/b.kt.md").forEach { write(it, "x") }
        write(".ktcmdrignore", "onlydir.kt.md/\ndrafts/\n")
        assertEquals(listOf("keep/b.kt.md", "onlydir.kt.md"), found("."))
        write(".ktcmdrignore", "*/\n")
        assertEquals(listOf("onlydir.kt.md"), found("."))
    }

    @Test
    fun explicitPathsAreNeverIgnored() {
        listOf("testData/x/b.kt.md", "sub/skip-me.kt.md").forEach { write(it, "x") }
        write(".ktcmdrignore", "testData\nsub/skip-*.kt.md\n")
        assertEquals(listOf("testData/x/b.kt.md"), found("testData"))
        assertEquals(listOf("sub/skip-me.kt.md"), found("sub/skip-me.kt.md"))
    }

    @Test
    fun listsSamplesAcrossDocuments() {
        write("a.kt.md", "```kotlin namespace=x.one\nfun main() {}\n```\n\n```text output\n```\n")
        write("docs/b.kt.md", "```yaml module=lib\nproduct: jvm/lib\n```\n\n```kotlin module=lib\nval v = 1\n```\n")
        val a = "── a.kt.md ──\nSAMPLE  LOCATION   OUTPUT\nx.one   a.kt.md:2  a.kt.md:6\n"
        val b = "── docs/b.kt.md ──\nSAMPLE  LOCATION        OUTPUT\n_root   docs/b.kt.md:2\n"
        assertEquals(Triple(0, "$a\n$b", ""), run("list"))
        assertEquals(Triple(0, a.substringAfter("──\n"), ""), run("list", "x"), "one document: no rule")
        assertEquals(Triple(0, b.substringAfter("──\n"), ""), run("list", "docs"))
    }

    @Test
    fun listShowsLineOfOwnCodeAndSeveralOutputs() {
        write(
            "c.kt.md",
            "```kotlin module=first\nval shared = 1\n```\n\n```yaml namespace=s module=first\nproduct: jvm/app\n```\n\n```yaml namespace=s module=second\nproduct: jvm/app\n```\n\n" +
                "```kotlin namespace=s module=first\nfun main() {}\n```\n\n```kotlin namespace=s module=second\nfun main() {}\n```\n\n```text output module=first\n```\n\n```text output=s module=second\n```\n",
        )
        assertEquals(Triple(0, "SAMPLE  LOCATION   OUTPUT\ns       c.kt.md:6  c.kt.md:22, c.kt.md:25\n", ""), run("list"))
    }

    @Test
    fun quietReplacesVerbose() {
        write("a.kt.md", "```kotlin\nfun main() {}\n```\n")
        val (code, _, err) = run("check", "-v", "a.kt.md")
        assertEquals(2, code)
        assertTrue(err.startsWith("error: unknown option '-v'"), err)
        assertEquals(2, run("list", "-q").first)
        assertEquals(2, run("show", "-q", "a.kt.md", "_root").first)
    }

    @Test
    fun jobsMustBePositive() {
        write("a.kt.md", "```kotlin\nfun main() {}\n```\n")
        for (bad in listOf("--jobs=0", "--jobs=x", "--jobs=")) {
            val (code, _, err) = run("run", bad)
            assertEquals(2, code)
            assertTrue(err.startsWith("error: --jobs needs a number above 0, not '${bad.removePrefix("--jobs=")}'"), err)
        }
        assertEquals(2, run("list", "--jobs=2").first)
    }

    @Test
    fun selectorMatchingNothingIsUsageError() {
        write("a.kt.md", "```kotlin namespace=x.one\nfun main() {}\n```\n")
        val (code, out, err) = run("list", "x.on")
        assertEquals(2, code)
        assertEquals("", out)
        assertTrue(err.startsWith("error: no sample matches 'x.on'\n"), err)
    }

    @Test
    fun missingDocumentAndNoDocumentsAreUsageErrors() {
        assertTrue(run("check", "missing.kt.md").let { it.first == 2 && it.third.startsWith("error: missing.kt.md: no such file") })
        assertTrue(run("check").let { it.first == 2 && it.third.startsWith("error: no .kt.md documents found") })
        assertTrue(run("frobnicate").let { it.first == 2 && it.third.startsWith("error: unknown command 'frobnicate'") })
        assertTrue(run().let { it.first == 2 && it.third.startsWith("error: missing command") })
    }

    @Test
    fun documentErrorsExitTwoBeforeRunning() {
        write("bad.kt.md", "```kotlin namespace=1x\nfun main() {}\n```\n")
        write("good.kt.md", "```kotlin\nfun main() {}\n```\n")
        val (code, out, err) = run("check")
        assertEquals(2, code)
        assertEquals("", out)
        assertEquals("error: bad.kt.md:1: invalid namespace '1x'\n", err)
        assertFalse((dir / ".ktcmdr").exists())
    }

    private fun twoDocs() {
        write("a.kt.md", "```kotlin namespace=x.one\nfun main() {}\n```\n\n```kotlin namespace=x.two\nfun main() {}\n```\n")
        write("sub/b.kt.md", "```kotlin namespace=y\nfun main() {}\n```\n")
    }

    private fun frames(out: String) = Regex("""(?m)^╭─ (\S+) · """).findAll(out).map { it.groupValues[1] }.toList()

    @Test
    fun summaryStandsApartWhenSeveralDocuments() {
        write("a.kt.md", "```kotlin namespace=x\nfun main() {}\n```\n")
        write("b.kt.md", "```kotlin namespace=y\nfun main() {}\n```\n")
        val (code, out) = run("check", "-q")
        assertEquals(0, code, out)
        assertTrue(out.endsWith("╰─ ✓\n\n2 passed\n"), out)
        assertTrue(run("check", "-q", "a.kt.md").second.endsWith("╰─ ✓\n1 passed\n"), "one document: no blank line")
    }

    @Test
    fun showSelectsLikeRun() {
        twoDocs()
        assertEquals(listOf("x.one", "x.two", "y"), frames(run("show").second))
        assertTrue(run("show").second.let { it.startsWith("── a.kt.md ──\n╭─ x.one") && "╰─ a.kt.md\n\n── sub/b.kt.md ──\n╭─ y" in it })
        assertFalse("──" in run("show", "x").second.replace(Regex("""[╭├╰]─"""), ""), "one document: no rule")
        assertEquals(listOf("x.one", "x.two"), frames(run("show", "x").second))
        assertEquals(listOf("x.one", "x.two"), frames(run("show", "a.kt.md", "x").second))
        assertEquals(listOf("y"), frames(run("show", "sub").second))
        assertEquals(listOf("x.two"), frames(run("show", "x.two").second))
        assertEquals(run("show", "x.one").second + run("show", "x.two").second, run("show", "a.kt.md").second)
        assertTrue(run("show", "nope").let { it.first == 2 && it.third.startsWith("error: no sample matches 'nope'") })
        assertEquals(2, run("show", "-q").first)
    }

    @Test
    fun exportNeedsExactlyOneSample() {
        twoDocs()
        val many = run("export", "x", "out")
        assertEquals(2, many.first)
        assertTrue(many.third.startsWith("error: 2 samples match, export writes one: x.one (a.kt.md:2), x.two (a.kt.md:6)\n"), many.third)
        assertEquals(2, run("export", "out").first, "everything")
        assertFalse((dir / "out").exists())
        assertTrue(run("export").let { it.first == 2 && it.third.startsWith("error: export needs a target directory") })
        assertTrue(run("export", "y").let { it.first == 2 && it.third.startsWith("error: 3 samples match") }, "'y' is the target")
        val one = cli(listOf("export", "sub", "out/y"), StringBuilder(), StringBuilder(), dir, color = false, timings = false, addWrapper = { null })
        assertEquals(0, one)
        assertTrue((dir / "out/y/src/main.kt").exists())
    }

    @Test
    fun exportWritesProjectAndAddsWrapper() {
        write("a.kt.md", "```kotlin namespace=x\nfun main() = println(1)\n```\n")
        val wrapped = mutableListOf<java.nio.file.Path>()
        val out = StringBuilder()
        val err = StringBuilder()
        val code = cli(listOf("export", "x", "out/x"), out, err, dir, color = false, timings = false, addWrapper = { wrapped.add(it); null })
        assertEquals(0, code, err.toString())
        assertEquals("wrote out/x: module.yaml, src/main.kt\n", out.toString())
        assertEquals("fun main() = println(1)\n", (dir / "out/x/src/main.kt").readText())
        assertFalse((dir / "out/x/project.yaml").exists())
        assertEquals(listOf(dir / "out/x"), wrapped)
    }

    @Test
    fun exportWarnsWhenWrapperFails() {
        write("a.kt.md", "```kotlin\nfun main() {}\n```\n")
        val err = StringBuilder()
        val code = cli(listOf("export", "a.kt.md", "_root", "e"), StringBuilder(), err, dir, color = false, timings = false, addWrapper = { "offline" })
        assertEquals(0, code)
        assertTrue(err.startsWith("warning: couldn't add the toolchain's wrapper scripts (offline)"), err.toString())
    }

    @Test
    fun exportRefusesNonEmptyDir() {
        write("a.kt.md", "```kotlin\nfun main() {}\n```\n")
        write("taken/file.txt", "x")
        val (code, _, err) = run("export", "a.kt.md", "_root", "taken")
        assertEquals(2, code)
        assertTrue(err.startsWith("error: taken: exists and is not an empty directory"), err)
    }

    @Test
    fun toolchainVersionParsed() {
        assertEquals("0.15.0", toolchainVersion("Kotlin Toolchain version 0.15.0 (cfb9126, 2026-12-09)"))
        assertNull(toolchainVersion("something else"))
    }

    @Test
    fun fileErrorsAreReportedAsTheyAre() {
        write("a.kt.md", "```kotlin\nfun main() {}\n```\n")
        write("afile", "x")
        val (code, _, err) = run("export", "a.kt.md", "_root", "afile/x")
        assertEquals(2, code)
        assertTrue(err.startsWith("error: ") && "PATH" !in err && "afile" in err, err)
    }
}
