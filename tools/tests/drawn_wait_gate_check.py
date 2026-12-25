"""Tests the drawn-wait gate in gradle/gametest.gradle.kts: a bare hasRenderedAllSections, or Fabric's waitForChunksRender, in src/gametest
outside support/ClientWait.java fails the build.

Its fixture trees go through the scan of generateGametestModJson in one Gradle run (gate_checks.py, gate_batch.py), so it needs the
repo's Gradle wrapper on JDK 25. Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py drawn_wait
"""
import unittest

import gate_batch
from gate_batch import Case

SERVER_TEST = """
public class FixtureTest {
    @GameTest
    public void passes(GameTestHelper helper) {
    }
}
"""
# Clean files: each must be left alone by the gate.
CLEAN = {
    "DrawnClientTest.java": """
public class DrawnClientTest implements FabricClientGameTest {
    // hasRenderedAllSections and waitForChunksRender in a comment are not calls
    void wait(ClientGameTestContext context) {
        String text = "client.levelRenderer.hasRenderedAllSections()";
        ClientWait.worldDrawn(context);
        ClientWait.until(context, "the pod drawn", client -> ClientWait.isWorldDrawn(client) && client.player != null);
    }
}
""",
    "MarkedClientTest.java": """
public class MarkedClientTest implements FabricClientGameTest {
    void wait(ClientGameTestContext context) {
        // drawn-ok: the section of the pod is checked in the same condition
        ClientWait.until(
                context,
                "the pod drawn",
                client -> client.levelRenderer.hasRenderedAllSections()
                        && client.levelRenderer.isSectionCompiledAndVisible(POD, 1L));
    }
}
""",
    "support/ClientWait.java": """
public class ClientWait {
    static boolean isWorldDrawn(Minecraft client) {
        return client.levelRenderer.hasRenderedAllSections();
    }
}
""",
}
WAIT = 'ClientWait.until(context, "drawn", client -> client.levelRenderer.hasRenderedAllSections());'
CLIENT_CLASS = "public class BareClientTest implements FabricClientGameTest"
FABRIC_WAIT = "singleplayer.getConnection().waitForChunksRender();"

# label: (file under the test package, class declaration, statement, line the gate reports)
BAD = {
    "client test": ("BareClientTest.java", CLIENT_CLASS, WAIT, 4),
    "method reference": ("BareClientTest.java", CLIENT_CLASS, "Predicate<LevelRenderer> drawn = LevelRenderer::hasRenderedAllSections;", 4),
    "evidence scenario": ("evidence/BareScenario.java", "public class BareScenario extends EvidenceScenario", WAIT, 4),
    "evidence helper": ("evidence/BareWorld.java", "public class BareWorld", "return client.levelRenderer.hasRenderedAllSections();", 4),
    "support": ("support/BareViews.java", "public class BareViews", WAIT, 4),
    "another ClientWait": ("evidence/ClientWait.java", "public class ClientWait", WAIT, 4),
    "bare marker": ("BareClientTest.java", CLIENT_CLASS, "// drawn-ok:\n        " + WAIT, 5),
    "Fabric's wait": ("BareClientTest.java", CLIENT_CLASS, FABRIC_WAIT, 4),
    "Fabric's wait in a scenario": ("evidence/BareScenario.java", "public class BareScenario extends EvidenceScenario", FABRIC_WAIT, 4),
}


def violating(class_line: str, statement: str) -> str:
    return f"""
{class_line} {{
    void wait(ClientGameTestContext context) {{
        {statement}
    }}
}}
"""


def fixture(extra: dict[str, str]) -> dict[str, str]:
    return {"FixtureTest.java": SERVER_TEST, **CLEAN, **extra}


CASES = {
    "clean": Case(fixture({}), None),
    **{label: Case(fixture({name: violating(class_line, statement)}), None) for label, (name, class_line, statement, _) in BAD.items()},
}


def outcome(label: str) -> gate_batch.Result:
    return gate_batch.result(f"{__name__}/{label}")


class DrawnWaitGateTest(unittest.TestCase):
    def test_clean_files_pass(self):
        result = outcome("clean")
        self.assertTrue(result.ok, result.message)

    def test_a_bare_call_fails_and_names_the_line(self):
        for label, (name, _, statement, line) in BAD.items():
            with self.subTest(label):
                result = outcome(label)
                self.assertFalse(result.ok, f"the gate should fail the build for {label}")
                module = name.removesuffix(".java").replace("/", ".")
                asks = "waits with waitForChunksRender" if "waitForChunksRender" in statement else "asks hasRenderedAllSections"
                self.assertIn(f"{module}:{line} {asks}", result.message)
                self.assertIn("ClientWait.worldDrawn", result.message)
                self.assertNotIn("MarkedClientTest", result.message)
                self.assertNotIn("DrawnClientTest", result.message)
