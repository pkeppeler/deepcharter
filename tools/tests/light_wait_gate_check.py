"""Tests the light-wait gate in gradle/gametest.gradle.kts: a light read (each name in LIGHT_READS) in a server GameTest class fails the build
when it sits inside a thenWaitUntil or succeedWhen call, or in an @GameTest method that never awaits a FarChunks.Deadline.

Its fixture trees go through the scan of generateGametestModJson in one Gradle run (gate_checks.py, gate_batch.py), so it needs the
repo's Gradle wrapper on JDK 25. Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py light_wait
"""
import functools
import re
import unittest
from pathlib import PurePosixPath

import gate_batch
from gate_batch import Case

# Clean files: each must be left alone by the gate.
CLEAN = {
    "DeadlineTest.java": """
public class DeadlineTest {
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void waits(GameTestHelper helper) {
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> {
            int light = level.getBrightness(LightLayer.BLOCK, pos);
            deadline.await(helper, level, light == 15, () -> "no light");
        });
    }
}
""",
    "AwaitOnlyTest.java": """
public class AwaitOnlyTest {
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void waits(GameTestHelper helper) {
        FarChunks.Deadline[] lit = {null};
        TestTicks.each(helper, () -> {
            lit[0] = FarChunks.deadline();
            int light = level.getBrightness(LightLayer.SKY, pos);
            lit[0].await(helper, level, light == 15, () -> "no light");
        });
    }
}
""",
    "FieldDeadlineTest.java": """
public class FieldDeadlineTest {
    private static final FarChunks.Deadline[] LIT = {null};

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 5)
    public void waits(GameTestHelper helper) {
        TestTicks.each(helper, () -> {
            int light = level.getBrightness(LightLayer.BLOCK, pos);
            LIT[0].await(helper, level, light == 15, () -> "no light");
        });
    }
}
""",
    "InlineDeadlineTest.java": """
public class InlineDeadlineTest {
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void waits(GameTestHelper helper) {
        TestTicks.each(helper, () -> {
            int light = level.getBrightness(LightLayer.BLOCK, pos);
            FarChunks.deadline().await(helper, level, light == 15, () -> "no light");
        });
    }
}
""",
    "MarkedTest.java": """
public class MarkedTest {
    @GameTest
    public void asserts(GameTestHelper helper) {
        // light-wait-ok: runs after the lamp's light was awaited in the previous step
        int light = level.getBrightness(LightLayer.BLOCK, pos);
        int sky = level.getBrightness(LightLayer.SKY, pos); // light-wait-ok: same-line reason
        helper.startSequence().thenWaitUntil(() -> {
            // light-wait-ok: the lamp is lit by hand, this reads a block the test placed
            level.getBrightness(LightLayer.BLOCK, pos);
        });
        level.getLightEngine()
                .getLayerListener(LightLayer.BLOCK)
                .getLightValue(pos); // light-wait-ok: wrapped statement, reason on its last line
    }
}
""",
    "MentionsTest.java": """
public class MentionsTest {
    // level.getBrightness(LightLayer.BLOCK, pos) in a comment is not a read
    @GameTest
    public void passes(GameTestHelper helper) {
        String text = "level.getBrightness(LightLayer.BLOCK, pos) and getLightEngine()";
        helper.startSequence().thenWaitUntil(() -> helper.assertBlockPresent(Blocks.STONE, pos));
        // Named like light reads, but answered by block state, time of day or weather, not by the light engine.
        int emission = level.getLightEmission(pos);
        int darken = level.getSkyDarken();
        float moon = level.getMoonBrightness(pos);
    }
}
""",
    "HelperOutsideAMethodTest.java": """
public class HelperOutsideAMethodTest {
    @GameTest
    public void passes(GameTestHelper helper) {
    }

    private static int light(ServerLevel level, BlockPos pos) {
        return level.getBrightness(LightLayer.BLOCK, pos);
    }
}
""",
    "ReadsLightClientTest.java": """
public class ReadsLightClientTest implements FabricClientGameTest {
    void read(ClientGameTestContext context) {
        context.getServer().overworld().getBrightness(LightLayer.BLOCK, pos);
        context.waitFor(client -> client.level.getLightEngine().hasLightWork(), 5); // tick-wait: not a light wait
    }
}
""",
    "support/ReadsLightSupport.java": """
public class ReadsLightSupport {
    static int light(ServerLevel level, BlockPos pos) {
        helper.startSequence().thenWaitUntil(() -> level.getBrightness(LightLayer.BLOCK, pos));
        return level.getBrightness(LightLayer.BLOCK, pos);
    }
}
""",
}
# The methods the fixtures' tests read light through: the gate takes every @ReadsLight method of the tree and of the mod (#1108).
CLEAN["support/Readers.java"] = """
package fixture.support;

public class Readers {
    @ReadsLight
    public static boolean dark(ServerLevel level, BlockPos pos) {
        return true;
    }

    @ReadsLight
    public boolean glows(BlockPos pos) {
        return true;
    }

    @ReadsLight
    private static boolean hidden(BlockPos pos) {
        return true;
    }
}
"""
CLEAN["ReaderCallsTest.java"] = """
public class ReaderCallsTest {
    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void waits(GameTestHelper helper) {
        FarChunks.Deadline deadline = FarChunks.deadline();
        TestTicks.each(helper, () -> deadline.await(helper, level, Readers.dark(level, pos), () -> "lit"));
    }

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void asserts(GameTestHelper helper) {
        // light-wait-ok: no light work is queued in this room
        boolean dark = Readers.dark(level, pos);
        boolean own = hidden(pos);
        boolean other = Elsewhere.dark(level, pos);
        check(pos);
        waitsInside(helper);
    }

    private static void check(BlockPos pos) {
        // light-wait-ok: the helper's read needs no wait, so its callers carry none
        Readers.dark(level, pos);
    }

    private static void waitsInside(GameTestHelper helper) {
        FarChunks.Deadline deadline = FarChunks.deadline();
        deadline.await(helper, level, Readers.dark(level, pos), () -> "lit");
    }
}
"""
# label: (the test method's statements, the file's other members, the line the gate reports, what it says reads)
CALLS = {
    "a static @ReadsLight method": ("boolean dark = Readers.dark(level, pos);", "", 5, "Readers.dark"),
    "a method reference to one": ("positions.map(Readers::dark);", "", 5, "Readers.dark"),
    "an instance @ReadsLight method": ("boolean lit = readers.glows(pos);", "", 5, "Readers.glows"),
    "one in a poll of a method with a deadline": (
        "FarChunks.Deadline deadline = FarChunks.deadline();\n        deadline.await(helper);\n        helper.succeedWhen(() -> Readers.dark(level, pos));",
        "",
        7,
        "Readers.dark",
    ),
    "a helper that calls one": (
        "check(pos);",
        "private static void check(BlockPos pos) {\n        Readers.dark(level, pos);\n    }",
        5,
        "check, which reads Readers.dark",
    ),
    "a helper of a helper": (
        "outer(pos);",
        "private static void outer(BlockPos pos) {\n        inner(pos);\n    }\n\n    private static void inner(BlockPos pos) {\n        level.getBrightness(layer, pos);\n    }",
        5,
        "outer, which reads inner, which reads getBrightness",
    ),
    "an instance helper called through this": (
        "this.dark(pos);",
        "private void dark(BlockPos pos) {\n        level.getBrightness(layer, pos);\n    }",
        5,
        "dark, which reads getBrightness",
    ),
    "an instance helper of a nested record": (
        "arena.lit(pos);",
        "record Arena() {\n        void lit(BlockPos pos) {\n            level.getBrightness(layer, pos);\n        }\n    }",
        5,
        "lit, which reads getBrightness",
    ),
    "a static helper of a nested class": (
        "Arena.lit(pos);",
        "static class Arena {\n        static void lit(BlockPos pos) {\n            level.getBrightness(layer, pos);\n        }\n    }",
        5,
        "lit, which reads getBrightness",
    ),
    "an instance helper beside a static one of its name": (
        "arena.seen(pos);",
        "static class Poll {\n        static void seen(BlockPos pos) {\n            level.getBrightness(layer, pos);\n        }\n    }\n\n"
        "    record Arena() {\n        void seen(BlockPos pos) {\n            level.getBrightness(layer, pos);\n        }\n    }",
        5,
        "seen, which reads getBrightness",
    ),
    "a helper called through the class name": (
        "LightsTest.dim(pos);",
        "private static void dim(BlockPos pos) {\n        level.getBrightness(layer, pos);\n    }",
        5,
        "dim, which reads getBrightness",
    ),
}
STATIC_IMPORT = """
import static fixture.support.Readers.dark;

public class LightsTest {
    @GameTest
    public void waits(GameTestHelper helper) {
        boolean lit = dark(level, pos);
    }
}
"""

