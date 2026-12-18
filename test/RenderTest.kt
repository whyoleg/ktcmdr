import ktcmdr.*
import kotlin.test.*

class RenderTest {
    private fun render(timings: Boolean = false, block: Renderer.() -> Unit) =
        StringBuilder().also { Renderer(it, color = false, timings = timings).block() }.toString()

    private val main = GenFile("import a.A\n\nfun main() {}\n", listOf(Origin(5, 0), null, Origin(17, 0)))
    private val passed = SampleReport(
        "circle.small", ok = true, status = "", body = listOf(Line("small: 3"), Line(""), Line("end")),
        bodyTitle = "output", files = mapOf("app/src/main.kt" to main), seconds = 2.14, location = "main.kt.md:4",
    )

    @Test
    fun defaultFrame() {
        assertEquals("╭─ circle.small · main.kt.md:4\n├─ output\n│ small: 3\n│\n│ end\n╰─ ✓\n", render { sample(passed, verbose = false) })
        val failed = passed.copy(
            name = "circle.big", ok = false, status = "output differs", bodyTitle = "output · main.kt.md:38",
            body = listOf(Line("- big: 315", Line.Kind.REMOVED), Line("+ big: 314", Line.Kind.ADDED)),
        )
        assertEquals("╭─ circle.big · main.kt.md:4\n├─ output · main.kt.md:38\n│ - big: 315\n│ + big: 314\n╰─ ✗ output differs\n", render { sample(failed, verbose = false) })
    }

    @Test
    fun emptyOutputFrame() {
        assertEquals("╭─ x\n╰─ ✓\n", render { sample(passed.copy(name = "x", body = emptyList(), location = ""), verbose = false) })
    }

    @Test
    fun verboseFrame() {
        assertEquals(
            """
            |╭─ circle.small · main.kt.md:4
            |├─ app/src/main.kt
            |│ ┄ main.kt.md:5
            |│  5  import a.A
            |│
            |│ ┄ main.kt.md:17
            |│ 17  fun main() {}
            |├─ output
            |│ small: 3
            |│
            |│ end
            |╰─ ✓ 2.1s
            |""".trimMargin(),
            render(timings = true) { sample(passed, verbose = true) },
        )
        val failed = passed.copy(ok = false, status = "build failed", bodyTitle = "build", body = listOf(Line("ERROR: x")))
        assertEquals(
            "╭─ circle.small · main.kt.md:4\n├─ app/src/main.kt\n│ ┄ main.kt.md:5\n│  5  import a.A\n│\n│ ┄ main.kt.md:17\n│ 17  fun main() {}\n├─ build\n│ ERROR: x\n╰─ ✗ build failed · 2.1s\n",
            render(timings = true) { sample(failed, verbose = true) },
        )
    }

    @Test
    fun showFrame() {
        val out = render {
            header("s", "main.kt.md:4")
            files(mapOf("project.yaml" to GenFile.generated("modules:\n  - app\n"), "app/src/main.kt" to main), doc = "main.kt.md")
            footer("main.kt.md")
        }
        assertEquals(
            """
            |╭─ s · main.kt.md:4
            |├─ project.yaml
            |│     modules:
            |│       - app
            |├─ app/src/main.kt
            |│ ┄ main.kt.md:5
            |│  5  import a.A
            |│
            |│ ┄ main.kt.md:17
            |│ 17  fun main() {}
            |╰─ main.kt.md
            |""".trimMargin(),
            out,
        )
    }

    @Test
    fun rulesTablesAndSummary() {
        assertEquals("── a.kt.md ──\n", render { rule("a.kt.md") })
        assertEquals("SAMPLE  LINE\nbasics  22\nx       3\n", render { table(listOf(listOf("SAMPLE", "LINE"), listOf("basics", "22"), listOf("x", "3"))) })
        assertEquals("2 failed, 1 passed · 6.3s\n", render(timings = true) { summary("2 failed, 1 passed", 6.31) })
        assertEquals("1 passed\n", render { summary("1 passed", 6.31) })
    }

    @Test
    fun markersFollowDocumentRuns() {
        val file = GenFile(
            "import b.B\nimport a.A\n\nval x = 1\n\nval y = 2\nfun main() {}\n",
            listOf(Origin(20, 0), Origin(10, 0), null, Origin(11, 0), null, Origin(21, 0), Origin(22, 0)),
        )
        assertEquals(
            """
            |├─ f.kt
            |│ ┄ d.kt.md:20
            |│ 20  import b.B
            |│ ┄ d.kt.md:10
            |│ 10  import a.A
            |│
            |│ 11  val x = 1
            |│
            |│ ┄ d.kt.md:21
            |│ 21  val y = 2
            |│ 22  fun main() {}
            |""".trimMargin(),
            render { files(mapOf("f.kt" to file), doc = "d.kt.md") },
        )
    }

    @Test
    fun partsCarryTheirVerdict() {
        val parts = listOf(
            Line("first · d.kt.md:9", Line.Kind.MARKER, verdict = Verdict(ok = false, "exit code 3, output differs")),
            Line("- old", Line.Kind.REMOVED),
            Line("second", Line.Kind.MARKER, verdict = Verdict(ok = true)),
            Line("fine"),
        )
        assertEquals(
            "│ ┄ first · d.kt.md:9 · ✗ exit code 3, output differs\n│ - old\n│ ┄ second · ✓\n│ fine\n",
            render { parts.forEach(::content) },
        )
        assertEquals("\u001b[2m│ ┄ second · \u001b[0m\u001b[32m✓\u001b[0m\n", StringBuilder().also { Renderer(it, color = true, timings = false).content(parts[2]) }.toString())
    }

    @Test
    fun onePlaceGoesInTheHeading() {
        val file = GenFile("import a.A\n\nval x = 1\nfun main() {}\n", listOf(Origin(7, 0), null, Origin(8, 0), Origin(9, 0)))
        assertEquals(
            "├─ f.kt · d.kt.md:7\n│ 7  import a.A\n│\n│ 8  val x = 1\n│ 9  fun main() {}\n",
            render { files(mapOf("f.kt" to file), doc = "d.kt.md") },
        )
    }
}
