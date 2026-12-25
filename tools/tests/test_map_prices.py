"""A dollar figure in the feature map is a price of what its node stands for (#2432).

The map (docs/feature-map/map.json) writes prices as free text; balance/snapshot.txt holds every price of the game (#2315). A node's
prices are those of what it `covers`, and of what PRICED adds for a node that covers no priced thing. Any other figure fails, unless
NOT_PRICES says why it is none.

A node of a track names its tiers in order: the first figure of `drill-t2` is tier 2's, the second one tier 3's. The snapshot has what a
tier costs over the one below it, traded in; the map has the list price, so the trade-in is put back.

Not seen: a figure without a `$`, a price that a node leaves out, and two prices of one node in each other's place, but for a track's.
"""
import json
import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MAP = "docs/feature-map/map.json"
SNAPSHOT = "balance/snapshot.txt"
TUNING = "src/main/java/io/github/pkeppeler/deepcharter/upgrade/UpgradeTuning.java"

# Lines of the snapshot that a node quotes though it does not cover the thing.
PRICED = {
    "einsteinium": ["price catalyst einsteinium"],
    "first-colony-vault": ["income vault payroll"],
    "first-tow": ["income tow job"],
    "pod-paint": ["price repaint"],
    "restore-wreck": ["upgrade prospector restore"],
    "wreck-write-off": ["price write-off"],
    "engine-service": ["price soot service"],
    "coolant-canisters": ["price coolant canister"],
}

# Figures that are no price of the game: node, figure, why. One that no longer matches a figure, or that is a price now, fails.
# An UNBUILT one counts only while its node is planned or an idea: once it is built the game has a price, and the figure has to be it.
UNBUILT = "planned: the game does not have it yet, so the snapshot has no price"
NOT_PRICES = {
    ("emerald", "$20,000"): UNBUILT,
    ("ruby", "$32,000"): UNBUILT,
    ("rutherfordium", "$50,000"): UNBUILT,
    ("dubnium", "$80,000"): UNBUILT,
    ("seaborgium", "$125,000"): UNBUILT,
    ("amazonite", "$250,000"): UNBUILT,
    ("map-x-ray", "$50,000"): UNBUILT,
}

FIGURE = re.compile(r"\$\s?\d[\d,.]*\w*")
TIER = re.compile(r"upgrade (\w+) (\d+)")


def figures(text: str) -> list[str]:
    return [figure.rstrip(".,") for figure in FIGURE.findall(text)]


def shown(dollars: int) -> str:
    return f"${dollars:,}"


def dollars(figure: str) -> int:
    return int(figure[1:].replace(",", ""))


def trade_in_share(java: str) -> float:
    found = re.search(r"DEFAULT = new UpgradeTuning\(\s*defaultTracks\(\),\s*([\d.]+),", java)
    if not found:
        raise AssertionError(f"{TUNING} no longer has the trade-in share after defaultTracks(): read it from where it is now")
    return float(found.group(1))


