import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import java.util.TreeMap
import java.util.regex.Pattern

// World only: eula/server.properties/mods under build/run/gameTest are Loom's.
val deleteGameTestWorld = tasks.register<Delete>("deleteGameTestWorld") {
	delete(layout.buildDirectory.dir("run/gameTest/world"))
}

tasks.named("runGameTest") { dependsOn(deleteGameTestWorld) }

// fabric.mod.json for the gametest mod is generated, so no PR edits a list to register a test.
// The committed template is src/gametest/fabric.mod.template.json; this task fills its two
// entrypoint placeholders from the classes under src/gametest/java and writes the result where
// processGametestResources picks it up. Classes are sorted by content, not by name:
//   server GameTest    a class with an @GameTest method       -> fabric-gametest
//   client GameTest    implements FabricClientGameTest        -> fabric-client-gametest
//   evidence scenario  extends EvidenceScenario               -> fabric-client-gametest
// Filter: -PclientTests=<name or glob>[,...] keeps only matching client classes, so one client test can run alone (see .claude/skills/deepcharter-conventions/tests.md).
// Shard: -PclientShard=i/n keeps the i-th of n shards of what is left, so CI runs the suite in parallel jobs (weights: gradle/client-test-weights.txt).
// -PgametestClasses=<name>[,...] keeps only those server classes, before the shard. -PgametestShard=i/n does the same for the server list (weights: gradle/server-test-weights.txt), keeping together every class that
// runs a test in the same campaign environment, so that environment's batches are the ones a whole run makes (ADR 0111), except a group heavier
// than a server shard may be (gradle/ci-budget.txt), which is broken into its classes (#1574).
// Order: classes are listed sorted by name. The suite must not depend on that order: -PgametestOrder=reverse
// lists them in reverse name order, to catch a test that leaks world state into a later one.
//
// The scan is GametestScan below, so it holds no state of the script: the tasks that run it (generateGametestModJson,
// checkGametestFixtures) pass in everything it reads.

// Methods of a Java source, for the reads-light gate and the light-wait gate: found from braces and headers in code
// whose comments and literals are blanked, so no parser is needed. A method of an anonymous or local class, and a
// lambda, belong to the method around them.
class SourceMethod(
	val owner: String,
	val name: String,
	val nameAt: Int,
	val body: IntRange,
	val isStatic: Boolean,
	val isPrivate: Boolean,
	val readsLight: Boolean,
	// The package of a method that is neither public nor protected, whose callers are all in it; null for one that is.
	val onlyIn: String?,
)

// directRead: every direct read of light in 26.3, by BlockAndLightGetter, what LevelReader and Entity build on it,
// LightCoordsUtil and the light listeners (#2379). testRead adds getLightEngine, which src/main uses only to wait or to
// copy light to a client. Not seen: vanilla methods built on light (checkSpawnRules, Monster.isDarkEnoughToSpawn,
// Biome.shouldSnow and shouldFreeze, Level.precipitationAt).
object LightScan {
	private const val NAMES = "getBrightness|getRawBrightness|getMaxLocalRawBrightness|getEffectiveSkyBrightness|canSeeSky|canSeeSkyFromBelowWater|getLightLevelDependentMagicValue|getPathfindingCostFromLightLevels|getLightValue|getDataLayerData|getLightCoords"
	val directRead = Regex("""\b(?:$NAMES)\b""")
	val testRead = Regex("""\b(?:$NAMES|getLightEngine)\b""")
	const val STOP_MARKER = "// light-stops:"

	private val comments = Regex("""//[^\n]*|/\*.*?\*/""", RegexOption.DOT_MATCHES_ALL)
	private val annotationArguments = Regex("""@(?!interface\b)[\w.]+\s*\(""")
	private val typeHeader = Regex("""(?<![.@\w])(?:class|interface|enum|record)\s+(\w+)""")
	private val methodHeader = Regex("""\b(\w+)\s*\(""")
	private val methodHeaderEnd = Regex("""(?:\)|\bthrows\s+[\w.,\s]+)$""")
	private val annotation = Regex("""@ReadsLight\b""")
	private val packageName = Regex("""\bpackage\s+([\w.]+)""")

	/**
	 * [source], already through blankLiterals, with comments and annotation arguments blanked; every offset and line is
	 * kept.
	 */
	fun code(source: String): String {
		val text = StringBuilder(comments.replace(source) { it.value.replace(Regex("[^\n]"), " ") })
		for (match in annotationArguments.findAll(text.toString())) {
			var depth = 0
			var at = match.range.last
			while (at < text.length) {
				if (text[at] == '(') depth++
				if (text[at] == ')') depth--
				if (text[at] != '\n') text.setCharAt(at, ' ')
				if (depth == 0) break
				at++
			}
		}
		return text.toString()
	}

	/** The names of the types [code] (from [code]) declares. */
	fun typeNames(code: String): List<String> = typeHeader.findAll(code).map { it.groupValues[1] }.toList()

	/** The methods with a body in [code] (from [code]), of the top-level and nested types. */
	fun methods(code: String): List<SourceMethod> {
		class Block(val type: String?, val method: ((Int) -> SourceMethod)?, val depth: Int)

		val found = mutableListOf<SourceMethod>()
		val blocks = ArrayDeque<Block>()
		var depth = 0
		var header = 0
		for ((at, c) in code.withIndex()) {
			when (c) {
				'(' -> depth++
				')' -> depth--
				';' -> if (depth == 0) header = at + 1
				'{' -> {
					val text = code.substring(header, at).trimEnd()
					val top = blocks.lastOrNull()
					var type: String? = null
					var method: ((Int) -> SourceMethod)? = null
					if (top == null || top.type != null) {
						type = typeHeader.find(text)?.groupValues?.get(1)
						val name = if (type == null && !text.contains('=') && methodHeaderEnd.containsMatchIn(text)) methodHeader.find(text) else null
						val owner = top?.type
						if (name != null && owner != null) {
							val start = header
							val isStatic = Regex("""\bstatic\b""").containsMatchIn(text)
							val isPrivate = Regex("""\bprivate\b""").containsMatchIn(text)
							val reads = annotation.containsMatchIn(text)
							val onlyIn = if (Regex("""\b(?:public|protected)\b""").containsMatchIn(text)) null else packageName.find(code)?.groupValues?.get(1)
							method = { end -> SourceMethod(owner, name.groupValues[1], start + name.range.first, at..end, isStatic, isPrivate, reads, onlyIn) }
						}
					}
					blocks.addLast(Block(type, method, depth))
					depth = 0
					header = at + 1
				}
				'}' -> {
					val block = blocks.removeLastOrNull()
					block?.method?.let { found.add(it(at)) }
					depth = block?.depth ?: 0
					header = at + 1
				}
			}
		}
		return found
	}

	/**
	 * Where [code] calls or references [method]. [ownFile] says [code] is the file that declares it, the only place a
	 * private method is called. A static method is found as `Owner.name(`, `Owner::name` or through a static import;
	 * any other by its name after any receiver.
	 */
	fun calls(code: String, method: SourceMethod, ownFile: Boolean, declarations: Set<Int>): List<Int> {
		if (method.name !in code || (method.isPrivate && !ownFile)) return emptyList()
		if (!method.isStatic && method.onlyIn != null && packageName.find(code)?.groupValues?.get(1) != method.onlyIn) return emptyList()
		val name = method.name
		val owner = method.owner
		val patterns = mutableListOf<Regex>()
		if (ownFile || Regex("""\bextends\s+$owner\b|\bimport\s+static\s+[\w.]*\b$owner\s*\.\s*(?:$name|\*)\s*;""").containsMatchIn(code)) {
			patterns.add(Regex("""(?<![\w.])$name\s*\("""))
		}
		if (method.isPrivate || method.isStatic) {
			patterns.add(Regex("""\b$owner\s*(?:\.\s*$name\s*\(|::\s*$name\b)"""))
			if (ownFile) patterns.add(Regex("""\bthis\s*(?:\.\s*$name\s*\(|::\s*$name\b)"""))
		} else {
			patterns.add(Regex("""\.\s*$name\s*\(|::\s*$name\b"""))
		}
		return patterns.flatMap { pattern -> pattern.findAll(code).map { it.range.first + it.value.indexOf(name, if (it.value.startsWith(owner)) owner.length else 0) }.toList() }
			.filter { it !in declarations }
			.distinct()
	}
}

/**
 * What the reads-light gate finds in [files] (the mod's main sources): each problem as `path:line message`, the paths
 * relative to [base].
 */
object ReadsLightGate {
	fun problems(
		files: Collection<File>,
		base: File,
		blankLiterals: (String) -> String,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		class Source(val path: String, val code: String, val lines: List<String>, val methods: List<SourceMethod>)

		val sources = files.filter { it.name.endsWith(".java") }.sorted().map { file ->
			val blanked = blankLiterals(file.readText())
			val code = LightScan.code(blanked)
			Source(file.relativeTo(base).path, code, blanked.reader().readLines(), LightScan.methods(code))
		}
		val problems = mutableListOf<String>()
		val annotated = sources.flatMap { source -> source.methods.filter { it.readsLight }.map { source to it } }
		fun line(source: Source, at: Int) = source.code.substring(0, at).count { it == '\n' }
		fun stopped(source: Source, at: Int) = markedNear(source.lines, line(source, at)) { text ->
			text.indexOf(LightScan.STOP_MARKER).let { i -> i >= 0 && text.substring(i + LightScan.STOP_MARKER.length).isNotBlank() }
		}
		for (source in sources) {
			val written = Regex("""@ReadsLight\b""").findAll(source.code).count()
			if (written > source.methods.count { it.readsLight }) {
				problems.add("${source.path} has a @ReadsLight the gate cannot tie to a method with a body; put it on the method that does the read")
			}
			val declarations = source.methods.map { it.nameAt }.toSet()
			// A method whose callers depend on no light says so once, on its declaration, and is not annotated.
			val stops = source.methods.filter { stopped(source, it.nameAt) }.toSet()
			// Position to what is there, and whether it is a call, which can say on its own that the dependency stops at it.
			val reads = LightScan.directRead.findAll(source.code)
				.filter { !source.lines[line(source, it.range.first)].trimStart().startsWith("import ") }
				.map { Triple(it.range.first, "reads light (${it.value})", false) }.toList()
			val calls = annotated.flatMap { (from, method) ->
				LightScan.calls(source.code, method, from === source, declarations)
					.map { Triple(it, "calls ${method.owner}.${method.name} (matched by name), which is @ReadsLight,", true) }
			}
			val used = mutableSetOf<SourceMethod>()
			for ((at, what, isCall) in (reads + calls).sortedBy { it.first }) {
				val method = source.methods.firstOrNull { at in it.body }
				if (method != null && (method.readsLight || method in stops)) {
					used.add(method)
					continue
				}
				if (isCall && stopped(source, at)) {
					continue
				}
				val fix = if (isCall) {
					"annotate it @ReadsLight if what it does or answers depends on that light, or mark the call with '${LightScan.STOP_MARKER} <why no caller depends on it>'; an unrelated method of that name needs a rename or that marker"
				} else if (method == null) {
					"move the read into a method and annotate that: a field initializer or an initializer block cannot carry @ReadsLight"
				} else {
					"annotate it @ReadsLight (io.github.pkeppeler.deepcharter.layer.ReadsLight), so a test that calls it waits for light, or, if no caller depends on what it reads, say why on its declaration with '${LightScan.STOP_MARKER} <reason>'"
				}
				val where = method?.let { "${it.name} $what" } ?: "code outside any method $what"
				problems.add("${source.path}:${line(source, at) + 1} $where and is not @ReadsLight; $fix")
			}
			for (method in source.methods.filter { (it.readsLight || it in stops) && it !in used }) {
				val what = if (method.readsLight) "is @ReadsLight" else "is marked '${LightScan.STOP_MARKER}'"
				problems.add("${source.path}:${line(source, method.nameAt) + 1} ${method.name} $what but reads no light and calls nothing that does; delete it (fix any 'is not @ReadsLight' line first)")
			}
			for (method in stops.filter { it.readsLight }) {
				problems.add("${source.path}:${line(source, method.nameAt) + 1} ${method.name} is both @ReadsLight and '${LightScan.STOP_MARKER}' on its declaration; keep one")
			}
		}
		return problems
	}
}

class GametestFound(val server: List<String>, val client: List<String>)

