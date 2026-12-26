"""Tests the log gate, gradle/log-gate.gradle.kts: after a GameTest run, a line of its log that means a fault a player would see fails the
run, unless gradle/log-gate-allow.txt names it.

Its fixture trees (a logs/ directory, an allow-list, the run's kind, the server classes it selected and the test class files) go through
checkGametestFixtures in one Gradle run (gate_checks.py, gate_batch.py). A passing case's `message` holds the stale entries, one a line.
The markers are the shipped ones, unless a tree brings its own list. A dry run of the two run tasks checks the wiring: each is cleared before and scanned after.
Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py log
"""
import gzip
import subprocess
import unittest

import gate_batch
from gate_batch import Case


def vanilla(message: str, level: str = "WARN") -> str:
    return f"[10:00:00] [Server thread/{level}] (Minecraft) {message}\n"


def started(name: str) -> str:
    return f"[10:00:00] [Test thread/INFO] (ClientTestLog) CLIENT-GAMETEST START {name}\n"


QUIET = vanilla("Saving worlds", "INFO")
MISSING_PARTICLE = vanilla("Missing texture references in model deepcharter:block/planted:") + "    particle\n"
MISSING_FILE = vanilla("Missing textures in model minecraft:block/stone:") + "    minecraft:block/no_such_texture\n"
UNRESOLVED = vanilla("Unresolved texture references in deepcharter:item/planted:") + "    #layer0 -> #nothing\n"
NO_SPRITES = vanilla("Missing particle sprites: deepcharter:planted")
NO_VARIANT = vanilla("Missing model for variant: 'Block{deepcharter:planted}[facing=north]'")
FORCE_SEND = vanilla("Player Player0 standing on air - force-sending blocks below", "INFO")
NO_SLOT = vanilla("Failed to load texture deepcharter:textures/gui/planted.png into slot deepcharter:planted", "ERROR")
NO_SPRITE = vanilla("Using missing texture, unable to load deepcharter:textures/block/planted.png", "ERROR") + "java.io.IOException: no\n"
NO_SKIN = vanilla("Failed to load texture for profile Player0")
BATCH = "[10:00:00] [Server thread/INFO] (Minecraft) Running test environment 'minecraft:default' batch 3 (2 tests)...\n"


# A client class is one whose source, or whose superclass's, runs as a client test or a scenario, whatever its name.
SOURCES = {
    "FlyClientTest": "public class FlyClientTest implements FabricClientGameTest {}\n",
    "OddHudTest": "public final class OddHudTest extends HudCases {}\n",
    "HudCases": "abstract class HudCases implements FabricClientGameTest {}\n",
    "FlyScenario": "public class FlyScenario extends EvidenceScenario {}\n",
    "ProbeTest": "/** Not a FabricClientGameTest, as its doc says of class ProbeTest. */\npublic class ProbeTest {}\n",
}


def tree(log: str | None, *, allow: str = "", kind: str = "client", full: bool = False, extra: dict[str, str | bytes] | None = None,
         selected: str = "") -> Case:
    files: dict[str, str | bytes] = {"log-gate-allow.txt": allow,
                                     "run.properties": f"kind={kind}\nfull={str(full).lower()}\nselected={selected}\n"}
    if log is not None:
        files["logs/latest.log"] = log
    files |= {f"{name}.java": body for name, body in SOURCES.items()}
    return Case(files | (extra or {}), None, gate="run_log")


ALLOW_FLY = "FlyClientTest  standing on air  the landing is the test's own control\n"

