"""Tests tools/sounds: every shipped OGG has a recipe, and the sounds are as loud, long and distinct as the game needs them. That each is
still the sound its recipe makes is test_soundgen_committed.py and test_soundgen_recipes.py."""
import collections
import contextlib
import functools
import io
import json
import math
import re
import shutil
import subprocess
import sys
import tempfile
import unittest
from array import array
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
from unittest import mock

SOUNDS = Path(__file__).resolve().parent.parent / "sounds"
sys.path.insert(0, str(SOUNDS))

import dsp  # noqa: E402
import first_sounds  # noqa: E402
import recipes  # noqa: E402
import soundgen  # noqa: E402
import vorbis_guard  # noqa: E402
from test_stereo_places import sound_events  # noqa: E402


def run(*args):
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = soundgen.main(list(args))
    return code, out.getvalue(), err.getvalue()


@functools.cache
def loudness_report(ogg, filters):
    """What ffmpeg's ebur128 says of a committed OGG played ten times: a second or more a file, and most are asked for by several tests."""
    return subprocess.run(
        ["ffmpeg", "-nostdin", "-hide_banner", "-stream_loop", "9", "-i", str(ogg), "-af", f"{filters}ebur128=peak=true", "-f", "null", "-"],
        check=True, capture_output=True, text=True,
    ).stderr


REPO = SOUNDS.parent.parent
# What vanilla's SimpleSoundInstance.forUI(event, pitch) plays at when a call names no volume.
UI_VOLUME = 0.25


@functools.cache
def ui_volumes():
    """The volume of each event the client plays through SimpleSoundInstance.forUI, read from the calls that name their event."""
    events = sound_events()
    volumes = {}
    for source in sorted((REPO / "src/client/java").rglob("*.java")):
        text = source.read_text()
        constants = dict(re.findall(r"float (\w+) = ([\d.]+)f;", text))
        # A call may take its event and its volume from two locals that one condition picks: `x = urgent ? A : B`.
        picked = {name: (a, b) for name, a, b in re.findall(r"(\w+) = \w+ \? ([\w.]+) : ([\w.]+);", text)}
        for event, volume in re.findall(r"forUI\(\s*([\w.]+)\.event\(\),\s*[\d.]+f(?:,\s*([\w.]+))?\s*\)", text):
            named = picked.get(event, (event,))
            for constant, level in zip(named, picked.get(volume, (volume,) * len(named)), strict=True):
                if constant.startswith("DeepSound."):
                    volumes[events[constant.removeprefix("DeepSound.")]] = float(constants.get(level, level.rstrip("f"))) if level else UI_VOLUME
    return volumes


CLIENT = REPO / "src/client/java/io/github/pkeppeler/deepcharter/client"


@functools.cache
def transmission_volume():
    """The volume TransmissionOverlay plays Hal's radio and a transmission's clicks at, read from its source."""
    return float(re.search(r"float SOUND_VOLUME = ([\d.]+)f;", (CLIENT / "transmission/TransmissionOverlay.java").read_text())[1])


@functools.cache
def blackout_crackle():
    """The volume and pitch SignalDecayCue plays its crackle at when the decay is whole: from 0.4 up to 1, and from LOW_PITCH to HIGH_PITCH."""
    text = (CLIENT / "pod/SignalDecayCue.java").read_text()
    rise = r"\(float\) \({0} \+ \({1} - {0}\) \* intensity\)"
    assert re.search(r"POD_SIGNAL_CRACKLE\.event\(\),\s*" + rise.format("LOW_PITCH", "HIGH_PITCH") + r",\s*" + rise.format("QUIET", "1"), text)
    return 1.0, float(re.search(r"float HIGH_PITCH = ([\d.]+)f;", text)[1])


MAIN = REPO / "src/main/java/io/github/pkeppeler/deepcharter"


def tuned(path, record, name):
    """The value a tuning record's DEFAULT gives the parameter `name`, read from its source."""
    text = (MAIN / path).read_text()
    names = [part.split()[-1] for part in re.sub(r"<[^>]*>", "", re.search(rf"record {record}\((.*?)\)\s*\{{", text, re.S)[1]).split(",")]
    # A list counts as one value, which this does not read.
    values = re.sub(r"List\.of\([^()]*\)", "list", re.search(rf"{record} DEFAULT\s*=\s*new {record}\((.*?)\);", text, re.S)[1]).split(",")
    assert len(names) == len(values), f"{record}: {len(names)} parameters and {len(values)} values"
    return float(values[names.index(name)].strip().rstrip("fF").replace("_", ""))


def _split(text, start):
    """The arguments of the call whose first one starts at `start`, split at its own commas."""
    depth, found = 0, []
    for at in range(start, len(text)):
        if text[at] in ")]}" and depth == 0:
            return [part.strip() for part in [*found, text[start:at]]]
        if text[at] == "," and depth == 0:
            found.append(text[start:at])
            start = at + 1
        depth += (text[at] in "([{") - (text[at] in ")]}")
    raise ValueError("an unclosed call")


def _values(expression, text):
    """Every value a call's argument can take, from the literals, constants, locals and tuning it names; none if one of them is worked out."""
    expression = expression.strip()
    if number := re.fullmatch(r"([\d.]+)[fF]?", expression):
        return {float(number[1])}
    if branch := re.fullmatch(r"\w+ \? ([\w.]+) : ([\w.]+)", expression):
        return _values(branch[1], text) | _values(branch[2], text)
    if blend := re.fullmatch(r"Mth\.lerp\(\w+, (.+?), (.+)\)", expression):
        return _values(blend[1], text) | _values(blend[2], text)
    if record := re.fullmatch(r"(\w+)\.DEFAULT\.(\w+)\(\)", expression):
        [path] = MAIN.rglob(f"{record[1]}.java")
        return {tuned(path.relative_to(MAIN), record[1], record[2])}
    if other := re.fullmatch(r"([A-Z]\w+)\.([A-Z_\d]+)", expression):  # Another class's constant.
        return set().union(*(_values(other[2], path.read_text()) for path in MAIN.rglob(f"{other[1]}.java")))
    if re.fullmatch(r"\w+", expression):
        return set().union(*(_values(given, text) for given in re.findall(rf"^[ \w]*\b{expression} = ([^;]+);", text, re.M)))
    return set()


def _check_unnamed(source, method, arguments, text):
    """A call whose event is not a DeepSound constant (`sound.event()`, a ternary, a helper) is in no table, so it may not be louder than 1."""
    if source.name in ("SpacedSounds.java", "SoundPackets.java"):
        return  # Their callers are read.
    at = next((i for i, argument in enumerate(arguments) if re.fullmatch(r"SoundSource\.\w+|source|\w*[sS]oundSource\(\)", argument)), None)
    if method == "playSound" and at is None and len(arguments) <= 3:
        at = 0  # Entity.playSound(event, volume, pitch): no source
    if method == "playSound" and at is not None and len(arguments) > at + 1:
        volumes = _values(arguments[at + 1], text)
        assert volumes and max(volumes) <= 1, f"{source.name}: name the DeepSound of a call at volume {arguments[at + 1]}, so the range test sees it"
    elif method == "SpacedSounds.play":
        raise AssertionError(f"{source.name}: name the DeepSound in {', '.join(arguments)}")
    elif method == "playSound":
        assert at is not None, f"{source.name}: no sound source in {', '.join(arguments)}"


@functools.cache
def server_calls():
    """The loudest volume and the pitches at which the server's calls play each event they name. A pitch the code works out is left out."""
    events = sound_events()
    calls = collections.defaultdict(lambda: [0.0, set()])
    for source in sorted(MAIN.rglob("*.java")):
        text = source.read_text()
        for call in re.finditer(r"\b(playSound|playTo|SpacedSounds\.play)\(", text):
            arguments = _split(text, call.end())
            at = next((i for i, argument in enumerate(arguments) if re.fullmatch(r"DeepSound\.[A-Z_\d]+(\.event\(\))?", argument)), None)
            if at is None:
                _check_unnamed(source, call[1], arguments, text)
                continue
            event = events[arguments[at].split(".")[1]]
            # playSound(..., event, source, volume, pitch); SoundPackets.playTo(player, sound, source, pitch); SpacedSounds.play(..., sound, volume,
            # pitch, gap), or (..., sound, source, volume, pitch, gap) at a point, or (..., sound, source) at an entity, which plays at 1 and 1.
            entity = call[1] == "playSound" and len(arguments) <= at + 3 and at == 0  # Entity.playSound(event, volume, pitch): no source
            tail = arguments[at + 1 if entity else at + 2 :]
            spaced = {4: arguments[at + 1 : at + 3], 5: arguments[at + 2 : at + 4]}.get(len(arguments) - at, ["1", "1"])
            volume, pitch = {"playSound": tail or ["1", "1"], "playTo": ["1", *(tail or ["1"])], "SpacedSounds.play": spaced}[call[1]]
            volumes = _values(volume, text)
            assert volumes, f"{source.name}: the volume of {event}, {volume}, is not one this can read"
            calls[event][0] = max(calls[event][0], *volumes)
            calls[event][1] |= _values(pitch, text)
    return {event: (volume, pitches) for event, (volume, pitches) in calls.items()}


