#!/usr/bin/env python3
"""Usage: tools/py tools/tool_tests.py [--changed FILE]   (run by .githooks/pre-push; docs/tooling/pre-push-hook.md says why)

Runs the Python tool tests (tools/tests/test_*.py) in parallel: one part a core, split by weight as CI splits them
(tools/ci_tool_parts.py). Each part is one unittest process, as in CI.

--changed names a file with the paths a push changes, one a line. The tests that change cannot reach are then left out
(tools/tool_test_reads.py says which and why it is sure); without it, or with an empty file, every test runs.

  DEEPCHARTER_TOOL_TEST_JOBS      how many parts run at once on this machine, all runs together (default: the cores this process may use)
  DEEPCHARTER_TOOL_TEST_SECONDS   the limit of one part, after which it is stopped and fails (default 900)
  DEEPCHARTER_TOOL_TEST_SLOT_DIR  where the machine-wide slot locks are (default /tmp/deepcharter-tool-test-slots-<uid>)
  DEEPCHARTER_TOOL_TEST_SLOT_WAIT how long to wait while other runs hold every slot, in seconds (default 1800)

Exit 0 only when every file ran and passed. A part that dies, hangs or runs no test from a file fails and says which. Exit 130 and the
like when a signal stopped the run."""
import fcntl
import json
import os
import re
import signal
import subprocess
import sys
import tempfile
import time
import traceback
import unittest
from pathlib import Path

TOOLS = Path(__file__).resolve().parent
TESTS = TOOLS / "tests"
PART_SECONDS = 900
SLOT_WAIT_SECONDS = 1800
STOP_SIGNALS = (signal.SIGHUP, signal.SIGINT, signal.SIGQUIT, signal.SIGTERM)


def path_of(module: str) -> str:
    return f"tools/tests/{module}.py"


def module_of(test: unittest.TestCase) -> str:
    """The test file a result belongs to. unittest stands in its own object for a failed import and for a failed setUpClass or
    setUpModule, which carry the module in a method name and a description; a failed subtest's id ends in its parameters."""
    name = getattr(test, "test_case", test).id()
    if name.startswith("unittest.loader._FailedTest."):
        return name.rsplit(".", 1)[1]
    if holder := re.match(r"(?:setUp|tearDown)(?:Class|Module) \((.*)\)$", name):  # "setUpClass (test_x.SomeTest)"
        return holder[1].split(".")[0]
    return name.split(".")[0]


def worker(report: Path, progress: Path, limit: int, modules: list[str]) -> int:
    """One part: one unittest run over the modules. Writes the test it is on to `progress` and, when it finishes, `report`."""
    # A worker whose runner was killed outright still ends, and frees its slot.
    signal.alarm(limit + 60)
    sys.path.insert(0, str(TESTS))

    class Result(unittest.TextTestResult):
        def startTest(self, test: unittest.TestCase) -> None:
            progress.write_text(f"{module_of(test)}\n{test.id()}\n")
            super().startTest(test)

    loader = unittest.TestLoader()
    suites: dict[str, unittest.TestSuite] = {}
    broken: list[tuple[str, str]] = []
    for module in modules:
        # unittest makes a failed test of an ImportError alone; anything else (a syntax error) would end the whole part.
        try:
            suites[module] = loader.loadTestsFromName(module)
        except Exception as error:
            traceback.print_exc()
            broken.append((module, f"cannot be imported: {type(error).__name__}"))
    empty = [module for module, suite in suites.items() if suite.countTestCases() == 0]
    result = unittest.TextTestRunner(resultclass=Result, verbosity=1).run(unittest.TestSuite(suites.values()))
    bad = [test for test, _ in result.errors + result.failures] + result.unexpectedSuccesses
    failed = sorted({(module_of(test), test.id()) for test in bad} | set(broken))
    report.write_text(json.dumps({"ran": result.testsRun, "failed": failed, "empty": empty}))
    return 0 if result.wasSuccessful() and not empty and not broken else 1


def cores() -> int:
    affinity = getattr(os, "sched_getaffinity", None)  # Linux: a container's share. macOS has none.
    return len(affinity(0)) if affinity else os.cpu_count() or 1


def number(name: str, default: int) -> int:
    raw = os.environ.get(name, "")
    if not raw:
        return default
    if not raw.isdigit() or int(raw) < 1:
        raise SystemExit(f"tool tests: {name} is '{raw}', expected a whole number of at least 1")
    return int(raw)


