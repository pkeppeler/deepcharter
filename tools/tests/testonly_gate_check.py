"""Tests the test-only gate (tools/TestOnlyGate.java, gradle/test-only-gate.gradle.kts): a non-private mod member that only src/gametest references
fails the build, unless production references it too, it overrides a supertype's method, it is a registered object's field, or a
`// test-seam: <reason>` marker with a reason binds to its exact declaration. Nothing is grandfathered.

Each tree is compiled with javac (a mod tree, then a test tree against it) and scanned by the gate, so it needs JDK 25 on PATH. It does not use the
Gradle batch of the other checks, so CASES is empty. Its name (testonly, not test_only) misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks
CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py testonly
"""
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
CASES = {}

# Mod files whose members the gate must leave alone, given the test calls in GREEN_USES.
MOD_GREEN = {
    "net/minecraft/world/level/block/Block.java": """package net.minecraft.world.level.block;

public class Block {
}
""",
    "fx/Blocks.java": """package fx;

import net.minecraft.world.level.block.Block;

public class Blocks {
    public static final Block HANDLE = new Block();

    public static final Object PLAIN = new Object();
}
""",
    "fx/Seams.java": """package fx;

public class Seams {
    public int sharedField = 0;

    public final int calledField = 5;

    public static final int CONSTANT = 6;

    public int calledByMod() {
        return 1;
    }

    // test-seam: the test reads the state the mod keeps private
    public int markedAbove() {
        return 2;
    }

    public int markedSameLine() { // test-seam: same-line reason
        return 3;
    }

    // test-seam: a reason long enough that palantir-java-format wraps it
    // onto a second comment line
    public int markedAboveWrapped() {
        return 5;
    }

    public int viaReference() {
        return 4;
    }

    public Runnable reference() {
        return this::viaReference;
    }
}
""",
    # Markers next to apostrophes. Against the old lexer only markedBelowJavadoc was red (it reported line 0); apostropheInMarker and
    # charThenMarker already passed and stay as regression pins for the new lexer.
    "fx/QuoteSeams.java": """package fx;

public class QuoteSeams {
    // test-seam: the test's view of the pod's state
    public int apostropheInMarker() {
        return 1;
    }

    public char charThenMarker() { return '\\''; } // test-seam: the test's quote check

    /** The chunk's javadoc above a marked member. */
    // test-seam: marked below a one-line javadoc with an apostrophe
    public int markedBelowJavadoc() {
        return 2;
    }
}
""",
    "fx/Mod.java": """package fx;

public class Mod {
    int run(Seams seams, Base base, Greeter greeter) {
        seams.sharedField = 7;
        seams.reference();
        base.put("x");
        return seams.calledByMod() + seams.calledField + greeter.waves();
    }
}
""",
    "fx/Shape.java": """package fx;

public interface Shape {
    int area();
}
""",
    "fx/Square.java": """package fx;

public class Square implements Shape {
    @Override
    public int area() {
        return 1;
    }
}
""",
    "fx/Box.java": """package fx;

public interface Box<T> {
    void put(T value);
}
""",
    "fx/Crate.java": """package fx;

public class Crate implements Box<String> {
    @Override
    public void put(String value) {
    }
}
""",
    "fx/Base.java": """package fx;

public class Base {
    public void put(String value) {
    }
}
""",
    "fx/Sub.java": """package fx;

public class Sub extends Base {
    @Override
    public void put(String value) {
    }

    public void put(int value) {
    }
}
""",
    "fx/Direction.java": """package fx;

public enum Direction {
    NORTH, SOUTH
}
""",
    "fx/Point.java": """package fx;

public record Point(int x, int y) {
}
""",
    "fx/Mixin.java": """package fx;

public @interface Mixin {
}
""",
    "fx/Registered.java": """package fx;

public @interface Registered {
}
""",
    "fx/Nullable.java": """package fx;

public @interface Nullable {
}
""",
    "fx/Injected.java": """package fx;

@Mixin
public class Injected {
    public void hook() {
    }
}
""",
    "fx/Hooks.java": """package fx;

public class Hooks {
    @Registered
    public void callback() {
    }

    @Nullable
    public String nullable() {
        return null;
    }
}
""",
    "fx/Greeter.java": """package fx;

public interface Greeter {
    default int waves() {
        return 1;
    }

    default int shout() {
        return 2;
    }
}
""",
    "fx/Polite.java": """package fx;

public class Polite implements Greeter {
}
""",
    # Return values production reads somewhere, or that no test reads: none is a test-only return (#1795).
    "fx/Kept.java": """package fx;

public class Kept implements Runnable {
    public int readOnce() {
        return 1;
    }

    public int bothDiscard() {
        return 2;
    }

    public int storedUnused() {
        return 5;
    }

    public int viaSupplier() {
        return 3;
    }

    // test-seam: the test checks the count this step reports
    public int markedReturn() {
        return 4;
    }

    @Override
    public void run() {
        readOnce();
        int read = readOnce();
        bothDiscard();
        // Stored and never used is still a read: the gate looks for a pop, not for a later use of the local.
        int unused = storedUnused();
        java.util.function.IntSupplier supplier = this::viaSupplier;
        markedReturn();
    }
}
""",
}
GREEN_USES = """
        total += seams.calledByMod() + seams.markedAbove() + seams.markedSameLine() + seams.markedAboveWrapped() + seams.viaReference() + seams.calledField;
        fx.QuoteSeams quoteSeams = new fx.QuoteSeams();
        total += quoteSeams.apostropheInMarker() + quoteSeams.charThenMarker() + quoteSeams.markedBelowJavadoc();
        total += seams.sharedField + fx.Seams.CONSTANT;
        total += new fx.Square().area() + new fx.Point(1, 2).x() + new fx.Point(1, 2).y();
        total += fx.Direction.valueOf("NORTH").ordinal() + fx.Direction.values().length;
        new fx.Crate().put("a");
        new fx.Sub().put("a");
        new fx.Injected().hook();
        new fx.Hooks().callback();
        total += new fx.Polite().waves();
        total += fx.Blocks.HANDLE == null ? 0 : 1;
        fx.Kept kept = new fx.Kept();
        kept.run();
        kept.bothDiscard();
        total += kept.readOnce() + kept.viaSupplier() + kept.markedReturn() + kept.storedUnused();
"""
# Mod files that hold the members the gate must report.
MOD_RED = {
    "fx/Reds.java": """package fx;

public class Reds {
    public Reds(int size) {
    }

    public int testOnlyField = 1;

    public int testOnly() {
        return 1;
    }

    // test-seam:
    public int bareMarker() {
        return 2;
    }

    public int viaMethodRef() {
        return 3;
    }

    public int viaLambda() {
        return 4;
    }
}
""",
    "fx/Marks.java": """package fx;

public class Marks {
    // test-seam: the int form is read by the test
    public int pick(int value) {
        return value;
    }

    public int pick(String value) {
        return 1;
    }

    public int first() { // test-seam: this marker is for first only
        return 1;
    }

    public int second() {
        return 2;
    }

    // test-seam: separated from its declaration by a blank line, so it binds to nothing

    public int blankSeparated() {
        return 3;
    }

    // test-seam: separated from its declaration by code, so it binds to nothing
    private final int gap = 0;
    public int codeSeparated() {
        return 4;
    }
}
""",
    # Production calls each only to discard its value, and the test reads it (#1795, ScrollList.placeBar in PR #1784).
    "fx/Placer.java": """package fx;

public class Placer implements Runnable {
    public java.util.Optional<String> placeBar() {
        return java.util.Optional.of("bar");
    }

    public long wideValue() {
        return 7L;
    }

    public int inLambda() {
        return 8;
    }

    // test-seam:
    public int bareSeam() {
        return 9;
    }

    @Override
    public void run() {
        placeBar();
        wideValue();
        // A lambda's body is a method of this class: the call there discards the value as well.
        Runnable later = () -> inLambda();
        later.run();
        bareSeam();
    }
}
""",
    "fx/Outer.java": """package fx;

public class Outer {
    // test-seam: the test reads the outer count
    public int deep() {
        return 1;
    }

    public static class Inner {
        public int deep() {
            return 2;
        }
    }
}
""",
}
RED_USES = """
        fx.Reds reds = new fx.Reds(3);
        total += reds.testOnly() + reds.testOnlyField + reds.bareMarker();
        java.util.function.IntSupplier reference = reds::viaMethodRef;
        Runnable lambda = () -> reds.viaLambda();
        new fx.Sub().put(1);
        total += new fx.Polite().shout();
        total += fx.Blocks.PLAIN == null ? 0 : 1;
        fx.Marks marks = new fx.Marks();
        total += marks.pick(1) + marks.pick("a") + marks.first() + marks.second() + marks.blankSeparated() + marks.codeSeparated();
        fx.Outer outer = new fx.Outer();
        total += outer.deep() + new fx.Outer.Inner().deep();
        new fx.Hooks().nullable();
        fx.Placer placer = new fx.Placer();
        placer.run();
        total += placer.placeBar().map(String::length).orElse(0) + (int) placer.wideValue();
        total += placer.inLambda() + placer.bareSeam();
"""