def called(event, pitch=None):
    """The loudest volume the server plays an event at, and its pitch: `pitch` for one that its code works out, or plays at several."""
    volume, pitches = server_calls()[event]
    if pitch is None:
        [pitch] = pitches
    return volume, pitch


def constant(path, name):
    return int(re.search(rf"int {name} = (\d+);", path.read_text())[1])


@functools.cache
def repeat_ticks():
    """The shortest interval, in ticks, at which the game starts each sound that a tick repeats, read from the tuning."""
    beep = CLIENT / "pod/LowFuelBeep.java"
    theme = json.loads((REPO / "src/main/resources/assets/deepcharter/theme/cockpit.json").read_text())
    brick = float(re.search(r"new Tier\(([\d.]+)f", (MAIN / "pod/PodHeatShieldTuning.java").read_text())[1])
    slab = int(re.search(r"PodSounderTuning DEFAULT\s*=.*?,\s*(\d+)\);", (MAIN / "pod/PodSounderTuning.java").read_text(), re.S)[1])
    return {
        "cave_in.creak": tuned("layer/CaveInTuning.java", "CaveInTuning", "creakTicks"),
        "cave_in.shatter": constant(MAIN / "layer/CaveIns.java", "SHATTER_GAP_TICKS"),
        "pod.lining_place": tuned("pod/PodLiningTuning.java", "PodLiningTuning", "ticksPerBrick"),
        "pod.lining_spit": tuned("pod/LiningStrainTuning.java", "LiningStrainTuning", "spitEvery"),
        "pod.brick_press": tuned("pod/PodPressTuning.java", "PodPressTuning", "ticksPerBrick"),
        "grain.soak": constant(MAIN / "layer/GrainedCrustBlock.java", "SOAK_GAP_TICKS"),
        "drill.skate": constant(MAIN / "layer/GrainedCrust.java", "SQUEAL_TICKS"),
        "tool.winch": tuned("pod/TetherTuning.java", "TetherTuning", "noiseInterval"),
        "tool.decoy": tuned("repair/ThrownKitTuning.java", "Decoy", "pulseTicks"),
        "tool.bolt_shot": tuned("repair/BoltDriverTuning.java", "BoltDriverTuning", "fireCooldownTicks"),
        "pod.hull_burning": tuned("layer/LayerTuning.java", "LayerTuning", "lavaCueTicks"),
        "pod.glaze_burn": 20 * brick / tuned("layer/LayerTuning.java", "LayerTuning", "lavaHullPerSecond"),
        "pod.seep_hiss": slab,
        "pod.signal_crackle": theme["decayCueFastTicks"] / 2,
        "creature.alarm_drone": tuned("creature/DrifterTuning.java", "Alarm", "droneTicks"),
        "creature.drifter_hiss": constant(MAIN / "creature/Drifter.java", "SWELL_HISS_TICKS"),
        "fuel.low": constant(beep, "SLOW_INTERVAL_TICKS"),
        "alarm.fuel_critical": constant(beep, "FAST_INTERVAL_TICKS"),
        "alarm.hull_critical": constant(MAIN / "pod/HullAlarm.java", "FAST_TICKS"),
    }


SOUND_TUNING = Path(__file__).resolve().parents[2] / "src/main/java/io/github/pkeppeler/deepcharter/sound/SoundTuning.java"


def ticks_played(name):
    """How long the recipe's sound plays, in ticks, rounded up."""
    return math.ceil(len(recipes.render(name).left) / recipes.RATE * 20)


def tuning(field):
    """A number in SoundTuning.DEFAULT, by the record component's name."""
    java = SOUND_TUNING.read_text()
    fields = re.search(r"record SoundTuning\((.*?)\)\s*\{", java, re.S).group(1)
    names = [part.split()[-1] for part in re.split(r",(?![^<]*>)", fields)]
    values = re.split(r",(?![^(]*\))", re.search(r"new SoundTuning\((.*?)\);", java, re.S).group(1))
    return int(values[names.index(field)])


class HymnLengthTest(unittest.TestCase):
    def test_the_game_knows_how_long_each_hymn_plays(self):
        # HymnMoments does not start a hymn on top of the player's last one; it counts SoundTuning.hymnTicks, which must match the files.
        ticks = [int(n) for n in re.search(r"hymnTicks\b.*?List\.of\(([\d, ]+)\)", SOUND_TUNING.read_text(), re.S).group(1).split(",")]
        made = [ticks_played(f"hymn/{name}") for name in ("colony", "layer_1", "layer_2")]
        self.assertEqual(made, ticks)

    def test_the_game_knows_how_long_the_convoys_hymn_plays(self):
        # ConvoyHymn sings the next round only once this one is over (#2550): it counts WreckTuning.convoyHymnTicks.
        java = (SOUND_TUNING.parents[1] / "wreck/WreckTuning.java").read_text()
        fields = re.search(r"record WreckTuning\((.*?)\)\s*\{", java, re.S).group(1)
        names = [part.split()[-1] for part in fields.split(",")]
        values = re.split(r",(?![^(]*\))", re.search(r"new WreckTuning\((.*?)\);", java, re.S).group(1))
        self.assertEqual(ticks_played("hymn/convoy"), int(values[names.index("convoyHymnTicks")]))

    def test_the_game_knows_how_long_the_chapter_phrase_plays(self):
        # The chapter phrase follows the hymns' rule (#1267): HymnMoments counts SoundTuning.chapterPhraseTicks, which must match the file.
        ticks = tuning("chapterPhraseTicks")
        self.assertEqual(ticks_played("hymn/chapter"), ticks)
        self.assertTrue(3 * 20 <= ticks <= 5 * 20, f"the phrase lasts {ticks} ticks, not 3 to 5 seconds")

    def test_the_game_knows_how_long_the_online_chord_plays(self):
        # No chapter phrase starts while a machine's chord rings (#1267): HymnMoments holds them for SoundTuning.terminalOnlineTicks.
        self.assertEqual(ticks_played("terminal/online"), tuning("terminalOnlineTicks"))


class BuildCase:
    """For a TestCase that builds recipes into a folder and a manifest of its own."""

    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp)
        self.out = self.tmp / "sounds"
        self.manifest = self.tmp / "manifest.json"

    def build(self, *names):
        code, _, err = run("--out", str(self.out), "--manifest", str(self.manifest), *names)
        self.assertEqual(0, code, err)


class GateTest(BuildCase, unittest.TestCase):
    def test_building_one_name_keeps_the_other_manifest_entries(self):
        self.build("hymn/colony", "ui/hover")
        both = json.loads(self.manifest.read_text())
        self.build("ui/hover")
        self.assertEqual(both, json.loads(self.manifest.read_text()))

    def test_an_ogg_with_no_recipe_fails_the_check(self):
        self.build("hymn/colony")
        stray = self.out / "hymn" / "stray.ogg"
        stray.write_bytes(b"OggS")
        code, _, err = run("--check", "--out", str(self.out), "--manifest", str(self.manifest), "hymn/colony")
        self.assertEqual(1, code)
        self.assertIn("hymn/stray.ogg", err)
        self.assertIn("no recipe", err)

    def test_a_recipe_that_no_longer_reproduces_its_hash_fails_the_check(self):
        self.build("hymn/colony")
        manifest = json.loads(self.manifest.read_text())
        manifest["hymn/colony"]["pcm_sha256"] = "0" * 64
        self.manifest.write_text(json.dumps(manifest))
        code, _, err = run("--check", "--out", str(self.out), "--manifest", str(self.manifest), "hymn/colony")
        self.assertEqual(1, code)
        self.assertIn("hymn/colony", err)
        self.assertIn("recipe", err)

    def test_an_edited_ogg_fails_the_check(self):
        self.build("hymn/colony")
        ogg = self.out / "hymn" / "colony.ogg"
        ogg.write_bytes(ogg.read_bytes() + b"\0")
        code, _, err = run("--check", "--out", str(self.out), "--manifest", str(self.manifest), "hymn/colony")
        self.assertEqual(1, code)
        self.assertIn("hymn/colony", err)

    def test_a_recipe_with_no_ogg_fails_the_check(self):
        self.build("hymn/colony")
        (self.out / "hymn" / "colony.ogg").unlink()
        code, _, err = run("--check", "--out", str(self.out), "--manifest", str(self.manifest), "hymn/colony")
        self.assertEqual(1, code)
        self.assertIn("missing", err)

    def test_without_libvorbis_a_mono_recipe_is_refused_and_its_file_left_alone(self):
        # ffmpeg's native Vorbis encoder refuses mono and leaves an empty file where the shipped one was (#1355).
        target = self.out / "continuity" / "lamp_out.ogg"
        target.parent.mkdir(parents=True)
        target.write_bytes(b"the shipped file")
        with mock.patch.object(first_sounds, "has_libvorbis", return_value=False), self.assertRaisesRegex(SystemExit, "no libvorbis"):
            run("--out", str(self.out), "--manifest", str(self.manifest), "continuity/lamp_out")
        self.assertEqual(b"the shipped file", target.read_bytes())
        self.assertFalse(self.manifest.exists())

    def test_without_libvorbis_a_stereo_recipe_still_builds(self):
        with mock.patch.object(first_sounds, "has_libvorbis", return_value=False):
            self.build("ui/hover")
        self.assertEqual(2, first_sounds.ogg_channels(self.out / "ui" / "hover.ogg"))


