"""Neither side cleans up at a disconnect with Fabric's play `DISCONNECT` event (#2434, #2741, ADR 0254).

Each fires on the network thread for some ways out. A client clean-up goes through `ClientDisconnect.onLeave`, which runs
it on the render thread and keeps one that throws from stopping the rest. A server one listens to
`ServerPlayerEvents.LEAVE`, which runs on the server thread. This fails on any mention of either event in `src/main/java`
or `src/client/java`, a static import of it included. It reads code, not comments or literals.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import skip_quoted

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


class DisconnectDoorsTest(unittest.TestCase):
    def test_client_code_cleans_up_only_through_the_door(self) -> None:
        self.assertEqual(direct_uses(ROOT, CLIENT_EVENT), [], CLIENT_MESSAGE)

    def test_server_code_cleans_up_only_at_the_leave(self) -> None:
        self.assertEqual(direct_uses(ROOT, SERVER_EVENT), [], SERVER_MESSAGE)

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