class Slots:
    """At most `count` parts run on the machine at once, whichever run or clone started them: a part holds one of `count` file locks,
    which its worker inherits, so a run that is killed frees them when its workers end."""

    def __init__(self, directory: Path, count: int) -> None:
        directory.mkdir(mode=0o700, parents=True, exist_ok=True)
        self.paths = [directory / f"slot-{i}" for i in range(count)]

    def take(self) -> int | None:
        for path in self.paths:
            try:
                held = os.open(path, os.O_RDWR | os.O_CREAT, 0o600)
            except OSError as error:
                raise SystemExit(f"FAIL tool tests: cannot open the slot lock {path}: {error.strerror}. Remove it, or point "
                                 "DEEPCHARTER_TOOL_TEST_SLOT_DIR elsewhere") from error
            try:
                fcntl.flock(held, fcntl.LOCK_EX | fcntl.LOCK_NB)
                return held
            except BlockingIOError:
                os.close(held)
        return None


class Part:
    def __init__(self, number: int, count: int, modules: list[str], work: Path) -> None:
        self.label = f"part {number}/{count}"
        self.modules = modules
        self.report, self.progress, self.log = (work / f"{number}.{kind}" for kind in ("json", "progress", "log"))
        self.process: subprocess.Popen[bytes] | None = None
        self.started = 0.0

    def start(self, slot: int, limit: int) -> None:
        command = [sys.executable, "-I", str(Path(__file__).resolve()), "--worker",
                   str(self.report), str(self.progress), str(limit), *self.modules]
        with self.log.open("wb") as out:
            # A session of its own, so that stopping the part takes everything it started.
            self.process = subprocess.Popen(command, stdin=subprocess.DEVNULL, stdout=out, stderr=subprocess.STDOUT,
                                            pass_fds=(slot,), start_new_session=True)
        os.close(slot)
        self.started = time.monotonic()

    def signal(self, how: int) -> None:
        if self.process is not None:
            try:
                os.killpg(self.process.pid, how)
            except (ProcessLookupError, PermissionError):  # macOS says PermissionError for a group that is only zombies
                pass

    def last_started(self) -> str:
        if not self.progress.is_file():
            return "no test had started"
        lines = self.progress.read_text().splitlines()
        if len(lines) != 2:  # stopped while writing it
            return "the test it was on cannot be read"
        module, test = lines
        return f"it was on {test} ({path_of(module)})"

    def outcome(self, status: int | None, limit: int) -> bool:
        """Prints what the finished part did; True when it passed. `status` is None when it was stopped at the limit."""
        report = json.loads(self.report.read_text()) if self.report.is_file() else None
        seconds = time.monotonic() - self.started
        if status == 0 and report is not None:
            print(f"tool tests: ok {self.label}: {report['ran']} tests of {len(self.modules)} files in {seconds:.0f} s", flush=True)
            return True
        files = " ".join(path_of(module) for module in self.modules)
        print(f"----- tool tests, {self.label}: output -----")
        sys.stdout.write(self.log.read_text(errors="replace"))
        print(f"----- end of {self.label} -----")
        if status is None:
            print(f"FAIL tool tests {self.label}: still running after {limit} s, stopped; {self.last_started()}. Its files: {files}")
        elif report is None:
            how = f"was killed by signal {-status}" if status < 0 else f"exited {status}"
            print(f"FAIL tool tests {self.label}: the worker {how} before it finished; {self.last_started()}. Its files: {files}")
        else:
            for module, test in report["failed"]:
                print(f"FAIL {path_of(module)}: {test}")
            for module in report["empty"]:
                print(f"FAIL {path_of(module)}: no test in it, so nothing was checked")
            if not report["failed"] and not report["empty"]:
                print(f"FAIL tool tests {self.label}: exit {status} with no failing test. Its files: {files}")
        sys.stdout.flush()
        return False


def _stop(running: list[Part]) -> None:
    if not running:
        return
    for part in running:
        part.signal(signal.SIGTERM)
    deadline = time.monotonic() + 1  # for the workers to leave; what is still there then is killed
    while time.monotonic() < deadline and any(part.process is not None and part.process.poll() is None for part in running):
        time.sleep(0.05)
    for part in running:
        part.signal(signal.SIGKILL)


