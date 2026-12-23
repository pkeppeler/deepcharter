"""Every data attachment type is registered at mod init (#2208).

Fabric skips a saved entry whose type it does not know, and the next save drops it. A type is registered when its class
loads, so each class that calls `AttachmentRegistry.create` must be reached from the entrypoint through `X.init()` and
`X.register*()` calls or method references made inside `init*` and `register*` methods. A GameTest cannot see this: the class has long been loaded by the time it runs.
"""
import re
import tempfile
import unittest
from pathlib import Path

from java_scan import balanced, strip_comments

ROOT = Path(__file__).resolve().parents[2]
ENTRYPOINT = "io/github/pkeppeler/deepcharter/DeepCharter.java"
CREATES = re.compile(r"\bAttachmentRegistry\s*\.\s*(?:(?:create\w*|builder)\s*\(|<)")
# A method declaration named `init*` or `register*`: its return type, its name and the parenthesis of its parameters.
DECLARES = re.compile(r"\b(?:void|[A-Z]\w*(?:<[^<>]*>)?)\s+(?:init|register)\w*\s*(\()")
STEP = re.compile(r"\b([A-Z]\w*)\s*(?:\.\s*(?:init|register\w*)\s*\(|::\s*(?:init|register\w*)\b)")
IMPORT = re.compile(r"^import\s+([\w.]+)\.([A-Z]\w*)\s*;", re.MULTILINE)


def init_code(text: str) -> str:
    """The bodies of the `init*` and `register*` methods that `text` declares."""
    bodies = []
    for declared in DECLARES.finditer(text):
        brace = text.find("{", balanced(text, declared.start(1)))
        if brace >= 0:
            bodies.append(text[brace : balanced(text, brace)])
    return "\n".join(bodies)


def unregistered(sources: Path, entrypoint: str = ENTRYPOINT) -> list[str]:
    """The files under `sources` that create an attachment type and that init never loads."""
    texts = {
        path.relative_to(sources).as_posix(): strip_comments(path.read_text(encoding="utf-8"))
        for path in sources.rglob("*.java")
    }
    reached = {entrypoint}
    queue = [entrypoint]
    while queue:
        current = queue.pop()
        text = texts[current]
        imported = {name: f"{package.replace('.', '/')}/{name}.java" for package, name in IMPORT.findall(text)}
        for name in STEP.findall(text if current == entrypoint else init_code(text)):
            target = imported.get(name, f"{current.rsplit('/', 1)[0]}/{name}.java")
            if target in texts and target not in reached:
                reached.add(target)
                queue.append(target)
    return sorted(path for path, text in texts.items() if CREATES.search(text) and path not in reached)


class AttachmentsRegisterAtInitTest(unittest.TestCase):
    def test_every_attachment_class_is_loaded_at_init(self):
        self.assertEqual([], unregistered(ROOT / "src/main/java"), "call its init() or register() from a feature's init")

    def test_a_class_only_loaded_later_is_named(self):
        with tempfile.TemporaryDirectory() as made:
            sources = Path(made)
            files = {
                "a/Main.java": "import a.b.Reached;\nclass Main { void on() { Reached.register(); Late.poll(); } }",
                "a/b/Reached.java": "class Reached { Object T = AttachmentRegistry.create(id);"
                " static void register() {} void onUse() { Later.register(); } }",
                "a/b/Later.java": "class Later { Object T = AttachmentRegistry.builder(); static void register() {} }",
                "a/Late.java": "class Late { Object T = AttachmentRegistry.<Integer>builder(); }",
            }
            for name, text in files.items():
                (sources / name).parent.mkdir(parents=True, exist_ok=True)
                (sources / name).write_text(text, encoding="utf-8")
            self.assertEqual(["a/Late.java", "a/b/Later.java"], unregistered(sources, "a/Main.java"))


if __name__ == "__main__":
    unittest.main()
