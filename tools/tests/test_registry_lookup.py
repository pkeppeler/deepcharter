"""Fails on game code that looks a block, item or other built-in entry up by its id at run time (#2112).

When a client leaves a dedicated server, Fabric's registry sync empties the built-in registries' id maps and fills them
again. A server in the same JVM (a client GameTest's) that looks an id up in between gets the registry's default, which
is air for a block and a pig for an entity type: world generation crashed on it. Code holds the thing itself, the field
of the class that registers it, so a missing one also fails at startup. Read over all of `src/main/java`: a lookup on
`BuiltInRegistries.<NAME>`, a static import of a registry or its key (it would hide the lookup), and a built-in registry
asked of the registry access. A site whose id is data (a file, a save, a packet), or one asked only at startup, takes
`// registry-lookup: <reason>` anywhere in its statement or in the `//` lines straight above it.

Not seen: a lookup on a registry held in a variable, field or parameter (only the place that fetched it from the registry
access is); one entry asked of the registry access by its `ResourceKey`; a tag; and a codec or vanilla's own code.
"""
import re
import unittest
from pathlib import Path

from java_scan import strip_comments

MAIN = Path(__file__).resolve().parents[2] / "src/main/java"
# The registries a data pack fills: made anew for each server, so the sync never empties them. Any other counts as built in.
DATA_PACK = "BIOME|DAMAGE_TYPE|DIMENSION_TYPE|TIMELINE"
ASKS = r"(?:get(?:Value|Optional|OrThrow|ValueOrThrow|Any)?|containsKey)"
LOOKUP = re.compile(
    rf"\bBuiltInRegistries\s*\.\s*\w+\s*(?:\.\s*{ASKS}\s*\(|::\s*{ASKS}\b)"
    r"|\bimport\s+static\s+net\.minecraft\.core\.registries\."
    rf"|\blookup(?:OrThrow)?\s*\(\s*(?:[\w.]+\.)?Registries\s*\.\s*(?!(?:{DATA_PACK})\b)\w"
)
MARKER = re.compile(r"//\s*registry-lookup:\s*\S+\s+\S")
REACH = 12
ADVICE = (
    "use the field of the class that registers it (SurfaceBlocks.FUNGAL_STALK, OreRegistry.block(type)), not its id "
    "(air while a client leaves a server, #2112); for an id that is data, `// registry-lookup: <reason>` in the statement "
    "or the lines above it; a registry that a data pack fills goes in DATA_PACK"
)


def statement(lines: list[str], code: list[str], at: int) -> range:
    """The lines of the statement at line `at`, with the comment lines straight above it: `markedNear` in
    `gradle/literals.gradle.kts`, but a marker that trails the statement before does not count.
    """
    def ends(line: int) -> bool:
        return code[line].rstrip().endswith((";", "{", "}"))

    top = bottom = at
    while top > 0 and at - top < REACH and lines[top - 1].strip() and not ends(top - 1):
        top -= 1
    while bottom + 1 < len(lines) and bottom - at < REACH and not ends(bottom):
        bottom += 1
    return range(top, bottom + 1)


def lookups(text: str) -> list[int]:
    stripped = strip_comments(text)
    lines, code = text.split("\n"), stripped.split("\n")

    def marked(line: int) -> bool:
        found = MARKER.search(lines[line])
        return found is not None and code[line][found.start()] == " "

    numbers = [text.count("\n", 0, found.start()) for found in LOOKUP.finditer(stripped)]
    return [n + 1 for n in numbers if not any(marked(line) for line in statement(lines, code, n))]


class RegistryLookupTest(unittest.TestCase):
    def test_game_code_holds_its_blocks_and_items(self):
        found = [f"{path.relative_to(MAIN)}:{line}" for path in sorted(MAIN.rglob("*.java")) for line in lookups(path.read_text(encoding="utf-8"))]
        self.assertEqual([], found, ADVICE)

    def test_what_is_seen(self):
        for bad in (
            "BuiltInRegistries.BLOCK.getValue(id)",
            "BuiltInRegistries.BLOCK\n    .getOptional(id)",
            "BuiltInRegistries.ITEM.get(key)",
            "BuiltInRegistries.BLOCK.getValueOrThrow(key)",
            "BuiltInRegistries.BLOCK.getAny()",
            "BuiltInRegistries.BLOCK.containsKey(id)",
            "map(BuiltInRegistries.ENTITY_TYPE::getValue)",
            "filter(BuiltInRegistries.ITEM::containsKey)",
            "import static net.minecraft.core.registries.BuiltInRegistries.BLOCK;",
            "import static net.minecraft.core.registries.Registries.BLOCK;",
            "server.registryAccess().lookupOrThrow(Registries.BLOCK)",
            "registries\n    .lookup(\n        Registries.ITEM)",
        ):
            self.assertEqual(1, len(lookups(bad)), bad)
        for good in (
            "Registry.register(BuiltInRegistries.BLOCK, key, block)",
            "BuiltInRegistries.BLOCK.getKey(block)",
            "// BuiltInRegistries.BLOCK.getValue(id)",
            "import net.minecraft.core.registries.BuiltInRegistries;",
            "ResourceKey.create(Registries.BLOCK, id)",
            "registries.lookupOrThrow(Registries.DIMENSION_TYPE)",
        ):
            self.assertEqual([], lookups(good), good)

    def test_where_a_marker_counts(self):
        mark = "// registry-lookup: a file names it"
        ask = "BuiltInRegistries.ITEM.getOptional(id)"
        for good in (
            f"{mark}\n{ask};",
            f"{ask}; {mark}",
            f"{mark}\n// and it is read once\n{ask};",
            f"{mark}\nreturn first(\n        second,\n        {ask});",
            f"return first(\n        {ask},\n        second); {mark}",
        ):
            self.assertEqual([], lookups(good), good)
        for bad in (
            f"// registry-lookup: data\n{ask};",
            f"{mark}\n\n{ask};",
            f"{mark}\nfirst();\n{ask};",
            f"first(); {mark}\n{ask};",
            f"{ask};\n{mark}",
            f'first("{mark}", {ask});',
        ):
            self.assertEqual(1, len(lookups(bad)), bad)


if __name__ == "__main__":
    unittest.main()
