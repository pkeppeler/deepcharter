#!/usr/bin/env python3
"""Which bands of the campaign world a change can make dearer to generate (#2451, ADR 0124).

Usage: tools/py tools/cost_reach.py <base rev> <branch rev>
       tools/py tools/cost_reach.py --covers "<band> ..." <base rev> <branch rev>
       tools/py tools/cost_reach.py --dirty <branch rev>
       tools/py tools/cost_reach.py --worlds <rev>
       tools/py tools/cost_reach.py --table

The first prints `<window world>\\t<reached|not reached>\\t<why>` for each band, which tools/cost-pair.sh measures and
tools/cost_pair.py judges by. --covers exits 0 when the bands named (`layer_1`, a window's world without `campaign_`)
hold every band reached, else 1 naming the missing ones: the merge gate asks it of a body line. --dirty prints every
band as reached, for a branch tree with uncommitted changes, which no commit shows. --worlds prints each world that the
commit's CampaignCostTest declares, one a line. --table prints what this
checkout's files reach, one a line, which is committed as src/gametest/resources/cost-reach.tsv: CostReachTest holds what
the running game resolves for each window against it, so the walk below is not its own judge.

Too wide costs an hour of measuring; too narrow lets a dearer band through. So every rule here fails wide:

- The walk starts at each window's world (the entry in the test preset, its dimension type, its generator) and follows
  EVERY string of every file it reads, keys too, that is the id of a worldgen or structure file or of a tag, whatever the
  field is called and whichever folders hold the id. A new kind of reference is followed without this file knowing it.
  It narrows in two places only. A field called `noise` names a noise when there is one of that id. The biomes of
  `deepcharter:bands` are kept to the window's rows; another biome source, a key it does not know in that one, or an
  edge off the 16-block grid keeps them all.
- Vanilla carves every chunk of every world from the biome at y 0 (NoiseBasedChunkGenerator, 26.3), whatever rows the
  world has. So a carver, and all it names, is in every window.
- A biome is its own band's alone only while nothing but its `features` differ. Any other key, and a biome added or
  dropped, reaches every band: carving reads the biome at y 0, and the surface rules blur a band's edge into the next.
  One that differs only in keys no generating chunk reads (tools/cost_inert.py) reaches nothing.
- Both trees are walked, so a file only the base refers to, a deleted or a renamed one counts.
- A changed file reaches every band when the walk places it in no window, when it is no JSON (a structure's own
  references are not read), when it is a tag (Java names tags) or lies outside the mod's own namespaces (a vanilla
  file, which is not read here, may name it), and so does a Java cost path, a mixin, the build, or what does the
  measuring (WIDE). So does any change when either tree cannot be read.
- A placed feature is seeded by its place among the features of EVERY biome (ADR 0015). A change that moves or drops a
  line of campaign_decoration_steps.tsv, which CampaignDecorationStepsTest keeps true, grows other things in other
  bands, so it reaches them all.
- A change that touches no generation file at all is measured whole: no verdict stands on nothing.

A data folder in PLAY is read at play time only. One that is neither there nor walked reaches every band.
Java outside tools/cost-paths.txt reaches none: test_cost_paths.py holds that list to all that generation calls.
"""

import fnmatch
import json
import re
import subprocess
import sys
from collections import deque
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # tools/py runs isolated (-I)

import cost_inert  # noqa: E402
import semantic_diff  # noqa: E402

