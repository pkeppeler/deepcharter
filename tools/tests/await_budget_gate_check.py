"""Tests the await-budget gate in gradle/gametest.gradle.kts: an @GameTest method of a server class that waits under a FarChunks.Deadline,
in its body or in a method of the same file it calls, fails the build when its maxTicks is below FarChunks.AWAIT_BUDGET_TICKS or cannot
be read (#1996). So does one that waits for a chunk to load in ticks: a load check in a thenWaitUntil or succeedWhen, or a call of
MockPlayers.arrive, unless the annotation carries the marker with a reason (#2341).

Its fixture trees go through the scan of generateGametestModJson in one Gradle run (gate_checks.py, gate_batch.py), so it needs the
repo's Gradle wrapper on JDK 25. Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py await_budget
"""
import re
import unittest
from pathlib import PurePosixPath

import gate_batch
from gate_batch import Case

SERVER_TEST = """
public class FixtureTest {
    @GameTest
    public void passes(GameTestHelper helper) {
    }
}
"""
CLIENT_SCENARIO = """
public class FixtureScenario extends EvidenceScenario {
}
"""
SITE = """
public final class Site {
    public static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + WORK_TICKS;
    static final int WORK_TICKS = 20 * 30;
    public static final int SHORT_TICKS = 400;
}
"""
WAIT = 'deadline.await(helper, helper.getLevel(), false, () -> "never");'


def server_class(name: str, annotation: str, body: str = WAIT, extra: str = "", header: str = "") -> str:
    return f"""{header}
public class {name} {{
    private static final FarChunks.Deadline deadline = FarChunks.deadline();
{extra}
    {annotation}
    public void waits(GameTestHelper helper) {{
        {body}
    }}
}}
"""


# Clean files: each must be left alone by the gate.
CLEAN = {
    "support/Site.java": SITE,
    "BudgetTest.java": server_class("BudgetTest", "@GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)"),
    "BudgetPlusTest.java": server_class("BudgetPlusTest", "@GameTest(dimension = SAMPLE, maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 1_600, environment = E)"),
    "TwoBudgetsTest.java": server_class("TwoBudgetsTest", "@GameTest(maxTicks = 3 * FarChunks.AWAIT_BUDGET_TICKS + 60)"),
    "BracketedTest.java": server_class("BracketedTest", "@GameTest(maxTicks = (AWAIT_BUDGET_TICKS + 20) * 2)"),
    "OwnConstantTest.java": server_class(
        "OwnConstantTest",
        "@GameTest(maxTicks = MAX_TICKS)",
        extra="    private static final int MAX_TICKS = FarChunks.AWAIT_BUDGET_TICKS + RUN_TICKS;\n    private static final int RUN_TICKS = 1200 / 2;\n",
    ),
    "OtherConstantTest.java": server_class("OtherConstantTest", "@GameTest(maxTicks = Site.MAX_TICKS + 40)"),
    "ImportedConstantTest.java": server_class(
        "ImportedConstantTest",
        "@GameTest(maxTicks = MAX_TICKS)",
        header="import static io.github.pkeppeler.deepcharter.test.support.Site.MAX_TICKS;",
    ),
    "InlineDeadlineTest.java": server_class(
        "InlineDeadlineTest", "@GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)",
        body='FarChunks.deadline(30).await(helper, helper.getLevel(), false, () -> "never");'),
    "WaiterTest.java": server_class(
        "WaiterTest", "@GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 100)",
        body="FarChunks.awaitEntityTicking(helper, helper.getLevel(), BlockPos.ZERO, helper::succeed);"),
    "MarkedTest.java": server_class(
        "MarkedTest", "// await-budget-ok: ticks() returns AWAIT_BUDGET_TICKS plus the scene's own work\n    @GameTest(maxTicks = ticks())"),
    "NoWaitTest.java": server_class("NoWaitTest", "@GameTest(maxTicks = 20)", body="helper.succeed();"),
    "MentionsTest.java": server_class(
        "MentionsTest",
        "@GameTest(maxTicks = 20)",
        body='// deadline.await(helper, level, false, () -> "x") in a comment is not a wait\n        String text = "FarChunks.deadline().await(";',
    ),
    "OtherHelperTest.java": server_class("OtherHelperTest", "@GameTest(maxTicks = 20)", body="SeamSite.awaitArrival(helper);"),
    "TickLoopTest.java": server_class(
        "TickLoopTest", "@GameTest(maxTicks = 100)", body="TestTicks.each(helper, () -> { if (helper.getTick() > 80) helper.succeed(); });"),
    "UncalledHelperTest.java": server_class(
        "UncalledHelperTest",
        "@GameTest(maxTicks = 20)",
        body="helper.succeed();",
        extra=f"    private static void poll(GameTestHelper helper) {{\n        {WAIT}\n    }}\n",
    ),
    "NestedHelperTest.java": server_class(
        "NestedHelperTest",
        "@GameTest(maxTicks = 20)",
        body="poll(helper);",
        extra=f"    private static void poll(GameTestHelper helper) {{\n        helper.succeed();\n    }}\n\n    static final class Inner {{\n        static void poll(GameTestHelper helper) {{\n            {WAIT}\n        }}\n    }}\n",
    ),
    "OtherReceiverTest.java": server_class(
        "OtherReceiverTest",
        "@GameTest(maxTicks = 20)",
        body="scene.poll(helper);",
        extra=f"    private static void poll(GameTestHelper helper) {{\n        {WAIT}\n    }}\n",
    ),
}
LOADED = 'if (level.getChunkSource().getChunkNow(0, 0) == null) throw new IllegalStateException();'
POLL_LOADED = f"helper.succeedWhen(() -> {{ {LOADED} }});"
ARRIVE = "var arriving = MockPlayers.arrive(helper, \"late\");"

