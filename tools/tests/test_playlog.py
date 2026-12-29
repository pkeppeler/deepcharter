"""`tools/playlog.py` reads the server's play log (#2317) and prints what a playtest says about the balance model."""
import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))

import playlog  # noqa: E402


def dive(player: int, minutes: float, seconds: int, **more: object) -> dict:
    line = {
        "v": 1,
        "type": "dive",
        "player": player,
        "crew": [],
        "minutes": minutes,
        "start_minutes": minutes - seconds / 60,
        "seconds": seconds,
        "chassis": "mole",
        "parts": {},
        "layer": 1,
        "zone": "stone_benches",
        "depth": 90,
        "litres": 12.5,
        "hull": {},
        "ores": {"ironium": 4},
        "dollars": 300,
        "carried": 0,
        "ended": "weight",
        "result": "sale",
    }
    line.update(more)
    return line


def purchase(player: int, minutes: float, what: str, price: int, kind: str = "part") -> dict:
    return {"v": 1, "type": "purchase", "player": player, "minutes": minutes, "kind": kind, "what": what,
            "price": price, "account": 40}


SAMPLE = [
    dive(1, 8.0, 180),
    dive(2, 12.0, 120, dollars=100, hull={"lava": 20.0}, ended="turned_back"),
    purchase(1, 9.0, "drill_1", 200),
    purchase(1, 9.5, "fuel_pump/fill_fuel", 27, kind="other"),
    dive(1, 14.0, 240, hull={"lava": 5.0, "gas_blast": 40.0}, dollars=0, ended="wreck", result="wreck"),
    {"v": 1, "type": "loss", "player": 1, "minutes": 14.0, "chassis": "mole", "parts": {}, "layer": 1,
     "zone": "stone_benches", "depth": 90, "at_home": False, "dollars_lost": 60},
    {"v": 1, "type": "back", "player": 1, "minutes": 20.0, "chassis": "mole", "layer": 1, "zone": "stone_benches",
     "at_home": False, "outcome": "restored", "dollars": 100, "after_minutes": 6.0},
    dive(1, 25.0, 300),
    purchase(2, 30.0, "drill_1", 200),
    purchase(1, 40.0, "cargo_bay_1", 200),
    {"v": 1, "type": "purchase", "kind": "other", "what": "other", "price": 8, "account": 1},
]

def session(player: int, start: float, end: float, last: str, account: int = 900, **more: object) -> dict:
    line = {"v": 1, "type": "session", "player": player, "start_minutes": start, "minutes": end, "layer": 1,
            "zone": "stone_benches", "account": account, "debt": 0, "chassis": "mole", "parts": {}, "last": last}
    if last != "none":
        line["after_minutes"] = 2.0
    line.update(more)
    return line


SNAPSHOT = """\
# a comment
upgrade drill 2: $900, solo 9 min
upgrade drill 1: $200, solo 6 min (5 to 7), straight down 3, crew of 4 first 6, all 6, straight down 3
upgrade cargo_bay 1: $200, solo 3 min (2 to 3), straight down 3, crew of 4 first 3, all 6, straight down 3
dive stone_benches: 3.8 minutes, 10 ores for $660, $90 spent, home on weight
"""


