import ktcmdr.*
import kotlin.test.*

class ProgressTest {
    @Test
    fun composesProgressLine() {
        assertEquals("building…", progressLine("building…", emptyList(), 0))
        assertEquals("running app… · 3 waiting", progressLine("running app…", emptyList(), 3))
        assertEquals(
            "running app… · also running: closing, producers · 4 waiting",
            progressLine("running app…", listOf("closing", "producers"), 4),
        )
        val long = progressLine("running app…", (1..20).map { "sample$it" }, 0)
        assertEquals(78, long.length)
        assertTrue(long.startsWith("running app… · also running: sample1, sample2"))
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun drawsOnlyWhileFollowing() {
        val shown = mutableListOf<String>()
        val progress = Progress { shown += it }
        progress.queued("a")
        progress.queued("b")
        progress.update("a", "basics", "running app…")
        assertEquals(emptyList<String>(), shown, "nothing is followed yet: a frame may be printing")
        progress.follow("a")
        progress.update("b", "closing", "running app…")
        progress.done("b")
        progress.pause()
        progress.update("a", "basics", "still")
        assertEquals(
            listOf("running app… · 1 waiting", "running app… · also running: closing", "running app…", ""),
            shown,
        )
    }

    @Test
    fun finishedSampleDrawsNothingAndUnstartedOneIsStarting() {
        val shown = mutableListOf<String>()
        val progress = Progress { shown += it }
        progress.queued("a")
        progress.queued("b")
        progress.follow("a")
        progress.update("a", "basics", "running app…")
        progress.done("a")
        progress.update("b", "closing", "running app…")
        progress.pause()
        progress.follow("b")
        progress.pause()
        progress.queued("c")
        progress.follow("c")
        assertEquals(
            listOf("starting… · 1 waiting", "running app… · 1 waiting", "", "running app…", "", "starting… · also running: closing"),
            shown,
        )
    }
}
