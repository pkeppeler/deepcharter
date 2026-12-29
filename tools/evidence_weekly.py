#!/usr/bin/env python3
"""The weekly evidence run (.github/workflows/evidence-weekly.yml, #2394): runs the evidence scenarios several to a client and reports
the ones that fail.

  evidence_weekly.py plan                       prints the shard matrix as GitHub outputs
  evidence_weekly.py run --shard I/N            runs one shard's scenarios and writes results-I.json
  evidence_weekly.py leftovers --results DIR    prints, as GitHub outputs, the scenarios to run again, each in a job of its own
  evidence_weekly.py run --alone NAME           such a job: runs one and writes results-again-NAME.json
  evidence_weekly.py run --scenarios a,b|all    runs these, with no time limit (to measure or to check by hand)
  evidence_weekly.py report --results DIR       writes the report issue from every shard's results (--dry-run prints it), and
                                                fails when a scenario did not run

Every EvidenceScenario under src/gametest/java is in the run but those of tools/evidence-weekly-skip.txt. A scenario with no result is
reported as not run, never as passed."""
import argparse
import json
import os
import re
import signal
import subprocess
import sys
import threading
import time
from pathlib import Path
from urllib.parse import quote

REPO = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(REPO / "tools"))

import ci_shards  # noqa: E402

SKIP = "tools/evidence-weekly-skip.txt"
WEIGHTS = "tools/evidence-weekly-weights.txt"
# A scenario with no line in WEIGHTS counts as this many seconds: more than most take, so a new one does not overfill its shard.
DEFAULT_WEIGHT = 45
# Gradle and the client up to the first scenario, which a launch needs left before the deadline, beside the scenario's own weight.
LAUNCH_SECONDS = 30
# The most scenarios run again alone. Past it something is wrong with all of them, and the rest stay as the first run left them.
AGAIN_LIMIT = 80
# Seconds a client has to exit after its scenario failed.
EXIT_GRACE = 30
# What Minecraft logs before it hangs without a graphics backend, and what is then reported.
NO_BACKEND = "Failed to create backend"
NO_BACKEND_LINE = "Minecraft could not create a graphics backend"
# What a client wait of a scenario lasts (test/support/ClientWait), under the recording's 120 s.
WAIT_SECONDS = 60

TITLE = "Weekly evidence run: scenarios failing or not run"
AUTHOR = "github-actions[bot]"
LINE_LIMIT = 300
BODY_LIMIT = 60_000

_EXTENDS = re.compile(r"\bextends\s+EvidenceScenario\b")
_NAME = re.compile(r'String name\(\)[^}]*?return "([a-z0-9][a-z0-9-]*)";', re.S)
_MARK = re.compile(r"EVIDENCE (START|PASS|FAIL) ([a-z0-9-]+)(?: (.*))?$")
# Fabric checks after a scenario returns, so after its PASS line: no server, no connection, the title screen.
_AFTER = re.compile(r"Client gametest ([\w.$]+) ((?:did not finish|finished while) .*)")
_ERROR = re.compile(r"(\b[\w.$]*(Exception|Error)\b.*|\bFAILED\b.*|What went wrong.*)")


def scenarios(root: Path = REPO) -> dict[str, str]:
    """Scenario name to its fully qualified class, from the source, as record-evidence.sh finds them."""
    java = root / "src/gametest/java"
    found: dict[str, str] = {}
    for source in sorted(java.rglob("*.java")):
        text = source.read_text()
        if not _EXTENDS.search(ci_shards.LITERALS_AND_COMMENTS.sub(lambda m: " " if m[0].startswith("/") else '""', text)):
            continue
        cls = ".".join(source.relative_to(java).with_suffix("").parts)
        name = _NAME.search(text)
        if not name:
            raise SystemExit(f"{cls} extends EvidenceScenario but its name() returns no literal, so the weekly run cannot list it")
        if name[1] in found:
            raise SystemExit(f"the scenario name '{name[1]}' is declared by {found[name[1]]} and {cls}")
        found[name[1]] = cls
    return found


def skipped(root: Path = REPO) -> dict[str, str]:
    """SKIP's lines, `<name> <reason>`: scenario name to why the weekly run leaves it out."""
    found = {}
    for raw in (root / SKIP).read_text().splitlines():
        if raw.strip() and not raw.lstrip().startswith("#"):
            name, _, reason = raw.strip().partition(" ")
            found[name] = reason.strip()
    return found


