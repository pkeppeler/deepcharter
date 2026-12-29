"""Neither side cleans up at a disconnect with Fabric's play `DISCONNECT` event (#2434, #2741, ADR 0254).

Each fires on the network thread for some ways out. A client clean-up goes through `ClientDisconnect.onLeave`, which runs
it on the render thread and keeps one that throws from stopping the rest. A server one listens to
`ServerPlayerEvents.LEAVE`, which runs on the server thread. This fails on any mention of either event in `src/main/java`
or `src/client/java`, a static import of it included. It reads code, not comments or literals.

A server stop may run `LEAVE` for no one, so it also fails a field that a file's `LEAVE` handler removes from and its
`SERVER_STOPPED` handler neither `clear()`s nor assigns (#2763): the next world of the same game would meet what was left.
A field of an instance passes too when the handler assigns a static field whose type names the instance's class, which
drops the instance. It follows the file's own methods from each handler, by name; from `SERVER_STOPPED` only a bare name or
one after `this`, a class of the file or a static of such a class, so that another object's `clear()` is not read as this
file's. It does not see state that another file holds, or a field reached through a method's result.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import balanced, skip_quoted

ROOT = Path(__file__).resolve().parents[2]


def event(owner: str) -> re.Pattern[str]:
    """Each way code can name `<owner>.DISCONNECT`."""
    return re.compile(rf"\b{owner}\s*\.\s*DISCONNECT\b|\bimport\s+static\s+[\w.]*\b{owner}\s*\.\s*\*")


CLIENT_EVENT = event("ClientPlayConnectionEvents")
CLIENT_MESSAGE = (
    "register a client clean-up with ClientDisconnect.onLeave(\"<feature>\", ...) (client/leave), which runs it on the"
    " render thread and logs one that throws; ClientPlayConnectionEvents.DISCONNECT fires on the network thread"
)
SERVER_EVENT = event("ServerPlayConnectionEvents")
SERVER_MESSAGE = (
    "clean up a leaving player with ServerPlayerEvents.LEAVE, which runs on the server thread;"
    " ServerPlayConnectionEvents.DISCONNECT fires on the network thread. A server stop may run LEAVE for no one, so also"
    " clear static state at SERVER_STOPPED"
)


def code_of(text: str) -> str:
    """`text` with every comment and literal blanked, newlines kept, so line numbers still line up."""
    out = list(text)
    index = 0
    while index < len(text):
        if text.startswith("//", index):
            end = text.find("\n", index)
            end = len(text) if end < 0 else end
        elif text.startswith("/*", index):
            end = text.find("*/", index + 2)
            end = len(text) if end < 0 else end + 2
        elif text[index] in "\"'":
            end = skip_quoted(text, index)
        else:
            index += 1
            continue
        for at in range(index, min(end, len(text))):
            if out[at] != "\n":
                out[at] = " "
        index = end
    return "".join(out)


def direct_uses(root: Path, pattern: re.Pattern[str]) -> list[str]:
    """Each use in the mod's code of the event that `pattern` names, as `<path>:<line>`."""
    found: list[str] = []
    for path in sorted([*(root / "src/main/java").rglob("*.java"), *(root / "src/client/java").rglob("*.java")]):
        code = code_of(path.read_text(encoding="utf-8"))
        for match in pattern.finditer(code):
            found.append(f"{path.relative_to(root).as_posix()}:{code.count(chr(10), 0, match.start()) + 1}")
    return found


