import ktcmdr.*
import kotlin.io.path.*
import kotlin.test.*

class OutputsTest {
    private fun recorded(md: String): List<Triple<String, String, Int>> {
        val doc = parseDocument(md)
        val leaves = leaves(doc)
        val apps = leaves.associateWith { appModules(it) }
        return recordedOutputs(doc, leaves, apps).map { Triple(it.leaf.dirName, it.module, it.block.line) }
    }

    private fun error(md: String) = assertFailsWith<DocumentError> { recorded(md) }.message

    private val twoSamples = "```kotlin namespace=a\nfun main() {}\n```\n\n```kotlin namespace=b\nfun main() {}\n```\n\n"

    @Test
    fun outputFollowsSampleEnd() {
        assertEquals(listOf(Triple("_root", "app", 5)), recorded("```kotlin\nfun main() {}\n```\n\n```text output\nhi\n```\n"))
        assertEquals(listOf(Triple("b", "app", 9)), recorded(twoSamples + "```text output\nhi\n```\n"))
    }

    @Test
    fun outputNamedExplicitly() {
        assertEquals(listOf(Triple("a", "app", 9)), recorded(twoSamples + "```text output=a\nhi\n```\n"))
    }

    @Test
    fun attributionErrors() {
        assertEquals(
            "line 1: output block doesn't follow a sample's last block: add output=<sample>",
            error("```text output\nhi\n```\n\n```kotlin\nfun main() {}\n```\n"),
        )
        assertEquals(
            "line 5: output block doesn't follow a sample's last block: add output=<sample>",
            error("```kotlin namespace=a\nfun main() {}\n```\n\n```text output\n```\n\n```kotlin namespace=a\nval x = 1\n```\n"),
        )
        assertEquals(
            "line 13: several samples end before this output block (a.x, a.y): add output=<sample>",
            error("```kotlin namespace=a.x\nfun main() {}\n```\n\n```kotlin namespace=a.y\nfun main() {}\n```\n\n```kotlin namespace=a\nval z = 1\n```\n\n```text output\n```\n"),
        )
        assertEquals("line 9: unknown sample 'c'", error(twoSamples + "```text output=c\n```\n"))
        assertEquals("line 9: unknown sample 'a'", error("```kotlin namespace=a.x\nfun main() {}\n```\n\n```kotlin namespace=a.y\nfun main() {}\n```\n\n```text output=a\n```\n"))
    }

    @Test
    fun appModuleErrors() {
        val lib = "```yaml module\nproduct: jvm/lib\n```\n\n```kotlin\nval x = 1\n```\n\n"
        assertEquals("line 9: sample '_root' has no app module", error(lib + "```text output\n```\n"))
        val twoApps = "```yaml module=a\nproduct: jvm/app\n```\n\n```yaml module=b\nproduct: jvm/app\n```\n\n```kotlin module=b\nfun main() {}\n```\n\n"
        assertEquals("line 13: sample '_root' has several app modules (a, b): add module=", error(twoApps + "```text output\n```\n"))
        assertEquals("line 13: 'c' is not an app module of sample '_root'", error(twoApps + "```text output module=c\n```\n"))
        assertEquals(listOf(Triple("_root", "a", 13), Triple("_root", "b", 16)), recorded(twoApps + "```text output module=a\n```\n\n```text output=_root module=b\n```\n"))
    }

    @Test
    fun recordedTwiceFails() {
        assertEquals(
            "line 8: output of sample '_root' [app] is already recorded at line 5",
            error("```kotlin\nfun main() {}\n```\n\n```text output\n```\n\n```text output=_root\n```\n"),
        )
    }

    @Test
    fun normalizeIgnoresTrailingSpaceAndBlankLines() {
        assertEquals(listOf("a"), normalize(listOf("a  ", "", "")))
        assertEquals(emptyList(), normalize(listOf("")))
        assertEquals(listOf("", " a", "b"), normalize(listOf("", " a", "b\r")))
    }

    @Test
    fun diffShowsChanges() {
        assertEquals(listOf("  a", "- b", "+ c"), lineDiff(listOf("a", "b"), listOf("a", "c")))
        assertEquals(listOf("+ x"), lineDiff(emptyList(), listOf("x")))
        assertEquals(listOf("  a", "  b"), lineDiff(listOf("a", "b"), listOf("a", "b")))
    }

    @Test
    fun rewriteKeepsCrlfAndIndent() {
        val text = "﻿Intro\r\n\r\n- item\r\n\r\n  ```text output\r\n  old\r\n  stale\r\n  ```\r\n\r\n```text output\r\n```\r\n"
        val doc = parseDocument(text)
        val (listed, empty) = doc.outputs
        assertEquals(
            "﻿Intro\r\n\r\n- item\r\n\r\n  ```text output\r\n  new\r\n\r\n  lines\r\n  ```\r\n\r\n```text output\r\nx\r\n```\r\n",
            rewriteOutputs(text, mapOf(listed to listOf("new", "", "lines"), empty to listOf("x"))),
        )
        val lf = "```text output\nold\n```\n"
        assertEquals("```text output\n```\n", rewriteOutputs(lf, mapOf(parseDocument(lf).outputs.single() to emptyList())))
    }

    @Test
    fun fenceConflictDetected() {
        val block = parseDocument("```text output\n```\n").outputs.single()
        assertTrue(closesFence(block, listOf("a", "````")))
        assertTrue(closesFence(block, listOf("```")))
        assertFalse(closesFence(block, listOf("``", "~~~", "``` x")))
    }

    @Test
    fun rewriteKeepsEachLinesOwnTerminator() {
        val text = "a\n```text output\r\nold\r\n```\nb\n"
        assertEquals("a\n```text output\r\nx\r\ny\r\n```\nb\n", rewriteOutputs(text, mapOf(parseDocument(text).outputs.single() to listOf("x", "y"))))
    }

    @Test
    fun documentIsNotWrittenWhenChangedMeanwhile() {
        val file = createTempFile("ktcmdr", ".kt.md")
        file.writeText("edited by someone\n")
        assertEquals("changed while update was running: rerun update", writeDocument(file, "original\n", "updated\n"))
        assertEquals("edited by someone\n", file.readText())
        file.writeText("original\n")
        assertNull(writeDocument(file, "original\n", "updated\n"))
        assertEquals("updated\n", file.readText())
        file.toFile().setWritable(false)
        assertNotNull(writeDocument(file, "updated\n", "again\n"))
    }

    @Test
    fun linesAfterRewrite() {
        val text = "```kotlin\nfun main() {}\n```\n\n```text output\nold\n```\n\n```kotlin namespace=b\nfun main() {}\n```\n\n```text output\n```\n"
        val (first, second) = parseDocument(text).outputs
        val replacements = mapOf(first to listOf("one", "two", "three"))
        assertEquals(3, lineAfterRewrite(3, replacements), "before the block")
        assertEquals(5, lineAfterRewrite(5, replacements), "the block's own fence")
        assertEquals(second.line + 2, lineAfterRewrite(second.line, replacements), "after a block that grew by two")
        assertEquals(second.line - 1, lineAfterRewrite(second.line, mapOf(first to emptyList())), "after a block that shrank")
        val rewritten = parseDocument(rewriteOutputs(text, replacements)).outputs[1].line
        assertEquals(rewritten, lineAfterRewrite(second.line, replacements))
    }
}
