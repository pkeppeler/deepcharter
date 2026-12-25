"""Client code cleans up at a disconnect through one door (#2434, ADR 0254).

`ClientDisconnect.onLeave` runs each clean-up on the render thread and keeps one that throws from stopping the rest.
Fabric's `ClientPlayConnectionEvents.DISCONNECT` does neither: it fires on the network thread for a kick, so this fails on
any mention of it in `src/main/java` or `src/client/java`, a static import of it included. It reads code, not comments or literals.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import skip_quoted

ROOT = Path(__file__).resolve().parents[2]
EVENT = re.compile(
    r"\bClientPlayConnectionEvents\s*\.\s*DISCONNECT\b|\bimport\s+static\s+[\w.]*\bClientPlayConnectionEvents\s*\.\s*\*"
)
MESSAGE = (
    "register a client clean-up with ClientDisconnect.onLeave(\"<feature>\", ...) (client/leave), which runs it on the"
    " render thread and logs one that throws; ClientPlayConnectionEvents.DISCONNECT fires on the network thread"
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


def direct_uses(root: Path) -> list[str]:
    """Each use of Fabric's client play disconnect event in the mod's code, as `<path>:<line>`."""
    found: list[str] = []
    for path in sorted([*(root / "src/main/java").rglob("*.java"), *(root / "src/client/java").rglob("*.java")]):
        code = code_of(path.read_text(encoding="utf-8"))
        for match in EVENT.finditer(code):
            found.append(f"{path.relative_to(root).as_posix()}:{code.count(chr(10), 0, match.start()) + 1}")
    return found


class ClientDisconnectDoorTest(unittest.TestCase):
    def test_client_code_cleans_up_only_through_the_door(self) -> None:
        self.assertEqual(direct_uses(ROOT), [], MESSAGE)

    def test_each_form_of_a_direct_use_is_found_and_comments_literals_and_other_events_are_not(self) -> None:
        fixtures = {
            "Plain.java": "class A {\n    ClientPlayConnectionEvents.DISCONNECT.register((h, c) -> {});\n}\n",
            "Wrapped.java": "class A {\n    Object e = ClientPlayConnectionEvents\n            .DISCONNECT;\n}\n",
            "Static.java": "import static a.b.ClientPlayConnectionEvents.DISCONNECT;\n",
            "Star.java": "import static a.b.ClientPlayConnectionEvents.*;\n",
            "Clean.java": (
                "// ClientPlayConnectionEvents.DISCONNECT\n"
                "/** {@code ClientPlayConnectionEvents.DISCONNECT} */\n"
                'class A {\n    String s = "ClientPlayConnectionEvents.DISCONNECT";\n'
                "    Object i = ClientPlayConnectionEvents.INIT;\n"
                "    Object s2 = ServerPlayConnectionEvents.DISCONNECT;\n}\n"
            ),
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            source = root / "src/client/java"
            source.mkdir(parents=True)
            shared = root / "src/main/java"
            shared.mkdir(parents=True)
            (shared / "Common.java").write_text(fixtures["Plain.java"], encoding="utf-8")
            for name, text in fixtures.items():
                (source / name).write_text(text, encoding="utf-8")
            self.assertEqual(
                direct_uses(root),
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
