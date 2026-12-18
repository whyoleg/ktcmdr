import ktcmdr.*
import kotlin.test.*

class DiagnosticsTest {
    private val kotlinLog = listOf(
        "WARNING: Found a project.yaml in '/x', but the wrapper script is missing; using Kotlin Toolchain v0.15.0.",
        "    ╭─ ERROR: Unresolved reference 'undefined'.",
        "    │ → app/src/main.kt:3:13 (app)",
        "    │",
        "  3 │     println(undefined)",
        "    │             ⌃⌃⌃⌃⌃⌃⌃⌃⌃",
        "    ╰─",
        "    ╭─ ERROR: Initializer type mismatch: expected 'Int', actual 'String'.",
        "    │ → app/src/main.kt:1:14 (app)",
        "    │",
        "  1 │ val x: Int = \"s\"",
        "    ╰─",
        "",
        "ERROR: Task ':app:compileJvm' failed: Kotlin compilation failed with 2 errors (see above)",
    )
    private val yamlLog = listOf(
        "    ╭─ ERROR: Unknown property `bogus`",
        "    │ → app/module.yaml:3:3",
        "    ╰─",
        "",
        "ERROR: failed to read Kotlin project model, refer to the errors above",
    )

    // main.kt: line 1 from document line 5 (fence indent 2), line 2 generated, line 3 from document line 12
    private val locator = Locator(
        "main.kt.md",
        ".ktcmdr/main-kt-md/_root",
        mapOf(
            "app/src/main.kt" to GenFile("val x: Int = \"s\"\n\nfun main() { println(undefined) }\n", listOf(Origin(5, 2), null, Origin(12, 0))),
            "app/module.yaml" to GenFile.generated("product: jvm/app\nsettings:\n  bogus: 1\n"),
        ),
    )

    @Test
    fun parsesDiagnostics() {
        assertEquals(
            listOf(
                Diagnostic("ERROR", "Unresolved reference 'undefined'.", "app/src/main.kt", 3, 13),
                Diagnostic("ERROR", "Initializer type mismatch: expected 'Int', actual 'String'.", "app/src/main.kt", 1, 14),
            ),
            diagnostics(kotlinLog),
        )
        assertEquals(listOf(Diagnostic("ERROR", "Unknown property `bogus`", "app/module.yaml", 3, 3)), diagnostics(yamlLog))
        assertEquals(listOf(Diagnostic("ERROR", "Something", null, 0, 0)), diagnostics(listOf("╭─ ERROR: Something", "╰─")))
    }

    @Test
    fun locatesThroughOrigins() {
        assertEquals("main.kt.md:12:13", locator.locate("app/src/main.kt", 3, 13))
        assertEquals("main.kt.md:5:16", locator.locate("app/src/main.kt", 1, 14))
        assertEquals(".ktcmdr/main-kt-md/_root/app/src/main.kt:2:1", locator.locate("app/src/main.kt", 2, 1))
        assertEquals(".ktcmdr/main-kt-md/_root/other.kt:1:1", locator.locate("other.kt", 1, 1))
    }

    @Test
    fun buildErrorsAreOneLinePerError() {
        assertEquals(
            listOf(
                "main.kt.md:12:13  Unresolved reference 'undefined'.",
                "main.kt.md:5:16  Initializer type mismatch: expected 'Int', actual 'String'.",
            ),
            buildErrors(kotlinLog, locator),
        )
        assertEquals(listOf(".ktcmdr/main-kt-md/_root/app/module.yaml:3:3  Unknown property `bogus`"), buildErrors(yamlLog, locator))
    }

    @Test
    fun buildErrorsFallBackToErrorLinesThenEverything() {
        assertEquals(listOf("ERROR: Could not resolve a:b:1"), buildErrors(listOf("Downloading…", "ERROR: Could not resolve a:b:1", ""), locator))
        assertEquals(listOf("something odd"), buildErrors(listOf("WARNING: Found a project.yaml in '/x', but…", "", "something odd"), locator))
    }

    @Test
    fun mappedLogRewritesArrows() {
        val mapped = mappedLog(kotlinLog, locator)
        assertFalse(mapped.any { it.startsWith("WARNING: Found a project.yaml") })
        assertEquals("    │ → main.kt.md:12:13", mapped[1])
        assertEquals("    │ → main.kt.md:5:16", mapped[7])
        assertEquals(" 12 │     println(undefined)", mapped[3]) // excerpt line numbers follow the arrow's file
        assertEquals("  5 │ val x: Int = \"s\"", mapped[9])
        assertEquals("    │             ⌃⌃⌃⌃⌃⌃⌃⌃⌃", mapped[4])
        assertEquals(kotlinLog.size - 1, mapped.size)
    }

