"""#2512: no stereo sound is played at a place in the world. Minecraft fades and pans mono files only, so a stereo one plays
at full volume for everyone its call reaches, and nobody can tell where it comes from.

The calls are read from the Java of `src/main` and `src/client`, not listed here: every `playSound` form, `makeSound`,
`SpacedSounds.play`, a new sound packet or sound instance, an entity's `get...Sound` override, a mixin's
`setReturnValue` of a sound, and the `super(...)` of a sound instance class of ours that does not always set itself to the
listener's ears. The event argument is followed through `.event()`, a ternary, a local, a loop over `List.of(...)`, a
method of the same file that returns constants, and a helper's parameter to that helper's own calls.

A call whose event cannot be read that way fails until it says what it plays, in a `//` line above the statement:
  // sound-events: A B_*      the DeepSound constants (or prefixes) that can reach it; each must be mono
  // sound-vanilla: <reason>  it plays a vanilla sound, whose world files are mono
  // sound-at-ears: <reason>  it is heard at the listener's own ears, never at a place
A literal vanilla `SoundEvents.X` needs no marker. A marker on a call the test can read, or on no call, fails as stale.

What it cannot see: the names a marker gives are trusted; a play method of a name not listed above; a sound a resource
file plays (a biome's ambient and music entries, a damage type); and a stereo file a resource pack puts in our place.
`SoundPackets.playTo` and `SimpleSoundInstance.forUI` are bound to the listener and are not read.
"""
import fnmatch
import json
import re
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "sounds"))
import first_sounds  # noqa: E402
import java_scan  # noqa: E402

REPO = Path(__file__).resolve().parents[2]
PLACE_CALL = re.compile(
    r"\b(playSound|playSeededSound|playLocalSound|playPlayerSound|makeSound|SpacedSounds\.play|setReturnValue"
    r"|SimpleSoundInstance\.for(?!UI\b)\w+"
    r"|new\s+(?:\w*SoundInstance|ClientboundSoundPacket|ClientboundSoundEntityPacket|SoundType))\s*\("
)
METHOD_REFERENCE = re.compile(r"::\s*(playSound|playSeededSound|playLocalSound|playPlayerSound|makeSound)\b")
MARKER = re.compile(r"//\s*(sound-events|sound-at-ears|sound-vanilla):[ \t]*(.*)")
SOURCE_ARGUMENT = re.compile(r"SoundSource\.\w+|source|[\w.]*[sS]oundSource\(\)")
DECLARATION = re.compile(
    r"(?m)^[ \t]*((?:(?:@[\w.]+|public|private|protected|static|final|abstract|synchronized|default)\s+)*)"
    r"(?:<[^<>(){};=]*>\s*)?((?!new\b|return\b|else\b)[\w.]+(?:<[^(){};=]*>)?(?:\[\])*(?:[ \t\n]+@[\w.]+)*[ \t\n]+)?"
    r"(\w+)\s*\("
)
AT_EARS_ALWAYS = "this.attenuation = SoundInstance.Attenuation.NONE;"
ADVICE = (
    "Give the call a mono sound of its own (a recipe in tools/sounds, listed in recipes.MONO), or, if it really is heard at"
    " the listener's own ears, mark it // sound-at-ears: <reason>."
)


class Method:
    def __init__(self, name, modifiers, returns, params, start, body, end):
        self.name, self.modifiers, self.returns, self.params = name, modifiers, returns, params
        self.start, self.body, self.end = start, body, end