# One class per apostrophe placement, so each case is red or green on its own: the old lexer lost its place at the first apostrophe
# in a comment and then misread every later line, which would make cases in one file fail by cascade. Each declares m() (or the field f)
# as a test-only member after the placement. Against the old lexer OneLineJavadoc, BlockComment and InlineJavadoc were red (line 0); every other
# case here passed and stays as a regression pin for the new lexer.
# (name, class body, member): member is the method m() or the field f
QUOTE_CASES = [
    ("OneLineJavadoc", "    /** The chunk's one-line javadoc. */\n    public int m() {\n        return 1;\n    }", "m()"),
    ("MultiLineJavadoc", "    /**\n     * The chunk's multi-line javadoc,\n     * and the test's second line.\n     */\n    public int m() {\n        return 1;\n    }", "m()"),
    ("BlockComment", "    /* A block comment, it's here. */\n    public int m() {\n        return 1;\n    }", "m()"),
    ("MultiLineBlockComment", "    /* A block comment that opens here, it's\n       still open here, with a { brace and a '\n       closed here. */\n    public int m() {\n        return 1;\n    }", "m()"),
    ("LineComment", "    // A line comment, it's here.\n    public int m() {\n        return 1;\n    }", "m()"),
    ("TrailingComment", "    public int m() { // it's a trailing comment\n        return 1;\n    }", "m()"),
    ("InlineJavadoc", "    /** It's a javadoc before code on the same line. */ public int m() {\n        return 1;\n    }", "m()"),
    ("AfterInlineBlock", "    public int m() { /* it's { */\n        return 1;\n    }", "m()"),
    ("StringField", "    public String f = \"it's a string\";", "f"),
    ("AfterString", "    public int m() {\n        return \"it's\".length();\n    }", "m()"),
    ("AfterQuoteChar", "    public int m() {\n        return '\\'';\n    }", "m()"),
    ("AfterEscapedBackslashChar", "    public int m() {\n        return '\\\\';\n    }", "m()"),
    ("TextBlockField", "    public String f = \"\"\"\n        it's a text block with a } brace\n        // and slashes, and a /* that never closes\n        \"\"\";", "f"),
    ("AfterTextBlock", "    private String t = \"\"\"\n        it's a text block with a } brace\n        // and slashes, and a /* that never closes\n        \"\"\";\n\n    public int m() {\n        return t.length();\n    }", "m()"),
]
for name, body, _ in QUOTE_CASES:
    MOD_RED[f"fx/Q{name}.java"] = f"package fx;\n\npublic class Q{name} {{\n{body}\n}}\n"
