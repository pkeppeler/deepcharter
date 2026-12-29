#!/usr/bin/env python3
"""Usage: git diff --name-only BASE HEAD | tools/py tools/ci_affected.py --head-ref REF --labels A,B --server-shards N --client-shards M [--base BASE]

Decides what CI runs for a pull request (ADR 0116, ADR 0122). Reads the changed paths on stdin and prints `key=value` lines for $GITHUB_OUTPUT:

  server-full      `true` when the whole server suite runs (every shard), `false` for the affected classes only
  server-classes   comma-separated simple names of the server GameTest classes to run ('' when the suite runs whole or not at all)
  server-count     how many build shards run: the full count, the shards the affected classes need, or 0
  server-matrix    that count as a JSON list, [1, 2, ...], for the job's matrix
  client-*         the same for the client suite
  client-compile   `true` when the client shards take the compile job's output: a full run, or a change to the Java of src/main, src/client
                   or src/gametest, which misses the build cache in every shard (ADR 0128); `false` lets a PR-tier shard compile for itself
                   on a warm cache
  game-java        `true` when a change touches the Java of src/main, src/client or src/gametest: ci.yml's jobs then take its compile job's
                   output (ADR 0176)
  build-needed     `false` when no changed path is one a Gradle task reads (docs, tools, workflows, agent files): then CI runs no Gradle job
  why-full         what made a suite run whole, for the log ('' when nothing did, or only the half-the-suite rule)

`--base` is the commit the PR left its base branch at. With it, a changed Java file passes on only the members its change touched, a lang
or sounds.json change only the keys it changed, and init code only what its changed lines register. Without it each is read whole.
On stderr, each selected class is logged with the chain of files that reached it.

Both suites run whole for a batch PR (head ref `batch/*`), for a PR labelled `full-ci`, and for any change that can reach every test: build
files and workflows (a gate's own script or allowlist excepted: it runs in `check`, never in a GameTest), actions, mixins (the test mod's
too), the classes the test mod names as entrypoints, data resources,
any `src/` path not understood, or an affected set that outweighs half the suite. Otherwise a class runs when the change reaches it
(tools/ci_reach.py: by member name through the reference graph, a test class and a hub passing nothing on, at most one game class between
the change and the test), and:

  - a changed `X.java` of src/main or src/client, still in the tree and changed beyond comments and layout, always runs `XTest` and
    `XClientTest` when they exist (#2174): a test may reach its class only through an event (a tick, a listener) and name none of its
    members. It only adds to what the rest selects;

  - init or registration code, which no test reaches, runs what its changed lines register; if that reaches no test, the tests of its
    package; if there are none, its side's suites whole (main: both, client: the client's);
  - a changed container screen or menu runs ScreenLayoutClientTest, and a change to how a pod moves over a hole (PodDrill, PodMovement,
    PodSpan) runs one LaterStart class for each stage (#2735): from layer 4 the lone player's, below it the crew's. The merge's full
    suites walk every one;
  - a lang key runs the tests that reach the Java members whose literals name it (the key, a dotted prefix or a dotted tail), plus the
    tests that read the language wholesale; a key that is still in the file and that no Java file names runs both suites whole;
  - a change under src/main or balance/ always runs BalanceModelTest, EconomyBalanceTest and EconomyTest, which hold the game's balance (ADR 0222,
    ADR 0229), the last from the class files;
  - a test that repeats words of a changed or removed lang value runs too (tools/lang_repeat_gate.py, #2374);
  - a sound event (sounds.json), a sound file (through the events that play it) and any other asset run the tests that reach the Java
    members naming it, plus the server classes that name an asset path; one no Java file names runs the whole client suite, and one whose
    naming files reach no client test (a GUI sprite drawn through a hub, #2376) runs the client tests of their packages, as below.

A changed Java file whose change reaches no test (a hub's override body or header, a member nothing names) runs the tests of its package, and
if it has none those of the packages above, the ones that name it most first; `why-full` names the file, and the log the tests left out
(#2332). A hub is judged suite by suite. The fall-back has `fallback-server-shards` and `fallback-client-shards` of its own
(gradle/ci-budget.txt) beside what the change selects, within one wave of jobs (`server-wave-shards`, `client-wave-shards`); each such file
gets its best test even past them. A change of comments and layout alone, a file under evidence/, and a test-support file nothing refers to
run nothing, and the log says so.

The shard count is the fewest shards whose heaviest holds the budget of gradle/ci-budget.txt, never more than a full run's. Docs, tools,
the shard weights and the budget file affect no GameTest. A class with no @GameTest method, and an evidence scenario, is never listed."""
import argparse
import fnmatch
import functools
import itertools
import json
import re
import subprocess
import sys
from collections.abc import Callable, Sequence
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import ci_reach as reach  # noqa: E402
import ci_shards as shards  # noqa: E402
import lang_repeat_gate as lang_repeats  # noqa: E402