# label: (statement, extra text before it in the method, line the gate reports)
VIOLATIONS = {
    "no deadline": ("int light = level.getBrightness(LightLayer.BLOCK, pos);", "", 5),
    "no deadline, with annotation arguments": ("int light = level.getBrightness(LightLayer.BLOCK, pos);", "", 5),
    "no deadline, sky": ("int light = level.getBrightness(LightLayer.SKY, pos);", "", 5),
    "no deadline, light engine": ("boolean busy = level.getLightEngine().hasLightWork();", "", 5),
    "no deadline, spaced": ("int light = level.getBrightness (\n            LightLayer.BLOCK, pos);", "", 5),
    "thenWaitUntil": (
        "helper.startSequence().thenWaitUntil(() -> level.getBrightness(LightLayer.BLOCK, pos) == 15).thenSucceed();",
        "",
        5,
    ),
    "succeedWhen": ("helper.succeedWhen(() -> level.getBrightness(LightLayer.BLOCK, pos) == 15);", "", 5),
    "thenWaitUntil block lambda": (
        "helper.startSequence().thenWaitUntil(() -> {\n            level.getLightEngine().hasLightWork();\n        });",
        "",
        6,
    ),
    "thenWaitUntil in a method with a deadline": (
        "helper.startSequence().thenWaitUntil(() -> level.getBrightness(LightLayer.BLOCK, pos) == 15);",
        "FarChunks.Deadline deadline = FarChunks.deadline();\n        ",
        6,
    ),
    "a deadline that is never awaited": (
        "int light = level.getBrightness(LightLayer.BLOCK, pos);",
        "FarChunks.Deadline unused = FarChunks.deadline();\n        ",
        6,
    ),
    "a deadline created inline and never awaited": (
        "int light = level.getBrightness(LightLayer.BLOCK, pos);",
        "FarChunks.deadline();\n        ",
        6,
    ),
    "an await on something that is not a deadline": (
        "int light = level.getBrightness(LightLayer.BLOCK, pos);",
        'lit[0].await(helper, level, true, () -> "x");\n        ',
        6,
    ),
    "a bare marker": ("// light-wait-ok:\n        int light = level.getBrightness(LightLayer.BLOCK, pos);", "", 6),
    "a marker in a string": (
        'String note = "// light-wait-ok: not a comment"; int light = level.getBrightness(LightLayer.BLOCK, pos);',
        "",
        5,
    ),
    "a marker on the next statement": (
        "int light = level.getBrightness(LightLayer.BLOCK, pos);\n        int gap = 0; // light-wait-ok: belongs to the next statement",
        "",
        5,
    ),
    "a marker above a blank line": (
        "// light-wait-ok: separated by a blank line\n\n        int light = level.getBrightness(LightLayer.BLOCK, pos);",
        "",
        7,
    ),
}


