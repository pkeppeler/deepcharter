"""Every recipe of tools/sounds/recipes.py: its committed OGG decodes to it, and it is mono where it must be, closes its loop and does not
clip. Apart from test_soundgen.py, so that each fits a CI part (#2681); the tests here share the samples of every recipe."""
import functools
import shutil
import struct
import subprocess
import sys
import unittest
from pathlib import Path

SOUNDS = Path(__file__).resolve().parent.parent / "sounds"
sys.path.insert(0, str(SOUNDS))

import first_sounds  # noqa: E402
import recipes  # noqa: E402
import soundgen  # noqa: E402


def decode(ogg):
    """The OGG as stereo int16 frames, through ffmpeg."""
    raw = subprocess.run(
        ["ffmpeg", "-v", "error", "-nostdin", "-i", str(ogg), "-f", "s16le", "-ac", "2", "-ar", str(recipes.RATE), "-"],
        check=True,
        capture_output=True,
    ).stdout
    return struct.unpack(f"<{len(raw) // 2}h", raw)


@functools.cache
def samples(name):
    """The 16-bit samples of a recipe, which two tests read for every recipe."""
    return recipes.render(name).interleaved()


class DecodeTest(unittest.TestCase):
    @unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg is needed to decode the OGGs")
    def test_a_committed_ogg_decodes_to_its_recipe(self):
        # A stale OGG (the recipe changed, the file did not) has the right manifest hash and the wrong sound.
        for name in recipes.RECIPES:
            ogg = soundgen.OUT / f"{name}.ogg"
            pcm = samples(name)
            heard = decode(ogg)
            frames = min(len(heard), len(pcm))
            self.assertGreater(frames, len(pcm) * 0.95, f"{name}: the OGG is shorter than its recipe")
            heard_sample, pcm_sample = heard[:frames:7], pcm[:frames:7]
            error = sum((h - p) ** 2 for h, p in zip(heard_sample, pcm_sample))
            energy = sum(p**2 for p in pcm_sample) or 1
            self.assertLess(error / energy, 0.25, f"{name}: the OGG is not the sound its recipe makes")


class RecipeTest(unittest.TestCase):
    def test_a_world_sound_is_mono(self):
        # The engine pans and attenuates mono sounds only; a stereo sound at a place is heard at full volume everywhere.
        for name in recipes.MONO:
            clip = recipes.render(name)
            self.assertEqual(clip.left, clip.right, f"{name}: a mono recipe's channels differ")
            self.assertEqual(1, first_sounds.ogg_channels(soundgen.OUT / f"{name}.ogg"), f"{name}: the committed OGG is not mono")

    def test_a_recipe_makes_the_same_sound_twice(self):
        self.assertEqual(recipes.render("ambient/layer_1_knock").sha256(), recipes.RECIPES["ambient/layer_1_knock"]().sha256())

    def test_a_loop_closes_on_itself(self):
        # The step from the last frame to the first is no bigger than the loudest step inside the sound.
        for name in recipes.RECIPES:
            if not name.endswith("_loop"):
                continue
            left = recipes.render(name).left
            wrap = abs(left[0] - left[-1])
            loudest = max(abs(left[i + 1] - left[i]) for i in range(len(left) - 1))
            self.assertLessEqual(wrap, loudest, f"{name} clicks where it loops")

    def test_no_sound_clips(self):
        for name in recipes.RECIPES:
            loudest = max(map(abs, samples(name)))
            self.assertLess(loudest, 32767, f"{name} clips")
            if name != "music/rest":
                self.assertGreater(loudest, 2000, f"{name} is silent")

    def test_the_hymn_comes_back_slower_with_depth(self):
        lengths = [len(recipes.render(f"hymn/{name}").left) for name in ("colony", "layer_1", "layer_2")]
        self.assertEqual(sorted(lengths), lengths)
        self.assertEqual(3, len(set(lengths)))


if __name__ == "__main__":
    unittest.main()
