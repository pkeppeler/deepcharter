"""Every class a worldgen path calls is a cost path too, or says why it costs no chunk (#1947).

`tools/cost-paths.txt` decides which PRs owe the merge gate a paired cost run (ADR 0124). It listed
`LayerStructures` but not the builders it calls, so a rewrite of `ProspectorWrecks` escaped the gate. This derives
each listed Java file's direct callees from its source (the classes of `src/main/java` it names in code, through an
import, a wildcard or static import, its own package or a qualified name) and fails a callee that is neither a cost
path nor in `tools/cost-callees-exempt.txt` with a reason. Because a callee that is added becomes a listed file, its
own callees are checked in turn, so the closure of the generators is covered.

It also fails a class that declares a worldgen type (`WORLDGEN_TYPE`: a feature, density function, biome source,
placement, surface rule, chunk generator, structure, structure piece or processor, block state provider, tree
placer, carver or value provider) and is no cost path: those are what the game calls by id, from data no Java file
names.

A name in code is a reference whether it is called or not (a method reference, a generic argument and a type in a
signature all count), so the derivation over-counts. A comment or string literal is no reference. Known blind spots:
- one top-level class is indexed per file, the one the file is named for;
- a nested class used by its simple name from the same package, without its outer class, is not resolved;
- an escaped quote triple inside a text block ends the block early, so text after it reads as code.

Pure Python, so CI's `tool-tests` runs it.
"""

import fnmatch
import re
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = "src/main/java"
COST_PATHS = "tools/cost-paths.txt"
EXEMPT = "tools/cost-callees-exempt.txt"

COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.S)
LITERAL = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'')
PACKAGE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.M)
IMPORT = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+?)(\.\*)?\s*;", re.M)
HEADER = re.compile(r"^\s*(?:package|import)\b[^;]*;", re.M)
QUALIFIED = re.compile(r"\b[a-z]\w*(?:\.[a-z]\w*)+(?:\.[A-Z]\w*)+")
WORLDGEN_TYPE = re.compile(
    r"\b(?:extends|implements)\s+(?:[\w.]+\.)?"
    r"(?:Feature|DensityFunction|BiomeSource|PlacementModifier|ChunkGenerator|RuleSource|NoiseBasedChunkGenerator"
    r"|Structure|StructurePiece|StructurePlacement|StructureProcessor|StructureProcessorType|BlockStateProvider"
    r"|TrunkPlacer|FoliagePlacer|RootPlacer|TreeDecorator|WorldCarver|CarverConfiguration|HeightProvider|IntProvider"
    r"|FloatProvider)\b"
    r"|@Mixin\s*\(\s*(?:value\s*=\s*)?\{?\s*[\w.]*ChunkGenerator\.class"
)


def globs(root: Path) -> list[str]:
    """The globs of cost-paths.txt, read as tools/lib/cost-paths.sh reads them: blank and `#` lines skipped."""
    lines = (root / COST_PATHS).read_text(encoding="utf-8").splitlines()
    return [line for line in lines if line.strip() and not line.startswith("#")]


def is_cost_path(path: str, patterns: list[str]) -> bool:
    """As bash's `[[ $path == $glob ]]`: `*` spans `/` too."""
    return any(fnmatch.fnmatchcase(path, pattern) for pattern in patterns)


def exemptions(root: Path) -> tuple[dict[str, str], list[str]]:
    """The exempt paths with their reasons, and each malformed line."""
    found: dict[str, str] = {}
    bad: list[str] = []
    for number, line in enumerate((root / EXEMPT).read_text(encoding="utf-8").splitlines(), start=1):
        if not line.strip() or line.startswith("#"):
            continue
        path, _, reason = line.partition("  ")
        if not path or path != path.strip() or len(reason.split()) < 3 or path in found:
            bad.append(f"{EXEMPT}:{number}: '{line}' is not a new '<path>  <reason of three words or more>'")
            continue
        found[path] = reason.strip()
    return found, bad


def classes(root: Path) -> dict[str, str]:
    """Each top-level class of `src/main/java`, by its qualified name, to its repo-relative path."""
    base = root / JAVA
    return {
        ".".join(path.relative_to(base).with_suffix("").parts): path.relative_to(root).as_posix()
        for path in sorted(base.glob("**/*.java"))
        if path.name != "package-info.java"
    }