LEAVE_EVENT = re.compile(r"\bServerPlayerEvents\s*\.\s*LEAVE\s*\.\s*register\s*\(")
STOPPED_EVENT = re.compile(r"\bServerLifecycleEvents\s*\.\s*SERVER_STOPPED\s*\.\s*register\s*\(")
METHOD = re.compile(r"\b(\w+)\s*\((?:[^()]|\([^()]*\))*\)\s*(?:throws\s+[\w.,\s]+)?\{")
CALL = re.compile(r"\b(\w+)\s*(?=\()|::\s*(\w+)")
# A brace, or the declaration of a field or of a `final` local.
BRACE_OR_FIELD = re.compile(
    r"[{}]|^[ \t]*((?:(?:private|protected|public|static|final|volatile)\s+)+)"
    r"(?:@\w+\s+)?([\w.]+(?:\s*<[^;=()]*>)?(?:\s*\[\])?)\s+(\w+)\s*[=;]",
    re.M,
)
CLASS = re.compile(r"(?<![\w.])(?:class|record|enum|interface)\s+([A-Z]\w*)")
# A removal from the field itself or from a map field's views.
REMOVAL = re.compile(r"\b(\w+)(?:\s*\.\s*(?:values|keySet|entrySet)\s*\(\s*\))?\s*\.\s*remove(?:If)?\s*\(")
QUALIFIER = re.compile(r"([\w)\]]+)\s*(?:\.|::)\s*$")
KEYWORDS = frozenset({"if", "for", "while", "switch", "catch", "synchronized"})
STOP_MESSAGE = (
    "clear() or reassign it in this file's ServerLifecycleEvents.SERVER_STOPPED handler too: a server stop may run LEAVE for no one"
)


def reached(
    code: str, event_call: re.Pattern[str], methods: dict[str, list[str]], qualifiers: set[str] | None = None
) -> str:
    """The arguments of each registration `event_call` finds, and the bodies of the file's methods that they reach. With
    `qualifiers`, a name after a `.` or `::` is followed only when one of them stands before it."""
    pending = [code[m.end() : balanced(code, m.end() - 1)] for m in event_call.finditer(code)]
    text: list[str] = []
    seen: set[str] = set()
    while pending:
        part = pending.pop()
        text.append(part)
        for match in CALL.finditer(part):
            name = match[1] or match[2]
            before = QUALIFIER.search(part[: match.start(match.lastindex or 0)])
            if qualifiers is not None and before and before[1] not in qualifiers:
                continue
            if name in methods and name not in seen:
                seen.add(name)
                pending += methods[name]
    return "\n".join(text)


def fields_of(code: str) -> dict[str, tuple[bool, str, str]]:
    """Each field as name: whether it is static, its type and its class. A local variable is not one."""
    bodies = {code.find("{", match.end()): match[1] for match in CLASS.finditer(code)}
    opened: list[int] = []
    fields: dict[str, tuple[bool, str, str]] = {}
    for match in BRACE_OR_FIELD.finditer(code):
        if match[0] == "{":
            opened.append(match.start())
        elif match[0] == "}":
            opened.pop()
        elif opened and opened[-1] in bodies:
            fields[match[3]] = ("static" in match[1].split(), match[2], bodies[opened[-1]])
    return fields


def named(use: str, code: str, qualifiers: set[str]) -> bool:
    """Whether `code` holds `use`, bare or after one of `qualifiers`."""
    pattern = rf"(?:([\w)\]]+)\s*\.\s*)?\b{use}"
    return any(match[1] is None or match[1] in qualifiers for match in re.finditer(pattern, code))


def assigned(name: str, code: str, qualifiers: set[str]) -> bool:
    """Whether `code` assigns the field `name`, bare or after one of `qualifiers`."""
    return named(rf"{name}\s*=(?!=)", code, qualifiers)


def left_at_stop(source: str) -> tuple[set[str], set[str]]:
    """The fields `source`'s `LEAVE` handlers remove from, and of those the ones a server stop leaves."""
    code = code_of(source)
    methods: dict[str, list[str]] = {}
    for match in METHOD.finditer(code):
        if match[1] not in KEYWORDS:
            methods.setdefault(match[1], []).append(code[match.end() : balanced(code, match.end() - 1)])
    fields = fields_of(code)
    own = {"this", *CLASS.findall(code)}
    holders = own | {name for name, (static, _, _) in fields.items() if static}
    removed = {name for name in REMOVAL.findall(reached(code, LEAVE_EVENT, methods)) if name in fields}
    instances = {name for name, (static, kind, _) in fields.items() if static and kind in own - {"this"}}
    stop = reached(code, STOPPED_EVENT, methods, own | instances)

    def cleared(name: str) -> bool:
        static, _, owner = fields[name]
        qualifiers = own if static else holders
        if named(rf"{name}\s*\.\s*clear\s*\(", stop, qualifiers) or assigned(name, stop, qualifiers):
            return True
        return not static and any(
            held and re.search(rf"\b{owner}\b", kind) and assigned(holder, stop, own)
            for holder, (held, kind, _) in fields.items()
        )

    return removed, {name for name in removed if not cleared(name)}