def weights(root: Path = REPO) -> dict[str, int]:
    return ci_shards.parse_weights(root / WEIGHTS)


def expected(root: Path = REPO) -> list[str]:
    """Every scenario the run owes a result."""
    return sorted(set(scenarios(root)) - set(skipped(root)))


def plan(root: Path = REPO) -> list[list[str]]:
    """The names of each shard: the fewest shards that keep every load within evidence-shard-seconds (gradle/ci-budget.txt). A
    scenario over that and within evidence-alone-seconds has a shard to itself."""
    names = expected(root)
    known = weights(root)
    budgets = ci_shards.budgets(root)
    budget, alone = budgets["evidence-shard-seconds"], budgets["evidence-alone-seconds"]
    cost = {n: known.get(n, DEFAULT_WEIGHT) for n in names}
    too_long = {n: s for n, s in cost.items() if s > alone}
    if too_long:
        raise SystemExit(f"these scenarios cannot fit a job of {alone:.0f} s; speed them up or list them in {SKIP}: {too_long}")
    heavy = [[n] for n in names if cost[n] > budget]
    light = [n for n in names if cost[n] <= budget]
    if not light:
        return heavy
    count = max(1, int(-(-sum(cost[n] for n in light) // budget)))
    while True:
        parts = ci_shards.shards([[n] for n in light], count, cost, DEFAULT_WEIGHT)
        if max(ci_shards.loads(parts, cost, DEFAULT_WEIGHT)) <= budget:
            return heavy + parts
        count += 1


def clean(line: str) -> str:
    """Program output made safe to quote: one line, no control characters, no code fence, cut to LINE_LIMIT."""
    text = "".join(c for c in line if c.isprintable()).replace("```", "'''").strip()
    return text if len(text) <= LINE_LIMIT else text[: LINE_LIMIT - 3] + "..."


def first_error(lines: list[str]) -> str:
    """What went wrong after the last scenario that passed (what an earlier one logged and lived through is not the cause): the cause
    Gradle names, else the first line that says error. A cause that only says the client's task failed does not beat such a line."""
    start = max((index + 1 for index, line in enumerate(lines) if "EVIDENCE PASS " in line), default=0)
    first = ""
    for index, line in enumerate(lines[start:], start):
        found = _ERROR.search(line)
        if not found:
            continue
        # Gradle prints the cause on the line after its heading.
        heading = found[0].startswith("What went wrong")
        cause = lines[index + 1] if heading and index + 1 < len(lines) else ""
        said = clean(f"{found[0]} {cause}".strip())
        if heading and "':runClientGameTest'" not in cause:
            return said
        first = first or said
    return first


def kill_launch(marker: str) -> None:
    """Kills every process this launch started: the client is a child of the Gradle daemon, not of gradlew, but inherits its environment."""
    needle = f"DEEPCHARTER_EVIDENCE_LAUNCH={marker}".encode()
    for environ in Path("/proc").glob("[0-9]*/environ"):
        try:
            if needle in environ.read_bytes().split(b"\0"):
                os.kill(int(environ.parent.name), signal.SIGKILL)
        except OSError:
            continue


class Launch:
    """One client run of `names`. `outcome` is name to (status, line, seconds); `ran` is how many started."""

    def __init__(self, names: list[str], classes: dict[str, str], log: Path):
        self.names = names
        self.classes = classes
        self.log = log

    def command(self) -> list[str]:
        simple = ",".join(sorted(self.classes[n] for n in self.names))
        return ["./gradlew", "runClientGameTest", "-x", "deleteGameTestRunDir", *os.environ.get("SKIP_COMPILE", "").split(), f"-PclientTests={simple}"]

    def run(self, limit: float, deadline: float, final: bool, on_outcome) -> tuple[int, str, str]:
        """Returns how many scenarios started, why the client was killed or '', and how a client that ended by itself ended badly
        or ''."""
        marker = f"{os.getpid()}-{time.monotonic_ns()}"
        env = os.environ | {
            "DEEPCHARTER_EVIDENCE": ",".join(self.names),
            "DEEPCHARTER_EVIDENCE_DIR": str(REPO / "build/evidence"),
            "DEEPCHARTER_EVIDENCE_LAUNCH": marker,
            "DEEPCHARTER_CLIENT_WAIT_SECONDS": str(WAIT_SECONDS),
        }
        lines: list[str] = []
        with self.log.open("w") as out:
            process = subprocess.Popen(self.command(), cwd=REPO, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, start_new_session=True)

            def read() -> None:
                for raw in process.stdout:
                    text = raw.decode(errors="replace").rstrip("\n")
                    out.write(text + "\n")
                    out.flush()
                    lines.append(text)

            reader = threading.Thread(target=read, daemon=True)
            reader.start()
            state = Watch(limit, deadline, final, self.classes, on_outcome)
            while True:
                ended = process.poll() is not None
                if ended:
                    reader.join(EXIT_GRACE)
                why = state.feed(lines, time.monotonic(), time.time())
                if ended or why:
                    break
                time.sleep(1)
            if why:
                kill_launch(marker)
                # gradlew's own group too, for a machine with no /proc.
                if process.poll() is None:
                    os.killpg(process.pid, signal.SIGKILL)
                process.wait()
                reader.join(EXIT_GRACE)
                # What the client said while it was being ended. Why it was ended stays.
                state.feed(lines, time.monotonic(), time.time())
            process.stdout.close()
        state.close(lines, why, process.returncode, time.monotonic())
        bad = ""
        if not why and process.returncode:
            bad = clean(f"exit status {process.returncode}: {first_error(lines)}".rstrip(": "))
        return state.started, why, bad


class Watch:
    """Reads a launch's log as it grows and settles each scenario that started. `final` is a job given to one scenario: what its deadline
    cuts has run out of time, where elsewhere it has not run."""

    def __init__(self, limit: float, deadline: float, final: bool, classes: dict[str, str], on_outcome):
        self.limit = limit
        self.deadline = deadline
        self.final = final
        self.names = {cls: name for name, cls in classes.items()}
        self.on_outcome = on_outcome
        self.seen = 0
        self.started = 0
        self.current: str | None = None
        self.since = 0.0
        self.since_line = 0
        self.failed_at: float | None = None
        self.failed_after: set[str] = set()

    def feed(self, lines: list[str], now: float, wall: float) -> str:
        """Takes the new lines; returns why the launch must be killed, or ''."""
        # The reader thread appends while this reads: what is past `end` is the next call's.
        end = len(lines)
        for index in range(self.seen, end):
            if NO_BACKEND in lines[index]:
                return NO_BACKEND
            after = _AFTER.search(lines[index])
            # Minecraft logs it more than once.
            if after and after[1] in self.names and after[1] not in self.failed_after:
                self.failed_after.add(after[1])
                self.on_outcome(self.names[after[1]], "fail", clean(after[0]), 0)
            mark = _MARK.search(lines[index])
            if not mark:
                continue
            kind, name, detail = mark[1], mark[2], mark[3] or ""
            if kind == "START":
                self.current, self.since, self.since_line = name, now, index
                self.started += 1
            elif name == self.current:
                self.on_outcome(name, "pass" if kind == "PASS" else "fail", clean(detail), now - self.since)
                self.current = None
                if kind == "FAIL":
                    self.failed_at = now
        self.seen = end
        if wall >= self.deadline:
            return "deadline"
        if self.failed_at is not None and now - self.failed_at > EXIT_GRACE:
            return "stuck after a failure"
        if self.current and now - self.since > self.limit:
            return "hung"
        return ""

    def close(self, lines: list[str], why: str, status: int, now: float) -> None:
        """Settles a scenario that started and never ended."""
        if not self.current or why == NO_BACKEND or (why == "deadline" and not self.final):
            return
        seconds = now - self.since
        if why == "deadline":
            self.on_outcome(self.current, "timeout", f"still running after {seconds:.0f} s, all of a job of its own", seconds)
            return
        if why == "hung":
            line = f"still running after {self.limit:.0f} s, so the client was ended"
        else:
            line = first_error(lines[self.since_line :]) or f"the client exited with status {status} during the scenario"
        self.on_outcome(self.current, "fail", line, seconds)


def run(names: list[str], classes: dict[str, str], out: Path, log_dir: Path, deadline: float = float("inf"), limit: float = float("inf"), final: bool = False) -> dict:
    """Runs `names`, restarting the client after a failure so that the rest still run. A failure after others in one client is marked
    `after_others`: what an earlier one left behind may be the cause, so it is run again alone."""
    results: dict[str, dict] = {}
    pending = sorted(names, key=lambda n: classes[n])
    log_dir.mkdir(parents=True, exist_ok=True)
    attempt = int(os.environ.get("GITHUB_RUN_ATTEMPT", "1"))
    number = 0
    unstarted = "its job ran out of time"

    def write() -> None:
        out.write_text(json.dumps(results, indent=1, sort_keys=True) + "\n")

    write()
    while pending and time.time() + LAUNCH_SECONDS < deadline:
        number += 1
        order: list[str] = []
        failed: list[str] = []

        def settle(name: str, status: str, line: str, seconds: float) -> None:
            if status != "pass":
                failed.append(name)
            if name not in order:
                order.append(name)
            results[name] = {"status": status, "line": line, "seconds": round(seconds), "attempt": attempt}
            # A restarted client may also hold what a failed one left in the run directory.
            if status == "fail" and (order.index(name) > 0 or number > 1):
                results[name]["after_others"] = True
            if name in pending:
                pending.remove(name)
            print(f"evidence: {status} {name} ({seconds:.0f} s) {line}".rstrip(), flush=True)
            write()

        log = log_dir / f"client-{number}.log"
        started, why, bad = Launch(list(pending), classes, log).run(limit, deadline, final, settle)
        # A client that ended badly with every scenario it ran passing: record-evidence.sh fails such a run, but no one of them did.
        if bad and not failed:
            for name in order:
                results[name]["bad_exit"] = bad
        if not started:
            # Nothing started: a second launch would fail the same way.
            if why == NO_BACKEND:
                unstarted = NO_BACKEND_LINE
            elif time.time() < deadline:
                unstarted = first_error(log.read_text().splitlines()) or "the client ran no scenario"
            break
    for name in pending:
        results[name] = {"status": "not-run", "line": unstarted, "seconds": 0, "attempt": attempt}
    write()
    return results


def merged(results_dir: Path) -> dict[str, dict]:
    """Every job's results. A later attempt of the workflow run replaces an earlier one's. Within an attempt a run alone replaces the
    first run's, unless it did not run either and the first at least ran."""
    entries = []
    for path in sorted(results_dir.rglob("results-*.json")):
        try:
            results = json.loads(path.read_text())
        except (OSError, ValueError):
            print(f"::warning::{path.name} cannot be read", flush=True)
            continue
        alone = path.name.startswith("results-again-")
        entries += [(result.get("attempt", 1), alone, name, result) for name, result in results.items()]
    found: dict[str, dict] = {}
    for attempt, _, name, result in sorted(entries, key=lambda e: e[:2]):
        earlier = found.get(name)
        if not (earlier and earlier.get("attempt", 1) == attempt and result["status"] == "not-run" and earlier["status"] != "not-run"):
            found[name] = result
    return found


def leftovers(expected: list[str], results: dict[str, dict]) -> list[str]:
    """What the first run left unsettled: no result, not run, or failed after others in one client."""
    unsettled = [
        n for n in expected if results.get(n, {}).get("status") not in ("pass", "fail", "timeout") or results[n].get("after_others")
    ]
    return unsettled[:AGAIN_LIMIT]


def did_not_run(expected: list[str], results: dict[str, dict]) -> list[str]:
    """The scenarios no job ran to an end: they fail the run, which its shard jobs do not."""
    return [n for n in expected if results.get(n, {}).get("status") not in ("pass", "fail", "timeout")]


def summary(expected: list[str], results: dict[str, dict], run_url: str) -> tuple[str, bool]:
    """The issue's text, and whether every expected scenario passed."""
    failed, slow, missing = [], [], []
    ended_badly: dict[str, list[str]] = {}
    for name in sorted(expected):
        result = results.get(name)
        if result and result.get("bad_exit"):
            ended_badly.setdefault(clean(result["bad_exit"]), []).append(name)
        if result is None:
            missing.append((name, "no result from its job"))
        elif result.get("status") != "pass":
            rows = {"fail": failed, "timeout": slow}.get(result.get("status"), missing)
            rows.append((name, clean(result.get("line", ""))))
    passed = len(expected) - len(failed) - len(slow) - len(missing)
    text = f"{passed} of {len(expected)} scenarios passed, {len(failed)} failed, {len(slow)} ran out of time, {len(missing)} did not run."
    text += f"\n\nRun: {run_url}\n"
    launches = [(f"after {', '.join(names)}", line) for line, names in ended_badly.items()]
    sections = (
        ("Failed", failed, BODY_LIMIT // 2),
        ("Ran out of time", slow, BODY_LIMIT // 6),
        ("Not run", missing, BODY_LIMIT // 4),
        ("A client that ended badly, though the scenarios it ran passed", launches, BODY_LIMIT // 12),
    )
    for heading, rows, room in sections:
        if not rows:
            continue
        kept = []
        for name, line in rows:
            row = f"{name}: {line}"
            if room < len(row):
                kept.append(f"and {len(rows) - len(kept)} more")
                break
            room -= len(row) + 1
            kept.append(row)
        text += f"\n## {heading}\n\n```\n" + "\n".join(kept) + "\n```\n"
    if failed or slow:
        text += "\nReproduce one with `tools/record-evidence.sh <scenario>`.\n"
    return text, not failed and not slow and not missing and not ended_badly


def gh(args: list[str], body: dict | None = None) -> str:
    command = ["gh", "api", *args, *(["--input", "-"] if body else [])]
    done = subprocess.run(command, input=json.dumps(body) if body else None, capture_output=True, text=True)
    if done.returncode:
        print(done.stderr, file=sys.stderr, flush=True)
        done.check_returncode()
    return done.stdout


def report(text: str, all_passed: bool, repo: str) -> None:
    """Keeps the one open report issue (TITLE, opened by the workflow's own token): opened on a failure, rewritten on the next, and
    closed by a clean run."""
    listed = json.loads(gh([f"repos/{repo}/issues?state=open&creator={quote(AUTHOR)}&per_page=100"]))
    open_issues = [i["number"] for i in listed if i["title"] == TITLE and i["user"]["login"] == AUTHOR and "pull_request" not in i]
    if all_passed:
        for number in open_issues:
            gh([f"repos/{repo}/issues/{number}/comments"], {"body": f"A clean run. {text}"})
            gh(["-X", "PATCH", f"repos/{repo}/issues/{number}"], {"state": "closed"}) # close-ok: a clean run closes the report this workflow opened
    elif open_issues:
        gh(["-X", "PATCH", f"repos/{repo}/issues/{open_issues[0]}"], {"body": text})
    else:
        gh([f"repos/{repo}/issues"], {"title": TITLE, "body": text})


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("plan")
    again = commands.add_parser("leftovers")
    again.add_argument("--results", type=Path, required=True)
    running = commands.add_parser("run")
    which = running.add_mutually_exclusive_group(required=True)
    which.add_argument("--shard")
    which.add_argument("--scenarios")
    which.add_argument("--alone")
    reporting = commands.add_parser("report")
    reporting.add_argument("--results", type=Path, required=True)
    reporting.add_argument("--run-url", required=True)
    reporting.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()

    if args.command == "plan":
        parts = plan()
        print(f"count={len(parts)}")
        print(f"matrix={json.dumps(list(range(1, len(parts) + 1)))}")
    elif args.command == "leftovers":
        names = leftovers(expected(), merged(args.results))
        print(f"count={len(names)}")
        print(f"matrix={json.dumps(names)}")
    elif args.command == "run":
        classes = scenarios()
        out = REPO / "build/evidence-weekly"
        out.mkdir(parents=True, exist_ok=True)
        deadline, limit = float("inf"), float("inf")
        if args.scenarios:
            names = expected() if args.scenarios == "all" else args.scenarios.split(",")
            result = out / "results-0.json"
            # A hand run has no job to end a hung scenario.
            limit = 2 * ci_shards.budgets()["evidence-alone-seconds"]
        else:
            deadline = float(os.environ["JOB_START"]) + ci_shards.budgets()["client-deadline-seconds"]
            if args.alone:
                names, result = [args.alone], out / f"results-again-{args.alone}.json"
            else:
                index, count = (int(x) for x in args.shard.split("/"))
                parts = plan()
                if count != len(parts):
                    raise SystemExit(f"--shard {args.shard}: the plan has {len(parts)} shards")
                names, result = parts[index - 1], out / f"results-{index}.json"
        unknown = sorted(set(names) - set(classes))
        if unknown:
            raise SystemExit(f"no evidence scenario is named {', '.join(unknown)}")
        run(names, classes, result, out / "logs", deadline, limit, final=bool(args.alone))
    else:
        names, results = expected(), merged(args.results)
        text, all_passed = summary(names, results, args.run_url)
        print(text)
        if not args.dry_run:
            report(text, all_passed, os.environ["GITHUB_REPOSITORY"])
        if unran := did_not_run(names, results):
            raise SystemExit(f"{len(unran)} scenarios did not run: {', '.join(unran[:20])}")


if __name__ == "__main__":
    main()
