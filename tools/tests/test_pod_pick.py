"""Fails on test or evidence code that takes "the first pod" of a list of pods from a level (#1501).

The town holds a derelict Mole, the road worn ones, the deep wrecks, so the first pod a level lists need not be the test's
own (#1404, #1417). Read over `src/gametest/java`. A text scan like `test_money_args.py`, so it needs no JDK.

A list of pods from a level is the result of `getEntities(<pod type>, ...)` (`PodRegistry.POD` and its siblings,
`PodRegistry.typeOf(...)`, or an `EntityTypeTest` of `PodEntity.class`) or `getEntitiesOfClass(PodEntity.class, ...)`; also a
variable assigned or `addAll`ed such a result, and a call of a method that returns one. One is taken unseen by
`getFirst()`, `getLast()`, `get(0)`, `iterator().next()`, or `findFirst()`/`findAny()` on its stream, whatever filter
stands between: a filter by type, chassis or tag is not an identity.

It passes a variable whose size was just asserted to be one, by the statement before: `if (pods.size() != 1) { ... }`
ending in `throw`, `return`, `continue` or `break`, or `expect(...)`/`require(...)` with `pods.size() == 1`. Any other site
takes `// first-pod-ok: <reason>` on its statement or the comment lines above it.

What it cannot see: a list from `getEntities` with a null or plain-`Entity` type narrowed by `instanceof`, from
`getAllEntities`, or of a type held in a variable; `GameTestHelper.findOneEntity`; one filled through `getEntities`'
output-list argument; an alias of a list, a stream kept in a local, or an assignment in an inner block used outside it;
one that leaves a lambda's block, passes through a parameter, a field assigned in another method, a record, a `map` or a
wrapper (`new ArrayList<>(...)`); a query in parentheses; a pick after `reversed()` or `subList()`, by `for` loop, by
`get(n)` or `get(i)`, by method reference, `toArray`, `min` or `max`; `removeFirst`, `reduce`, `mapMulti`, an iterator
kept in a local, a ternary that yields the list, a helper called through `this.`. A helper of another file is seen when
called as `Class.name(...)` or by static import.

It is a test, not a Gradle gate, because it needs no compiler and no configuration time in the build jobs.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import arguments, skip_quoted, strip_comments

ROOT = Path(__file__).resolve().parents[2]

SOURCES = "src/gametest/java"
MARKER = re.compile(r"//\s*first-pod-ok:\s*\S")
QUERY = re.compile(r"(?<![\w$])(getEntities|getEntitiesOfClass)\s*\(")
POD_TYPE = re.compile(r"(PodRegistry\s*\.\s*)?(POD|PROSPECTOR|BADGER|TUG)|PodRegistry\s*\.\s*typeOf\b.*|PodEntity\s*\.\s*class", re.S)
MEMBER = re.compile(r"\s*\.\s*(\w+)\s*\(")
ASSIGNED = re.compile(r"(?<![\w$.])(\w+)\s*=\s*$")
ADDED = re.compile(r"(?<![\w$.])(\w+)\s*\.\s*addAll\s*\(\s*$")
RETURNED = re.compile(r"(?<![\w$.])return\s*$")
FLATTENED = re.compile(r"\.\s*flatMap\s*(\()\s*\w+\s*->\s*$")
METHOD = re.compile(r"(?<![\w$.])(\w+)\s*\($")
NOT_METHODS = {"if", "for", "while", "switch", "catch", "synchronized", "try"}
INTERMEDIATE = {"filter", "map", "flatMap", "sorted", "peek", "distinct", "limit", "skip", "parallel", "sequential", "takeWhile", "dropWhile"}
ADVICE = (
    "takes a pod of a level's list unseen, and it may be the town's derelict Mole, a worn one or a wreck. Look the test's own"
    " pod up by identity: TestEntities.require(level, id, PodEntity.class), TestEntities.vehicle(player, PodEntity.class)"
    " or Hangar.moleOf(server, player). Where no identity exists, put expect(helper, pods.size() == 1, ...) (or"
    " if (pods.size() != 1) throw ...) in the statement just before. A site that is right for a stated reason ends with"
    " '// first-pod-ok: <reason>'."
)


def split(text: str) -> tuple[str, str]:
    """`text` twice over, newlines and offsets kept: with comments and literals blanked, and with all but comments blanked."""
    stripped = strip_comments(text)
    comments = "".join(was if was != now else "\n" if was == "\n" else " " for was, now in zip(text, stripped))
    code = list(stripped)
    index = 0
    while index < len(stripped):
        if stripped[index] not in "\"'":
            index += 1
            continue
        end = skip_quoted(stripped, index)
        code[index:end] = [c if c == "\n" else " " for c in stripped[index:end]]
        index = end
    return "".join(code), comments


class Source:
    """One file's code, with each bracket matched to its partner."""

    def __init__(self, path: Path, text: str):
        self.name = path.stem
        self.path = path
        self.code, self.comments = split(text)
        self.partner: dict[int, int] = {}
        self.blocks: list[tuple[int, int]] = []
        open_at: list[int] = []
        for index, char in enumerate(self.code):
            if char in "([{":
                open_at.append(index)
            elif char in ")]}" and open_at:
                start = open_at.pop()
                self.partner[start] = index
                self.partner[index] = start
                if char == "}":
                    self.blocks.append((start, index))
        self.imports = set(re.findall(r"import\s+static\s+[\w.]*?(\w+)\.(\w+)\s*;", self.code))

    def block_around(self, at: int) -> tuple[int, int]:
        inside = [block for block in self.blocks if block[0] < at <= block[1]]
        return max(inside, default=(0, len(self.code)))

    def method_around(self, at: int) -> str | None:
        """The method `return` at `at` leaves; None inside a lambda's block."""
        for start, end in sorted((b for b in self.blocks if b[0] < at < b[1]), reverse=True):
            head = self.code[:start].rstrip()
            if head.endswith("->"):
                return None
            head = re.sub(r"\bthrows\s+[\w$.,\s]+$", "", head).rstrip()
            if head.endswith(")"):
                match = METHOD.search(self.code, 0, self.partner.get(len(head) - 1, 0) + 1)
                if match and match.group(1) not in NOT_METHODS:
                    return match.group(1)
        return None

    def receiver_start(self, at: int) -> int:
        """Where the expression `a.b(...).c` that ends in the name at `at` begins."""
        start = at
        while True:
            back = self.back(start)
            if back < 0 or self.code[back] != ".":
                return start
            end = self.back(back)
            if end >= 0 and self.code[end] == ")":
                end = self.back(self.partner.get(end, 0))
            if end < 0 or not (self.code[end].isalnum() or self.code[end] in "_$"):
                return start
            while end > 0 and (self.code[end - 1].isalnum() or self.code[end - 1] in "_$"):
                end -= 1
            start = end

    def back(self, at: int) -> int:
        """The index of the last character before `at` that is not a space."""
        at -= 1
        while at >= 0 and self.code[at].isspace():
            at -= 1
        return at

    def statement_start(self, at: int) -> int:
        """The index just past the `;`, `{` or `}` that ends what stands before the statement holding `at`."""
        index = at - 1
        while index >= 0:
            char = self.code[index]
            if char in ")]":
                index = self.partner.get(index, index)
            elif char == "}":
                start = self.partner.get(index, index)
                head = self.code[:start].rstrip()
                if not head.endswith((",", "(", "]", "=")):
                    return index + 1
                index = start
            elif char in ";{":
                return index + 1
            index -= 1
        return 0

    def size_is_one(self, at: int, name: str) -> bool:
        """Whether the statement before the one at `at` leaves only if `name` holds exactly one."""
        end = self.back(self.statement_start(at))
        if end < 0:
            return False
        escaped = re.escape(name)
        if self.code[end] == ";":
            statement = self.code[self.statement_start(end) : end].strip()
            call = re.fullmatch(r"(?:expect|require)\s*\((.*)\)", statement, re.S)
            return bool(call) and any(re.fullmatch(rf"{escaped}\s*\.\s*size\(\)\s*==\s*1", a) for a in arguments(call.group(1)))
        if self.code[end] != "}":
            return False
        start = self.partner.get(end, end)
        close = self.back(start)
        if self.code[close] != ")":
            return False
        opening = self.partner.get(close, 0)
        head = self.code[:opening].rstrip()
        if not re.search(r"(?<![\w$.])if$", head) or head[:-2].rstrip().endswith("else"):
            return False
        if not re.fullmatch(rf"\s*{escaped}\s*\.\s*size\(\)\s*!=\s*1\s*", self.code[opening + 1 : close]):
            return False
        last = self.back(end)
        if self.code[last] != ";":
            return False
        return bool(re.match(r"(throw|return|continue|break)\b", self.code[self.statement_start(last) : last].strip()))

    def marked(self, at: int) -> bool:
        lines = self.comments.split("\n")
        code = self.code.split("\n")
        first = self.statement_start(at)
        while first < at and self.code[first].isspace():
            first += 1
        line = self.code.count("\n", 0, first)
        last = self.code.count("\n", 0, at)
        while line > 0 and not code[line - 1].strip() and lines[line - 1].strip():
            line -= 1
        return any(MARKER.search(lines[i]) for i in range(line, last + 1))