object GametestScan {
	// A direct getDataStorage().set( (or a getDataStorage() kept in a variable, so a later set is not seen) leaks a world-global record
	// if the code between it and its restore throws. Tests swap through WorldData; only WorldData and a swap marked with the comment
	// below, with a reason, which deliberately spans listener phases within one tick, call it directly. Scratch SavedDataStorage instances are fine.
	private const val DIRECT_SWAP_MARKER = "// world-data:"
	private val directSwap = Regex("""getDataStorage\(\)\s*\.\s*set\s*\(|getDataStorage\(\)\s*[;,)]""")
	// A test or scenario that opens a room in layer rock with a direct air write skips the RoomSeal that keeps worldgen lava out of it
	// (PR 229 found one that flooded). In a file that touches a layer dimension, only RoomCarver.carve, which seals first, writes a
	// room's air. A setBlock, setBlockState, setBlockAndUpdate or box/fill helper call that names Blocks.AIR is flagged; a write that is not layer
	// rock (the surface, one block inside a sealed room) carries the comment below, with its reason, on its statement or the comment line above it.
	// This misses a carve whose air is not spelled Blocks.AIR, one through destroyBlock, removeBlock or a differently named helper,
	// and one in a file that reaches a layer level without LayerChain.dimension(.
	private const val CARVE_MARKER = "// room-carver:"
	private val carveWrite = Regex("""\b(?:setBlock|setBlockState|setBlockAndUpdate|box|fill|fillFloor|fillRock)\s*\([^;]*\bBlocks\.(?:CAVE_)?AIR\b""")
	// A client GameTest, client test support file or evidence scenario (anything under test/evidence) that waits with context.waitFor(pred[, ticks]) or waitForScreen waits on a tick budget
	// (Fabric's default is 200 ticks). The client and server tick unthrottled, so the same budget is a different wall time under load,
	// and the test flakes (issues 262, 277). Wait with ClientWait.until or ClientWait.screen, which poll a wall-clock deadline and name
	// what they awaited and what they saw. A fixed span of ticks that is not a poll uses waitTicks. A waitFor that must stay carries the
	// comment below, with a reason, on its statement or the comment line above it; a bare marker, or one inside a string, does not count.
	private const val TICK_WAIT_MARKER = "// tick-wait:"
	private val tickWaitCall = Regex("""\bwaitFor(?:Screen)?\s*\(""")
	// LevelRenderer.hasRenderedAllSections is true before anything is queued, so a wait on it alone lets a client test look at the world
	// before it is drawn (#2341). Fabric's waitForChunksRender ends in that same bare check (#2380). A call or method reference to either,
	// anywhere in src/gametest outside support/ClientWait.java, is flagged: wait with
	// ClientWait.worldDrawn, or put ClientWait.isWorldDrawn in a poll that waits for more. One that another check in the same condition
	// covers carries the comment below, with a reason, on its statement or the comment line above it. The scan does not judge the reason.
	private const val DRAWN_MARKER = "// drawn-ok:"
	private val bareDrawnCheck = Regex("""\b(?:hasRenderedAllSections|waitForChunksRender)\b""")
	// A server GameTest shares its world with every test beside it, so a clock write moves the sky or gameplay time under them, and a game-time or
	// day-time write moves every arming window, due time and cooldown (#2120). It goes through TestClocks.paused or TestClocks.atGameTime (each restores
	// in a finally on the same tick) or carries the marker below, with a reason, on its statement or the comment line above it.
	// Client tests and evidence scenarios run in their own world and are exempt. TestClocks.java is the one file that writes a clock directly.
	private const val WORLD_CLOCK_MARKER = "// world-clock:"
	private val worldClockWrite = Regex("""\.\s*(?:setTotalTicks|setPaused|addTicks|setRate|setGameTime|setDayTime)\s*\(""")
	// A client test shares one client with every test after it, so a HUD it hides (F1) and never shows again fails the next test that draws on
	// it (PR 330). A HUD toggle (keyToggleGui, hideGui, the 26.3 hud.toggle(), an F1 key code) goes through ClientChecks.withHudHidden or withHudShown,
	// which restore it in a finally, or carries the marker below, with a reason, on its statement or the comment line above it. ClientChecks.java is the one file
	// that toggles directly. The scan matches the names, not the receiver.
	private const val HUD_TOGGLE_MARKER = "// hud-toggle:"
	private val hudToggle = Regex("""\b(?:keyToggleGui|hideGui|KEY_F1)\b|\bhud\s*\.\s*toggle\s*\(""")
	// FarChunks counts which test holds each forced chunk and lets it go when the test finishes (#569), so a chunk a test forces and never
	// releases cannot pin its generation neighbourhood (up to 17 x 17 chunks) for the rest of the run. A raw setChunkForced, true or false, skips
	// that count (a stale hold un-forces a chunk another test re-forced). Any setChunkForced or updateChunkForced call or method reference, and
	// any addTicket* of TicketType.FORCED, outside FarChunks.java is flagged, or marked with the comment below, with a reason, on its statement
	// or the comment line above it.
	private const val FORCE_MARKER = "// force-ok:"
	private val chunkForce = Regex("""\b(?:set|update)ChunkForced\s*\(|::\s*(?:set|update)ChunkForced\b|\baddTicket\w*\s*\(\s*TicketType\s*\.\s*FORCED\b""")
	// A server test that stages at a fixed place of the shared worlds names its columns in test/support/TestSiteTable (#1182), so two tests never
	// share a column of a layer. TestSites fails a carve or a force outside the caller's claims at run time; this scan is the part a run cannot
	// see: a server test that calls FarChunks to wait for or force a chunk, adds a chunk ticket itself (addTicket..., #1694), RoomCarver.carve, or holds a coordinate constant (int/long/float/double
	// whose name is x, z, *X, *Z, *COLUMN, *SITE or *ORIGIN set to a literal of 1000 or more) must be named in the table, as a claim or an exempt.
	private const val SITE_TABLE = "TestSiteTable.java"
	private val stagingCall = Regex("""\bFarChunks\s*\.\s*(?:force|pin|release|await\w*|whenBlocksLoaded)\s*\(|\bRoomCarver\s*\.\s*carve\w*\s*\(|\.\s*addTicket\w*\s*\(""")
	private val coordinateConstant = Regex("""\b(?:int|long|float|double)\s+(\w+)\s*=\s*-?(\d[\d_]*)(?:\.\d+)?[dDfFlL]?\s*;""")
	private val coordinateName = Regex("""^[xz]$|(?:^|_)[XZ]$|[a-z][XZ]$|(?:^|_)(?:COLUMN|SITE|ORIGIN)$|[a-z](?:Column|Site|Origin)$""")
	private const val MIN_COORDINATE = 1000

	/** What makes a server test class fixed-site, or null: the first staging call or coordinate constant of its code. */
	fun fixedSite(code: String): String? {
		stagingCall.find(code)?.let { return it.value.trimEnd('(').trim() }
		return coordinateConstant.findAll(code)
			.firstOrNull { coordinateName.containsMatchIn(it.groupValues[1]) && it.groupValues[2].replace("_", "").toLong() >= MIN_COORDINATE }
			?.let { "the constant " + it.groupValues[1] }
	}

	// A pin made by a test class exists only in the shard that holds it (#1482, #1586); outside support/ it is flagged or marked.
	private val worldPin = Regex("""\bFarChunks\s*\.\s*pin\s*\(|\bColonyChunks\s*\.\s*force\s*\(|\bimport\s+static\s+[\w.]*\b(?:FarChunks\s*\.\s*(?:pin|\*)|ColonyChunks\s*\.\s*(?:force|\*))\s*;""")
	private val inSupport = Regex("""(?:^|\.)support\.""")
	// A synchronous chunk load on the server thread (getChunk or getChunkAt, which load or generate the chunk and wait
	// for it) stalls the one thread that every server GameTest in the batch shares, so a test beside it makes no
	// progress; the suite spent most of its time there (#1016, #1020). A server test or its support waits with
	// FarChunks.whenBlocksLoaded or awaitEntityTicking, which load the chunk on the worker threads, or marks the load
	// with the comment below, with a reason, on its statement or the comment line above it: a load that must happen in
	// one tick (under a WorldData.with), a chunk of the test's own structure or one an earlier wait loaded, which loads
	// nothing. A getChunk or getChunkAt call or method reference is flagged; one whose last argument is the literal
	// false does not load and is exempt. Client tests and evidence (test/evidence) run in a world of their own and are
	// exempt too.
	private const val SYNC_LOAD_MARKER = "// sync-load:"
	private val chunkLoad = Regex("""\bgetChunk(?:At)?\s*\(|::\s*getChunk(?:At)?\b""")
	private val nonLoadingArgument = Regex(""",\s*false\s*$""")
	// GameTestHelper.onEachTick queues one runnable per remaining tick of the test's maxTicks, and the runner keeps every finished test until
	// the run ends, so the suite's live heap grew to 4.4 GB (#548). TestTicks.each keeps one. No suppression: there is no case for the queue.
	private val onEachTickCall = Regex("""\bonEachTick\b""")
	// A dedicated server a client test starts goes through DedicatedServerRelease.createServer, which gives it no watchdog; a raw createServer
	// leaves the stopped server on the heap for a minute and the next test pays for it (#914).
	private val rawCreateServer = Regex("""\bworldBuilder\s*\(\s*\)\s*\.\s*createServer\b""")
	// A copy of test/support/Failures: a static failure(...) or fail(...), or a void expect(...) or require(...) over a boolean, with or without a GameTestHelper before it.
	private val failureNameCopy = Regex("""\bstatic\s+[\w.<>?]+\s+(?:failure|fail)\s*\(""")
	private val conditionCopy = Regex("""\bstatic\s+void\s+(?:expect|require)\s*\(\s*(?:final\s+)?(?:@\w+\s+)*(?:GameTestHelper\s+\w+\s*,\s*(?:final\s+)?(?:@\w+\s+)*)?boolean\b""")

	// GameTestHelper.succeedWhen (and a sequence's thenWaitUntil) catches whatever its body throws, helper.fail included, and polls again; only
	// the last exception, at the deadline, fails the test. So a check that runs on one poll only, behind a flag the poll sets itself, cannot
	// fail the test: its exception is swallowed, the next poll skips the check and passes (#875: PodLightsTest and HandbookCoreTest passed
	// on a bug). The scan finds a flag set (`name[0] = true;`, `this.name = true;`, `name.set(true)`) in a block nested in the poll's body, and flags any
	// `throw`, `fail(`, `assert...(` or `expect...(helper` that follows it in that block. A check before the flag is a precondition the next
	// poll repeats, and a check outside the flag's block runs on every poll, so both pass. A one-shot check becomes a step of
	// startSequence().thenExecute(...), or records its problem in a Findings (test/support) that every poll ensure()s. A throw that only
	// forces one more poll, or that re-raises a recorded failure, carries the marker below, with a reason, on its statement or the comment line above it.
	// Heuristic: a plain local flag, a counter and a tick-number condition are not seen.
	private const val ONE_SHOT_MARKER = "// one-shot-ok:"
	private val pollCall = Regex("""\b(?:succeedWhen|thenWaitUntil)\s*\(""")
	private val flagSet = Regex("""\]\s*=\s*true\s*;|\bthis\s*\.\s*\w+\s*=\s*true\s*;|\.\s*set\s*\(\s*true\s*\)""")
	private val oneShotCheck = Regex("""\bthrow\b|\bfail\s*\(|\bassert\w*\s*\(|\bexpect\w*\s*\(\s*helper\b""")

	// Block light is made on Util.backgroundExecutor(), which other tests' chunk work can fill, so a server GameTest that
	// counts ticks for light flakes (#1042, #1048). A light read is a name in LightScan.testRead, a call of a @ReadsLight
	// method (#1108), or a call of a same-file helper that holds one, awaits no Deadline and does not mark it. It is
	// flagged inside a thenWaitUntil or succeedWhen call, or in an @GameTest method that never awaits a Deadline
	// (`.await(` on a name declared with a `Deadline` type in the file, a `[n]` of one included, or on
	// `FarChunks.deadline()` inline); an await anywhere in the method counts, even one that guards another wait. The
	// marker below, with a reason, passes a read that is not a wait. In a helper it exempts every caller, polls included,
	// so it goes at the narrowest site and its reason holds for all of them. A helper of another class is not followed.
	private const val LIGHT_WAIT_MARKER = "// light-wait-ok:"
	private val deadlineName = Regex("""\bDeadline\s*(?:\[\s*]\s*)*(\w+)""")
	private val inlineDeadlineAwait = Regex("""\bFarChunks\s*\.\s*deadline\s*\([^)]*\)\s*\.\s*await\s*\(""")

	// A carve makes LightSync queue a ring re-send. ADR 0092 keeps a pod tracked only for a rider already riding it, already tracking it, and
	// holding its chunk in view: a pod added, moved before it is ridden, or moved out of the rider's view waits for the send, so the client
	// pilot is on foot until then (#1249, #1303). The gate cannot tell these from a kept pod, so it matches every seat, add and move. Each
	// method of a client GameTest or scenario is read in source order as carves, waits and seats, where a call or method reference to a
	// same-file method stands for that method's steps; a seat after a carve with no wait between fails. The marker goes on the seat's
	// statement, or on the call that reaches it.
	// A call to a helper in another class cannot be followed, so a helper that seats a pod (its body matches podSeat) carries SEATS_POD_MARKER, with a
	// reason, on its declaration or the comment line above it, and a call `Class.helper(...)` from a client test or scenario stands for a seat.
	// The gate fails an unmarked helper that a client test or scenario calls that way, so the marker cannot be forgotten (#1455).
	// A static import of a seating helper, or of every member of its class, fails too: the bare call that follows would not be seen.
	// Heuristic: a call through an object (`scene.seat(...)`) or a base class is not followed, a method is matched by name across its overloads,
	// and a marked helper is trusted (its marker is not checked against its body).
	// A helper that reaches a seat through another scanned method needs the marker too. That call is matched by name, so a same-named method
	// of another class can make a helper a seater; two files with one simple name fail the scan, because helpers are keyed by it.
	// The order is the text's, so a loop that seats before it carves again is not seen.
	private const val LIGHT_SETTLED_MARKER = "// light-settled-ok:"
	private const val SEATS_POD_MARKER = "// seats-pod:"
	private val qualifiedCall = Regex("""\b([A-Z]\w*)\s*\.\s*(\w+)\s*\(""")
	private val staticImport = Regex("""\bimport\s+static\s+(?:\w+\s*\.\s*)*([A-Z]\w*)\s*\.\s*(\w+|\*)\s*;""")
	private val roomCarve = Regex("""\bRoomCarver\s*\.\s*carve\w*\s*\(""")
	private val podSeat = Regex("""\bstartRiding\s*\(|\baddFreshEntity\s*\(\s*(?:\w+\s*\.\s*)*\w*[pP]od\w*\b|\b\w*[pP]od\w*\s*(?:\((?:[^()]|\([^()]*\))*\)\s*|\[[^\]]*]\s*)?\.\s*(?:setPos|teleportTo|teleport)\s*\(""")
	private val lightSettledWait = Regex("""\bClientWait\s*\.\s*lightSettled\s*\(""")
	private val namedCall = Regex("""\b(\w+)\s*\(""")
	private val methodReference = Regex("""::\s*(\w+)\b""")
	private val notMethodNames = setOf("if", "for", "while", "switch", "catch", "synchronized", "try", "return", "new", "throw", "super", "this")
	private val notBeforeMethodName = setOf("new", "return", "throw", "else", "case", "yield", "record", "assert")

	private enum class SettleKind { CARVE, WAIT, SEAT }

	// One step of methodSteps' walk; the steps one same-file call brings in share that call's [at].
	private class Step<K>(val kind: K, val at: Int, val call: Boolean, val origin: Int)