def code_of(source: str) -> str:
    """The source with its comments and string and char literals gone."""
    # Literals first would miss a quote inside a comment; comments first would miss `//` inside a literal. Take
    # whichever starts first, in one pass.
    either = re.compile(f"{LITERAL.pattern}|{COMMENT.pattern}", re.S)
    return either.sub(lambda match: '""' if match.group(0)[0] in "\"'" else " ", source)


def owning_class(name: str, known: dict[str, str]) -> str | None:
    """The top-level class that `name` (a class, a nested class or a static member) is or lies in."""
    parts = name.split(".")
    for end in range(len(parts), 0, -1):
        candidate = ".".join(parts[:end])
        if candidate in known:
            return candidate
    return None


def callees(path: str, root: Path, known: dict[str, str]) -> set[str]:
    """The repo-relative paths of the `src/main/java` classes the file at `path` names in its code, itself excluded."""
    code = code_of((root / path).read_text(encoding="utf-8"))
    package_match = PACKAGE.search(code)
    package = package_match.group(1) if package_match else ""
    body = HEADER.sub(" ", code)
    words = set(re.findall(r"\b\w+\b", body))
    found: set[str] = set()
    for imported, wildcard in IMPORT.findall(code):
        owner = owning_class(imported, known)
        if wildcard and owner:
            found.add(owner)  # a static import of every member: which ones are used is not worth parsing
        elif wildcard:
            found.update(
                name for name in known if name.rpartition(".")[0] == imported and name.rpartition(".")[2] in words
            )
        elif owner and imported.rpartition(".")[2] in words:
            # An import alone is no reference: one may serve only a Javadoc link.
            found.add(owner)
    for qualified in QUALIFIED.findall(body):
        owner = owning_class(qualified, known)
        if owner:
            found.add(owner)
    found.update(f"{package}.{name}" for name in words if f"{package}.{name}" in known)
    return {known[name] for name in found} - {path}


def violations(root: Path) -> list[str]:
    """What the rule refuses in the tree at `root`, one line each."""
    patterns = globs(root)
    exempt, problems = exemptions(root)
    known = classes(root)
    called: set[str] = set()
    for path in sorted(known.values()):
        if is_cost_path(path, patterns):
            for callee in sorted(callees(path, root, known)):
                called.add(callee)
                if not is_cost_path(callee, patterns) and callee not in exempt:
                    problems.append(
                        f"{path} calls {callee}, which is no cost path: add it to {COST_PATHS}, or to {EXEMPT} with why"
                        " a change to it leaves what a new chunk costs alone"
                    )
        elif WORLDGEN_TYPE.search(code_of((root / path).read_text(encoding="utf-8"))):
            problems.append(f"{path} declares a worldgen type, but no glob of {COST_PATHS} matches it")
    for path in sorted(exempt):
        if is_cost_path(path, patterns):
            problems.append(f"{EXEMPT} lists {path}, which is a cost path: drop the line")
        elif path not in called:
            problems.append(f"{EXEMPT} lists {path}, which no cost path calls: drop the line")
    return problems


class CostPathsTest(unittest.TestCase):
    def test_every_callee_of_a_worldgen_path_is_a_cost_path_or_exempt(self) -> None:
        self.assertEqual(violations(ROOT), [])

    def test_the_structure_builders_are_cost_paths(self) -> None:
        patterns = globs(ROOT)
        layer = f"{JAVA}/io/github/pkeppeler/deepcharter/layer"
        for name in ("ProspectorWrecks", "StructureSite", "StructureKind", "StructurePlan", "RoomSeal"):
            self.assertTrue(is_cost_path(f"{layer}/{name}.java", patterns), name)

    def test_play_time_classes_stay_off(self) -> None:
        patterns = globs(ROOT)
        layer = f"{JAVA}/io/github/pkeppeler/deepcharter/layer"
        for name in ("BreachService", "CaveIns", "Overgrowth", "GrainedCrustBlock", "OvergrowthVeneerBlock"):
            self.assertFalse(is_cost_path(f"{layer}/{name}.java", patterns), name)