def pick(source: Source, after: int, stream: bool = False) -> tuple[str, int]:
    """What the chain of calls from `after` does with a pod list: ("pick", where), ("list", end) or ("other", end)."""
    while True:
        member = MEMBER.match(source.code, after)
        if not member:
            return "list", after
        name = member.group(1)
        opening = member.end() - 1
        close = source.partner.get(opening, opening)
        argument = source.code[opening + 1 : close].strip()
        at = member.start(1)
        after = close + 1
        if stream:
            if name in ("findFirst", "findAny"):
                return "pick", at
            if name in ("toList", "collect"):
                stream = False
            elif name not in INTERMEDIATE:
                return "other", after
        elif name in ("getFirst", "getLast") or (name == "get" and argument == "0"):
            return "pick", at
        elif name == "iterator" and re.match(r"\s*\.\s*next\s*\(", source.code[after:]):
            return "pick", at
        elif name in ("stream", "parallelStream"):
            stream = True
        else:
            return "other", after


def is_pod_query(source: Source, match: re.Match[str]) -> bool:
    opening = match.end() - 1
    parts = arguments(source.code[opening + 1 : source.partner.get(opening, opening)])
    first = parts[0]
    if match.group(1) == "getEntities" and first.startswith("EntityTypeTest"):
        return bool(re.search(r"\bPodEntity\s*\.\s*class\b", first))
    return bool(POD_TYPE.fullmatch(first))