class Source:
    def __init__(self, name, text):
        self.name, self.text = name, text
        self.code = java_scan.strip_comments(text)
        self.cls = Path(name).stem
        self.methods = list(self._methods())

    def _methods(self):
        for match in DECLARATION.finditer(self.code):
            close = java_scan.balanced(self.code, match.end() - 1)
            after = re.compile(r"\s*(?:throws [\w., ]+?)?\s*\{").match(self.code, close)
            name = match[3]
            if not after or name in ("if", "for", "while", "switch", "catch", "synchronized"):
                continue
            listed = self.code[match.end() : close - 1]
            params = [part.split()[-1] for part in java_scan.arguments(listed) if part]
            end = java_scan.balanced(self.code, after.end() - 1)
            yield Method(name, match[1], (match[2] or "").strip(), params, match.start(3), after.end(), end)

    def method_at(self, position):
        inside = [m for m in self.methods if m.body <= position < m.end]
        return max(inside, key=lambda m: m.body, default=None)

    def line(self, position):
        return self.code.count("\n", 0, position) + 1

    def marker(self, position, end):
        """The marker of the call at `position`: on its own lines, or in the `//` lines above its statement."""
        lines = self.text.split("\n")
        first, last = self.line(position) - 1, self.line(end) - 1
        code = self.code.split("\n")
        above = first - 1
        while above >= 0 and not re.search(r"[;{}]\s*$", code[above]) and (code[above].strip() or lines[above].strip()):
            above -= 1
        for number in range(above + 1, last + 1):
            if found := MARKER.search(lines[number]):
                return number, found[1], found[2].strip()
        return None