	// After a far teleport only a one-tick ticket holds the player's new chunk until the player's own, throttled ticket lands; when the short one lapses first,
	// the chunk is demoted and an entity added or seated there in that tick is hidden for seconds (#1345, #1352). Each method of a client GameTest,
	// evidence class or test helper is read in source order (methodSteps, as the light-settled gate does, #1402) as TELEPORT (`teleportTo` on anything but
	// a pod, a receiver whose name ends in `pod` or `Pod`, such as `realPod()` or `pod[0]`), WAIT (`ClientWait.arrived`) and ARRIVAL (`addFreshEntity`
	// or `startRiding`), where a call or method reference to a same-file method stands for that method's steps; an ARRIVAL after a TELEPORT with no
	// WAIT between fails. Teleport in one server block, call ClientWait.arrived, then add and seat in a later one. A teleport that leaves no chunk cold
	// (in place, into chunks the player's tickets already hold, or into forced chunks) carries the marker below, with a reason, on its statement, on the
	// call that reaches it, or on the comment line above either.
	// Heuristic: a helper in another class is not followed, so a split across classes (TowStage.placePilot in one block, TowStage.pair in a later
	// one) is the caller's to wait between; only ClientWait.arrived counts as a wait; and the order is the text's, so a loop that adds before it
	// teleports again is not seen, and two branches of an if read as one after the other.
	private const val ARRIVED_MARKER = "// arrived-ok:"
	private val teleportCall = Regex("""(\b\w*[pP]od\s*(?:\(\s*\)|\[\s*\w+\s*])?\s*\.\s*)?\bteleportTo\s*\(""")
	private val entityArrival = Regex("""\b(?:startRiding|addFreshEntity)\s*\(""")
	private val arrivedWait = Regex("""\bClientWait\s*\.\s*arrived\s*\(""")

	private enum class ArrivedKind { TELEPORT, WAIT, ARRIVAL }

	// FarChunks.Deadline.await does not block (#1071, #1085), so a statement starting with `expect(` (`Failures.` prefix or not), `helper.fail(`,
	// `helper.assert...(` or `throw` directly after `.await(...);` on a Deadline is flagged; comments between them do not count.
	// Heuristic: only the direct next statement is seen, so any statement in between defeats it, and an assertion inside a helper method is not seen.
	private const val AWAIT_MARKER = "// await-ok:"
	private val expectAfterAwait = Regex("""^(?:(?:Failures\s*\.\s*)?expect\s*\(|helper\s*\.\s*(?:fail|assert\w*)\s*\(|throw\b)""")

	// A @GameTest whose dimension constant (read per file) is "deepcharter:campaign_sample" must name a CampaignEnvironments batch (#957); the batches are the
	// campaign constants of test/support/CampaignEnvironments.java, so a new batch needs no edit here. A dimension spelled as a literal would not be
	// seen, so the gate refuses the literal (#1026).
	private val campaignConstant = Regex("""\bString\s+(\w+)\s*=\s*"deepcharter:campaign_sample"\s*;""")
	private val gameTestCall = Regex("""@GameTest\s*\(""")
	private val dimensionArg = Regex("""\bdimension\s*=\s*(\w+|"")""")
	private val campaignEnvironmentName = Regex("""\bString\s+(\w+)\s*=\s*"deepcharter-test:campaign_""")

	// The index of the bracket that closes the one at [open], in text whose comments and literals are blanked; -1 when it never closes.
	private fun closing(text: String, open: Int): Int {
		var depth = 0
		for (index in open until text.length) {
			when (text[index]) {
				'(', '{' -> depth++
				')', '}' -> if (--depth == 0) return index
			}
		}
		return -1
	}

	// The index of the `{` of the innermost block around [position], not before [floor]; -1 if there is none.
	private fun enclosingBlock(text: String, position: Int, floor: Int): Int {
		var depth = 0
		for (index in position - 1 downTo floor) {
			when (text[index]) {
				'}' -> depth++
				'{' -> if (depth-- == 0) return index
			}
		}
		return -1
	}

	private fun campaignEnvironmentProblems(className: String, text: String, sourceText: String, environments: List<String>): List<String> {
		val campaign = campaignConstant.findAll(sourceText).map { it.groupValues[1] }.toSet()
		val problems = mutableListOf<String>()
		val calls = gameTestCall.findAll(text).map { call ->
			val open = call.range.last
			call to text.substring(open, closing(text, open) + 1)
		}.toList()
		for ((call, args) in calls) {
			if (dimensionArg.find(args)?.groupValues?.get(1) == "\"\"") {
				problems.add("$className:${lineOf(text, call.range.first) + 1} names its dimension as a string literal, which the scan cannot read, and a literal could be the campaign world; name any dimension with a private static final String constant")
			}
		}
		if (campaign.isEmpty()) {
			return problems
		}
		if (environments.isEmpty()) {
			return problems + listOf("$className names the campaign world but test/support/CampaignEnvironments.java is missing or defines no String constant of \"deepcharter-test:campaign_...\"; the gate cannot tell which environments exist")
		}
		val named = Regex("""\benvironment\s*=\s*CampaignEnvironments\.(?:${environments.joinToString("|")})\b""")
		for ((call, args) in calls) {
			val dimension = dimensionArg.find(args)?.groupValues?.get(1)
			if (dimension in campaign && !named.containsMatchIn(args)) {
				problems.add("$className:${lineOf(text, call.range.first) + 1} runs in the campaign world ($dimension) without an environment; add environment = CampaignEnvironments.<one of ${environments.joinToString(", ")}> (the fewest tests or forced chunks)")
			}
		}
		return problems
	}

	// `.await(` on a name the file declares with a `Deadline` type, or on a `[n]` index of one; null when it declares none.
	private fun namedDeadlineAwait(text: String): Regex? = deadlineName.findAll(text).map { it.groupValues[1] }.toSet()
		.takeIf { it.isNotEmpty() }
		?.let { names -> Regex("""\b(?:${names.joinToString("|")})\s*(?:\[[^\]]*]\s*)?\.\s*await\s*\(""") }

	private fun lightWaitProblems(
		className: String,
		text: String,
		rawLines: List<String>,
		readers: List<SourceMethod>,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		val polls = pollCall.findAll(text).map { it.range.last to closing(text, it.range.last) }.filter { it.second > 0 }.toList()
		val tests = gameTestAnnotation.findAll(text).mapNotNull { annotation ->
			var from = annotation.range.last + 1
			if (text.substring(from).trimStart().startsWith("(")) {
				from = closing(text, text.indexOf('(', from)) + 1
			}
			val bodyOpen = text.indexOf('{', from)
			val bodyClose = if (bodyOpen < 0) -1 else closing(text, bodyOpen)
			if (bodyClose < 0) null else bodyOpen..bodyClose
		}.toList()
		val deadlineAwait = namedDeadlineAwait(text)
		fun awaits(body: IntRange) = text.substring(body.first, body.last).let {
			inlineDeadlineAwait.containsMatchIn(it) || deadlineAwait?.containsMatchIn(it) == true
		}
		val code = LightScan.code(text)
		val methods = LightScan.methods(code)
		val declarations = methods.map { it.nameAt }.toSet()
		// Where the file reads light, to what reads it there.
		val reads = sortedMapOf<Int, String>()
		LightScan.testRead.findAll(code).forEach { reads[it.range.first] = it.value }
		for (reader in readers) {
			val ownFile = reader.owner == className.substringAfterLast(".")
			LightScan.calls(code, reader, ownFile, declarations).forEach { reads[it] = "${reader.owner}.${reader.name}" }
		}
		// A same-file helper is called bare, or through this or a type the file declares; an instance helper through any
		// receiver.
		val types = LightScan.typeNames(code).joinToString("|")
		val helpers = mutableSetOf<Pair<String, Boolean>>()
		var found = reads.keys.toList()
		while (found.isNotEmpty()) {
			val next = mutableListOf<Int>()
			for (at in found) {
				val method = methods.firstOrNull { at in it.body } ?: continue
				if (tests.any { at in it } || awaits(method.body) || marked(markedNear, rawLines, lineOf(text, at), LIGHT_WAIT_MARKER)) continue
				if (!helpers.add(method.name to method.isStatic)) continue
				val receiver = if (method.isStatic) """(?:(?<![\w.])|\b(?:this|$types)\s*\.\s*|::\s*)""" else """(?:(?<![\w.])|\.\s*|::\s*)"""
				val call = Regex("""$receiver(${method.name})\b""")
				for (match in call.findAll(code)) {
					val site = match.groups[1]!!.range.first
					val isReference = code.substring(0, site).trimEnd().endsWith("::")
					val isCall = code.substring(match.range.last + 1).trimStart().startsWith("(")
					if ((isCall || isReference) && site !in declarations && site !in reads) {
						reads[site] = "${method.name}, which reads ${reads[at]}"
						next.add(site)
					}
				}
			}
			found = next
		}
		val problems = mutableListOf<String>()
		for ((at, what) in reads) {
			val inPoll = polls.any { at > it.first && at < it.second }
			val test = tests.firstOrNull { at in it }
			val line = lineOf(text, at)
			if ((inPoll || (test != null && !awaits(test))) && !marked(markedNear, rawLines, line, LIGHT_WAIT_MARKER)) {
				val where = if (inPoll) "inside thenWaitUntil or succeedWhen, which count ticks" else "in a test method that awaits no FarChunks.Deadline"
				problems.add("$className:${line + 1} reads light ($what) $where, and the light engine runs on Util.backgroundExecutor(), which other tests' chunk work can starve; wait for it under FarChunks.Deadline (poll from TestTicks.each, see #1042 and #1048), or mark a read that is not a wait with '$LIGHT_WAIT_MARKER <reason>'. Methods are matched by name: an unrelated one of that name needs a rename or the marker")
			}
		}
		return problems
	}

	// FarChunks.Deadline is wall-clock with a floor of waited ticks (MIN_WAITED_TICKS), so on a slow runner a test whose maxTicks is below
	// FarChunks.AWAIT_BUDGET_TICKS is ended by its own tick limit before the deadline can fail with its message (#1957 hit four such
	// timeouts; #1996). An @GameTest method of a server class whose body, or a method of the same file it calls, waits under a Deadline
	// needs a maxTicks of at least AWAIT_BUDGET_TICKS. A call (unqualified, `this.`, `<own class>.` or a `::` reference) is followed through
	// further calls to a method of that name, overloads alike, declared in the class around the call, or failing that in the classes
	// around that one, as Java looks it up. A wait is `.await(` or `.awaitUnloaded(` on a name declared with a `Deadline` type in the file
	// or as a `var` set from `FarChunks.deadline(...)`, or on `FarChunks.deadline(...)` inline, or a call of FarChunks' own waiters
	// (awaitEntityTicking, awaitAllEntityTicking, whenBlocksLoaded, whenReachedStatus), which await one inside; `deadline` and the waiters
	// count bare too where the file imports them statically (one by one or `FarChunks.*`). An @GameTest the scan cannot tie to a method
	// fails, naming its line. The maxTicks expression is
	// read as a sum of products of int literals, AWAIT_BUDGET_TICKS (bare or `FarChunks.`) and `static final` int constants of any scanned
	// file (bare in its own file or through a single static import, `Class.NAME` elsewhere), as budgets * AWAIT_BUDGET_TICKS + ticks; it
	// passes with budgets >= 1 and ticks >= 0, so a literal that clears the budget today but does not name it fails. An expression the scan
	// cannot read (a method call, a cast, a division of a budget, a constant of an unscanned class) fails too, unless the annotation carries
	// the marker below with a reason: the marker passes only what cannot be read, never a short budget.
	// Heuristic: a wait that loops by a tick count instead of a Deadline is not seen, nor a Deadline awaited in a helper of another class
	// (test/support) other than FarChunks' waiters, nor one held in a `var` set from anything but `FarChunks.deadline(...)`.
	//
	// A test with no such wait can still wait for a chunk to load in ticks (#2341): a thenWaitUntil or succeedWhen, its own or a same-file
	// helper's, that reaches a LOAD_CHECKS name, or a MockPlayers.arrive anywhere the test reaches (its arrival is polled through the
	// Supplier it returns). It needs the same maxTicks or marker, and here the marker's reason passes a short or unset maxTicks too.
	// It goes by name, so a load behind another class's helper is not seen, nor one in a TestTicks.each, onEachTick or runAfterDelay poll.
	private const val AWAIT_BUDGET_MARKER = "// await-budget-ok:"
	private const val AWAIT_BUDGET = "AWAIT_BUDGET_TICKS"
	private val intConstant = Regex("""\bstatic\s+final\s+(?:int|long|short)\s+(\w+)\s*=\s*([^;]+);|\bfinal\s+static\s+(?:int|long|short)\s+(\w+)\s*=\s*([^;]+);""")
	private const val FAR_CHUNKS_WAITERS = "awaitEntityTicking|awaitAllEntityTicking|whenBlocksLoaded|whenReachedStatus"
	private val farChunksStaticImport = Regex("""\bimport\s+static\s+(?:\w+\s*\.\s*)*FarChunks\s*\.\s*(\w+|\*)\s*;""")
	private val deadlineCall = Regex("""\b(?:FarChunks\s*\.\s*)?deadline\s*\(""")
	private val awaitAfterCall = Regex("""\s*\.\s*await(?:Unloaded)?\s*\(""")
	private val varDeadline = Regex("""\bvar\s+(\w+)\s*=\s*(?:FarChunks\s*\.\s*)?deadline\s*\(""")
	private val waiterCall = Regex("""\b(?:FarChunks\s*\.\s*)?($FAR_CHUNKS_WAITERS)\s*\(""")
	private val typeDeclaration = Regex("""\b(?:class|record|enum|interface)\s+(\w+)""")
	private val annotationName = Regex("""@\s*\w+(?:\s*\.\s*\w+)*""")
	private const val LOAD_CHECKS = "getChunkNow|isEntityTicking|isPositionEntityTicking|areEntitiesLoaded|hasChunk|isLoaded"
	private val loadCheck = Regex("""(?:\b(?=(?:$LOAD_CHECKS)\s*\()|::\s*(?=(?:$LOAD_CHECKS)\b))""")
	private val arriveCall = Regex("""\bMockPlayers\s*(?:\.|::)\s*arrive\b""")
	private val budgetToken = Regex("""\s*(?:(\d[\d_]*)[lL]?|([A-Za-z_]\w*(?:\s*\.\s*[A-Za-z_]\w*)*)|([-+*/()]))""")

