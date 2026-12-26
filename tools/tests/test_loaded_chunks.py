"""Fails on server code that asks vanilla whether a chunk is loaded (#2584).

`Level.isLoaded`, `hasChunk`, `hasChunkAt` and `hasChunksAt` say yes on a server as soon as a chunk is asked for, and the
read that follows holds the server until the chunk is made. `scanner/LoadedBlocks` is the one place that asks. Read over
`src/main/java`, calls and method references alike; a site that must ask vanilla takes `// loaded-ok: <reason>` on its line
or the line above. A call through a static import is not seen, nor is `getChunk(x, z, ..., false)`, which waits too.
"""
import re
import unittest
from pathlib import Path

from java_scan import strip_comments

MAIN = Path(__file__).resolve().parents[2] / "src/main/java"
HOME = "scanner/LoadedBlocks.java"
# A worldgen path (tools/cost-paths.txt), so a marker in it would owe a cost pair. Its one ask is made once, while a hall is
# built, which loads the hall's chunks on purpose.
EXEMPT = "ore/FindClearance.java"
# A capital before `.isLoaded` is a class of ours (`LoadedBlocks.isLoaded(level, pos)`), not a level.
ASKS = re.compile(r"(?:\.|::)\s*(?:hasChunk|hasChunkAt|hasChunksAt)\b|(?:\b[a-z]\w*|\))\s*\.\s*isLoaded\s*\(|(?:\b(?:[a-z]\w*|\w*Level)|\))\s*::\s*isLoaded\b")
MARKER = re.compile(r"//\s*loaded-ok:\s*\S+\s+\S")


def asks(text: str) -> list[int]:
    lines = text.splitlines()
    numbers = [text.count("\n", 0, found.end()) for found in ASKS.finditer(strip_comments(text))]
    return [n + 1 for n in numbers if not any(MARKER.search(line) for line in lines[max(0, n - 1) : n + 1])]


class LoadedChunksTest(unittest.TestCase):
    def test_only_loaded_blocks_asks_vanilla(self):
        found = [f"{path.relative_to(MAIN)}:{line}" for path in MAIN.rglob("*.java") if not path.as_posix().endswith((HOME, EXEMPT)) for line in asks(path.read_text())]
        self.assertEqual([], found, "ask LoadedBlocks.isLoaded(level, ...) instead: vanilla says yes before the chunk is there to read")

    def test_what_is_seen(self):
        for bad in ("if (level.isLoaded(pos)) {", "level\n    .isLoaded(pos)", "pod.level().isLoaded(pos)", "source.hasChunk(x, z)", "level::hasChunkAt", "ServerLevel::isLoaded", "positions.allMatch(level::isLoaded)", "player.level()::isLoaded", "((Level) x)::isLoaded"):
            self.assertEqual(1, len(asks(bad)), bad)
        for good in ("LoadedBlocks.isLoaded(level, pos)", "LoadedBlocks::isLoaded", "// level.isLoaded(pos)", "level.isLoaded(pos) // loaded-ok: a client level", "// loaded-ok: a client level\nlevel.isLoaded(pos)"):
            self.assertEqual([], asks(good), good)


if __name__ == "__main__":
    unittest.main()