class Scan:
    def __init__(self, files, constants, stereo):
        self.sources = [Source(name, text) for name, text in files.items()]
        self.constants, self.stereo = constants, stereo
        self.problems, self.used_markers, self.followed = [], set(), set()

    def run(self):
        ours = self.our_instance_classes()
        for source in self.sources:
            for match in METHOD_REFERENCE.finditer(source.code):
                self.fail(source, match.start(), f"a method reference to {match[1]} hides what it plays: call it directly")
            declared = {m.start for m in source.methods}
            for match in PLACE_CALL.finditer(source.code):
                if match.start(1) not in declared:
                    self.call(source, match[1], match.end() - 1)
            for method in source.methods:
                if re.fullmatch(r"get\w*Sounds?", method.name) and "Override" in method.modifiers and "SoundEvent" in method.returns:
                    body = source.code[method.body : method.end - 1]
                    for value in re.finditer(r"\breturn\s+([^;]+);", body):
                        self.judge(source, method.name, method.body + value.start(), method.body + value.end(), value[1])
            self.instance_classes(source, ours)
        for source in self.sources:
            for number, line in enumerate(source.text.split("\n")):
                if MARKER.search(line) and (source.name, number) not in self.used_markers:
                    self.problems.append(f"{source.name}:{number + 1}: a stale sound marker: no unreadable call at a place is here")
        return self.problems

    def our_instance_classes(self):
        """Our sound instance classes and, transitively, their subclasses."""
        found, more = set(), r"\w*SoundInstance"
        while more:
            new = {m for s in self.sources if "@Mixin" not in s.code for m in re.findall(rf"\bclass (\w+) extends (?:{more})\b", s.code)}
            more = "|".join(sorted(new - found))
            found |= new
        return found

    def instance_classes(self, source, ours):
        for match in re.finditer(r"\bclass (\w+)\b", source.code):
            if match[1] not in ours:
                continue
            constructors = [m for m in source.methods if m.name == match[1] and not m.returns]
            for constructor in constructors:
                body = source.code[constructor.body : constructor.end - 1]
                top = body
                while (nested := re.sub(r"\{[^{}]*\}", "", top)) != top:
                    top = nested
                if AT_EARS_ALWAYS in top:
                    continue
                for call in re.finditer(r"\bsuper\s*\(", body):
                    self.call(source, "super", constructor.body + call.end() - 1)

    def call(self, source, name, open_paren):
        end = java_scan.balanced(source.code, open_paren)
        args = java_scan.arguments(source.code[open_paren + 1 : end - 1])
        if name == "setReturnValue":
            if not re.search(r"DeepSound|\.event\(\)", args[0]):
                return
            at = 0
        elif name == "SpacedSounds.play":
            at = 2
        else:
            after = next((i for i, a in enumerate(args) if i and SOURCE_ARGUMENT.fullmatch(a)), None)
            at = 0 if after is None else after - 1
        self.judge(source, name, open_paren, end, args[at] if at < len(args) else "")

    def judge(self, source, name, position, end, expression):
        found = self.resolve(source, source.method_at(position), position, expression)
        marker = source.marker(position, end)
        # A marker stands for what cannot be read here. Only "at the ears" also answers for a helper's callers, which are else read.
        if found is None or (isinstance(found, Helper) and marker and marker[1] == "sound-at-ears"):
            if marker is None:
                self.fail(source, position, f"{name} plays `{expression}`, which this cannot read, at a place. Say what it can play in a"
                          " `// sound-events:`, `// sound-vanilla:` or `// sound-at-ears:` line above it (see tools/tests/test_stereo_places.py).")
                return
            number, kind, said = marker
            self.used_markers.add((source.name, number))
            if kind != "sound-events":
                if len(said.split()) < 3:
                    self.fail(source, position, f"{kind} needs a reason of three words or more")
                return
            found = set()
            for pattern in said.split():
                matched = set(fnmatch.filter(self.constants, pattern))
                if not matched:
                    self.fail(source, position, f"sound-events names {pattern}, which is no DeepSound")
                found |= matched
        elif isinstance(found, Helper):
            self.follow(source, found)
            return
        for constant in sorted(found & self.stereo):
            self.fail(source, position, f"{name} plays {constant}, a stereo file, at a place: Minecraft does not fade a stereo sound, so"
                      f" everyone the call reaches hears it at full volume and nobody can tell where it is. {ADVICE}")

    def follow(self, source, helper):
        """The calls of a helper whose parameter is the event: each is a call at a place too."""
        method, index = helper.method, helper.index
        if (source.name, method.name, index) in self.followed:
            return
        self.followed.add((source.name, method.name, index))
        private, static = "private" in method.modifiers, "static" in method.modifiers
        # The names it can be called through: the file's class, and a nested class that holds it.
        holders = [m[1] for m in re.finditer(r"\b(?:class|record|enum|interface) (\w+)[^;{]*\{", source.code)
                   if m.end() <= method.start < java_scan.balanced(source.code, m.end() - 1)]
        owner = "|".join({source.cls, *holders[-1:]})
        calls = []
        for other in self.sources:
            if other is source:
                pattern = rf"(?:(?<![\w.:])|\b(?:this|{owner})\.){method.name}\s*\("
                reference = rf"\b(?:this|{owner})::{method.name}\b"
            elif not private:
                pattern = rf"\b(?:{owner})\.{method.name}\s*\("
                reference = rf"\b(?:{owner})::{method.name}\b"
            else:
                continue
            for match in re.finditer(rf"\bimport static [\w.]*?\b(?:{owner})\.(?:{method.name}|\*);", other.code):
                self.fail(other, match.start(), f"a static import of {method.name} hides its calls: call it through its class")
            for match in re.finditer(reference, other.code):
                self.fail(other, match.start(), f"a method reference to {method.name} hides what it plays: call it directly")
            declared = {m.start for m in other.methods}
            calls += [(other, c) for c in re.finditer(pattern, other.code) if c.start() not in declared]
        if not calls or not (private or static or method.name == source.cls):
            self.fail(source, method.start, f"cannot follow every call of {method.name}, whose parameter is played at a place: make it"
                      " static or private, or mark the play call inside it")
        for other, call in calls:
            end = java_scan.balanced(other.code, call.end() - 1)
            args = java_scan.arguments(other.code[call.end() : end - 1])
            if index < len(args):
                self.judge(other, f"{method.name}", call.start(), end, args[index])

    def resolve(self, source, method, position, expression):
        """The DeepSound constants `expression` can be, a Helper when it is a parameter, or None when it cannot be read."""
        expression = expression.strip()
        if wrapped := re.fullmatch(r"(?:BuiltInRegistries\.SOUND_EVENT\.)?wrapAsHolder\((.*)\)", expression, re.S):
            expression = wrapped[1].strip()
        expression = re.sub(r"\.event\(\)$", "", expression)
        if expression.startswith("(") and java_scan.balanced(expression, 0) == len(expression):
            return self.resolve(source, method, position, expression[1:-1])
        if constant := re.fullmatch(r"DeepSound\.([A-Z_\d]+)", expression):
            return {constant[1]}
        if re.fullmatch(r"SoundEvents\.[A-Z_\d]+(?:\.value\(\))?", expression):
            return set()
        if branches := re.fullmatch(r"[^?]+\?([^?:]+):([^?:]+)", expression, re.S):
            ways = [self.resolve(source, method, position, b) for b in branches.groups()]
            return ways[0] | ways[1] if all(isinstance(w, set) for w in ways) else None
        if method is None:
            return None
        if expression == "null" and method.name.startswith("get"):
            return set()
        body = source.code[method.body : position]
        if re.fullmatch(r"\w+", expression):
            if loop := re.search(rf"for \(DeepSound {expression} : List\.of\(([^()]*)\)\)", body):
                items = [self.resolve(source, method, position, i) for i in java_scan.arguments(loop[1])]
                return set().union(*items) if all(isinstance(i, set) for i in items) else None
            assigned = re.findall(rf"(?<![\w.]){expression}\s*=(?!=)\s*([^;]+);", body)
            if assigned:
                # Only a local declared with its one value can be read: a parameter or a field may hold another.
                declared = re.search(rf"(?!else\b)\b[\w.]+(?:<[^;=()]*>)?\s+{expression}\s*=(?!=)", body)
                # A later loop of the same name is another variable than a local of a block already closed.
                hidden = declared and re.search(rf"\bfor \([^;()]*\b{expression} :", body[declared.end() :])
                if len(assigned) > 1 or not declared or hidden or expression in method.params:
                    return None
                return self.resolve(source, method, position, assigned[0])
            if expression in method.params:
                return Helper(method, method.params.index(expression))
        if call := re.fullmatch(r"(\w+)\([\w., ]*\)", expression):
            ways = []
            for other in source.methods:
                if other.name == call[1] and other.returns in ("DeepSound", "SoundEvent"):
                    inside = source.code[other.body : other.end - 1]
                    values = re.findall(r"(?:->|\breturn\b|\byield\b)\s*([^;{}]+);", inside)
                    ways += [self.resolve(source, other, other.end - 1, v) for v in values] or [None]
            return set().union(*ways) if ways and all(isinstance(w, set) for w in ways) else None
        return None

    def fail(self, source, position, message):
        self.problems.append(f"{source.name}:{source.line(position)}: {message}")


