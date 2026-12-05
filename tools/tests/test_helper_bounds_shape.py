"""#1889's helper-bounds guard exempts no test (#1895): the position of a helper's block write alone decides.

The 19 classes #1889 exempted by name are fixed, and the list is gone. A server GameTest cannot pin that it stays gone: an
exemption for one class leaves every other test, HelperBoundsTest included, green. This reads the source instead.
HelperBounds.requireInside takes only the helper, the position and what is written, decides with one condition (that the
position is outside the structure), and names nothing that identifies a test; the mixin reads no test identity and keeps a
target for each GameTestHelper method that writes a block without going through another target (in 26.3, the two
state-taking setBlock overloads, placeAt and placeBlock)."""
import re
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
TESTS = REPO / "src/gametest/java/io/github/pkeppeler/deepcharter/test"
BOUNDS = TESTS / "support/HelperBounds.java"
MIXIN = TESTS / "mixin/GameTestHelperBoundsMixin.java"

# Words that only a test-identity check would need: the test's info, id, name or class, or a list to match it against.
IDENTITY = re.compile(r"testInfo|GameTestInfo|TestInstance|\.id\(\)|getPath|testName|getTestName|startsWith|endsWith|"
                      r"matches\(|Pattern|Set<|List<|Map<|LEAKS|exempt\w*\s*=")

TARGETS = (
    "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V",
    "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)V",
    "placeAt(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/BlockPos;"
    "Lnet/minecraft/core/Direction;)V",
    "placeBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/Block;Lnet/minecraft/core/Direction;)V",
)


def code(path: Path) -> str:
    """The file with its comments and string literals blanked, so prose and messages do not count."""
    source = path.read_text(encoding="utf-8")
    source = re.sub(r"/\*.*?\*/", " ", source, flags=re.S)
    source = re.sub(r"//[^\n]*", " ", source)
    return re.sub(r'"(?:\\.|[^"\\])*"', '""', source)


def mixin_targets() -> set[str]:
    """Each @Inject method string, with the source's string concatenation joined."""
    source = MIXIN.read_text(encoding="utf-8")
    found = set()
    for match in re.finditer(r"method\s*=\s*((?:\"(?:\\.|[^\"\\])*\"\s*\+?\s*)+)", source):
        found.add("".join(re.findall(r'"((?:\\.|[^"\\])*)"', match.group(1))))
    return found


class HelperBoundsShapeTest(unittest.TestCase):
    def test_require_inside_takes_no_test_identity(self):
        signature = re.search(r"static\s+void\s+requireInside\(([^)]*)\)", code(BOUNDS))
        self.assertIsNotNone(signature, f"no static void requireInside(...) in {BOUNDS.relative_to(REPO)}")
        types = [" ".join(param.split()[:-1]) for param in signature.group(1).split(",")]
        self.assertEqual(types, ["GameTestHelper", "BlockPos", "Object"],
                         "requireInside takes the helper, the position and what is written, nothing that names a test")

    def test_the_position_alone_decides(self):
        body = code(BOUNDS)
        conditions = re.findall(r"\bif\s*\((.*?)\)\s*\{", body)
        self.assertEqual(conditions, ["!inside"], "requireInside refuses on one condition, that the write is outside")
        self.assertNotRegex(body, r"\breturn\b", "requireInside has no early return that could skip the check")

    def test_neither_file_reads_a_test_identity(self):
        for path in (BOUNDS, MIXIN):
            with self.subTest(path=path.name):
                found = IDENTITY.search(code(path))
                self.assertIsNone(found, f"{path.relative_to(REPO)} names {found and found.group(0)!r}: an exemption by test")

    def test_the_mixin_guards_every_block_writer(self):
        self.assertEqual(mixin_targets(), set(TARGETS))

    def test_a_name_list_is_caught(self):
        # The guard as #1889 shipped it: exempt by test-id prefix. Each check above must catch it.
        old = ('public static final Set<String> LEAKS = Set.of("pod_sync_test_");\n'
               "public static void requireInside(GameTestHelper helper, String test, BlockPos relative, BlockState state) {\n"
               "    boolean inside = true;\n"
               "    if (!inside && LEAKS.stream().noneMatch(test::startsWith)) {\n    }\n}\n")
        self.assertIsNotNone(IDENTITY.search(old))
        self.assertNotEqual(re.findall(r"\bif\s*\((.*?)\)\s*\{", old), ["!inside"])


if __name__ == "__main__":
    unittest.main()