class Prices:
    def __init__(self, snapshot: str, share: float):
        self.lines: dict[str, list[str]] = {}
        self.tracks: dict[str, dict[int, int]] = {}
        parts = set(re.findall(r"^part (\w+): ", snapshot, re.MULTILINE))
        for line in snapshot.splitlines():
            name, _, rest = line.partition(": ")
            kind = name.partition(" ")[0]
            if kind not in ("ore", "find", "price", "income", "upgrade"):
                continue
            tier = TIER.fullmatch(name)
            # Only a part is traded in: a suit tier's line is its list price.
            if tier and tier.group(1) in parts:
                net = dollars(figures(rest)[0])
                tiers = self.tracks.setdefault(tier.group(1), {})
                number = int(tier.group(2))
                tiers[number] = net + int(tiers.get(number - 1, 0) * share)
            elif amounts := figures(rest):
                self.lines[name] = amounts
        outpost = re.search(r"^income outpost: pays (\d+)% ", snapshot, re.MULTILINE)
        if not self.tracks or not outpost:
            raise AssertionError(f"{SNAPSHOT} has no upgrade line or no outpost line: this check reads the wrong words")
        self.outpost = {
            name: shown(dollars(sale[0]) * int(outpost.group(1)) // 100)
            for name, sale in self.lines.items()
            if name.startswith(("ore ", "find "))
        }

    def names(self, cover: str) -> list[str]:
        """The lines of the snapshot that price what a `covers` entry names."""
        thing = cover.partition(":")[2]
        words = thing.replace("_", " ")
        wanted = [
            f"ore {thing.removesuffix('_ore')}",
            f"find {thing.removesuffix('_find')}",
            f"price {thing}",
            f"price {words}",
            f"price fuse {thing.removesuffix('_fuse')}",
            f"upgrade {thing} restore",
        ]
        return [name for name in wanted if name in self.lines]


def track_of(node: dict, by_id: dict[str, dict]) -> tuple[str, int] | None:
    """The track of a node and the tier its first figure is for: `drill-t2` is of the track that `drill-t1` or `drill` covers."""
    base, _, tier = node["id"].rpartition("-t")
    stem = base if tier.isdigit() else node["id"]
    for holder in (node, by_id.get(f"{stem}-t1"), by_id.get(stem)):
        for cover in (holder or {}).get("covers", []):
            if cover.startswith("track:"):
                return cover.partition(":")[2], int(tier) if tier.isdigit() else 1
    return None


def problems(nodes: list[dict], prices: Prices, priced: dict[str, list[str]], not_prices: dict[tuple[str, str], str]) -> list[str]:
    by_id = {node["id"]: node for node in nodes}
    found = []
    used_marks, used_lines = set(), set()
    marks = {
        (name, figure)
        for (name, figure), why in not_prices.items()
        if why != UNBUILT or by_id.get(name, {}).get("status") in ("planned", "idea")
    }
    for node in nodes:
        name = node["id"]
        covered = [line for cover in node.get("covers", []) for line in prices.names(cover)]
        lines = list(dict.fromkeys(covered + priced.get(name, [])))
        right = {price: line for line in lines for price in prices.lines.get(line, [])}
        track = track_of(node, by_id)
        tiers = prices.tracks.get(track[0], {}) if track else {}
        at = track[1] if track else 0
        said = figures(f"{node['title']} {node['summary']}")
        # Only beside the colony's price: alone, 80% of a new price can round to the old one.
        right |= {prices.outpost[line]: line for line in lines if line in prices.outpost and prices.lines[line][0] in said}
        for figure in said:
            if figure in right:
                used_lines.add((name, right[figure]))
                continue
            tier = tiers.get(at)
            if tier is not None and figure == shown(tier):
                at += 1
            elif (name, figure) in marks:
                used_marks.add((name, figure))
            elif track and figure in [shown(price) for number, price in tiers.items() if track[1] <= number < at]:
                found.append(f"node {name} says {figure} twice: a track's node names the price of each tier once, in order")
            else:
                known = [f"{line} {' or '.join(prices.lines.get(line, []))}" for line in lines]
                if track:
                    known.append(f"{track[0]} tier {at} {shown(tier)}" if tier is not None else f"{track[0]} has no tier {at}")
                    at += 1
                found.append(f"node {name} says {figure}: {'; '.join(known) or 'it covers nothing with a price'}")
    for name, lines in priced.items():
        for line in lines:
            if line not in prices.lines:
                found.append(f"PRICED {name}: {SNAPSHOT} has no line '{line}'")
            elif (name, line) not in used_lines:
                found.append(f"PRICED {name}: the node no longer names the price of '{line}'")
    for name, figure in not_prices.keys() - used_marks:
        found.append(f"NOT_PRICES {name} {figure}: the node no longer says it, it is a price of the node now, or the node is built")
    return found


class TheMap(unittest.TestCase):
    def test_every_figure_is_a_price_of_its_node(self):
        prices = Prices((ROOT / SNAPSHOT).read_text(encoding="utf-8"), trade_in_share((ROOT / TUNING).read_text(encoding="utf-8")))
        graph = json.loads((ROOT / MAP).read_text(encoding="utf-8"))
        ladders = [{"id": f"ladder {ladder['id']}", "title": ladder["title"], "summary": ladder["description"]} for ladder in graph["ladders"]]
        found = problems(graph["nodes"] + ladders, prices, PRICED, NOT_PRICES)
        hint = f"\nRight the figure in {MAP}, or name its line in PRICED or its reason in NOT_PRICES (tools/tests/test_map_prices.py)."
        self.assertEqual([], found, "\n".join(found) + hint)


SAMPLE = """income outpost: pays 80% of the colony's price
ore ironium: sells for $30, weighs 5
part locator: 0, 1, 2 from stock to tier 2
find fossils: sells for $2,300, weighs 25
price repaint: $25
price dynamite: $120
price fuse brickworks: $100
price rescue tug: $100
upgrade locator 1: $400, solo 65 min
upgrade locator 2: $1,400, solo 105 min
upgrade suit_heat 1: $450, solo 65 min
upgrade suit_heat 2: $1,100, an extra
upgrade badger restore: $8,000, solo 260 min
"""


class TheCheck(unittest.TestCase):
    def check(self, *nodes, snapshot=SAMPLE, priced=None, not_prices=None, status="built"):
        made = [
            {"id": i, "title": "", "summary": summary, "status": status, **({"covers": covers} if covers else {})}
            for i, summary, covers in nodes
        ]
        return problems(made, Prices(snapshot, 0.25), priced or {}, not_prices or {})

    LOCATOR = [("wreck-locator-t1", "$400.", ["track:locator"]), ("wreck-locator-t2", "Farther. $1,500.", None)]

    def test_the_prices_of_every_kind_of_node_pass(self):
        self.assertEqual(
            [],
            self.check(
                *self.LOCATOR,
                ("iron", "$30 an ore", ["item:ironium", "block:ironium_ore"]),
                ("fossils", "$2,300 each, $1,840 at an outpost", ["block:fossils_find"]),
                ("dynamite", "$120, one early run", ["consumable:dynamite"]),
                ("fuse", "for $100.", ["item:brickworks_fuse"]),
                ("tug", "A $100 pod", ["entity:rescue_tug"]),
                ("badger", "Restored for $8,000", ["entity:badger"]),
            ),
        )

    def test_the_locators_old_prices_fail_with_the_right_ones(self):
        old = [("wreck-locator-t1", "$600 at the terminal.", ["track:locator"]), ("wreck-locator-t2", "$2,000.", None)]
        self.assertEqual(
            ["node wreck-locator-t1 says $600: locator tier 1 $400", "node wreck-locator-t2 says $2,000: locator tier 2 $1,500"],
            self.check(*old),
        )

    def test_an_outposts_price_counts_only_beside_the_colonys(self):
        iron = ("iron", "$30 an ore", ["item:ironium"])
        self.assertEqual(1, len(self.check(iron, snapshot=SAMPLE.replace("sells for $30", "sells for $38"))))

    def test_a_price_that_moves_in_the_snapshot_fails(self):
        self.assertEqual(
            ["node wreck-locator-t2 says $1,500: locator tier 2 $1,600"],
            self.check(*self.LOCATOR, snapshot=SAMPLE.replace("$1,400", "$1,500")),
        )

    def test_a_node_names_its_tiers_in_order(self):
        node = ("wreck-locator", "Tiers are {} and {}.", ["track:locator"])
        self.assertEqual([], self.check((node[0], node[1].format("$400", "$1,500"), node[2])))
        self.assertEqual(2, len(self.check((node[0], node[1].format("$1,500", "$400"), node[2]))))
        self.assertIn("locator has no tier 3", self.check((node[0], "$400, $1,500, $9", node[2]))[0])

    def test_a_figure_of_a_node_with_no_priced_thing_fails(self):
        self.assertEqual(["node paint says $25: it covers nothing with a price"], self.check(("paint", "A repaint is $25.", None)))
        self.assertEqual([], self.check(("paint", "A repaint is $25.", None), priced={"paint": ["price repaint"]}))

    def test_a_figure_written_short_is_no_price(self):
        self.assertEqual(1, len(self.check(("badger", "About $8k", ["entity:badger"]))))

    def test_a_marked_figure_passes_and_a_stale_mark_fails(self):
        mark = {("haul", "$1,100"): "a typical haul"}
        self.assertEqual([], self.check(("haul", "A dive brings $1,100.", None), not_prices=mark))
        self.assertIn("NOT_PRICES haul $1,100", self.check(("haul", "A dive brings $900.", None), not_prices=mark)[1])
        # Built since: the figure is a price now, so the mark goes.
        self.assertIn("NOT_PRICES tug $100", self.check(("tug", "$100", ["entity:rescue_tug"]), not_prices={("tug", "$100"): "planned"})[0])

    def test_a_planned_things_mark_ends_when_it_is_built(self):
        planned = ("ruby", "$32,000 an ore", ["item:ruby"])
        mark = {("ruby", "$32,000"): UNBUILT}
        self.assertEqual([], self.check(planned, not_prices=mark, status="planned"))
        for status in ("in-progress", "built"):
            with self.subTest(status):
                found = self.check(planned, snapshot=SAMPLE + "ore ruby: sells for $30,000, weighs 5\n", not_prices=mark, status=status)
                self.assertEqual("node ruby says $32,000: ore ruby $30,000", found[0])
                self.assertIn("or the node is built", found[1])

    def test_a_suit_tier_is_quoted_at_its_own_line_with_nothing_traded_in(self):
        suit = {"suits": ["upgrade suit_heat 2"]}
        self.assertEqual([], self.check(("suits", "Tier 2 is $1,100.", None), priced=suit))
        self.assertEqual("node suits says $1,212: upgrade suit_heat 2 $1,100", self.check(("suits", "$1,212.", None), priced=suit)[0])

    def test_a_tier_named_twice_says_so(self):
        self.assertEqual(
            ["node wreck-locator-t1 says $400 twice: a track's node names the price of each tier once, in order"],
            self.check(("wreck-locator-t1", "$400 (yes, $400).", ["track:locator"])),
        )

    def test_a_stale_line_of_priced_fails(self):
        self.assertIn("no longer names", self.check(("paint", "Free.", None), priced={"paint": ["price repaint"]})[0])
        self.assertIn("has no line", self.check(("paint", "Free.", None), priced={"paint": ["price respray"]})[0])


if __name__ == "__main__":
    unittest.main()
