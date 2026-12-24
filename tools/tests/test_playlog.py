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
     "zone": "stone_benches", "depth": 90, "dollars_lost": 60},
    {"v": 1, "type": "back", "player": 1, "minutes": 20.0, "chassis": "mole", "layer": 1, "zone": "stone_benches",
     "outcome": "restored", "dollars": 100, "after_minutes": 6.0},
    dive(1, 25.0, 300),
    purchase(2, 30.0, "drill_1", 200),
    purchase(1, 40.0, "cargo_bay_1", 200),
    {"v": 1, "type": "purchase", "kind": "other", "what": "other", "price": 8, "account": 1},
]

def income(what: str, dollars: int) -> dict:
    return {"v": 1, "type": "income", "what": what, "dollars": dollars, "account": 900}


def session(player: int, start: float, end: float, last: str, account: int = 900, **more: object) -> dict:
    line = {"v": 1, "type": "session", "player": player, "start_minutes": start, "minutes": end, "layer": 1,
            "zone": "stone_benches", "account": account, "chassis": "mole", "parts": {}, "last": last}
    if last != "none":
        line["after_minutes"] = 2.0
    line.update(more)
    return line


SNAPSHOT = """\
# a comment
income message t07: $100 once
income order morale_initiative: $1,250 for 10 silverium, again and again
income tow job: $250 once
income vault payroll: $2,250 once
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

    def test_money_in_is_given_by_source_beside_the_models(self) -> None:
        self.write([*SAMPLE, income("t07", 100), income("t07", 100), income("tow_job", 250), income("relic_set", 2250),
                    income("morale_initiative", 1250), income("sale", 60), income("operator", 500),
                    dive(2, 50.0, 60, dollars=900, result="order")])
        text = self.report()
        # Three dives sold $300, $100 and $300 (the wreck gave none); the model says $660 a sale in that zone.
        self.assertIn("## Money in, by source\n", text)
        self.assertIn("sales from dives: $700 from 3 | model: $1,980\n", text)
        self.assertIn("sales not from a dive: $60 from 1\n", text)
        self.assertIn("work orders from dives: $900 from 1\n", text)
        self.assertIn("morale_initiative: $1,250 from 1 | model: $1,250\n", text)
        self.assertIn("t07: $200 from 2 | model: $200\n", text)
        self.assertIn("tow_job: $250 from 1 | model: $250\n", text)
        self.assertIn("relic_set: $2,250 from 1 | model: $2,250\n", text)
        self.assertIn("operator: $500 from 1, put in by hand\n", text)
        self.assertIn("all: $6,110 | spent: $635\n", text)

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

    def test_a_log_with_no_income_or_session_lines_still_reads(self) -> None:
        self.write(SAMPLE)
        text = self.report()
        self.assertIn("no session line", text)
        self.assertIn("sales from dives: $700 from 3", text)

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
