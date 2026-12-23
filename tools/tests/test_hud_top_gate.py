"""#2251: a camera notch covers the top of the screen, so a file that draws a HUD element reads the top margin.

Every file in src/client/java that adds, attaches or replaces a HUD element with HudElementRegistry, or registers a
HudKeepClear source, either calls HudTop or says in a `// hud-top-ok: <reason>` comment why nothing of its own is
anchored to the top. The scan is per file, as the keep-clear gate's is; HudTopMarginClientTest draws the real HUD.
The reason is three words or more and not judged: read it.
"""

from __future__ import annotations

import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

HUD = re.compile(
    r"\bHudElementRegistry\s*\.\s*(?:addFirst|addLast|attachElementAfter|attachElementBefore|replaceElement)\b"
    r"|\bHudKeepClear\s*\.\s*register\b"
)
READS = re.compile(r"\bHudTop\s*\.")
MARKER = re.compile(r"//\s*hud-top-ok:(?:\s+\S+){3}")
COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.DOTALL)


def violations(source: Path) -> list[str]:
    """The files under `source` that draw on the HUD and neither read the top margin nor say why."""
    bad = []
    for path in sorted(source.rglob("*.java")):
        text = path.read_text(encoding="utf-8")
        code = COMMENT.sub("", text)
        if HUD.search(code) and not READS.search(code) and not MARKER.search(text):
            bad.append(path.relative_to(source).as_posix())
    return bad


class HudTopGateTest(unittest.TestCase):
    def test_every_hud_file_reads_the_top_margin_or_says_why_not(self) -> None:
        self.assertEqual(
            [],
            violations(ROOT / "src" / "client" / "java"),
            "call HudTop.margin(client) where the element is placed from the top edge, or add "
            "'// hud-top-ok: <why nothing here is anchored to the top>'",
        )

    def test_an_element_that_ignores_the_margin_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            (source / "Ignores.java").write_text("HudElementRegistry.addLast(ID, x);\n// HudTop.margin in prose\n")
            (source / "Reads.java").write_text("HudKeepClear.register(x);\nint top = HudTop.margin(client);\n")
            (source / "Marked.java").write_text("HudKeepClear.register(x); // hud-top-ok: centred on the screen\n")
            (source / "Bare.java").write_text("HudKeepClear.register(x); // hud-top-ok: no\n")
            self.assertEqual(["Bare.java", "Ignores.java"], violations(source))


if __name__ == "__main__":
    unittest.main()
