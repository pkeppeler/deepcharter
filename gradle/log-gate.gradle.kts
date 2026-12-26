// Run-log gate (#1561): playtests found missing particle textures (#1297) and vanilla's force-send line (#1295) days late because nothing
// read the log. runGameTest and runClientGameTest are each finalized by a scan of their run's logs, so it runs whether the tests passed or
// not and Gradle shows both failures. A line of MARKERS fails it unless gradle/log-gate-allow.txt (its header has the format) names it.
//
// The run task empties the run's logs/ first, so every file there is this run's: latest.log, and the dated *.log.gz that Minecraft's log4j
// rolls it into at midnight. debug.log holds the same lines and is not read. Only Minecraft's own lines count (a test that quotes one logs
// under its own name). A client log names the test running (ClientTestLog's line); a server log does not say which test logged, so it
// names the batch, and a server entry of the allow-list matches by its text alone.
//
// Not seen: a line Minecraft words differently after a version bump (a stale allow-list entry is the only sign), and a log line of ours.
// tools/tests/log_gate_check.py runs the scan over fixture trees (checkGametestFixtures in gametest.gradle.kts).
import java.util.zip.GZIPInputStream

object LogGate {
	private val MARKERS = listOf(
		"Missing texture references in model",
		"Missing textures in model",
		"Unresolved texture references in",
		"Missing particle sprites",
		"Missing model for variant",
		"standing on air - force-sending blocks below",
	)
	private val HEADER = Regex("""^\[\d\d:\d\d:\d\d] \[""")
	private val VANILLA = Regex("""^\[\d\d:\d\d:\d\d] \[[^]]*] \(Minecraft\) (.*)$""")
	private val STARTED = Regex("""\(ClientTestLog\) CLIENT-GAMETEST START (\S+)""")
	private val BATCH = Regex("""Running test environment (\S+ batch \d+)""")
	private val TRACKED = Regex("""^#\d+\s+(.+)$""")
	private const val MIN_REASON_WORDS = 3
	private const val MAX_SHOWN = 20
	private const val ANY = "*"
	const val ALLOW_LIST = "gradle/log-gate-allow.txt"

	class Entry(val line: Int, val who: String, val text: String, val tracked: Boolean) {
		/** Whether the class is a client one, by the suite's naming: a client log attributes its lines, a server log cannot. */
		val client = who.endsWith("ClientTest") || who.endsWith("Scenario")

		fun covers(hit: Hit, clientRun: Boolean): Boolean =
			hit.text.contains(text) && when {
				who == ANY -> true
				client -> clientRun && hit.test == who
				else -> !clientRun
			}
	}

	class Hit(val at: String, val test: String?, val batch: String?, val text: String)

	class Outcome(val failures: List<String>, val stale: List<String>)

	fun entries(text: String, testClasses: Set<String>, problems: MutableList<String>): List<Entry> =
		text.lines().mapIndexedNotNull { index, raw ->
			val line = raw.trim()
			if (line.isEmpty() || line.startsWith("#")) return@mapIndexedNotNull null
			val fields = line.split(Regex("\\s{2,}"), 3)
			val where = "$ALLOW_LIST:${index + 1}"
			if (fields.size < 3) {
				problems.add("$where needs three fields, two or more spaces apart: <test class or *>  <text>  <why>")
				return@mapIndexedNotNull null
			}
			val (who, words, why) = fields
			val tracked = TRACKED.find(why)
			val reason = tracked?.groupValues?.get(1) ?: why
			when {
				who == ANY && tracked == null -> problems.add("$where '*' covers any test, so it is for a tracked fault only: write #<issue> before the reason")
				who != ANY && who !in testClasses -> problems.add("$where no test class is called $who")
				reason.split(Regex("\\s+")).size < MIN_REASON_WORDS -> problems.add("$where needs a reason of at least $MIN_REASON_WORDS words")
				else -> return@mapIndexedNotNull Entry(index + 1, who, words, tracked != null)
			}
			null
		}

	/** The run's log files under {@code logs}, oldest first. */
	private fun logFiles(logs: File): List<File> {
		val rolled = logs.listFiles { f -> f.name.endsWith(".log.gz") && !f.name.startsWith("debug") }.orEmpty().sortedBy { it.name }
		return rolled + File(logs, "latest.log")
	}