RED_USES += "".join(
    f"        fx.Q{name} q{name} = new fx.Q{name}();\n        total += q{name}.{'m()' if member == 'm()' else 'f.length()'};\n"
    for name, _, member in QUOTE_CASES)
BARE = "; its '// test-seam:' marker has no reason"
# (file, declaration text, how the gate names it, its --list key)
RED = [
    ("fx/Reds.java", "public Reds(int size)", "new Reds(int)", "fx.Reds#<init>(I)", ""),
    ("fx/Reds.java", "public int testOnlyField", "Reds.testOnlyField", "fx.Reds#testOnlyField", ""),
    ("fx/Reds.java", "public int testOnly()", "Reds.testOnly()", "fx.Reds#testOnly()", ""),
    ("fx/Reds.java", "public int bareMarker()", "Reds.bareMarker()", "fx.Reds#bareMarker()", BARE),
    ("fx/Reds.java", "public int viaMethodRef()", "Reds.viaMethodRef()", "fx.Reds#viaMethodRef()", ""),
    ("fx/Reds.java", "public int viaLambda()", "Reds.viaLambda()", "fx.Reds#viaLambda()", ""),
    ("fx/Sub.java", "public void put(int value)", "Sub.put(int)", "fx.Sub#put(I)", ""),
    ("fx/Greeter.java", "default int shout()", "Greeter.shout()", "fx.Greeter#shout()", ""),
    ("fx/Blocks.java", "public static final Object PLAIN", "Blocks.PLAIN", "fx.Blocks#PLAIN", ""),
    ("fx/Marks.java", "public int pick(String value)", "Marks.pick(String)", "fx.Marks#pick(Ljava/lang/String;)", ""),
    ("fx/Marks.java", "public int second()", "Marks.second()", "fx.Marks#second()", ""),
    ("fx/Marks.java", "public int blankSeparated()", "Marks.blankSeparated()", "fx.Marks#blankSeparated()", ""),
    ("fx/Marks.java", "public int codeSeparated()", "Marks.codeSeparated()", "fx.Marks#codeSeparated()", ""),
    ("fx/Outer.java", "        public int deep()", "Outer.Inner.deep()", "fx.Outer$Inner#deep()", ""),
    ("fx/Hooks.java", "public String nullable()", "Hooks.nullable()", "fx.Hooks#nullable()", ""),
]
# (file, declaration text, how the gate names it): methods whose value only the test reads
RETURNS = [
    ("fx/Placer.java", "public java.util.Optional<String> placeBar()", "Placer.placeBar()", ""),
    ("fx/Placer.java", "public long wideValue()", "Placer.wideValue()", ""),
    ("fx/Placer.java", "public int inLambda()", "Placer.inLambda()", ""),
    ("fx/Placer.java", "public int bareSeam()", "Placer.bareSeam()", BARE),
]
RED += [
    (f"fx/Q{name}.java", "public int m()" if member == "m()" else "public String f", f"Q{name}.{member}", f"fx.Q{name}#{member}", "")
    for name, _, member in QUOTE_CASES
]


