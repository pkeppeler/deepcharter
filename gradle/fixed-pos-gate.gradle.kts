// Fixed-position gate (#533, #741, evidence.md): a GameTest or evidence scenario that stages at a literal world Y breaks when the world moves, and a
// Y near a layer floor records the signal-decay blackout (#543). This fails the build on one anywhere in src/gametest/java unless the statement it is
// in, or the comment lines above that statement, carry `// fixed-pos: <reason>`: a reason that says why this place cannot come from the colony's
// anchors, a carved RoomCarver room, the layer's geometry, the decay tuning (EvidenceScenario.LIVE_GAUGES_FLOOR_Y) or TestLayers (test/support), the
// one place a layer and a local Y become a level and a world position. It also flags `LayerChain.dimension(` anywhere but TestLayers: a test asks
// TestLayers for a level (a layer's own key is TestLayers.dimension).
//
// What it flags, on code with comments and string literals blanked:
//   - a constant named Y or *_Y set to a numeric literal (FLOOR_Y = 4); one derived from it (FLOOR_Y - 4) is not. A GUI pixel passes (#1488): a
//     constant that is private, used, and whose every use is a whole top-level argument, NAME or NAME plus or minus a literal, of an unqualified
//     ClientCursor.moveTo or zoomStill. Limits, all failing closed: the scan reads one file, so a constant that is not private stays a world Y; any
//     other use (inside a larger expression, through a local, qualified as this.NAME or Owner.NAME) keeps it one; and `private` is read on the
//     declaration's own line, so a declaration wrapped below its modifiers stays one;
//   - a literal Y, of any size, in new BlockPos(x, y, z), BlockPos.containing, new Vec3 or new Vec3i when X and Z are literals of 100 or more in
//     magnitude too: an absolute place (new BlockPos(3616, 40, 3616));
//   - a literal Y in teleportTo, setPos, setPosRaw, moveTo, snapTo, absMoveTo or atY, except an unqualified ClientCursor.moveTo(context, guiX, guiY),
//     which moves the test's cursor by GUI pixels (a qualified one, a.ClientCursor.moveTo, fails closed);
//   - an int or long local or field whose name ends in floor, ceiling or roomY (floor, shallowFloor, LOCAL_FLOOR, ROOM_Y) set to a numeric literal: in a
//     layer test a bare `int floor = 60` stages in the surface band and passes, so the Y comes from TestLayers.worldY or a band read. A name that is an
//     offset or a size (GALLERY_FLOOR, a pad's FLOOR) takes the marker.
// What it leaves alone, on purpose: a vector with a small or non-literal X or Z (new Vec3(0, 1.62, -4), new BlockPos(-6, 0, -7), new BlockPos(X, 100, Z)).
// The scenarios hold about a hundred of the small ones and every one is an offset from a place the scenario derived, which no scan of the text can
// tell from a position. A literal X or Z alone is not flagged either: a scenario stages in its own carved room, far out in a layer's dimension,
// where no world change reaches it. Known blind spots, so a reviewer must still look: a Y held in a name that does not end in floor, ceiling or roomY (`int base = 4`), a Y
// assigned after its declaration, a Y reached by `.above(n)` or `.offset(...)` from a position that is only known at run time, a Y with a variable X
// or Z (`new BlockPos(X, 100, Z)`), and a call split from its own parenthesis by a line break.
//
// It also fails a raw read of a level's height anywhere but TestLayers: getMinY, getMaxY, getMinBuildHeight, getMaxBuildHeight, and getHeight on a receiver whose
// text names a level (level, world, layer, dimension, surface, overworld, nether, one, two, from, to, end). A layer is a band of a level, so a test asks
// TestLayers.band(level, layer) for its floor, top and height; a read that really is about the level (the world bottom of a test world, the Nether, a whole
// test dimension) ends with, or sits under the comment lines of, `// level-height: <reason>`, a different marker from fixed-pos. Blind spots: a getHeight
// whose receiver is a local with another name (`var w = ...; w.getHeight()`), a height read through dimensionType(), a method reference (`Level::getMinY`), and `isInsideBuildHeight` or `isOutsideBuildHeight`, which compare a Y with the level's height
// (ScannerFrameTimeClientTest, LayerTerrainScenario).
//
// tools/tests/fixed_pos_gate_check.py runs the scan over fixture trees (checkGametestFixtures in gametest.gradle.kts), so a change that makes
// the pattern miss fails there, not silently.
object FixedPosGate {
	private val NUMBER = Regex("""[-+]?\d[\d_]*(?:\.\d+)?[dDfFlL]?""")
	private val MARKER = Regex("""//\s*fixed-pos:\s*\S""")
	private val CONSTANT = Regex("""\b(?:int|long|float|double)\s+((?:[A-Z0-9]+_)*Y)\s*=\s*${NUMBER.pattern}\s*;""")
	private val BAND_Y = Regex("""\b(?:int|long)\s+\w*(?:[Ff]loor|FLOOR|[Cc]eiling|CEILING|[Rr]oomY|ROOM_Y)\s*=\s*${NUMBER.pattern}\s*;""")
	private val POSITION = Regex("""\b(?:new\s+(?:BlockPos|Vec3i|Vec3)|BlockPos\s*\.\s*containing)\s*\(""")
	private val MOVE = Regex("""(\w*)\s*\.\s*(teleportTo|setPosRaw|setPos|moveTo|snapTo|absMoveTo|atY)\s*\(""")
	// Calls whose arguments are GUI pixels, not world places: the test cursor (ClientCursor.moveTo(context, guiX, guiY)) and a still's close-up cut
	// (EvidenceScenario.zoomStill(context, still, zoom, x, y, width, height)).
	private val GUI_CALL = Regex("""(?<![\w.])(?:ClientCursor\s*\.\s*moveTo|zoomStill)\s*\(""")
	private val PRIVATE = Regex("""\bprivate\b[^;{}()]*$""")
	private val LAYER_DIMENSION = Regex("""\bLayerChain\s*\.\s*dimension\s*\(""")
	private val LEVEL_HEIGHT_MARKER = Regex("""//\s*level-height:\s*\S""")
	private val LEVEL_EDGE = Regex("""\.\s*(?:getMinY|getMaxY|getMinBuildHeight|getMaxBuildHeight)\s*\(\s*\)""")
	private val LEVEL_SIZE = Regex("""(\b\w+(?:\([^()]*\))?(?:\s*\.\s*\w+\([^()]*\))*)\s*\.\s*getHeight\s*\(\s*\)""")
	private val LEVEL_NAME = Regex("""(?i)level|world|layer|dimension|surface|overworld|nether|\b(?:one|two|from|to|end)\b""")
	private val COMMENT = Regex("(?s)/\\*.*?\\*/|//[^\\n]*")
	private val notNewline = Regex("[^\\n]")
	private const val MIN_LITERAL_XZ = 100.0

