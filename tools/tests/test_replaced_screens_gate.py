"""#2251: a mod in the friends' pack may replace a vanilla screen, so nothing of ours is added to that screen.

Sodium, which the pack requires (tools/package-friends-build.sh), answers the Video Settings button with its own
screen: a slider mixed into vanilla's was never seen. This fails a file in src/client/java with a mixin on such a
screen or an `instanceof` of one. Comments are blanked first, so a mention in prose is neither.
"""

from __future__ import annotations

import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

# The vanilla screen, and the mod in the pack that replaces it.
REPLACED = {"VideoSettingsScreen": "Sodium"}

COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.DOTALL)


def violations(source: Path) -> list[str]:
    """Each use, under `source`, of a screen a mod replaces, with what to do about it."""
    bad = []
    for path in sorted(source.rglob("*.java")):
        code = COMMENT.sub("", path.read_text(encoding="utf-8"))
        for screen, mod in REPLACED.items():
            mixin = rf"@Mixin\s*\([^)]*\b{screen}\b"
            test = rf"\binstanceof\s+(?:[\w.]+\.)?{screen}\b"
            if re.search(f"{mixin}|{test}", code):
                bad.append(
                    f"{path.relative_to(source).as_posix()}: {mod} replaces {screen}, so a player never sees this; "
                    f"use another screen or {mod}'s own API"
                )
    return bad


class ReplacedScreensGateTest(unittest.TestCase):
    def test_nothing_is_added_to_a_screen_a_mod_replaces(self) -> None:
        self.assertEqual([], violations(ROOT / "src" / "client" / "java"))

    def test_a_mixin_or_instanceof_on_one_fails(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            source = Path(tmp)
            (source / "Mixed.java").write_text("@Mixin(VideoSettingsScreen.class)\nabstract class Mixed {}\n")
            (source / "Named.java").write_text('@Mixin(targets = "a.b.VideoSettingsScreen")\nclass Named {}\n')
            (source / "Asked.java").write_text("if (screen instanceof VideoSettingsScreen settings) {}\n")
            (source / "Prose.java").write_text("// not instanceof VideoSettingsScreen\nclass Prose {}\n")
            (source / "Other.java").write_text("@Mixin(AccessibilityOptionsScreen.class)\nclass Other {}\n")
            found = [line.split(":")[0] for line in violations(source)]
            self.assertEqual(["Asked.java", "Mixed.java", "Named.java"], found)


if __name__ == "__main__":
    unittest.main()