	/** A maxTicks value as [budgets] times AWAIT_BUDGET_TICKS plus [ticks]. */
	private class TickBudget(val budgets: Long, val ticks: Long)

	/**
	 * The static final int constants of each file in [files], by the file's simple name: name to its expression, comments and literals
	 * blanked. A single static import stands for `Class.NAME`, so the read follows it to that file.
	 */
	private fun intConstants(files: List<File>, blank: (String) -> String): Map<String, Map<String, String>> = files.associate { file ->
		val text = blank(file.readText())
		val imported = staticImport.findAll(text).filter { it.groupValues[2] != "*" }.associate { it.groupValues[2] to "${it.groupValues[1]}.${it.groupValues[2]}" }
		file.nameWithoutExtension to imported + intConstant.findAll(text).associate { match ->
			if (match.groupValues[1].isNotEmpty()) match.groupValues[1] to match.groupValues[2] else match.groupValues[3] to match.groupValues[4]
		}
	}

	/**
	 * [expression] read in [owner]'s file as a TickBudget, or null when the scan cannot read it. [seen] holds the constants being read, so a
	 * cycle is unreadable rather than endless.
	 */
	private fun tickBudget(expression: String, owner: String, constants: Map<String, Map<String, String>>, seen: Set<String> = emptySet()): TickBudget? {
		val tokens = mutableListOf<String>()
		var at = 0
		while (at < expression.length) {
			if (expression.substring(at).isBlank()) break
			val token = budgetToken.matchAt(expression, at) ?: return null
			tokens.add(token.value.trim().replace(Regex("""\s+"""), ""))
			at = token.range.last + 1
		}
		var next = 0
		fun peek() = tokens.getOrNull(next)
		fun constant(name: String): TickBudget? {
			val parts = name.split(".")
			if (parts.last() == AWAIT_BUDGET && (parts.size == 1 || parts[parts.size - 2] == "FarChunks")) return TickBudget(1, 0)
			val file = if (parts.size == 1) owner else parts[parts.size - 2]
			val key = "$file.${parts.last()}"
			val text = constants[file]?.get(parts.last()) ?: return null
			return if (key in seen) null else tickBudget(text, file, constants, seen + key)
		}
		fun sum(): TickBudget? {
			fun factor(): TickBudget? {
				val token = peek() ?: return null
				next++
				return when {
					token == "-" -> factor()?.let { TickBudget(-it.budgets, -it.ticks) }
					token == "+" -> factor()
					token == "(" -> sum()?.takeIf { peek() == ")" }?.also { next++ }
					token[0].isDigit() -> TickBudget(0, token.replace("_", "").toLong())
					token[0].isLetter() || token[0] == '_' -> if (peek() == "(") null else constant(token)
					else -> null
				}
			}
			fun product(): TickBudget? {
				var left = factor() ?: return null
				while (peek() == "*" || peek() == "/") {
					val op = tokens[next++]
					val right = factor() ?: return null
					left = when {
						op == "*" && left.budgets == 0L -> TickBudget(left.ticks * right.budgets, left.ticks * right.ticks)
						op == "*" && right.budgets == 0L -> TickBudget(left.budgets * right.ticks, left.ticks * right.ticks)
						op == "/" && left.budgets == 0L && right.budgets == 0L && right.ticks != 0L -> TickBudget(0, left.ticks / right.ticks)
						else -> return null
					}
				}
				return left
			}
			var total = product() ?: return null
			while (peek() == "+" || peek() == "-") {
				val sign = if (tokens[next++] == "-") -1 else 1
				val term = product() ?: return null
				total = TickBudget(total.budgets + sign * term.budgets, total.ticks + sign * term.ticks)
			}
			return total
		}
		val result = sum()
		return if (next == tokens.size) result else null
	}

	/** The text of the `maxTicks = ...` argument in the annotation arguments [args] (from `(` to `)`), or null when it has none. */
	private fun maxTicksArgument(args: String): String? {
		val start = Regex("""\bmaxTicks\s*=""").find(args) ?: return null
		var depth = 0
		for (index in start.range.last + 1 until args.length) {
			when (args[index]) {
				'(', '{' -> depth++
				')', '}' -> if (depth-- == 0) return args.substring(start.range.last + 1, index).trim()
				',' -> if (depth == 0) return args.substring(start.range.last + 1, index).trim()
			}
		}
		return null
	}

	private fun awaitBudgetProblems(
		className: String,
		text: String,
		rawLines: List<String>,
		constants: Map<String, Map<String, String>>,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		val simpleName = className.substring(className.lastIndexOf(".") + 1)
		val matches = Matches(text)
		val imported = farChunksStaticImport.findAll(text).map { it.groupValues[1] }.toSet()
		fun bareAllowed(name: String) = "*" in imported || name in imported
		// Whether the name at [at] has no receiver: a bare name counts only where it is imported statically.
		fun qualified(at: Int): Boolean {
			var before = at - 1
			while (before >= 0 && text[before].isWhitespace()) before--
			return before >= 0 && text[before] == '.'
		}
		fun isFarChunksCall(match: MatchResult, name: String) =
			!qualified(match.range.first) && (match.value.startsWith("FarChunks") || bareAllowed(name))
		val names = deadlineName.findAll(text).map { it.groupValues[1] }.toSet() +
			varDeadline.findAll(text).filter { isFarChunksCall(deadlineCall.find(text, it.range.first)!!, "deadline") }.map { it.groupValues[1] }
		val awaitOn = if (names.isEmpty()) null else Regex("""\b(?:${names.joinToString("|")})\s*(?:\[[^\]]*]\s*)?\.\s*await(?:Unloaded)?\s*\(""")
		val waits = buildList {
			awaitOn?.findAll(text)?.forEach { add(it.range.first) }
			for (call in deadlineCall.findAll(text)) {
				val close = closing(text, call.range.last)
				if (close > 0 && isFarChunksCall(call, "deadline") && awaitAfterCall.matchAt(text, close + 1) != null) add(call.range.first)
			}
			waiterCall.findAll(text).filter { isFarChunksCall(it, it.groupValues[1]) }.forEach { add(it.range.first) }
		}.sorted()
		fun awaitIn(range: IntRange): Int? = waits.firstOrNull { it in range }
		val methods = methodBodies(text)
		val byName = methods.groupBy { (nameAt, _) -> namedCall.matchAt(text, nameAt)!!.groupValues[1] }
		// Each type the file declares: its name and its body from `{` to `}`.
		val types = typeDeclaration.findAll(text).mapNotNull { match ->
			val open = text.indexOf('{', match.range.last)
			val close = if (open < 0) -1 else closing(text, open)
			if (close < 0) null else match.groupValues[1] to open..close
		}.toList()
		// The types around [at], innermost first.
		fun typesAround(at: Int) = types.filter { at in it.second }.sortedBy { it.second.last - it.second.first }
		// The methods a call at [at] of [name] reaches: those of the innermost type around the call that declares the name, or with
		// [ownClass] those of the file's top-level class.
		fun callees(name: String, at: Int, ownClass: Boolean): List<IntRange> {
			val candidates = byName[name] ?: return emptyList()
			val scopes = if (ownClass) types.filter { it.first == simpleName }.take(1) else typesAround(at)
			for (scope in scopes) {
				val declared = candidates.filter { typesAround(it.first).firstOrNull() == scope }.map { it.second }
				if (declared.isNotEmpty()) return declared
			}
			return emptyList()
		}
		// A call or `::` reference of this file's methods, as (its name, its index, whether it names the own class): unqualified, or on
		// `this` or the class's own name.
		fun readCalls(body: IntRange): Sequence<Triple<String, Int, Boolean>> = listOf(namedCall, methodReference).asSequence()
			.flatMap { regex -> matches.within(regex, body) }
			.mapNotNull { call ->
				val at = call.range.first
				var before = at - 1
				while (before >= 0 && text[before].isWhitespace()) before--
				var end = when {
					text[at] == ':' -> at - 1
					before >= 0 && text[before] == '.' -> before - 1
					else -> return@mapNotNull Triple(call.groupValues[1], at, false)
				}
				while (end >= 0 && text[end].isWhitespace()) end--
				var start = end
				while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_')) start--
				val receiver = if (end < 0) "" else text.substring(start, end + 1)
				if (receiver.isEmpty() || receiver == "this" || receiver == simpleName) Triple(call.groupValues[1], at, receiver == simpleName) else null
			}
		// The methods of this file each call in a body reaches, with the call's name; read once per body, which
		// [reached] visits again and again.
		val calledFrom = mutableMapOf<IntRange, List<Pair<String, List<IntRange>>>>()
		fun sameFileCalls(body: IntRange) = calledFrom.getOrPut(body) { readCalls(body).map { (name, at, ownClass) -> name to callees(name, at, ownClass) }.toList() }
		// Where a body holds what [find] looks for, as (its index, the helper it is in or null), following same-file calls.
		fun reached(body: IntRange, stack: Set<IntRange>, find: (IntRange, Set<IntRange>) -> Int?): Pair<Int, String?>? {
			find(body, stack)?.let { return it to null }
			for ((name, called) in sameFileCalls(body)) {
				for (callee in called) {
					if (callee in stack || callee.first in body) continue
					reached(callee, stack.plusElement(callee), find)?.let { return it.first to (it.second ?: name) }
				}
			}
			return null
		}
		fun matchIn(regex: Regex, range: IntRange): Int? =
			matches.next(regex, range.first)?.range?.first?.takeIf { it <= range.last }
		// A load check inside a poll that [range] makes.
		fun polledLoadIn(range: IntRange, stack: Set<IntRange>): Int? =
			matches.within(pollCall, range).firstNotNullOfOrNull { poll ->
				val open = poll.range.last
				reached(open..closing(text, open), stack) { inPoll, _ -> matchIn(loadCheck, inPoll) }?.first
			}
		val problems = mutableListOf<String>()
		for (annotation in gameTestAnnotation.findAll(text)) {
			var from = annotation.range.last + 1
			var args = ""
			if (text.substring(from).trimStart().startsWith("(")) {
				val open = text.indexOf('(', from)
				from = closing(text, open) + 1
				args = text.substring(open, from)
			}
			// Skip the annotations after @GameTest, whose arguments may hold braces, to the method's modifiers.
			while (true) {
				while (from < text.length && text[from].isWhitespace()) from++
				val other = annotationName.matchAt(text, from) ?: break
				from = other.range.last + 1
				val open = text.substring(from).indexOfFirst { !it.isWhitespace() }.let { if (it < 0) -1 else from + it }
				if (open >= 0 && text[open] == '(') from = closing(text, open) + 1
			}
			val method = methods.firstOrNull { it.first >= from && text.substring(from, it.first).none { c -> c == ';' || c == '{' || c == '}' || c == '@' } }
			if (method == null) {
				problems.add("$className:${lineOf(text, annotation.range.first) + 1} has an @GameTest the await-budget gate cannot tie to a method declaration with a body, so it cannot check the test's maxTicks; write the annotations and the method plainly, or file an issue against the scan")
				continue
			}
			val entry = setOf(method.second)
			val awaits = reached(method.second, entry) { range, _ -> awaitIn(range) }
			val (waitAt, helper) = awaits
				?: reached(method.second, entry) { range, _ -> matchIn(arriveCall, range) }
				?: reached(method.second, entry, ::polledLoadIn)
				?: continue
			val methodName = namedCall.matchAt(text, method.first)!!.groupValues[1]
			val line = lineOf(text, annotation.range.first)
			val expression = maxTicksArgument(args)
			val budget = expression?.let { tickBudget(it, simpleName, constants) }
			val at = "(line ${lineOf(text, waitAt) + 1}${helper?.let { ", in $it" } ?: ""})"
			if (awaits == null) {
				if ((budget == null || budget.budgets < 1 || budget.ticks < 0) && !marked(markedNear, rawLines, line, AWAIT_BUDGET_MARKER)) {
					problems.add("$className.$methodName (line ${line + 1}) waits for a chunk to load $at, and its maxTicks (${expression ?: "the GameTest default"}) does not reach FarChunks.AWAIT_BUDGET_TICKS; a load takes wall-clock time, and a fast server spends a short limit before it lands (#2341); set maxTicks = FarChunks.AWAIT_BUDGET_TICKS + <the ticks of the test's own work>, or, where no load is waited for, mark the annotation with '$AWAIT_BUDGET_MARKER <why>'. This gate goes by name (${LOAD_CHECKS.substringBeforeLast('|').replace("|", ", ")} or ${LOAD_CHECKS.substringAfterLast('|')} in a thenWaitUntil or succeedWhen, and MockPlayers.arrive), so a load behind another class's helper slips through, and so does a poll in TestTicks.each, onEachTick or runAfterDelay")
				}
				continue
			}
			val where = "waits under a FarChunks.Deadline $at"
			val fix = "set maxTicks = FarChunks.AWAIT_BUDGET_TICKS + <the ticks of the test's own work>, adding the budget once more per further wait (tests.md); the deadline is wall-clock with a floor of waited ticks, so on a slow runner a shorter limit ends the test before the deadline can fail with its message (#1957, #1996). This gate does not see a wait that loops by a tick count instead of a Deadline, a Deadline awaited in another class's helper (other than FarChunks' waiters), or one held in a `var` set from anything but FarChunks.deadline(...)"
			when {
				expression == null ->
					problems.add("$className.$methodName (line ${line + 1}) $where but leaves maxTicks at the GameTest default; $fix")
				budget == null && !marked(markedNear, rawLines, line, AWAIT_BUDGET_MARKER) ->
					problems.add("$className.$methodName (line ${line + 1}) $where, and its maxTicks ($expression) cannot be read: the scan reads sums and products of int literals, FarChunks.AWAIT_BUDGET_TICKS and static final int constants of scanned files; write it that way, or mark the annotation with '$AWAIT_BUDGET_MARKER <why it covers AWAIT_BUDGET_TICKS>'")
				budget != null && (budget.budgets < 1 || budget.ticks < 0) ->
					problems.add("$className.$methodName (line ${line + 1}) $where, but its maxTicks ($expression) does not reach FarChunks.AWAIT_BUDGET_TICKS (read as ${budget.budgets} budgets ${if (budget.ticks < 0) "-" else "+"} ${kotlin.math.abs(budget.ticks)} ticks; it must name the budget at least once with nothing subtracted); $fix")
			}
		}
		return problems
	}