class Helper:
    def __init__(self, method, index):
        self.method, self.index = method, index


def sound_events():
    """The event each DeepSound constant names."""
    source = REPO / "src/main/java/io/github/pkeppeler/deepcharter/sound/DeepSound.java"
    return dict(re.findall(r'^    ([A-Z_\d]+)\("([\w.]+)"', source.read_text(), re.M))


def stereo_constants():
    assets = REPO / "src/main/resources/assets/deepcharter"
    slots = json.loads((assets / "sounds.json").read_text())
    stereo = set()
    for constant, event in sound_events().items():
        for entry in slots[event]["sounds"]:
            entry = entry if isinstance(entry, dict) else {"name": entry}
            namespace, _, path = entry["name"].partition(":")
            if entry.get("type") != "event" and namespace == "deepcharter" and first_sounds.ogg_channels(assets / f"sounds/{path}.ogg") != 1:
                stereo.add(constant)
    return stereo


class StereoPlacesTest(unittest.TestCase):
    def test_no_stereo_sound_is_played_at_a_place(self):
        files = {
            str(path.relative_to(REPO)): path.read_text()
            for folder in ("src/main/java", "src/client/java")
            for path in sorted((REPO / folder).rglob("*.java"))
        }
        problems = Scan(files, set(sound_events()), stereo_constants()).run()
        self.assertEqual([], problems, "\n" + "\n".join(problems))