@vorbis_guard.needs_mono_vorbis
class MonoGateTest(BuildCase, unittest.TestCase):
    def test_a_world_sound_written_as_stereo_fails_the_check(self):
        self.build("continuity/lamp_out")
        ogg = self.out / "continuity" / "lamp_out.ogg"
        self.assertEqual(1, first_sounds.ogg_channels(ogg))
        soundgen._encode(recipes.render("continuity/lamp_out"), ogg, False)
        manifest = json.loads(self.manifest.read_text())
        manifest["continuity/lamp_out"]["ogg_sha256"] = soundgen._sha256(ogg)
        self.manifest.write_text(json.dumps(manifest))
        code, _, err = run("--check", "--out", str(self.out), "--manifest", str(self.manifest), "continuity/lamp_out")
        self.assertEqual(1, code)
        self.assertIn("not mono", err)


def over_full_scale(folder, limit=1.0):
    """Each OGG under `folder` that decodes to a peak over `limit` of full scale, with the peak: over 1 it clips when it is played as integers.
    The files are read, not the recipes, because a mono file comes out 3 dB over its recipe and an encoder overshoots a little."""

    def peak(ogg):
        raw = subprocess.run(["ffmpeg", "-v", "error", "-nostdin", "-i", str(ogg), "-f", "f32le", "-"], check=True, capture_output=True).stdout
        samples = array("f", raw)
        if sys.byteorder == "big":
            samples.byteswap()
        return max(max(samples), -min(samples))

    files = sorted(folder.rglob("*.ogg"))
    with ThreadPoolExecutor(max_workers=4) as pool:
        peaks = pool.map(peak, files)
        return {ogg.relative_to(folder).with_suffix("").as_posix(): round(top, 3) for ogg, top in zip(files, peaks, strict=True) if top > limit}


@vorbis_guard.needs_mono_vorbis
class PeakTest(unittest.TestCase):
    """#2444: no shipped sound clips, whichever tool made it."""

    def test_no_shipped_file_peaks_over_full_scale(self):
        self.assertEqual({}, over_full_scale(soundgen.OUT), "lower the recipe's level (a mono file comes out 3 dB over it), or the recording's gain_db")

    def test_a_mono_file_whose_recipe_does_not_clip_is_caught(self):
        with tempfile.TemporaryDirectory() as tmp:
            for level in (0.65, 0.8):
                clip = dsp.normalize(recipes._same(dsp.sine(dsp.seconds(0.2), 440)), level)
                soundgen._encode(clip, Path(tmp) / f"tone_{level}.ogg", True)
            self.assertEqual(["tone_0.8"], list(over_full_scale(Path(tmp))))


class BreachSoundTest(unittest.TestCase):
    """#1293: a crust breach and a cave-in sound like rock giving way, not like an explosion."""

    @staticmethod
    def rms(signal, at, length):
        window = signal[round(at * recipes.RATE) : round((at + length) * recipes.RATE)]
        return math.sqrt(sum(v * v for v in window) / len(window))

    def test_the_breach_lasts_four_to_six_seconds_and_the_cave_in_is_shorter(self):
        breach = len(recipes.render("breach/rumble").left) / recipes.RATE
        cave_in = len(recipes.render("layer/cave_in").left) / recipes.RATE
        self.assertTrue(4.0 <= breach <= 6.0, breach)
        self.assertLess(cave_in, breach)

    def test_the_breach_gives_with_no_bright_transient(self):
        # The fracture is sub-bass: above 2 kHz, the half second around it holds a sliver of what the whole of it holds, and no sample
        # of that band is near the peak.
        left = recipes.render("breach/rumble").left
        bright = dsp.filt(left, "hp", 2000, 0.7)
        around = bright[round(1.0 * recipes.RATE) : round(1.5 * recipes.RATE)]
        self.assertLess(max(abs(v) for v in around), 0.08 * max(abs(v) for v in left))
        low = dsp.filt(left, "lp", 120, 0.7)
        self.assertGreater(self.rms(low, 1.05, 0.4), 3 * self.rms(bright, 1.05, 0.4))

    def test_the_breach_strains_before_it_gives_and_dies_into_near_silence(self):
        left = recipes.render("breach/rumble").left
        self.assertLess(self.rms(left, 0.0, 0.25), self.rms(left, 0.6, 0.25), "the strain rises")
        self.assertLess(self.rms(left, 0.6, 0.25), self.rms(left, 1.05, 0.25), "the give is the loudest part")
        top = self.rms(left, 1.05, 0.25)
        self.assertLess(self.rms(left, 4.0, 0.25), top / 10)
        self.assertLess(self.rms(left, len(left) / recipes.RATE - 0.3, 0.25), top / 100, "the tail ends in near silence")

    def test_the_cave_in_is_a_dull_thump_and_a_dying_rockfall(self):
        left = recipes.render("layer/cave_in").left
        bright = dsp.filt(left, "hp", 3000, 0.7)
        self.assertLess(max(abs(v) for v in bright), 0.08 * max(abs(v) for v in left))
        self.assertGreater(self.rms(left, 0.0, 0.3), 4 * self.rms(left, 2.0, 0.3))
        self.assertLess(self.rms(left, len(left) / recipes.RATE - 0.3, 0.25), self.rms(left, 0.0, 0.3) / 100)


