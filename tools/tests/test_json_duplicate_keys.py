"""No JSON file the build reads repeats a key inside one object (#1713).

Python's `json`, Groovy's `JsonSlurper` and Minecraft's codecs all let the last copy of a repeated key win without a word, so in #1696
`src/lang/en_us/pod_towing.json` held `deepcharter.pod.rescue.stranded` twice and one of its two lines was dead. `mergeLang` rejects a key
repeated across fragments, never one repeated inside a fragment; this rejects that, at any depth, in every `*.json` and `*.mcmeta` under
`src/` (the resource roots, the lang fragments and the gametest templates). Pure Python, so every push's `tool-tests` and the pre-push
hook run it whatever paths the push changes.
"""
import json
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
SUFFIXES = (".json", ".mcmeta")


class _Object(dict):
    """A parsed JSON object that remembers the keys it saw more than once, which `dict` alone forgets."""

    def __init__(self, pairs: list[tuple[str, object]]) -> None:
        super().__init__(pairs)
        seen: set[str] = set()
        self.repeated: list[str] = []
        for key, _ in pairs:
            if key in seen and key not in self.repeated:
                self.repeated.append(key)
            seen.add(key)


def _repeats(node: object, where: str) -> list[str]:
    """Each repeated key at or below `node`, as `<json path>: '<key>'`."""
    found: list[str] = []
    if isinstance(node, _Object):
        found += [f"{where}: '{key}'" for key in node.repeated]
        for key, value in node.items():
            found += _repeats(value, f"{where}.{key}")
    elif isinstance(node, list):
        for index, value in enumerate(node):
            found += _repeats(value, f"{where}[{index}]")
    return found


def duplicate_keys(path: Path, root: Path) -> list[str]:
    """Each key `path` repeats inside one object, as `<file relative to root> <json path>: '<key>'`."""
    rel = path.relative_to(root).as_posix()
    try:
        parsed = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=_Object)
    except json.JSONDecodeError as error:
        raise ValueError(f"{rel} is not valid JSON: {error}") from error
    return [f"{rel} {entry}" for entry in _repeats(parsed, "$")]


def scan(root: Path) -> list[str]:
    """Every repeated key in the JSON files under `root/src`."""
    files = sorted(p for p in (root / "src").rglob("*") if p.is_file() and p.suffix in SUFFIXES)
    return [entry for path in files for entry in duplicate_keys(path, root)]


class JsonDuplicateKeysTest(unittest.TestCase):
    def test_no_json_file_under_src_repeats_a_key(self) -> None:
        found = scan(ROOT)
        self.assertEqual(found, [], "a key repeated inside one JSON object (the last copy wins silently; keep one):\n" + "\n".join(found))

    def test_the_scan_finds_files_in_main_gametest_and_lang(self) -> None:
        # src/client holds no JSON today; the scan walks all of src/, so it is covered once it does.
        files = {p.relative_to(ROOT).parts[:2] for p in (ROOT / "src").rglob("*") if p.suffix in SUFFIXES}
        for root in (("src", "main"), ("src", "gametest"), ("src", "lang")):
            self.assertIn(root, files)

    def test_a_planted_duplicate_is_named_by_file_and_key_at_the_top_and_nested(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            lang = root / "src" / "lang" / "en_us"
            lang.mkdir(parents=True)
            (lang / "pod.json").write_text('{"a.k": "1", "b.k": "2", "a.k": "3"}', encoding="utf-8")
            data = root / "src" / "main" / "resources" / "data"
            data.mkdir(parents=True)
            (data / "table.json").write_text('{"pools": [{"rolls": 1, "bonus": {"n": 1, "n": 2}}], "type": "x"}', encoding="utf-8")
            (data / "pack.mcmeta").write_text('{"pack": {"description": "d", "description": "e"}}', encoding="utf-8")
            (data / "clean.json").write_text('{"a": {"k": 1}, "b": {"k": 2}}', encoding="utf-8")
            self.assertEqual(
                scan(root),
                [
                    "src/lang/en_us/pod.json $: 'a.k'",
                    "src/main/resources/data/pack.mcmeta $.pack: 'description'",
                    "src/main/resources/data/table.json $.pools[0].bonus: 'n'",
                ],
            )

    def test_a_malformed_file_fails_naming_the_file(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            lang = root / "src" / "lang" / "en_us"
            lang.mkdir(parents=True)
            (lang / "broken.json").write_text('{"a.k": }', encoding="utf-8")
            with self.assertRaises(ValueError) as caught:
                scan(root)
            self.assertIn("src/lang/en_us/broken.json is not valid JSON: Expecting value", str(caught.exception))


if __name__ == "__main__":
    unittest.main()