ROOT = Path(__file__).resolve().parents[1]
DATA = re.compile(r"src/(main|gametest)/resources/data/([^/]+)/(.+)")
OWN = ("deepcharter", "deepcharter-test")
# The folders of a namespace that generation reads.
GENERATION = ("worldgen/", "dimension/", "dimension_type/", "structure/", "tags/block/", "tags/fluid/", "tags/worldgen/")
# The folders no generating chunk reads.
PLAY = (
    "advancement/", "loot_table/", "recipe/", "damage_type/", "pod_fuel/", "deepcharter/handbook_chapter/", "colony/", "start_stages.json",
    "tags/item/", "tags/entity_type/", "tags/damage_type/",
    # The test mod's own.
    "gametest/", "test_environment/", "layer_concepts/", "salvage_prefab_concepts/",
)
TEST_JAVA = "src/gametest/java/io/github/pkeppeler/deepcharter/test"
PRESET = "src/gametest/templates/world_preset/flat_all_dimensions.json"
COST_TEST = f"{TEST_JAVA}/CampaignCostTest.java"
STEPS = "src/gametest/resources/campaign_decoration_steps.tsv"
BIOME = re.compile(r"src/(?:main|gametest)/resources/data/[^/]+/worldgen/biome/.+\.json")
# What reaches every band though the walk never meets it, by glob (`*` spans `/`), with why.
WIDE = {
    "src/main/java/*/mixin/*": "a mixin can change any code of the game",
    "*.mixins.json": "it names the mixins",
    "src/*/resources/fabric.mod.json": "it names what the game loads",
    "*.accesswidener": "it changes the game's classes",
    "*.classtweaker": "it changes the game's classes",
    "*.gradle.kts": "it is the build",
    "gradle.properties": "it is the build",
    "gradle/libs.versions.toml": "it is the game's and the libraries' versions",
    "gradle/wrapper/*": "it is the build",
    "*.lockfile": "it is the libraries' versions",
    PRESET: "it holds the windows' worlds",
    COST_TEST: "it does the measuring",
    f"{TEST_JAVA}/support/ColumnCost.java": "it does the measuring",
    f"{TEST_JAVA}/support/BandCost.java": "it does the measuring",
    f"{TEST_JAVA}/support/FarChunks.java": "it does the measuring",
    f"{TEST_JAVA}/support/TestLevels.java": "it does the measuring",
    f"{TEST_JAVA}/mixin/*": "a mixin can change any code of the game",
    "tools/cost-run.sh": "it does the measuring",
    # Read from this checkout, not from the trees judged, so a tree that changes it is not narrowed by it at all.
    "tools/cost-paths.txt": "it says which Java generation runs",
}
WINDOW = re.compile(r'^\s*(?:private static final .*)?new Window\([^,"]+,\s*"([a-z0-9_]+)",\s*"([a-z0-9_]+)"\)', re.M)
# A world that is no window's: the reference and its floor.
WORLD_CONSTANT = re.compile(r'static final String [A-Z_]+ = "([a-z0-9_]+)"')
PREFIX = "campaign_"
EVERY = "every"
UNPLACED = "the walk finds it in no window's world"


class Unreadable(Exception):
    """A tree the walk cannot read; the message says what."""


class GitTree:
    """A commit's files, each path to its mode and blob."""

    def __init__(self, rev):
        self.entries = {}
        for row in git("ls-tree", "-r", "-z", "--full-tree", rev).split(b"\0"):
            if row:
                meta, path = row.split(b"\t", 1)
                mode, _, blob = meta.decode().split(" ")
                self.entries[path.decode("utf-8", "surrogateescape")] = (mode, blob)
        self._text = {}

    def preload(self, paths):
        """Reads many files in one git call."""
        paths = [p for p in paths if p in self.entries and p not in self._text]
        out = git("cat-file", "--batch", stdin="".join(f"{self.entries[p][1]}\n" for p in paths).encode())
        for path in paths:
            header, out = out.split(b"\n", 1)
            size = int(header.split(b" ")[2])
            self._text[path], out = out[:size], out[size + 1 :]

    def read(self, path):
        self.preload([path])
        return self._text[path].decode("utf-8")


class FolderTree:
    """A checkout's files as they stand; entries hold no blob, so it is walked, never compared."""

    def __init__(self, root):
        self.root = Path(root)
        self.entries = {p.relative_to(self.root).as_posix(): None for p in (self.root / "src").rglob("*") if p.is_file()}

    def preload(self, paths):
        pass

    def read(self, path):
        return (self.root / path).read_text(encoding="utf-8")


def git(*args, stdin=None):
    done = subprocess.run(["git", *args], input=stdin, capture_output=True, check=False)
    if done.returncode:
        raise Unreadable(f"git {args[0]}: {done.stderr.decode(errors='replace').strip()}")
    return done.stdout


def strings(value, field=""):
    """Every string in a JSON value with the field it stands in, the keys of its objects too."""
    if isinstance(value, str):
        yield field, value
    elif isinstance(value, dict):
        for key, inner in value.items():
            yield "", key
            yield from strings(inner, key)
    elif isinstance(value, list):
        for inner in value:
            yield from strings(inner, field)


def named_id(text):
    """The full id a string would name: `minecraft:` when it has no namespace, with its `#` if it is a tag's."""
    mark, rest = ("#", text[1:]) if text.startswith("#") else ("", text)
    return mark + (rest if ":" in rest else f"minecraft:{rest}")


