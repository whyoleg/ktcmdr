import ktcmdr.*
import kotlin.test.*

class DocumentTest {
    private fun code(lang: Lang, code: String, line: Int, vararg attrs: Pair<String, String>) =
        Part.Code(lang, code, attrs.toMap(), line)

    @Test
    fun parsesBlocksInOrder() {
        val doc = parseDocument("Intro\n\n```kotlin\nfun main() {}\n```\n\nMiddle\n\n```yaml module\nproduct: jvm/app\n```\n\nEnd\n")
        assertEquals(listOf(code(Lang.KOTLIN, "fun main() {}", 3), Part.Code(Lang.YAML, "product: jvm/app", mapOf("module" to ""), 9)), doc.parts)
    }

    @Test
    fun yamlWithoutModuleIsProse() {
        val doc = parseDocument("```yaml\non: push\n```\n\n```yaml namespace=x\nkey: 1\n```\n\n```yaml module\nproduct: jvm/app\n```\n")
        assertEquals(listOf(9), doc.blocks.map { it.line })
    }

    @Test
    fun bareModuleIsApp() {
        val doc = parseDocument("```kotlin module\nfun main() {}\n```\n\n```text output module\n```\n\n```kotlin module=lib\nval x = 1\n```\n")
        assertEquals(listOf("app", "lib"), doc.blocks.map { it.module })
        assertEquals("app", doc.outputs.single().module)
        assertEquals(null, parseDocument("```kotlin\nval x = 1\n```\n").blocks.single().module)
    }

    @Test
    fun parsesAttributes() {
        val block = parseDocument("```kotlin namespace=a.b module=shared platform=jvm {title=\"x\"} flag\nval x = 1\n```\n").blocks.single()
        assertEquals(mapOf("namespace" to "a.b", "module" to "shared", "platform" to "jvm", "{title" to "\"x\"}", "flag" to ""), block.attrs)
        assertEquals("a.b", block.namespace)
        assertEquals("shared", block.module)
        assertEquals("jvm", block.platform)
        val plain = parseDocument("```kotlin\nval x = 1\n```\n").blocks.single()
        assertEquals("", plain.namespace)
        assertNull(plain.module)
        assertNull(plain.platform)
    }

    @Test
    fun frontMatterIsOptionalAndIgnored() {
        val withFm = parseDocument("---\ntitle: Hi\n---\n\nText\n\n```kotlin\nfun main() {}\n```\n")
        assertEquals(listOf<Part>(code(Lang.KOTLIN, "fun main() {}", 7)), withFm.parts)
        assertEquals(emptyList(), parseDocument("Text\n").parts)
    }

    @Test
    fun otherFencesAreIgnored() {
        assertEquals(emptyList(), parseDocument("```java\nclass A {}\n```\n```text\nhi\n```\n").parts)
    }

    @Test
    fun parsesOutputBlocks() {
        val doc = parseDocument("```kotlin\nfun main() {}\n```\n\n```text output\nhi\nthere\n```\n\n- item\n\n  ~~~~text output=a.b module=app\n  x\n  ~~~~\n")
        val (first, second) = doc.outputs
        assertEquals(Part.Output("hi\nthere", mapOf("output" to ""), 5, 5, 7, 0, '`', 3), first)
        assertNull(first.sample)
        assertNull(first.module)
        assertEquals(Part.Output("x", mapOf("output" to "a.b", "module" to "app"), 12, 12, 13, 2, '~', 4), second)
        assertEquals("a.b", second.sample)
        assertEquals("app", second.module)
        assertEquals(listOf(Part.Code::class, Part.Output::class, Part.Output::class), doc.parts.map { it::class })
    }

    @Test
    fun kotlinAndYamlBlocksAreNeverOutputs() {
        val doc = parseDocument("```kotlin output\nfun main() {}\n```\n")
        assertEquals(1, doc.blocks.size)
        assertEquals(emptyList(), doc.outputs)
    }

    @Test
    fun emptyAndUnclosedOutputBlocks() {
        val empty = parseDocument("```text output\n```\n").outputs.single()
        assertEquals("", empty.code)
        assertEquals(1 to 1, empty.contentStart to empty.contentEnd)
        val unclosed = parseDocument("```text output\na\n").outputs.single()
        assertEquals(1 to 3, unclosed.contentStart to unclosed.contentEnd) // runs to the end of the document
    }

    private fun codes(md: String) = parseDocument(md).blocks

    @Test
    fun fourBacktickOuterFenceHidesInnerKotlin() {
        val blocks = codes("````markdown\n```kotlin\nfun main() { println(1) }\n```\n````\n\n```kotlin\nfun main() { println(2) }\n```\n")
        assertEquals(listOf("fun main() { println(2) }"), blocks.map { it.code })
    }

    @Test
    fun fourBacktickKotlinFenceClosesOnFourBackticks() {
        val blocks = codes("````kotlin\nval s = \"```\"\n```\nfun main() {}\n````\n")
        assertEquals(listOf("val s = \"```\"\n```\nfun main() {}"), blocks.map { it.code })
    }

    @Test
    fun tildeFenceHidesInnerKotlin() {
        assertEquals(emptyList(), codes("~~~markdown\n```kotlin\nfun main() {}\n```\n~~~\n"))
    }

    @Test
    fun fourSpaceIndentIsNotAFence() {
        assertEquals(emptyList(), codes("Text\n\n    ```kotlin\n    fun main() {}\n    ```\n"))
    }

    @Test
    fun indentedFenceContentLosesTheFenceIndent() {
        val block = codes("1. Step:\n\n   ```yaml module\n   product: jvm/app\n     nested: x\n   ```\n").single()
        assertEquals("product: jvm/app\n  nested: x", block.code)
    }

    @Test
    fun outputMarkerWithoutLanguageWord() {
        val outputs = parseDocument("```output\nx\n```\n\n``` output=a.b module=m\ny\n```\n").outputs
        assertEquals(listOf(null to null, "a.b" to "m"), outputs.map { it.sample to it.module })
        assertEquals(listOf("x", "y"), outputs.map { it.code })
    }
}