	/**
	 * The matches of a regex in one [text], each search done once. A search from any offset between an earlier
	 * search's start and the match it found has that same leftmost match, so the bodies of a file, searched one by
	 * one, do not each read on to the next match past their end.
	 */
	private class Matches(private val text: String) {
		private val found = mutableMapOf<Regex, TreeMap<Int, MatchResult?>>()

		/** What `regex.find(text, from)` returns. */
		fun next(regex: Regex, from: Int): MatchResult? {
			val searched = found.getOrPut(regex) { TreeMap() }
			val earlier = searched.floorEntry(from)
			if (earlier != null && (earlier.value?.range?.first ?: Int.MAX_VALUE) >= from) return earlier.value
			return regex.find(text, from).also { searched[from] = it }
		}

		/** The matches that start in [body], as `findAll` from its start gives them. */
		fun within(regex: Regex, body: IntRange): Sequence<MatchResult> =
			generateSequence(next(regex, body.first)) { next(regex, it.range.last + 1) }.takeWhile { it.range.first < body.last }
	}

	// The methods declared in [text] (comments and literals blanked): the index of each name, and its body from `{` to `}`.
	private fun methodBodies(text: String): List<Pair<Int, IntRange>> = namedCall.findAll(text).mapNotNull { match ->
		val nameAt = match.range.first
		var before = nameAt - 1
		while (before >= 0 && text[before].isWhitespace()) before--
		if (match.groupValues[1] in notMethodNames || before == nameAt - 1 || before < 0) return@mapNotNull null
		val last = text[before]
		if (!(last.isLetterOrDigit() || last == '_' || last == '>' || last == ']')) return@mapNotNull null
		var wordStart = before
		while (wordStart > 0 && (text[wordStart - 1].isLetterOrDigit() || text[wordStart - 1] == '_')) wordStart--
		if (text.substring(wordStart, before + 1) in notBeforeMethodName) return@mapNotNull null
		val paramsClose = closing(text, match.range.last)
		if (paramsClose < 0) return@mapNotNull null
		var next = paramsClose + 1
		while (next < text.length && text[next].isWhitespace()) next++
		if (text.startsWith("throws", next)) {
			while (next < text.length && text[next] != '{' && text[next] != ';') next++
		}
		if (next >= text.length || text[next] != '{') return@mapNotNull null
		val bodyClose = closing(text, next)
		if (bodyClose < 0) null else nameAt to next..bodyClose
	}.toList()

	// Every method in [files] that seats a pod, itself or through a method it calls (an unqualified call or `Class.method(` that names a method of
	// the scanned files), as class simple name to method name to whether it carries SEATS_POD_MARKER.
	private fun seatHelpers(
		files: List<File>,
		blankLiterals: (String) -> String,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): Map<String, Map<String, Boolean>> {
		class Helper(val owner: String, val name: String, val marked: Boolean, var seats: Boolean, val callees: Set<Pair<String, String>>)
		val helpers = mutableListOf<Helper>()
		for (source in files) {
			val sourceText = source.readText()
			val text = literalsAndComments.replace(sourceText) { match ->
				(if (match.value.startsWith("/")) " " else "\"\"") + match.value.replace(notNewline, "")
			}
			val methods = methodBodies(text)
			if (methods.isEmpty()) continue
			val rawLines = blankLiterals(sourceText).reader().readLines()
			val owner = source.nameWithoutExtension
			val matches = Matches(text)
			fun innermost(at: Int) = methods.filter { at in it.second }.minByOrNull { it.second.last - it.second.first }?.second
			for ((nameAt, body) in methods) {
				fun inBody(regex: Regex) = matches.within(regex, body).filter { innermost(it.range.first) == body }
				val callees = inBody(namedCall).filter { it.groupValues[1] !in notMethodNames }.map { owner to it.groupValues[1] }.toSet() +
					inBody(qualifiedCall).map { it.groupValues[1] to it.groupValues[2] }.toSet()
				helpers.add(
					Helper(
						owner,
						namedCall.find(text, nameAt)!!.groupValues[1],
						marked(markedNear, rawLines, lineOf(text, nameAt), SEATS_POD_MARKER),
						inBody(podSeat).any(),
						callees,
					),
				)
			}
		}
		do {
			var changed = false
			val seating = helpers.filter { it.seats }.map { it.owner to it.name }.toSet()
			for (helper in helpers.filter { !it.seats }) {
				if (helper.callees.any { it in seating }) {
					helper.seats = true
					changed = true
				}
			}
		} while (changed)
		val found = mutableMapOf<String, MutableMap<String, Boolean>>()
		for (helper in helpers.filter { it.seats }) {
			val byName = found.getOrPut(helper.owner) { mutableMapOf() }
			byName[helper.name] = (byName[helper.name] ?: true) && helper.marked
		}
		return found
	}

	// The steps of each method of [text] in source order (#1346): [own] gives a method's own steps (kind, offset) from its body's range and a test
	// that an offset belongs to that method and not one nested in it. A call or method reference to a same-file method (unqualified and not
	// after `new`, or through this. or the class's own name) stands for that method's steps, less those [dropAtCall] rejects for the call at
	// that offset (a marker on the call). A recursive call is not followed again, and a helper's steps are kept per call stack, so a cut made for
	// one caller's recursion is not handed to another.
	private fun <K> methodSteps(
		text: String,
		simpleName: String,
		own: (IntRange, (Int) -> Boolean) -> List<Pair<K, Int>>,
		dropAtCall: (Int, K) -> Boolean,
	): List<List<Step<K>>> {
		val methods = methodBodies(text)
		val matches = Matches(text)
		val declared = methods.map { it.first }.toSet()
		fun nameOf(method: Pair<Int, IntRange>) = namedCall.find(text, method.first)!!.groupValues[1]
		val byName = methods.groupBy { nameOf(it) }
		fun owner(at: Int) = methods.filter { at in it.second }.minByOrNull { it.second.last - it.second.first }
		fun sameFileCall(at: Int, name: String, reference: Boolean): Boolean {
			if (name !in byName || at in declared) return false
			if (reference) return true
			fun wordBefore(end: Int): Pair<Int, String> {
				var last = end
				while (last >= 0 && text[last].isWhitespace()) last--
				var first = last
				while (first >= 0 && (text[first].isLetterOrDigit() || text[first] == '_')) first--
				return first to text.substring(first + 1, last + 1)
			}
			var before = at - 1
			while (before >= 0 && text[before].isWhitespace()) before--
			if (before < 0 || text[before] != '.') return wordBefore(at - 1).second != "new"
			val (receiverStart, receiver) = wordBefore(before - 1)
			return (receiver == "this" || receiver == simpleName) && (receiverStart < 0 || text[receiverStart] != '.')
		}
		// What a method's body holds whatever the call stack: its own steps, and its calls of same-file methods
		// (offset, name). Read once per method, since [steps] visits it again for every stack that reaches it.
		val bodies = methods.associateWith { body ->
			lazy(LazyThreadSafetyMode.NONE) {
				val range = body.second
				fun inBody(regex: Regex) = matches.within(regex, range)
				val isOwn = { at: Int -> owner(at) == body }
				val calls = inBody(namedCall).map { Triple(it.range.first, it.groupValues[1], false) } +
					inBody(methodReference).map { Triple(it.range.first, it.groupValues[1], true) }
				own(range, isOwn).map { (kind, at) -> Step(kind, at, false, at) } to
					calls.filter { (at, name, reference) -> sameFileCall(at, name, reference) && isOwn(at) }.map { it.first to it.second }.toList()
			}
		}
		val memo = mutableMapOf<Pair<String, Set<String>>, List<Step<K>>>()
		fun steps(body: Pair<Int, IntRange>, stack: Set<String>): List<Step<K>> {
			val (ownSteps, calls) = bodies.getValue(body).value
			val found = ownSteps.toMutableList()
			for ((at, name) in calls) {
				if (name in stack) continue
				val inner = memo.getOrPut(name to stack) { byName.getValue(name).flatMap { steps(it, stack + name) } }
				inner.filter { !dropAtCall(at, it.kind) }.forEach { found.add(Step(it.kind, at, true, it.origin)) }
			}
			return found.sortedBy { it.at }
		}
		return methods.map { steps(it, setOf(nameOf(it))) }
	}

	private fun lightSettledProblems(
		className: String,
		text: String,
		rawLines: List<String>,
		helpers: Map<String, Map<String, Boolean>>,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		val simpleName = className.substringAfterLast('.')
		fun isMarked(at: Int) = marked(markedNear, rawLines, lineOf(text, at), LIGHT_SETTLED_MARKER)
		val unmarkedHelpers = sortedSetOf<String>()
		for (import in staticImport.findAll(text)) {
			val (owner, member) = import.destructured
			if (owner != simpleName && (member == "*" && helpers[owner]?.isNotEmpty() == true || helpers[owner]?.containsKey(member) == true)) {
				unmarkedHelpers.add("$className:${lineOf(text, import.range.first) + 1} imports static $owner.$member, which seats a pod, so a bare call of it escapes the light-settled gate; import $owner and call it qualified ($owner.helper(...)) (#1455)")
			}
		}
		val matches = Matches(text)
		val walk = methodSteps(text, simpleName, { range, own ->
			fun inBody(regex: Regex) = matches.within(regex, range)
			val found = mutableListOf<Pair<SettleKind, Int>>()
			for ((kind, regex) in listOf(SettleKind.CARVE to roomCarve, SettleKind.WAIT to lightSettledWait, SettleKind.SEAT to podSeat)) {
				inBody(regex).map { it.range.first }.filter { own(it) && !(kind == SettleKind.SEAT && isMarked(it)) }
					.forEach { found.add(kind to it) }
			}
			for (call in inBody(qualifiedCall)) {
				val helper = helpers[call.groupValues[1]]?.get(call.groupValues[2]) ?: continue
				if (call.groupValues[1] == simpleName || !own(call.range.first)) continue
				if (!helper) {
					unmarkedHelpers.add("$className:${lineOf(text, call.range.first) + 1} calls ${call.groupValues[1]}.${call.groupValues[2]}, which seats a pod and carries no '$SEATS_POD_MARKER <reason>', so the light-settled gate cannot see the seat; mark the helper's declaration, and call ClientWait.lightSettled after a carve and before the call (#1455)")
				} else if (!isMarked(call.range.first)) {
					found.add(SettleKind.SEAT to call.range.first)
				}
			}
			found
		}, { at, kind -> kind == SettleKind.SEAT && isMarked(at) })
		val problems = mutableListOf<String>()
		val reported = mutableSetOf<Int>()
		for (steps in walk) {
			var carve: Step<SettleKind>? = null
			for (step in steps) {
				when (step.kind) {
					SettleKind.CARVE -> carve = step
					SettleKind.WAIT -> carve = null
					SettleKind.SEAT -> {
						val pending = carve ?: continue
						val line = lineOf(text, step.at)
						if ((pending.call && step.call && pending.at == step.at) || !reported.add(line)) continue
						problems.add("$className:${line + 1} seats a pod after a RoomCarver carve (line ${lineOf(text, pending.at) + 1}) with no ClientWait.lightSettled between them, so a pod first tracked while the carve's chunk re-send is queued reaches its rider only after the send (#1303, ADR 0092); carve, call ClientWait.lightSettled over the room's chunks, then seat, or mark a seat the carve cannot affect with '$LIGHT_SETTLED_MARKER <reason>'")
					}
				}
			}
		}
		problems.addAll(unmarkedHelpers)
		return problems
	}

	private fun arrivedProblems(
		className: String,
		text: String,
		rawLines: List<String>,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		fun isMarked(at: Int) = marked(markedNear, rawLines, lineOf(text, at), ARRIVED_MARKER)
		val matches = Matches(text)
		val walk = methodSteps(text, className.substringAfterLast('.'), { range, own ->
			fun inBody(regex: Regex) = matches.within(regex, range).filter { own(it.range.first) }
			inBody(teleportCall).filter { it.groups[1] == null && !isMarked(it.range.first) }.map { ArrivedKind.TELEPORT to it.range.first }.toList() +
				inBody(arrivedWait).map { ArrivedKind.WAIT to it.range.first } +
				inBody(entityArrival).map { ArrivedKind.ARRIVAL to it.range.first }
		}, { at, kind -> kind == ArrivedKind.TELEPORT && isMarked(at) })
		// A step a call brought in also names the line in the helper it comes from.
		fun through(step: Step<ArrivedKind>): String =
			if (step.origin == step.at) "" else " (through line ${lineOf(text, step.origin) + 1})"
		val problems = mutableListOf<String>()
		val reported = mutableSetOf<Int>()
		for (steps in walk) {
			var teleport: Step<ArrivedKind>? = null
			for (step in steps) {
				when (step.kind) {
					ArrivedKind.TELEPORT -> teleport = step
					ArrivedKind.WAIT -> teleport = null
					ArrivedKind.ARRIVAL -> {
						val pending = teleport ?: continue
						val line = lineOf(text, pending.at)
						if ((pending.call && step.call && pending.at == step.at) || !reported.add(line)) continue
						problems.add("$className:${line + 1} teleports a player${through(pending)} and line ${lineOf(text, step.at) + 1}${through(step)} adds or seats an entity with no ClientWait.arrived between them, so a far teleport's one-tick chunk ticket can lapse and hide the entity for seconds (#1345, #1402); teleport in one server block, call ClientWait.arrived(context, server) after it, then add or seat in a later block, or mark a teleport that leaves no chunk cold (in place, into chunks the player's tickets or a force already hold) with '$ARRIVED_MARKER <reason>' on the teleport or the call that reaches it")
					}
				}
			}
		}
		return problems
	}