# One 26.3 light read each, as a test method would call it. getBrightness and getLightEngine have their own cases above.
LIGHT_READS = {
    "getBrightness": "int light = level.getBrightness(layer, pos);",
    "getRawBrightness": "int light = level.getRawBrightness(pos, 0);",
    "getMaxLocalRawBrightness": "int light = level.getMaxLocalRawBrightness(pos);",
    "getEffectiveSkyBrightness": "int light = level.getEffectiveSkyBrightness(pos);",
    "canSeeSky": "boolean open = level.canSeeSky(pos);",
    "canSeeSkyFromBelowWater": "boolean open = level.canSeeSkyFromBelowWater(pos);",
    "getLightLevelDependentMagicValue": "float light = entity.getLightLevelDependentMagicValue();",
    "getPathfindingCostFromLightLevels": "float cost = level.getPathfindingCostFromLightLevels(pos);",
    "getLightValue": "int light = listener.getLightValue(pos);",
    "getDataLayerData": "DataLayer data = listener.getDataLayerData(section);",
    "getLightCoords": "int coords = LightCoordsUtil.getLightCoords(level, pos);",
    "getLightEngine": "var engine = level.getLightEngine();",
}
for read, statement in LIGHT_READS.items():
    VIOLATIONS[f"read {read}"] = (statement, "", 5)