class ScanTest(unittest.TestCase):
    CONSTANTS = {"LOUD", "SOFT", "AMBIENCE_A"}

    def scan(self, body, **others):
        files = {"Thing.java": f"class Thing {{\n{body}\n}}\n", **{f"{name}.java": text for name, text in others.items()}}
        return Scan(files, self.CONSTANTS, {"LOUD"}).run()

    def finds(self, body, **others):
        problems = self.scan(body, **others)
        self.assertEqual(1, len(problems), problems)
        return problems[0]

    def passes(self, body, **others):
        self.assertEqual([], self.scan(body, **others))

    def test_a_stereo_constant_at_a_place_is_found(self):
        call = "    void f(Level level) {{\n        level.playSound(null, pos(), DeepSound.{}.event(), SoundSource.BLOCKS, 1f, 1f);\n    }}"
        self.assertIn("Thing.java:3: playSound plays LOUD", self.finds(call.format("LOUD")))
        self.passes(call.format("SOFT"))

    def test_every_way_of_reaching_a_play_call_is_followed(self):
        for body in (
            "    void f() {\n        playSound(DeepSound.LOUD.event(), 1f, 1f);\n    }",
            "    void f(boolean a) {\n        DeepSound s = a ? DeepSound.SOFT : DeepSound.LOUD;\n        playSound(s.event());\n    }",
            "    void f() {\n        for (DeepSound s : List.of(DeepSound.SOFT, DeepSound.LOUD)) {\n            playSound(s.event());\n        }\n    }",
            "    private void f(DeepSound s) {\n        playSound(s.event());\n    }\n    void g() {\n        f(DeepSound.LOUD);\n    }",
            "    void f() {\n        playSound(pick().event());\n    }\n    private DeepSound pick() {\n        return DeepSound.LOUD;\n    }",
            "    @Override\n    protected SoundEvent getDeathSound() {\n        return DeepSound.LOUD.event();\n    }",
            "    void f() {\n        SpacedSounds.play(level, at, DeepSound.LOUD, 1f, 1f, 5);\n    }",
            "    void f() {\n        send(new ClientboundSoundPacket(wrapAsHolder(DeepSound.LOUD.event()), SoundSource.UI, 1, 2, 3, 1f, 1f, 0));\n    }",
        ):
            self.assertIn("plays LOUD", self.finds(body), body)

    def test_a_helper_called_from_another_file_is_followed(self):
        helper = "    static void f(DeepSound s) {\n        level.playSound(null, at, s.event(), SoundSource.BLOCKS);\n    }"
        other = "class Other {\n    void g() {\n        Thing.f(DeepSound.LOUD);\n    }\n}\n"
        self.assertIn("Other.java:3", self.finds(helper, Other=other))
        for imported in ("f", "*"):
            unseen = f"import static a.Thing.{imported};\nclass More {{\n    void g() {{\n        f(DeepSound.LOUD);\n    }}\n}}\n"
            problems = self.scan(helper, Other=other, More=unseen)
            self.assertTrue(any("More.java:1: a static import" in problem for problem in problems), problems)

    def test_a_sound_instance_at_a_place_is_found_and_one_at_the_ears_is_not(self):
        loop = (
            "    static class Loop extends AbstractTickableSoundInstance {{\n        Loop(boolean cab) {{\n"
            "            super(DeepSound.LOUD.event(), SoundSource.NEUTRAL, random);\n            {}\n        }}\n    }}"
        )
        self.assertIn("LOUD", self.finds(loop.format(f"if (cab) {{\n                {AT_EARS_ALWAYS}\n            }}")))
        self.passes(loop.format(AT_EARS_ALWAYS))

    def test_a_call_it_cannot_read_fails_until_it_says_what_it_plays(self):
        body = "    void f() {{\n        {}playSound(table.get(key).event());\n    }}"
        self.assertIn("cannot read", self.finds(body.format("")))
        self.passes(body.format("// sound-events: SOFT AMBIENCE_*\n        "))
        self.passes(body.format("// sound-vanilla: the block's own break\n        "))
        self.assertIn("LOUD", self.finds(body.format("// sound-events: LOUD\n        ")))
        self.assertIn("no DeepSound", self.finds(body.format("// sound-events: GONE\n        ")))
        self.assertIn("reason", self.finds(body.format("// sound-at-ears: yes\n        ")))

    def test_a_literal_vanilla_sound_needs_no_marker(self):
        for event in ("SoundEvents.ANVIL_LAND", "SoundEvents.NOTE_BLOCK_BELL.value()"):
            self.passes(f"    void f() {{\n        playSound({event}, 1f, 1f);\n    }}")

    def test_a_marker_on_a_readable_call_is_stale(self):
        body = "    void f() {\n        // sound-events: SOFT\n        playSound(DeepSound.SOFT.event());\n    }"
        self.assertIn("stale", self.finds(body))

    def test_a_value_that_may_be_another_is_not_read(self):
        for body in (
            "    void f(DeepSound s) {\n        if (a) {\n            s = DeepSound.SOFT;\n        }\n        playSound(s.event());\n    }",
            "    void f() {\n        held = DeepSound.SOFT;\n        playSound(held.event());\n    }",
            "    void f() {\n        {\n            DeepSound s = DeepSound.SOFT;\n        }\n"
            "        for (DeepSound s : DeepSound.values()) {\n            playSound(s.event());\n        }\n    }",
        ):
            self.assertIn("cannot read", self.finds(body), body)

    def test_the_harder_forms_are_read(self):
        for body in (
            "    void f(boolean a) {\n        playSound((a ? DeepSound.SOFT : DeepSound.LOUD).event());\n    }",
            "    void f() {\n        play(SimpleSoundInstance.forRecord(DeepSound.LOUD.event(), at));\n    }",
            "    void f() {\n        play(new AbstractSoundInstance(DeepSound.LOUD.event(), source, random) {});\n    }",
            "    void f() {\n        playSound(pick(1).event());\n    }\n    private DeepSound pick() {\n        return DeepSound.SOFT;\n    }\n"
            "    private DeepSound pick(int i) {\n        return DeepSound.LOUD;\n    }",
            "    static class Sfx {\n        static void f(DeepSound s) {\n            playSound(s.event());\n        }\n    }\n"
            "    void g() {\n        Sfx.f(DeepSound.LOUD);\n    }",
        ):
            self.assertIn("plays LOUD", self.finds(body), body)
        subclass = (
            f"    static class Base extends AbstractSoundInstance {{\n        Base() {{\n            {AT_EARS_ALWAYS}\n        }}\n    }}\n"
            "    static class Sub extends Base {\n        Sub() {\n            super(DeepSound.LOUD.event());\n        }\n    }"
        )
        self.assertIn("LOUD", self.finds(subclass))

    def test_a_helpers_callers_are_read_whatever_events_its_marker_names(self):
        body = (
            "    private void f(DeepSound s) {\n        // sound-events: SOFT\n        playSound(s.event());\n    }\n"
            "    void g() {\n        f(DeepSound.LOUD);\n    }"
        )
        self.assertTrue(any("LOUD" in problem for problem in self.scan(body)))

    def test_a_method_reference_is_refused(self):
        self.assertIn("method reference", self.finds("    void f() {\n        sounds.forEach(level::playSound);\n    }"))
        helper = (
            "    private void f(DeepSound s) {\n        playSound(s.event());\n    }\n"
            "    void g() {\n        f(DeepSound.SOFT);\n        sounds.forEach(this::f);\n    }"
        )
        self.assertIn("method reference", self.finds(helper))


if __name__ == "__main__":
    unittest.main()