# Clean files of the load rule.
CLEAN |= {
    "LoadBudgetTest.java": server_class("LoadBudgetTest", "@GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS + 40)", body=POLL_LOADED),
    "LoadMarkedTest.java": server_class(
        "LoadMarkedTest", "// await-budget-ok: the chunk is the test's own structure\n    @GameTest(maxTicks = 100)", body=POLL_LOADED),
    "LoadOutsidePollTest.java": server_class("LoadOutsidePollTest", "@GameTest(maxTicks = 20)", body=f"{LOADED}\n        helper.succeed();"),
    "PollWithoutLoadTest.java": server_class(
        "PollWithoutLoadTest", "@GameTest(maxTicks = 20)", body=f"{LOADED}\n        helper.succeedWhen(() -> helper.getTick());"),
    # The limit: the gate goes by name, so it cannot see the load behind another class's helper.
    "LoadElsewhereTest.java": server_class(
        "LoadElsewhereTest", "@GameTest(maxTicks = 20)", body="helper.succeedWhen(() -> SeamSite.awaitArrival(helper));"),
}

# label: (annotation, body, extra members)
LOAD_VIOLATIONS = {
    "getChunkNow in succeedWhen": ("@GameTest(maxTicks = 100)", POLL_LOADED, ""),
    "getChunkNow in thenWaitUntil at the default maxTicks": (
        "@GameTest", f"helper.startSequence().thenWaitUntil(() -> {{ {LOADED} }});", ""),
    "an entity-ticking check in a poll": (
        "@GameTest(maxTicks = 100)", "helper.succeedWhen(() -> level.isPositionEntityTicking(pos));", ""),
    "a load check in a poll's helper": (
        "@GameTest(maxTicks = 100)",
        "helper.succeedWhen(() -> loaded(helper));",
        f"    private static void loaded(GameTestHelper helper) {{\n        {LOADED}\n    }}\n",
    ),
    "a load check in a helper the poll names": (
        "@GameTest(maxTicks = 100)",
        "helper.startSequence().thenWaitUntil(this::loaded);",
        f"    private void loaded() {{\n        {LOADED}\n    }}\n",
    ),
    "a helper's own poll": (
        "@GameTest(maxTicks = 100)",
        "poll(helper);",
        f"    private static void poll(GameTestHelper helper) {{\n        {POLL_LOADED}\n    }}\n",
    ),
    "isEntityTicking in a poll": ("@GameTest(maxTicks = 100)", "helper.succeedWhen(() -> source.isEntityTicking(0L));", ""),
    "an entity-ticking check by method reference": (
        "@GameTest(maxTicks = 100)", "helper.succeedWhen(() -> spots.forEach(level::isPositionEntityTicking));", ""),
    "areEntitiesLoaded in a poll": ("@GameTest(maxTicks = 100)", "helper.succeedWhen(() -> level.areEntitiesLoaded(0L));", ""),
    "hasChunk in a poll": ("@GameTest(maxTicks = 100)", "helper.succeedWhen(() -> source.hasChunk(0, 0));", ""),
    "isLoaded in a poll": ("@GameTest(maxTicks = 100)", "helper.succeedWhen(() -> level.isLoaded(pos));", ""),
    "a player's arrival": ("@GameTest(maxTicks = 600)", ARRIVE, ""),
    "a player's arrival by method reference": (
        "@GameTest(maxTicks = 100)", "names.forEach(MockPlayers::arrive);", ""),
    "a player's arrival in a helper": (
        "@GameTest",
        "join(helper);",
        f"    private static void join(GameTestHelper helper) {{\n        {ARRIVE}\n    }}\n",
    ),
    "a method call for a budget": ("@GameTest(maxTicks = ticks())", ARRIVE, ""),
}