def windows_of(tree):
    """Each window's world to its floor's, from CampaignCostTest."""
    if COST_TEST not in tree.entries:
        return {}
    return dict(WINDOW.findall(tree.read(COST_TEST)))


def declared_worlds(tree):
    """Every world CampaignCostTest declares: each window's two, and each world-name constant."""
    if COST_TEST not in tree.entries:
        raise Unreadable(f"no {COST_TEST}")
    windows = windows_of(tree)
    return [*windows, *windows.values(), *WORLD_CONSTANT.findall(tree.read(COST_TEST))]


class Walk:
    """What each window's world of one tree is made of: `parents[window][path]` is the file that led to `path`."""

    def __init__(self, tree):
        self.tree = tree
        self.windows = windows_of(tree)
        if not self.windows:
            raise Unreadable(f"no `new Window(<band>, \"<world>\", \"<floor>\")` in {COST_TEST}")
        self.by_id = {}
        shared = {}
        for path in sorted(tree.entries):
            match = DATA.fullmatch(path)
            if not match:
                continue
            _, namespace, inner = match.groups()
            folder, _, rest = inner.partition("/")
            if folder == "worldgen":
                _, _, rest = rest.partition("/")
                self._name(f"{namespace}:{rest}", path)
                # Read for every world whatever names it: the structure sets, and what replaces a vanilla file.
                if namespace not in OWN or inner.startswith("worldgen/structure_set/"):
                    shared[path] = "a file read for every world"
                elif inner.startswith("worldgen/carver/"):
                    shared[path] = "vanilla carves every world from the biome at y 0"
            elif folder == "structure":
                self._name(f"{namespace}:{rest}", path)
            elif folder == "tags" and inner.startswith(GENERATION):
                _, _, rest = rest.partition("/")
                if inner.startswith("tags/worldgen/"):
                    _, _, rest = rest.partition("/")
                self._name(f"#{namespace}:{rest}", path)
        tree.preload([p for paths in self.by_id.values() for p in paths if p.endswith(".json")])
        self.parents = {}
        for window, floor in self.windows.items():
            seen = self.parents[window] = {}
            for path, why in shared.items():
                self._follow(seen, [path], why)
            for world in (window, floor):
                self._world(seen, world)

    def _name(self, name, path):
        self.by_id.setdefault(name.rsplit(".", 1)[0], []).append(path)

    def _json(self, path):
        try:
            return json.loads(self.tree.read(path))
        except (KeyError, OSError):
            raise Unreadable(f"no {path}") from None
        except ValueError as e:
            raise Unreadable(f"{path} is no JSON: {e}") from None

    def _follow(self, seen, paths, parent):
        queue = deque((path, parent) for path in paths)
        while queue:
            path, parent = queue.popleft()
            if path in seen:
                continue
            seen[path] = parent
            if path.endswith(".json"):
                queue.extend((p, path) for p in self._named(self._json(path)))

    def _named(self, value):
        found = []
        for field, text in strings(value):
            paths = self.by_id.get(named_id(text), ())
            # A `noise` field names a noise, so when there is one of that id it is no biome or feature of the same id.
            noises = [p for p in paths if field == "noise" and "/worldgen/noise/" in p]
            found.extend(noises or paths)
        return found

    def _world(self, seen, world):
        preset = self._json(PRESET)
        try:
            entry = dict(preset["dimensions"][f"deepcharter:{world}"])
            source = PRESET
            if "$from" in entry:
                namespace, name = entry.pop("$from").split(":")
                source = f"src/main/resources/data/{namespace}/dimension/{name}.json"
                seen.setdefault(source, PRESET)
                entry = {**self._json(source), **entry}
            namespace, name = named_id(entry["type"]).split(":")
            types = [
                path
                for side in ("main", "gametest")
                if (path := f"src/{side}/resources/data/{namespace}/dimension_type/{name}.json") in self.tree.entries
            ]
            if len(types) != 1:
                raise Unreadable(f"{world}'s dimension type {entry['type']} is {len(types)} files")
            rows = self._json(types[0])
            seen.setdefault(types[0], source)
            low, high = int(rows["min_y"]), int(rows["min_y"]) + int(rows["height"])
            generator = dict(entry.pop("generator"))
            biomes = biomes_in(generator.pop("biome_source"), low, high)
        except (KeyError, TypeError, ValueError, AttributeError) as e:
            raise Unreadable(f"{world}'s world does not read as one: {e!r}") from None
        # The rows alone of the type: its other fields are how a level looks and plays, and the file is a window's own.
        self._follow(seen, self._named([entry, generator]), source)
        self._follow(seen, self._named(biomes), f"the biomes of rows {low} to {high - 1}")