PKG = "src/main/java/io/github/pkeppeler/deepcharter"


class FixtureTest(unittest.TestCase):
    """The rule on small trees, so each refusal is seen to fire."""

    def tree(self, files: dict[str, str], cost: list[str], exempt: list[str] = ()) -> Path:
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        for path, text in files.items():
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            (root / path).write_text(text, encoding="utf-8")
        (root / "tools").mkdir(exist_ok=True)
        (root / COST_PATHS).write_text("# header\n\n" + "\n".join(cost) + "\n", encoding="utf-8")
        (root / EXEMPT).write_text("# header\n" + "".join(f"{line}\n" for line in exempt), encoding="utf-8")
        return root

    @staticmethod
    def java(package: str, name: str, body: str, imports: str = "") -> str:
        head = f"package io.github.pkeppeler.deepcharter.{package};\n{imports}\n"
        return f"{head}public final class {name} {{\n{body}\n}}\n"

    def test_a_new_builder_the_generator_calls_fails(self) -> None:
        root = self.tree(
            {
                f"{PKG}/layer/Gen.java": self.java("layer", "Gen", "void draw() { Builder.carve(); }"),
                f"{PKG}/layer/Builder.java": self.java("layer", "Builder", "static void carve() {}"),
            },
            [f"{PKG}/layer/Gen.java"],
        )
        self.assertEqual(len(violations(root)), 1)
        self.assertIn("Gen.java calls " + f"{PKG}/layer/Builder.java", violations(root)[0])

    def test_a_listed_or_exempt_callee_passes_and_a_listed_callees_own_callees_are_checked(self) -> None:
        files = {
            f"{PKG}/layer/Gen.java": self.java("layer", "Gen", "void draw() { Builder.carve(); }"),
            f"{PKG}/layer/Builder.java": self.java(
                "layer",
                "Builder",
                "static void carve() { Holder.X.y(); }",
                "import io.github.pkeppeler.deepcharter.ore.Holder;",
            ),
            f"{PKG}/ore/Holder.java": self.java("ore", "Holder", "static final Object X = null;"),
        }
        cost = [f"{PKG}/layer/Gen.java", f"{PKG}/layer/Builder.java"]
        self.assertEqual(len(violations(self.tree(files, cost))), 1)
        self.assertEqual(violations(self.tree(files, cost, [f"{PKG}/ore/Holder.java  holds a block, read only"])), [])
        self.assertEqual(violations(self.tree(files, [f"{PKG}/layer/*"] + [f"{PKG}/ore/*"])), [])

    def test_a_comment_or_a_string_is_no_call(self) -> None:
        body = '/** See {@link Builder} and {@link Pod}. */ void draw() { String s = "Builder"; } // Builder.carve()'
        imports = "import io.github.pkeppeler.deepcharter.pod.Pod;"
        root = self.tree(
            {
                f"{PKG}/layer/Gen.java": self.java("layer", "Gen", body, imports),
                f"{PKG}/layer/Builder.java": self.java("layer", "Builder", ""),
                f"{PKG}/pod/Pod.java": self.java("pod", "Pod", ""),
            },
            [f"{PKG}/layer/Gen.java"],
        )
        self.assertEqual(violations(root), [])

    def test_a_nested_import_and_a_qualified_name_resolve_to_their_class(self) -> None:
        imports = (
            "import io.github.pkeppeler.deepcharter.ore.Chain.Band;\n"
            "import static io.github.pkeppeler.deepcharter.sound.Bell.ring;"
        )
        body = "Band b; void f() { io.github.pkeppeler.deepcharter.pod.Pod.make(); ring(); }"
        root = self.tree(
            {
                f"{PKG}/layer/Gen.java": self.java("layer", "Gen", body, imports),
                f"{PKG}/ore/Chain.java": self.java("ore", "Chain", "record Band() {}"),
                f"{PKG}/pod/Pod.java": self.java("pod", "Pod", "static void make() {}"),
                f"{PKG}/sound/Bell.java": self.java("sound", "Bell", "static void ring() {}"),
            },
            [f"{PKG}/layer/Gen.java"],
        )
        called = sorted(line.split(" calls ")[1].split(",")[0] for line in violations(root))
        self.assertEqual(called, [f"{PKG}/ore/Chain.java", f"{PKG}/pod/Pod.java", f"{PKG}/sound/Bell.java"])

    def called(self, files: dict[str, str]) -> list[str]:
        """The callees of `layer/Gen.java`, the one listed file, that the rule refuses."""
        root = self.tree(files, [f"{PKG}/layer/Gen.java"])
        return sorted(line.split(" calls ")[1].split(",")[0] for line in violations(root))

    def test_a_wildcard_import_resolves_only_the_classes_used(self) -> None:
        imports = "import io.github.pkeppeler.deepcharter.ore.*;"
        files = {
            f"{PKG}/layer/Gen.java": self.java("layer", "Gen", "Holder h;", imports),
            f"{PKG}/ore/Holder.java": self.java("ore", "Holder", ""),
            f"{PKG}/ore/Unused.java": self.java("ore", "Unused", ""),
        }
        self.assertEqual(self.called(files), [f"{PKG}/ore/Holder.java"])

    def test_a_static_wildcard_import_resolves_to_its_class(self) -> None:
        imports = "import static io.github.pkeppeler.deepcharter.sound.Bell.*;"
        files = {
            f"{PKG}/layer/Gen.java": self.java("layer", "Gen", "void f() { ring(); }", imports),
            f"{PKG}/sound/Bell.java": self.java("sound", "Bell", "static void ring() {}"),
        }
        self.assertEqual(self.called(files), [f"{PKG}/sound/Bell.java"])

    def test_a_method_reference_and_a_generic_argument_are_calls(self) -> None:
        imports = "import io.github.pkeppeler.deepcharter.ore.Rock;\nimport java.util.List;"
        body = "List<Rock> rocks; Runnable r = Shape::grow;"
        files = {
            f"{PKG}/layer/Gen.java": self.java("layer", "Gen", body, imports),
            f"{PKG}/layer/Shape.java": self.java("layer", "Shape", "static void grow() {}"),
            f"{PKG}/ore/Rock.java": self.java("ore", "Rock", ""),
        }
        self.assertEqual(self.called(files), [f"{PKG}/layer/Shape.java", f"{PKG}/ore/Rock.java"])

    def test_an_unlisted_structure_processor_fails(self) -> None:
        source = self.java("hangar", "BayProcessor", "").replace(
            "final class BayProcessor", "final class BayProcessor extends StructureProcessor"
        )
        root = self.tree({f"{PKG}/hangar/BayProcessor.java": source}, [])
        expected = f"{PKG}/hangar/BayProcessor.java declares a worldgen type, but no glob of {COST_PATHS} matches it"
        self.assertEqual(violations(root), [expected])

    def test_an_unlisted_feature_fails(self) -> None:
        root = self.tree(
            {
                f"{PKG}/hangar/BayFeature.java": self.java("hangar", "BayFeature", "").replace(
                    "final class BayFeature", "final class BayFeature extends Feature<NoneFeatureConfiguration>"
                )
            },
            [],
        )
        expected = f"{PKG}/hangar/BayFeature.java declares a worldgen type, but no glob of {COST_PATHS} matches it"
        self.assertEqual(violations(root), [expected])

    def test_a_stale_contradicting_or_reasonless_exemption_fails(self) -> None:
        files = {f"{PKG}/layer/Gen.java": self.java("layer", "Gen", "")}
        cost = [f"{PKG}/layer/Gen.java"]
        stale = self.tree(files, cost, [f"{PKG}/ore/Gone.java  nothing calls it now"])
        self.assertIn("which no cost path calls", violations(stale)[0])
        listed = self.tree(files, cost, [f"{PKG}/layer/Gen.java  listed and exempt both"])
        self.assertIn("which is a cost path", violations(listed)[0])
        bare = self.tree(files, cost, [f"{PKG}/ore/Holder.java  holder"])
        self.assertIn("is not a new '<path>  <reason", violations(bare)[0])


if __name__ == "__main__":
    unittest.main()