HELPER = f"    private static void poll(GameTestHelper helper) {{\n        {WAIT}\n    }}\n"
# label: (annotation, body, extra members, what the message must name)
VIOLATIONS = {
    "the default maxTicks": ("@GameTest", WAIT, "", "leaves maxTicks at the GameTest default"),
    "a short literal": ("@GameTest(maxTicks = 100)", WAIT, "", "0 budgets + 100 ticks"),
    "a literal above the budget that does not name it": ("@GameTest(maxTicks = 70_000)", WAIT, "", "0 budgets + 70000 ticks"),
    "the budget less some ticks": ("@GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS - 100)", WAIT, "", "1 budgets - 100 ticks"),
    "a short constant of the class": (
        "@GameTest(maxTicks = MAX_TICKS)", WAIT, "    private static final int MAX_TICKS = 300;\n", "0 budgets + 300 ticks"),
    "a short constant of another class": ("@GameTest(maxTicks = Site.SHORT_TICKS)", WAIT, "", "0 budgets + 400 ticks"),
    "an inline deadline": (
        "@GameTest(maxTicks = 100)", 'FarChunks.deadline().awaitUnloaded(helper, helper.getLevel(), 0, 0);', "", "0 budgets + 100 ticks"),
    "a FarChunks waiter": (
        "@GameTest(maxTicks = 100)", "FarChunks.whenBlocksLoaded(helper, chunks, helper::succeed);", "", "0 budgets + 100 ticks"),
    "a helper of the class": ("@GameTest(maxTicks = 100)", "poll(helper);", HELPER, "in poll"),
    "a helper on the class's name": ("@GameTest(maxTicks = 100)", "LightsTest.poll(helper);", HELPER, "in poll"),
    "a helper by method reference": ("@GameTest(maxTicks = 100)", "TestTicks.each(helper, this::poll);", HELPER, "in poll"),
    "a helper two calls deep": (
        "@GameTest(maxTicks = 100)",
        "step(helper);",
        "    private static void step(GameTestHelper helper) {\n        poll(helper);\n    }\n" + HELPER,
        "in poll",
    ),
    "a deadline whose arguments hold a bracket": (
        "@GameTest(maxTicks = 100)",
        'FarChunks.deadline(Math.max(1, 2)).await(helper, helper.getLevel(), false, () -> "never");',
        "",
        "0 budgets + 100 ticks",
    ),
    "a deadline held in a var": (
        "@GameTest(maxTicks = 100)",
        'var held = FarChunks.deadline();\n        held.await(helper, helper.getLevel(), false, () -> "never");',
        "",
        "0 budgets + 100 ticks",
    ),
    "a statically imported waiter": (
        "@GameTest(maxTicks = 100)", "awaitEntityTicking(helper, helper.getLevel(), BlockPos.ZERO, helper::succeed);", "", "0 budgets + 100 ticks"),
    "a waiter under a wildcard static import": (
        "@GameTest(maxTicks = 100)", "whenBlocksLoaded(helper, chunks, helper::succeed);", "", "0 budgets + 100 ticks"),
    "a statically imported deadline": (
        "@GameTest(maxTicks = 100)", 'deadline(30).await(helper, helper.getLevel(), false, () -> "never");', "", "0 budgets + 100 ticks"),
    "an annotation with braces after @GameTest": (
        '@GameTest(maxTicks = 100)\n    @SuppressWarnings({"unused", "rawtypes"})', WAIT, "", "0 budgets + 100 ticks"),
    "an await in a lambda": (
        "@GameTest(maxTicks = 100)",
        'TestTicks.each(helper, () -> deadline.await(helper, helper.getLevel(), false, () -> "never"));',
        "",
        "0 budgets + 100 ticks",
    ),
    "a helper of the class beside a nested class's": (
        "@GameTest(maxTicks = 100)",
        "poll(helper);",
        HELPER + "\n    static final class Inner {\n        static void poll(GameTestHelper helper) {\n            helper.succeed();\n        }\n    }\n",
        "in poll",
    ),
    "a method call": ("@GameTest(maxTicks = ticks())", WAIT, "", "(ticks()) cannot be read"),
    "a constant of an unscanned class": ("@GameTest(maxTicks = Elsewhere.TICKS)", WAIT, "", "(Elsewhere.TICKS) cannot be read"),
    "constants that name each other": (
        "@GameTest(maxTicks = A)", WAIT, "    static final int A = B;\n    static final int B = A;\n", "(A) cannot be read"),
    "a bare marker": ("// await-budget-ok:\n    @GameTest(maxTicks = ticks())", WAIT, "", "(ticks()) cannot be read"),
    "a marker on a short budget": ("// await-budget-ok: it is short on purpose\n    @GameTest(maxTicks = 100)", WAIT, "", "0 budgets + 100 ticks"),
}