	private fun awaitThenExpectProblems(
		className: String,
		text: String,
		rawLines: List<String>,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		val awaits = (namedDeadlineAwait(text)?.findAll(text)?.toList() ?: emptyList()) + inlineDeadlineAwait.findAll(text).toList()
		val problems = mutableListOf<String>()
		for (await in awaits.sortedBy { it.range.first }) {
			val close = closing(text, await.range.last)
			if (close < 0) continue
			val afterCall = text.substring(close + 1).trimStart()
			if (!afterCall.startsWith(";")) continue
			val next = afterCall.substring(1).trimStart()
			if (!expectAfterAwait.containsMatchIn(next)) continue
			val line = lineOf(text, text.length - next.length)
			if (!marked(markedNear, rawLines, line, AWAIT_MARKER)) {
				problems.add("$className:${line + 1} follows Deadline.await directly with an assertion (expect, helper.fail or assert, or a throw), but await does not block: while unsettled it sleeps about 2 ms and returns, so this fails on the first unsettled tick; return while unsettled, then assert once settled: `if (!settled) { ...; return; }` (#1071, #1085), or mark a legitimate case with '$AWAIT_MARKER <reason>'")
			}
		}
		return problems
	}

	private fun oneShotProblems(
		className: String,
		text: String,
		rawLines: List<String>,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): List<String> {
		val problems = mutableListOf<String>()
		val reported = mutableSetOf<Int>()
		for (call in pollCall.findAll(text)) {
			val argsOpen = call.range.last
			val argsClose = closing(text, argsOpen)
			val bodyOpen = text.indexOf('{', argsOpen)
			if (argsClose < 0 || bodyOpen < 0 || bodyOpen > argsClose || !text.substring(argsOpen + 1, bodyOpen).contains("->")) {
				continue
			}
			val bodyClose = closing(text, bodyOpen)
			if (bodyClose < 0) {
				continue
			}
			for (flag in flagSet.findAll(text.substring(bodyOpen, bodyClose))) {
				val flagAt = bodyOpen + flag.range.last
				val block = enclosingBlock(text, flagAt, bodyOpen)
				if (block <= bodyOpen) {
					continue
				}
				val blockClose = closing(text, block)
				for (check in oneShotCheck.findAll(text.substring(flagAt, blockClose))) {
					val line = lineOf(text, flagAt + check.range.first)
					if (!marked(markedNear, rawLines, line, ONE_SHOT_MARKER) && reported.add(line)) {
						problems.add("$className:${line + 1} checks after a flag the poll set (line ${lineOf(text, flagAt) + 1}) inside succeedWhen, which catches this check's exception and polls again, so the next poll skips the check and the test passes; a one-shot check never goes inside succeedWhen: move it to startSequence().thenExecute(...), or note its problem in a Findings (test/support) and ensure() it on every poll, or mark a throw that only forces one more poll with '$ONE_SHOT_MARKER <reason>'")
					}
				}
			}
		}
		return problems
	}

	private val literalsAndComments = Regex("(?s)\"\"\"(?:\\\\.|.)*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|/\\*.*?\\*/|//[^\\n]*")
	private val notNewline = Regex("[^\\n]")
	private val clientImplements = Regex("""\bimplements\s+[^{]*\bFabricClientGameTest\b""")
	private val clientSide = Regex("""\bimplements\s+[^{]*\bFabricClientGameTest\b|\bextends\s+EvidenceScenario\b""")
	private val abstractClass = Regex("""\babstract\s+class\s""")
	private val gameTestAnnotation = Regex("""@GameTest\b""")
	private val savedDataType = Regex("""SavedDataType<(\w+)>\s+TYPE\b""")

	// One rule for every marker in this file: `// <name>:` then a reason, on the line with literals blanked (blankLiterals), so a bare
	// marker or one inside a string, text block or char literal never counts. A gate asks hasMarker, never a plain contains.
	private fun hasMarker(rawLine: String, marker: String): Boolean =
		Regex("//\\s*" + Pattern.quote(marker.substring(2).trim()) + "\\s*\\S").containsMatchIn(rawLine)

	private fun lineOf(text: String, start: Int): Int = (0 until start).count { text[it] == '\n' }

	// Where the marker may sit is markedNear's (literals.gradle.kts): the statement's lines or the comment lines above it, so palantir's wrapping cannot hide it.
	private fun marked(markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean, rawLines: List<String>, line: Int, marker: String): Boolean =
		// markedNear reads the whole file's code; it looks at most 12 lines either way, so a window with no marker
		// needs no such read.
		(maxOf(0, line - MARKER_REACH)..minOf(rawLines.lastIndex, line + MARKER_REACH)).any { hasMarker(rawLines[it], marker) } &&
			markedNear(rawLines, line) { hasMarker(it, marker) }

	/** At least the lines markedNear (literals.gradle.kts) may walk from the flagged line, each way. */
	private const val MARKER_REACH = 12

	/**
	 * A class with no entry in client-test-weights.txt counts as this many seconds, so a new class lands in a shard without anyone
	 * editing the file. About the 90th percentile of the measured client classes (61 s of 178, #2283): a small default let an
	 * unlisted 49 s class overfill its shard.
	 */
	const val DEFAULT_CLIENT_WEIGHT = 60

	/** An evidence scenario (a name ending in Scenario) does nothing outside tools/record-evidence.sh, so it counts as this many seconds unless the file lists it. */
	const val SCENARIO_CLIENT_WEIGHT = 1

	/** The same for server-test-weights.txt: about the mean of the listed classes. */
	const val DEFAULT_SERVER_WEIGHT = 6

	private val campaignEnvironmentUse = Regex("""\bCampaignEnvironments\s*\.\s*(\w+)""")

	/**
	 * Shard `i/n` (1-based) of [units], each a list of classes that must share a shard: longest-processing-time-first onto the lightest shard,
	 * by [weights] (fully qualified or simple class name to seconds; the full name wins; a unit weighs the sum of its classes). Every shard
	 * computes the same partition from the same list, and each unit lands in exactly one, so the union of the n shards is the whole list.
	 * A unit heavier than [maxUnit] seconds is broken into its classes first.
	 * [property] and [kind] name the option and the list in a refusal.
	 */
	fun shardOf(units: List<List<String>>, shard: String, weights: Map<String, Int>, defaultWeight: Int, property: String, kind: String, maxUnit: Int = Int.MAX_VALUE): List<String> {
		val match = Regex("""(\d+)/(\d+)""").matchEntire(shard)
		val index = match?.groupValues?.get(1)?.toInt() ?: 0
		val count = match?.groupValues?.get(2)?.toInt() ?: 0
		if (index < 1 || index > count) {
			throw GradleException("$property is '$shard', expected i/n with 1 <= i <= n, like 2/3")
		}
		fun weight(name: String) = weights[name] ?: weights[name.substring(name.lastIndexOf(".") + 1)]
			?: if (name.endsWith("Scenario")) SCENARIO_CLIENT_WEIGHT else defaultWeight
		fun weight(unit: List<String>) = unit.sumOf { weight(it) }
		// A unit heavier than [maxUnit] (the campaign classes of an environment kept together) cannot fit a shard whole, so it is
		// broken into its classes: those runs of the environment's batches cost a little more start-up, which the weights absorb.
		val parts = units.flatMap { unit -> if (unit.size > 1 && weight(unit) > maxUnit) unit.map { listOf(it) } else listOf(unit) }
		val loads = IntArray(count)
		val mine = mutableListOf<String>()
		for (unit in parts.map { it.sorted() }.sortedWith(compareBy({ -weight(it) }, { it.first() }))) {
			val target = loads.indices.minBy { loads[it] }
			loads[target] += weight(unit)
			if (target == index - 1) {
				mine.addAll(unit)
			}
		}
		if (mine.isEmpty()) {
			throw GradleException("$property=$shard selects no $kind: only ${units.sumOf { it.size }} class(es) to share among $count shards")
		}
		return mine
	}

	/**
	 * [classes] as shard units: classes that run a test in the same campaign environment ([environments]: class to the CampaignEnvironments
	 * constants it names) form one unit, transitively; any other class is a unit of its own. A campaign batch holds at most 6 tests
	 * (TestBatches), so an environment split across shards would run extra, shorter batches; together, it runs the batches a whole run does.
	 */
	fun campaignUnits(classes: List<String>, environments: Map<String, Set<String>>): List<List<String>> {
		val units = mutableListOf<Pair<MutableSet<String>, MutableList<String>>>()
		for (name in classes.sorted()) {
			val named = environments[name].orEmpty()
			val joined = units.filter { (shared, _) -> shared.any { it in named } }
			units.removeAll(joined)
			units.add(Pair((named + joined.flatMap { it.first }).toMutableSet(), (joined.flatMap { it.second } + name).toMutableList()))
		}
		return units.map { it.second.sorted() }
	}

	/** Lines of `<simple class name> <seconds>`; blank lines and `#` comments are skipped. */
	fun parseWeights(file: File): Map<String, Int> {
		val weights = mutableMapOf<String, Int>()
		for ((number, raw) in file.readLines().withIndex()) {
			val line = raw.substringBefore("#").trim()
			if (line.isEmpty()) {
				continue
			}
			val parts = line.split(Regex("\\s+"))
			val seconds = parts.getOrNull(1)?.toIntOrNull()
			if (parts.size != 2 || seconds == null || seconds < 1) {
				throw GradleException("${file.name}:${number + 1} is '$raw', expected '<class name> <seconds>'")
			}
			weights[parts[0]] = seconds
		}
		return weights
	}

	/** The number on the line `<name> <number>` of gradle/ci-budget.txt (comments and blank lines skipped). */
	fun parseBudget(file: File, name: String): Int {
		for (raw in file.readLines()) {
			val parts = raw.substringBefore("#").trim().split(Regex("\\s+"))
			if (parts.size == 2 && parts[0] == name) {
				return parts[1].toDouble().toInt()
			}
		}
		throw GradleException("${file.name} has no '$name' line")
	}

	/** What one pass over a source tree finds: the lists before any filter or shard, and each server class's campaign environments. */
	class ScannedTree(val server: List<String>, val client: List<String>, val environments: Map<String, Set<String>>) {
		/** The scan task's output file (scanGametestSources), which generateGametestModJson reads back with [fromJson]. */
		fun toJson(): String = JsonOutput.prettyPrint(JsonOutput.toJson(mapOf("server" to server, "client" to client, "environments" to environments.toSortedMap().mapValues { it.value.sorted() })))

		companion object {
			fun fromJson(text: String): ScannedTree {
				val json = JsonSlurper().parseText(text) as Map<*, *>
				fun names(key: String) = (json[key] as List<*>).map { it as String }
				val environments = (json["environments"] as Map<*, *>).entries.associate { (k, v) -> k as String to (v as List<*>).map { it as String }.toSet() }
				return ScannedTree(names("server"), names("client"), environments)
			}
		}
	}