REPO = Path(__file__).resolve().parents[1]
# The affected classes outweighing this share of a suite run it whole: the partial run would save little and trust the mapping more.
FULL_FRACTION = 0.5

# Paths that can change what every test does: both suites run whole.
_EVERYTHING = (
    re.compile(r"^(build\.gradle\.kts|settings\.gradle\.kts|gradle\.properties|gradle\.lockfile|buildscript-gradle\.lockfile|settings-gradle\.lockfile)$"),
    re.compile(r"^gradle/(?!(client|server)-test-weights\.txt$|client-overhead\.txt$|ci-budget\.txt$)(?!" + r"(?!log-gate)[a-z-]+-gate\.gradle\.kts$|literals\.gradle\.kts$|"
               r"keybind-allowlist\.txt$|banned-vanilla-sounds\.txt$|vanilla-sound-allowlist\.txt$)"),
    re.compile(r"^\.github/(workflows|actions)/"),
    # Holds the pin of gradle/actions (#2755): only a run of everything shows that the new one works.
    re.compile(r"^tools/ci-gradle-actions\.sh$"),
    re.compile(r"^\.python-version$"),
    re.compile(r"^src/(main|client|gametest)/java/.*/mixin/"),
    re.compile(r"^src/(main|client)/resources/(?!assets/)"),
    re.compile(r"^src/gametest/resources/"),
)
# The test mod's JSON, whose entrypoints run for every test: a class it names can change them all, with no Java file referring to it (its
# mixins are under mixin/, which _EVERYTHING covers).
_TEST_MOD = "src/gametest/fabric.mod.template.json"
# Paths no Gradle task reads, the same list as DENY in tools/ci-reuse-compiled.sh (test_ci_affected.py checks they agree): a push that
# changes only these runs no Gradle job. A tool the build's gates run (a Java gate, a gate check) is read by Gradle after all.
_DENY = re.compile(r"^(docs/|tools/|\.github/|\.claude/|\.githooks/|prompts/|\.papercuts\.jsonl$|(README|CONTEXT)\.md$)")
# What a Gradle task or a gate check runs under tools/ (test_ci_affected.py derives the list from what they import and name).
_GRADLE_TOOL = re.compile(r"^tools/(py$|ci_shards\.py$|record-evidence\.sh$|lib/|(hitch/)?[^/]*\.java$|tests/(gate_|[^/]*_gate_check\.py))")
_ASSETS = re.compile(r"^src/(main|client)/resources/assets/[^/]+/(.+)$")
_LANG = re.compile(r"^src/lang/[a-z_]+/[\w-]+\.json$")
# Java compile inputs of the source sets a client shard compiles: a change here misses the Gradle build cache in each shard that compiles
# for itself, which then spends 25 to 106 s of its five minutes recompiling (#1788, ADR 0128).
_COMPILED_JAVA = re.compile(r"^src/(main|client|gametest)/java/.+\.java$")
_JAVA = re.compile(r"^src/(main|client|gametest)/java/.*/([A-Za-z0-9_-]+)\.java$")
# The game's own classes, which a test class of the same name plus one of these suffixes is about.
_GAME_CLASS = re.compile(r"^src/(main|client)/java/.+\.java$")
_SAME_NAME_SUFFIXES = ("Test", "ClientTest")
# The progression model (#2294, ADR 0222) reads values from all over the game, further than the graph follows: any change to the game or to
# a committed balance file runs the classes that hold the balance, and the survey file runs its measurement too.
_BALANCE = re.compile(r"^(src/main/(?!resources/assets/)|balance/)")
_BALANCE_TESTS = ("BalanceModelTest", "EconomyBalanceTest", "EconomyTest")
_SURVEY = "balance/cave-ore.txt"
_SURVEY_TEST = "CaveOreSurveyTest"
_PACKAGE_INFO = re.compile(r"/package-info\.java$")
# Two kinds of change that a test walks without naming what changed (#2735). ScreenLayoutClientTest walks every container screen's slots.
_CONTAINER = re.compile(r"\bextends\s+(CrtMenuScreen|AbstractContainerScreen|SlottedMenu|AbstractContainerMenu)\b")
_CONTAINER_TEST = "ScreenLayoutClientTest"
_POD_OVER_HOLE = tuple(f"src/main/java/io/github/pkeppeler/deepcharter/pod/{name}.java" for name in ("PodDrill", "PodMovement", "PodSpan"))
# A later start's class names its stage and crew; Stage.java gives each stage its layer. From layer 4 the lone player's class drives a
# wide pod onto the mouth and drops it on sprint (LaterStartCases), which finds a fault in the drop that no crew's dive does. Below it
# the lone player drives nothing, and the crew's class dives.
_STARTS = re.compile(r"super\(Stage\.(\w+), (\d+|StageKits\.CREW)\)")
_STAGE_FILE = "src/main/java/io/github/pkeppeler/deepcharter/start/Stage.java"
_STAGE = re.compile(r'^\s+([A-Z0-9_]+)\("\w+", (\d+), (?:true|false)\)', re.M)
_WIDE_DROP_LAYER = 4
# Any other path under src/ is not understood: both suites run whole.
_SRC = re.compile(r"^src/")
# A test that reads the language as a whole (every key, every page), which any lang change can affect.
_READS_LANGUAGE = re.compile(r"en_us|Language\.getInstance|I18n\.|ClientLanguage|lang/")