	private fun isNumber(argument: String?): Boolean = argument != null && NUMBER.matches(argument)

	private fun magnitude(argument: String): Double = Math.abs(argument.replace("_", "").trimEnd('d', 'D', 'f', 'F', 'l', 'L').toDouble())

	/** The top-level arguments of the call whose opening parenthesis ends just before {@code from}. */
	private fun arguments(code: String, from: Int): List<String> {
		val found = mutableListOf<String>()
		val current = StringBuilder()
		var depth = 1
		var i = from
		while (i < code.length && depth > 0) {
			val c = code[i]
			if (c == '(' || c == '[' || c == '{') depth++
			if (c == ')' || c == ']' || c == '}') depth--
			if (depth == 0) break
			if (c == ',' && depth == 1) {
				found.add(current.toString().trim())
				current.setLength(0)
			} else {
				current.append(c)
			}
			i++
		}
		found.add(current.toString().trim())
		return found
	}

	/** The index of the parenthesis that closes the call whose opening parenthesis ends just before {@code from}. */
	private fun callEnd(code: String, from: Int): Int {
		var depth = 1
		var i = from
		while (i < code.length) {
			val c = code[i]
			if (c == '(' || c == '[' || c == '{') depth++
			if (c == ')' || c == ']' || c == '}') depth--
			if (depth == 0) return i
			i++
		}
		return code.length
	}

