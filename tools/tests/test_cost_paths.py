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

A `!` glob takes a structure folder off the list because no chunk places its files (#2248). The rule fails when that
stops being so: a JSON cost path names one of those files, or a cost path or an exempt callee is, or calls, a loader (a
class that names one in a string literal, and each class that calls such a class). It looks one call far: the whole call
graph reaches nearly every class through the entrypoint.

A name in code is a reference whether it is called or not (a method reference, a generic argument and a type in a
signature all count), so the derivation over-counts. A comment or string literal is no reference. Known blind spots:
- one top-level class is indexed per file, the one the file is named for;
- a nested class used by its simple name from the same package, without its outer class, is not resolved;
- an escaped quote triple inside a text block ends the block early, so text after it reads as code.

Pure Python, so CI's `tool-tests` runs it.
"""

import fnmatch
import json
import re
import subprocess
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
JAVA = "src/main/java"
DATA = "src/main/resources/data"
COST_PATHS = "tools/cost-paths.txt"
EXEMPT = "tools/cost-callees-exempt.txt"

COMMENT = re.compile(r"/\*.*?\*/|//[^\n]*", re.S)
LITERAL = re.compile(r'"""(?:.|\n)*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])+\'')
# Literals first would miss a quote inside a comment; comments first would miss `//` inside a literal. Take whichever
# starts first, in one pass.
LITERAL_OR_COMMENT = re.compile(f"{LITERAL.pattern}|{COMMENT.pattern}", re.S)
PACKAGE = re.compile(r"^\s*package\s+([\w.]+)\s*;", re.M)
IMPORT = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+?)(\.\*)?\s*;", re.M)
HEADER = re.compile(r"^\s*(?:package|import)\b[^;]*;", re.M)
QUALIFIED = re.compile(r"\b[a-z]\w*(?:\.[a-z]\w*)+(?:\.[A-Z]\w*)+")
# The one shape a `!` glob may take: the check below knows how a structure file is named, and nothing else.
EXCLUSION = re.compile(rf"!{DATA}/[a-z0-9_.-]+/structure/[a-z0-9_./-]+/\*")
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


def is_excluded(path: str, patterns: list[str]) -> bool:
    return any(fnmatch.fnmatchcase(path, pattern[1:]) for pattern in patterns if pattern.startswith("!"))


def is_cost_path(path: str, patterns: list[str]) -> bool:
    """As bash's `[[ $path == $glob ]]`: `*` spans `/` too. A `!` glob beats every other."""
    listed = any(fnmatch.fnmatchcase(path, pattern) for pattern in patterns if not pattern.startswith("!"))
    return listed and not is_excluded(path, patterns)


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
    return LITERAL_OR_COMMENT.sub(lambda match: '""' if match.group(0)[0] in "\"'" else " ", source)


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


def excluded_pieces(root: Path, patterns: list[str]) -> dict[str, str]:
    """Each structure file a `!` glob takes off the list, by the id data and code name it with."""
    found: dict[str, str] = {}
    for file in sorted((root / DATA).glob("*/structure/**/*.nbt")):
        path = file.relative_to(root).as_posix()
        if is_excluded(path, patterns):
            namespace, _, name = file.relative_to(root / DATA).with_suffix("").as_posix().split("/", 2)
            found[f"{namespace}:{name}"] = path
    return found


def strings_of(value: object) -> list[str]:
    """Every string of a parsed JSON value, keys included."""
    if isinstance(value, str):
        return [value]
    if isinstance(value, dict):
        return [found for key, item in value.items() for found in [key, *strings_of(item)]]
    if isinstance(value, list):
        return [found for item in value for found in strings_of(item)]
    return []


def names_a_piece(source: str, pieces: dict[str, str]) -> bool:
    """A string literal of the code is a piece's id or path, or the start of one up to a folder."""
    names = set()
    for piece in pieces:
        namespace, _, name = piece.partition(":")
        folder = name.rpartition("/")[0] + "/"
        for form in (name, f"{name}.nbt", folder, f"structure/{name}.nbt", f"structure/{folder}"):
            names.update((form, f"{namespace}:{form}"))
        names.add(f"structure/{folder.rstrip('/')}")
    literals = (match.group(0) for match in LITERAL_OR_COMMENT.finditer(source))
    return any(literal[0] == '"' and literal.strip('"') in names for literal in literals)


def piece_loaders(root: Path, known: dict[str, str], pieces: dict[str, str]) -> set[str]:
    """The classes that name an excluded piece, and each class that calls one of them."""
    named = {p for p in known.values() if names_a_piece((root / p).read_text(encoding="utf-8"), pieces)}
    return named | {p for p in known.values() if callees(p, root, known) & named}