def scan(source: Source, helpers: set[tuple[str, str]]) -> tuple[set[int], set[tuple[str, str]]]:
    """The unseen picks in `source`, and the methods of it that return a pod list, given the `helpers` known so far."""
    picks: set[int] = set()
    returned: set[tuple[str, str]] = set()
    # (where the expression starts, where its chain of calls starts, the variable it is, whether it is a stream already)
    todo: list[tuple[int, int, str | None, bool]] = []
    seen: set[tuple[str, int, int]] = set()

    for match in QUERY.finditer(source.code):
        if is_pod_query(source, match):
            opening = match.end() - 1
            todo.append((source.receiver_start(match.start()), source.partner.get(opening, opening) + 1, None, False))
    calls = {name: rf"(?<![\w$.]){name}" for owner, name in helpers if owner == source.name or (owner, name) in source.imports}
    calls.update({f"{owner}.{name}": rf"(?<![\w$.]){owner}\s*\.\s*{name}" for owner, name in helpers})
    for pattern in calls.values():
        for match in re.finditer(pattern + r"\s*\(", source.code):
            # A declaration has its return type before the name; a call does not.
            before = source.code[: match.start()].rstrip()
            if before.endswith(">") and not before.endswith("->") or re.search(r"\b(?!return\b)[A-Z]\w*$", before):
                continue
            todo.append((match.start(), source.partner.get(match.end() - 1, match.end() - 1) + 1, None, False))

    while todo:
        start, chain, variable, streaming = todo.pop()
        kind, at = pick(source, chain, streaming)
        if kind == "pick":
            if not (variable and source.size_is_one(at, variable)) and not source.marked(at):
                picks.add(at)
            continue
        if kind != "list":
            continue
        head = source.code[source.statement_start(start) : start]
        # A stream that flattens pod lists is a stream of pods: go on after the `flatMap`.
        flattened = FLATTENED.search(source.code, max(0, start - 80), start)
        if flattened:
            outer = source.receiver_start(flattened.start() + source.code[flattened.start() :].index("flatMap"))
            todo.append((outer, source.partner.get(flattened.start(1), start) + 1, None, True))
            continue
        assigned = ASSIGNED.search(head)
        added = ADDED.search(head)
        name = assigned.group(1) if assigned else added.group(1) if added else None
        if name:
            declared = start
            if added:
                earlier = list(re.finditer(rf"(?<![\w$.]){name}\s*=", source.code[:start]))
                declared = earlier[-1].start() if earlier else start
            block_end = source.block_around(declared)[1]
            if (name, start, block_end) not in seen:
                seen.add((name, start, block_end))
                for use in re.finditer(rf"(?<![\w$.]){name}(?![\w$])(?=\s*\.)", source.code[at:block_end]):
                    todo.append((at + use.start(), at + use.end(), name, False))
                # A helper may end in the bare local, which no chain of calls follows.
                for bare in re.finditer(rf"(?<![\w$.])return\s+{name}\s*;", source.code[at:block_end]):
                    method = source.method_around(at + bare.start())
                    if method:
                        returned.add((source.name, method))
        elif RETURNED.search(head):
            method = source.method_around(start)
            if method:
                returned.add((source.name, method))
    return picks, returned