def run(parts: list[Part], slots: Slots, limit: int, slot_wait: int) -> bool:
    waiting = list(parts)
    running: list[Part] = []
    passed = True
    idle_since = time.monotonic()
    said = False

    # The handler only notes the signal and the loop stops the parts, so none can be starting, unknown to it, at that moment.
    stopped: list[int] = []
    for signum in STOP_SIGNALS:
        signal.signal(signum, lambda number, _frame: stopped.append(number))
    try:
        while waiting or running:
            if stopped:
                print(f"tool tests: stopped by signal {stopped[0]}", file=sys.stderr)
                raise SystemExit(128 + stopped[0])
            while waiting and not stopped and (slot := slots.take()) is not None:
                part = waiting.pop(0)
                part.start(slot, limit)
                running.append(part)
            if running:
                idle_since = time.monotonic()
            elif not said:
                print(f"tool tests: waiting for a free test slot; other runs hold all {len(slots.paths)}", flush=True)
                said = True
            elif time.monotonic() - idle_since > slot_wait:
                names = " ".join(path_of(module) for part in waiting for module in part.modules)
                print(f"FAIL tool tests: no test slot free for {slot_wait} s (locks: {slots.paths[0].parent}); not run: {names}")
                return False
            time.sleep(0.1)
            for part in list(running):
                assert part.process is not None
                status = part.process.poll()
                if status is None and time.monotonic() - part.started < limit:
                    continue
                if status is None:
                    part.signal(signal.SIGTERM)
                    time.sleep(1)
                part.signal(signal.SIGKILL)  # also what a finished or failed worker left running
                part.process.wait()
                running.remove(part)
                passed &= part.outcome(status, limit)
    finally:
        # Nothing outlives the run, whatever ends it: a stop signal, a slot that never comes, or an error in this loop.
        _stop(running)
    return passed


def main(argv: list[str]) -> int:
    if argv[1:2] == ["--worker"]:
        return worker(Path(argv[2]), Path(argv[3]), int(argv[4]), argv[5:])
    if len(argv) != 1 and not (len(argv) == 3 and argv[1] == "--changed"):
        print("usage: tools/py tools/tool_tests.py [--changed FILE]", file=sys.stderr)
        return 2
    sys.path.insert(0, str(TOOLS))
    import ci_tool_parts
    import tool_test_reads

    jobs = number("DEEPCHARTER_TOOL_TEST_JOBS", cores())
    limit = number("DEEPCHARTER_TOOL_TEST_SECONDS", PART_SECONDS)
    slot_wait = number("DEEPCHARTER_TOOL_TEST_SLOT_WAIT", SLOT_WAIT_SECONDS)
    files = sorted(path.name for path in TESTS.glob(ci_tool_parts.KINDS["python"]))
    if not files:
        print("FAIL tool tests: no tools/tests/test_*.py found; nothing was checked")
        return 1
    unweighed = sorted(set(files) - set(ci_tool_parts.weights()))
    if unweighed:
        print(f"tool tests: {len(unweighed)} files have no weight in ci-tool-test-weights.txt: each runs, counted as "
              f"{ci_tool_parts.DEFAULT_SECONDS} s", flush=True)
    if len(argv) == 3:
        changed = [line for line in Path(argv[2]).read_text().splitlines() if line]
        skipped, _ = tool_test_reads.skippable(changed, files)
        if skipped:
            print(f"tool tests: left out {len(skipped)} files this change of prose alone cannot reach (CI runs them; "
                  f"tools/py tools/tool_test_reads.py <path> says why the others run): {' '.join(skipped)}", flush=True)
            files = [name for name in files if name not in skipped] or files  # nothing left to run is no pass: run all
    count = min(jobs, len(files))
    split = ci_tool_parts.parts("python", count, files)
    slot_dir = Path(os.environ.get("DEEPCHARTER_TOOL_TEST_SLOT_DIR") or f"/tmp/deepcharter-tool-test-slots-{os.getuid()}")
    print(f"tool tests: {len(files)} files in {count} parts", flush=True)
    with tempfile.TemporaryDirectory() as work:
        parts = [Part(i, count, [name.removesuffix(".py") for name in chosen], Path(work)) for i, chosen in enumerate(split, 1) if chosen]
        return 0 if run(parts, Slots(slot_dir, jobs), limit, slot_wait) else 1


if __name__ == "__main__":
    sys.exit(main(sys.argv))
