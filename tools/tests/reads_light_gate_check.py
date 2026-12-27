"""Tests the reads-light gate in gradle/gametest.gradle.kts: a light read in src/main outside a @ReadsLight method fails the build, and so does
a call of a @ReadsLight method from a method that is not one and does not say why the dependency stops there.

Its fixture trees go through checkGametestFixtures in one Gradle run (gate_checks.py, gate_batch.py), so it needs the repo's Gradle wrapper on
JDK 25. Its name misses the test_*.py glob of the tool-tests job; the build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py reads_light
"""
import unittest

import gate_batch
from gate_batch import Case

MARK = "// light-stops:"
READER = """
package fixture.a;

public class Reader {
    @ReadsLight
    public static boolean dark(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos) < 3;
    }

    @ReadsLight
    public boolean glows(ServerLevel level) {
        return level.getMaxLocalRawBrightness(pos) > 0;
    }

    @ReadsLight
    boolean near(ServerLevel level) {
        return level.getRawBrightness(pos, 0) > 0;
    }
}
"""
CLEAN = {
    "Reader.java": READER,
    "Carries.java": """
package fixture.b;

import java.util.List;

public class Carries {
    @ReadsLight
    public static boolean carries(ServerLevel level) {
        return Reader.dark(level, pos);
    }

    @ReadsLight
    @SuppressWarnings({"unused"})
    static <T> List<T> wrapped(ServerLevel level) throws IllegalStateException {
        Runnable later = () -> {
            carries(level);
        };
        return List.of();
    }

    private static void tick(ServerLevel level) {
        // light-stops: the level's own tick is the only way here
        carries(level);
        carries(level); // light-stops: a reason on the same line
    }
}
""",
    "Says.java": """
package fixture.e;

public class Says {
    // light-stops: the value only picks who is sent a packet again
    static int print(ServerLevel level) {
        Reader.dark(level, pos);
        return level.getBrightness(LightLayer.BLOCK, pos);
    }

    static void caller(ServerLevel level) {
        print(level);
    }
}
""",
    "Elsewhere.java": """
package fixture.c;

public class Elsewhere {
    // Reader.dark(level, pos) and getBrightness in a comment are no call and no read.
    static void passes(ServerLevel level, BlockPos pos) {
        String text = "Reader.dark(level, pos) reads getBrightness";
        Other.dark(level, pos);
        // A package-private method of another package: nothing here can call it.
        something.near(level);
        level.getLightEngine().checkBlock(pos);
        int darken = level.getSkyDarken();
    }
}
""",
}


def method(body: str, package: str = "fixture.d", header: str = "public class Caller", imports: str = "") -> str:
    return f"""package {package};
{imports}
{header} {{
    static void call(ServerLevel level) {{
        {body}
    }}
}}
"""