Texts = Callable[[str], tuple[str | None, str | None]]


@functools.lru_cache(maxsize=4)
def scanned(root: Path) -> tuple[list[str], list[str], dict[str, set[str]]]:
    """ci_shards.scan(root): the listed server and client classes and the campaign environments the server ones name."""
    return shards.scan(root)


def test_paths(server: list[str], client: list[str]) -> frozenset[str]:
    """The paths of the listed classes, which a change reaches but passes on to nothing: a test class is a leaf."""
    return frozenset(f"src/gametest/java/{name.replace('.', '/')}.java" for name in server + client)


def _places_rock_or_ore(path: str, root: Path) -> bool:
    """True for game Java that shapes the layers or puts ore in them (the worldgen paths of tools/cost-paths.txt): it can move the ore on
    cave walls that the survey measured, with no test in reach that says so. Worldgen data runs both suites whole."""
    if not path.startswith(("src/main/java/io/github/pkeppeler/deepcharter/layer/", "src/main/java/io/github/pkeppeler/deepcharter/ore/")):
        return False
    listed = root / "tools/cost-paths.txt"
    globs = [line.strip() for line in listed.read_text().splitlines()] if listed.is_file() else []
    return any(fnmatch.fnmatchcase(path, glob) for glob in globs if glob and not glob.startswith(("#", "!")))


def test_entrypoints(root: Path) -> frozenset[str]:
    """The files of the classes the test mod names as entrypoints."""
    template = root / _TEST_MOD
    if not template.is_file():
        return frozenset()
    named = (name for names in json.loads(template.read_text()).get("entrypoints", {}).values() for name in names)
    return frozenset(f"src/gametest/java/{name.replace('.', '/')}.java" for name in named if not name.startswith("@"))


def needs_gradle(changed: list[str]) -> bool:
    """True when a changed path is one a Gradle task reads: anything off the deny list, or a tool a gate or gate check runs."""
    return any(not _DENY.match(p) or _GRADLE_TOOL.match(p) for p in changed)


def same_name_tests(changed: list[str], root: Path, texts: Texts) -> frozenset[str]:
    """The simple names a test of a changed game class would have (module docstring). A deleted class has none, and neither has a
    package-info.java or a change of comments and layout alone."""
    games = (p for p in changed if _GAME_CLASS.match(p) and not _PACKAGE_INFO.search(p) and (root / p).is_file())
    stems = (Path(p).stem for p in games if not _same_code(*texts(p)))
    return frozenset(stem + suffix for stem in stems for suffix in _SAME_NAME_SUFFIXES)