	/**
	 * Judges the logs of one run. {@code full} is a run of the whole suite of its kind, the only one in which an entry that matched nothing
	 * is known to be stale; a client class that ran is known to be in any run.
	 */
	fun judge(logs: File, allowList: File, testClasses: Set<String>, clientRun: Boolean, full: Boolean): Outcome {
		val latest = File(logs, "latest.log")
		if (!latest.isFile) return Outcome(listOf("There is no log to read: $latest does not exist, so nothing says what the run logged."), emptyList())
		if (latest.length() == 0L) return Outcome(listOf("The log is empty: $latest, so nothing says what the run logged."), emptyList())

		val hits = mutableListOf<Hit>()
		val ran = mutableSetOf<String>()
		var minecraftLines = 0
		var test: String? = null
		var batch: String? = null
		for (file in logFiles(logs)) {
			val stream = if (file.name.endsWith(".gz")) GZIPInputStream(file.inputStream()) else file.inputStream()
			val lines = stream.bufferedReader().use { it.readLines() }
			lines.forEachIndexed { index, line ->
				STARTED.find(line)?.let { test = it.groupValues[1].also(ran::add) }
				val message = VANILLA.find(line)?.groupValues?.get(1) ?: return@forEachIndexed
				minecraftLines++
				BATCH.find(message)?.let { batch = it.groupValues[1] }
				if (MARKERS.none { message.contains(it) }) return@forEachIndexed
				// A texture warning goes on to list what is missing, on lines of its own.
				val rest = lines.subList(index + 1, lines.size).takeWhile { it.isNotBlank() && !HEADER.containsMatchIn(it) }
				val text = (listOf(message) + rest.map { it.trim() }).joinToString(" ")
				hits.add(Hit("${file.name}:${index + 1}", test, batch, text))
			}
		}
		if (minecraftLines == 0) {
			return Outcome(listOf("$latest holds no line of Minecraft's in the format this gate reads, so it cannot judge the run."), emptyList())
		}

		val failures = mutableListOf<String>()
		val entries = entries(if (allowList.isFile) allowList.readText() else "", testClasses, failures)
		val used = mutableSetOf<Entry>()
		val refused = hits.filter { hit ->
			val covering = entries.filter { it.covers(hit, clientRun) }
			used.addAll(covering)
			covering.isEmpty()
		}
		val grouped = refused.groupBy { hit ->
			val during = when {
				!clientRun -> "in server batch ${hit.batch ?: "none yet"} (a server log does not say which test)"
				hit.test == null -> "before any test"
				else -> "during ${hit.test}"
			}
			during to hit.text
		}
		grouped.entries.take(MAX_SHOWN).forEach { (key, same) ->
			val times = if (same.size > 1) ", ${same.size} times" else ""
			failures.add("${same.first().at} ${key.first}$times:\n      ${key.second}")
		}
		if (grouped.size > MAX_SHOWN) failures.add("and ${grouped.size - MAX_SHOWN} more")

		val stale = entries.filter { entry ->
			entry !in used && when {
				entry.who == ANY -> full
				entry.client -> clientRun && entry.who in ran
				else -> !clientRun && full
			}
		}.map { "$ALLOW_LIST:${it.line} is stale: ${it.who} logged no line holding '${it.text}' in this run; delete it" }
		return Outcome(failures, stale)
	}

	fun failureMessage(logs: File, failures: List<String>): String =
		"The run's log ($logs) holds lines that mean a fault a player would see:\n  " + failures.joinToString("\n  ") +
			"\nFix the fault. A test that provokes the line on purpose, or a known fault with an open issue, takes a line in $ALLOW_LIST:\n" +
			"  <test class>  <text the line holds>  <why>\n  <test class or *>  <text the line holds>  #<issue> <why>"
}

// The fixture trees' door (checkGametestFixtures in gametest.gradle.kts): the logs/ directory, log-gate-allow.txt, run.properties
// (kind=client|server, full=true|false) and the .java files that stand for the test classes. Returns the failures and the stale entries.
val logGateFixture: (File) -> Pair<String, String> = { root ->
	val files = root.walkTopDown().toList()
	val run = files.single { it.name == "run.properties" }
	val settings = run.readLines().associate { it.substringBefore('=') to it.substringAfter('=') }
	val logs = File(run.parentFile, "logs")
	val classes = files.filter { it.extension == "java" }.map { it.nameWithoutExtension }.toSet()
	val outcome = LogGate.judge(logs, File(run.parentFile, "log-gate-allow.txt"), classes, settings["kind"] == "client", settings["full"] == "true")
	val failed = if (outcome.failures.isEmpty()) "" else LogGate.failureMessage(logs, outcome.failures)
	failed to outcome.stale.joinToString("\n")
}
extra["logGateFixture"] = logGateFixture

/** Finalizes {@code runTask} with the scan of its run directory's logs. {@code narrowedBy} is empty only for a run of the whole suite. */
fun scanAfter(runTask: String, runDir: String, clientRun: Boolean, narrowedBy: List<Provider<String>>) {
	val logDir = layout.buildDirectory.dir("run/$runDir/logs")
	val scan = tasks.register("scan${runTask.replaceFirstChar { it.uppercase() }}Log") {
		group = "verification"
		description = "Fails when the log of $runTask holds a line that means a fault a player would see."
		val allowList = file(LogGate.ALLOW_LIST)
		val testSources = fileTree("src/gametest/java") { include("**/*.java") }
		val narrowed = narrowedBy
		val client = clientRun
		doLast {
			val logs = logDir.get().asFile
			val full = narrowed.all { it.getOrElse("").isEmpty() }
			val outcome = LogGate.judge(logs, allowList, testSources.files.map { it.nameWithoutExtension }.toSet(), client, full)
			outcome.stale.forEach { logger.warn(it) }
			if (outcome.failures.isNotEmpty()) throw GradleException(LogGate.failureMessage(logs, outcome.failures))
		}
	}
	tasks.matching { it.name == runTask }.configureEach {
		val old = logDir
		doFirst { old.get().asFile.deleteRecursively() }
		finalizedBy(scan)
	}
}

scanAfter(
	"runGameTest", "gameTest", false,
	listOf(
		providers.gradleProperty("gametestClasses"),
		providers.gradleProperty("gametestShard"),
		// tools/gametest.sh names one test or a prefix this way.
		providers.environmentVariable("JAVA_TOOL_OPTIONS").map { if ("fabric-api.gametest.filter" in it) it else "" },
	),
)
scanAfter(
	"runClientGameTest", "clientGameTest", true,
	listOf(providers.gradleProperty("clientTests"), providers.gradleProperty("clientShard"), providers.environmentVariable("DEEPCHARTER_EVIDENCE")),
)