class PlayLog(unittest.TestCase):
    def setUp(self) -> None:
        self.folder = Path(tempfile.mkdtemp())
        self.log = self.folder / "deepcharter-playlog.jsonl"
        self.snapshot = self.folder / "snapshot.txt"
        self.snapshot.write_text(SNAPSHOT)

    def write(self, lines: list, path: Path | None = None) -> None:
        text = "".join((line if isinstance(line, str) else json.dumps(line)) + "\n" for line in lines)
        (path or self.log).write_text(text)

    def report(self, snapshot: Path | None = None) -> str:
        return playlog.report(self.log, snapshot or self.snapshot)

    def test_minutes_to_each_upgrade_count_from_the_first_dive_beside_the_models(self) -> None:
        self.write(SAMPLE)
        text = self.report()
        # Player 1's first dive began at minute 5; drill_1 was bought at 9, so 4 minutes in. The model says 6.
        self.assertIn("drill_1: player 1 at 4.0 min, player 2 at 20.0 min; crew first 4.0, all 20.0"
                      " | model: solo 6 min, crew of 4 first 6, all 6", text)
        self.assertIn("cargo_bay_1: player 1 at 35.0 min", text)

    def test_a_later_start_counts_from_the_models_minute_there(self) -> None:
        start = {"v": 1, "type": "start", "stage": "layer_3", "crew": 4, "model_minutes": 131}
        self.write([start, *SAMPLE])
        text = self.report()
        self.assertIn("started at layer_3 by a crew of 4", text)
        # 4 minutes after the first dive, in a world that begins at the model's minute 131.
        self.assertIn("drill_1: player 1 at 135.0 min, player 2 at 151.0 min; crew first 135.0, all 151.0", text)
        self.assertIn("stone_benches: 4 dives, 3.5 min, $233 a sale | model: 3.8 min, $660\n", text)

    def test_a_rotated_log_with_no_start_line_says_what_its_minutes_may_lack(self) -> None:
        self.write(SAMPLE)
        self.assertNotIn("rotated", self.report())
        self.write(SAMPLE[:2], Path(f"{self.log}.1"))
        self.assertIn("the log was rotated and has no start line", self.report())

    def test_dives_between_purchases_count_parts_only(self) -> None:
        self.write(SAMPLE)
        self.assertIn("dives between part purchases: player 1: 1, 2; player 2: 1; crew: 2, 2, 0", self.report())

    def test_dives_say_what_ended_them_and_show_the_models_dive(self) -> None:
        self.write(SAMPLE)
        text = self.report()
        self.assertIn("player 1: 3 dives; ended: weight 2, wreck 1; result: sale 2, wreck 1", text)
        self.assertIn("crew: 4 dives; ended: turned_back 1, weight 2, wreck 1; result: sale 3, wreck 1", text)
        self.assertIn("stone_benches: 4 dives, 3.5 min, $233 a sale | model: 3.8 min, $660\n", text)

    def test_a_dive_earns_only_what_it_brought_aboard(self) -> None:
        self.write([dive(1, 8.0, 180, result="kept", dollars=0), dive(1, 14.0, 180, dollars=500, carried=200)])
        self.assertIn("$300 a sale", self.report())

    def test_hull_lost_is_given_for_each_player_the_crew_and_the_zone(self) -> None:
        self.write(SAMPLE)
        text = self.report()
        self.assertIn("player 1: gas_blast 40, lava 5\n", text)
        self.assertIn("player 2: lava 20\n", text)
        self.assertIn("crew: gas_blast 40, lava 25\n", text)
        self.assertIn("stone_benches: gas_blast 40, lava 25\n", text)

    def test_the_share_of_beats_missed_is_given_for_each_brace(self) -> None:
        self.write([dive(1, 8.0, 180, beats={"jarred": 1, "kept": 6}), dive(1, 9.0, 60, beats={"kept": 3}),
                    dive(2, 9.0, 60, parts={"brace": 3}, beats={"jarred": 4}), dive(2, 12.0, 60)])
        text = self.report()
        self.assertIn("brace 0: 1 of 10 beats missed, 10%\n", text)
        self.assertIn("brace 3: 4 of 4 beats missed, 100%\n", text)

    def test_minutes_lost_to_losses_are_summed_for_each_player_and_the_crew(self) -> None:
        back = next(line for line in SAMPLE if line["type"] == "back")
        self.write([*SAMPLE, {**back, "player": 2, "after_minutes": 3.0, "dollars": 0}])
        text = self.report()
        self.assertIn("player 1: 6.0 min to dive again, 2.0 min of digging paid", text)
        self.assertIn("player 2: 3.0 min to dive again, 0.0 min of digging paid", text)
        self.assertIn("crew: 9.0 min to dive again, 2.0 min of digging paid", text)

    def test_each_loss_is_priced_in_minutes(self) -> None:
        self.write(SAMPLE)
        # Player 1 brought home $600 over 12 minutes of dives, $50 a minute: $100 is 2 minutes of digging.
        self.assertIn("player 1, mole in stone_benches: restored, $100 (2.0 min of digging), "
                      "6.0 min to the next dive", self.report())

    def test_a_loss_with_no_dive_after_it_is_said(self) -> None:
        self.write([line for line in SAMPLE if line["type"] != "back"])
        self.assertIn("player 1: 1 loss with no dive since", self.report())

    def test_bad_lines_and_other_versions_are_counted_and_skipped(self) -> None:
        self.write([dive(1, 8.0, 180), '{"v":1,"type":"di', "[]", {"v": 2, "type": "dive"},
                    {"v": 1, "type": "dive", "player": 1}])
        text = self.report()
        self.assertIn("skipped 4 lines", text)
        self.assertIn("player 1: 1 dive;", text)

    def test_the_older_file_is_read_first(self) -> None:
        self.write([dive(1, 8.0, 180), purchase(1, 9.0, "drill_1", 200)], Path(f"{self.log}.1"))
        self.write([dive(1, 14.0, 180)])
        text = self.report()
        self.assertIn("player 1: 2 dives;", text)
        self.assertIn("drill_1: player 1 at 4.0 min", text)

    def test_each_player_has_their_sessions_and_what_came_before_each_leave(self) -> None:
        self.write([session(1, 0.0, 30.0, "dive"), session(1, 30.0, 45.0, "loss", account=50),
                    session(2, 0.0, 12.0, "none", account=10), session(2, 12.0, 20.0, "purchase")])
        text = self.report()
        self.assertIn("2 players: a hint, not proof\n", text)
        self.assertIn("player 1: session of 30.0 min, left 2.0 min after a dive\n", text)
        self.assertIn("player 1: session of 15.0 min, left 2.0 min after a loss; nothing they could buy\n", text)
        self.assertIn("player 2: session of 12.0 min, left with nothing before; nothing they could buy\n", text)
        self.assertIn("player 2: session of 8.0 min, left 2.0 min after a purchase\n", text)
        self.assertIn("player 1: 2 sessions, 45.0 min\n", text)
        self.assertIn("left after a loss: 1 of 4 sessions\n", text)
        self.assertIn("left with nothing they could buy: 2 of 4 sessions", text)

    def test_what_they_could_buy_is_the_next_tier_of_each_part(self) -> None:
        # Drill 1 is fitted, so the next drill is $900, and the cargo bay at $200 is still the cheapest.
        self.write([session(1, 0.0, 9.0, "dive", account=199, parts={"drill": 1}),
                    session(1, 9.0, 19.0, "dive", account=200, parts={"drill": 1}),
                    session(1, 19.0, 29.0, "dive", account=899, parts={"drill": 1, "cargo_bay": 1})])
        text = self.report()
        self.assertIn("left with nothing they could buy: 2 of 3 sessions", text)

    def test_without_a_snapshot_what_they_could_buy_is_not_said(self) -> None:
        self.write([session(1, 0.0, 9.0, "dive", account=0)])
        text = self.report(self.folder / "absent.txt")
        self.assertNotIn("could buy", text)
        self.assertIn("1 player: a hint, not proof", text)

    def money(self, parts: list, way: str = "in", **more: object) -> dict:
        dollars = sum(part[2] for part in parts)
        sign = -1 if way == "out" else 1
        line = {"v": 1, "type": "money", "way": way, "account_change": sign * dollars, "debt_change": 0, "account": 500, "debt": 0,
                "parts": [dict(zip(("entry", "units", "dollars", "list"), part)) for part in parts]}
        line.update(more)
        return line

    def test_money_is_given_in_and_out_by_entry_beside_its_list_price(self) -> None:
        self.write([self.money([("ore/ironium", 3.0, 90, 30), ("ore/bronzium", 1.0, 60, 60)]),
                    self.money([("ore/ironium", 2.0, 48, 30)]),
                    self.money([("bonus/b1", 1.0, 100, 100)]),
                    self.money([("part/drill_1", 1.0, 200, 200)], way="out", player=1, minutes=9.0),
                    self.money([("operator/deposit", 1.0, 500, 500)]),
                    self.money([("hangar/tug", 1.0, 100, 100)], way="refund")])
        text = self.report()
        self.assertIn("in ore/ironium: 2 times, 5 units, $138 | model: $30 each\n", text)
        self.assertIn("in bonus/b1: 1 time, 1 units, $100 | model: $100 each\n", text)
        self.assertIn("in operator/deposit: 1 time, 1 units, $500, put in by hand\n", text)
        self.assertIn("out part/drill_1: 1 time, 1 units, $200 | model: $200 each\n", text)
        self.assertIn("refund hangar/tug: 1 time, 1 units, $100 | model: $100 each\n", text)
        self.assertIn("in: $798\nout: $200\nrefund: $100\n", text)

    def test_a_part_on_a_money_line_counts_toward_the_minutes_to_each_upgrade(self) -> None:
        self.write([dive(1, 8.0, 180), self.money([("part/drill_1", 1.0, 200, 200)], way="out", player=1, minutes=9.0)])
        self.assertIn("drill_1: player 1 at 4.0 min", self.report())

    def test_a_money_line_with_a_broken_part_is_skipped(self) -> None:
        self.write([self.money([]) | {"parts": [{"entry": "x"}]}])
        self.assertIn("skipped 1 line", self.report())

    def test_ore_is_given_by_layer_as_mined_sold_dumped_and_lost(self) -> None:
        sold = dive(1, 8.0, 180, **{"in": {"mined/ironium": 4}, "out": {"sold/ironium": 2, "dumped/ironium": 1,
                                                                         "tally/ironium": 1}})
        wrecked = dive(1, 14.0, 180, ores={"ironium": 3}, result="wreck", **{"in": {"mined/ironium": 3}, "out": {}})
        self.write([sold, wrecked, {"v": 1, "type": "moved", "in": {"mined/ironium": 2},
                                   "out": {"salvaged/ironium": 3}}])
        text = self.report()
        self.assertIn("layer 1: mined 7, sold 2, dumped 1, lost 3; also out: tally 1\n", text)
        self.assertIn("into a hold outside dives: mined 2\n", text)
        self.assertIn("out of a hold outside dives: salvaged 3\n", text)
        self.assertIn("a strongbox is not counted", text)

    def test_a_stay_written_twice_is_counted_once(self) -> None:
        self.write([session(1, 0.0, 9.0, "dive"), session(1, 0.0, 12.0, "loss")])
        text = self.report()
        self.assertIn("player 1: 1 session, 12.0 min", text)
        self.assertIn("left after a loss: 1 of 1 session", text)

    def test_pods_are_counted_by_chassis_and_why(self) -> None:
        def pod(why: str, chassis: str = "mole") -> dict:
            return {"v": 1, "type": "pod", "why": why, "chassis": chassis}

        self.write([pod("issued"), pod("wrecked"), pod("wrecked"), pod("bought", "tug")])
        text = self.report()
        self.assertIn("mole: issued 1, wrecked 2\n", text)
        self.assertIn("tug: bought 1", text)

    def test_a_log_from_before_session_lines_still_reads(self) -> None:
        self.write(SAMPLE)
        text = self.report()
        self.assertIn("skipped 0 lines", text)
        self.assertIn("no session line", text)

    def test_a_kind_of_line_it_does_not_know_is_counted_apart_from_a_broken_one(self) -> None:
        self.write([dive(1, 8.0, 180), {"v": 1, "type": "weather"}, "{"])
        self.assertIn("1 line read, skipped 1 line, and 1 of a kind it does not know", self.report())

    def test_without_a_snapshot_the_models_figures_are_left_out(self) -> None:
        self.write(SAMPLE)
        text = self.report(self.folder / "absent.txt")
        self.assertIn("drill_1: player 1 at 4.0 min", text)
        self.assertNotIn("model", text)

    def test_the_command_prints_the_report_and_fails_on_a_missing_log(self) -> None:
        self.write(SAMPLE)
        run = [sys.executable, "-I", str(ROOT / "tools/playlog.py")]
        done = subprocess.run([*run, str(self.log)], capture_output=True, text=True, check=False)
        self.assertEqual(0, done.returncode, done.stderr)
        self.assertIn("crew: 4 dives", done.stdout)
        missing = subprocess.run([*run, str(self.folder / "no.jsonl")], capture_output=True, text=True, check=False)
        self.assertEqual(1, missing.returncode)
        self.assertIn("no log at", missing.stderr)


if __name__ == "__main__":
    unittest.main()