def biomes_in(source, low, high):
    """What the biome source names for the rows from `low` up to `high`: the whole of it unless each part is known."""
    known = {"type", "surface_min_y", "surface", "layers", "unbuilt"}
    layers = source.get("layers")
    if source.get("type") != "deepcharter:bands" or set(source) != known:
        return source
    spans = []
    for layer in layers:
        if not {"min_y", "height", "biomes"} <= set(layer) <= {"min_y", "height", "biomes", "floor_crust"}:
            return source
        spans.append((layer["min_y"], layer["min_y"] + layer["height"], layer["biomes"]))
    surface = source["surface_min_y"]
    if any(edge % 16 for edge in (low, high, surface, *(e for span in spans for e in span[:2]))):
        return source
    held = [source["surface"]] if high > surface else []
    unbuilt = min(high, surface) - low
    for bottom, top, biomes in spans:
        overlap = min(high, top) - max(low, bottom)
        if overlap > 0:
            held.append(biomes)
            unbuilt -= overlap
    return [*held, source["unbuilt"]] if unbuilt > 0 else held


def biome_change(path, base, branch):
    """What a changed biome file changes: None for keys that no generating chunk reads (tools/cost_inert.py has the list),
    `features`, or why it is more than its own band's."""
    if path not in base.entries or path not in branch.entries:
        return "a biome added or dropped"
    differ = cost_inert.differing_keys(path, base.read(path), branch.read(path))
    if not differ or differ == {"features"}:
        return "features" if differ else None
    if "carvers" in differ:
        return "its `carvers` differ, and vanilla carves every world from the biome at y 0"
    return f"its `{min(differ - {'features'})}` differs, and generation reads a biome outside its own rows too"


def cost_globs():
    lines = (ROOT / "tools/cost-paths.txt").read_text(encoding="utf-8").splitlines()
    return [line for line in lines if line.strip() and not line.startswith("#")]


def is_listed(path, globs):
    """As is_cost_path in tools/lib/cost-paths.sh. An `!` glob gives None: a file no chunk places."""
    if any(fnmatch.fnmatchcase(path, g[1:]) for g in globs if g.startswith("!")):
        return None
    return any(fnmatch.fnmatchcase(path, g) for g in globs)


def places(path, walks, globs):
    """What `path` reaches: None for nothing, (EVERY, why) or (the windows, None)."""
    listed = is_listed(path, globs)
    if listed is None:
        return None
    for glob, why in WIDE.items():
        if fnmatch.fnmatchcase(path, glob):
            return EVERY, why
    match = DATA.fullmatch(path)
    if not match:
        return (EVERY, "it is code that generation runs") if listed else None
    _, namespace, inner = match.groups()
    if inner.startswith(PLAY):
        return None
    if not inner.startswith(GENERATION):
        return EVERY, "it is in a data folder the walk does not know"
    if not path.endswith(".json"):
        return EVERY, "it is no JSON, so what it refers to is not read"
    if inner.startswith("tags/"):
        return EVERY, "it is a tag, which Java reads by name"
    if namespace not in OWN:
        return EVERY, "a vanilla file, which the walk does not read, may name it"
    held = {window for walk in walks for window, seen in walk.parents.items() if path in seen}
    return (held, None) if held else (EVERY, UNPLACED)


def chain(path, window, walks):
    """How a window's world comes to a file: the file, what names it, and so on up."""
    seen = next(w.parents[window] for w in walks if path in w.parents.get(window, {}))
    links = [path]
    while links[-1] in seen:
        links.append(seen[links[-1]])
    return " <- ".join(re.sub(r"^src/(main|gametest)/resources/data/", "", link) for link in links)


def moved_steps(base, branch):
    """A placed feature the branch moved or dropped in its decoration step, or None."""
    lines = [
        [x for x in t.read(STEPS).splitlines() if x and not x.startswith("#")] if STEPS in t.entries else []
        for t in (base, branch)
    ]
    return next((x for x in lines[0] if x not in lines[1]), None)