VIOLATIONS["read by method reference, in a poll"] = (
    "helper.startSequence().thenWaitUntil(() -> positions.forEach(level::getMaxLocalRawBrightness));",
    "",
    5,
)

# Labels whose @GameTest carries arguments, which the scan skips to reach the method body.
ANNOTATED = {"no deadline, with annotation arguments": "@GameTest(maxTicks = 5)"}


def violating(statement: str, before: str, annotation: str = "@GameTest") -> str:
    return f"""
public class LightsTest {{
    {annotation}
    public void waits(GameTestHelper helper) {{
        {before}{statement}
    }}
}}
"""


fixture = functools.partial(gate_batch.fixture, CLEAN)


def calling(statements: str, members: str) -> str:
    return f"""
public class LightsTest {{
    @GameTest
    public void waits(GameTestHelper helper) {{
        {statements}
    }}

    {members}
}}
"""


CASES = {
    "clean": Case(fixture({}), None),
    **{label: Case(fixture({"LightsTest.java": violating(statement, before, ANNOTATED.get(label, "@GameTest"))}), None) for label, (statement, before, _) in VIOLATIONS.items()},
    # One tree, a class for each: the gate reports every problem of a run, and each job is priced by its trees.
    "calls": Case(
        fixture({
            **{f"Calls{number}Test.java": calling(statements, members).replace("LightsTest", f"Calls{number}Test")
               for number, (statements, members, _, _) in enumerate(CALLS.values())},
            "StaticCallTest.java": STATIC_IMPORT.replace("class LightsTest", "class StaticCallTest"),
        }),
        None,
    ),
}


outcome = functools.partial(gate_batch.outcome, __name__)


class LightWaitGateTest(unittest.TestCase):
    def test_clean_files_pass(self):
        result = outcome("clean")
        self.assertTrue(result.ok, result.message)

    def test_a_light_read_that_waits_without_a_deadline_fails(self):
        for label, (_, _, line) in VIOLATIONS.items():
            with self.subTest(label):
                result = outcome(label)
                self.assertFalse(result.ok, f"the gate should fail the build for {label}")
                self.assertIn(f"LightsTest:{line} reads light", result.message)
                self.assertIn("FarChunks.Deadline", result.message)
                self.assertIn("#1048", result.message)
                for path in CLEAN:
                    # An exact class name: "DeadlineTest" must not match FieldDeadlineTest or InlineDeadlineTest.
                    self.assertNotRegex(result.message, rf"(?<!\w){re.escape(PurePosixPath(path).stem)}:\d")

    def test_a_call_that_reads_light_through_production_code_fails(self):
        result = outcome("calls")
        self.assertFalse(result.ok)
        for number, (label, (_, _, line, reader)) in enumerate(CALLS.items()):
            with self.subTest(label):
                self.assertIn(f"Calls{number}Test:{line} reads light ({reader})", result.message)

    def test_a_statically_imported_reader_fails(self):
        self.assertIn("StaticCallTest:7 reads light (Readers.dark)", outcome("calls").message)