def problems(root: Path) -> list[str]:
    """`file:line message` for each unseen pick under `root`'s `src/gametest/java`."""
    sources = [Source(path, path.read_text(encoding="utf-8")) for path in sorted((root / SOURCES).rglob("*.java"))]
    helpers: set[tuple[str, str]] = set()
    while True:
        results = [(source, *scan(source, helpers)) for source in sources]
        found = set().union(*(returned for _, _, returned in results))
        if found <= helpers:
            break
        helpers |= found
    out = []
    for source, picks, _ in results:
        lines = source.path.read_text(encoding="utf-8").split("\n")
        for number in sorted({source.code.count("\n", 0, at) + 1 for at in picks}):
            out.append(f"{source.path.relative_to(root)}:{number}: {lines[number - 1].strip()}")
    return out


POD_LIST = "level.getEntities(PodRegistry.POD, box, pod -> true)"
# label: statements, the last of which takes the pod. The gate reports that line.
FLAGGED = {
    "getFirst": f"return {POD_LIST}.getFirst();",
    "getLast": f"return {POD_LIST}.getLast();",
    "get(0)": f"return {POD_LIST}.get(0);",
    "iterator().next()": f"return {POD_LIST}.iterator().next();",
    "stream().findFirst()": f"return {POD_LIST}.stream().findFirst().orElseThrow();",
    "stream().findAny()": f"return {POD_LIST}.stream().findAny().orElseThrow();",
    "a filtered stream": f"return {POD_LIST}.stream().filter(pod -> pod.getType() == PodRegistry.TUG).findFirst();",
    "stream().toList().getFirst()": f"return {POD_LIST}.stream().toList().getFirst();",
    "a wrapped chain": "return level.getEntitiesOfClass(\n                PodEntity.class, player.getBoundingBox().inflate(8))\n        .getFirst();",
    "getEntitiesOfClass": "return level.getEntitiesOfClass(PodEntity.class, box).getFirst();",
    "another pod type": "return level.getEntities(PodRegistry.TUG, box, pod -> true).getFirst();",
    "a pod type of a chassis": "return level.getEntities(PodRegistry.typeOf(chassis), box, pod -> true).getFirst();",
    "a flatMap": "return sites.stream().flatMap(site -> level.getEntitiesOfClass(PodEntity.class, site).stream()).findFirst();",
    "a flatMap's list": "var pods = sites.stream()\n                .flatMap(site -> level.getEntitiesOfClass(PodEntity.class, site).stream())\n                .toList();\n        return pods.getFirst();",
    "an EntityTypeTest": "return level.getEntities(EntityTypeTest.forClass(PodEntity.class), pod -> true).getFirst();",
    "a local": "List<PodEntity> pods = level.getEntitiesOfClass(PodEntity.class, box);\n        return pods.getFirst();",
    "a var": "var pods = level.getEntitiesOfClass(PodEntity.class, box);\n        return pods.get(0);",
    "a local of a local": f"var all = {POD_LIST};\n        var tugs = all.stream().filter(pod -> true).toList();\n        return tugs.getFirst();",
    "a local's stream": f"var pods = {POD_LIST};\n        return pods.stream().findAny();",
    "addAll": f"List<PodEntity> pods = new ArrayList<>();\n        for (var box : boxes) {{\n            pods.addAll({POD_LIST});\n        }}\n        return pods.getFirst();",
    "a size of two": f"var pods = {POD_LIST};\n        expect(helper, pods.size() == 2, \"two\");\n        return pods.getFirst();",
    "a size asserted earlier": f"var pods = {POD_LIST};\n        expect(helper, pods.size() == 1, \"one\");\n        pods.add(other);\n        return pods.getFirst();",
    "a size check that does not leave": f"var pods = {POD_LIST};\n        if (pods.size() != 1) {{\n            LOGGER.warn(\"not one\");\n        }}\n        return pods.getFirst();",
    "only an emptiness check": f"var pods = {POD_LIST};\n        if (pods.isEmpty()) {{\n            return null;\n        }}\n        return pods.getFirst();",
    "an else if": f"var pods = {POD_LIST};\n        if (late) {{\n            wait();\n        }} else if (pods.size() != 1) {{\n            return null;\n        }}\n        return pods.getFirst();",
    "another list's size": f"var pods = {POD_LIST};\n        require(others.size() == 1, \"one\");\n        return pods.getFirst();",
    "an entity-query marker": f"// entity-query: the bay is round the player\n        return {POD_LIST}.getFirst();",
    "a marker without a reason": f"// first-pod-ok:\n        return {POD_LIST}.getFirst();",
    "a marker in a string": f"String note = \"// first-pod-ok: no\"; return {POD_LIST}.getFirst();",
    "a marker on the statement before": f"int gap = 0; // first-pod-ok: not this line\n        return {POD_LIST}.getFirst();",
}
ALLOWED = {
    "the whole list": f"return {POD_LIST}.size();",
    "a stream that takes none": f"return {POD_LIST}.stream().anyMatch(Wrecks::isWreck);",
    "a count": f"return {POD_LIST}.stream().count();",
    "a later element": f"return {POD_LIST}.get(1);",
    "a pick inside the query's arguments": "return level.getEntitiesOfClass(PodEntity.class, players.getFirst().getBoundingBox());",
    "another entity": "return level.getEntitiesOfClass(ItemEntity.class, box).getFirst();",
    "another list": "return server.getPlayerList().getPlayers().getFirst();",
    "a pod list the test built": "List<PodEntity> spawned = new ArrayList<>();\n        return spawned.getFirst();",
    "a name out of its block": f"if (early) {{\n            var pods = {POD_LIST};\n        }}\n        return pods.getFirst();",
    "a mention": "// level.getEntities(PodRegistry.POD, box, p).getFirst()\n        return \"getEntitiesOfClass(PodEntity.class, box).getFirst()\";",
    "size checked and thrown": f"var pods = {POD_LIST};\n        if (pods.size() != 1) {{\n            throw failure(helper, \"one\");\n        }}\n        return pods.getFirst();",
    "size checked and returned": f"var pods = {POD_LIST};\n        if (pods.size() != 1) {{\n            unmet.add(\"one\");\n            return;\n        }}\n        var pod = pods.getFirst();",
    "size required": f"var pods = {POD_LIST};\n        require(pods.size() == 1, \"one\");\n        return pods.getFirst();",
    "size checked and continued": f"for (var box : boxes) {{\n            var pods = {POD_LIST};\n            if (pods.size() != 1) {{\n                continue;\n            }}\n            pods.getFirst().discard();\n        }}",
    "size checked and broken": f"for (var box : boxes) {{\n            var pods = {POD_LIST};\n            if (pods.size() != 1) {{\n                break;\n            }}\n            pods.getFirst().discard();\n        }}",
    "size expected": f"var pods = {POD_LIST};\n        expect(helper, pods.size() == 1, \"one, %s\", pods.size());\n        return pods.getFirst();",
    "a marker above": f"// first-pod-ok: the level is this test's alone\n        return {POD_LIST}.getFirst();",
    "a marker on the line": f"return {POD_LIST}.getFirst(); // first-pod-ok: the level is this test's alone",
}
HELPER = """
class Helpers {
    static List<PodEntity> podsHere(ServerLevel level) {
        return level.getEntitiesOfClass(PodEntity.class, BOX);
    }

    static List<PodEntity> newPods(ServerLevel level) {
        return podsHere(level).stream().filter(pod -> fresh(pod)).toList();
    }
}
"""