	/** The ranges of the top-level arguments, trimmed, of the call whose opening parenthesis ends just before {@code from}. */
	private fun argumentRanges(code: String, from: Int): List<IntRange> {
		val end = callEnd(code, from)
		val found = mutableListOf<IntRange>()
		var depth = 0
		var start = from
		for (i in from..end) {
			val c = if (i < code.length) code[i] else ')'
			if (c == '(' || c == '[' || c == '{') depth++
			if (c == ')' || c == ']' || c == '}') depth--
			if ((c == ',' && depth == 0) || i == end) {
				var a = start
				var b = i - 1
				while (a <= b && code[a].isWhitespace()) a++
				while (b >= a && code[b].isWhitespace()) b--
				found.add(a..b)
				start = i + 1
			}
		}
		return found
	}

	/**
	 * Whether the constant {@code match} names is a GUI pixel: it is private, so the scan sees every use; it is used; and every use, qualified or not,
	 * is a whole GUI argument, the bare name or the name plus or minus a literal. Any other use keeps it a world Y.
	 */
	private fun guiOnly(code: String, match: MatchResult, guiArguments: List<IntRange>): Boolean {
		if (!PRIVATE.containsMatchIn(code.substring(code.lastIndexOf('\n', match.range.first) + 1, match.range.first))) return false
		val name = match.groups[1]!!
		val whole = Regex("""${name.value}(?:\s*[-+]\s*${NUMBER.pattern})?""")
		val uses = Regex("""\b${name.value}\b""").findAll(code).filter { it.range.first != name.range.first }.toList()
		return uses.isNotEmpty() && uses.all { use ->
			guiArguments.any { it.first == use.range.first && whole.matches(code.substring(it.first, it.last + 1)) }
		}
	}

	/** Lines (1-based) of {@code text}, already passed through blankLiterals, with a literal world Y or a LayerChain.dimension call and no marker on their statement or the comment lines above it. */
	fun violations(text: String, markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean): List<Int> {
		val code = COMMENT.replace(text) { it.value.replace(notNewline, " ") }
		val lines = text.reader().readLines()
		val starts = mutableListOf<Int>()
		val guiCalls = GUI_CALL.findAll(code).toList()
		val guiArguments = guiCalls.flatMap { argumentRanges(code, it.range.last + 1) }
		CONSTANT.findAll(code).filter { !guiOnly(code, it, guiArguments) }.forEach { starts.add(it.range.first) }
		BAND_Y.findAll(code).forEach { starts.add(it.range.first) }
		POSITION.findAll(code).forEach { match ->
			val args = arguments(code, match.range.last + 1)
			if (args.size == 3 && args.all { isNumber(it) } && magnitude(args[0]) >= MIN_LITERAL_XZ && magnitude(args[2]) >= MIN_LITERAL_XZ) starts.add(match.range.first)
		}
		MOVE.findAll(code).forEach { match ->
			val args = arguments(code, match.range.last + 1)
			// An unqualified ClientCursor.moveTo(context, guiX, guiY) moves the test's cursor by GUI pixels: a moveTo on any other receiver is a world move.
			if (guiCalls.any { it.range.first == match.range.first }) return@forEach
			val y = when (match.groupValues[2]) {
				"atY" -> args.firstOrNull()
				// teleportTo(level, x, y, z, relatives, yaw, pitch, ...) against teleportTo(x, y, z) and teleportTo(level, pos, yaw, pitch).
				"teleportTo" -> if (args.size >= 5) args[2] else if (args.size == 3) args[1] else null
				else -> if (args.size >= 3) args[1] else null
			}
			if (isNumber(y)) starts.add(match.groups[2]!!.range.first)
		}
		LAYER_DIMENSION.findAll(code).forEach { starts.add(it.range.first) }
		return starts.map { code.substring(0, it).count { c -> c == '\n' } }.distinct().sorted()
			.filter { !markedNear(lines, it) { line -> MARKER.containsMatchIn(line) } }
			.map { it + 1 }
	}