def test_sources(uses: str) -> dict[str, str]:
    return {"fxtest/ModTest.java": f"""package fxtest;

public class ModTest {{
    int run() {{
        int total = 0;
        fx.Seams seams = new fx.Seams();{uses}
        return total;
    }}
}}
"""}


def write(directory: Path, files: dict[str, str]) -> list[str]:
    paths = []
    for name, body in files.items():
        path = directory / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body)
        paths.append(str(path))
    return paths


class Tree:
    """A mod tree and a test tree, compiled once; `scan` runs the gate over them."""

    def __init__(self, mod: dict[str, str], tests: dict[str, str], delete: tuple[str, ...] = ()):
        self.directory = tempfile.TemporaryDirectory()
        self.work = Path(self.directory.name)
        self.mod = mod
        mod_classes, test_classes = self.work / "classes/mod", self.work / "classes/test"
        for classes in (mod_classes, test_classes):
            classes.mkdir(parents=True)
        subprocess.run(["javac", "-d", str(mod_classes), *write(self.work / "mod", mod)], check=True)
        subprocess.run(["javac", "-cp", str(mod_classes), "-d", str(test_classes), *write(self.work / "test", tests)], check=True)
        for name in delete:
            (mod_classes / name).unlink()

    def line(self, file: str, text: str) -> int:
        lines = self.mod[file].splitlines()
        return next(number for number, line in enumerate(lines, 1) if text in line)

    def scan(self) -> subprocess.CompletedProcess[str]:
        command = ["java", str(REPO / "tools/TestOnlyGate.java"), "--production", str(self.work / "classes/mod"),
                   "--tests", str(self.work / "classes/test"), "--sources", str(self.work / "mod"), "--root", str(self.work)]
        done = subprocess.run(command, capture_output=True, text=True, check=False)
        done.stderr = "".join(line for line in done.stderr.splitlines(keepends=True) if not line.startswith("Picked up"))
        return done

    def expected(self) -> set[str]:
        return {f"mod/{file}:{self.line(file, text)} {label} is referenced only from src/gametest (first: ModTest){extra}"
                for file, text, label, _, extra in RED} | {
            f"mod/{file}:{self.line(file, text)} {label} returns a value only src/gametest reads; production discards it (first: ModTest){extra}"
            for file, text, label, extra in RETURNS}