class CabSoundTest(unittest.TestCase):
    """#2171: the cab's leak is water heard over the pod and the deep drone, and the air cue is another, no louder."""

    @staticmethod
    def as_played(event):
        """The samples of an event's one file, times its volume in sounds.json."""
        entry = json.loads((soundgen.OUT.parent / "sounds.json").read_text())[event]["sounds"][0]
        name = entry["name"].removeprefix("deepcharter:")
        return [v * entry.get("volume", 1.0) for v in recipes.render(name).left]

    @staticmethod
    def loudest_window(signal):
        """The RMS of the loudest 0.4 s."""
        window = round(0.4 * recipes.RATE)
        starts = range(0, max(1, len(signal) - window), round(0.05 * recipes.RATE))
        return max(math.sqrt(sum(v * v for v in signal[at : at + window]) / window) for at in starts)

    @classmethod
    def loudest(cls, event):
        """The loudest 0.4 s, as RMS behind a 120 Hz high-pass: the drones' sub-bass is not heard as loudness."""
        signal = dsp.filt(cls.as_played(event), "hp", 120, 0.7)
        return cls.loudest_window(signal)

    def test_the_leak_is_louder_than_every_pod_loop_and_the_drone(self):
        leak = self.loudest("pod.cab_leak")
        for loop in ("pod.engine_idle", "pod.engine_drive", "pod.engine_drill_side", "pod.engine_drill_down", "pod.rotor"):
            self.assertGreater(leak, self.loudest(loop), loop)
        self.assertGreater(leak, 3 * self.loudest("ambient.layer_2_loop"))

    def test_the_leak_is_no_louder_than_a_warning_needs(self):
        # Under the hull alarm as it is played: it says what happened, and does not startle.
        self.assertLess(self.loudest("pod.cab_leak"), 0.9 * ui_volumes()["alarm.hull_critical"] * self.loudest("alarm.hull_critical"))

    def test_a_suits_cracked_seal_is_heard_over_what_only_informs(self):
        # #921: its air goes twice as fast, so it stands between the suit's low warning and its last one.
        crack = self.loudest("suit.limpet_crack")
        for cue in ("suit.warning", "creature.limpet_pry", "pod.arm_reach"):
            self.assertGreater(crack, self.loudest(cue), cue)
        self.assertLess(crack, self.loudest("suit.critical"))

    def test_the_air_cue_is_quieter_than_the_leak(self):
        self.assertLess(self.loudest("pod.air_low"), self.loudest("pod.cab_leak"))

    @classmethod
    def bottle_band(cls, event):
        """The loudest 0.4 s of an event between about 450 and 650 Hz, where the air cue's taps ring."""
        signal = cls.as_played(event)
        for _ in range(2):
            signal = dsp.filt(signal, "bp", 540, 2.7)
        return cls.loudest_window(signal)

    def test_the_air_cue_rings_clear_of_the_drill(self):
        air = self.bottle_band("pod.air_low")
        for loop in ("pod.engine_drill_side", "pod.engine_drill_down"):
            over = 20 * math.log10(air / self.bottle_band(loop))
            self.assertGreater(over, 6.0, loop)

    def test_the_leak_is_no_hiss(self):
        leak = recipes.render("pod/cab_leak").left
        bright = dsp.filt(leak, "hp", 4000, 0.7)
        self.assertLess(sum(v * v for v in bright), 0.02 * sum(v * v for v in leak))


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class OwnCuesTest(unittest.TestCase):
    """#1700: the cues of the hold, the pod, the terminals and the suit. Each starts and ends at silence, stays off full scale
    in its file, sits at its neighbours' level, and is told apart from what it can play beside. Loudness is the loudest 0.4 s of one play, in
    LUFS, as played: the file, times its sounds.json volume, times the volume of the call."""

    # Each event with the volume and pitch of its loudest call, read from the Java. The game plays a volume over 1 as 1, and farther off.
    CALLS = {
        **{
            event: called(event)
            for event in (
                "fuel.refuel", "repair.nanobots", "scanner.ping", "ui.confirm", "terminal.teleport", "cave_in.bolt", "cargo.jettison", "cave_in.creak",
                "cave_in.shatter", "grain.tighten", "grain.squeeze", "grain.soak", "drill.skate", "tool.winch", "tool.bolt_shot", "tool.throw", "tool.decoy",
                "light.flare", "pod.hull_burning", "pod.hot_rock", "pod.lining_place", "pod.brick_press", "pod.glaze_burn", "pod.seep_hiss", "pod.air_low",
                "pod.lining_tick", "pod.lining_creak", "pod.lining_spit",
                "creature.alarm_drone",
                "creature.drifter_burst", "creature.hush_hold", "creature.hush_tighten", "creature.hush_let_go",
            )
        },
        "cargo.collect": called("cargo.collect", 1.0),
        "cargo.full": called("cargo.full", 1.0),
        "pod.crash": called("pod.crash", tuned("pod/PodCuesTuning.java", "PodCuesTuning", "crashHeavyPitch")),
        # A great stalk plays at 0.5 to 0.7 and is loudest about here; a small one, at volume 0.8 and pitch 0.8 to 1, is 2 LU quieter.
        "stalk.collapse": called("stalk.collapse", 0.55),
        # Drawn: a swelling one rises from 0.7 to 1.4, below.
        "creature.drifter_hiss": called("creature.drifter_hiss", 1.0),
        # SuitTicker picks its event and its pitch together, and a mob's own voice is vanilla's 1 and 1.
        "suit.warning": (1.0, 1.2),
        "suit.critical": (1.0, 0.6),
        "creature.hurt": (1.0, 1.0),
        "creature.death": (1.0, 1.0),
        "transmission.incoming": (transmission_volume(), 1.0),
        "transmission.menace": (transmission_volume(), 1.0),
        "pod.signal_crackle": blackout_crackle(),
        "pod.signal_lost": (ui_volumes()["pod.signal_lost"], 1.0),
    }
    # What warns, and what only informs where it is heard (#2448).
    WARNINGS = {
        "cave_in.creak": ("cave_in.bolt", "tool.bolt_shot", "tool.winch", "light.flare"),
        "grain.tighten": ("grain.squeeze", "drill.skate", "grain.soak"),
        "pod.hull_burning": ("pod.hot_rock", "pod.glaze_burn", "pod.lining_place", "pod.brick_press", "cargo.jettison"),
        # The crack that opens warns of lava on the hull; the hairline before it only informs.
        "pod.lining_creak": ("pod.lining_tick", "pod.lining_place", "pod.brick_press", "pod.glaze_burn", "cargo.jettison", "scanner.ping"),
        "pod.seep_hiss": ("cargo.collect", "cargo.full", "pod.lining_place", "pod.brick_press", "scanner.ping"),
        "pod.air_low": ("cargo.collect", "pod.brick_press", "pod.signal_crackle", "scanner.ping"),
        "creature.drifter_hiss": ("creature.hurt", "creature.death", "cargo.collect", "scanner.ping"),
        "creature.alarm_drone": ("creature.hurt", "creature.death", "pod.signal_crackle"),
    }
    DRILLS = ("pod.engine_drill_side", "pod.engine_drill_down")
    ENGINES = ("pod.engine_idle", "pod.engine_drive", "pod.rotor", *DRILLS)
    HULL_ALARM = "alarm.hull_critical"
    FUEL_ALARMS = ("fuel.low", "alarm.fuel_critical")
    # The loudest things a pilot hears in the cab: a pod going up, a roof coming down, a charge.
    BLASTS = ("pod.explosion", "cave_in.collapse", "drill.dynamite", "drill.plastic")

    @staticmethod
    def entries(event):
        sounds = json.loads((soundgen.OUT.parent / "sounds.json").read_text())
        return sounds[event]["sounds"]

    @staticmethod
    def name(entry):
        return entry["name"].removeprefix("deepcharter:")

    @staticmethod
    @functools.cache
    def level(name, volume, pitch):
        """The loudest 0.4 s of a file, played once with silence round it."""
        chain = f"aresample={recipes.RATE},asetrate={round(recipes.RATE * pitch)},aresample=48000,adelay=500:all=1,apad=pad_dur=0.6,ebur128"
        report = subprocess.run(
            ["ffmpeg", "-nostdin", "-hide_banner", "-i", str(soundgen.OUT / f"{name}.ogg"), "-af", chain, "-f", "null", "-"],
            check=True, capture_output=True, text=True,
        ).stderr
        return max(float(m) for m in re.findall(r" M:\s*(-?[\d.]+)", report)) + 20 * math.log10(min(volume, 1.0))

    @classmethod
    def levels(cls, event, volume=1.0, pitch=1.0):
        return [cls.level(cls.name(e), volume * e.get("volume", 1.0), pitch * e.get("pitch", 1.0)) for e in cls.entries(event)]

    @classmethod
    def loudest(cls, event, volume=1.0, pitch=1.0):
        return max(cls.levels(event, volume, pitch))

    @classmethod
    def as_called(cls, event):
        return cls.loudest(event, *(cls.CALLS[event] if event in cls.CALLS else (ui_volumes()[event], 1.0)))

    @classmethod
    def fade_blocks(cls, event, volume):
        """A mono file fades in a straight line to nothing over max(call volume x entry volume, 1) x attenuation_distance."""
        [entry] = cls.entries(event)
        return max(volume * entry.get("volume", 1.0), 1) * entry.get("attenuation_distance", 16)

    @classmethod
    def heard_at(cls, event, volume, pitch, blocks):
        return cls.loudest(event, volume, pitch) + 20 * math.log10(1 - blocks / cls.fade_blocks(event, volume))

    @classmethod
    def files(cls):
        return sorted({cls.name(entry) for event in cls.CALLS for entry in cls.entries(event)})

    def test_each_starts_and_ends_at_silence_with_no_offset(self):
        for name in self.files():
            left = recipes.render(name).left
            with self.subTest(name=name):
                self.assertLess(abs(left[0]), 0.001)
                self.assertLess(abs(left[-1]), 0.001)
                self.assertLess(abs(sum(left) / len(left)), 0.01 * dsp.peak(left))

    def test_no_file_reaches_full_scale(self):
        close = over_full_scale(soundgen.OUT, 0.95)
        self.assertEqual({}, {name: close[name] for name in self.files() if name in close})

    def test_each_is_heard_over_the_drone_and_none_is_over_the_hull_alarm(self):
        hull = self.as_called(self.HULL_ALARM)
        for event in self.CALLS:
            with self.subTest(event=event):
                self.assertGreater(self.as_called(event), self.loudest("ambient.layer_2_loop") + 2)
                self.assertLess(self.as_called(event), hull)

    def test_what_only_informs_is_under_the_fuel_alarms_too(self):
        # The warnings, a crash and the suit running out may be over the fuel alarms: each is a matter of seconds, the tank of minutes.
        quietest = min(self.as_called(fuel) for fuel in self.FUEL_ALARMS)
        for event in self.CALLS.keys() - self.WARNINGS.keys() - {"pod.crash", "suit.warning", "suit.critical"}:
            with self.subTest(event=event):
                self.assertLess(self.as_called(event), quietest - 0.5)

    def test_the_tank_nearly_dry_is_louder_than_the_tank_low(self):
        self.assertGreater(self.as_called("alarm.fuel_critical"), self.as_called("fuel.low") + 0.5)

    def test_the_cabs_alarms_are_heard_over_the_drill_and_are_no_louder_than_a_blast(self):
        drill = max(self.loudest(loop) for loop in self.DRILLS)
        hull = self.as_called(self.HULL_ALARM)
        for alarm in (self.HULL_ALARM, *self.FUEL_ALARMS):
            self.assertGreater(self.as_called(alarm), drill + 4, alarm)
        for fuel in self.FUEL_ALARMS:
            self.assertGreater(hull, self.as_called(fuel), fuel)
        # They repeat, so one that hurts is one a player turns off.
        self.assertLess(hull, max(self.loudest(blast) for blast in self.BLASTS))
        self.assertGreater(self.as_called("pod.signal_lost"), drill + 3)

    def test_the_return_chime_informs_over_the_engine_and_under_the_alarms(self):
        chime = self.as_called("fuel.return_chime")
        self.assertGreater(chime, max(self.loudest(loop) for loop in self.ENGINES))
        self.assertLess(chime, min(self.as_called(alarm) for alarm in (self.HULL_ALARM, *self.FUEL_ALARMS)))

    def test_the_beat_of_the_bone_is_heard_coming_over_the_drill(self):
        # Four knocks and a hum that climbs for two seconds: a pilot keeps time by them, so each half second is heard over the drill, louder
        # than the one before, and the whole stays under the hull alarm that follows a jar.
        drill = max(self.loudest(loop) for loop in self.DRILLS)
        [entry] = self.entries("ambient.layer_7_beat")
        volume = 20 * math.log10(ui_volumes()["ambient.layer_7_beat"] * entry.get("volume", 1.0))
        heard = []
        for start in (0.0, 0.5, 1.0, 1.5):
            chain = f"atrim={start}:{start + 0.5},asetpts=PTS-STARTPTS,aresample=48000,adelay=500:all=1,apad=pad_dur=0.6,ebur128"
            report = subprocess.run(
                ["ffmpeg", "-nostdin", "-hide_banner", "-i", str(soundgen.OUT / f"{self.name(entry)}.ogg"), "-af", chain, "-f", "null", "-"],
                check=True, capture_output=True, text=True,
            ).stderr
            heard.append(max(float(m) for m in re.findall(r" M:\s*(-?[\d.]+)", report)) + volume)
        self.assertEqual(sorted(heard), heard)
        self.assertGreater(heard[0], drill - 1)
        self.assertGreater(heard[2], drill + 2)
        self.assertGreater(heard[3], drill + 4)
        self.assertLess(self.as_called("ambient.layer_7_beat"), self.as_called(self.HULL_ALARM))

    def test_the_heat_shields_crackle_is_heard_through_the_drill(self):
        self.assertGreaterEqual(self.as_called("pod.glaze_burn"), max(self.loudest(loop) for loop in self.DRILLS))

    def test_a_warning_stands_over_the_drill_and_over_what_only_informs_beside_it(self):
        drill = max(self.loudest(loop) for loop in self.DRILLS)
        for warning, others in self.WARNINGS.items():
            with self.subTest(warning=warning):
                self.assertGreater(self.as_called(warning), drill + 2)
                for other in others:
                    self.assertGreater(self.as_called(warning), self.as_called(other), other)

    @classmethod
    @functools.cache
    def repeated(cls, name, volume, pitch, ticks):
        """The loudest 0.4 s and the true peak of a file started again every `ticks`, as the game mixes it: until five starts have summed."""
        starts = max(6, math.ceil(ticks_played(name) / pitch / ticks) + 5)
        copies = "".join(f"[c{i}]" for i in range(starts))
        delayed = ";".join(f"[c{i}]adelay={500 + round(50 * ticks * i)}:all=1[d{i}]" for i in range(starts))
        mixed = "".join(f"[d{i}]" for i in range(starts)) + f"amix=inputs={starts}:normalize=0:duration=longest,apad=pad_dur=0.6,ebur128=peak=true"
        tuned = f"[0:a]aresample={recipes.RATE},asetrate={round(recipes.RATE * pitch)},aresample=48000,volume={min(volume, 1.0)},asplit={starts}{copies}"
        report = subprocess.run(
            ["ffmpeg", "-nostdin", "-hide_banner", "-i", str(soundgen.OUT / f"{name}.ogg"), "-filter_complex", f"{tuned};{delayed};{mixed}", "-f", "null", "-"],
            check=True, capture_output=True, text=True,
        ).stderr
        loudest = max(float(m) for m in re.findall(r" M:\s*(-?[\d.]+)", report))
        return loudest, float(re.findall(r"Peak:\s+(-?[\d.]+) dBFS", report)[-1])

    def test_the_hush_closes_on_a_pod_under_the_hull_alarm_and_over_the_drill(self):
        # The alarm says that the hull is about to go, which the hold may bring about: it stays the louder (#920).
        hold = self.as_called("creature.hush_hold")
        self.assertLess(hold, self.as_called(self.HULL_ALARM) - 1)
        self.assertGreater(hold, max(self.loudest(loop) for loop in self.DRILLS))
        crushing = self.as_called("creature.hush_tighten")  # The grip's creak again at each crush.
        self.assertLess(crushing, hold - 1)
        self.assertGreater(crushing, max(self.loudest(loop) for loop in self.DRILLS) + 1)
        between = re.search(r"new Hold\(\d+, (\d+),", (MAIN / "creature/hush/HushTuning.java").read_text())
        self.assertIsNotNone(between, "HushTuning.DEFAULT no longer reads `new Hold(grace, crush, ...`")
        [entry] = self.entries("creature.hush_tighten")
        pitch = self.CALLS["creature.hush_tighten"][1]
        self.assertLessEqual(ticks_played(self.name(entry)) / pitch, int(between[1]))  # Over before the next crush's.
        self.assertGreater(hold, self.loudest("creature.limpet_knock"))  # What may be on the same hull, and is less urgent.

    def test_a_sound_that_repeats_does_not_pile_up_on_itself(self):
        # Each at the shortest interval its tuning gives. The roof's creak, every 10 ticks, once summed to more than the hull alarm (#2448).
        hull = self.as_called(self.HULL_ALARM)
        for event, ticks in repeat_ticks().items():
            [entry] = self.entries(event)
            volume, pitch = self.CALLS[event] if event in self.CALLS else (ui_volumes()[event], 1.0)
            loudest, peak = self.repeated(self.name(entry), volume * entry.get("volume", 1.0), pitch * entry.get("pitch", 1.0), ticks)
            with self.subTest(event=event, ticks=ticks):
                if ticks_played(self.name(entry)) / pitch > ticks:  # Runs on under the next. A shorter one only fits the 0.4 s twice.
                    self.assertLess(loudest, self.as_called(event) + 1.5)
                self.assertLess(loudest, hull + 0.5)
                self.assertLess(peak, 0.0)

    def test_the_hull_never_stops_sounding_in_lava(self):
        self.assertGreater(ticks_played("pod/hull_burning"), repeat_ticks()["pod.hull_burning"])

    def test_a_swelling_drifters_hiss_holds_and_climbs(self):
        # Drifter plays it once a second as it swells, at pitch 0.7 up to 1.4: over the drill at both ends, and never cut far short of the next.
        drill = max(self.loudest(loop) for loop in self.DRILLS)
        for pitch in (0.7, 1.4):
            self.assertGreater(self.loudest("creature.drifter_hiss", self.CALLS["creature.drifter_hiss"][0], pitch), drill + 2, pitch)
        left = recipes.render("creature/drifter_hiss").left
        self.assertGreater(len(left) / recipes.RATE / 1.4, 0.6)
        steps = self.windows(left, 0.1)
        self.assertGreater(steps[5], 1.5 * steps[0])

    def test_a_drifter_is_told_from_the_gas_leak_and_its_burst_is_no_blast(self):
        self.assertGreater(self.share(recipes.render("creature/drifter_hiss").left, 20, 600), 0.15)
        burst = recipes.render("creature/drifter_burst").left
        self.assertLess(self.share(burst, 20, 200), 0.2)
        self.assertGreater(self.share(recipes.render("layer/cave_in").left, 20, 200), 0.5)
        # The gas goes on after the pop.
        steps = self.windows(burst, 0.1)
        self.assertGreater(steps[0], 2 * steps[4])
        self.assertGreater(steps[6], 0.1 * steps[0])

    def test_the_gas_leak_and_the_burning_hull_are_no_one_hiss(self):
        # The leak is thin and high; the burn has a boil under it.
        self.assertLess(self.share(recipes.render("pod/seep_hiss").left, 20, 600), 0.02)
        self.assertGreater(self.share(recipes.render("pod/hull_burning").left, 20, 600), 0.3)

    def test_the_suit_presses_harder_as_its_reserve_goes(self):
        # SuitTicker: one rasp at 30 s, two each second at 10 s, and two drawn out when it is spent. A life hangs on it, so it is heard over a drill.
        low, critical, spent = self.as_called("suit.warning"), self.loudest("suit.critical", pitch=1.2), self.as_called("suit.critical")
        self.assertGreater(low, max(self.loudest(drill) for drill in self.DRILLS) + 1)
        self.assertGreater(critical, low + 2)
        self.assertGreater(spent, critical)

    def test_a_transmission_comes_in_as_loud_as_hals_radio(self):
        self.assertAlmostEqual(self.loudest("radio.hal", transmission_volume()), self.as_called("transmission.incoming"), delta=1.0)

    def test_a_harder_crash_is_heard_as_one(self):
        # PodCuesTuning's crash: 0.65 and 1.15 for a scrape, 1 and 0.75 for a hit of two fifths of the hull.
        self.assertGreater(self.as_called("pod.crash"), self.loudest("pod.crash", 0.65, 1.15) + 3)

    @staticmethod
    def windows(signal, length):
        """The RMS of each `length` seconds of the signal."""
        count = dsp.seconds(length)
        return [math.sqrt(sum(v * v for v in signal[at : at + count]) / count) for at in range(0, len(signal) - count, count)]

    @staticmethod
    def share(signal, low, high):
        """The share of a signal's energy between two frequencies."""
        band = dsp.filt(dsp.filt(signal, "hp", low, 0.7), "lp", high, 0.7)
        return sum(v * v for v in band) / sum(v * v for v in signal)

    def test_the_strained_load_is_a_dull_blow_and_no_alarm(self):
        # Every alarm is a held or repeated tone with most of itself over 400 Hz; the thud has almost nothing there and dies at once.
        thud = recipes.render("cargo/full").left
        self.assertLess(self.share(thud, 400, 8000), 0.15)
        for alarm in ("alarm/fuel_low", "alarm/fuel_critical", "alarm/hull_critical"):
            self.assertGreater(self.share(recipes.render(alarm).left, 400, 8000), 0.6, alarm)
        steps = self.windows(thud, 0.05)
        self.assertGreater(steps[0], 4 * steps[5])

    def test_an_ore_is_no_confirmed_press(self):
        # The press holds its tone: 0.1 to 0.2 s in it is still sounding, where the drop has rung out but for one faint bounce.
        press = self.windows(recipes.render("ui/confirm").left, 0.05)
        self.assertGreater(press[3], 0.4 * press[0])
        for name in ("cargo/collect_1", "cargo/collect_2", "cargo/collect_3", "cargo/collect_4"):
            drop = self.windows(recipes.render(name).left, 0.05)
            self.assertLess(drop[3], 0.25 * drop[0], name)

    def test_an_ore_rings_clear_of_the_drill(self):
        def ring(signal):
            for _ in range(2):
                signal = dsp.filt(signal, "bp", 640, 2.0)
            return max(self.windows(signal, 0.05))

        loops = [ring([v * self.entries(drill)[0]["volume"] for v in recipes.render(self.name(self.entries(drill)[0])).left]) for drill in self.DRILLS]
        for entry in self.entries("cargo.collect"):
            over = 20 * math.log10(ring(recipes.render(self.name(entry)).left) / max(loops))
            self.assertGreater(over, 6, entry["name"])

    def test_a_run_of_ores_is_even_and_never_buries_the_drill(self):
        # The four drops at both ends of PodCuesTuning's pitch spread: none leaps out of a run, and each is under the drill it falls through.
        spread = [level for pitch in (0.92, 1.08) for level in self.levels("cargo.collect", pitch=pitch)]
        self.assertLess(max(spread) - min(spread), 3)
        self.assertLess(max(spread), min(self.loudest(drill) for drill in self.DRILLS) - 3)
        # Short: dozens of them make a hold.
        for entry in self.entries("cargo.collect"):
            self.assertLessEqual(len(recipes.render(self.name(entry)).left) / recipes.RATE, 0.3)


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class ListenerHeardTest(unittest.TestCase):
    """#928: a Listener is heard over the pod's own drill, which is what wakes most of them, before it is there; and its cut always is."""

    def drill(self):
        return max(OwnCuesTest.loudest(loop) for loop in OwnCuesTest.DRILLS)

    def heard(self, event, blocks):
        return OwnCuesTest.heard_at(f"creature.listener_{event}", *called(f"creature.listener_{event}"), blocks)

    def test_one_that_wakes_or_walks_20_blocks_off_is_heard_over_the_drill(self):
        for event in ("wake", "walk"):
            with self.subTest(event=event):
                self.assertGreater(self.heard(event, 20), self.drill() + 1)

    def test_its_cut_is_heard_over_the_drill(self):
        # On the roof of a Badger, about 4 blocks over who sits in it.
        self.assertGreater(self.heard("cut", 4), self.drill() + 3)

    def test_its_leaving_only_informs(self):
        self.assertLess(self.heard("leave", 0), self.heard("walk", 0) - 1)

    def test_none_is_over_the_hull_alarm_or_at_full_scale(self):
        close = over_full_scale(soundgen.OUT, 0.95)
        for event in ("wake", "walk", "cut", "leave"):
            with self.subTest(event=event):
                self.assertLess(self.heard(event, 0), OwnCuesTest.as_called(OwnCuesTest.HULL_ALARM))
                self.assertNotIn(f"creature/listener_{event}", close)