	/** Lines (1-based) of {@code text}, already passed through blankLiterals, that read a level's height and carry no `// level-height: <reason>` marker. */
	fun levelHeightReads(text: String, markedNear: (List<String>, Int, (String) -> Boolean) -> Boolean): List<Int> {
		val code = COMMENT.replace(text) { it.value.replace(notNewline, " ") }
		val lines = text.reader().readLines()
		val starts = mutableListOf<Int>()
		LEVEL_EDGE.findAll(code).forEach { starts.add(it.range.first) }
		LEVEL_SIZE.findAll(code).filter { LEVEL_NAME.containsMatchIn(it.groupValues[1]) }.forEach { starts.add(it.range.first) }
		return starts.map { code.substring(0, it).count { c -> c == '\n' } }.distinct().sorted()
			.filter { !markedNear(lines, it) { line -> LEVEL_HEIGHT_MARKER.containsMatchIn(line) } }
			.map { it + 1 }
	}
}

val fixedPosAdvice = "Derive the place: TestLayers (test/support: TestLayers.level, TestLayers.worldY, TestLayers.pos), the colony's anchors (Colony.anchor, ColonySite), a RoomCarver room, the layer's own geometry, or " +
	"EvidenceScenario.LIVE_GAUGES_FLOOR_Y and the decay tuning. A place that cannot be derived ends with '// fixed-pos: <reason>'. Not flagged, so check by eye: " +
	"a Y in a name that does not end in floor, ceiling or roomY, a Y set after its declaration, .above(n) from a run-time position, a Y beside a variable X or Z, and small all-literal offsets. See evidence.md."

/** The problems (file:line message) in the tests, scenarios and test support under {@code root}, relative to {@code base}. */
val fixedPosProblems: (File, File, (String) -> String, (List<String>, Int, (String) -> Boolean) -> Boolean) -> List<String> = { root, base, blankLiterals, markedNear ->
	val problems = mutableListOf<String>()
	root.walkTopDown().filter { it.isFile && it.name.endsWith(".java") && it.name != "TestLayers.java" }.toList().sorted().forEach { source ->
		val lines = source.reader().readLines()
		FixedPosGate.violations(blankLiterals(source.readText()), markedNear).forEach { n ->
			val what = if (lines[n - 1].contains("LayerChain")) "names LayerChain.dimension, which only TestLayers may" else "stages at a literal world Y, which breaks when the world moves or lands in the signal-decay blackout"
			problems.add("${source.relativeTo(base)}:$n $what: ${lines[n - 1].trim()}")
		}
		FixedPosGate.levelHeightReads(blankLiterals(source.readText()), markedNear).forEach { n ->
			problems.add("${source.relativeTo(base)}:$n reads a level's height, which only TestLayers may unless the read is about the level and not a layer (TestLayers.band(level, layer) gives a layer's floor, top and height; otherwise end with '// level-height: <reason>'): ${lines[n - 1].trim()}")
		}
	}
	problems
}
// Shared with checkGametestFixtures (gametest.gradle.kts), which runs the scan over fixture trees.
extra["fixedPosProblems"] = fixedPosProblems
extra["fixedPosAdvice"] = fixedPosAdvice

tasks.register("checkFixedPosGate") {
	group = "verification"
	description = "Fails on a literal world Y or a LayerChain.dimension call in src/gametest that carries no '// fixed-pos: <reason>' marker, and on a raw level-height read that carries no '// level-height: <reason>' marker (TestLayers.java is exempt)."
	@Suppress("UNCHECKED_CAST")
	val blankLiterals = project.extra["blankLiterals"] as (String) -> String
	@Suppress("UNCHECKED_CAST")
	val markedNear = project.extra["markedNear"] as (List<String>, Int, (String) -> Boolean) -> Boolean
	val root = projectDir
	val gametestRoot = file("src/gametest/java")
	val scenarios = fileTree(gametestRoot) { include("**/*.java") }
	val problemsIn = fixedPosProblems
	val advice = fixedPosAdvice
	inputs.files(scenarios).withPropertyName("sources")
	doLast {
		val problems = problemsIn(gametestRoot, root, blankLiterals, markedNear)
		if (problems.isNotEmpty()) {
			throw GradleException("Literal world Y, LayerChain.dimension or a raw level-height read in tests and scenarios. $advice\n  " + problems.joinToString("\n  "))
		}
	}
}

tasks.named("check") { dependsOn("checkFixedPosGate") }