CASES = {
    "quiet": tree(started("FlyClientTest") + QUIET),
    "particle slot": tree(started("FlyClientTest") + MISSING_PARTICLE),
    "missing file": tree(QUIET + MISSING_FILE),
    "unresolved": tree(QUIET + UNRESOLVED),
    "particle sprites": tree(QUIET + NO_SPRITES),
    "missing variant": tree(QUIET + NO_VARIANT),
    "no texture in slot": tree(QUIET + NO_SLOT),
    "no sprite": tree(QUIET + NO_SPRITE),
    "a skin that did not load": tree(QUIET + NO_SKIN),
    "client class without the suffix": tree(started("OddHudTest") + FORCE_SEND,
                                            allow="OddHudTest  standing on air  the landing is the test's own control\n"),
    "stale server entry, class selected": tree(QUIET, kind="server", selected="ProbeTest",
                                               allow="ProbeTest  standing on air  the probe's own landing here\n"),
    "server entry, class not selected": tree(QUIET, kind="server", selected="OtherTest",
                                             allow="ProbeTest  standing on air  the probe's own landing here\n"),
    "force send": tree(started("OtherClientTest") + started("FlyClientTest") + FORCE_SEND),
    "server": tree(BATCH + FORCE_SEND, kind="server"),
    "quoted by a test": tree(QUIET + "[10:00:00] [Test thread/INFO] (FlyClientTest) Counting standing on air - force-sending blocks below\n"),
    "allowed": tree(started("FlyClientTest") + FORCE_SEND, allow=ALLOW_FLY),
    "allowed for another class": tree(started("OtherClientTest") + FORCE_SEND, allow=ALLOW_FLY),
    "allowed in another task": tree(BATCH + FORCE_SEND, kind="server", allow=ALLOW_FLY),
    "allowed on the server by text": tree(BATCH + FORCE_SEND, kind="server", allow="ProbeTest  Player Player0 standing  the probe's own landing here\n"),
    "another line of an allowed class": tree(started("FlyClientTest") + FORCE_SEND + MISSING_PARTICLE, allow=ALLOW_FLY),
    "continuation is matched": tree(QUIET + MISSING_FILE, allow="*  block/no_such_texture  #12 the texture is not painted yet\n"),
    "tracked, any test": tree(started("OtherClientTest") + FORCE_SEND, allow="*  standing on air  #12 landing on a pad is being fixed\n"),
    "stale class that ran": tree(started("FlyClientTest") + QUIET, allow=ALLOW_FLY),
    "class that did not run": tree(started("OtherClientTest") + QUIET, allow=ALLOW_FLY),
    "stale tracked, partial": tree(QUIET, allow="*  standing on air  #12 landing on a pad is being fixed\n"),
    "stale tracked, full": tree(QUIET, full=True, allow="*  standing on air  #12 landing on a pad is being fixed\n"),
    "server entry, client run": tree(QUIET, full=True, allow="ProbeTest  standing on air  the probe's own landing here\n"),
    "any test with no issue": tree(QUIET, allow="*  standing on air  it happens now and then\n"),
    "no such class": tree(QUIET, allow="GoneClientTest  standing on air  the landing is the test's own control\n"),
    "short reason": tree(QUIET, allow="FlyClientTest  standing on air  expected\n"),
    "two fields": tree(QUIET, allow="FlyClientTest  standing on air\n"),
    "no marker listed": tree(QUIET, extra={"log-gate-markers.txt": "# nothing\n"}),
    "bad entry and a hit": tree(QUIET + MISSING_FILE, allow="FlyClientTest  standing on air  expected\n"),
    "no log": tree(None),
    "empty log": tree(""),
    "not a game log": tree("some other text\n"),
    "rolled over at midnight": tree(QUIET, extra={"logs/2026-01-01-1.log.gz": gzip.compress((started("FlyClientTest") + FORCE_SEND).encode())}),
    "debug log is not read": tree(QUIET, extra={"logs/debug-1.log.gz": gzip.compress(FORCE_SEND.encode())}),
}


def outcome(label: str) -> gate_batch.Result:
    return gate_batch.result(f"{__name__}/{label}")


# What only a line that means a fault is told: fix it, or list it.
ADVICE = "Fix the fault"


