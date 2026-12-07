// Orphan-comment gate (#1052): palantir-java-format wraps a `//` comment past 120 columns mid-sentence and leaves the last word alone on a
// line of its own; nobody reflows it. This fails the build on a `//` line holding exactly one word when the `//` line directly above it has
// the same indent, is at least 100 columns long (indent included: the wrap signature, since Spotless wraps at 120 and a deliberate one-word
// comment such as `// north` / `// south` follows a short line), and ends without sentence-ending punctuation (. ! ? : ;).
//
// Not a hit: a lone word after a line that ends a sentence or a colon (a new thought, or a list heading); a lone `// TODO`, `// FIXME`,
// `// XXX`, `// HACK` or `// NOTE`; a word ending in a colon (a `// colour-ok:` style marker with the reason on the next line); a list item
// (`-`, `*`, `1.`, `2)`); a token that starts with anything but a letter, digit, bracket (`(`, `[`, `{`) or quote (a lone `}` of
// commented-out code); a lone word at another indent than the line above, below a line that is not a `//` comment, or below a rule line with
// no letter or digit (a `// -----` section banner). Accepted trade-off: an orphan after a line ending in `.`, `:` or `;` that is really
// mid-sentence (`e.g.`, `i.e.`) is not caught. Scope: the files Spotless formats (src/**/*.java, gradle/OomProbe.java, tools/TestOnlyGate.java),
// because Spotless is what wraps them.
//
// A hand or script rewrap leaves two or three words alone instead (#1872). Such a short line is a hit under the same rule for the line
// above, when it also sits mid-sentence: it ends without sentence-ending punctuation and the line below is a `//` line of text at the same
// indent. Not a hit: a short line that ends a sentence, or that closes its comment (no `//` text line below); a list item; a marker
// comment (first word a hyphenated `name:` such as `enum-default:`, or a TODO-style word with or without a colon); a URL; a code fragment
// (`=`, `;`, `{`, `}`, `->` or a call such as `f(x)`, where an inline Javadoc tag such as `{@link Foo}` and a plural `(s)` count as
// prose); four words or more.
//
// tools/tests/orphan_comment_gate_check.py runs the scan over fixture trees (checkGametestFixtures in gametest.gradle.kts).
object OrphanCommentGate {
	private val COMMENT = Regex("""^(\s*)//\s+(\S.*?)\s*$""")
	private val WORD = Regex("""^[\p{L}\p{N}(\[{`'"][^\s]*$""")
	private val LIST_ITEM = Regex("""^\d+[.)]$""")
	private val MARKER_WORD = Regex("""^(TODO|FIXME|XXX|HACK|NOTE)$""")
	private val HAS_TEXT = Regex("""[\p{L}\p{N}]""")
	private val SENTENCE_END = Regex("""[.!?:;]$""")
	private val MARKER = Regex("""^([a-z]+(-[a-z]+)+:|(TODO|FIXME|XXX|HACK|NOTE):?)$""")
	private val CODE = Regex("""[=;{}]|->|\w\(""")
	private val PROSE_TAG = Regex("""\{@\w+[^{}]*\}|\(s\)""")
	private const val SHORT_WORDS = 3
	// Spotless wraps at 120, so a real orphan follows a nearly full line; shorter lines hold deliberate one-word comments.
	private const val WRAP_COLUMNS = 100

	/** 1-based lines of each orphan line in {@code text}, with its words. */
	fun violations(text: String): List<Pair<Int, String>> {
		val lines = text.lines()
		val found = mutableListOf<Pair<Int, String>>()
		for (i in 1 until lines.size) {
			val orphan = COMMENT.matchEntire(lines[i]) ?: continue
			val body = orphan.groupValues[2]
			val words = body.split(Regex("""\s+"""))
			if (words.size > SHORT_WORDS || !WORD.matches(words[0]) || LIST_ITEM.matches(words[0])) continue
			if (words.size == 1) {
				if (MARKER_WORD.matches(body) || body.endsWith(":")) continue
			} else if (MARKER.matches(words[0]) || SENTENCE_END.containsMatchIn(body) || "://" in body ||
				CODE.containsMatchIn(body.replace(PROSE_TAG, "")) ||
				!continuesBelow(lines, i, orphan.groupValues[1])) continue
			val above = COMMENT.matchEntire(lines[i - 1]) ?: continue
			if (above.groupValues[1] != orphan.groupValues[1] || SENTENCE_END.containsMatchIn(above.groupValues[2]) ||
				lines[i - 1].trimEnd().length < WRAP_COLUMNS || !HAS_TEXT.containsMatchIn(above.groupValues[2])) continue
			found.add(i + 1 to body)
		}
		return found
	}

	/** Whether the line after {@code i} is a `//` line of text at {@code indent}: the sentence runs on past the short line. */
	private fun continuesBelow(lines: List<String>, i: Int, indent: String): Boolean {
		val below = lines.getOrNull(i + 1)?.let { COMMENT.matchEntire(it) } ?: return false
		return below.groupValues[1] == indent && HAS_TEXT.containsMatchIn(below.groupValues[2])
	}
}

val orphanCommentAdvice = "A wrap left the end of a // comment line alone on a short line of its own. Reflow the comment to 120 columns: " +
	"join the words to the line above and re-wrap there if the line runs over."

/** The problems (file:line message) in the .java files under {@code root}, relative to {@code base}. */
val orphanCommentProblems: (Iterable<File>, File) -> List<String> = { files, base ->
	val problems = mutableListOf<String>()
	files.filter { it.isFile && it.name.endsWith(".java") }.sorted().forEach { source ->
		OrphanCommentGate.violations(source.readText()).forEach { (n, words) ->
			val kind = if (' ' in words) "short" else "one-word"
			problems.add("${source.relativeTo(base)}:$n $kind comment line '$words' continues the comment above")
		}
	}
	problems
}
// Shared with checkGametestFixtures (gametest.gradle.kts), as keep-clear-gate.gradle.kts does.
extra["orphanCommentProblems"] = orphanCommentProblems
extra["orphanCommentAdvice"] = orphanCommentAdvice

tasks.register("checkOrphanCommentGate") {
	group = "verification"
	description = "Fails on a // comment line of one to three words that continues the // line above it (a wrap left it)."
	val root = projectDir
	val sources = fileTree(root) { include("src/**/*.java", "gradle/OomProbe.java", "tools/TestOnlyGate.java") }
	val problemsIn = orphanCommentProblems
	val advice = orphanCommentAdvice
	inputs.files(sources).withPropertyName("sources")
	doLast {
		val problems = problemsIn(sources.files, root)
		if (problems.isNotEmpty()) {
			throw GradleException("Orphan comment lines. $advice\n  " + problems.joinToString("\n  "))
		}
	}
}

tasks.named("check") { dependsOn("checkOrphanCommentGate") }