# Labels whose class needs a header: the static imports a case reads.
HEADERS = {
    "a statically imported waiter": "import static io.github.pkeppeler.deepcharter.test.support.FarChunks.awaitEntityTicking;",
    "a waiter under a wildcard static import": "import static io.github.pkeppeler.deepcharter.test.support.FarChunks.*;",
    "a statically imported deadline": "import static io.github.pkeppeler.deepcharter.test.support.FarChunks.deadline;",
}
# An @GameTest the scan cannot tie to a method: it fails, naming the line, rather than skipping the test.
UNTIED = f"""
public class LightsTest {{
    @GameTest(maxTicks = 100)
    int stray;

    @GameTest(maxTicks = FarChunks.AWAIT_BUDGET_TICKS)
    public void waits(GameTestHelper helper) {{
        {WAIT}
    }}
}}
"""


def fixture(extra: dict[str, str]) -> dict[str, str]:
    return {"FixtureTest.java": SERVER_TEST, "FixtureScenario.java": CLIENT_SCENARIO, **CLEAN, **extra}


CASES = {
    "clean": Case(fixture({}), None),
    **{label: Case(fixture({"LightsTest.java": server_class("LightsTest", annotation, body, extra, HEADERS.get(label, ""))}), None) for label, (annotation, body, extra, _) in VIOLATIONS.items()},
    **{label: Case(fixture({"LightsTest.java": server_class("LightsTest", annotation, body, extra)}), None) for label, (annotation, body, extra) in LOAD_VIOLATIONS.items()},
    "an annotation with no method": Case(fixture({"LightsTest.java": UNTIED}), None),
}


def outcome(label: str) -> gate_batch.Result:
    return gate_batch.result(f"{__name__}/{label}")


class AwaitBudgetGateTest(unittest.TestCase):
    def test_clean_files_pass(self):
        result = outcome("clean")
        self.assertTrue(result.ok, result.message)

    def test_a_wait_under_a_short_or_unread_max_ticks_fails(self):
        for label, (_, _, _, named) in VIOLATIONS.items():
            with self.subTest(label):
                result = outcome(label)
                self.assertFalse(result.ok, f"the gate should fail the build for {label}")
                self.assertIn("LightsTest.waits (line ", result.message)
                self.assertIn("waits under a FarChunks.Deadline", result.message)
                self.assertIn(named, result.message)
                self.assertIn("AWAIT_BUDGET_TICKS", result.message)
                for path in CLEAN:
                    self.assertNotRegex(result.message, rf"(?<!\w){re.escape(PurePosixPath(path).stem)}\.\w+ \(line")

    def test_a_load_waited_for_in_ticks_under_a_short_max_ticks_fails(self):
        for label in LOAD_VIOLATIONS:
            with self.subTest(label):
                result = outcome(label)
                self.assertFalse(result.ok, f"the gate should fail the build for {label}")
                self.assertIn("LightsTest.waits (line ", result.message)
                self.assertIn("waits for a chunk to load", result.message)
                self.assertIn("AWAIT_BUDGET_TICKS", result.message)
                self.assertIn("a load behind another class's helper slips through", result.message)
                for path in CLEAN:
                    self.assertNotRegex(result.message, rf"(?<!\w){re.escape(PurePosixPath(path).stem)}\.\w+ \(line")

    def test_the_message_names_the_fix_and_the_blind_spot(self):
        message = outcome("a short literal").message
        self.assertIn("set maxTicks = FarChunks.AWAIT_BUDGET_TICKS + <the ticks of the test's own work>", message)
        self.assertIn("loops by a tick count", message)

    def test_an_annotation_it_cannot_tie_to_a_method_fails_naming_the_line(self):
        result = outcome("an annotation with no method")
        self.assertFalse(result.ok, "the gate should fail an @GameTest it cannot tie to a method")
        self.assertIn("LightsTest:3 has an @GameTest the await-budget gate cannot tie to a method", result.message)
        self.assertNotIn("LightsTest.waits (line", result.message)