class GreatListenerHeardTest(unittest.TestCase):
    """#929: a leg over the pod is its crew's only warning beside the dust, so it is heard over their drill, and so is the blow."""

    def heard(self, event, blocks):
        return OwnCuesTest.heard_at(f"creature.great_listener_{event}", *called(f"creature.great_listener_{event}"), blocks)

    def drill(self):
        return max(OwnCuesTest.loudest(loop) for loop in OwnCuesTest.DRILLS)

    def test_a_leg_overhead_and_its_blow_are_heard_over_the_drill(self):
        for event, blocks, over in (("lift", 8, 1), ("strike", 8, 3), ("stand", 20, 0), ("fold", 20, 0), ("rise", 20, 0), ("draw", 20, 0)):
            with self.subTest(event=event):
                self.assertGreater(self.heard(event, blocks), self.drill() + over)

    def test_none_is_over_the_hull_alarm_or_at_full_scale(self):
        close = over_full_scale(soundgen.OUT, 0.95)
        for event in ("wake", "stand", "lift", "strike", "fold", "rise", "draw", "leave"):
            with self.subTest(event=event):
                self.assertLess(self.heard(event, 0), OwnCuesTest.as_called(OwnCuesTest.HULL_ALARM))
                self.assertNotIn(f"creature/great_listener_{event}", close)

    def test_a_suit_that_runs_out_of_air_is_heard_over_all_of_the_fight(self):
        # Nobody lives through standing nearer than 4 blocks to a strike; the client starts what AirDuck names at its share.
        duck = (REPO / "src/client/java/io/github/pkeppeler/deepcharter/client/sound/AirDuck.java").read_text()
        share = 20 * math.log10(float(re.search(r"SHARE = ([\d.]+)f", duck)[1]))
        fight = (SOUND_TUNING.parents[1] / "creature/greatlistener/GreatListenerSound.java").read_text()
        warning = min(OwnCuesTest.loudest(event, 1.0, 1.2) for event in ("suit.warning", "suit.critical"))
        events = sound_events()
        for name, volume in re.findall(r"DeepSound\.(\w+)\.event\(\), SoundSource\.HOSTILE, (\w+),", fight):
            with self.subTest(sound=name):
                if volume == "1f":  # A charge being set: a click in the hand.
                    continue
                self.assertIn(f"DeepSound.{name},", duck.replace(")", ","))
                loud = OwnCuesTest.heard_at(events[name], {"LAIR": 4.0, "LEG": 3.0}[volume], 1.0, 4)
                self.assertLess(loud + share, warning - 1)

    def test_its_hum_is_heard_over_a_pod_at_rest_and_farther_off_over_the_drone_and_is_under_every_alarm(self):
        def hum(blocks):
            return OwnCuesTest.heard_at("creature.great_listener_call", 1.0, 1.0, blocks)

        self.assertGreater(hum(24), OwnCuesTest.loudest("pod.engine_idle"))
        self.assertGreater(hum(48), OwnCuesTest.loudest("ambient.layer_5_loop") + 2)
        self.assertLess(hum(0), min(OwnCuesTest.as_called(alarm) for alarm in (OwnCuesTest.HULL_ALARM, *OwnCuesTest.FUEL_ALARMS)))
        self.assertNotIn("creature/great_listener_call", over_full_scale(soundgen.OUT, 0.95))

    def test_the_game_knows_how_long_its_hum_plays(self):
        # GreatListenerCall plays the next only once this one is over: it counts GreatListenerTuning.Call.soundTicks.
        java = (SOUND_TUNING.parents[1] / "creature/greatlistener/GreatListenerTuning.java").read_text()
        self.assertEqual(ticks_played("creature/great_listener_call"), int(re.search(r"new Call\(\d+, \d+, (\d+), \d+\)", java).group(1)))

    def test_the_tone_of_a_leg_overhead_climbs_until_it_falls(self):
        signal = recipes.render("creature/great_listener_lift").left
        third = len(signal) // 4
        crossings = [sum(a < 0 <= b for a, b in zip(part, part[1:])) for part in (signal[:third], signal[2 * third : 3 * third])]
        self.assertGreater(crossings[1], 1.3 * crossings[0])