def later_starts(root: Path, client: list[str]) -> dict[str, str]:
    """For each stage with a later-start class among the listed client classes, the simple name of the one a push runs (_STARTS)."""
    classes: dict[str, list[tuple[bool, str]]] = {}
    for name in client:
        source = root / "src/gametest/java" / (name.replace(".", "/") + ".java")
        if found := _STARTS.search(source.read_text()):
            classes.setdefault(found[1], []).append((found[2] == "1", name.rsplit(".", 1)[-1]))
    if not classes:
        return {}
    layers = {stage: int(layer) for stage, layer in _STAGE.findall((root / _STAGE_FILE).read_text())}
    return {stage: max(found, key=lambda c: c[0] == (layers[stage] >= _WIDE_DROP_LAYER))[1] for stage, found in classes.items()}


def walked_tests(changed: list[str], root: Path, client: list[str], texts: Texts) -> dict[str, str]:
    """The simple names of the client tests a change runs by the two rules above, each with why."""
    found: dict[str, str] = {}
    for path in filter(_GAME_CLASS.match, changed):
        old, new = texts(path)
        if _same_code(old, new):
            continue
        if _CONTAINER.search(new or old or ""):
            found[_CONTAINER_TEST] = "a container screen or its menu changed"
        if path in _POD_OVER_HOLE:
            found |= {name: "how a pod moves over a hole changed" for name in later_starts(root, client).values()}
    return found


class BaseUnreadable(Exception):
    """The base's copy of a path could not be read (a fetch that failed, a bad base): not the same as a path absent at the base."""


def working_tree_texts(root: Path, base: str | None, changed: Sequence[str] = ()) -> Texts:
    """(the file at `base`, the file in the tree), each None when absent; without a base the old side is always None. A path whose base
    copy cannot be read raises BaseUnreadable: read as absent, a changed init file would pass for a new one and skip its fall-backs. CI's
    checkout is blobless, so the base's copies of the changed paths are fetched first, in one batch (a diff fetches what it compares);
    a failed batch is only slower, as each read fetches its own copy and fails loudly if it cannot."""
    if base is not None and changed:
        subprocess.run(["git", "-C", str(root), "diff", "--numstat", base, "--", *changed], capture_output=True)

    def git(*args: str) -> subprocess.CompletedProcess[str]:
        return subprocess.run(["git", "-C", str(root), *args], capture_output=True, text=True)

    def texts(path: str) -> tuple[str | None, str | None]:
        new = (root / path).read_text() if (root / path).is_file() else None
        if base is None:
            return None, new
        listed = git("ls-tree", "--name-only", base, "--", path)  # lists the tree only: no blob is fetched
        if listed.returncode != 0:
            raise BaseUnreadable(f"{base}: {listed.stderr.strip()}")
        if not listed.stdout.strip():
            return None, new
        shown = git("show", f"{base}:{path}")
        if shown.returncode != 0:
            raise BaseUnreadable(f"{base}:{path}: {shown.stderr.strip()}")
        return shown.stdout, new

    return texts


class Selection:
    """What a change selects: seeds for the graph (a file and the member names it passes on, WHOLE for all of it), and suites it runs
    whole."""

    def __init__(self) -> None:
        self.seeds: dict[str, frozenset[str] | None] = {}
        self.full: set[str] = set()
        self.extra_tests: set[str] = set()
        self.tests_only: set[str] = set()
        self.seeds_changed: set[str] = set()
        self.reasons: list[str] = []
        self.by_file: dict[str, "Selection"] = {}
        self.by_asset: dict[str, "Selection"] = {}

    def seed(self, path: str, names: frozenset[str] | None) -> None:
        held = self.seeds.get(path, frozenset())
        self.seeds[path] = reach.WHOLE if names is reach.WHOLE or held is reach.WHOLE else held | names  # type: ignore[operator]

    def widen(self, suites: set[str], reason: str) -> None:
        self.full |= suites
        self.reasons.append(reason)

    def merge(self, other: "Selection") -> None:
        for path, names in other.seeds.items():
            self.seed(path, names)
        self.full |= other.full
        self.extra_tests |= other.extra_tests
        self.tests_only |= other.tests_only
        self.seeds_changed |= other.seeds_changed
        self.reasons += other.reasons


def _select_java(graph: reach.Graph, java: set[str], texts: Texts, out: Selection, base_known: bool) -> None:
    """Each changed file is selected on its own, so that one whose change reaches no test is seen beside others that reach many."""
    for path in sorted(java):
        one = Selection()
        _select_file(graph, path, texts, one, base_known)
        out.merge(one)
        out.by_file[path] = one