class LogGateTest(unittest.TestCase):
    def assert_passes(self, *labels: str) -> None:
        for label in labels:
            with self.subTest(label):
                found = outcome(label)
                self.assertTrue(found.ok, found.message)
                self.assertEqual(found.message, "")

    def assert_fails(self, label: str, *words: str) -> None:
        found = outcome(label)
        self.assertFalse(found.ok, f"{label} passed: {found.message}")
        for word in words:
            self.assertIn(word, found.message)

    def assert_only_says_what_is_wrong(self, label: str, *words: str) -> None:
        self.assert_fails(label, *words)
        self.assertNotIn(ADVICE, outcome(label).message)
        self.assertNotIn("a player would see", outcome(label).message)

    def assert_stale(self, label: str, entry: str) -> None:
        found = outcome(label)
        self.assertTrue(found.ok, found.message)
        self.assertIn("stale", found.message)
        self.assertIn(entry, found.message)

    def test_quiet_and_allowed_runs_pass_in_silence(self):
        self.assert_passes("quiet", "quoted by a test", "allowed", "allowed on the server by text", "continuation is matched",
                           "tracked, any test", "debug log is not read")

    def test_each_line_fails_and_is_named(self):
        self.assert_fails("particle slot", "Missing texture references in model deepcharter:block/planted", "particle", "FlyClientTest",
                          "latest.log:2", "gradle/log-gate-allow.txt")
        self.assert_fails("missing file", "minecraft:block/no_such_texture", "before any test")
        self.assert_fails("unresolved", "Unresolved texture references in deepcharter:item/planted")
        self.assert_fails("particle sprites", "Missing particle sprites: deepcharter:planted")
        self.assert_fails("missing variant", "Missing model for variant: 'Block{deepcharter:planted}[facing=north]'")
        self.assert_fails("no texture in slot", "into slot deepcharter:planted")
        self.assert_fails("no sprite", "unable to load deepcharter:textures/block/planted.png")
        self.assert_passes("a skin that did not load")
        self.assert_fails("force send", "force-sending blocks below", "during FlyClientTest")
        self.assert_fails("server", "batch 3")

    def test_an_entry_covers_only_its_own_class_task_and_text(self):
        self.assert_fails("allowed for another class", "during OtherClientTest")
        self.assert_fails("allowed in another task", "force-sending")
        self.assert_fails("another line of an allowed class", "Missing texture references")

    def test_stale_entries_are_reported_only_where_that_can_be_known(self):
        self.assert_stale("stale class that ran", "FlyClientTest")
        self.assert_stale("stale tracked, full", "standing on air")
        self.assert_stale("stale server entry, class selected", "ProbeTest")
        self.assert_passes("class that did not run", "stale tracked, partial", "server entry, client run",
                           "server entry, class not selected")

    def test_a_client_class_is_known_by_its_source(self):
        self.assert_passes("client class without the suffix")

    def test_a_bad_entry_fails(self):
        self.assert_only_says_what_is_wrong("any test with no issue", "#<issue>")
        self.assert_only_says_what_is_wrong("no such class", "GoneClientTest")
        self.assert_only_says_what_is_wrong("short reason", "reason")
        self.assert_only_says_what_is_wrong("two fields", "three fields")

    def test_a_run_that_cannot_be_judged_fails(self):
        self.assert_only_says_what_is_wrong("no log", "no log")
        self.assert_only_says_what_is_wrong("empty log", "empty")
        self.assert_only_says_what_is_wrong("not a game log", "no line")
        self.assert_only_says_what_is_wrong("no marker listed", "lists no line")

    def test_a_hit_is_told_what_to_do_beside_a_bad_entry(self):
        self.assert_fails("bad entry and a hit", "needs a reason", "minecraft:block/no_such_texture", ADVICE)
        self.assert_fails("missing file", ADVICE)

    def test_a_log_rolled_over_at_midnight_is_still_read(self):
        self.assert_fails("rolled over at midnight", "2026-01-01-1.log.gz", "during FlyClientTest")


class LogGateWiringTest(unittest.TestCase):
    def test_each_run_task_is_cleared_before_and_scanned_after(self):
        done = subprocess.run(["./gradlew", "-q", "runGameTest", "runClientGameTest", "--dry-run"], cwd=gate_batch.REPO,
                              capture_output=True, text=True, check=False)
        self.assertEqual(done.returncode, 0, done.stdout + done.stderr)
        planned = [line.split()[0] for line in done.stdout.splitlines() if line.startswith(":")]
        for run in ("RunGameTest", "RunClientGameTest"):
            with self.subTest(run):
                task = ":" + run[0].lower() + run[1:]
                self.assertIn(f":clear{run}Log", planned)
                self.assertIn(f":scan{run}Log", planned)
                self.assertLess(planned.index(f":clear{run}Log"), planned.index(task))
                self.assertLess(planned.index(task), planned.index(f":scan{run}Log"))


if __name__ == "__main__":
    unittest.main()