class LoudCallsTest(unittest.TestCase):
    """#2448: SoundRangeTest works out how far a sound is heard from a table of the calls louder than 1. The table has to be what the calls say."""

    TABLE = REPO / "src/gametest/java/io/github/pkeppeler/deepcharter/test/SoundRangeTest.java"

    def test_the_range_tests_table_is_what_the_calls_say(self):
        events = sound_events()
        table = {events[name]: float(volume) for name, volume in re.findall(r"LOUDER\.put\(DeepSound\.(\w+), ([\d.]+)f\);", self.TABLE.read_text())}
        self.assertEqual({event: volume for event, (volume, _) in server_calls().items() if volume > 1}, table)


class ChannelTest(unittest.TestCase):
    def channels(self, name):
        return first_sounds.ogg_channels(soundgen.OUT / f"{name}.ogg")

    def test_only_the_sounds_listed_mono_are_mono(self):
        for name in recipes.RECIPES:
            self.assertEqual(1 if name in recipes.MONO else 2, self.channels(name), name)


class FuelAlarmTest(unittest.TestCase):
    """#1597: the low-fuel alarms are our own harsh pulses, and critical is plainly more urgent than low."""

    @staticmethod
    def sounding(name):
        """The sounding part, not the klaxon's gap."""
        return recipes.render(name).left[: dsp.seconds(0.3)]

    @classmethod
    def rms(cls, name):
        left = cls.sounding(name)
        return math.sqrt(sum(v * v for v in left) / len(left))

    @classmethod
    def crossings(cls, name):
        left = cls.sounding(name)
        return sum(1 for a, b in zip(left, left[1:]) if (a < 0) != (b < 0)) / (len(left) / recipes.RATE)

    def test_critical_is_louder_denser_and_higher_than_low(self):
        self.assertGreater(self.rms("alarm/fuel_critical"), self.rms("alarm/fuel_low") * 1.15)
        self.assertGreater(self.crossings("alarm/fuel_critical"), self.crossings("alarm/fuel_low") * 1.3)

    def test_each_pulse_has_its_designed_length(self):
        # LowFuelBeep repeats the buzzer every 30 ticks and the klaxon every 10; the klaxon is its whole period.
        self.assertIn(ticks_played("alarm/fuel_low"), (6, 7))
        self.assertEqual(10, ticks_played("alarm/fuel_critical"))

    def test_the_klaxon_leaves_a_gap_for_the_pods_other_cues(self):
        left = recipes.render("alarm/fuel_critical").left
        sounding, gap = left[: dsp.seconds(0.3)], left[dsp.seconds(0.3) :]
        self.assertEqual(dsp.seconds(0.2), len(gap))
        self.assertEqual(0.0, max(abs(v) for v in gap))
        self.assertGreater(sum(abs(v) for v in sounding) / len(sounding), 0.1)

    def test_peaks_leave_headroom_and_critical_is_louder(self):
        low = max(abs(v) for v in recipes.render("alarm/fuel_low").left)
        critical = max(abs(v) for v in recipes.render("alarm/fuel_critical").left)
        self.assertAlmostEqual(0.7, low, places=2)
        self.assertAlmostEqual(0.85, critical, places=2)

    @staticmethod
    def bright(signal):
        """The share of a signal's energy above 1.5 kHz: a buzz has it in its harmonics, a plain tone does not."""
        high = dsp.filt(signal, "hp", 1500, 0.7)
        return sum(v * v for v in high) / sum(v * v for v in signal)

    def test_each_alarm_is_a_buzz_and_a_plain_tone_is_not(self):
        # Measured: 0.18 for the buzzer, 0.41 for the klaxon. A sine of the alarm's pitch measures 0.006 to 0.10.
        for name, floor, pitch in (("alarm/fuel_low", 0.12, 415.0), ("alarm/fuel_critical", 0.3, 880.0)):
            self.assertGreater(self.bright(recipes.render(name).left), floor, name)
            self.assertLess(self.bright(dsp.sine(dsp.seconds(0.3), pitch)), floor, f"a sine at {pitch} Hz")

    def test_neither_alarm_maps_to_a_vanilla_sound(self):
        sounds = json.loads((SOUNDS.parent.parent / "src/main/resources/assets/deepcharter/sounds.json").read_text())
        for event, file in (("fuel.low", "alarm/fuel_low"), ("alarm.fuel_critical", "alarm/fuel_critical")):
            self.assertEqual([{"name": f"deepcharter:{file}"}], sounds[event]["sounds"], event)


