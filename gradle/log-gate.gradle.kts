// Run-log gate (#1561): runGameTest and runClientGameTest are each finalized by a scan of their run's logs, so it runs whether the tests
// passed or not and Gradle shows both failures. A line of src/gametest/resources/log-gate-markers.txt fails it unless
// gradle/log-gate-allow.txt (its header has the format) names it.
//
// The run's logs/ is deleted before the run task, so every file there is this run's: latest.log, and the dated *.log.gz that Minecraft's log4j
// rolls it into at midnight. debug.log holds the same lines and is not read. Only Minecraft's own lines count (a test that quotes one logs
// under its own name). A client log names the test running (ClientTestLog's line); a server log does not say which test logged, so it
// names the batch, and a server entry of the allow-list matches by its text alone.
//
// Not seen: a log line of ours. A line Minecraft words differently after a version bump fails ScannerTexturesClientTest (LogGateMarkers).
// tools/tests/log_gate_check.py runs the scan over fixture trees (checkGametestFixtures in gametest.gradle.kts).
import groovy.json.JsonSlurper
import java.util.zip.GZIPInputStream

object LogGate {
	private val HEADER = Regex("""^\[\d\d:\d\d:\d\d] \[""")
	private val VANILLA = Regex("""^\[\d\d:\d\d:\d\d] \[[^]]*] \(Minecraft\) (.*)$""")
	private val STARTED = Regex("""\(ClientTestLog\) CLIENT-GAMETEST START (\S+)""")
	private val BATCH = Regex("""Running test environment (\S+ batch \d+)""")
	private val TRACKED = Regex("""^#\d+\s+(.+)$""")
	private const val MIN_REASON_WORDS = 3
	private const val MAX_SHOWN = 20
	// A texture warning lists what is missing on a few lines of its own; an error's stack trace is not wanted whole.
	private const val MAX_FOLLOWING = 8
	private const val ANY = "*"
	const val ALLOW_LIST = "gradle/log-gate-allow.txt"
	const val MARKER_LIST = "src/gametest/resources/log-gate-markers.txt"

	/** {@code client}: whether the class runs as a client test or a scenario; a client log attributes its lines, a server log cannot. */
	class Entry(val line: Int, val who: String, val text: String, val client: Boolean) {
		fun covers(hit: Hit, clientRun: Boolean): Boolean =
			hit.text.contains(text) && when {
				who == ANY -> true
				client -> clientRun && hit.test == who
				else -> !clientRun
			}
	}

	class Hit(val at: String, val test: String?, val batch: String?, val text: String)

	/** {@code problems}: why the run cannot be judged, or an entry of the list that is malformed. {@code faults}: the lines that fail it. */
	class Outcome(val problems: List<String>, val faults: List<String>, val stale: List<String>)

	/** Whether {@code name}, or a class it extends, is a client GameTest or an evidence scenario, by its source. */
	private fun isClient(name: String, sources: Map<String, String>, seen: Set<String> = emptySet()): Boolean {
		val source = sources[name] ?: return false
		val declared = Regex("""(?m)^(?:(?:public|final|abstract)\s+)*class\s+${Regex.escape(name)}\b([^{]*)\{""")
		val header = declared.find(source)?.groupValues?.get(1) ?: return false
		if ("FabricClientGameTest" in header || "EvidenceScenario" in header) return true
		val parent = Regex("""\bextends\s+(\w+)""").find(header)?.groupValues?.get(1) ?: return false
		return parent !in seen && isClient(parent, sources, seen + name)
	}

	/** The markers of the list's text as patterns: each format string, with {@code {}} standing for any text. */
	private fun markers(text: String): List<Regex> =
		text.lines().filter { it.isNotBlank() && !it.startsWith("#") }.map { line ->
			val format = line.split(Regex("\\s{2,}"), 2)[1].trim()
			Regex(format.split("{}").joinToString(".*?") { Regex.escape(it) })
		}

