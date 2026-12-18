import ktcmdr.*
import kotlin.test.*

class SamplesTest {
    private fun kt(attrs: String = "", code: String) = "```kotlin $attrs\n$code\n```\n\n"
    private fun yaml(attrs: String = "", code: String) = "```yaml $attrs\n$code\n```\n\n"
    private fun doc(vararg blocks: String) = parseDocument(blocks.joinToString(""))
    private fun textFiles(leaf: Leaf) = leafFiles(leaf).mapValues { it.value.text }
    private fun block(code: String, line: Int) = Part.Code(Lang.KOTLIN, code, emptyMap(), line)

    @Test
    fun singleSampleWithoutMarkers() {
        val leaves = leaves(doc(kt(code = "val x = 1"), kt(code = "fun main() = println(x)")))
        val leaf = leaves.single()
        assertEquals("", leaf.namespace)
        assertEquals("_root", leaf.dirName)
        assertEquals(2, leaf.blocks.size)
        assertSame(leaf.blocks.last(), leaf.after)
    }

    @Test
    fun namespacesInheritRootAndAncestors() {
        val d = doc(
            kt(code = "import a.A"),
            kt("namespace=time", "fun now() = 1"),
            kt("namespace=time.intro", "fun main() = println(now())"),
            kt("namespace=time.advanced", "fun main() = println(now() + 1)"),
        )
        val leaves = leaves(d)
        assertEquals(listOf("time.intro", "time.advanced"), leaves.map { it.namespace })
        assertEquals(listOf("import a.A", "fun now() = 1", "fun main() = println(now())"), leaves[0].blocks.map { it.code })
    }

    @Test
    fun ancestorOnlyNamespaceIsNotALeaf() {
        val leaves = leaves(doc(kt(code = "val x = 1"), kt("namespace=a.b", "fun main() {}")))
        assertEquals(listOf("a.b"), leaves.map { it.namespace })
        assertEquals(2, leaves.single().blocks.size)
    }

    @Test
    fun leafRunsAfterLastInheritedBlock() {
        val d = doc(
            kt("namespace=a.x", "fun main() = println(shared())"),
            kt("namespace=a", "fun shared() = 1"),
        )
        val leaf = leaves(d).single()
        assertEquals("fun shared() = 1", leaf.after.code)
    }

    @Test
    fun leavesAreOrderedByWhereTheyEnd() {
        val d = doc(kt("namespace=b", "fun main() {}"), kt("namespace=a", "fun main() {}"))
        assertEquals(listOf("b", "a"), leaves(d).map { it.namespace })
    }

    @Test
    fun badNamespaceFails() {
        val e = assertFailsWith<DocumentError> { leaves(doc(kt("namespace=a.1b", "fun main() {}"))) }
        assertEquals("line 1: invalid namespace 'a.1b'", e.message)
    }

    @Test
    fun defaultModuleIsJvmApp() {
        val files = textFiles(leaves(doc(kt(code = "fun main() {}"))).single())
        assertEquals(mapOf("module.yaml" to "product: jvm/app\n", "src/main.kt" to "fun main() {}\n"), files)
        assertEquals(listOf("app"), appModules(leaves(doc(kt(code = "fun main() {}"))).single()))
    }

    @Test
    fun yamlWithoutModuleIsProse() {
        val files = textFiles(leaves(doc(yaml(code = "product: jvm/lib"), kt(code = "fun main() {}"))).single())
        assertEquals(mapOf("module.yaml" to "product: jvm/app\n", "src/main.kt" to "fun main() {}\n"), files)
    }

    @Test
    fun oneModuleIsSingleModuleProject() {
        val app = leaves(doc(yaml("module", "product: jvm/app\nsettings: {}"), kt("module", "fun main() {}"))).single()
        assertEquals(mapOf("module.yaml" to "product: jvm/app\nsettings: {}\n", "src/main.kt" to "fun main() {}\n"), textFiles(app))
        assertEquals(listOf("app"), appModules(app))
        val lib = leaves(doc(yaml("module=calc", "product: jvm/lib"), kt(code = "val x = 1"))).single()
        assertEquals(mapOf("module.yaml" to "product: jvm/lib\n", "src/calc.kt" to "val x = 1\n"), textFiles(lib))
        assertEquals(emptyList(), appModules(lib))
    }

    @Test
    fun multiModule() {
        val d = doc(
            yaml("module=shared", "product: jvm/lib"),
            kt("module=shared", "fun greeting() = \"hi\""),
            yaml("module=jvm-app", "product: jvm/app\ndependencies:\n  - ../shared"),
            kt("module=jvm-app", "fun main() = println(greeting())"),
        )
        val files = textFiles(leaves(d).single())
        assertEquals("modules:\n  - jvm-app\n  - shared\n", files["project.yaml"])
        assertEquals("fun greeting() = \"hi\"\n", files["shared/src/shared.kt"])
        assertEquals("fun main() = println(greeting())\n", files["jvm-app/src/main.kt"])
        assertEquals(listOf("jvm-app"), appModules(leaves(d).single()))
    }

    @Test
    fun yamlBlocksConcatenate() {
        val d = doc(yaml("module=m", "product: jvm/app"), yaml("namespace=x module=m", "settings: {}"), kt("namespace=x", "fun main() {}"))
        val leaf = leaves(d).single()
        val yaml = leafFiles(leaf).getValue("module.yaml")
        assertEquals("product: jvm/app\n\nsettings: {}\n", yaml.text)
        assertEquals(listOf(2, null, 6), yaml.origins.map { it?.line })
        assertEquals(listOf("m"), appModules(leaf))
    }