	/** One pass over a source tree: the entrypoint lists, or a GradleException naming every problem. */
	fun scanTree(
		javaRoot: File,
		mainSources: Collection<File>,
		guardSource: File,
		blankLiterals: (String) -> String,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
	): ScannedTree {
		val javaFiles = javaRoot.walkTopDown().filter { it.isFile && it.name.endsWith(".java") }.toList().sorted()
		var server = mutableListOf<String>()
		// Server class to the campaign environments it names, for -PgametestShard.
		val serverEnvironments = mutableMapOf<String, Set<String>>()
		var client = mutableListOf<String>()
		val problems = mutableListOf<String>()
		for ((name, same) in javaFiles.filter { it.name != "package-info.java" }.groupBy { it.nameWithoutExtension }.filter { it.value.size > 1 }) {
			problems.add("${same.joinToString(" and ") { javaRoot.toPath().relativize(it.toPath()).toString() }} share the simple name $name, which the light-settled gate keys its cross-class seat helpers by; rename one (#1455)")
		}
		val helpers = seatHelpers(javaFiles, blankLiterals, markedNear)
		val constants = intConstants(javaFiles) { literalsAndComments.replace(it) { match -> if (match.value.startsWith("/")) " " else "\"\"" } }
		val siteTable = javaFiles.firstOrNull { it.name == SITE_TABLE }?.readText() ?: ""
		val campaignEnvironments = javaFiles.filter { it.name == "CampaignEnvironments.java" }
			.flatMap { file -> campaignEnvironmentName.findAll(file.readText()).map { it.groupValues[1] }.toList() }
		// The methods a test reads light through: the mod's, and any a fixture tree declares.
		val readers = (mainSources + javaFiles).filter { it.readText().contains("@ReadsLight") }
			.flatMap { file -> LightScan.methods(LightScan.code(blankLiterals(file.readText()))) }
			.filter { it.readsLight }
		for (source in javaFiles) {
			val className = javaRoot.toPath().relativize(source.toPath()).toString()
				.replace(Regex("\\.java$"), "").replace(File.separator, ".")
			val simpleName = className.substring(className.lastIndexOf(".") + 1)
			val sourceText = source.readText()
			// Code only: comments and string literals (text blocks included) must not match.
			val text = literalsAndComments.replace(sourceText) { match ->
				(if (match.value.startsWith("/")) " " else "\"\"") + match.value.replace(notNewline, "")
			}
			val rawLines = blankLiterals(sourceText).reader().readLines()
			if (source.name != "WorldData.java") {
				for (direct in directSwap.findAll(text)) {
					val line = lineOf(text, direct.range.first)
					if (!marked(markedNear, rawLines, line, DIRECT_SWAP_MARKER)) {
						problems.add("$className:${line + 1} swaps or keeps getDataStorage() directly; swap a world-global record with WorldData.with, WorldData.swap or WorldData.replace, which restore it in a finally, or mark a deliberate listener-phase swap with '$DIRECT_SWAP_MARKER <reason>'")
					}
				}
			}
			// A layer dimension is reached through LayerChain.dimension or, in tests, TestLayers.layerDimension.
			if (text.contains("LayerChain.dimension(") || text.contains("layerDimension(")) {
				for (carve in carveWrite.findAll(text)) {
					val line = lineOf(text, carve.range.first)
					if (!marked(markedNear, rawLines, line, CARVE_MARKER)) {
						problems.add("$className:${line + 1} writes air in a file that touches a layer dimension; carve a room with RoomCarver.carve, which seals the shell against worldgen lava first, or mark a write that is not layer rock with '$CARVE_MARKER <reason>'")
					}
				}
			}
			if (clientImplements.containsMatchIn(text) || className.contains(".test.support.") || className.contains(".test.evidence.")) {
				for (tickWait in tickWaitCall.findAll(text)) {
					val line = lineOf(text, tickWait.range.first)
					if (!marked(markedNear, rawLines, line, TICK_WAIT_MARKER)) {
						problems.add("$className:${line + 1} waits with waitFor or waitForScreen, a tick budget; poll the wall clock with ClientWait.until or ClientWait.screen, or mark a deliberate fixed-tick wait with '$TICK_WAIT_MARKER <reason>'")
					}
				}
			}
			if (className != "io.github.pkeppeler.deepcharter.test.support.ClientWait") {
				for (bare in bareDrawnCheck.findAll(text)) {
					val line = lineOf(text, bare.range.first)
					if (!marked(markedNear, rawLines, line, DRAWN_MARKER)) {
						val asks = if (bare.value == "waitForChunksRender") "waits with waitForChunksRender, whose last check is hasRenderedAllSections" else "asks hasRenderedAllSections"
						problems.add("$className:${line + 1} $asks, which is true before anything is queued (#2341); wait with ClientWait.worldDrawn(context) (worldDrawn does not wait for the chunks in render distance: a picture of distant terrain calls waitForChunksDownload() first), or put ClientWait.isWorldDrawn(client) in a poll that waits for more, or mark a call that another check in the same condition covers with '$DRAWN_MARKER <reason>'")
					}
				}
			}
			if (source.name != "ClientChecks.java") {
				for (hud in hudToggle.findAll(text)) {
					val line = lineOf(text, hud.range.first)
					if (!marked(markedNear, rawLines, line, HUD_TOGGLE_MARKER)) {
						problems.add("$className:${line + 1} toggles the HUD directly, which the next client test inherits; hide it with ClientChecks.withHudHidden (or show it with withHudShown), which restore it in a finally, or mark a deliberate toggle with '$HUD_TOGGLE_MARKER <reason>'")
					}
				}
			}
			if (source.name != "Failures.java" && source.name != "ClientChecks.java") {
				for (copy in failureNameCopy.findAll(text) + conditionCopy.findAll(text)) {
					problems.add("$className:${lineOf(text, copy.range.first) + 1} declares its own failure, fail, expect or require; use Failures.failure(helper, format, args...) and Failures.expect(helper, condition, format, args...) (test/support), which fill the placeholders and are checked as format strings")
				}
			}
			for (call in onEachTickCall.findAll(text)) {
				problems.add("$className:${lineOf(text, call.range.first) + 1} references onEachTick, which queues one runnable per remaining tick of the test and keeps them all until the run ends; run the body every tick with TestTicks.each(helper, body)")
			}
			val isClientSide = clientSide.containsMatchIn(text)
			if (!isClientSide && source.name != "TestClocks.java") {
				for (clockWrite in worldClockWrite.findAll(text)) {
					val line = lineOf(text, clockWrite.range.first)
					if (!marked(markedNear, rawLines, line, WORLD_CLOCK_MARKER)) {
						problems.add("$className:${line + 1} writes a world clock in a server test, which every test in the world sees; write it through TestClocks.paused (a world clock) or TestClocks.atGameTime (the game time), which restore it in a finally on the same tick, or mark a deliberate write with '$WORLD_CLOCK_MARKER <reason>' (the scan matches the method name, not the receiver; if this is not a world clock, mark it '$WORLD_CLOCK_MARKER not a clock')")
					}
				}
			}
			if (source.name != "FarChunks.java") {
				for (force in chunkForce.findAll(text)) {
					val line = lineOf(text, force.range.first)
					if (!marked(markedNear, rawLines, line, FORCE_MARKER)) {
						problems.add("$className:${line + 1} sets a chunk's force directly, which FarChunks cannot count or release when the test ends; use FarChunks.force(helper, level, x, z) and FarChunks.release(helper, level, x, z), or mark a deliberate use with '$FORCE_MARKER <reason>'")
					}
				}
			}
			if (!inSupport.containsMatchIn(className)) {
				for (pin in worldPin.findAll(text)) {
					val line = lineOf(text, pin.range.first)
					if (!marked(markedNear, rawLines, line, FORCE_MARKER)) {
						problems.add("$className:${line + 1} pins chunks for the world's life from a test class, and a server shard loads only the test classes it holds, so the pin is missing in every shard that does not hold this class (#1586: the colony pad was unpinned in three of four shards); register it from a test-mod entrypoint in test/support (like ColonyPadPin), which every shard loads, or mark a pin that only this class needs with '$FORCE_MARKER <reason>'")
					}
				}
			}
			if (!isClientSide && !className.contains(".test.evidence.")) {
				for (load in chunkLoad.findAll(text)) {
					val open = load.range.last
					// A method reference has no argument list, so it has no non-loading form either.
					val arguments = if (text[open] == '(') text.substring(open + 1, closing(text, open).coerceAtLeast(open + 1)) else ""
					val line = lineOf(text, load.range.first)
					if (!nonLoadingArgument.containsMatchIn(arguments) && !marked(markedNear, rawLines, line, SYNC_LOAD_MARKER)) {
						problems.add("$className:${line + 1} loads a chunk synchronously on the server thread, which stalls every test in the batch; wait for it with FarChunks.whenBlocksLoaded(helper, chunks, body) or FarChunks.awaitEntityTicking(helper, level, pos, body) (test/support), which load it on the worker threads, or mark a load that must be synchronous, or of a chunk that is loaded already, with '$SYNC_LOAD_MARKER <why>'")
					}
				}
			}
			if (source.name != "DedicatedServerRelease.java") {
				for (raw in rawCreateServer.findAll(text)) {
					problems.add("$className:${lineOf(text, raw.range.first) + 1} creates a dedicated server with worldBuilder().createServer, which keeps a watchdog thread holding the stopped server (#914); use DedicatedServerRelease.createServer(context, properties) (test/support)")
				}
			}
			problems.addAll(oneShotProblems(className, text, rawLines, markedNear))
			if (isClientSide) {
				problems.addAll(lightSettledProblems(className, text, rawLines, helpers, markedNear))
			}
			if (clientImplements.containsMatchIn(text) || className.contains(".test.support.") || className.contains(".test.evidence.")) {
				problems.addAll(arrivedProblems(className, text, rawLines, markedNear))
			}
			problems.addAll(awaitThenExpectProblems(className, text, rawLines, markedNear))
			if (!isClientSide && gameTestAnnotation.containsMatchIn(text)) {
				problems.addAll(lightWaitProblems(className, text, rawLines, readers, markedNear))
				problems.addAll(awaitBudgetProblems(className, text, rawLines, constants, markedNear))
			}
			problems.addAll(campaignEnvironmentProblems(className, text, sourceText, campaignEnvironments))
			if (abstractClass.containsMatchIn(text)) {
				continue
			}
			val isServer = gameTestAnnotation.containsMatchIn(text)
			if (isServer && !isClientSide) {
				fixedSite(text)?.let { staging ->
					if (!siteTable.contains("\"$simpleName\"")) {
						problems.add("$className stages at a fixed place ($staging) but $SITE_TABLE (test/support) names no \"$simpleName\"; claim its block columns with claim or row so no other test shares them, or exempt it with the reason it needs no claim (#1182)")
					}
				}
			}
			if (isServer && isClientSide) {
				problems.add("$className has both an @GameTest method and is a client GameTest; split it in two")
			} else if (isServer) {
				server.add(className)
				serverEnvironments[className] = campaignEnvironmentUse.findAll(text).map { it.groupValues[1] }.filter { it in campaignEnvironments }.toSet()
			} else if (isClientSide) {
				client.add(className)
			} else if (simpleName.endsWith("Test") || simpleName.endsWith("Scenario")) {
				problems.add("$className is named like a test but has no @GameTest method, does not implement FabricClientGameTest and does not extend EvidenceScenario, so it would not be registered")
			}
		}
		if (server.isEmpty()) {
			problems.add("no server GameTest class (a class with an @GameTest method) found under src/gametest/java")
		}
		if (client.isEmpty()) {
			problems.add("no client GameTest or evidence scenario found under src/gametest/java")
		}
		val guarded = guardSource.readText()
		for (source in mainSources.sorted()) {
			for (match in savedDataType.findAll(source.readText())) {
				val record = match.groupValues[1]
				if (!guarded.contains("$record.TYPE")) {
					problems.add("$record declares a SavedDataType, which ${guardSource.name} does not watch; add $record.TYPE to its WATCHED list")
				}
			}
		}
		if (problems.isNotEmpty()) {
			throw GradleException("gametest entrypoints:\n  " + problems.joinToString("\n  "))
		}

		return ScannedTree(server, client, serverEnvironments)
	}

	/**
	 * One scan of a source tree: the entrypoint lists, ordered, or a GradleException naming every problem. [trees] holds the passes over
	 * trees already scanned (the pass does not depend on the filter or the shard): the fixture runner, whose cases shard one real tree
	 * in turn, passes one map for the whole run; a build's own scan passes none, since a Gradle daemon keeps this object between builds
	 * and a map kept here would serve a tree from before the sources changed. [mainSources] and
	 * [guardSource] are the files WorldDataGuard must list every saved-data record of the mod in, or it misses a swap of a new one.
	 */
	fun scan(
		javaRoot: File,
		clientFilter: String?,
		clientShard: String?,
		clientWeights: Map<String, Int>,
		serverFilter: String?,
		serverShard: String?,
		serverWeights: Map<String, Int>,
		serverUnitLimit: Int,
		order: String,
		mainSources: Collection<File>,
		guardSource: File,
		blankLiterals: (String) -> String,
		markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean,
		trees: MutableMap<String, ScannedTree> = mutableMapOf(),
	): GametestFound {
		val tree = trees.getOrPut(javaRoot.canonicalPath) { scanTree(javaRoot, mainSources, guardSource, blankLiterals, markedNear) }
		return select(tree, clientFilter, clientShard, clientWeights, serverFilter, serverShard, serverWeights, serverUnitLimit, order)
	}

	/** The entrypoint lists of one scanned tree after the filters and the shards, ordered: cheap, so each CI shard does it on the one scan (#1724). */
	fun select(
		tree: ScannedTree,
		clientFilter: String?,
		clientShard: String?,
		clientWeights: Map<String, Int>,
		serverFilter: String?,
		serverShard: String?,
		serverWeights: Map<String, Int>,
		serverUnitLimit: Int,
		order: String,
	): GametestFound {
		var server = tree.server.toMutableList()
		var client = tree.client.toMutableList()
		val serverEnvironments = tree.environments
		if (clientFilter != null) {
			val terms = clientFilter.split(",").map { it.trim() }
			if (terms.any { it.isEmpty() }) {
				throw GradleException("-PclientTests is '$clientFilter', expected comma-separated client test class names or globs")
			}
			val kept = mutableSetOf<String>()
			val unmatched = mutableListOf<String>()
			for (term in terms) {
				val regex = Pattern.compile(term.split("*").joinToString(".*") { Pattern.quote(it) })
				val hits = client.filter { regex.matcher(it).matches() || regex.matcher(it.substring(it.lastIndexOf(".") + 1)).matches() }
				if (hits.isEmpty()) {
					unmatched.add(term)
				}
				kept.addAll(hits)
			}
			if (unmatched.isNotEmpty()) {
				throw GradleException("-PclientTests term(s) ${unmatched.joinToString(", ") { "'$it'" }} match no client GameTest or evidence scenario; client classes: ${client.sorted().joinToString(", ") { it.substring(it.lastIndexOf(".") + 1) }}")
			}
			client = client.filter { kept.contains(it) }.toMutableList()
		}
		if (clientShard != null) {
			client = shardOf(client.map { listOf(it) }, clientShard, clientWeights, DEFAULT_CLIENT_WEIGHT, "-PclientShard", "client class").toMutableList()
		}
		if (serverFilter != null) {
			val names = serverFilter.split(",").map { it.trim() }
			if (names.any { it.isEmpty() }) {
				throw GradleException("-PgametestClasses is '$serverFilter', expected comma-separated server GameTest class names")
			}
			val simple = { className: String -> className.substring(className.lastIndexOf(".") + 1) }
			val unmatched = names.filter { name -> server.none { simple(it) == name || it == name } }
			if (unmatched.isNotEmpty()) {
				throw GradleException("-PgametestClasses name(s) ${unmatched.joinToString(", ") { "'$it'" }} match no server GameTest class")
			}
			server = server.filter { simple(it) in names || it in names }.toMutableList()
		}
		if (serverShard != null) {
			server = shardOf(campaignUnits(server, serverEnvironments), serverShard, serverWeights, DEFAULT_SERVER_WEIGHT, "-PgametestShard", "server GameTest class", serverUnitLimit).toMutableList()
		}

		fun ordered(names: List<String>): List<String> = if (order == "reverse") names.sorted().reversed() else names.sorted()
		return GametestFound(ordered(server), ordered(client))
	}
}