class DisconnectDoorsTest(unittest.TestCase):
    def test_client_code_cleans_up_only_through_the_door(self) -> None:
        self.assertEqual(direct_uses(ROOT, CLIENT_EVENT), [], CLIENT_MESSAGE)

    def test_server_code_cleans_up_only_at_the_leave(self) -> None:
        self.assertEqual(direct_uses(ROOT, SERVER_EVENT), [], SERVER_MESSAGE)

    def test_what_a_leave_removes_a_server_stop_clears(self) -> None:
        checked: list[str] = []
        found: list[str] = []
        for path in sorted((ROOT / "src/main/java").rglob("*.java")):
            removed, left = left_at_stop(path.read_text(encoding="utf-8"))
            checked += [f"{path.stem}.{name}" for name in removed]
            found += [f"{path.relative_to(ROOT).as_posix()}: {name}" for name in sorted(left)]
        self.assertEqual(found, [], STOP_MESSAGE)
        # A lambda's own, a static method's and an instance's behind an accessor: the three ways the tree writes a leave.
        self.assertLessEqual(
            {"BandCrossing.SEEN", "HymnMoments.PLAYING", "ExploredMaps.viewers"},
            set(checked),
            "the gate no longer checks a field it should; if one of these fields was renamed, update its name here",
        )

    def test_a_field_a_stop_leaves_is_found_however_the_leave_is_written(self) -> None:
        def mod(leave: str, stop: str, more: str = "") -> str:
            return (
                "class A {\n    private static final Map<UUID, Long> SEEN = new HashMap<>();\n"
                f"    static void init() {{\n        ServerPlayerEvents.LEAVE.register({leave});\n"
                f"        ServerLifecycleEvents.SERVER_STOPPED.register({stop});\n    }}\n{more}}}\n"
            )

        lambda_ = "player -> SEEN.remove(player.getUUID())"
        clears = "server -> SEEN.clear()"
        helper = "    private static void forget(ServerPlayer player) {\n        SEEN.remove(player.getUUID());\n    }\n"
        stopped = "    private static void stopped() {\n        SEEN.clear();\n    }\n"
        own_clear = stopped.replace("stopped()", "clear()")
        reset = stopped.replace("stopped()", "reset()")
        cases = {
            "cleared": (mod(lambda_, clears), set()),
            "no stop": (mod(lambda_, clears).replace("SERVER_STOPPED", "SERVER_STARTING"), {"SEEN"}),
            "stop clears another": (mod(lambda_, "server -> OTHER.clear()"), {"SEEN"}),
            "a comment clears": (mod(lambda_, "server -> {} // SEEN.clear()"), {"SEEN"}),
            "a method reference": (mod("A::forget", "server -> {}", helper), {"SEEN"}),
            "a call, cleared in a method": (mod("p -> forget(p)", "server -> stopped()", helper + stopped), set()),
            "removeIf": (mod("p -> SEEN.removeIf(k -> true)", "server -> {}"), {"SEEN"}),
            "values": (mod("p -> SEEN.values().removeIf(v -> true)", "server -> {}"), {"SEEN"}),
            "keySet": (mod("p -> SEEN.keySet().remove(p.getUUID())", "server -> {}"), {"SEEN"}),
            "entrySet": (mod("p -> SEEN.entrySet().removeIf(e -> true)", "server -> {}"), {"SEEN"}),
            "stop sets it to null": (mod(lambda_, "server -> SEEN = null"), set()),
            "stop reassigns it": (mod(lambda_, "server -> A.SEEN = new HashMap<>()"), set()),
            "stop compares it": (mod(lambda_, "server -> log(SEEN == null)"), {"SEEN"}),
            "stop assigns another object's": (mod(lambda_, "server -> other.SEEN = null"), {"SEEN"}),
            "another's clear is not the file's": (mod(lambda_, "server -> OTHER.clear()", own_clear), {"SEEN"}),
            "the file's clear by its class": (mod(lambda_, "server -> A.clear()", own_clear), set()),
            "the file's clear by reference": (mod(lambda_, "A::clear", own_clear), set()),
            "another's reference": (mod(lambda_, "OTHER::clear", own_clear), {"SEEN"}),
            "another's field of the name": (mod(lambda_, "server -> Other.SEEN.clear()"), {"SEEN"}),
            "a method of the file's own instance": (
                mod(lambda_, "server -> INSTANCE.reset()", "    private static final A INSTANCE = new A();\n" + reset),
                set(),
            ),
        }
        for name, (source, left) in cases.items():
            with self.subTest(name):
                self.assertEqual(left_at_stop(source)[1], left)
        instance = (
            "class A {\n    private static A current;\n    private final Set<UUID> seen = new HashSet<>();\n"
            "    static void init() {\n        ServerPlayerEvents.LEAVE.register(p -> current.seen.remove(p.getUUID()));\n"
            "        ServerLifecycleEvents.SERVER_STOPPED.register(server -> current = null);\n    }\n}\n"
        )
        self.assertEqual(left_at_stop(instance), ({"seen"}, set()))
        self.assertEqual(left_at_stop(instance.replace("current = null", "current.close()"))[1], {"seen"})
        self.assertEqual(left_at_stop(instance.replace("current = null", "current.seen = new HashSet<>()"))[1], set())
        self.assertEqual(left_at_stop(instance.replace("private final Set", "final Set")), ({"seen"}, set()))
        other = instance.replace("static A current;", "static A current;\n    private static B spare;")
        self.assertEqual(left_at_stop(other.replace("current = null", "spare = null"))[1], {"seen"})

    def test_each_form_of_a_direct_use_is_found_and_comments_literals_and_other_events_are_not(self) -> None:
        for owner, pattern, other in (
            ("ClientPlayConnectionEvents", CLIENT_EVENT, "ServerPlayConnectionEvents"),
            ("ServerPlayConnectionEvents", SERVER_EVENT, "ClientPlayConnectionEvents"),
        ):
            fixtures = {
                "Plain.java": f"class A {{\n    {owner}.DISCONNECT.register((h, c) -> {{}});\n}}\n",
                "Wrapped.java": f"class A {{\n    Object e = {owner}\n            .DISCONNECT;\n}}\n",
                "Static.java": f"import static a.b.{owner}.DISCONNECT;\n",
                "Star.java": f"import static a.b.{owner}.*;\n",
                "Clean.java": (
                    f"// {owner}.DISCONNECT\n"
                    f"/** {{@code {owner}.DISCONNECT}} */\n"
                    f'class A {{\n    String s = "{owner}.DISCONNECT";\n'
                    f"    Object i = {owner}.INIT;\n"
                    f"    Object s2 = {other}.DISCONNECT;\n}}\n"
                ),
            }
            with self.subTest(owner), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)
                source = root / "src/client/java"
                source.mkdir(parents=True)
                shared = root / "src/main/java"
                shared.mkdir(parents=True)
                (shared / "Common.java").write_text(fixtures["Plain.java"], encoding="utf-8")
                for name, text in fixtures.items():
                    (source / name).write_text(text, encoding="utf-8")
                self.assertEqual(
                    direct_uses(root, pattern),
                    [
                        "src/client/java/Plain.java:2",
                        "src/client/java/Star.java:1",
                        "src/client/java/Static.java:1",
                        "src/client/java/Wrapped.java:2",
                        "src/main/java/Common.java:2",
                    ],
                )


if __name__ == "__main__":
    unittest.main()