def reach(base, branch):
    """Each window's world of the two trees to (whether the change reaches it, why)."""
    windows = {**windows_of(base), **windows_of(branch)}
    if not windows:
        raise Unreadable(f"no window's world in {COST_TEST}")

    def all_of(why):
        return {window: (True, why) for window in windows}

    changed = sorted(
        path for path in {*base.entries, *branch.entries} if base.entries.get(path) != branch.entries.get(path)
    )
    try:
        walks = [Walk(base), Walk(branch)]
        moved = moved_steps(base, branch)
        biomes = {path: biome_change(path, base, branch) for path in changed if BIOME.fullmatch(path)}
    except (Unreadable, UnicodeDecodeError, semantic_diff.Void) as e:
        return all_of(f"every band: a tree cannot be read: {e}")
    if moved:
        return all_of(f"every band: a placed feature moved in {STEPS} ({' '.join(moved.split())}), which reseeds it")
    globs = cost_globs()
    reached = {window: [] for window in windows}
    count = 0
    for path in changed:
        biome = biomes.get(path, "features")
        if biome is None:
            continue
        found = places(path, walks, globs)
        if found is None:
            continue
        held, why = found
        if held != EVERY and biome != "features":
            held, why = EVERY, biome
        if held == EVERY:
            return all_of(f"every band: {path}: {why}")
        count += 1
        for window in held:
            reached[window].append(path)
    if not count:
        return all_of("every band: the change touches no file that generation reads, so nothing narrows it")
    out = {}
    for window, paths in reached.items():
        if paths:
            more = f" (and {len(paths) - 1} more)" if len(paths) > 1 else ""
            out[window] = True, chain(paths[0], window, walks) + more
        else:
            out[window] = False, f"none of the {count} changed generation files is in its world"
    return out


def table(tree):
    """What each file reaches alone, for src/gametest/resources/cost-reach.tsv. A file in no window's world reaches every
    band too, but says `unplaced`: one that the game does read there is a reference the walk lost, and fails."""
    walk = Walk(tree)
    globs = cost_globs()
    lines = [
        "# What a change to each generation file reaches (tools/cost_reach.py, #2451), held against the running game by",
        "# CostReachTest. Generated: tools/py tools/cost_reach.py --table > src/gametest/resources/cost-reach.tsv",
    ]
    for path in sorted(tree.entries):
        match = DATA.fullmatch(path)
        found = places(path, [walk], globs) if match and match[3].startswith(GENERATION) else None
        if found is None or (found[0] == EVERY and match[1] == "gametest"):
            continue
        if found[0] == EVERY:
            bands = "unplaced" if found[1] == UNPLACED else EVERY
        else:
            bands = " ".join(w.removeprefix(PREFIX) for w in walk.windows if w in found[0])
        lines.append(f"{path}\t{bands}")
    return "\n".join(lines) + "\n"


def main(argv):
    args = argv[1:]
    try:
        if args == ["--table"]:
            sys.stdout.write(table(FolderTree(ROOT)))
            return 0
        if len(args) == 2 and args[0] == "--dirty":
            for window in windows_of(GitTree(args[1])):
                print(f"{window}\treached\tevery band: the branch tree has uncommitted changes, which no commit shows")
            return 0
        if len(args) == 2 and args[0] == "--worlds":
            print("\n".join(declared_worlds(GitTree(args[1]))))
            return 0
        named = None
        if len(args) == 4 and args[0] == "--covers":
            named = set(args[1].split())
            args = args[2:]
        if len(args) != 2 or args[0].startswith("-"):
            print("usage: tools/py tools/cost_reach.py [--covers \"<band> ...\"] <base rev> <branch rev> | --dirty <rev> | --worlds <rev> | --table", file=sys.stderr)
            return 2
        found = reach(GitTree(args[0]), GitTree(args[1]))
    except (Unreadable, UnicodeDecodeError) as e:
        print(f"cost_reach.py: {e}", file=sys.stderr)
        return 2
    if named is None:
        for window, (is_reached, why) in found.items():
            print(f"{window}\t{'reached' if is_reached else 'not reached'}\t{why}")
        return 0
    missing = [(w, why) for w, (is_reached, why) in found.items() if is_reached and w.removeprefix(PREFIX) not in named]
    for window, why in missing:
        print(f"{window.removeprefix(PREFIX)} ({why})")
    return 1 if missing else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