def _select_file(graph: reach.Graph, path: str, texts: Texts, out: Selection, base_known: bool) -> None:
    """A changed file passes on the members its change touched. Init or registration code, which no test reaches, passes on what its
    changed lines name (a newly registered handler, whole); if that reaches no test, the tests of its package run; if there are none,
    its side's suites run whole."""
    if path not in graph.sources:
        for referrer, names in graph.referrers_of_name(Path(path).stem).items():
            out.seed(referrer, names)
        return
    old, new = texts(path)
    out.seed(path, graph.seed_names(path, old, new))
    out.seeds_changed.add(path)
    # A new file is tested by what the PR changes beside it, and its lines name what it uses, not what it registers. Without a
    # base, every line counts as changed.
    # A test helper a test mixin names is wired, but it is no init code: only game code registers with the game.
    if base_known and old is None or path.startswith("src/gametest/") or not graph.is_wiring(path):
        return
    targets = graph.changed_line_targets(path, old, new)
    added = {line.strip() for line in (new or "").splitlines()} - {line.strip() for line in (old or "").splitlines()} - {""}
    if base_known and not targets and not added:  # it only stops registering what the PR deleted, whose users are seeds already
        return
    hubs = {t for t in targets if t in graph.hubs}
    if graph.reach(targets, tests_only=hubs) & graph.leaves:
        for target, names in targets.items():
            out.seed(target, names)
        out.tests_only |= hubs
    elif tests := graph.package_tests(path):
        out.extra_tests |= tests
    else:
        side = {"client"} if path.startswith("src/client/") else {"server", "client"}
        out.widen(side, f"{Path(path).name}: init or registry code that reaches no test, in a package no test names")


def _same_code(old: str | None, new: str | None) -> bool:
    """True when only comments and layout differ."""
    if old is None or new is None:
        return False
    return re.findall(r"\w+|[^\w\s]", reach.member_code(old)) == re.findall(r"\w+|[^\w\s]", reach.member_code(new))


def _suite_of(test: str, client_leaves: frozenset[str]) -> str:
    return "client" if test in client_leaves else "server"


def _silent(
    graph: reach.Graph, texts: Texts, out: Selection, client_leaves: frozenset[str], log: Callable[[str], None]
) -> list[tuple[str, set[str]]]:
    """The changed Java files whose own change reaches no test (#2332), each with the suites that lack one. The balance classes, which
    every game change runs, do not count: they say nothing about the file. A hub is judged suite by suite, because the graph stops
    following it, so one test that shares a lang key with it says nothing about the other suite; a hub under src/client that reaches a test
    is not asked for a server one."""
    found = []
    for path, one in sorted(out.by_file.items()):
        name = Path(path).name
        if path in graph.leaves or one.full or one.extra_tests:
            continue
        reached = {
            _suite_of(t, client_leaves)
            for t in graph.reach(one.seeds, tests_only=one.tests_only - one.seeds_changed) & graph.leaves
            if not (_BALANCE.match(path) and Path(t).stem in _BALANCE_TESTS)
        }
        if reached and path not in graph.hubs:
            continue
        suites = {"server", "client"} - reached
        if reached and path.startswith("src/client/"):
            suites -= {"server"}
        if not suites:
            continue
        if path.startswith("src/gametest/") and "/evidence/" in path:
            log(f"{name}: evidence code, which no GameTest runs")
        elif path in graph.sources and _same_code(*texts(path)):
            log(f"{name}: only comments or layout changed, so no test")
        elif path.startswith("src/gametest/") and not graph.referred_by.get(path):
            out.reasons.append(f"{name}: its change reaches no test: nothing refers to it")
        else:
            found.append((path, suites))
    return found


def _unseen_assets(graph: reach.Graph, out: Selection, client_leaves: frozenset[str]) -> list[tuple[str, list[str]]]:
    """The changed assets whose naming files reach no client test (#2376), each with the client tests of their packages, the files taking
    turns, best first."""
    found = []
    for relative, one in sorted(out.by_asset.items()):
        if graph.reach(one.seeds) & client_leaves:
            continue
        ranked = [graph.nearby_tests(p, client_leaves) for p in sorted(one.seeds)]
        turns = (t for group in itertools.zip_longest(*ranked) for t in group if t is not None)
        found.append((relative, list(dict.fromkeys(turns))))
    return found


