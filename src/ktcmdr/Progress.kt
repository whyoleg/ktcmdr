package ktcmdr

/** Most columns the progress line takes, its `│ ` included: the terminal's width can't be read from the JVM. */
private const val WIDTH = 80

/** The progress line's text: the followed sample's [status], the [others] running, how many are [waiting]. */
fun progressLine(status: String, others: List<String>, waiting: Int): String {
    val parts = listOfNotNull(
        status,
        others.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "also running: "),
        if (waiting > 0) "$waiting waiting" else null,
    )
    val line = parts.joinToString(" · ")
    val room = WIDTH - "│ ".length
    return if (line.length <= room) line else line.take(room - 1) + "…"
}

/**
 * Progress of samples running in parallel, drawn with [show] (`""` clears it). Only the followed sample's progress
 * is drawn, and only between [follow] and [pause], so it never lands inside a frame being printed.
 */
class Progress(private val show: (String) -> Unit) {
    private val waiting = mutableSetOf<Any>()
    private val running = LinkedHashMap<Any, Pair<String, String>>()
    private val finished = mutableSetOf<Any>()
    private var followed: Any? = null

    @Synchronized
    fun queued(key: Any) {
        waiting += key
        redraw()
    }

    @Synchronized
    fun update(key: Any, name: String, status: String) {
        waiting -= key
        running[key] = name to status
        redraw()
    }

    @Synchronized
    fun done(key: Any) {
        waiting -= key
        running -= key
        finished += key
        redraw()
    }

    @Synchronized
    fun follow(key: Any) {
        followed = key
        redraw()
    }

    @Synchronized
    fun pause() {
        if (followed == null) return
        followed = null
        show("")
    }

    /** Draws the followed sample's line; nothing once it finished, as its frame is about to be printed. */
    private fun redraw() {
        val key = followed ?: return
        if (key in finished) return
        val status = running[key]?.second ?: "starting…"
        show(progressLine(status, running.filterKeys { it != key }.values.map { it.first }, waiting.count { it != key }))
    }
}