	fun entries(text: String, sources: Map<String, String>, problems: MutableList<String>): List<Entry> =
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
				who != ANY && who !in sources -> problems.add("$where no test class is called $who")
				reason.split(Regex("\\s+")).size < MIN_REASON_WORDS -> problems.add("$where needs a reason of at least $MIN_REASON_WORDS words")
				else -> return@mapIndexedNotNull Entry(index + 1, who, words, isClient(who, sources))
			}
			null
		}

	/** The run's log files under {@code logs}, oldest first. */
	private fun logFiles(logs: File): List<File> {
		val rolled = logs.listFiles { f -> f.name.endsWith(".log.gz") && !f.name.startsWith("debug") }.orEmpty().sortedBy { it.name }
		return rolled + File(logs, "latest.log")
	}

	/**
	 * Judges the logs of one run. An entry that matched nothing is known to be stale when its class ran: a client class by its line in a
	 * client log, a server class by being in {@code selected}, the server classes this run took. A {@code *} entry is known to be stale
	 * only in a {@code full} run, one of the whole suite of its kind.
	 */
	fun judge(
		logs: File,
		allowList: File,
		markerList: File,
		sources: Map<String, String>,
		clientRun: Boolean,
		full: Boolean,
		selected: Set<String>,
	): Outcome {
		val markers = if (markerList.isFile) markers(markerList.readText()) else emptyList()
		if (markers.isEmpty()) return Outcome(listOf("$MARKER_LIST lists no line to read the log for."), emptyList(), emptyList())
		val latest = File(logs, "latest.log")
		if (!latest.isFile) return Outcome(listOf("There is no log to read: $latest does not exist, so nothing says what the run logged."), emptyList(), emptyList())
		if (latest.length() == 0L) return Outcome(listOf("The log is empty: $latest, so nothing says what the run logged."), emptyList(), emptyList())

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
				if (markers.none { it.containsMatchIn(message) }) return@forEachIndexed
				// A texture warning goes on to list what is missing, on lines of its own.
				val rest = lines.subList(index + 1, lines.size).takeWhile { it.isNotBlank() && !HEADER.containsMatchIn(it) }
					.take(MAX_FOLLOWING)
				val text = (listOf(message) + rest.map { it.trim() }).joinToString(" ")
				hits.add(Hit("${file.name}:${index + 1}", test, batch, text))
			}
		}
		if (minecraftLines == 0) {
			return Outcome(listOf("$latest holds no line of Minecraft's in the format this gate reads, so it cannot judge the run."), emptyList(), emptyList())
		}

		val problems = mutableListOf<String>()
		val entries = entries(if (allowList.isFile) allowList.readText() else "", sources, problems)
		val faults = mutableListOf<String>()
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
			faults.add("${same.first().at} ${key.first}$times:\n      ${key.second}")
		}
		if (grouped.size > MAX_SHOWN) faults.add("and ${grouped.size - MAX_SHOWN} more")

		val stale = entries.filter { entry ->
			entry !in used && when {
				entry.who == ANY -> full
				entry.client -> clientRun && entry.who in ran
				else -> !clientRun && entry.who in selected
			}
		}.map { "$ALLOW_LIST:${it.line} is stale: ${it.who} logged no line holding '${it.text}' in this run; delete it" }
		return Outcome(problems, faults, stale)
	}

	/** What fails the run, or nothing. Only a line that means a fault is told to be fixed or listed. */
	fun failureMessage(logs: File, outcome: Outcome): String? {
		val parts = mutableListOf<String>()
		if (outcome.problems.isNotEmpty()) {
			parts.add("The run-log scan found:\n  " + outcome.problems.joinToString("\n  "))
		}
		if (outcome.faults.isNotEmpty()) {
			parts.add(
				"The run's log ($logs) holds lines that mean a fault a player would see:\n  " + outcome.faults.joinToString("\n  ") +
					"\nFix the fault. A test that provokes the line on purpose, or a known fault with an open issue, takes a line in $ALLOW_LIST:\n" +
					"  <test class>  <text the line holds>  <why>\n  <test class or *>  <text the line holds>  #<issue> <why>",
			)
		}
		return parts.joinToString("\n").ifEmpty { null }
	}
}