def _seed_literals(graph: reach.Graph, naming: dict[str, set[str]], out: Selection) -> None:
    for path, literals in naming.items():
        out.seed(path, graph.literal_names(path, literals))


def _select_lang(graph: reach.Graph, root: Path, paths: list[str], texts: Texts, out: Selection) -> None:
    before: dict[str, str] = {}
    after: dict[str, str] = {}
    for path in paths:
        old, new = texts(path)
        keys = reach.changed_keys(old, new)
        if keys is None:
            out.widen({"server", "client"}, f"{path}: not a JSON object on both sides")
            return
        before.update(json.loads(old) if old is not None else {})
        after.update(json.loads(new) if new is not None else {})
        present = set(json.loads(new)) if new is not None else set()
        for key in sorted(keys):
            naming = graph.files_naming(reach.names_lang_key(key))
            # A removed key no code names any more affects nothing; an added or changed one that no code names may be read from data.
            if not naming and key in present:
                out.widen({"server", "client"}, f"lang key {key}: no Java file names it")
                return
            _seed_literals(graph, naming, out)
    if paths:
        out.extra_tests |= {p for p in graph.sources if p.startswith("src/gametest/") and _READS_LANGUAGE.search((root / p).read_text())}
    # Every old part, not only those no value has: a value with a sentence added still holds the old one, and an equality check fails.
    tests = ((p, s.text) for p, s in graph.sources.items() if p.startswith("src/gametest/"))
    for repeat in lang_repeats.repeats(tests, lang_repeats.reworded(before, after)):
        _seed_literals(graph, {repeat.path: set(repeat.raws)}, out)


def _select_assets(graph: reach.Graph, paths: list[str], texts: Texts, out: Selection) -> None:
    for path in paths:
        relative = _ASSETS.match(path)[2]  # type: ignore[index]
        # What is judged on its own: the asset, and each changed event of sounds.json, so that one event a client test sees hides no other.
        units: dict[str, list[Callable[[str], bool]]] | None  # None when sounds.json or its events cannot be read
        if relative == "sounds.json":
            events = reach.changed_keys(*texts(path))
            units = None if events is None else {f"{relative} event {e}": [reach.names_sound_event(e)] for e in sorted(events)}
        elif relative.startswith("sounds/") and relative.endswith(".ogg"):
            old, new = texts(path[: path.index("/sounds/")] + "/sounds.json")
            events = reach.sound_events_of(new or old, relative[len("sounds/") : -len(".ogg")])
            units = {relative: [reach.names_sound_event(e) for e in sorted(events)]} if events else None
        else:
            units = {relative: [reach.names_asset(relative)]}
        naming = {label: [graph.files_naming(m) for m in matchers] for label, matchers in (units or {}).items()}
        if units is None or not all(all(found) for found in naming.values()):
            out.widen({"client"}, f"{relative}: no Java file names it")
            continue
        for label, found in naming.items():
            one = Selection()
            for files in found:
                _seed_literals(graph, files, one)
            out.merge(one)
            out.by_asset[label] = one


def _select(graph: reach.Graph, root: Path, changed: list[str], texts: Texts, out: Selection, base_known: bool) -> None:
    _select_java(graph, {p for p in changed if _JAVA.match(p) and not _PACKAGE_INFO.search(p)}, texts, out, base_known)
    _select_lang(graph, root, [p for p in changed if _LANG.match(p)], texts, out)
    _select_assets(graph, [p for p in changed if _ASSETS.match(p)], texts, out)


def _fill(chosen: list[str], ranked: list[list[str]], fits: Callable[[list[str], list[str]], bool]) -> tuple[list[str], list[str]]:
    """What to add to `chosen` for the silent files, each with its tests best first: every file's best, whatever it weighs, then more in
    turns while `fits(added, chosen + added)`. Also the tests left out, best first."""
    added: list[str] = []
    left: dict[str, None] = {}
    for turn in range(max(map(len, ranked), default=0)):
        for tests in ranked:
            if turn >= len(tests) or (name := tests[turn]) in chosen or name in added:
                continue
            if turn == 0 or fits(added + [name], chosen + added + [name]):
                added.append(name)
                left.pop(name, None)
            else:
                left[name] = None
    return added, list(left)