    @Test
    fun stackFramesPointIntoDocument() {
        val main = GenFile("import a.A\n\nfun main() {\n    error(\"boom\")\n}\n", listOf(Origin(5, 0), null, Origin(9, 0), Origin(10, 0), Origin(11, 0)))
        val loc = Locator("d.kt.md", ".ktcmdr/d.kt.md/s", mapOf("app/src/main.kt" to main, "app/module.yaml" to GenFile.generated("product: jvm/app\n")))
        assertEquals("\tat MainKt.main(main.kt:4) → d.kt.md:10", frameReference("\tat MainKt.main(main.kt:4)", loc))
        assertEquals("+ \tat MainKt.main(main.kt:4) → d.kt.md:10", frameReference("+ \tat MainKt.main(main.kt:4)", loc))
        assertEquals("\tat MainKt.main(main.kt:2)", frameReference("\tat MainKt.main(main.kt:2)", loc), "generated line")
        assertEquals("\tat X.y(Other.kt:4)", frameReference("\tat X.y(Other.kt:4)", loc), "unknown file")
        assertEquals("main.kt:4 is fine", frameReference("main.kt:4 is fine", loc), "not a frame")
        val twice = Locator("d.kt.md", "p", mapOf("a/src/main.kt" to main, "b/src/main.kt" to main))
        assertEquals("\tat MainKt.main(main.kt:4)", frameReference("\tat MainKt.main(main.kt:4)", twice), "ambiguous")
    }

    @Test
    fun ambiguousFrameResolvedByModule() {
        val one = GenFile("fun main() = error(\"1\")\n", listOf(Origin(4, 0)))
        val two = GenFile("fun main() =\n    error(\"2\")\n", listOf(Origin(9, 0), Origin(10, 0)))
        val loc = Locator("d.kt.md", "p", mapOf("one/src/main.kt" to one, "two/src/main.kt" to two))
        assertEquals("[two] \tat MainKt.main(main.kt:2) → d.kt.md:10", frameReference("[two] \tat MainKt.main(main.kt:2)", loc, "two"))
        assertEquals("[one] \tat MainKt.main(main.kt:1) → d.kt.md:4", frameReference("[one] \tat MainKt.main(main.kt:1)", loc, "one"))
        assertEquals("\tat MainKt.main(main.kt:1)", frameReference("\tat MainKt.main(main.kt:1)", loc), "no module: still ambiguous")
    }

    @Test
    fun summaryLinesGoWhenTheirErrorsAreShown() {
        assertEquals(kotlinLog.drop(1).dropLast(2), withoutSummary(kotlinLog.drop(1)))
        val alone = listOf("ERROR: failed to read Kotlin project model, refer to the errors above")
        assertEquals(alone, withoutSummary(alone), "the only message stays")
        val resolve = listOf("Downloading…", "ERROR: Could not resolve a:b:1")
        assertEquals(resolve, withoutSummary(resolve), "not a summary")
    }

    @Test
    fun unboxedErrorsWithAbsolutePathsMapToDocument() {
        val yaml = GenFile("product: jvm/app\n\nproduct: jvm/lib\n", listOf(Origin(4, 0), null, Origin(8, 0)))
        val loc = Locator("d.kt.md", ".ktcmdr/d.kt.md/a", mapOf("module.yaml" to yaml), listOf("/abs/p", "/private/abs/p"))
        val log = listOf(
            "WARNING: Found a project.yaml in '/x', but the wrapper script is missing; using Kotlin Toolchain v0.15.0.",
            "Conflicting values for property `type` in context []:",
            "  - `jvm/app`, defined at:",
            "    ╰─ /private/abs/p/module.yaml:1:10",
            "  - `jvm/lib`, defined at:",
            "    ╰─ /abs/p/module.yaml:3:10",
            "",
            "ERROR: failed to read Kotlin project model, refer to the errors above",
        )
        val expected = listOf(
            "Conflicting values for property `type` in context []:",
            "  - `jvm/app`, defined at:",
            "    ╰─ d.kt.md:4:10",
            "  - `jvm/lib`, defined at:",
            "    ╰─ d.kt.md:8:10",
        )
        assertEquals(expected, buildErrors(log, loc))
        assertEquals(expected, withoutSummary(mappedLog(log, loc)).filterNot { it.isBlank() })
    }
}