HULL_ALARM = Path(__file__).resolve().parents[2] / "src/main/java/io/github/pkeppeler/deepcharter/pod/HullAlarm.java"


def crossing_rate(signal):
    """Zero crossings a second: a rough pitch."""
    return sum(1 for a, b in zip(signal, signal[1:]) if (a < 0) != (b < 0)) / (len(signal) / recipes.RATE)


class HullAlarmTest(unittest.TestCase):
    """#1664: the low-hull alarm is a harsh cockpit whoop of our own, plainly not one of the fuel alarms."""

    NAME = "alarm/hull_critical"

    def test_the_whoop_fits_the_fastest_repeat(self):
        # HullAlarm repeats it every FAST_TICKS at an empty hull: one whoop must end before the next starts.
        fast = int(re.search(r"FAST_TICKS = (\d+);", HULL_ALARM.read_text()).group(1))
        self.assertLess(ticks_played(self.NAME), fast)

    def test_the_pitch_falls_and_the_fuel_alarms_do_not(self):
        # The fuel buzzer holds one pitch and the klaxon steps once; the hull whoop sweeps down through its length.
        left = recipes.render(self.NAME).left
        third = len(left) // 3
        self.assertGreater(crossing_rate(left[:third]), crossing_rate(left[-third:]) * 1.5)
        buzzer = recipes.render("alarm/fuel_low").left
        self.assertLess(crossing_rate(buzzer[: len(buzzer) // 3]), crossing_rate(buzzer[-(len(buzzer) // 3) :]) * 1.5)

    def test_it_is_a_harsh_alarm_not_a_plain_tone(self):
        left = recipes.render(self.NAME).left
        self.assertGreater(FuelAlarmTest.bright(left), 0.2)

    def test_it_is_as_loud_as_the_klaxon(self):
        self.assertAlmostEqual(0.85, max(abs(v) for v in recipes.render(self.NAME).left), places=2)

    def test_the_event_maps_to_our_own_sound(self):
        sounds = json.loads((SOUNDS.parent.parent / "src/main/resources/assets/deepcharter/sounds.json").read_text())
        self.assertEqual([{"name": f"deepcharter:{self.NAME}"}], sounds["alarm.hull_critical"]["sounds"])


class TerminalHumTest(unittest.TestCase):
    """#1943: the hum a terminal screen plays is low and soft, with nothing harsh in the 2 to 5 kHz band, and it sits under the screen's
    own sounds."""

    NAME = "terminal/hum_loop"

    @staticmethod
    def rms(signal):
        return math.sqrt(sum(v * v for v in signal) / len(signal))

    @staticmethod
    def volume(event):
        sounds = json.loads((SOUNDS.parent.parent / "src/main/resources/assets/deepcharter/sounds.json").read_text())
        return sounds[event]["sounds"][0].get("volume", 1.0)

    def test_nothing_above_two_kilohertz_is_more_than_a_trace(self):
        # The old hum's relay ticks and its whine near 8 kHz held 2% of its level up there; this hum holds about a tenth of a percent.
        left = recipes.render(self.NAME).left
        bright = dsp.filt(dsp.filt(left, "hp", 2000, 0.7), "hp", 2000, 0.7)
        self.assertLess(self.rms(bright), 0.005 * self.rms(left))

    def test_it_sits_well_under_the_screens_own_sounds(self):
        hum = self.rms(recipes.render(self.NAME).left) * self.volume("music.terminal")
        for event, name in (("ui.purchase", "ui/purchase"), ("ui.sale", "ui/sale"), ("ui.error", "ui/error")):
            ui = self.rms(recipes.render(name).left) * self.volume(event)
            self.assertLess(hum, ui / 3, event)


Level = collections.namedtuple("Level", "integrated spread loudest peak")


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class SurfaceWindTest(unittest.TestCase):
    """#2252: with every slider at 100% the surface wind sits under the pod, the terminals and speech, its loudest gust included. Every level
    is as played: the file, times its sounds.json volume, times the volume of the instance the client plays (1 unless a test passes it)."""

    WIND = "ambient.surface_loop"
    LOOPS = ("pod.engine_idle", "pod.engine_drive", "pod.engine_drill_side", "pod.engine_drill_down", "pod.rotor", "music.terminal")
    @staticmethod
    def as_played(event, instance_volume=1.0, filters=""):
        """A Level for each file of the event: integrated LUFS, loudness range (LU), loudest 0.4 s (LUFS), true peak (dBFS), by ffmpeg's ebur128.
        A file is repeated, because a click is shorter than the 0.4 s the meter needs. `filters` go before the meter, each ending in a comma."""
        sounds = json.loads((SOUNDS.parent.parent / "src/main/resources/assets/deepcharter/sounds.json").read_text())
        levels = []
        for entry in sounds[event]["sounds"]:
            ogg = soundgen.OUT / f"{entry['name'].removeprefix('deepcharter:')}.ogg"
            report = loudness_report(ogg, filters)
            gain = 20 * math.log10(entry.get("volume", 1.0) * instance_volume)
            integrated = float(re.findall(r"I:\s+(-?[\d.]+) LUFS", report)[-1]) + gain
            spread = float(re.findall(r"LRA:\s+(-?[\d.]+) LU", report)[-1])
            loudest = max(float(m) for m in re.findall(r" M:\s*(-?[\d.]+)", report)) + gain
            peak = float(re.findall(r"Peak:\s+(-?[\d.]+) dBFS", report)[-1]) + gain
            levels.append(Level(integrated, spread, loudest, peak))
        return levels

    def test_its_loudest_gust_is_well_under_the_pod_the_terminals_and_speech(self):
        [wind] = self.as_played(self.WIND)
        for event, instance_volume in [*((loop, 1.0) for loop in self.LOOPS), ("radio.hal", transmission_volume())]:
            quietest = min(level.integrated for level in self.as_played(event, instance_volume))
            self.assertLess(wind.loudest, quietest - 6, event)

    def test_a_typing_click_stands_out_of_it(self):
        # A click is judged by its peak: it lasts a few hundredths of a second, so a 0.4 s loudness measures mostly the gap after it.
        [wind] = self.as_played(self.WIND)
        for instance_volume in (ui_volumes()["ui.typewriter"], transmission_volume()):
            self.assertGreater(min(level.peak for level in self.as_played("ui.typewriter", instance_volume)), wind.peak)

    def test_the_groan_stands_a_little_over_it(self):
        [wind] = self.as_played(self.WIND)
        [groan] = self.as_played("ambient.surface_groan")
        over = groan.loudest - wind.loudest
        self.assertTrue(0 < over <= 6, over)

    def test_it_still_blows_but_its_gusts_do_not_leap_out(self):
        # Over ten repeats the range reads about 1 LU wider than over one.
        [wind] = self.as_played(self.WIND)
        self.assertTrue(2 <= wind.spread <= 5, wind.spread)
        # Quiet, not gone: a silent surface would lose its place.
        self.assertGreater(wind.integrated, -40)


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class TowerWarningTest(unittest.TestCase):
    """#2512: a light tower running low is a machine on a mast, heard from where it stands. The server sends it within 16 x the call
    volume."""

    EVENT = "light.low"
    PILOT_ALARMS = ("alarm.hull_critical", "alarm.fuel_critical", "fuel.low", "fuel.return_chime", "pod.air_low")

    def heard_at(self, blocks):
        return OwnCuesTest.heard_at(self.EVENT, *called(self.EVENT), blocks)

    def test_at_the_lamps_foot_it_is_under_every_pod_alarm(self):
        for alarm in self.PILOT_ALARMS:
            with self.subTest(alarm=alarm):
                self.assertLess(self.heard_at(1), OwnCuesTest.as_called(alarm) - 2)

    def test_at_the_edge_of_the_light_it_is_sent_and_heard_over_the_layers_drone(self):
        radius = tuned("outpost/tower/LightTowerTuning.java", "LightTowerTuning", "radius")
        self.assertGreater(16 * max(called(self.EVENT)[0], 1), radius)
        for layer in LayerDroneTest.LAYERS:
            with self.subTest(layer=layer):
                self.assertGreater(self.heard_at(radius), OwnCuesTest.loudest(f"ambient.layer_{layer}_loop") + 2)

    def test_it_is_silent_well_before_a_hundred_blocks(self):
        self.assertLessEqual(OwnCuesTest.fade_blocks(self.EVENT, called(self.EVENT)[0]), 64)
        self.assertLessEqual(16 * max(called(self.EVENT)[0], 1), 64)


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class PadCountTest(unittest.TestCase):
    """#2512: a pad counts a launch down from a loudspeaker on the pad, not with the cab's return chime."""

    EVENT = "pad.count"

    def at_the_pads_edge(self, pitch):
        """How loud a beat is at the edge of a plate, where whoever it sends stands or sits."""
        edge = tuned("pad/PadTuning.java", "PadTuning", "podOnPlate")
        return OwnCuesTest.heard_at(self.EVENT, *called(self.EVENT, pitch), edge)

    def pitches(self):
        last = float(re.search(r"float LAST_PITCH = ([\d.]+)f;", (MAIN / "pad/PadCountdown.java").read_text())[1])
        self.assertGreaterEqual(last, 1.3, "the last beat has to be told apart")
        return 1.0, last

    def test_the_pilot_hears_it_over_the_idling_engine_and_it_is_under_every_pod_alarm(self):
        for pitch in self.pitches():
            with self.subTest(pitch=pitch):
                self.assertGreater(self.at_the_pads_edge(pitch), OwnCuesTest.loudest("pod.engine_idle") + 1)
                for alarm in TowerWarningTest.PILOT_ALARMS:
                    self.assertLess(self.at_the_pads_edge(pitch), OwnCuesTest.as_called(alarm) - 0.5, alarm)

    def test_it_is_silent_well_before_a_hundred_blocks(self):
        volume = called(self.EVENT, 1.0)[0]
        self.assertLessEqual(OwnCuesTest.fade_blocks(self.EVENT, volume), 48)
        self.assertLessEqual(16 * max(volume, 1), 48)


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class UndertowTest(unittest.TestCase):
    """#922: its warnings are heard through the drill from where it makes them, and by one who plays on a laptop's speakers."""

    # The file's volume is in sounds.json; a call volume over 1 is only heard farther off.
    VOLUMES = {
        name: float(volume)
        for name, volume in re.findall(r"float (\w+) = ([\d.]+)f;", (MAIN / "creature/undertow/UndertowSound.java").read_text())
    }
    # Blocks from the pod at which it circles and lies: UndertowTuning's Body.circle.
    AWAY = 20
    LAPTOP = "highpass=f=150,"

    def loudest(self, event, filters=""):
        [level] = SurfaceWindTest.as_played(event, filters=filters)
        return level.loudest

    def far(self, event, volume, blocks, filters=""):
        reach = OwnCuesTest.fade_blocks(event, volume)
        return self.loudest(event, filters) + 20 * math.log10(1 - blocks / reach)

    def test_a_small_speaker_plays_most_of_each(self):
        for part in ("stir", "draw", "coil", "crush", "cut", "hurt", "throw", "wall", "sink"):
            event = f"creature.undertow_{part}"
            with self.subTest(event=event):
                self.assertGreater(self.loudest(event, self.LAPTOP), self.loudest(event) - 9)

    def test_its_warnings_carry_from_where_it_lies_to_the_pod(self):
        drill = max(self.loudest(loop) for loop in OwnCuesTest.DRILLS)
        drone = self.loudest("ambient.layer_2_loop")  # The Basin's own.
        for event, volume in (("creature.undertow_stir", "LAIR"), ("creature.undertow_draw", "SHAPE")):
            with self.subTest(event=event):
                there = self.far(event, self.VOLUMES[volume], self.AWAY)
                self.assertGreater(there, drill - 1)
                self.assertGreater(there, drone + 6)

    def test_its_crush_is_heard_through_the_drill_that_cuts_it_and_under_the_hull_alarm(self):
        crush = self.loudest("creature.undertow_crush")
        self.assertGreater(crush, max(self.loudest(loop) for loop in OwnCuesTest.DRILLS))
        self.assertLess(crush, OwnCuesTest.loudest(OwnCuesTest.HULL_ALARM) - 1)


@unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to measure loudness")
class LayerDroneTest(unittest.TestCase):
    """#2304: with every slider at 100% each layer's drone sits under the pod's loops and over the surface wind, and ducked under a voice or a
    terminal's hum it sits under those too. Levels are measured as SurfaceWindTest measures them."""

    LAYERS = (1, 2, 5, 6, "6_pulse")  # Layer 6 has two: the Arteries' own has the rivers' beat in it.
    SHOTS = {5: ("chime",), 6: (), "6_pulse": ()}
    VOICES = ("radio.hal", "music.terminal")
    SMALL_SPEAKERS = "highpass=f=120,"

    def level(self, event, filters=""):
        [level] = SurfaceWindTest.as_played(event, filters=filters)
        return level

    @staticmethod
    def voice_duck_db():
        """The gain in dB of the drone's share under a voice, read from SoundTuning."""
        source = SOUNDS.parent.parent / "src/main/java/io/github/pkeppeler/deepcharter/sound/SoundTuning.java"
        return 20 * math.log10(float(re.search(r"float VOICE_DUCK = ([\d.]+)f;", source.read_text())[1]))

    def test_every_biomes_loop_is_the_winds_or_a_drone_measured_here(self):
        loops = set()
        for biome in (SOUNDS.parent.parent / "src/main/resources/data/deepcharter/worldgen/biome").glob("*.json"):
            ambient = json.loads(biome.read_text()).get("attributes", {}).get("minecraft:audio/ambient_sounds", {})
            if "loop" in ambient:
                loops.add(ambient["loop"].removeprefix("deepcharter:"))
        self.assertEqual(loops, {SurfaceWindTest.WIND, *(f"ambient.layer_{layer}_loop" for layer in self.LAYERS)})

    def test_at_rest_each_drones_loudest_swell_is_well_under_every_pod_loop(self):
        for event in (loop for loop in SurfaceWindTest.LOOPS if loop.startswith("pod.")):
            quietest = min(level.loudest for level in SurfaceWindTest.as_played(event))
            for layer in self.LAYERS:
                with self.subTest(layer=layer, under=event):
                    self.assertLess(self.level(f"ambient.layer_{layer}_loop").loudest, quietest - 6)

    def test_ducked_each_drones_loudest_swell_is_well_under_speech_and_the_terminals_hum(self):
        duck = self.voice_duck_db()
        for event in self.VOICES:
            instance_volume = transmission_volume() if event == "radio.hal" else 1.0
            quietest = min(level.integrated for level in SurfaceWindTest.as_played(event, instance_volume))
            for layer in self.LAYERS:
                with self.subTest(layer=layer, under=event):
                    self.assertLess(self.level(f"ambient.layer_{layer}_loop").loudest + duck, quietest - 6)

    def test_each_drone_is_no_quieter_than_the_surface_wind_on_small_speakers(self):
        # A 120 Hz high-pass stands in for a laptop's speakers, which play little of a drone's lowest tones.
        wind = self.level(SurfaceWindTest.WIND, filters=self.SMALL_SPEAKERS)
        for layer in self.LAYERS:
            with self.subTest(layer=layer):
                drone = self.level(f"ambient.layer_{layer}_loop", filters=self.SMALL_SPEAKERS)
                self.assertGreaterEqual(drone.loudest, wind.loudest)

    def test_each_drone_is_heavier_than_the_surface_wind_ducked_or_not(self):
        wind = self.level(SurfaceWindTest.WIND)
        duck = self.voice_duck_db()
        for layer in self.LAYERS:
            with self.subTest(layer=layer):
                drone = self.level(f"ambient.layer_{layer}_loop")
                self.assertGreater(drone.integrated + duck, wind.integrated)
                self.assertGreater(drone.loudest + duck, wind.loudest)

    def test_the_creak_and_the_knock_stand_a_little_over_their_drone(self):
        for layer in self.LAYERS:
            drone = self.level(f"ambient.layer_{layer}_loop")
            for shot in self.SHOTS.get(layer, ("creak", "knock")):
                with self.subTest(layer=layer, shot=shot):
                    over = self.level(f"ambient.layer_{layer}_{shot}").loudest - drone.loudest
                    self.assertTrue(0 < over <= 6, over)


if __name__ == "__main__":
    unittest.main()