def exclusion_violations(root: Path, patterns: list[str], known: dict[str, str]) -> list[str]:
    """Where the reason for a `!` glob has stopped being true."""
    problems = [
        f"{COST_PATHS}: '{line}' is not '!{DATA}/<namespace>/structure/<folder>/*', the one exemption this test checks"
        for line in patterns
        if line.startswith("!") and not EXCLUSION.fullmatch(line)
    ]
    pieces = excluded_pieces(root, patterns)
    if not pieces:
        return problems
    for file in sorted((root / DATA).glob("**/*.json")):
        path = file.relative_to(root).as_posix()
        if is_cost_path(path, patterns):
            for text in strings_of(json.loads(file.read_text(encoding="utf-8"))):
                if text.removesuffix(".nbt") in pieces:
                    problems.append(
                        f"{path} names {text}, which {COST_PATHS} exempts as a piece no chunk places: drop the exemption"
                    )
    loaders = piece_loaders(root, known, pieces)
    # The exempt callees too: generation reaches them, so one that calls a loader places a piece from a chunk.
    reached = {path for path in known.values() if is_cost_path(path, patterns)} | exemptions(root)[0].keys()
    for path in sorted(reached & set(known.values())):
        hit = sorted(loaders & callees(path, root, known))
        if path in loaders:
            found = f"{path} names a piece that {COST_PATHS} exempts, or calls a class that does"
        elif hit:
            found = (
                f"{path} calls {', '.join(hit)}, which names a piece that {COST_PATHS} exempts or calls a class that does"
            )
        else:
            continue
        problems.append(
            f"{found}: if nothing a chunk reaches places a piece, move what it needs out of that class; otherwise drop"
            " the exemption"
        )
    return problems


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
    return problems + exclusion_violations(root, patterns, known)


