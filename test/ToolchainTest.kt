import ktcmdr.*
import kotlin.test.*

class ToolchainTest {
    @Test
    fun toolchainNoiseIsRemovedFromRunOutput() {
        val lines = listOf(
            "WARNING: Found a project.yaml in '/x', but the wrapper script is missing; using Kotlin Toolchain v0.15.0.",
            "Exception in thread \"main\" java.lang.IllegalStateException: boom",
            "\tat MainKt.main(main.kt:1)",
            "",
            "ERROR: Task ':jvm-app:runJvm' failed: Process failed with exit code 1",
        )
        assertEquals(
            listOf("Exception in thread \"main\" java.lang.IllegalStateException: boom", "\tat MainKt.main(main.kt:1)"),
            appOutput(lines),
        )
        assertEquals(listOf("Hello", "", "World"), appOutput(listOf("Hello", "", "World")))
    }

    @Test
    fun toolchainFailureReasonIsKept() {
        val lines = listOf("", "ERROR: Task ':app:runJvm' failed: The JVM main class was not found for application module 'app'")
        assertEquals(listOf("ERROR: Task ':app:runJvm' failed: The JVM main class was not found for application module 'app'"), appOutput(lines))
    }

    @Test
    fun compilerDiagnosticsRepeatedByRunAreRemoved() {
        val lines = listOf(
            "    ╭─ WARNING: This declaration needs opt-in.",
            "    │ → app/src/main.kt:5:25 (app)",
            "    │",
            "  5 │     val tickerChannel = ticker(delayMillis = 200)",
            "    │                         ⌃⌃⌃⌃⌃⌃",
            "    ╰─",
            "Initial element is available immediately: kotlin.Unit",
            "│ a box the app draws itself",
        )
        assertEquals(listOf("Initial element is available immediately: kotlin.Unit", "│ a box the app draws itself"), appOutput(lines))
    }

    @Test
    fun boxLikeAppOutputIsKept() {
        val unclosed = listOf("╭─ INFO: starting the report", "payload line 1", "payload line 2")
        assertEquals(unclosed, appOutput(unclosed))
        val later = listOf("hello", "    ╭─ WARNING: x", "    │ → a.kt:1:1 (app)", "    ╰─")
        assertEquals(later, appOutput(later))
        val noArrow = listOf("╭─ INFO: a box the app draws", "│ inside", "╰─", "after")
        assertEquals(noArrow, appOutput(noArrow))
    }

    @Test
    fun leadingMultiLineWarningBoxesAreRemoved() {
        val lines = listOf(
            "    ╭─ WARNING: The `serialization.format` setting is deprecated. Use:",
            "    │ ",
            "    │ settings: …",
            "    │",
            "    │ → app/module.yaml:9:7",
            "    │",
            "  9 │       format: cbor",
            "    ╰─",
            "    ╭─ WARNING: This declaration needs opt-in.",
            "    │ → app/src/main.kt:5:25 (app)",
            "    ╰─",
            "real output",
        )
        assertEquals(listOf("real output"), appOutput(lines))
    }

    @Test
    fun compilationLinesBeforeOutputAreRemoved() {
        val lines = listOf(
            "WARNING: Found a project.yaml in '/x', but the wrapper script is missing; using Kotlin Toolchain v0.15.0.",
            "    ╭─ WARNING: This cast can never succeed.",
            "    │ → lib/src/lib.kt:1:19 (lib)",
            "    ╰─",
            "✓ Compilation successful for 'lib' [jvm]",
            "✓ Compilation successful for 'app' [jvm]",
            "out",
            "✓ Compilation successful for 'app' [jvm]",
        )
        assertEquals(listOf("out", "✓ Compilation successful for 'app' [jvm]"), appOutput(lines))
    }

    @Test
    fun runFailedInApp() {
        assertTrue(appRan(listOf("✓ Compilation successful for 'app' [jvm]", "boom", "", "ERROR: Task ':app:runJvm' failed: Process failed with exit code 3")))
        assertFalse(appRan(listOf("    ╭─ ERROR: x", "    ╰─", "", "ERROR: Task ':app:compileJvm' failed: Kotlin compilation failed with 1 errors (see above)")))
        assertFalse(appRan(listOf("ERROR: something about module.yaml")))
        assertTrue(appRan(listOf("before kill", "", "ERROR: Task ':app:runJvm' failed: Process failed with exit code 137 (terminated by SIGKILL)")))
        assertTrue(appRan(listOf("ERROR: Task ':app:runJvm' failed: Process failed with exit code 255 (terminated by signal 127)")))
        assertEquals(
            listOf("before kill", "ERROR: Task ':app:runJvm' failed: Process failed with exit code 137 (terminated by SIGKILL)"),
            appOutput(listOf("before kill", "", "ERROR: Task ':app:runJvm' failed: Process failed with exit code 137 (terminated by SIGKILL)")),
        )
    }
}
