"""A terminal's press leaves the client through one door (#2518, ADR 0282).

`TerminalScreens.press` notes the page each press was made on, and the client matches the server's answers to the notes in
order. A second sender would shift that order: an answer would be taken for another press. So no other file under
`src/client/java` that names `TerminalActionPayload` may send anything. It reads code, not comments or literals. A helper
that sends a payload it was handed, in a file that does not name the type, is not seen.
"""
import re
import tempfile
import unittest
from pathlib import Path

from test_client_disconnect_door import code_of

ROOT = Path(__file__).resolve().parents[2]
DOOR = "src/client/java/io/github/pkeppeler/deepcharter/client/terminal/TerminalScreens.java"
PAYLOAD = re.compile(r"\bTerminalActionPayload\b")
SEND = re.compile(
    r"\bClientPlayNetworking\s*(\.|::)\s*send\b"
    r"|\bimport\s+static\s+[\w.]*\bClientPlayNetworking\s*\.\s*(send\b|\*)"
    r"|\bsendPacket\b|\bcreateServerboundPacket\b|\bServerboundCustomPayloadPacket\b"
)
MESSAGE = (
    "send a terminal's press with TerminalScreens.press (client/terminal), which ties the answer to its page; a button of"
    " a page calls TerminalViewScreen.press or pressForEach"
)


def second_senders(root: Path) -> list[str]:
    """Each send in a client file, other than the door, that names the press's payload, as `<path>:<line>`."""
    found: list[str] = []
    for path in sorted((root / "src/client/java").rglob("*.java")):
        relative = path.relative_to(root).as_posix()
        code = code_of(path.read_text(encoding="utf-8"))
        if relative == DOOR or not PAYLOAD.search(code):
            continue
        for match in SEND.finditer(code):
            found.append(f"{relative}:{code.count(chr(10), 0, match.start()) + 1}")
    return found


class TerminalPressDoorTest(unittest.TestCase):
    def test_only_the_door_sends_a_terminals_press(self) -> None:
        self.assertIn("ClientPlayNetworking.send", (ROOT / DOOR).read_text(encoding="utf-8"), "the door has moved")
        self.assertEqual(second_senders(ROOT), [], MESSAGE)

    def test_a_second_sender_is_found_in_each_form_and_the_door_and_other_payloads_are_not(self) -> None:
        payload = "new TerminalActionPayload(pos, none, action, args)"
        sends = f"class A {{\n    void a() {{ ClientPlayNetworking.send({payload}); }}\n}}\n"
        fixtures = {
            "Direct.java": sends,
            "Held.java": "class A {\n    TerminalActionPayload press;\n    void a() {\n        ClientPlayNetworking\n"
            "                .send(press);\n    }\n}\n",
            "Reference.java": "class A {\n    Consumer<TerminalActionPayload> c = ClientPlayNetworking::send;\n}\n",
            "Static.java": "import static a.b.ClientPlayNetworking.send;\nclass A { TerminalActionPayload p; }\n",
            "Sender.java": "class A {\n    void a(PacketSender s, TerminalActionPayload p) { s.sendPacket(p); }\n}\n",
            "Packet.java": "class A {\n    Object a(TerminalActionPayload p) {\n        return createServerboundPacket(p);\n    }\n}\n",
            "Other.java": "class A {\n    void a() { ClientPlayNetworking.send(new SonarPingPayload()); }\n}\n",
            "Named.java": "// ClientPlayNetworking.send(TerminalActionPayload)\nclass A {\n"
            "    boolean b = ClientPlayNetworking.canSend(TerminalActionPayload.TYPE);\n}\n",
        }
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            door = root / DOOR
            door.parent.mkdir(parents=True)
            door.write_text(sends, encoding="utf-8")
            for name, text in fixtures.items():
                (door.parent / name).write_text(text, encoding="utf-8")
            here = door.parent.relative_to(root).as_posix()
            self.assertEqual(
                second_senders(root),
                [f"{here}/{name}" for name in ("Direct.java:2", "Held.java:4", "Packet.java:3", "Reference.java:2", "Sender.java:2",
                                               "Static.java:1")],
            )


if __name__ == "__main__":
    unittest.main()