def bash_answers(root: Path, paths: list[str]) -> list[bool]:
    """What the merge gate's `is_cost_path` says of each path, in the tree at `root`."""
    script = 'source "$1"; shift; for p; do if is_cost_path "$p"; then echo 1; else echo 0; fi; done'
    out = subprocess.run(
        ["bash", "-c", script, "bash", str(root / "tools/lib/cost-paths.sh"), *paths],
        capture_output=True,
        text=True,
        check=True,
    ).stdout.split()
    return [answer == "1" for answer in out]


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

    def test_only_the_colonys_pieces_owe_nothing(self) -> None:
        patterns = globs(ROOT)
        structure = f"{DATA}/deepcharter/structure"
        self.assertEqual([p for p in patterns if p.startswith("!")], [f"!{structure}/colony/*"])
        self.assertFalse(is_cost_path(f"{structure}/colony/gate.nbt", patterns))
        for path in (
            f"{structure}/halls/gate.nbt",
            f"{structure}/colony.nbt",
            f"{DATA}/minecraft/structure/colony/gate.nbt",
            f"{DATA}/deepcharter/worldgen/structure/colony/gate.json",
        ):
            self.assertTrue(is_cost_path(path, patterns), path)

    def test_the_exemption_guard_sees_the_colonys_loaders(self) -> None:
        known = classes(ROOT)
        loaders = piece_loaders(ROOT, known, excluded_pieces(ROOT, globs(ROOT)))
        for name in ("ColonyLayout", "ColonyBuilder", "FounderStatue"):
            self.assertIn(f"{PKG}/colony/{name}.java", loaders)

    def test_bash_and_python_answer_alike(self) -> None:
        structure = f"{DATA}/deepcharter/structure"
        paths = [
            f"{structure}/colony/gate.nbt",
            f"{structure}/colony/sub/gate.nbt",
            f"{structure}/halls/gate.nbt",
            f"{DATA}/minecraft/structure/colony/gate.nbt",
            f"{DATA}/deepcharter/worldgen/structure/colony/gate.json",
            f"{PKG}/layer/Zones.java",
            "README.md",
        ]
        patterns = globs(ROOT)
        self.assertEqual(bash_answers(ROOT, paths), [is_cost_path(path, patterns) for path in paths])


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
        self.assertEqual(violations(self.tree(files, [f"{PKG}/layer/*", f"{PKG}/ore/*"])), [])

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
        files = {
            f"{PKG}/layer/Gen.java": self.java("layer", "Gen", body, imports),
            f"{PKG}/ore/Chain.java": self.java("ore", "Chain", "record Band() {}"),
            f"{PKG}/pod/Pod.java": self.java("pod", "Pod", "static void make() {}"),
            f"{PKG}/sound/Bell.java": self.java("sound", "Bell", "static void ring() {}"),
        }
        self.assertEqual(self.called(files), [f"{PKG}/ore/Chain.java", f"{PKG}/pod/Pod.java", f"{PKG}/sound/Bell.java"])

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

    PIECES = [f"{DATA}/*/structure/*", f"{DATA}/*/worldgen/*", f"!{DATA}/deepcharter/structure/town/*"]
    PIECE = f"{DATA}/deepcharter/structure/town/gate.nbt"

    def test_worldgen_data_naming_an_excluded_piece_fails(self) -> None:
        for kind in ("structure", "template_pool", "processor_list", "feature"):
            path = f"{DATA}/deepcharter/worldgen/{kind}/x.json"
            named = '{"elements": [{"location": "deepcharter:town/gate"}]}'
            found = violations(self.tree({self.PIECE: "", path: named}, self.PIECES))
            self.assertEqual(len(found), 1, kind)
            self.assertIn(f"{path} names deepcharter:town/gate", found[0])
        other = '{"location": "deepcharter:halls/gate", "block": "deepcharter:town_relic"}'
        root = self.tree({self.PIECE: "", f"{DATA}/deepcharter/worldgen/feature/x.json": other}, self.PIECES)
        self.assertEqual(violations(root), [])

    def test_a_cost_path_that_loads_an_excluded_piece_fails(self) -> None:
        layout = self.java("colony", "Layout", 'static final String HANDS = "town/gate"; static void place() {}')
        builder = self.java("colony", "Builder", "static void build() { Layout.place(); }")
        files = {self.PIECE: "", f"{PKG}/colony/Layout.java": layout, f"{PKG}/colony/Builder.java": builder}
        gen = f"{PKG}/layer/Gen.java"
        cost = [*self.PIECES, gen]
        for body in (
            "void f() { io.github.pkeppeler.deepcharter.colony.Layout.place(); }",
            "void f() { io.github.pkeppeler.deepcharter.colony.Builder.build(); }",
            'String s = "deepcharter:town/gate";',
            'String s = "town/" + name;',
        ):
            root = self.tree({**files, gen: self.java("layer", "Gen", body)}, cost)
            self.assertTrue(any("class that does" in line for line in violations(root)), body)
        quiet = self.java("layer", "Gen", '/** "town/gate" */ String s = "town/layout.json";')
        self.assertEqual(violations(self.tree({**files, gen: quiet}, cost)), [])

    def test_an_exempt_callee_that_calls_a_loader_fails_and_a_loader_is_not_said_to_call_itself(self) -> None:
        colony = f"{PKG}/colony"
        files = {
            self.PIECE: "",
            f"{colony}/Layout.java": self.java("colony", "Layout", 'static final String P = "town/gate";'),
            f"{colony}/Builder.java": self.java("colony", "Builder", "static Object build() { return Layout.P; }"),
            f"{colony}/Site.java": self.java("colony", "Site", "static void load() { Builder.build(); }"),
            f"{PKG}/layer/Gen.java": self.java(
                "layer", "Gen", "void f() { io.github.pkeppeler.deepcharter.colony.Site.load(); }"
            ),
        }
        cost = [*self.PIECES, f"{PKG}/layer/Gen.java"]
        found = violations(self.tree(files, cost, [f"{colony}/Site.java  reads saved data only"]))
        self.assertEqual(len(found), 1, found)
        self.assertIn(f"{colony}/Site.java calls {colony}/Builder.java", found[0])
        self.assertIn("move what it needs out of that class; otherwise drop the exemption", found[0])
        own = violations(self.tree(files, [*cost, f"{colony}/Builder.java"], [f"{colony}/Layout.java  holds names only"]))
        self.assertTrue(any(line.startswith(f"{colony}/Builder.java names a piece") for line in own), own)
        self.assertFalse(any(f"{colony}/Builder.java calls {colony}/Builder.java" in line for line in own), own)

    def test_both_readers_keep_a_last_glob_with_no_newline(self) -> None:
        root = self.tree({"tools/lib/cost-paths.sh": (ROOT / "tools/lib/cost-paths.sh").read_text(encoding="utf-8")}, [])
        (root / COST_PATHS).write_text("src/a/*\n!src/a/b", encoding="utf-8")
        self.assertEqual(bash_answers(root, ["src/a/c", "src/a/b"]), [True, False])
        (root / COST_PATHS).write_text("src/a/*", encoding="utf-8")
        self.assertEqual(bash_answers(root, ["src/a/c"]), [is_cost_path("src/a/c", globs(root))])

    def test_an_exclusion_wider_than_one_namespaces_structure_folder_fails(self) -> None:
        for line in (f"!{DATA}/*/structure/town/*", f"!{DATA}/deepcharter/worldgen/*", f"!{PKG}/layer/*"):
            found = violations(self.tree({}, [line]))
            self.assertEqual(len(found), 1, line)
            self.assertIn("the one exemption this test checks", found[0])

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
