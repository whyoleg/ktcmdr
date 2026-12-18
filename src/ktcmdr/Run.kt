package ktcmdr

import java.nio.file.Path

/** One app module's run: its exit code and output (toolchain noise removed). */
data class AppRun(val module: String, val exitCode: Int, val output: List<String>)

/** A sample's build ([buildExit], [buildLog]) and, if it built, the runs of its app modules. */
data class SampleRun(val buildExit: Int, val buildLog: List<String>, val apps: List<AppRun>)

/**
 * Builds and runs the sample project in [dir]: one `kotlin run` per app (it builds what it runs), or `kotlin build`
 * when there is no app. A run that failed before reaching the app is the sample's build failure, with its log.
 */
fun runSample(dir: Path, apps: List<String>, multiModule: Boolean, progress: (String) -> Unit): SampleRun {
    if (apps.isEmpty()) {
        progress("building…")
        val (built, log) = runKotlin(dir, listOf("build"))
        return SampleRun(built, log, emptyList())
    }
    val runs = mutableListOf<AppRun>()
    for (app in apps) {
        progress("running $app…")
        // a single-module project's module is named after its directory, so it runs without --module
        val (code, lines) = runKotlin(dir, listOf("--log-level=off", "run") + if (multiModule) listOf("--module=$app") else emptyList())
        if (code != 0 && !appRan(lines)) return SampleRun(code, lines, emptyList())
        runs += AppRun(app, code, appOutput(lines))
    }
    return SampleRun(0, emptyList(), runs)
}