// The scan of the gametest sources, before any filter or shard: its own task so that a CI shard, whose -PclientShard or -PgametestShard
// differs from the compile job's, finds it UP-TO-DATE in the downloaded build/ and .gradle/ (or in the build cache) and only selects its
// shard from the result, instead of scanning the whole tree again for 9 to 15 s (#1724). A scan problem fails this task.
val scanGametestSources = tasks.register("scanGametestSources") {
	@Suppress("UNCHECKED_CAST")
	val blankLiterals = project.extra["blankLiterals"] as (String) -> String
	@Suppress("UNCHECKED_CAST")
	val markedNear = project.extra["markedNear"] as (List<String>, Int, (String) -> Boolean) -> Boolean
	// WorldDataGuard must list every saved-data record of the mod, or it misses a swap of a new one.
	val mainSources = fileTree("src/main/java") { include("**/*.java") }
	val guardSource = file("src/gametest/java/io/github/pkeppeler/deepcharter/test/support/WorldDataGuard.java")
	// -PgametestJavaRoot points the scan at another tree, so a test can feed it fixtures.
	val javaRoot = file(providers.gradleProperty("gametestJavaRoot").getOrElse("src/gametest/java"))
	val outputFile = layout.buildDirectory.file("generated/gametest-scan/tree.json")
	// Relative paths, so the build cache key is the same in any checkout directory.
	inputs.files(fileTree(javaRoot) { include("**/*.java") }).withPropertyName("gametestSources").withPathSensitivity(PathSensitivity.RELATIVE)
	inputs.files(mainSources).withPropertyName("mainSources").withPathSensitivity(PathSensitivity.RELATIVE)
	inputs.file(guardSource).withPropertyName("guardSource").withPathSensitivity(PathSensitivity.RELATIVE)
	outputs.file(outputFile)
	outputs.cacheIf { true }
	doLast {
		val tree = GametestScan.scanTree(javaRoot, mainSources.files, guardSource, blankLiterals, markedNear)
		outputFile.get().asFile.writeText(tree.toJson())
	}
}

val generateGametestModJson = tasks.register("generateGametestModJson") {
	val generatedGametestResources = layout.buildDirectory.dir("generated/gametest-resources")
	val template = file("src/gametest/fabric.mod.template.json")
	val order = providers.gradleProperty("gametestOrder").getOrElse("name")
	if (order !in listOf("name", "reverse")) {
		throw GradleException("-PgametestOrder is '$order', expected name or reverse")
	}
	inputs.property("order", order)
	// An input, so changing the filter regenerates the list.
	val clientFilter = providers.gradleProperty("clientTests").orNull
	inputs.property("clientTests", clientFilter).optional(true)
	// -PclientShard=i/n keeps the i-th of n balanced shards of the client list (after -PclientTests), weighted by client-test-weights.txt.
	val clientShard = providers.gradleProperty("clientShard").orNull
	inputs.property("clientShard", clientShard).optional(true)
	val weightsFile = file("gradle/client-test-weights.txt")
	inputs.file(weightsFile).withPropertyName("clientWeights")
	// -PgametestClasses=<name>[,...] keeps only those server GameTest classes (simple or full names), before -PgametestShard (CI's PR tier).
	val serverFilter = providers.gradleProperty("gametestClasses").orNull
	inputs.property("gametestClasses", serverFilter).optional(true)
	// -PgametestShard=i/n keeps the i-th of n balanced shards of the server list, weighted by server-test-weights.txt (CI's build shards).
	val serverShard = providers.gradleProperty("gametestShard").orNull
	inputs.property("gametestShard", serverShard).optional(true)
	val serverWeightsFile = file("gradle/server-test-weights.txt")
	inputs.file(serverWeightsFile).withPropertyName("serverWeights")
	// A campaign group heavier than a server shard may be is broken into its classes (gradle/ci-budget.txt).
	val budgetFile = file("gradle/ci-budget.txt")
	inputs.file(budgetFile).withPropertyName("ciBudget")
	val outputFile = generatedGametestResources.map { it.file("fabric.mod.json") }
	// The scan's output, which also makes this task depend on it.
	val scanned = files(scanGametestSources)
	inputs.files(scanned).withPropertyName("scannedTree")
	inputs.file(template).withPropertyName("template")
	outputs.file(outputFile)
	doLast {
		val tree = GametestScan.ScannedTree.fromJson(scanned.singleFile.readText())
		val found = GametestScan.select(tree, clientFilter, clientShard, GametestScan.parseWeights(weightsFile), serverFilter, serverShard, GametestScan.parseWeights(serverWeightsFile), GametestScan.parseBudget(budgetFile, "server-shard-seconds"), order)
		var json = template.readText()
		mapOf("SERVER_TESTS" to found.server, "CLIENT_TESTS" to found.client).forEach { (token, names) ->
			val placeholder = "\"@$token@\""
			if (!json.contains(placeholder)) {
				throw GradleException("$template lacks the $placeholder placeholder")
			}
			json = json.replace(placeholder, names.joinToString(",\n\t\t\t") { "\"$it\"" })
		}
		outputFile.get().asFile.writeText(json)
	}
}

// -PfixtureCases=<json file>: [{"name", "root", "clientTests" (string or null), "clientShard" (optional "i/n"), "clientWeights" (optional {class: seconds}), "serverFilter" (optional comma-separated server class names), "serverShard" and "serverWeights" (the same for the server list), "serverUnitLimit" (optional seconds above which a campaign group is broken into its classes), "gate" (absent, or "entity_query", "fixed_pos", "record_holder", "keep_clear", "orphan_comment", "keybind", "vanilla_sound", "null_marked" or "null_marked_roots" to run that gate over the tree instead, or "run_log", whose message holds the stale entries when it passes)}, ...]. Runs the scan over each tree and writes
// -PfixtureResults=<json file>: {name: {"ok", "message", "server", "client"}}. A tree the scan rejects is a result, not a build failure.
tasks.register("checkGametestFixtures") {
	@Suppress("UNCHECKED_CAST")
	val blankLiterals = project.extra["blankLiterals"] as (String) -> String
	@Suppress("UNCHECKED_CAST")
	val markedNear = project.extra["markedNear"] as (List<String>, Int, (String) -> Boolean) -> Boolean
	// The entity-query gate's scan (entity-query-gate.gradle.kts), which checkGametestFixtures runs over fixture trees.
	@Suppress("UNCHECKED_CAST")
	val entityQueryProblems = project.extra["entityQueryProblems"] as (File, File, (String) -> String, (List<String>, Int, (String) -> Boolean) -> Boolean) -> List<String>
	val entityQueryAdvice = project.extra["entityQueryAdvice"] as String
	// The fixed-position gate's scan (fixed-pos-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val fixedPosProblems = project.extra["fixedPosProblems"] as (File, File, (String) -> String, (List<String>, Int, (String) -> Boolean) -> Boolean) -> List<String>
	val fixedPosAdvice = project.extra["fixedPosAdvice"] as String
	// The record-holder gate's scan (record-holder-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val recordHolderProblems = project.extra["recordHolderProblems"] as (File, File, (String) -> String, (List<String>, Int, (String) -> Boolean) -> Boolean) -> List<String>
	val recordHolderAdvice = project.extra["recordHolderAdvice"] as String
	// The keep-clear gate's scan (keep-clear-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val keepClearProblems = project.extra["keepClearProblems"] as (File, File, (List<String>, Int, (String) -> Boolean) -> Boolean) -> List<String>
	val keepClearAdvice = project.extra["keepClearAdvice"] as String
	// The orphan-comment gate's scan (orphan-comment-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val orphanCommentProblems = project.extra["orphanCommentProblems"] as (Iterable<File>, File) -> List<String>
	val orphanCommentAdvice = project.extra["orphanCommentAdvice"] as String
	// The keybind gate's scan (keybind-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val keybindProblems = project.extra["keybindProblems"] as (File) -> List<String>
	val keybindAdvice = project.extra["keybindAdvice"] as String
	// The vanilla-sound gate's scan (vanilla-sound-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val vanillaSoundProblems = project.extra["vanillaSoundProblems"] as (File, (String) -> String, (List<String>) -> List<String>, (List<String>, Int, (String) -> Boolean) -> Boolean) -> List<String>
	@Suppress("UNCHECKED_CAST")
	val codeLines = project.extra["codeLines"] as (List<String>) -> List<String>
	val vanillaSoundAdvice = project.extra["vanillaSoundAdvice"] as String
	// The null-marked gate's scan (null-marked-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val nullMarkedProblems = project.extra["nullMarkedProblems"] as (File, File) -> List<String>
	val nullMarkedAdvice = project.extra["nullMarkedAdvice"] as String
	// The run-log gate's scan (log-gate.gradle.kts), run the same way.
	@Suppress("UNCHECKED_CAST")
	val logGateFixture = project.extra["logGateFixture"] as (File) -> Pair<String, String>
	val projectRoot = projectDir
	val nullMarkedRoots = project.extra["nullMarkedRoots"] as FileCollection
	val mainSources = fileTree("src/main/java") { include("**/*.java") }
	val guardSource = file("src/gametest/java/io/github/pkeppeler/deepcharter/test/support/WorldDataGuard.java")
	val cases = file(providers.gradleProperty("fixtureCases").getOrElse("missing -PfixtureCases"))
	val results = file(providers.gradleProperty("fixtureResults").getOrElse("missing -PfixtureResults"))
	outputs.upToDateWhen { false }
	doLast {
		if (!cases.isFile) {
			throw GradleException("-PfixtureCases and -PfixtureResults are required: $cases")
		}
		val report = linkedMapOf<String, Map<String, Any>>()
		val trees = mutableMapOf<String, GametestScan.ScannedTree>()
		for (c in JsonSlurper().parse(cases) as List<*>) {
			c as Map<*, *>
			val name = c["name"] as String
			try {
				if (c["gate"] == "entity_query") {
					val root = File(c["root"] as String)
					val problems = entityQueryProblems(root, root, blankLiterals, markedNear)
					if (problems.isNotEmpty()) {
						throw GradleException("Entity queries in production code. $entityQueryAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "fixed_pos") {
					val root = File(c["root"] as String)
					val problems = fixedPosProblems(root, root, blankLiterals, markedNear)
					if (problems.isNotEmpty()) {
						throw GradleException("Literal world Y, LayerChain.dimension or a raw level-height read in tests and scenarios. $fixedPosAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "reads_light") {
					val root = File(c["root"] as String)
					val problems = ReadsLightGate.problems(root.walkTopDown().filter { it.isFile }.toList(), root, blankLiterals, markedNear)
					if (problems.isNotEmpty()) {
						throw GradleException("Light reads a test cannot see:\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "record_holder") {
					val root = File(c["root"] as String)
					val problems = recordHolderProblems(root, root, blankLiterals, markedNear)
					if (problems.isNotEmpty()) {
						throw GradleException("Value-holder classes that are not records. $recordHolderAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "keep_clear") {
					val root = File(c["root"] as String)
					val problems = keepClearProblems(root, root, markedNear)
					if (problems.isNotEmpty()) {
						throw GradleException("HUD elements that no popup knows to keep clear of. $keepClearAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "orphan_comment") {
					val root = File(c["root"] as String)
					val problems = orphanCommentProblems(root.walkTopDown().toList(), root)
					if (problems.isNotEmpty()) {
						throw GradleException("Orphan comment lines. $orphanCommentAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "keybind") {
					val root = File(c["root"] as String)
					val problems = keybindProblems(root)
					if (problems.isNotEmpty()) {
						throw GradleException("Custom keys without an allow-list entry. $keybindAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "vanilla_sound") {
					val root = File(c["root"] as String)
					val problems = vanillaSoundProblems(root, blankLiterals, codeLines, markedNear)
					if (problems.isNotEmpty()) {
						throw GradleException("Banned vanilla sounds. $vanillaSoundAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "run_log") {
					val (failed, stale) = logGateFixture(File(c["root"] as String))
					if (failed.isNotEmpty()) {
						throw GradleException(failed)
					}
					report[name] = linkedMapOf("ok" to true, "message" to stale, "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "null_marked_roots") {
					// The roots the real gate scans, as project-relative paths in the message.
					report[name] = linkedMapOf("ok" to true, "message" to nullMarkedRoots.files.filter { it.isDirectory }.sorted().joinToString("\n") { it.relativeTo(projectRoot).path }, "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				if (c["gate"] == "null_marked") {
					val root = File(c["root"] as String)
					val problems = nullMarkedProblems(root, root)
					if (problems.isNotEmpty()) {
						throw GradleException("Packages NullAway does not check. $nullMarkedAdvice\n  " + problems.joinToString("\n  "))
					}
					report[name] = linkedMapOf("ok" to true, "message" to "", "server" to emptyList<String>(), "client" to emptyList<String>())
					continue
				}
				fun weights(key: String) = (c[key] as Map<*, *>? ?: emptyMap<String, Int>()).entries.associate { it.key as String to (it.value as Number).toInt() }
				val found = GametestScan.scan(File(c["root"] as String), c["clientTests"] as String?, c["clientShard"] as String?, weights("clientWeights"), c["serverFilter"] as String?, c["serverShard"] as String?, weights("serverWeights"), (c["serverUnitLimit"] as Number?)?.toInt() ?: Int.MAX_VALUE, "name", mainSources.files, guardSource, blankLiterals, markedNear, trees)
				report[name] = linkedMapOf("ok" to true, "message" to "", "server" to found.server, "client" to found.client)
			} catch (e: GradleException) {
				report[name] = linkedMapOf("ok" to false, "message" to e.message!!, "server" to emptyList<String>(), "client" to emptyList<String>())
			}
		}
		results.writeText(JsonOutput.toJson(report))
	}
}

// Reads-light gate (#1108): every method of src/main that reads light, or calls one that does, is
// @ReadsLight, so the light-wait gate above sees a test that reads light through game code. A call whose
// caller depends on no light says why with '// light-stops: <reason>'.
// tools/tests/reads_light_gate_check.py runs it over fixture trees (checkGametestFixtures).
tasks.register("checkReadsLightGate") {
	group = "verification"
	description = "Fails on a light read, or a call of a @ReadsLight method, in a src/main method that is not @ReadsLight."
	@Suppress("UNCHECKED_CAST")
	val blankLiterals = project.extra["blankLiterals"] as (String) -> String
	@Suppress("UNCHECKED_CAST")
	val markedNear = project.extra["markedNear"] as (List<String>, Int, (String) -> Boolean) -> Boolean
	val root = projectDir
	val sources = fileTree("src/main/java") { include("**/*.java") }
	inputs.files(sources).withPropertyName("mainSources")
	doLast {
		val problems = ReadsLightGate.problems(sources.files, root, blankLiterals, markedNear)
		if (problems.isNotEmpty()) {
			throw GradleException("Light reads a test cannot see:\n  " + problems.joinToString("\n  "))
		}
	}
}

tasks.named("check") { dependsOn("checkReadsLightGate") }

tasks.named<ProcessResources>("processGametestResources") {
	dependsOn(generateGametestModJson)
	from(layout.buildDirectory.dir("generated/gametest-resources"))
}