// The fixture trees' door (checkGametestFixtures in gametest.gradle.kts): the logs/ directory, log-gate-allow.txt, run.properties
// (kind=client|server, full=true|false, selected=Class,...) and the .java files that stand for the test sources. The markers are the
// shipped ones, unless the tree brings its own list. Returns the failure message and the stale entries.
val logGateFixture: (File) -> Pair<String, String> = file(LogGate.MARKER_LIST).let { shippedMarkers ->
	{ root: File ->
		val files = root.walkTopDown().toList()
		val run = files.single { it.name == "run.properties" }
		val settings = run.readLines().associate { it.substringBefore('=') to it.substringAfter('=') }
		val logs = File(run.parentFile, "logs")
		val sources = files.filter { it.extension == "java" }.associate { it.nameWithoutExtension to it.readText() }
		val outcome = LogGate.judge(
			logs, File(run.parentFile, "log-gate-allow.txt"), File(run.parentFile, "log-gate-markers.txt").takeIf { it.isFile } ?: shippedMarkers, sources,
			settings["kind"] == "client", settings["full"] == "true", settings.getValue("selected").split(",").toSet(),
		)
		val failed = LogGate.failureMessage(logs, outcome).orEmpty()
		failed to outcome.stale.joinToString("\n")
	}
}
extra["logGateFixture"] = logGateFixture

/**
 * Deletes {@code runTask}'s logs before it and scans them after it. {@code narrowedBy} is empty only for a run of the whole suite.
 * {@code selection} is the entrypoint list of the server classes the run took, for a server run that no test filter narrows further.
 */
fun scanAfter(runTask: String, runDir: String, clientRun: Boolean, narrowedBy: List<Provider<String>>, filter: Provider<String>?) {
	val logDir = layout.buildDirectory.dir("run/$runDir/logs")
	val suffix = "${runTask.replaceFirstChar { it.uppercase() }}Log"
	val clear = tasks.register<Delete>("clear$suffix") { delete(logDir) }
	val scan = tasks.register("scan$suffix") {
		group = "verification"
		description = "Fails when the log of $runTask holds a line that means a fault a player would see."
		val allowList = file(LogGate.ALLOW_LIST)
		val markerList = file(LogGate.MARKER_LIST)
		val testSources = fileTree("src/gametest/java") { include("**/*.java") }
		val modJson = layout.buildDirectory.file("generated/gametest-resources/fabric.mod.json")
		doLast {
			val logs = logDir.get().asFile
			val filtered = !filter?.getOrElse("").isNullOrEmpty()
			val full = !filtered && narrowedBy.all { it.getOrElse("").isEmpty() }
			val json = modJson.get().asFile
			val selected = if (clientRun || filtered || !json.isFile) {
				emptySet()
			} else {
				val entrypoints = (JsonSlurper().parse(json) as Map<*, *>)["entrypoints"] as Map<*, *>
				(entrypoints["fabric-gametest"] as List<*>).map { (it as String).substringAfterLast('.') }.toSet()
			}
			val sources = testSources.files.associate { it.nameWithoutExtension to it.readText() }
			val outcome = LogGate.judge(logs, allowList, markerList, sources, clientRun, full, selected)
			outcome.stale.forEach { logger.warn(it) }
			LogGate.failureMessage(logs, outcome)?.let { throw GradleException(it) }
		}
	}
	tasks.matching { it.name == runTask }.configureEach {
		dependsOn(clear)
		finalizedBy(scan)
	}
}

scanAfter(
	"runGameTest", "gameTest", false,
	listOf(providers.gradleProperty("gametestClasses"), providers.gradleProperty("gametestShard")),
	// tools/gametest.sh names one test or a prefix this way.
	providers.environmentVariable("JAVA_TOOL_OPTIONS").map { if ("fabric-api.gametest.filter" in it) it else "" },
)
scanAfter(
	"runClientGameTest", "clientGameTest", true,
	listOf(providers.gradleProperty("clientTests"), providers.gradleProperty("clientShard"), providers.environmentVariable("DEEPCHARTER_EVIDENCE")),
	null,
)