def tree(files: dict[str, str]) -> list[str]:
    with tempfile.TemporaryDirectory() as temp:
        folder = Path(temp) / SOURCES
        folder.mkdir(parents=True)
        for name, text in files.items():
            (folder / name).write_text(text, encoding="utf-8")
        return problems(Path(temp))


def method(statements: str) -> str:
    return f"class Picks {{\n    Object pick() {{\n        {statements}\n    }}\n}}\n"


class PodPickTest(unittest.TestCase):
    def test_no_test_takes_a_pod_unseen(self):
        found = problems(ROOT)
        self.assertEqual([], found, f"This {ADVICE}\n  " + "\n  ".join(found))

    def test_an_unseen_pick_is_named_by_file_and_line(self):
        for label, statements in FLAGGED.items():
            with self.subTest(label):
                line = 3 + statements.count("\n")
                found = tree({"Picks.java": method(statements)})
                self.assertEqual(1, len(found), found)
                self.assertTrue(found[0].startswith(f"{SOURCES}/Picks.java:{line}: "), found)

    def test_other_picks_pass(self):
        for label, statements in ALLOWED.items():
            with self.subTest(label):
                self.assertEqual([], tree({"Picks.java": method(statements)}))

    def test_a_helper_that_returns_a_level_list_counts_as_one(self):
        uses = {
            "same file": {"Picks.java": method(f"return mine(level).getFirst();\n    }}\n    List<PodEntity> mine(ServerLevel level) {{\n        return {POD_LIST};")},
            "by class": {"Helpers.java": HELPER, "Picks.java": method("return Helpers.podsHere(level).getFirst();")},
            "by static import": {"Helpers.java": HELPER, "Picks.java": "import static a.b.Helpers.newPods;\n" + method("return newPods(level).getFirst();")},
            "a helper that returns its local": {"Picks.java": method(f"return mine().getFirst();\n    }}\n    Object mine() {{\n        var pods = {POD_LIST};\n        return pods;")},
            "a helper that returns what it gathered": {"Picks.java": method(f"return mine().getFirst();\n    }}\n    Object mine() {{\n        var pods = new ArrayList<PodEntity>();\n        for (var box : boxes) {{\n            pods.addAll({POD_LIST});\n        }}\n        return pods;")},
            "through a local": {"Helpers.java": HELPER, "Picks.java": method("var pods = Helpers.newPods(level);\n        return pods.getFirst();")},
        }
        for label, files in uses.items():
            with self.subTest(label):
                found = tree(files)
                self.assertEqual(1, len(found), found)
                self.assertIn("Picks.java:", found[0])

    def test_a_method_of_the_same_name_elsewhere_is_not_that_helper(self):
        self.assertEqual([], tree({"Helpers.java": HELPER, "Picks.java": method("return podsHere(level).getFirst();")}))

    def test_the_advice_names_the_lookups_and_the_marker(self):
        for wanted in (
            "TestEntities.require(level, id, PodEntity.class)",
            "TestEntities.vehicle(player, PodEntity.class)",
            "Hangar.moleOf",
            "pods.size() == 1",
            "// first-pod-ok: <reason>",
        ):
            self.assertIn(wanted, ADVICE)


if __name__ == "__main__":
    unittest.main()