def plan(
    changed: list[str],
    head_ref: str,
    labels: set[str],
    server_shards: int,
    client_shards: int,
    root: Path = REPO,
    texts: Texts | None = None,
    log: Callable[[str], None] = lambda _line: None,
    read_weights: Callable[[Path], dict[str, int]] = shards.parse_weights,
) -> dict[str, str]:
    """The output lines for a pull request with these changed paths. `texts` gives a path's (old, new) contents; None reads the tree
    with no old side, which reads every changed file whole. `log` gets a line for each selected class and why. A push is planned with
    every measured line; a test that bounds the plan of the real tree passes ci_shards.settled_weights."""
    base_known = texts is not None
    texts = texts or working_tree_texts(root, None)
    server, client, environments = scanned(root)
    client = [c for c in client if not c.endswith("Scenario")]
    suites = {
        "server": (server, read_weights(root / shards.SERVER.weights_file), shards.DEFAULT_SERVER_WEIGHT, server_shards),
        "client": (client, read_weights(root / shards.CLIENT.weights_file), shards.DEFAULT_CLIENT_WEIGHT, client_shards),
    }
    budget = shards.budgets(root)
    everything = (
        "a batch PR" if head_ref.startswith("batch/")
        else "the full-ci label" if "full-ci" in labels
        else next((p for p in changed if any(rx.match(p) for rx in _EVERYTHING)), None)
        or next((p for p in changed if _SRC.match(p) and not _JAVA.match(p) and not _ASSETS.match(p) and not _LANG.match(p)), None)
        or next(filter(test_entrypoints(root).__contains__, changed), None)
    )
    build_needed = bool(everything) or needs_gradle(changed)
    assets = [p for p in changed if _ASSETS.match(p)]
    selection = Selection()
    silent: list[tuple[list[str], set[str]]] = []
    if not everything:
        for path in changed:
            if _JAVA.match(path) and _PACKAGE_INFO.search(path):
                log(f"{path}: a package-info.java holds only annotations and Javadoc, so no test")
        graph = reach.graph(root, test_paths(server, client))
        try:
            _select(graph, root, changed, texts, selection, base_known)
        except BaseUnreadable as error:
            # Every changed file read whole, as with no base: a wider run, never a narrower one.
            log(f"the base cannot be read ({error}); reading every changed file whole")
            selection = Selection()
            texts = working_tree_texts(root, None)
            _select(graph, root, changed, texts, selection, base_known=False)
        client_leaves = test_paths([], client)
        for path, lacking in _silent(graph, texts, selection, client_leaves, log):
            nearby = [t for t in graph.nearby_tests(path) if _suite_of(t, client_leaves) in lacking]
            kind = "" if len(lacking) == 2 else f"{next(iter(lacking))} "
            if nearby:
                silent.append(([Path(t).stem for t in nearby], lacking))
                reason = f"its change reaches no {kind}test, so it runs tests of its package that name it most ({len(nearby)} to choose from)"
            elif kind:
                continue
            else:
                reason = "its change reaches no test, and no test refers to its packages"
            selection.reasons.append(f"{Path(path).name}: {reason}")
            log(f"{Path(path).name}: {reason}")
        for relative, tests in _unseen_assets(graph, selection, client_leaves):
            named = ", ".join(sorted(Path(p).stem for p in selection.by_asset[relative].seeds))
            reason = f"the files that name it ({named}) reach no client test"
            if tests:
                silent.append(([Path(t).stem for t in tests], {"client"}))
                reason += f", so it runs tests of their packages ({len(tests)} to choose from)"
                selection.reasons.append(f"{relative}: {reason}")
            else:
                selection.widen({"client"}, f"{relative}: {reason}, and no client test refers to their packages")
            log(f"{relative}: {reason}")
        via: dict[str, str] = {}
        reached = graph.reach(selection.seeds, via, tests_only=selection.tests_only - selection.seeds_changed) | selection.extra_tests
        same_name = same_name_tests(changed, root, texts)
        walked = walked_tests(changed, root, client, texts)
        for path in sorted(reached & graph.leaves):
            chain = [path]
            while chain[-1] in via and len(chain) < 8:
                chain.append(via[chain[-1]])
            why = (
                "" if len(chain) > 1
                else " (changed, or names a changed key or asset)" if path in selection.seeds
                else " (reads the language, or its package's init code changed)"
            )
            log(" <- ".join(Path(p).stem for p in chain) + why)
    else:
        reached, same_name, walked = set(), frozenset(), {}
    reached_names = {Path(p).stem for p in reached}
    if not everything and any(_BALANCE.match(p) and not _PACKAGE_INFO.search(p) for p in changed):
        reached_names.update(_BALANCE_TESTS)
        log(f"{', '.join(_BALANCE_TESTS)} (the game or a balance file changed)")
    if _SURVEY in changed or any(_places_rock_or_ore(p, root) for p in changed):
        reached_names.add(_SURVEY_TEST)

    def mentions_assets(class_name: str) -> bool:
        return "assets" in (root / "src/gametest/java" / (class_name.replace(".", "/") + ".java")).read_text()

    out = {}
    for suite, (classes, weights, default, full_count) in suites.items():
        simple = {c.rsplit(".", 1)[-1]: c for c in classes}
        whole = everything or suite in selection.full
        chosen = [] if whole else sorted(n for n in simple if n in reached_names or (assets and suite == "server" and mentions_assets(simple[n])))
        limit = budget[f"{suite}-shard-seconds"]

        def fits(names: list[str], count: int) -> bool:
            units = [[simple[n]] for n in names] if suite == "client" else shards.campaign_units([simple[n] for n in names], environments)
            max_unit = limit if suite == "server" else float("inf")
            return max(shards.loads(shards.shards(units, count, weights, default, max_unit), weights, default)) <= limit

        if not whole and silent:
            own, wave = int(budget[f"fallback-{suite}-shards"]), int(budget[f"{suite}-wave-shards"])
            added, left = _fill(chosen, [[n for n in ranked if n in simple] for ranked, lacking in silent if suite in lacking],
                                lambda extra, all_: fits(extra, own) and fits(all_, wave))
            if left:
                log(f"{suite}: {len(left)} tests left out by the fall-back cap: {', '.join(left)}")
            if added:
                log(f"{', '.join(added)} (for a change that reaches no test)")
                chosen = sorted(chosen + added)
        # After the fall-back, so that these take no room from it: the selection only grows.
        if not whole and (twins := sorted(same_name & simple.keys())):
            log(f"{', '.join(twins)} (same name as a changed class)")
            chosen = sorted(set(chosen) | set(twins))
        if not whole and (named := sorted(walked.keys() & simple.keys())):
            for why in sorted({walked[n] for n in named}):
                log(f"{', '.join(n for n in named if walked[n] == why)} ({why})")
            chosen = sorted(set(chosen) | set(named))
        weight = sum(shards.weight_of(simple[n], weights, default) for n in chosen)
        total = sum(shards.weight_of(c, weights, default) for c in classes)
        if whole or weight >= FULL_FRACTION * total:
            out.update({f"{suite}-full": "true", f"{suite}-classes": "", f"{suite}-count": str(full_count)})
            out[f"{suite}-matrix"] = json.dumps(list(range(1, full_count + 1)))
            continue
        count = next((k for k in range(1, len(chosen) + 1) if k == len(chosen) or fits(chosen, k)), 0)
        count = min(count, full_count)
        out.update({f"{suite}-full": "false", f"{suite}-classes": ",".join(chosen), f"{suite}-count": str(count)})
        out[f"{suite}-matrix"] = json.dumps(list(range(1, count + 1)))
    game_java = any(_COMPILED_JAVA.match(p) for p in changed)
    out["game-java"] = "true" if game_java else "false"
    out["client-compile"] = "true" if out["client-full"] == "true" or game_java else "false"
    out["build-needed"] = "true" if build_needed else "false"
    out["why-full"] = f"{everything}: can reach every test" if everything else "; ".join(sorted(set(selection.reasons)))
    return out


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--head-ref", required=True)
    parser.add_argument("--labels", default="")
    parser.add_argument("--server-shards", type=int, required=True)
    parser.add_argument("--client-shards", type=int, required=True)
    parser.add_argument("--base", default=None, help="the commit the PR left its base branch at")
    args = parser.parse_args(argv[1:])
    changed = [line.strip() for line in sys.stdin if line.strip()]
    labels = {x for x in args.labels.split(",") if x}
    texts = working_tree_texts(REPO, args.base, changed) if args.base else None

    def log(line: str) -> None:
        print(f"selected: {line}", file=sys.stderr)

    result = plan(changed, args.head_ref, labels, args.server_shards, args.client_shards, texts=texts, log=log)
    for key in sorted(result):
        print(f"{key}={result[key]}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