# label: (the files beside the clean ones, what the message must hold)
VIOLATIONS = {
    "a direct read": (
        {"Caller.java": method("level.getBrightness(LightLayer.BLOCK, pos);")},
        "Caller.java:5 call reads light (getBrightness)",
    ),
    "a direct read a marker tries to stop": (
        {"Caller.java": method(f"{MARK} a read cannot be marked away\n        level.getBrightness(layer, pos);")},
        "Caller.java:6 call reads light (getBrightness)",
    ),
    "a read outside any method": (
        {"Caller.java": "package fixture.d;\n\nclass Caller {\n    int light = level.getBrightness(layer, pos);\n}\n"},
        "Caller.java:4 code outside any method reads light",
    ),
    "a static call": (
        {"Caller.java": method("Reader.dark(level, pos);")},
        "Caller.java:5 call calls Reader.dark",
    ),
    "a method reference": (
        {"Caller.java": method("positions.map(Reader::dark);")},
        "Caller.java:5 call calls Reader.dark",
    ),
    "a static import": (
        {"Caller.java": method("dark(level, pos);", imports="import static fixture.a.Reader.dark;\n")},
        "Caller.java:6 call calls Reader.dark",
    ),
    "a public instance method": (
        {"Caller.java": method("reader.glows(level);")},
        "Caller.java:5 call calls Reader.glows",
    ),
    "a package-private instance method from its package": (
        {"Caller.java": method("reader.near(level);", package="fixture.a")},
        "Caller.java:5 call calls Reader.near",
    ),
    "an unqualified call from a subclass": (
        {"Caller.java": method("glows(level);", header="public class Caller extends Reader")},
        "Caller.java:5 call calls Reader.glows",
    ),
    "a private method of the same file": (
        {
            "Caller.java": "package fixture.d;\n\nclass Caller {\n    @ReadsLight\n    private static int light() {\n"
            "        return level.getBrightness(layer, pos);\n    }\n\n    void call() {\n        light();\n    }\n}\n"
        },
        "Caller.java:10 call calls Caller.light",
    ),
    "a bare stop marker": (
        {"Caller.java": method(f"{MARK}\n        Reader.dark(level, pos);")},
        "Caller.java:6 call calls Reader.dark",
    ),
    "a bare marker on a declaration": (
        {"Caller.java": "package fixture.d;\n\nclass Caller {\n    // light-stops:\n    static int light() {\n"
                        "        return level.getBrightness(layer, pos);\n    }\n}\n"},
        "Caller.java:6 light reads light",
    ),
    "a declaration marker on a method that reads nothing": (
        {"Caller.java": "package fixture.d;\n\nclass Caller {\n    // light-stops: nothing here\n    void call() {}\n}\n"},
        "Caller.java:5 call is marked '// light-stops:' but reads no light",
    ),
    "a declaration both annotated and marked": (
        {"Caller.java": "package fixture.d;\n\nclass Caller {\n    // light-stops: says both\n    @ReadsLight\n    static int light() {\n"
                        "        return level.getBrightness(layer, pos);\n    }\n}\n"},
        "Caller.java:6 light is both @ReadsLight and",
    ),
    "a read in the lambda of a field initializer": (
        {"Caller.java": "package fixture.d;\n\nclass Caller {\n    IntSupplier light = () -> level.getBrightness(layer, pos);\n}\n"},
        "Caller.java:4 code outside any method reads light (getBrightness) and is not @ReadsLight; move the read into a method",
    ),
    "an annotation on a method that reads nothing": (
        {"Caller.java": "package fixture.d;\n\nclass Caller {\n    @ReadsLight\n    void call() {}\n}\n"},
        "Caller.java:5 call is @ReadsLight but reads no light",
    ),
    "an annotation on a method with no body": (
        {"Caller.java": "package fixture.d;\n\ninterface Caller {\n    @ReadsLight\n    boolean dark();\n}\n"},
        "Caller.java has a @ReadsLight the gate cannot tie to a method",
    ),
}



def numbered(files: dict[str, str], number: int) -> dict[str, str]:
    """A violation's files under a name of its own, so one tree holds them all: the gate reports every problem of a run."""
    return {name.replace("Caller", f"Caller{number}"): body.replace("class Caller", f"class Caller{number}").replace("interface Caller", f"interface Caller{number}")
            for name, body in files.items()}


ALL = {name: body for number, (files, _) in enumerate(VIOLATIONS.values()) for name, body in numbered(files, number).items()}
CASES = {
    "clean": Case(CLEAN, None, gate="reads_light"),
    "violations": Case({**CLEAN, **ALL}, None, gate="reads_light"),
}


def outcome(label: str):
    return gate_batch.outcome(__name__, label)


class ReadsLightGateTest(unittest.TestCase):
    def test_annotated_readers_and_marked_calls_pass(self):
        result = outcome("clean")
        self.assertTrue(result.ok, result.message)

    def test_each_hole_fails_the_build_naming_the_line(self):
        result = outcome("violations")
        self.assertFalse(result.ok)
        for number, (label, (_, expected)) in enumerate(VIOLATIONS.items()):
            with self.subTest(label):
                self.assertIn(expected.replace("Caller", f"Caller{number}"), result.message)
        self.assertNotIn("Carries.java", result.message)
        self.assertNotIn("Elsewhere.java", result.message)
        self.assertNotIn("Says.java", result.message)

    def test_the_message_says_what_to_do(self):
        message = outcome("violations").message
        self.assertIn("annotate it @ReadsLight", message)
        self.assertIn(MARK, message)