    @Test
    fun blockNeedsModuleWhenSeveral() {
        val d = doc(yaml("module=a", "product: jvm/lib"), yaml("module=b", "product: jvm/app"), kt(code = "fun main() {}"))
        val e = assertFailsWith<DocumentError> { textFiles(leaves(d).single()) }
        assertEquals("line 9: sample has several modules (a, b): add module= to this block", e.message)
    }

    @Test
    fun unknownModuleFails() {
        val e = assertFailsWith<DocumentError> { textFiles(leaves(doc(kt("module=nope", "fun main() {}"))).single()) }
        assertEquals("line 1: module 'nope' is not defined for this sample", e.message)
    }

    @Test
    fun platformSourceSets() {
        val d = doc(
            yaml("module=lib", "product:\n  type: lib\n  platforms: [jvm, macosArm64]"),
            kt("module=lib", "expect fun platform(): String"),
            kt("module=lib platform=jvm", "actual fun platform() = \"jvm\""),
            yaml("module=app", "product: jvm/app"),
            kt("module=app", "fun main() = println(platform())"),
        )
        val files = textFiles(leaves(d).single())
        assertEquals("expect fun platform(): String\n", files["lib/src/lib.kt"])
        assertEquals("actual fun platform() = \"jvm\"\n", files["lib/src@jvm/lib.jvm.kt"])
        assertEquals("fun main() = println(platform())\n", files["app/src/main.kt"])
    }

    @Test
    fun importsHoistedAndDeduped() {
        assertEquals(
            "import a.A\nimport b.B\n\nval x = A()\n\nval y = B()\nimport c.C\n",
            kotlinFile(listOf(block("import a.A\n\nimport b.B\nval x = A()", 1), block("import a.A\nval y = B()\nimport c.C", 7))).text,
        )
        assertEquals("val x = 1\n", kotlinFile(listOf(block("val x = 1", 1))).text)
    }

    @Test
    fun kotlinFileKeepsOrigins() {
        val file = kotlinFile(listOf(block("import a.A\nval x = 1", 3), block("import a.A\nfun main() {}", 9)))
        assertEquals("import a.A\n\nval x = 1\n\nfun main() {}\n", file.text)
        assertEquals(listOf(4, null, 5, null, 11), file.origins.map { it?.line })
    }

    @Test
    fun indentedBlockOriginsCarryTheIndent() {
        val d = parseDocument("1. Step\n\n   ```kotlin\n   fun main() {}\n   ```\n")
        assertEquals(listOf(Origin(4, 3)), kotlinFile(d.blocks).origins)
    }

    @Test
    fun yamlFileKeepsOriginsAndDefaultsHaveNone() {
        val withYaml = leafFiles(leaves(doc(yaml("module", "product: jvm/app\nsettings: {}"), kt(code = "fun main() {}"))).single())
        assertEquals(listOf(Origin(2, 0), Origin(3, 0)), withYaml.getValue("module.yaml").origins)
        assertEquals(listOf(Origin(7, 0)), withYaml.getValue("src/main.kt").origins)
        val default = leafFiles(leaves(doc(kt(code = "fun main() {}"))).single())
        assertEquals(listOf(null), default.getValue("module.yaml").origins)
    }

    @Test
    fun isAppDetection() {
        assertTrue(isApp("product: jvm/app"))
        assertTrue(isApp("product: macos/app\n"))
        assertTrue(isApp("product: \"jvm/app\""))
        assertTrue(isApp("settings: {}\nproduct:\n  type: jvm/app\n# comment\n  platforms: [jvm]"))
        assertTrue(isApp("product: { type: macos/app }"))
        assertFalse(isApp("product: jvm/lib"))
        assertFalse(isApp("product:\n  type: lib\n  platforms: [jvm]\nsettings:\n  type: jvm/app"))
        assertFalse(isApp("product: { type: lib }"))
    }

    @Test
    fun noExecutableBlocksMeansNoSamples() {
        assertEquals(emptyList(), leaves(parseDocument("Just prose.\n\n```bash\necho hi\n```\n")))
    }

    @Test
    fun invalidModuleOrPlatformFails() {
        for ((attrs, message) in listOf(
            "module=../x" to "line 1: invalid module '../x'",
            "module=build" to "line 1: invalid module 'build'",
            "platform=a/b" to "line 1: invalid platform 'a/b'",
        )) {
            val e = assertFailsWith<DocumentError> { leaves(doc(kt(attrs, "fun main() {}"))) }
            assertEquals(message, e.message)
        }
    }

    @Test
    fun projectDirNamesDontCollide() {
        assertEquals("main.kt.md", projectDirName("main.kt.md"))
        val names: List<String> = listOf("a.b.kt.md", "a-b.kt.md", "a_b.kt.md", "a b.kt.md", "a_20b.kt.md").map { projectDirName(it) }
        assertEquals(names.size, names.toSet().size, names.toString())
        assertTrue(names.all { Regex("[A-Za-z0-9._-]+").matches(it) }, names.toString())
    }

    @Test
    fun emptyYamlBlocksAddNothing() {
        val only = leafFiles(leaves(doc(yaml("module", ""), kt(code = "fun main() {}"))).single())
        assertEquals("\n", only.getValue("module.yaml").text)
        val mixed = leafFiles(leaves(doc(yaml("module", "product: jvm/app"), yaml("module", "  "), kt(code = "fun main() {}"))).single())
        assertEquals("product: jvm/app\n", mixed.getValue("module.yaml").text)
    }

    @Test
    fun platformBlocksNeedAMultiplatformModule() {
        val d = doc(kt(code = "fun common() = 1"), kt("platform=jvm", "fun main() = println(common())"))
        val e = assertFailsWith<DocumentError> { leafFiles(leaves(d).single()) }
        assertEquals(
            "line 5: module 'app' is an app, and apps have a single platform: platform= is only for multiplatform library modules",
            e.message,
        )
    }
}
