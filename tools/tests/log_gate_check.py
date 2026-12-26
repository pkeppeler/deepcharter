"""Tests the log gate, gradle/log-gate.gradle.kts: after a GameTest run, a line of its log that means a fault a player would see fails the
run, unless gradle/log-gate-allow.txt names it.

Its fixture trees (a logs/ directory, an allow-list, the run's kind and the test class files the list names) go through
checkGametestFixtures in one Gradle run (gate_checks.py, gate_batch.py). A passing case's `message` holds the stale entries, one a line.
Its name misses the test_*.py glob of the tool-tests job, which has no JDK 25; the build-checks CI job and the pre-push hook run it.
Usage: tools/py tools/tests/gate_checks.py log
"""
import gzip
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
BATCH = "[10:00:00] [Server thread/INFO] (Minecraft) Running test environment 'minecraft:default' batch 3 (2 tests)...\n"


def tree(log: str | None, *, allow: str = "", kind: str = "client", full: bool = False, extra: dict[str, str | bytes] | None = None,
         classes: tuple[str, ...] = ("FlyClientTest", "ProbeTest")) -> Case:
    files: dict[str, str | bytes] = {"log-gate-allow.txt": allow, "run.properties": f"kind={kind}\nfull={str(full).lower()}\n"}
    if log is not None:
        files["logs/latest.log"] = log
    files |= {f"{name}.java": f"class {name} {{}}\n" for name in classes}
    return Case(files | (extra or {}), None, gate="run_log")


ALLOW_FLY = "FlyClientTest  standing on air  the landing is the test's own control\n"

CASES = {
    "quiet": tree(started("FlyClientTest") + QUIET),
    "particle slot": tree(started("FlyClientTest") + MISSING_PARTICLE),
    "missing file": tree(QUIET + MISSING_FILE),
    "unresolved": tree(QUIET + UNRESOLVED),
    "particle sprites": tree(QUIET + NO_SPRITES),
    "missing variant": tree(QUIET + NO_VARIANT),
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
    "stale server entry, full": tree(QUIET, kind="server", full=True, allow="ProbeTest  standing on air  the probe's own landing here\n"),
    "server entry, client run": tree(QUIET, full=True, allow="ProbeTest  standing on air  the probe's own landing here\n"),
    "any test with no issue": tree(QUIET, allow="*  standing on air  it happens now and then\n"),
    "no such class": tree(QUIET, allow="GoneClientTest  standing on air  the landing is the test's own control\n"),
    "short reason": tree(QUIET, allow="FlyClientTest  standing on air  expected\n"),
    "two fields": tree(QUIET, allow="FlyClientTest  standing on air\n"),
    "no log": tree(None),
    "empty log": tree(""),
    "not a game log": tree("some other text\n"),
    "rolled over at midnight": tree(QUIET, extra={"logs/2026-01-01-1.log.gz": gzip.compress((started("FlyClientTest") + FORCE_SEND).encode())}),
    "debug log is not read": tree(QUIET, extra={"logs/debug-1.log.gz": gzip.compress(FORCE_SEND.encode())}),
}


def outcome(label: str) -> gate_batch.Result:
    return gate_batch.result(f"{__name__}/{label}")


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
        self.assert_fails("force send", "force-sending blocks below", "during FlyClientTest")
        self.assert_fails("server", "batch 3")

    def test_an_entry_covers_only_its_own_class_task_and_text(self):
        self.assert_fails("allowed for another class", "during OtherClientTest")
        self.assert_fails("allowed in another task", "force-sending")
        self.assert_fails("another line of an allowed class", "Missing texture references")

    def test_stale_entries_are_reported_only_where_that_can_be_known(self):
        self.assert_stale("stale class that ran", "FlyClientTest")
        self.assert_stale("stale tracked, full", "standing on air")
        self.assert_stale("stale server entry, full", "ProbeTest")
        self.assert_passes("class that did not run", "stale tracked, partial", "server entry, client run")

    def test_a_bad_entry_fails(self):
        self.assert_fails("any test with no issue", "#<issue>")
        self.assert_fails("no such class", "GoneClientTest")
        self.assert_fails("short reason", "reason")
        self.assert_fails("two fields", "three fields")

    def test_a_log_that_cannot_be_judged_fails(self):
        self.assert_fails("no log", "no log")
        self.assert_fails("empty log", "empty")
        self.assert_fails("not a game log", "no line")

    def test_a_log_rolled_over_at_midnight_is_still_read(self):
        self.assert_fails("rolled over at midnight", "2026-01-01-1.log.gz", "during FlyClientTest")


if __name__ == "__main__":
    unittest.main()
