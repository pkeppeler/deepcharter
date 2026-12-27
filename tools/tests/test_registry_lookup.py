"""Fails on game code that looks a block, item or other built-in entry up by its id at run time (#2112).

When a client leaves a dedicated server, Fabric's registry sync empties the built-in registries' id maps and fills them
again. A server in the same JVM (a client GameTest's) that looks an id up in between gets the registry's default, which
is air for a block: world generation crashed on it. Code holds the thing itself, the field of the class that registers it,
so a missing one also fails at startup. Read over all of `src/main/java`; a site whose id is data (a file, a save, a
packet) takes `// registry-lookup: <reason>` on its line or the line above. A registry held in a variable is not seen,
nor is a codec, which reads its ids when the data loads.
"""
import re
import unittest
from pathlib import Path

from java_scan import strip_comments

MAIN = Path(__file__).resolve().parents[2] / "src/main/java"
LOOKUP = re.compile(r"\bBuiltInRegistries\s*\.\s*\w+\s*(?:\.\s*get(?:Value|Optional|OrThrow|ValueOrThrow)?\s*\(|::\s*get(?:Value|Optional|OrThrow|ValueOrThrow)?\b)")
MARKER = re.compile(r"//\s*registry-lookup:\s*\S+\s+\S")


def lookups(text: str) -> list[int]:
    lines = text.splitlines()
    numbers = [text.count("\n", 0, found.start()) for found in LOOKUP.finditer(strip_comments(text))]
    return [n + 1 for n in numbers if not any(MARKER.search(line) for line in lines[max(0, n - 1) : n + 1])]


class RegistryLookupTest(unittest.TestCase):
    def test_game_code_holds_its_blocks_and_items(self):
        found = [f"{path.relative_to(MAIN)}:{line}" for path in sorted(MAIN.rglob("*.java")) for line in lookups(path.read_text(encoding="utf-8"))]
        self.assertEqual([], found, "use the field of the class that registers it (SurfaceBlocks.FUNGAL_STALK, OreRegistry.block(type)), not its id")

    def test_what_is_seen(self):
        for bad in ("BuiltInRegistries.BLOCK.getValue(id)", "BuiltInRegistries.BLOCK\n    .getOptional(id)", "BuiltInRegistries.ITEM.get(key)", "BuiltInRegistries.BLOCK.getValueOrThrow(key)", "map(BuiltInRegistries.ENTITY_TYPE::getValue)", "// registry-lookup: data\nBuiltInRegistries.BLOCK.getValue(id)"):
            self.assertEqual(1, len(lookups(bad)), bad)
        for good in ("Registry.register(BuiltInRegistries.BLOCK, key, block)", "BuiltInRegistries.BLOCK.getKey(block)", "// BuiltInRegistries.BLOCK.getValue(id)", "// registry-lookup: the id is a file's name\nBuiltInRegistries.ITEM.getOptional(id)"):
            self.assertEqual([], lookups(good), good)


if __name__ == "__main__":
    unittest.main()