def findings(done: subprocess.CompletedProcess[str]) -> set[str]:
    return {line.strip() for line in done.stderr.splitlines() if line.startswith("  ")}


def require_jdk_25() -> None:
    done = subprocess.run(["java", "-version"], capture_output=True, text=True, check=False)
    match = re.search(r'version "(\d+)', done.stderr)
    if match is None or int(match.group(1)) < 25:
        raise RuntimeError(f"the test-only gate check needs JDK 25 on PATH (the gate uses the class-file API and switch patterns), got: {done.stderr.strip()!r}")


class TestOnlyGateTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        require_jdk_25()
        cls.red = Tree({**MOD_GREEN, **MOD_RED}, test_sources(GREEN_USES + RED_USES))
        cls.green = Tree(MOD_GREEN, test_sources(GREEN_USES))
        cls.missing = Tree(
            {"fx/Missing.java": "package fx;\n\npublic class Missing {\n}\n",
             "fx/Child.java": "package fx;\n\npublic class Child extends Missing {\n    public void run() {\n    }\n}\n"},
            {"fxtest/ModTest.java": "package fxtest;\n\npublic class ModTest {\n    void run() {\n        new fx.Child().run();\n    }\n}\n"},
            delete=("fx/Missing.class",))

    @classmethod
    def tearDownClass(cls):
        for tree in (cls.red, cls.green, cls.missing):
            tree.directory.cleanup()

    def test_test_only_members_and_a_bare_marker_fail(self):
        done = self.red.scan()
        self.assertEqual(1, done.returncode, done.stderr)
        self.assertEqual(self.red.expected(), findings(done))
        self.assertIn("// test-seam: <why it is deliberate>", done.stderr)

    def test_referenced_overriding_marked_annotated_and_registered_members_pass(self):
        done = self.green.scan()
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertEqual("", done.stderr)

    def test_a_supertype_that_cannot_be_loaded_fails_loud(self):
        done = self.missing.scan()
        self.assertEqual(1, done.returncode)
        self.assertIn("cannot load fx/Missing, a supertype of fx/Child", done.stderr)

    def test_a_finding_never_reports_line_zero(self):
        self.assertNotIn(":0 ", self.red.scan().stderr)

    def test_a_source_the_parser_cannot_close_fails_loud_naming_the_file(self):
        # Compiled whole, then the closing quotes are removed so the source ends inside a text block.
        tree = Tree(
            {"fx/Open.java": "package fx;\n\npublic class Open {\n    public String text = \"\"\"\n        x\n        \"\"\";\n\n    public int run() {\n        return 1;\n    }\n}\n"},
            {"fxtest/ModTest.java": "package fxtest;\n\npublic class ModTest {\n    int run() {\n        return new fx.Open().run() + new fx.Open().text.length();\n    }\n}\n"})
        self.addCleanup(tree.directory.cleanup)
        source = tree.work / "mod/fx/Open.java"
        source.write_text(source.read_text().replace('        """;', "        "))
        done = tree.scan()
        self.assertEqual(1, done.returncode, done.stderr)
        self.assertIn("mod/fx/Open.java", done.stderr)
        self.assertIn("lost its place", done.stderr)
