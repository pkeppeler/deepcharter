"""Every hull loss in the game names its cause (#1675).

The wreck log line says what drained a pod's hull, read from `HullLosses`, which records a loss only when it is taken
through `HullLosses.take(pod, cause, damage)`. A direct `damageHull(` in game code would drain the hull unrecorded, so
this fails on one (or a `::damageHull` reference) anywhere in `src/main` or `src/client` outside `pod/HullLosses.java` and the method's own declaration in
`PodEntity.java`. Tests may call `damageHull` directly: they are not the game.
"""
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CALL = re.compile(r"(\bdamageHull\(|::damageHull\b)")
ALLOWED = {"src/main/java/io/github/pkeppeler/deepcharter/pod/HullLosses.java"}
DECLARATION = re.compile(r"public void damageHull\(")


def direct_calls(root: Path) -> list[str]:
    """Each `damageHull(` call in game code that bypasses `HullLosses.take`, as `<path>:<line>`."""
    found: list[str] = []
    for source in ("src/main", "src/client"):
        for path in sorted((root / source).rglob("*.java")):
            if path.relative_to(root).as_posix() in ALLOWED:
                continue
            for number, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
                stripped = line.strip()
                if stripped.startswith(("*", "/**", "//")) or DECLARATION.search(line):
                    continue
                if CALL.search(line):
                    found.append(f"{path.relative_to(root)}:{number}")
    return found


class HullCauseTest(unittest.TestCase):
    def test_game_code_takes_hull_only_through_hull_losses(self) -> None:
        self.assertEqual(
            direct_calls(ROOT),
            [],
            "take hull with HullLosses.take(pod, HullCause.<cause>, damage), so a wreck's log line can name it",
        )

    def test_a_direct_call_or_reference_is_found_and_the_declaration_and_comments_are_not(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            pod = root / "src/main/java/io/github/pkeppeler/deepcharter/pod"
            pod.mkdir(parents=True)
            other = root / "src/client/java/elsewhere"
            other.mkdir(parents=True)
            (other / "HullLosses.java").write_text("        pods.forEach(PodEntity::damageHull);\n", encoding="utf-8")
            (pod / "PodEntity.java").write_text(
                "    /** see {@link #damageHull(float)} */\n    public void damageHull(float damage) {\n",
                encoding="utf-8",
            )
            (pod / "HullLosses.java").write_text("        pod.damageHull(damage);\n", encoding="utf-8")
            (pod / "Lava.java").write_text("    // not damageHull(x)\n        pod.damageHull(1f);\n", encoding="utf-8")
            self.assertEqual(
                direct_calls(root),
                [
                    "src/main/java/io/github/pkeppeler/deepcharter/pod/Lava.java:2",
                    "src/client/java/elsewhere/HullLosses.java:1",
                ],
            )


if __name__ == "__main__":
    unittest.main()
